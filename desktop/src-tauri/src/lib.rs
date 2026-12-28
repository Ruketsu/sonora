use std::{
    fs,
    path::PathBuf,
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc,
    },
};

use tauri::{AppHandle, Emitter, Manager, State, WebviewUrl, WebviewWindowBuilder};
use ym_core::*;

mod downloads;
mod local;
mod vk;
mod sc;
mod sp;
mod stream;
mod discord;
mod hotkeys;
use downloads::{Downloaded, Downloads};

pub(crate) struct AppState {
    client: Client,
    token_file: PathBuf,
    /// Последний успешно полученный аккаунт — чтобы открываться без интернета.
    account_file: PathBuf,
    downloads: Downloads,
}

type R<T> = std::result::Result<T, Error>;

fn save_token(st: &AppState, token: Option<&str>) {
    match token {
        Some(t) => {
            if let Some(dir) = st.token_file.parent() {
                let _ = fs::create_dir_all(dir);
            }
            let _ = fs::write(&st.token_file, t);
        }
        None => {
            let _ = fs::remove_file(&st.token_file);
            let _ = fs::remove_file(&st.account_file);
        }
    }
}

fn save_account(st: &AppState, a: &AccountStatus) {
    if let Ok(s) = serde_json::to_string(a) {
        let _ = fs::write(&st.account_file, s);
    }
}

// ---------- вход ----------

/// Текущий аккаунт или None, если не вошли / токен протух.
/// Без сети отдаёт сохранённый аккаунт, чтобы можно было слушать загрузки.
#[tauri::command]
async fn account(st: State<'_, AppState>) -> R<Option<AccountStatus>> {
    if st.client.token().is_none() {
        return Ok(None);
    }
    match st.client.account_status().await {
        Ok(a) => {
            save_account(&st, &a);
            Ok(Some(a))
        }
        Err(Error::Unauthorized(_)) => {
            st.client.set_token(None);
            save_token(&st, None);
            Ok(None)
        }
        Err(e @ Error::Http(_)) => {
            let cached: Option<AccountStatus> =
                fs::read_to_string(&st.account_file).ok().and_then(|s| serde_json::from_str(&s).ok());
            match cached {
                Some(a) => Ok(Some(a)),
                None => Err(e),
            }
        }
        Err(e) => Err(e),
    }
}

/// Принимает токен или целиком ссылку редиректа с `#access_token=`.
#[tauri::command]
async fn login_with_token(st: State<'_, AppState>, token: String) -> R<AccountStatus> {
    let token = token_from_url(&token).unwrap_or_else(|| token.trim().to_owned());
    st.client.set_token(Some(token.clone()));
    match st.client.account_status().await {
        Ok(a) => {
            save_token(&st, Some(&token));
            save_account(&st, &a);
            Ok(a)
        }
        Err(e) => {
            st.client.set_token(None);
            Err(e)
        }
    }
}

/// Открывает окно с официальной страницей входа Яндекса. Пароль вводится только там;
/// приложение перехватывает лишь редирект с токеном и шлёт его в главное окно.
///
/// Команда обязательно async: на Windows окно, созданное из синхронной команды,
/// зависает и остаётся белым (ограничение WebView2 в Tauri 2).
#[tauri::command]
async fn open_login_window(app: AppHandle) -> std::result::Result<(), String> {
    if let Some(w) = app.get_webview_window("auth") {
        let _ = w.set_focus();
        return Ok(());
    }
    let url = auth_url().parse().map_err(|e| format!("{e}"))?;
    let sent = Arc::new(AtomicBool::new(false));

    // Токен может прийти и в событии навигации, и в событии загрузки страницы —
    // отправляем его в главное окно только один раз.
    let deliver = {
        let app = app.clone();
        let sent = sent.clone();
        move |token: String| {
            if sent.swap(true, Ordering::SeqCst) {
                return;
            }
            let h = app.clone();
            tauri::async_runtime::spawn(async move {
                let _ = h.emit_to("main", "auth-token", token);
                if let Some(w) = h.get_webview_window("auth") {
                    let _ = w.close();
                }
            });
        }
    };
    let deliver2 = deliver.clone();

    WebviewWindowBuilder::new(&app, "auth", WebviewUrl::External(url))
        .title("Вход в аккаунт Яндекса")
        .inner_size(480.0, 720.0)
        .center()
        .on_navigation(move |url| match token_from_url(url.as_str()) {
            Some(token) => {
                deliver(token);
                false
            }
            None => true,
        })
        .on_page_load(move |_w, payload| {
            if let Some(token) = token_from_url(payload.url().as_str()) {
                deliver2(token);
            }
        })
        .build()
        .map_err(|e| e.to_string())?;
    Ok(())
}

