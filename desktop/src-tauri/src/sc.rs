//! SoundCloud на ПК: поиск, публичные профили и плейлисты, проигрывание (поток → файл в кэше).
//! Вход не нужен. Скачивать треки SoundCloud себе не даём — этого не разрешает сам сервис.

use std::path::PathBuf;

use sc_core::{Playlist, Resolved, ScClient, Track};
use tauri::{AppHandle, Manager, State};

use crate::vk::{cached, lock_for, store_cached, Locks};

pub struct ScState {
    client: ScClient,
    cache: PathBuf,
    locks: Locks,
}

impl ScState {
    pub fn new(cache: PathBuf) -> Self {
        Self { client: ScClient::new(), cache, locks: Default::default() }
    }
}

type R<T> = std::result::Result<T, String>;

fn e(e: sc_core::Error) -> String {
    e.to_string()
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
