//! VK Музыка на ПК: вход через страницу VK ID (от имени vk.com), тихое продление
//! суточного токена в скрытом окне, треки, поиск, плейлисты, каталог, проигрывание
//! (HLS → файл в кэше) и скачивание.

use std::{
    fs,
    path::PathBuf,
    sync::{Arc, Mutex},
    time::{Duration, SystemTime, UNIX_EPOCH},
};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, State, WebviewUrl, WebviewWindowBuilder};
use vk_core::{auth_url, hls, token_info_from_url, Audio, AudioPlaylist, CatalogBlock, Items, VkClient, VkUser};

use crate::downloads::Downloaded;
use crate::AppState;

pub struct VkState {
    pub client: VkClient,
    token_file: PathBuf,
    user_file: PathBuf,
    cache: PathBuf,
    expires_at: Mutex<u64>,
    /// Не продлевать параллельно из нескольких запросов.
    renewing: tokio::sync::Mutex<()>,
}

#[derive(Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct Saved {
    token: String,
    user_id: i64,
    #[serde(default)]
    expires_at: u64,
}

type R<T> = std::result::Result<T, String>;

fn now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs()
}

fn err(e: vk_core::Error) -> String {
    e.to_string()
}

impl VkState {
    pub fn load(config: PathBuf, cache: PathBuf) -> Self {
        let client = VkClient::new();
        let token_file = config.join("vk_token.json");
        let mut exp = 0;
        if let Some(s) = fs::read_to_string(&token_file).ok().and_then(|s| serde_json::from_str::<Saved>(&s).ok()) {
            client.set_token(Some(s.token), s.user_id);
            exp = s.expires_at;
        }
        Self {
            client,
            token_file,
            user_file: config.join("vk_user.json"),
            cache,
            expires_at: Mutex::new(exp),
            renewing: Default::default(),
        }
    }

    fn save(&self, token: &str, user_id: i64, expires_in: u64) {
        let expires_at = if expires_in == 0 { 0 } else { now() + expires_in };
        self.client.set_token(Some(token.to_owned()), user_id);
        *self.expires_at.lock().unwrap() = expires_at;
        if let Some(d) = self.token_file.parent() {
            let _ = fs::create_dir_all(d);
        }
        let s = Saved { token: token.to_owned(), user_id, expires_at };
        let _ = fs::write(&self.token_file, serde_json::to_string(&s).unwrap_or_default());
    }

    fn clear(&self) {
        self.client.set_token(None, 0);
        *self.expires_at.lock().unwrap() = 0;
        let _ = fs::remove_file(&self.token_file);
        let _ = fs::remove_file(&self.user_file);
    }

    /// Токен истекает в ближайшие 10 минут.
    fn expiring(&self) -> bool {
        let e = *self.expires_at.lock().unwrap();
        e != 0 && now() + 600 >= e
    }
}

/// Тихое продление: скрытое окно открывает страницу входа; при живой сессии VK
/// она сразу уходит на blank.html с новым токеном. Если VK просит войти — неудача.
async fn renew(app: &AppHandle, vk: &VkState) -> bool {
    let _guard = vk.renewing.lock().await;
    if vk.client.token().is_some() && !vk.expiring() {
        return true; // продлил параллельный запрос
    }
    let Ok(url) = auth_url().parse() else { return false };
    let (tx, rx) = tokio::sync::oneshot::channel::<Option<(String, i64, u64)>>();
    let tx = Arc::new(Mutex::new(Some(tx)));
    let send = move |v: Option<(String, i64, u64)>| {
        if let Some(t) = tx.lock().unwrap().take() {
            let _ = t.send(v);
        }
    };
    if let Some(w) = app.get_webview_window("vk-renew") {
        let _ = w.close();
    }
    let built = WebviewWindowBuilder::new(app, "vk-renew", WebviewUrl::External(url))
        .visible(false)
        .on_navigation(move |u| {
            if let Some(t) = token_info_from_url(u.as_str()) {
                send(Some(t));
                return false;
            }
            // Страница входа VK ID — сессии нет, нужен вход пользователя.
            if u.host_str().is_some_and(|h| h.starts_with("id.vk.")) {
                send(None);
                return false;
            }
            true
        })
        .build();
    if built.is_err() {
        return false;
    }
    let got = tokio::time::timeout(Duration::from_secs(20), rx).await.ok().and_then(Result::ok).flatten();
    if let Some(w) = app.get_webview_window("vk-renew") {
        let _ = w.close();
    }
    match got {
        Some((token, uid, exp)) => {
            vk.save(&token, uid, exp);
            true
        }
        None => false,
    }
}