#[tauri::command]
fn logout(st: State<'_, AppState>) {
    st.client.set_token(None);
    save_token(&st, None);
}

// ---------- коллекция ----------

#[tauri::command]
async fn liked_ids(st: State<'_, AppState>) -> R<Vec<String>> {
    st.client.liked_ids().await
}

#[tauri::command]
async fn liked_tracks(st: State<'_, AppState>) -> R<Vec<Track>> {
    st.client.liked_tracks().await
}

/// Тот же трек в Яндексе — для замены недоступного.
#[tauri::command]
async fn ym_find(st: State<'_, AppState>, artist: String, title: String, duration_ms: u64) -> R<Option<Track>> {
    st.client.find_match(&ym_core::import::Wanted { artist, title, duration_ms }).await
}

/// Есть ли интернет: отвечает хотя бы один из сервисов (любым кодом).
#[tauri::command]
async fn net_ok() -> bool {
    let Ok(http) = reqwest::Client::builder().timeout(std::time::Duration::from_secs(4)).build() else { return true };
    for url in ["https://api.music.yandex.net/", "https://vk.com/"] {
        if http.head(url).send().await.is_ok() {
            return true;
        }
    }
    false
}

#[tauri::command]
async fn tracks_by_ids(st: State<'_, AppState>, ids: Vec<String>) -> R<Vec<Track>> {
    st.client.tracks(&ids).await
}

#[tauri::command]
async fn set_track_like(st: State<'_, AppState>, id: String, like: bool) -> R<()> {
    st.client.set_track_like(&id, like).await
}

#[tauri::command]
async fn set_like(st: State<'_, AppState>, kind: String, id: String, like: bool) -> R<()> {
    st.client.set_like(&kind, &id, like).await
}

#[tauri::command]
async fn dislike_track(st: State<'_, AppState>, id: String) -> R<()> {
    st.client.track_dislike(&id).await
}

#[tauri::command]
async fn liked_albums(st: State<'_, AppState>) -> R<Vec<Album>> {
    st.client.liked_albums().await
}

#[tauri::command]
async fn liked_artists(st: State<'_, AppState>) -> R<Vec<Artist>> {
    st.client.liked_artists().await
}

#[tauri::command]
async fn liked_playlists(st: State<'_, AppState>) -> R<Vec<Playlist>> {
    st.client.liked_playlists().await
}

// ---------- плейлисты ----------

#[tauri::command]
async fn my_playlists(st: State<'_, AppState>) -> R<Vec<Playlist>> {
    st.client.user_playlists().await
}

#[tauri::command]
async fn playlist(st: State<'_, AppState>, owner: String, kind: String) -> R<Playlist> {
    st.client.playlist(&owner, &kind).await
}

#[tauri::command]
async fn create_playlist(st: State<'_, AppState>, title: String) -> R<Playlist> {
    st.client.create_playlist(&title).await
}

#[tauri::command]
async fn rename_playlist(st: State<'_, AppState>, kind: String, title: String) -> R<Playlist> {
    st.client.rename_playlist(&kind, &title).await
}

#[tauri::command]
async fn delete_playlist(st: State<'_, AppState>, kind: String) -> R<()> {
    st.client.delete_playlist(&kind).await
}

#[tauri::command]
async fn playlist_add_track(st: State<'_, AppState>, kind: String, track: Track) -> R<Playlist> {
    st.client.playlist_add_track(&kind, &track).await
}

#[tauri::command]
async fn playlist_remove_track(st: State<'_, AppState>, kind: String, index: u32) -> R<Playlist> {
    st.client.playlist_remove_track(&kind, index).await
}

// ---------- каталог ----------

#[tauri::command]
async fn search(st: State<'_, AppState>, text: String, kind: String, page: u32) -> R<SearchResult> {
    st.client.search(&text, &kind, page).await
}

#[tauri::command]
async fn search_suggest(st: State<'_, AppState>, part: String) -> R<Vec<String>> {
    st.client.search_suggest(&part).await
}

#[tauri::command]
async fn album(st: State<'_, AppState>, id: String) -> R<Album> {
    st.client.album(&id).await
}

#[tauri::command]
async fn artist(st: State<'_, AppState>, id: String) -> R<ArtistBrief> {
    st.client.artist(&id).await
}

