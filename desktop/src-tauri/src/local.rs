//! Команды для вкладки «Локально» и своей волны: история прослушиваний,
//! папки со своей музыкой, подбор следующих треков, граф похожести.

use std::path::PathBuf;
use std::sync::Arc;

use sonora_core::{library, wave, Candidate, LocalTrack, Store};
use tauri::{AppHandle, Manager, State};

use crate::AppState;

type R<T> = Result<T, String>;

fn e(err: impl std::fmt::Display) -> String {
    err.to_string()
}

pub struct LocalState {
    pub store: Arc<Store>,
    pub covers: PathBuf,
}

const FOLDERS: &str = "local_folders";

fn folders(store: &Store) -> Vec<String> {
    store
        .setting(FOLDERS)
        .ok()
        .flatten()
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default()
}

/// Разрешает asset-протоколу отдавать файлы из папок пользователя (для <audio> и обложек).
pub fn allow_folders(app: &AppHandle, list: &[String]) {
    let scope = app.asset_protocol_scope();
    for f in list {
        let _ = scope.allow_directory(f, true);
    }
}

#[tauri::command]
pub fn record_play(st: State<'_, LocalState>, key: String, played_ms: u64, duration_ms: u64) -> R<()> {
    st.store.record_play(&key, played_ms, duration_ms).map_err(e)
}

#[tauri::command]
pub fn local_folders(st: State<'_, LocalState>) -> Vec<String> {
    folders(&st.store)
}

#[tauri::command]
pub fn set_local_folders(app: AppHandle, st: State<'_, LocalState>, list: Vec<String>) -> R<()> {
    let mut list: Vec<String> = list.into_iter().filter(|f| !f.trim().is_empty()).collect();
    list.sort();
    list.dedup();
    allow_folders(&app, &list);
    st.store.set_setting(FOLDERS, &serde_json::to_string(&list).map_err(e)?).map_err(e)
}

/// Сканирование папок (тяжёлое — в отдельном потоке).
#[tauri::command]
pub async fn local_scan(st: State<'_, LocalState>) -> R<Vec<LocalTrack>> {
    let store = st.store.clone();
    let covers = st.covers.clone();
    tauri::async_runtime::spawn_blocking(move || library::scan(&store, &folders(&store), &covers))
        .await
        .map_err(e)?
        .map_err(e)
}

/// Следующие `count` треков своей волны из набора `pool`.
#[tauri::command]
pub fn wave_next(
    st: State<'_, LocalState>,
    pool: Vec<Candidate>,
    seed: Option<String>,
    session: Vec<String>,
    count: usize,
) -> R<Vec<String>> {
    wave::next(&st.store, &pool, seed.as_deref(), &session, count).map_err(e)
}

/// Собирает граф похожести для треков Яндекса, у которых его ещё нет
/// (не больше `limit` за раз). Возвращает, сколько обработано.
#[tauri::command]
pub async fn similar_backfill(
    st: State<'_, LocalState>,
    app: State<'_, AppState>,
    ids: Vec<String>,
    limit: usize,
) -> R<usize> {
    let missing = st.store.missing_similar(&ids).map_err(e)?;
    let mut done = 0;
    for id in missing.into_iter().take(limit) {
        match app.client.similar_tracks(&id).await {
            Ok(list) => {
                let others: Vec<String> = list.into_iter().map(|t| t.id).collect();
                st.store.set_similar(&id, &others).map_err(e)?;
                done += 1;
            }
            Err(ym_core::Error::Http(_)) => break, // нет сети — попробуем в другой раз
            Err(_) => {
                let _ = st.store.set_similar(&id, &[]); // у трека нет похожих — не спрашиваем снова
            }
        }
    }
    Ok(done)
}
