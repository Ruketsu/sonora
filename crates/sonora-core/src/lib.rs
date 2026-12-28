//! Общая логика Sonora, не зависящая от сервисов и сети:
//! - [`Store`] — SQLite-база: история прослушиваний, граф похожести, кэш локальной библиотеки;
//! - [`wave`] — своя волна по любому набору треков (скачанные, локальные, лайки);
//! - [`library`] — сканирование папок с музыкой и чтение тегов.
//!
//! Используется и ПК-клиентом (Tauri), и Android (через UniFFI-мост).

pub mod dupes;
pub mod export;
pub mod files;
pub mod library;
pub mod smart;
pub mod stats;
mod store;
pub mod wave;

pub use library::LocalTrack;
pub use store::{HistoryItem, Stats, Store};
pub use wave::Candidate;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("база данных: {0}")]
    Db(#[from] rusqlite::Error),
    #[error("файл: {0}")]
    Io(#[from] std::io::Error),
    #[error("{0}")]
    Other(String),
}

pub type Result<T> = std::result::Result<T, Error>;

impl serde::Serialize for Error {
    fn serialize<S: serde::Serializer>(&self, s: S) -> std::result::Result<S::Ok, S::Error> {
        s.serialize_str(&self.to_string())
    }
}

/// Текущее время в секундах Unix.
pub(crate) fn now() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}