#[tauri::command]
async fn artist_tracks(st: State<'_, AppState>, id: String, page: u32) -> R<Vec<Track>> {
    st.client.artist_tracks(&id, page).await
}

#[tauri::command]
async fn artist_albums(st: State<'_, AppState>, id: String, page: u32) -> R<Vec<Album>> {
    st.client.artist_albums(&id, page).await
}

#[tauri::command]
async fn similar_tracks(st: State<'_, AppState>, id: String) -> R<Vec<Track>> {
    st.client.similar_tracks(&id).await
}

#[tauri::command]
async fn personal_playlists(st: State<'_, AppState>) -> R<Vec<Playlist>> {
    st.client.personal_playlists().await
}

#[tauri::command]
async fn chart(st: State<'_, AppState>) -> R<Playlist> {
    st.client.chart().await
}

#[tauri::command]
async fn new_releases(st: State<'_, AppState>) -> R<Vec<Album>> {
    st.client.new_releases().await
}

#[tauri::command]
async fn new_playlists(st: State<'_, AppState>) -> R<Vec<Playlist>> {
    st.client.new_playlists().await
}

// ---------- волна ----------

#[tauri::command]
async fn stations(st: State<'_, AppState>) -> R<Vec<StationInfo>> {
    st.client.stations().await
}

#[tauri::command]
async fn stations_all(st: State<'_, AppState>) -> R<Vec<StationInfo>> {
    st.client.stations_all().await
}

#[tauri::command]
async fn station_tracks(st: State<'_, AppState>, station: String, queue: Option<String>) -> R<StationTracks> {
    st.client.station_tracks(&station, queue.as_deref()).await
}

#[tauri::command]
async fn station_feedback(
    st: State<'_, AppState>,
    station: String,
    batch_id: Option<String>,
    kind: String,
    track_id: Option<String>,
    played_seconds: Option<f64>,
) -> R<()> {
    st.client
        .station_feedback(&station, batch_id.as_deref(), &kind, track_id.as_deref(), played_seconds)
        .await
}

// ---------- аудио ----------

#[tauri::command]
async fn track_url(st: State<'_, AppState>, id: String, max_kbps: Option<u32>) -> R<String> {
    st.client.track_url_q(&id, max_kbps.unwrap_or(0)).await
}

#[tauri::command]
async fn lyrics(st: State<'_, AppState>, id: String) -> R<Option<Lyrics>> {
    // Для скачанных треков текст лежит локально — работает и без сети.
    if let Some(l) = st.downloads.get(&id).and_then(|d| d.lyrics) {
        return Ok(Some(l));
    }
    st.client.lyrics(&id).await
}

// ---------- загрузки ----------

#[tauri::command]
fn downloads_list(st: State<'_, AppState>) -> Vec<Downloaded> {
    st.downloads.list()
}

#[tauri::command]
async fn download_track(st: State<'_, AppState>, loc: State<'_, local::LocalState>, track: Track, in_app: Option<bool>) -> R<Downloaded> {
    let id = track.id.clone();
    let d = st.downloads.download(&st.client, track, in_app).await?;
    // Сразу сохраняем похожие — для офлайн-волны по скачанному.
    if loc.store.missing_similar(std::slice::from_ref(&id)).map(|m| !m.is_empty()).unwrap_or(false) {
        if let Ok(list) = st.client.similar_tracks(&id).await {
            let others: Vec<String> = list.into_iter().map(|t| t.id).collect();
            let _ = loc.store.set_similar(&id, &others);
        }
    }
    Ok(d)
}

#[tauri::command]
fn delete_download(st: State<'_, AppState>, id: String) {
    st.downloads.remove(&id);
}

#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
struct DownloadOptions {
    #[serde(flatten)]
    options: downloads::Options,
    /// Действующая папка — для показа.
    current: String,
}

#[tauri::command]
fn download_options(st: State<'_, AppState>) -> DownloadOptions {
    DownloadOptions { options: st.downloads.options(), current: st.downloads.folder().to_string_lossy().into_owned() }
}

#[tauri::command]
fn set_download_options(st: State<'_, AppState>, options: downloads::Options) -> std::result::Result<DownloadOptions, String> {
    st.downloads.set_options(options)?;
    Ok(download_options(st))
}

/// Перенести и переименовать уже скачанное по нынешним настройкам: (сделано, не вышло).
#[tauri::command(async)]
fn rearrange_downloads(st: State<'_, AppState>) -> (usize, usize) {
    st.downloads.rearrange()
}

