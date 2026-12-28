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
use ym_core::import::Wanted;
use crate::AppState;

pub struct VkState {
    pub client: VkClient,
    token_file: PathBuf,
    user_file: PathBuf,
    cache: PathBuf,
    locks: Locks,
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
            locks: Default::default(),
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

    /// Токен истекает в ближайший час.
    fn expiring(&self) -> bool {
        self.expires_within(3600)
    }

    fn expires_within(&self, secs: u64) -> bool {
        let e = *self.expires_at.lock().unwrap();
        e != 0 && now() + secs >= e
    }
}

/// Тихое продление: скрытое окно открывает страницу входа; при живой сессии VK
/// она сразу уходит на blank.html с новым токеном. Если VK просит войти — неудача.
#[derive(PartialEq)]
enum Renew {
    Ok,
    /// VK показал страницу входа и не отдал токен: сессии нет, нужен вход пользователя.
    NeedLogin,
    /// Нет связи или VK не ответил — токен не трогаем, попробуем позже.
    Failed,
}

async fn renew(app: &AppHandle, vk: &VkState) -> Renew {
    renew_ahead(app, vk, 3600).await
}

/// Продление, если токен истекает в ближайшие `ahead` секунд.
async fn renew_ahead(app: &AppHandle, vk: &VkState, ahead: u64) -> Renew {
    let _guard = vk.renewing.lock().await;
    if vk.client.token().is_some() && !vk.expires_within(ahead) {
        return Renew::Ok; // продлил параллельный запрос
    }
    let Ok(url) = auth_url().parse() else { return Renew::Failed };
    // VK ID при живой сессии сам проходит через id.vk.ru и возвращает токен,
    // поэтому страницу VK ID не считаем отказом сразу — ждём токен до таймаута.
    let saw_login = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let saw = saw_login.clone();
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
            if u.host_str().is_some_and(|h| h.starts_with("id.vk.") || h.starts_with("login.vk.")) {
                saw.store(true, std::sync::atomic::Ordering::Relaxed);
            }
            true
        })
        .build();
    if built.is_err() {
        return Renew::Failed;
    }
    let got = tokio::time::timeout(Duration::from_secs(25), rx).await.ok().and_then(Result::ok).flatten();
    if let Some(w) = app.get_webview_window("vk-renew") {
        let _ = w.close();
    }
    match got {
        Some((token, uid, exp)) => {
            vk.save(&token, uid, exp);
            Renew::Ok
        }
        None if saw_login.load(std::sync::atomic::Ordering::Relaxed) => Renew::NeedLogin,
        None => Renew::Failed,
    }
}

