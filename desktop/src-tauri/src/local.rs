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
pub fn history_add(st: State<'_, LocalState>, key: String, track: String) -> R<()> {
    st.store.history_add(&key, &track).map_err(e)
}

#[tauri::command]
pub fn history(st: State<'_, LocalState>, limit: u32) -> R<Vec<sonora_core::HistoryItem>> {
    st.store.history(limit).map_err(e)
}

#[tauri::command]
pub fn history_clear(st: State<'_, LocalState>) -> R<()> {
    st.store.history_clear().map_err(e)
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

// ---------- этап 2: умные плейлисты, статистика, экспорт ----------

use sonora_core::{export, smart, stats};

#[tauri::command]
pub fn smart_apply(st: State<'_, LocalState>, items: Vec<smart::Item>, rules: smart::Rules) -> R<Vec<String>> {
    smart::apply(&st.store, &items, &rules).map_err(e)
}

/// «Сейчас на повторе».
#[tauri::command]
pub fn on_repeat(st: State<'_, LocalState>, days: u32, limit: usize) -> R<Vec<sonora_core::stats::Repeat>> {
    sonora_core::stats::on_repeat(&st.store, days, limit).map_err(e)
}

/// Группы одинаковых треков из разных сервисов.
#[tauri::command(async)]
pub fn dupe_groups(items: Vec<sonora_core::dupes::DupItem>) -> Vec<Vec<usize>> {
    sonora_core::dupes::groups(&items)
}

#[tauri::command]
pub fn smart_presets() -> Vec<smart::Rules> {
    vec![smart::Rules::forgotten(), smart::Rules::never()]
}

/// Для наград питомца: [секунд всего, ночей подряд].
#[tauri::command]
pub fn listened(st: State<'_, LocalState>) -> R<(u64, u32)> {
    st.store.listened().map_err(e)
}

#[tauri::command]
pub fn listen_stats(st: State<'_, LocalState>, items: Vec<smart::Item>) -> R<stats::Summary> {
    stats::summary(&st.store, &items, 10).map_err(e)
}

/// Сохраняет список в файл; `format` — "csv" или "m3u".
#[tauri::command]
pub fn export_list(path: String, format: String, items: Vec<export::ExportItem>) -> R<()> {
    let text = if format == "m3u" { export::to_m3u(&items) } else { export::to_csv(&items) };
    std::fs::write(path, text).map_err(e)
}

/// Читает файл со списком и разбирает строки «что искать».
#[tauri::command]
pub fn import_parse(path: String) -> R<Vec<export::Wanted>> {
    let bytes = std::fs::read(path).map_err(e)?;
    Ok(export::parse_import(&String::from_utf8_lossy(&bytes)))
}

/// Пользовательские настройки этапа 2 (JSON-строки по имени).
#[tauri::command]
pub fn get_setting(st: State<'_, LocalState>, name: String) -> R<Option<String>> {
    st.store.setting(&name).map_err(e)
}

#[tauri::command]
pub fn set_setting(st: State<'_, LocalState>, name: String, value: String) -> R<()> {
    st.store.set_setting(&name, &value).map_err(e)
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