/// Вынести в папку с музыкой то, что застряло внутри приложения: (перенесено, не вышло).
#[tauri::command(async)]
fn unstick_downloads(st: State<'_, AppState>) -> (usize, usize) {
    st.downloads.unstick()
}

/// Сохранить файлом трек, который хранится только в приложении.
#[tauri::command(async)]
fn download_to_device(st: State<'_, AppState>, id: String) -> std::result::Result<Downloaded, String> {
    st.downloads.to_device(&id)
}

fn downloaded_file(st: &AppState, id: &str) -> std::result::Result<String, String> {
    let f = st.downloads.get(id).ok_or("трек не скачан")?.file;
    if std::path::Path::new(&f).exists() { Ok(f) } else { Err("Файл не найден: его удалили или перенесли".into()) }
}

/// Показать файл трека в проводнике.
#[tauri::command]
fn reveal_download(st: State<'_, AppState>, id: String) -> std::result::Result<(), String> {
    let f = downloaded_file(&st, &id)?;
    #[cfg(windows)]
    let r = {
        use std::os::windows::process::CommandExt;
        // Кавычки внутри /select проводник понимает только в таком виде.
        std::process::Command::new("explorer").raw_arg(format!("/select,\"{f}\"")).spawn()
    };
    #[cfg(target_os = "macos")]
    let r = std::process::Command::new("open").args(["-R", &f]).spawn();
    #[cfg(all(unix, not(target_os = "macos")))]
    let r = std::process::Command::new("xdg-open").arg(std::path::Path::new(&f).parent().unwrap_or(std::path::Path::new("/"))).spawn();
    r.map(|_| ()).map_err(|e| e.to_string())
}

/// Положить файл трека в буфер обмена — его можно вставить в чат, письмо или папку.
#[tauri::command(async)]
fn copy_download(st: State<'_, AppState>, id: String) -> std::result::Result<(), String> {
    let f = downloaded_file(&st, &id)?;
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        // Путь передаём через окружение, чтобы имя файла не могло стать командой.
        let ok = std::process::Command::new("powershell")
            .args(["-NoProfile", "-NonInteractive", "-Command", "Set-Clipboard -LiteralPath $env:SONORA_FILE -ErrorAction Stop"])
            .env("SONORA_FILE", &f)
            .creation_flags(0x0800_0000) // без окна консоли
            .status()
            .map_err(|e| e.to_string())?
            .success();
        if ok { Ok(()) } else { Err("Не удалось скопировать файл".into()) }
    }
    #[cfg(not(windows))]
    {
        let _ = f;
        Err("Пока работает только в Windows — воспользуйтесь «Показать файл»".into())
    }
}

/// Открыть папку с музыкой в проводнике.
#[tauri::command]
fn open_downloads_folder(st: State<'_, AppState>) -> std::result::Result<(), String> {
    let dir = st.downloads.folder();
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    #[cfg(windows)]
    let cmd = "explorer";
    #[cfg(target_os = "macos")]
    let cmd = "open";
    #[cfg(all(unix, not(target_os = "macos")))]
    let cmd = "xdg-open";
    std::process::Command::new(cmd).arg(dir).spawn().map(|_| ()).map_err(|e| e.to_string())
}

