//! SoundCloud на ПК: поиск, публичные профили и плейлисты, проигрывание (поток → файл в кэше).
//! Вход не нужен. Скачивать треки SoundCloud себе не даём — этого не разрешает сам сервис.

use std::path::PathBuf;
use std::sync::{Arc, Mutex};

use sc_core::{Playlist, Resolved, ScClient, Track};
use tauri::http::{Request, Response};
use tauri::{AppHandle, Manager, State};

use crate::vk::{cached, lock_for, store_cached, Locks};

pub struct ScState {
    client: Arc<ScClient>,
    /// Адрес своего прокси, если включён.
    proxy: Mutex<Option<String>>,
    cache: PathBuf,
    locks: Locks,
}

impl ScState {
    pub fn new(cache: PathBuf, proxy: Option<String>) -> Self {
        let client = ScClient::new();
        let proxy = proxy.filter(|p| !p.is_empty() && client.use_proxy(Some(p)).is_ok());
        Self { client: Arc::new(client), proxy: Mutex::new(proxy), cache, locks: Default::default() }
    }
}

type R<T> = std::result::Result<T, String>;

fn e(e: sc_core::Error) -> String {
    e.to_string()
}

pub const PROXY: &str = "sc_proxy";

/// «адрес:порт» без логина и пароля — для показа.
fn proxy_label(p: &str) -> String {
    let (kind, rest) = p.split_once("://").unwrap_or(("", p));
    let host = rest.rsplit('@').next().unwrap_or(rest);
    format!("{} {host}", if kind == "http" { "HTTP" } else { "SOCKS5" })
}

/// Какой прокси включён сейчас.
#[tauri::command]
pub fn sc_proxy(sc: State<'_, ScState>) -> Option<String> {
    sc.proxy.lock().unwrap().as_deref().map(proxy_label)
}

/// Проверяет, включает и запоминает прокси; пустая строка — выключить.
#[tauri::command]
pub async fn sc_set_proxy(sc: State<'_, ScState>, local: State<'_, crate::local::LocalState>, text: String) -> R<Option<String>> {
    let new = if text.trim().is_empty() {
        sc.client.use_proxy(None).map_err(e)?;
        None
    } else {
        Some(sc.client.connect_proxy(&text).await.map_err(e)?)
    };
    *sc.proxy.lock().unwrap() = new.clone();
    local.store.set_setting(PROXY, new.as_deref().unwrap_or("")).map_err(|e| e.to_string())?;
    Ok(new.as_deref().map(proxy_label))
}

/// Обложки SoundCloud через прокси: scimg://<адрес картинки>.
pub async fn image(app: AppHandle, req: Request<Vec<u8>>) -> Response<Vec<u8>> {
    let url = crate::stream::percent_decode(req.uri().path().trim_start_matches('/'));
    let client = app.state::<ScState>().client.clone();
    match client.image(&url).await {
        Ok((bytes, kind)) => Response::builder().header("content-type", kind).header("cache-control", "max-age=604800").body(bytes),
        Err(_) => Response::builder().status(502).body(Vec::new()),
    }
    .unwrap_or_default()
}

/// Есть ли связь с SoundCloud из этой сети.
#[tauri::command]
pub async fn sc_ping(sc: State<'_, ScState>) -> R<bool> {
    Ok(sc.client.ping().await)
}

#[tauri::command]
pub async fn sc_search(sc: State<'_, ScState>, q: String) -> R<Vec<Track>> {
    sc.client.search(&q).await.map_err(e)
}

#[tauri::command]
pub async fn sc_find(sc: State<'_, ScState>, artist: String, title: String, duration_ms: u64) -> R<Option<Track>> {
    sc.client.find_match(&artist, &title, duration_ms).await.map_err(e)
}

#[tauri::command]
pub async fn sc_search_playlists(sc: State<'_, ScState>, q: String) -> R<Vec<Playlist>> {
    sc.client.search_playlists(&q).await.map_err(e)
}

#[tauri::command]
pub async fn sc_related(sc: State<'_, ScState>, id: String) -> R<Vec<Track>> {
    sc.client.related(&id).await.map_err(e)
}

#[tauri::command]
pub async fn sc_resolve(sc: State<'_, ScState>, link: String) -> R<Resolved> {
    sc.client.resolve(&link).await.map_err(e)
}

#[tauri::command]
pub async fn sc_likes(sc: State<'_, ScState>, user_id: u64) -> R<Vec<Track>> {
    sc.client.likes(user_id, 3000).await.map_err(e)
}

#[tauri::command]
pub async fn sc_playlists(sc: State<'_, ScState>, user_id: u64) -> R<Vec<Playlist>> {
    sc.client.playlists(user_id).await.map_err(e)
}

#[tauri::command]
pub async fn sc_playlist(sc: State<'_, ScState>, id: u64) -> R<Playlist> {
    sc.client.playlist(id).await.map_err(e)
}

/// Файл трека в кэше для плеера («sc:123»).
#[tauri::command]
pub async fn sc_file(app: AppHandle, sc: State<'_, ScState>, id: String) -> R<String> {
    let name: String = id.chars().filter(char::is_ascii_digit).collect();
    let lock = lock_for(&sc.locks, &name);
    let _guard = lock.lock().await;
    let p = match cached(&sc.cache, &name) {
        Some(p) => p,
        None => {
            let (bytes, ext) = sc.client.fetch(&id).await.map_err(e)?;
            store_cached(&sc.cache, &name, ext, &bytes)?
        }
    };
    let _ = app.asset_protocol_scope().allow_file(&p);
    Ok(p.to_string_lossy().into_owned())
}