/// Перед запросом: продлить, если токен на исходе.
async fn ready(app: &AppHandle, vk: &VkState) -> R<()> {
    if vk.client.token().is_none() {
        return Err("не выполнен вход в VK".into());
    }
    if vk.expiring() && !renew(app, vk).await && *vk.expires_at.lock().unwrap() <= now() {
        vk.clear();
        let _ = app.emit_to("main", "vk-logout", ());
        return Err("сессия VK истекла — войдите снова".into());
    }
    Ok(())
}

/// Вызов с одной повторной попыткой после продления, если VK отверг токен.
macro_rules! vk_call {
    ($app:expr, $vk:expr, $e:expr) => {{
        ready(&$app, &$vk).await?;
        match $e.await {
            Err(vk_core::Error::Auth(_)) => {
                *$vk.expires_at.lock().unwrap() = 1;
                if renew(&$app, &$vk).await {
                    $e.await.map_err(err)
                } else {
                    $vk.clear();
                    let _ = $app.emit_to("main", "vk-logout", ());
                    Err("сессия VK истекла — войдите снова".to_string())
                }
            }
            r => r.map_err(err),
        }
    }};
}

// ---------- вход ----------

#[tauri::command]
pub async fn vk_account(app: AppHandle, vk: State<'_, VkState>) -> R<Option<VkUser>> {
    if vk.client.token().is_none() {
        return Ok(None);
    }
    let r: R<VkUser> = vk_call!(app, vk, vk.client.me());
    match r {
        Ok(u) => {
            let _ = fs::write(&vk.user_file, serde_json::to_string(&u).unwrap_or_default());
            Ok(Some(u))
        }
        Err(e) if vk.client.token().is_none() => {
            let _ = e;
            Ok(None)
        }
        // Нет сети — показываем сохранённый профиль.
        Err(e) => match fs::read_to_string(&vk.user_file).ok().and_then(|s| serde_json::from_str(&s).ok()) {
            Some(u) => Ok(Some(u)),
            None => Err(e),
        },
    }
}

/// Окно входа VK ID: QR, номер или пароль вводятся только на странице VK.
#[tauri::command]
pub async fn vk_open_login(app: AppHandle) -> R<()> {
    if let Some(w) = app.get_webview_window("vk-auth") {
        let _ = w.set_focus();
        return Ok(());
    }
    let url = auth_url().parse().map_err(|e| format!("{e}"))?;
    let done = Arc::new(Mutex::new(false));
    let h = app.clone();
    WebviewWindowBuilder::new(&app, "vk-auth", WebviewUrl::External(url))
        .title("Вход в VK")
        .inner_size(820.0, 680.0)
        .center()
        .on_page_load(|_, p| {
            // Диагностика: только домен и путь, без токена.
            let u = p.url();
            eprintln!("vk-auth {:?}: {}{}", p.event(), u.host_str().unwrap_or(""), u.path());
        })
        .on_navigation(move |u| {
            let Some((token, uid, exp)) = token_info_from_url(u.as_str()) else { return true };
            let mut d = done.lock().unwrap();
            if !*d {
                *d = true;
                let h = h.clone();
                tauri::async_runtime::spawn(async move {
                    h.state::<VkState>().save(&token, uid, exp);
                    let _ = h.emit_to("main", "vk-login", ());
                    if let Some(w) = h.get_webview_window("vk-auth") {
                        let _ = w.close();
                    }
                });
            }
            false
        })
        .build()
        .map_err(|e| e.to_string())?;
    Ok(())
}

#[tauri::command]
pub fn vk_logout(vk: State<'_, VkState>) {
    vk.clear();
}

// ---------- музыка ----------

#[tauri::command]
pub async fn vk_my(app: AppHandle, vk: State<'_, VkState>) -> R<Vec<Audio>> {
    vk_call!(app, vk, vk.client.all_my_audios(10000))
}

#[tauri::command]
pub async fn vk_search(app: AppHandle, vk: State<'_, VkState>, q: String, offset: u32) -> R<Items<Audio>> {
    vk_call!(app, vk, vk.client.search(&q, 100, offset))
}

#[tauri::command]
pub async fn vk_playlists(app: AppHandle, vk: State<'_, VkState>) -> R<Items<AudioPlaylist>> {
    vk_call!(app, vk, vk.client.playlists(200))
}