#[tauri::command]
fn delete_all_downloads(st: State<'_, AppState>) {
    st.downloads.remove_all();
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(tauri_plugin_process::init())
        .plugin(hotkeys::plugin())
        .plugin(tauri_plugin_single_instance::init(|app, _, _| {
            if let Some(w) = app.get_webview_window("main") {
                let _ = w.unminimize();
                let _ = w.set_focus();
            }
        }))
        .register_asynchronous_uri_scheme_protocol("saudio", {
            let http = reqwest::Client::builder().connect_timeout(std::time::Duration::from_secs(15)).build().expect("http");
            move |_ctx, request, responder| {
                let http = http.clone();
                tauri::async_runtime::spawn(async move {
                    responder.respond(stream::handle(http, request).await);
                });
            }
        })
        .register_asynchronous_uri_scheme_protocol("scimg", |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            tauri::async_runtime::spawn(async move { responder.respond(sc::image(app, request).await) });
        })
        .setup(|app| {
            let config = app.path().app_config_dir()?;
            let token_file = config.join("token");
            let account_file = config.join("account.json");
            let downloads = Downloads::load(
                app.path().app_data_dir()?.join("downloads"),
                app.path().audio_dir().or_else(|_| app.path().home_dir().map(|h| h.join("Music")))?.join("Sonora"),
            );
            let client = Client::new();
            if let Ok(t) = fs::read_to_string(&token_file) {
                let t = t.trim();
                if !t.is_empty() {
                    client.set_token(Some(t.to_owned()));
                }
            }
            app.manage(AppState { client, token_file, account_file, downloads });

            let data = app.path().app_data_dir()?;
            let store = sonora_core::Store::open(data.join("sonora.db"))?;
            let store = std::sync::Arc::new(store);
            let saved: Vec<String> = store
                .setting("local_folders")
                .ok()
                .flatten()
                .and_then(|s| serde_json::from_str(&s).ok())
                .unwrap_or_default();
            local::allow_folders(app.handle(), &saved);
            let _ = app.asset_protocol_scope().allow_directory(data.join("covers"), true);
            let sc_proxy = store.setting(sc::PROXY).ok().flatten();
            app.manage(local::LocalState { store, covers: data.join("covers") });
            app.manage(discord::DiscordState::default());
            app.manage(vk::VkState::load(config, data.join("vk_cache")));
            let _ = app.asset_protocol_scope().allow_directory(data.join("vk_cache"), true);
            app.manage(sc::ScState::new(data.join("sc_cache"), sc_proxy));
            let _ = app.asset_protocol_scope().allow_directory(data.join("sc_cache"), true);
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            discord::discord_presence,
            hotkeys::hotkeys_enable,
            hotkeys::mini_toggle,
            vk::transfer_to_vk,
            vk::vk_qr_start,
            vk::vk_qr_check,
            vk::transfer_vk_to_yandex,
            vk::link_read,
            vk::import_tracks,
            account,
            login_with_token,
            open_login_window,
            logout,
            liked_ids,
            ym_find,
            net_ok,
            liked_tracks,
            tracks_by_ids,
            set_track_like,
            set_like,
            dislike_track,
            liked_albums,
            liked_artists,
            liked_playlists,
            my_playlists,
            playlist,
            create_playlist,
            rename_playlist,
            delete_playlist,
            playlist_add_track,
            playlist_remove_track,
            search,
            search_suggest,
            album,
            artist,
            artist_tracks,
            artist_albums,
            similar_tracks,
            personal_playlists,
            chart,
            new_releases,
            new_playlists,
            stations,
            stations_all,
            station_tracks,
            station_feedback,
            track_url,
            lyrics,
            downloads_list,
            download_track,
            delete_download,
            delete_all_downloads,
            download_options,
            set_download_options,
            rearrange_downloads,
            open_downloads_folder,
            unstick_downloads,
            download_to_device,
            reveal_download,
            copy_download,
            local::record_play,
            local::history_add,
            local::history,
            local::history_clear,
            local::local_folders,
            local::set_local_folders,
            local::local_scan,
            local::wave_next,
            local::similar_backfill,
            local::smart_apply,
            local::smart_presets,
            local::on_repeat,
            local::dupe_groups,
            local::listen_stats,
            local::listened,
            local::export_list,
            local::import_parse,
            local::get_setting,
            local::set_setting,
            vk::vk_account,
            vk::vk_open_login,
            vk::vk_logout,
            vk::vk_my,
            vk::vk_search,
            vk::vk_find,
            vk::vk_playlists,
            vk::vk_playlist,
            vk::vk_catalog,
            vk::vk_mix,
            vk::vk_similar,
            vk::vk_add,
            vk::vk_delete,
            vk::vk_file,
            vk::vk_download,
            sc::sc_ping,
            sc::sc_proxy,
            sc::sc_set_proxy,
            sc::sc_search,
            sc::sc_find,
            sc::sc_search_playlists,
            sc::sc_related,
            sc::sc_resolve,
            sc::sc_likes,
            sc::sc_playlists,
            sc::sc_playlist,
            sc::sc_file,
            sp::sp_start,
            sp::sp_open_login,
            sp::sp_show,
            sp::sp_hide,
            sp::sp_reload,
            sp::sp_call,
            sp::sp_logout,
        ])
        .on_window_event(|w, e| {
            // Скрытое окно Spotify не должно держать приложение после закрытия главного.
            if w.label() == "main" && matches!(e, tauri::WindowEvent::Destroyed) {
                w.app_handle().exit(0);
            }
        })
        .run(tauri::generate_context!())
        .expect("не удалось запустить приложение");
}
