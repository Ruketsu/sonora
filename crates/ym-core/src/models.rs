//! Модели ответов API. Всё с `default`, чтобы отсутствующие поля не ломали разбор:
//! API неофициальный и иногда меняет состав полей. Наружу (в UI) отдаём camelCase.

use serde::{Deserialize, Deserializer, Serialize};
use serde_json::Value;

/// Идентификаторы в API приходят то числом, то строкой — приводим к строке.
pub(crate) fn val_to_id(v: &Value) -> String {
    match v {
        Value::String(s) => s.clone(),
        Value::Number(n) => n.to_string(),
        Value::Null => String::new(),
        other => other.to_string(),
    }
}

fn de_id<'de, D: Deserializer<'de>>(d: D) -> Result<String, D::Error> {
    Ok(val_to_id(&Value::deserialize(d)?))
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Cover {
    pub uri: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Artist {
    #[serde(deserialize_with = "de_id")]
    pub id: String,
    pub name: String,
    pub cover: Option<Cover>,
    pub og_image: Option<String>,
    pub genres: Vec<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Album {
    #[serde(deserialize_with = "de_id")]
    pub id: String,
    pub title: String,
    pub version: Option<String>,
    pub year: Option<u32>,
    pub cover_uri: Option<String>,
    pub artists: Vec<Artist>,
    pub track_count: Option<u32>,
    pub genre: Option<String>,
    #[serde(rename = "type")]
    pub kind: Option<String>,
    /// Заполнено только в `/albums/{id}/with-tracks` — диски альбома.
    pub volumes: Option<Vec<Vec<Track>>>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct LyricsInfo {
    pub has_available_sync_lyrics: bool,
    pub has_available_text_lyrics: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Track {
    #[serde(deserialize_with = "de_id")]
    pub id: String,
    pub title: String,
    pub version: Option<String>,
    pub duration_ms: Option<u64>,
    pub artists: Vec<Artist>,
    pub albums: Vec<Album>,
    pub cover_uri: Option<String>,
    pub available: Option<bool>,
    pub content_warning: Option<String>,
    pub lyrics_info: Option<LyricsInfo>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct PlaylistCover {
    #[serde(rename = "type")]
    pub kind: Option<String>,
    pub uri: Option<String>,
    pub items_uri: Vec<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Owner {
    #[serde(deserialize_with = "de_id")]
    pub uid: String,
    pub login: Option<String>,
    pub name: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct PlaylistItem {
    #[serde(deserialize_with = "de_id")]
    pub id: String,
    pub track: Option<Track>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Playlist {
    #[serde(deserialize_with = "de_id")]
    pub uid: String,
    #[serde(deserialize_with = "de_id")]
    pub kind: String,
    pub title: String,
    pub description: Option<String>,
    pub track_count: Option<u32>,
    pub duration_ms: Option<u64>,
    pub cover: Option<PlaylistCover>,
    pub og_image: Option<String>,
    pub owner: Option<Owner>,
    pub playlist_uuid: Option<String>,
    pub tracks: Vec<PlaylistItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Block<T> {
    #[serde(default)]
    pub total: u64,
    #[serde(default)]
    pub results: Vec<T>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct SearchResult {
    pub text: String,
    pub misspell_corrected: bool,
    pub misspell_result: Option<String>,
    /// `{ "type": "track" | "artist" | "album" | "playlist", "result": {...} }`
    pub best: Option<Value>,
    pub tracks: Option<Block<Track>>,
    pub albums: Option<Block<Album>>,
    pub artists: Option<Block<Artist>>,
    pub playlists: Option<Block<Playlist>>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct ArtistBrief {
    pub artist: Artist,
    pub albums: Vec<Album>,
    pub also_albums: Vec<Album>,
    pub popular_tracks: Vec<Track>,
    pub similar_artists: Vec<Artist>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct SequenceItem {
    pub track: Track,
    pub liked: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct StationTracks {
    pub batch_id: String,
    pub sequence: Vec<SequenceItem>,
}

/// Станция радио в упрощённом виде для UI. `id` — «type:tag», например `user:onyourwave`.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct StationInfo {
    pub id: String,
    pub name: String,
    pub icon_uri: Option<String>,
    pub color: Option<String>,
    /// Категория: genre, mood, activity, epoch, local, …
    #[serde(default)]
    pub kind: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Account {
    #[serde(deserialize_with = "de_id")]
    pub uid: String,
    pub login: Option<String>,
    pub display_name: Option<String>,
    pub full_name: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Plus {
    pub has_plus: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct AccountStatus {
    pub account: Account,
    pub plus: Option<Plus>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Lyrics {
    /// true — формат LRC с таймкодами, false — простой текст.
    pub synced: bool,
    pub text: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub(crate) struct DownloadInfo {
    pub codec: String,
    pub bitrate_in_kbps: u32,
    pub download_info_url: String,
    pub preview: bool,
}