#[tauri::command]
pub async fn vk_playlist(
    app: AppHandle,
    vk: State<'_, VkState>,
    owner_id: i64,
    playlist_id: i64,
    access_key: Option<String>,
) -> R<Items<Audio>> {
    vk_call!(app, vk, vk.client.playlist_audios(owner_id, playlist_id, access_key.as_deref()))
}

/// Порция VK Микса (волна VK): несколько рекомендованных треков за вызов.
#[tauri::command]
pub async fn vk_mix(app: AppHandle, vk: State<'_, VkState>) -> R<Vec<Audio>> {
    vk_call!(app, vk, vk.client.mix(10))
}

#[tauri::command]
pub async fn vk_catalog(app: AppHandle, vk: State<'_, VkState>) -> R<Vec<CatalogBlock>> {
    vk_call!(app, vk, vk.client.catalog())
}

/// Добавить в «Мои аудио» (лайк). Возвращает id своей копии.
#[tauri::command]
pub async fn vk_add(app: AppHandle, vk: State<'_, VkState>, owner_id: i64, id: i64, access_key: Option<String>) -> R<i64> {
    let a = Audio { owner_id, id, access_key, ..Default::default() };
    vk_call!(app, vk, vk.client.add(&a))
}

#[tauri::command]
pub async fn vk_delete(app: AppHandle, vk: State<'_, VkState>, owner_id: i64, id: i64) -> R<i64> {
    let a = Audio { owner_id, id, ..Default::default() };
    vk_call!(app, vk, vk.client.delete(&a))
}

fn safe(full_id: &str) -> String {
    full_id.split('_').take(2).collect::<Vec<_>>().join("_").chars().filter(|c| c.is_ascii_digit() || *c == '_' || *c == '-').collect()
}

/// Скачивает поток трека в кэш (или берёт оттуда) — путь к файлу для плеера.
async fn fetch(app: &AppHandle, vk: &VkState, full_id: &str) -> R<PathBuf> {
    let name = safe(full_id);
    for ext in ["mp3", "aac"] {
        let p = vk.cache.join(format!("{name}.{ext}"));
        if p.exists() {
            return Ok(p);
        }
    }
    let ids = [full_id.to_owned()];
    let list: Vec<Audio> = vk_call!(app, vk, vk.client.by_ids(&ids))?;
    let url = list
        .into_iter()
        .map(|a| a.url)
        .find(|u| !u.is_empty() && !u.contains("audio_api_unavailable"))
        .ok_or("VK не отдал ссылку на трек (возможно, он недоступен)")?;
    let (bytes, ext) = hls::download(vk.client.http(), &url).await.map_err(err)?;
    fs::create_dir_all(&vk.cache).map_err(|e| e.to_string())?;
    let p = vk.cache.join(format!("{name}.{ext}"));
    fs::write(&p, bytes).map_err(|e| e.to_string())?;
    trim_cache(&vk.cache, 40);
    Ok(p)
}

/// Оставляет в кэше последние `keep` файлов.
fn trim_cache(dir: &PathBuf, keep: usize) {
    let Ok(rd) = fs::read_dir(dir) else { return };
    let mut files: Vec<_> = rd
        .flatten()
        .filter_map(|e| Some((e.metadata().ok()?.modified().ok()?, e.path())))
        .collect();
    if files.len() <= keep {
        return;
    }
    files.sort_by(|a, b| b.0.cmp(&a.0));
    for (_, p) in files.into_iter().skip(keep) {
        let _ = fs::remove_file(p);
    }
}

#[tauri::command]
pub async fn vk_file(app: AppHandle, vk: State<'_, VkState>, full_id: String) -> R<String> {
    let p = fetch(&app, &vk, &full_id).await?;
    let _ = app.asset_protocol_scope().allow_file(&p);
    Ok(p.to_string_lossy().into_owned())
}

/// Скачать трек VK в загрузки (как треки Яндекса — с обложкой).
#[tauri::command]
pub async fn vk_download(
    app: AppHandle,
    vk: State<'_, VkState>,
    st: State<'_, AppState>,
    track: ym_core::Track,
    full_id: String,
    cover: Option<String>,
) -> R<Downloaded> {
    if let Some(d) = st.downloads.get(&track.id) {
        return Ok(d);
    }
    let src = fetch(&app, &vk, &full_id).await?;
    st.downloads.add_file(track, &src, cover.as_deref(), vk.client.http()).await
}