/// Перед запросом: продлить, если токен на исходе.
async fn ready(app: &AppHandle, vk: &VkState) -> R<()> {
    if vk.client.token().is_none() {
        return Err("не выполнен вход в VK".into());
    }
    if vk.expiring() {
        match renew(app, vk).await {
            Renew::Ok => {}
            _ if *vk.expires_at.lock().unwrap() > now() => {} // старый токен ещё жив
            Renew::NeedLogin => {
                vk.clear();
                let _ = app.emit_to("main", "vk-logout", ());
                return Err("сессия VK истекла — войдите снова".into());
            }
            Renew::Failed => return Err("не удалось продлить вход в VK — проверьте связь и повторите".into()),
        }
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
                match renew(&$app, &$vk).await {
                    Renew::Ok => $e.await.map_err(err),
                    Renew::NeedLogin => {
                        $vk.clear();
                        let _ = $app.emit_to("main", "vk-logout", ());
                        Err("сессия VK истекла — войдите снова".to_string())
                    }
                    Renew::Failed => Err("не удалось продлить вход в VK — проверьте связь и повторите".to_string()),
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
    // Суточный токен продлеваем заранее, пока сессия VK заведомо жива, —
    // в фоне, чтобы не задерживать запуск.
    if vk.expires_within(12 * 3600) && !vk.expiring() {
        let a = app.clone();
        tauri::async_runtime::spawn(async move {
            let st = a.state::<VkState>();
            let _ = renew_ahead(&a, &st, 12 * 3600).await;
        });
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

/// Тот же трек в VK — для замены недоступного.
#[tauri::command]
pub async fn vk_find(app: AppHandle, vk: State<'_, VkState>, artist: String, title: String, duration_ms: u64) -> R<Option<Audio>> {
    vk_call!(app, vk, vk.client.find_match(&artist, &title, (duration_ms / 1000) as u32))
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

/// Похожие на трек («owner_id») — для волны по треку VK.
#[tauri::command]
pub async fn vk_similar(app: AppHandle, vk: State<'_, VkState>, target: String) -> R<Vec<Audio>> {
    vk_call!(app, vk, async { vk.client.recommendations(20, Some(&target)).await.map(|r| r.items) })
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

/// Замки по имени файла: предзагрузка и плеер не качают один трек дважды.
pub(crate) type Locks = Mutex<std::collections::HashMap<String, Arc<tokio::sync::Mutex<()>>>>;

pub(crate) fn lock_for(locks: &Locks, name: &str) -> Arc<tokio::sync::Mutex<()>> {
    let mut m = locks.lock().unwrap();
    // Свободные замки больше не нужны.
    m.retain(|k, l| k == name || Arc::strong_count(l) > 1);
    m.entry(name.to_owned()).or_default().clone()
}

/// Готовый файл в кэше.
pub(crate) fn cached(dir: &std::path::Path, name: &str) -> Option<PathBuf> {
    ["mp3", "aac", "m4a"].iter().map(|ext| dir.join(format!("{name}.{ext}"))).find(|p| p.exists())
}

/// Кладёт файл в кэш целиком (через временный — недописанный не попадёт в плеер).
pub(crate) fn store_cached(dir: &PathBuf, name: &str, ext: &str, bytes: &[u8]) -> R<PathBuf> {
    fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    let p = dir.join(format!("{name}.{ext}"));
    let tmp = dir.join(format!("{name}.part"));
    fs::write(&tmp, bytes).map_err(|e| e.to_string())?;
    fs::rename(&tmp, &p).map_err(|e| e.to_string())?;
    trim_cache(dir, 40);
    Ok(p)
}

/// Скачивает поток трека в кэш (или берёт оттуда) — путь к файлу для плеера.
async fn fetch(app: &AppHandle, vk: &VkState, full_id: &str) -> R<PathBuf> {
    let name = safe(full_id);
    let lock = lock_for(&vk.locks, &name);
    let _guard = lock.lock().await;
    if let Some(p) = cached(&vk.cache, &name) {
        return Ok(p);
    }
    let ids = [full_id.to_owned()];
    // Ссылка VK живёт недолго и привязана к узлу CDN: если поток не скачался,
    // берём у VK новую (часто — с другого узла) и пробуем ещё раз.
    let mut tries = 0;
    let (bytes, ext) = loop {
        let list: Vec<Audio> = vk_call!(app, vk, vk.client.by_ids(&ids))?;
        let url = list
            .into_iter()
            .map(|a| a.url)
            .find(|u| !u.is_empty() && !u.contains("audio_api_unavailable"))
            .ok_or("VK не отдал ссылку на трек (возможно, он недоступен)")?;
        match hls::download(vk.client.http(), &url).await {
            Ok(v) => break v,
            Err(_) if tries < 2 => tries += 1,
            Err(e) => return Err(err(e)),
        }
    };
    store_cached(&vk.cache, &name, ext, &bytes)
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
    in_app: Option<bool>,
) -> R<Downloaded> {
    if let Some(d) = st.downloads.get(&track.id) {
        return Ok(d);
    }
    let src = fetch(&app, &vk, &full_id).await?;
    st.downloads.add_file(track, &src, cover.as_deref(), vk.client.http(), in_app).await
}

// ---------- перенос плейлиста Яндекса в VK ----------

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct TransferProgress {
    done: usize,
    total: usize,
    found: usize,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TransferResult {
    title: String,
    total: usize,
    added: usize,
    /// «Артист — Название» треков, которых нет в VK.
    missing: Vec<String>,
}

fn progress(app: &AppHandle, done: usize, total: usize, found: usize) {
    let _ = app.emit_to("main", "transfer-progress", TransferProgress { done, total, found });
}

/// Ищет каждый трек в VK и складывает найденное в новый плейлист VK `title`.
async fn import_vk(app: &AppHandle, vk: &VkState, title: String, items: Vec<Wanted>, cover: Option<String>) -> R<TransferResult> {
    let total = items.len();
    let mut ids = Vec::new();
    let mut missing = Vec::new();
    for (i, w) in items.iter().enumerate() {
        let found: Option<Audio> = vk_call!(app, vk, vk.client.find_match(&w.artist, &w.title, (w.duration_ms / 1000) as u32)).unwrap_or(None);
        match found {
            Some(a) => ids.push(format!("{}_{}", a.owner_id, a.id)),
            None => missing.push(format!("{} — {}", w.artist, w.title)),
        }
        progress(app, i + 1, total, ids.len());
        // VK ограничивает частоту запросов (~3 в секунду).
        tokio::time::sleep(Duration::from_millis(350)).await;
    }
    ids.dedup();
    let mut seen = std::collections::HashSet::new();
    ids.retain(|x| seen.insert(x.clone()));
    if !ids.is_empty() {
        // Повторный перенос — дописываем недостающее в плейлист с тем же названием, а не плодим дубль.
        let existing: Option<AudioPlaylist> = vk_call!(app, vk, vk.client.find_own_playlist(&title)).unwrap_or(None);
        let (pid, have) = match existing {
            Some(p) => {
                let have: Vec<String> = vk_call!(app, vk, vk.client.playlist_ids(p.id)).unwrap_or_default();
                (p.id, have)
            }
            None => {
                let created: AudioPlaylist = vk_call!(app, vk, vk.client.create_playlist(&title))?;
                if let Some(c) = cover.as_deref() {
                    let _ = vk.client.set_playlist_cover(created.id, c).await;
                }
                (created.id, Vec::new())
            }
        };
        let add: Vec<String> = ids.iter().filter(|x| !have.contains(x)).cloned().collect();
        if !add.is_empty() {
            let _: () = vk_call!(app, vk, vk.client.add_to_playlist(pid, &add))?;
        }
    }
    Ok(TransferResult { title, total, added: ids.len(), missing })
}

/// Ищет каждый трек в Яндекс Музыке и складывает найденное в новый плейлист Яндекса `title`.
async fn import_yandex(app: &AppHandle, st: &crate::AppState, title: String, items: Vec<Wanted>) -> R<TransferResult> {
    let total = items.len();
    let mut found = Vec::new();
    let mut missing = Vec::new();
    for (i, w) in items.iter().enumerate() {
        match st.client.find_match(w).await {
            Ok(Some(t)) => found.push(t),
            _ => missing.push(format!("{} — {}", w.artist, w.title)),
        }
        progress(app, i + 1, total, found.len());
        tokio::time::sleep(Duration::from_millis(120)).await;
    }
    let mut seen = std::collections::HashSet::new();
    found.retain(|t| seen.insert(t.id.clone()));
    if !found.is_empty() {
        // Повторный перенос — дописываем в плейлист с тем же названием вместо дубля.
        let mine = st.client.user_playlists().await.unwrap_or_default();
        let (kind, have): (String, Vec<String>) = match mine.into_iter().find(|p| p.title.trim() == title.trim()) {
            Some(p) => {
                let full = st.client.playlist(&p.uid, &p.kind).await.ok();
                let have = full.map(|f| f.tracks.into_iter().filter_map(|i| i.track).map(|t| t.id).collect()).unwrap_or_default();
                (p.kind, have)
            }
            None => (st.client.create_playlist(&title).await.map_err(|e| e.to_string())?.kind, Vec::new()),
        };
        let add: Vec<_> = found.iter().filter(|t| !have.contains(&t.id)).cloned().collect();
        if !add.is_empty() {
            st.client.playlist_add_tracks(&kind, &add).await.map_err(|e| e.to_string())?;
        }
    }
    Ok(TransferResult { title, total, added: found.len(), missing })
}

fn wanted_from_vk(list: &[Audio]) -> Vec<Wanted> {
    list.iter().map(|a| Wanted { artist: a.artist.split(',').next().unwrap_or(&a.artist).trim().to_owned(), title: a.title.clone(), duration_ms: a.duration as u64 * 1000 }).collect()
}

/// Плейлист Яндекса → новый плейлист VK.
#[tauri::command]
pub async fn transfer_to_vk(
    app: AppHandle,
    st: State<'_, crate::AppState>,
    vk: State<'_, VkState>,
    owner: String,
    kind: String,
) -> R<TransferResult> {
    let pl = st.client.playlist(&owner, &kind).await.map_err(|e| e.to_string())?;
    let cover = pl
        .cover
        .as_ref()
        .and_then(|c| c.uri.clone().or_else(|| c.items_uri.first().cloned()))
        .or_else(|| pl.og_image.clone())
        .map(|u| format!("https://{}", u.replace("%%", "400x400")));
    let items = pl
        .tracks
        .into_iter()
        .filter_map(|i| i.track)
        .map(|t| Wanted { artist: t.artists.first().map(|a| a.name.clone()).unwrap_or_default(), title: t.title, duration_ms: t.duration_ms.unwrap_or(0) })
        .collect();
    import_vk(&app, &vk, pl.title, items, cover).await
}

/// Плейлист VK (или «Мои аудиозаписи», если `playlist_id` не задан) → новый плейлист Яндекса.
#[tauri::command]
pub async fn transfer_vk_to_yandex(
    app: AppHandle,
    st: State<'_, crate::AppState>,
    vk: State<'_, VkState>,
    owner_id: i64,
    playlist_id: Option<i64>,
    access_key: Option<String>,
    title: String,
) -> R<TransferResult> {
    let list: Vec<Audio> = match playlist_id {
        Some(pid) => vk_call!(app, vk, vk.client.playlist_audios(owner_id, pid, access_key.as_deref()))?.items,
        None => vk_call!(app, vk, vk.client.all_my_audios(10000))?,
    };
    import_yandex(&app, &st, title, wanted_from_vk(&list)).await
}

#[derive(Serialize)]
pub struct LinkList {
    title: String,
    items: Vec<Wanted>,
}

/// Публичный плейлист или альбом по ссылке Spotify или Apple Music (без входа).
#[tauri::command]
pub async fn link_read(vk: State<'_, VkState>, url: String) -> R<LinkList> {
    let (title, items) = ym_core::import::link_tracks(vk.client.http(), &url).await.map_err(|e| e.to_string())?;
    Ok(LinkList { title, items })
}

/// Список треков (из Spotify или Apple Music) → новый плейлист в Яндексе или VK.
#[tauri::command]
pub async fn import_tracks(
    app: AppHandle,
    st: State<'_, crate::AppState>,
    vk: State<'_, VkState>,
    target: String,
    title: String,
    items: Vec<Wanted>,
) -> R<TransferResult> {
    if target == "vk" {
        import_vk(&app, &vk, title, items, None).await
    } else {
        import_yandex(&app, &st, title, items).await
    }
}

// ---------- вход по QR и коду из приложения VK ----------

/// SVG с QR-кодом текста (рисуем сами, без внешних библиотек на фронтенде).
fn qr_svg(text: &str) -> String {
    let Ok(code) = qrcode::QrCode::new(text.as_bytes()) else { return String::new() };
    let w = code.width();
    let mut svg = format!(
        "<svg xmlns='http://www.w3.org/2000/svg' viewBox='-4 -4 {0} {0}' shape-rendering='crispEdges'><rect x='-4' y='-4' width='{0}' height='{0}' fill='#fff'/><path fill='#000' d='",
        w + 8
    );
    for (i, c) in code.to_colors().iter().enumerate() {
        if *c == qrcode::Color::Dark {
            svg += &format!("M{} {}h1v1h-1z", i % w, i / w);
        }
    }
    svg += "'/></svg>";
    svg
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct QrStart {
    /// Ссылка: на этом же компьютере её можно открыть в браузере, на телефоне — сканировать.
    auth_url: String,
    svg: String,
    /// Состояние входа для проверки (передаётся обратно как есть).
    login: String,
}

/// Начинает вход: VK выдаёт код входа, рисуем его QR-кодом.
#[tauri::command]
pub async fn vk_qr_start(vk: State<'_, VkState>) -> R<QrStart> {
    let q = vk.client.qr_start().await.map_err(err)?;
    let login = serde_json::to_string(&q).map_err(|e| e.to_string())?;
    Ok(QrStart { svg: qr_svg(&q.auth_url), auth_url: q.auth_url, login })
}

/// Статус входа; `code` — 6 цифр из «Запроса входа с нового устройства» в приложении VK.
#[tauri::command]
pub async fn vk_qr_check(app: AppHandle, vk: State<'_, VkState>, login: String, code: Option<String>) -> R<vk_core::QrStatus> {
    let q: vk_core::QrLogin = serde_json::from_str(&login).map_err(|e| e.to_string())?;
    let st = vk.client.qr_check_code(&q, code.as_deref()).await.map_err(err)?;
    if let vk_core::QrStatus::Done { token, user_id } = &st {
        // Срок такого токена VK не сообщает: продлеваем, только если VK его отвергнет.
        vk.save(token, *user_id, 0);
        let _ = app.emit_to("main", "vk-login", ());
    }
    Ok(st)
}
