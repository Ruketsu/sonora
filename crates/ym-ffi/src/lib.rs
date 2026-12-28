//! Мост ym-core → Kotlin через UniFFI.
//! Данные отдаём JSON-строками (те же поля camelCase, что видит ПК-клиент),
//! на стороне Kotlin их разбирает kotlinx.serialization.

use std::sync::Arc;

use serde::Serialize;
use ym_core::Client;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum YmError {
    /// Токен недействителен — нужно войти заново.
    #[error("{msg}")]
    Unauthorized { msg: String },
    #[error("{msg}")]
    Other { msg: String },
}

impl From<ym_core::Error> for YmError {
    fn from(e: ym_core::Error) -> Self {
        match e {
            ym_core::Error::Unauthorized(_) | ym_core::Error::NoToken => YmError::Unauthorized { msg: e.to_string() },
            other => YmError::Other { msg: other.to_string() },
        }
    }
}

type R = Result<String, YmError>;

fn js<T: Serialize>(v: ym_core::Result<T>) -> R {
    let v = v?;
    serde_json::to_string(&v).map_err(|e| YmError::Other { msg: e.to_string() })
}

// ---------- sonora-core: история, своя волна, локальная библиотека ----------

impl From<sonora_core::Error> for YmError {
    fn from(e: sonora_core::Error) -> Self {
        YmError::Other { msg: e.to_string() }
    }
}

fn parse<T: serde::de::DeserializeOwned>(s: &str) -> Result<T, YmError> {
    serde_json::from_str(s).map_err(|e| YmError::Other { msg: e.to_string() })
}

/// Локальное хранилище Sonora на устройстве (SQLite). Методы синхронные и быстрые,
/// кроме `scan` — его вызывать из фонового потока.
#[derive(uniffi::Object)]
pub struct SonoraStore {
    inner: sonora_core::Store,
}

#[uniffi::export]
impl SonoraStore {
    #[uniffi::constructor]
    pub fn open(path: String) -> Result<Arc<Self>, YmError> {
        Ok(Arc::new(Self { inner: sonora_core::Store::open(path)? }))
    }

    pub fn record_play(&self, key: String, played_ms: u64, duration_ms: u64) -> Result<(), YmError> {
        Ok(self.inner.record_play(&key, played_ms, duration_ms)?)
    }
    /// История треков: повторы подряд склеиваются в одну запись со счётчиком.
    pub fn history_add(&self, key: String, track_json: String) -> Result<(), YmError> {
        Ok(self.inner.history_add(&key, &track_json)?)
    }
    /// JSON-массив {key, track (JSON), at, count}, новые сверху.
    pub fn history(&self, limit: u32) -> R {
        serde_json::to_string(&self.inner.history(limit)?).map_err(|e| YmError::Other { msg: e.to_string() })
    }
    /// «Сейчас на повторе»: JSON-массив {track (JSON), plays}.
    pub fn on_repeat(&self, days: u32, limit: u32) -> R {
        let l = sonora_core::stats::on_repeat(&self.inner, days, limit as usize)?;
        serde_json::to_string(&l).map_err(|e| YmError::Other { msg: e.to_string() })
    }
    pub fn history_clear(&self) -> Result<(), YmError> {
        Ok(self.inner.history_clear()?)
    }

    /// `pool_json` — массив Candidate; возвращает JSON-массив ключей.
    pub fn wave_next(&self, pool_json: String, seed: Option<String>, session_json: String, count: u32) -> R {
        let pool: Vec<sonora_core::Candidate> = parse(&pool_json)?;
        let session: Vec<String> = parse(&session_json)?;
        js(sonora_core::wave::next(&self.inner, &pool, seed.as_deref(), &session, count as usize)
            .map_err(|e| ym_core::Error::Api(e.to_string())))
    }

    pub fn set_similar(&self, key: String, others_json: String) -> Result<(), YmError> {
        let others: Vec<String> = parse(&others_json)?;
        Ok(self.inner.set_similar(&key, &others)?)
    }

    /// Из `keys_json` — ключи, для которых граф похожести ещё не собирался (JSON-массив).
    pub fn missing_similar(&self, keys_json: String) -> R {
        let keys: Vec<String> = parse(&keys_json)?;
        js(self.inner.missing_similar(&keys).map_err(|e| ym_core::Error::Api(e.to_string())))
    }

    /// Сканирует папки (`folders_json` — массив путей), обложки кладёт в `cover_dir`.
    pub fn scan(&self, folders_json: String, cover_dir: String) -> R {
        let folders: Vec<String> = parse(&folders_json)?;
        js(sonora_core::library::scan(&self.inner, &folders, std::path::Path::new(&cover_dir))
            .map_err(|e| ym_core::Error::Api(e.to_string())))
    }

    // ---------- этап 2: умные плейлисты, статистика, экспорт ----------

    /// `items_json` — массив smart::Item, `rules_json` — smart::Rules; возвращает JSON-массив ключей.
    pub fn smart_apply(&self, items_json: String, rules_json: String) -> R {
        let items: Vec<sonora_core::smart::Item> = parse(&items_json)?;
        let rules: sonora_core::smart::Rules = parse(&rules_json)?;
        js(sonora_core::smart::apply(&self.inner, &items, &rules).map_err(|e| ym_core::Error::Api(e.to_string())))
    }

    /// Готовые наборы правил: [«Давно не слушал», «Ещё не слушал»].
    pub fn smart_presets(&self) -> R {
        js(Ok::<_, ym_core::Error>(vec![sonora_core::smart::Rules::forgotten(), sonora_core::smart::Rules::never()]))
    }

    /// Для наград питомца: JSON [секунд всего, ночей подряд].
    pub fn listened(&self) -> R {
        serde_json::to_string(&self.inner.listened()?).map_err(|e| YmError::Other { msg: e.to_string() })
    }
    pub fn listen_stats(&self, items_json: String) -> R {
        let items: Vec<sonora_core::smart::Item> = parse(&items_json)?;
        js(sonora_core::stats::summary(&self.inner, &items, 10).map_err(|e| ym_core::Error::Api(e.to_string())))
    }

    /// Текст файла экспорта; `format` — "csv" или "m3u". Запись — через системный диалог.
    pub fn export_text(&self, format: String, items_json: String) -> Result<String, YmError> {
        let items: Vec<sonora_core::export::ExportItem> = parse(&items_json)?;
        Ok(if format == "m3u" { sonora_core::export::to_m3u(&items) } else { sonora_core::export::to_csv(&items) })
    }

    /// Разбор импортируемого списка → JSON-массив {artist, title}.
    pub fn import_parse(&self, text: String) -> R {
        js(Ok::<_, ym_core::Error>(sonora_core::export::parse_import(&text)))
    }

    pub fn setting(&self, name: String) -> Result<Option<String>, YmError> {
        Ok(self.inner.setting(&name)?)
    }

    pub fn set_setting(&self, name: String, value: String) -> Result<(), YmError> {
        Ok(self.inner.set_setting(&name, &value)?)
    }
}

/// QR-код текста: квадрат модулей построчно (true — тёмный). Сторона = sqrt(длины).
#[uniffi::export]
pub fn qr_matrix(text: String) -> Vec<bool> {
    qrcode::QrCode::new(text.as_bytes())
        .map(|c| c.to_colors().into_iter().map(|x| x == qrcode::Color::Dark).collect())
        .unwrap_or_default()
}

#[uniffi::export]
pub fn auth_url() -> String {
    ym_core::auth_url()
}

#[uniffi::export]
pub fn token_from_url(url: String) -> Option<String> {
    ym_core::token_from_url(&url)
}

#[derive(uniffi::Object)]
pub struct YmClient {
    inner: Client,
}

#[uniffi::export(async_runtime = "tokio")]
impl YmClient {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self { inner: Client::new() })
    }

    pub fn set_token(&self, token: Option<String>) {
        self.inner.set_token(token);
    }

    pub fn token(&self) -> Option<String> {
        self.inner.token()
    }

    // ---------- аккаунт ----------
    pub async fn account(&self) -> R {
        js(self.inner.account_status().await)
    }

    // ---------- коллекция ----------
    pub async fn liked_ids(&self) -> R {
        js(self.inner.liked_ids().await)
    }
    pub async fn liked_tracks(&self) -> R {
        js(self.inner.liked_tracks().await)
    }
    /// Треки по id: `ids_json` — JSON-массив строк.
    pub async fn tracks(&self, ids_json: String) -> R {
        let ids: Vec<String> = parse(&ids_json)?;
        js(self.inner.tracks(&ids).await)
    }
    pub async fn set_track_like(&self, id: String, like: bool) -> Result<(), YmError> {
        Ok(self.inner.set_track_like(&id, like).await?)
    }
    pub async fn set_like(&self, kind: String, id: String, like: bool) -> Result<(), YmError> {
        Ok(self.inner.set_like(&kind, &id, like).await?)
    }
    pub async fn dislike_track(&self, id: String) -> Result<(), YmError> {
        Ok(self.inner.track_dislike(&id).await?)
    }
    pub async fn liked_albums(&self) -> R {
        js(self.inner.liked_albums().await)
    }
    pub async fn liked_artists(&self) -> R {
        js(self.inner.liked_artists().await)
    }
    pub async fn liked_playlists(&self) -> R {
        js(self.inner.liked_playlists().await)
    }

    // ---------- плейлисты ----------
    pub async fn my_playlists(&self) -> R {
        js(self.inner.user_playlists().await)
    }
    pub async fn playlist(&self, owner: String, kind: String) -> R {
        js(self.inner.playlist(&owner, &kind).await)
    }
    pub async fn create_playlist(&self, title: String) -> R {
        js(self.inner.create_playlist(&title).await)
    }
    pub async fn rename_playlist(&self, kind: String, title: String) -> R {
        js(self.inner.rename_playlist(&kind, &title).await)
    }
    pub async fn delete_playlist(&self, kind: String) -> Result<(), YmError> {
        Ok(self.inner.delete_playlist(&kind).await?)
    }
    /// Лучшее совпадение трека из другого сервиса (`wanted_json` — {"artist","title","durationMs"}); JSON трека или None.
    pub async fn find_match(&self, wanted_json: String) -> Result<Option<String>, YmError> {
        let w: ym_core::import::Wanted = serde_json::from_str(&wanted_json).map_err(|e| YmError::Other { msg: e.to_string() })?;
        let t = self.inner.find_match(&w).await?;
        Ok(t.map(|t| serde_json::to_string(&t).unwrap_or_default()))
    }

    /// Добавляет треки (JSON-массив) в конец своего плейлиста одним изменением.
    pub async fn playlist_add_tracks(&self, kind: String, tracks_json: String) -> Result<(), YmError> {
        let list: Vec<ym_core::Track> = serde_json::from_str(&tracks_json).map_err(|e| YmError::Other { msg: e.to_string() })?;
        Ok(self.inner.playlist_add_tracks(&kind, &list).await?)
    }

    /// Публичный плейлист или альбом по ссылке Spotify или Apple Music: JSON {"title","items":[Wanted]}.
    pub async fn link_read(&self, url: String) -> R {
        let http = reqwest::Client::new();
        let (title, items) = ym_core::import::link_tracks(&http, &url).await?;
        Ok(serde_json::json!({ "title": title, "items": items }).to_string())
    }

    /// `track_json` — трек в том же JSON-формате, что отдают остальные методы.
    pub async fn playlist_add_track(&self, kind: String, track_json: String) -> R {
        let track: ym_core::Track =
            serde_json::from_str(&track_json).map_err(|e| YmError::Other { msg: e.to_string() })?;
        js(self.inner.playlist_add_track(&kind, &track).await)
    }
    pub async fn playlist_remove_track(&self, kind: String, index: u32) -> R {
        js(self.inner.playlist_remove_track(&kind, index).await)
    }

    // ---------- каталог ----------
    pub async fn search(&self, text: String, kind: String, page: u32) -> R {
        js(self.inner.search(&text, &kind, page).await)
    }
    pub async fn search_suggest(&self, part: String) -> R {
        js(self.inner.search_suggest(&part).await)
    }
    pub async fn album(&self, id: String) -> R {
        js(self.inner.album(&id).await)
    }
    pub async fn artist(&self, id: String) -> R {
        js(self.inner.artist(&id).await)
    }
    pub async fn artist_tracks(&self, id: String, page: u32) -> R {
        js(self.inner.artist_tracks(&id, page).await)
    }
    pub async fn artist_albums(&self, id: String, page: u32) -> R {
        js(self.inner.artist_albums(&id, page).await)
    }
    pub async fn similar_tracks(&self, id: String) -> R {
        js(self.inner.similar_tracks(&id).await)
    }
    pub async fn personal_playlists(&self) -> R {
        js(self.inner.personal_playlists().await)
    }
    pub async fn chart(&self) -> R {
        js(self.inner.chart().await)
    }
    pub async fn new_releases(&self) -> R {
        js(self.inner.new_releases().await)
    }
    pub async fn new_playlists(&self) -> R {
        js(self.inner.new_playlists().await)
    }

    // ---------- волна ----------
    pub async fn stations(&self) -> R {
        js(self.inner.stations().await)
    }
    pub async fn stations_all(&self) -> R {
        js(self.inner.stations_all().await)
    }
    pub async fn station_tracks(&self, station: String, queue: Option<String>) -> R {
        js(self.inner.station_tracks(&station, queue.as_deref()).await)
    }
    pub async fn station_feedback(
        &self,
        station: String,
        batch_id: Option<String>,
        kind: String,
        track_id: Option<String>,
        played_seconds: Option<f64>,
    ) -> Result<(), YmError> {
        Ok(self
            .inner
            .station_feedback(&station, batch_id.as_deref(), &kind, track_id.as_deref(), played_seconds)
            .await?)
    }

    // ---------- аудио ----------
    pub async fn track_url(&self, id: String) -> Result<String, YmError> {
        Ok(self.inner.track_url(&id).await?)
    }
    /// Ссылка на поток с битрейтом не выше `max_kbps` (0 — лучший).
    pub async fn track_url_q(&self, id: String, max_kbps: u32) -> Result<String, YmError> {
        Ok(self.inner.track_url_q(&id, max_kbps).await?)
    }
    pub async fn lyrics(&self, id: String) -> R {
        js(self.inner.lyrics(&id).await)
    }

    // ---------- загрузки ----------
    /// Скачивает трек в `dest_path` (атомарно через .part). Возвращает размер в байтах.
    pub async fn download_track(&self, id: String, dest_path: String) -> Result<u64, YmError> {
        Ok(self.inner.download_track(&id, std::path::Path::new(&dest_path)).await?)
    }
    /// Скачивает произвольный адрес (обложку) в файл.
    pub async fn download_url(&self, url: String, dest_path: String) -> Result<u64, YmError> {
        Ok(self.inner.download_url(&url, std::path::Path::new(&dest_path)).await?)
    }
}

// ---------- файлы скачанного (sonora-core) ----------

/// Группы одинаковых треков: `items_json` — массив DupItem, ответ — массив массивов номеров.
#[uniffi::export]
pub fn dupe_groups(items_json: String) -> R {
    let items: Vec<sonora_core::dupes::DupItem> = parse(&items_json)?;
    serde_json::to_string(&sonora_core::dupes::groups(&items)).map_err(|e| YmError::Other { msg: e.to_string() })
}

/// Имя файла внутри папки загрузок без расширения (может содержать папку исполнителя).
#[uniffi::export]
pub fn file_base_name(artists: String, title: String, pattern: String, by_artist: bool) -> String {
    sonora_core::files::base_name(&artists, &title, sonora_core::files::NamePattern::parse(&pattern), by_artist)
}

/// Записать в файл название, исполнителя, альбом, год и обложку.
#[uniffi::export]
pub fn write_file_tags(path: String, title: String, artists: String, album: Option<String>, year: Option<u32>, cover: Option<String>) -> Result<(), YmError> {
    let cover = cover.map(std::path::PathBuf::from);
    Ok(sonora_core::files::write_tags(std::path::Path::new(&path), &title, &artists, album.as_deref(), year, cover.as_deref())?)
}

// ---------- VK Музыка (vk-core) ----------

impl From<vk_core::Error> for YmError {
    fn from(e: vk_core::Error) -> Self {
        match e {
            vk_core::Error::Auth(_) => YmError::Unauthorized { msg: e.to_string() },
            other => YmError::Other { msg: other.to_string() },
        }
    }
}

fn vjs<T: Serialize>(v: vk_core::Result<T>) -> R {
    let v = v?;
    serde_json::to_string(&v).map_err(|e| YmError::Other { msg: e.to_string() })
}

/// Страница входа VK ID (от имени vk.com) — для WebView.
#[uniffi::export]
pub fn vk_auth_url() -> String {
    vk_core::auth_url()
}

/// `{"token","userId","expiresIn"}` из адреса после входа, иначе None.
#[uniffi::export]
pub fn vk_token_from_url(url: String) -> Option<String> {
    let (token, user_id, exp) = vk_core::token_info_from_url(&url)?;
    Some(serde_json::json!({ "token": token, "userId": user_id, "expiresIn": exp }).to_string())
}

#[derive(uniffi::Object)]
pub struct VkClient {
    inner: vk_core::VkClient,
}

#[uniffi::export(async_runtime = "tokio")]
impl VkClient {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self { inner: vk_core::VkClient::new() })
    }

    pub fn set_token(&self, token: Option<String>, user_id: i64) {
        self.inner.set_token(token, user_id);
    }

    pub async fn me(&self) -> R {
        vjs(self.inner.me().await)
    }

    /// Вход через приложение VK: код входа (JSON QrLogin: authUrl открывает приложение VK).
    pub async fn qr_start(&self) -> R {
        vjs(self.inner.qr_start().await)
    }

    /// Статус входа по коду (JSON QrStatus); при `done` токен уже установлен в клиенте.
    pub async fn qr_check(&self, login_json: String, code: Option<String>) -> R {
        let qr: vk_core::QrLogin = serde_json::from_str(&login_json).map_err(|e| YmError::Other { msg: e.to_string() })?;
        vjs(self.inner.qr_check_code(&qr, code.as_deref()).await)
    }
    pub async fn my(&self, limit: u32) -> R {
        vjs(self.inner.all_my_audios(limit).await)
    }
    pub async fn search(&self, q: String, offset: u32) -> R {
        vjs(self.inner.search(&q, 100, offset).await)
    }
    pub async fn playlists(&self) -> R {
        vjs(self.inner.playlists(200).await)
    }
    pub async fn playlist(&self, owner_id: i64, playlist_id: i64, access_key: Option<String>) -> R {
        vjs(self.inner.playlist_audios(owner_id, playlist_id, access_key.as_deref()).await)
    }
    pub async fn catalog(&self) -> R {
        vjs(self.inner.catalog().await)
    }
    /// Порция VK Микса (волна VK).
    pub async fn mix(&self) -> R {
        vjs(self.inner.mix(10).await)
    }
    /// Похожие на трек («owner_id») — для волны по треку VK.
    pub async fn similar(&self, target: String) -> R {
        vjs(self.inner.recommendations(20, Some(&target)).await.map(|r| r.items))
    }
    /// Лучшее совпадение трека из другого сервиса (JSON Audio) или None.
    pub async fn find_match(&self, artist: String, title: String, duration_s: u32) -> Result<Option<String>, YmError> {
        let a = self.inner.find_match(&artist, &title, duration_s).await?;
        Ok(a.map(|a| serde_json::to_string(&a).unwrap_or_default()))
    }

    /// Новый плейлист; возвращает его id.
    pub async fn create_playlist(&self, title: String) -> Result<i64, YmError> {
        Ok(self.inner.create_playlist(&title).await?.id)
    }

    /// Свой плейлист с таким названием: id или None.
    pub async fn find_own_playlist(&self, title: String) -> Result<Option<i64>, YmError> {
        Ok(self.inner.find_own_playlist(&title).await?.map(|p| p.id))
    }
    /// Id треков своего плейлиста («owner_id_id»).
    pub async fn playlist_ids(&self, playlist_id: i64) -> Result<Vec<String>, YmError> {
        Ok(self.inner.playlist_ids(playlist_id).await?)
    }
    /// Обложка плейлиста по ссылке на картинку.
    pub async fn set_playlist_cover(&self, playlist_id: i64, image_url: String) -> Result<(), YmError> {
        Ok(self.inner.set_playlist_cover(playlist_id, &image_url).await?)
    }

    /// Добавляет треки («owner_id_id») в свой плейлист.
    pub async fn add_to_playlist(&self, playlist_id: i64, ids: Vec<String>) -> Result<(), YmError> {
        Ok(self.inner.add_to_playlist(playlist_id, &ids).await?)
    }

    pub async fn add(&self, owner_id: i64, id: i64, access_key: Option<String>) -> Result<i64, YmError> {
        let a = vk_core::Audio { owner_id, id, access_key, ..Default::default() };
        Ok(self.inner.add(&a).await?)
    }
    pub async fn delete(&self, owner_id: i64, id: i64) -> Result<i64, YmError> {
        let a = vk_core::Audio { owner_id, id, ..Default::default() };
        Ok(self.inner.delete(&a).await?)
    }

    /// Свежая ссылка на поток трека («owner_id_id[_key]»): плеер играет его сразу, не дожидаясь всего файла.
    pub async fn stream_url(&self, full_id: String) -> R {
        let list = self.inner.by_ids(&[full_id]).await?;
        list.into_iter()
            .map(|a| a.url)
            .find(|u| !u.is_empty() && !u.contains("audio_api_unavailable"))
            .ok_or(YmError::Other { msg: "VK не отдал ссылку на трек (возможно, он недоступен)".into() })
    }

    /// User-Agent, с которым VK отдаёт поток.
    pub fn user_agent(&self) -> String {
        self.inner.app().ua().to_owned()
    }

    /// Скачивает трек («owner_id_id[_key]») в `dest_base` + .mp3/.aac; возвращает полный путь.
    pub async fn fetch(&self, full_id: String, dest_base: String) -> Result<String, YmError> {
        for ext in ["mp3", "aac"] {
            let p = format!("{dest_base}.{ext}");
            if std::path::Path::new(&p).exists() {
                return Ok(p);
            }
        }
        // Ссылка VK живёт недолго и привязана к узлу CDN: если поток не скачался,
        // берём у VK новую (часто — с другого узла) и пробуем ещё раз.
        let mut tries = 0;
        let (bytes, ext) = loop {
            let list = self.inner.by_ids(&[full_id.clone()]).await?;
            let url = list
                .into_iter()
                .map(|a| a.url)
                .find(|u| !u.is_empty() && !u.contains("audio_api_unavailable"))
                .ok_or(YmError::Other { msg: "VK не отдал ссылку на трек (возможно, он недоступен)".into() })?;
            match vk_core::hls::download(self.inner.http(), &url).await {
                Ok(v) => break v,
                Err(_) if tries < 1 => tries += 1,
                Err(e) => return Err(e.into()),
            }
        };
        let p = format!("{dest_base}.{ext}");
        if let Some(dir) = std::path::Path::new(&p).parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        // «x.part.mp3», а не «x.mp3.part»: Android 11+ не даёт создать в «Музыке» файл без аудио-расширения.
        let tmp = format!("{dest_base}.part.{ext}");
        std::fs::write(&tmp, bytes).map_err(|e| YmError::Other { msg: e.to_string() })?;
        std::fs::rename(&tmp, &p).map_err(|e| YmError::Other { msg: e.to_string() })?;
        Ok(p)
    }
}

// ---------- SoundCloud (sc-core) ----------

fn sjs<T: Serialize>(v: sc_core::Result<T>) -> R {
    let v = v.map_err(|e| YmError::Other { msg: e.to_string() })?;
    serde_json::to_string(&v).map_err(|e| YmError::Other { msg: e.to_string() })
}

#[derive(uniffi::Object)]
pub struct ScClient {
    inner: sc_core::ScClient,
}

#[uniffi::export(async_runtime = "tokio")]
impl ScClient {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self { inner: sc_core::ScClient::new() })
    }
    pub async fn search(&self, q: String) -> R {
        sjs(self.inner.search(&q).await)
    }
    /// Тот же трек на SoundCloud (JSON или null) — для замены недоступного.
    pub async fn find_match(&self, artist: String, title: String, duration_ms: u64) -> R {
        sjs(self.inner.find_match(&artist, &title, duration_ms).await)
    }
    /// Есть ли связь с SoundCloud из этой сети.
    pub async fn ping(&self) -> bool {
        self.inner.ping().await
    }
    /// Включает сохранённый прокси без проверки; None — напрямую.
    pub fn use_proxy(&self, proxy: Option<String>) {
        let _ = self.inner.use_proxy(proxy.as_deref());
    }
    /// Проверяет прокси и включает его; возвращает полный адрес.
    pub async fn connect_proxy(&self, text: String) -> R {
        self.inner.connect_proxy(&text).await.map_err(|e| YmError::Other { msg: e.to_string() })
    }
    pub async fn search_playlists(&self, q: String) -> R {
        sjs(self.inner.search_playlists(&q).await)
    }
    pub async fn related(&self, id: String) -> R {
        sjs(self.inner.related(&id).await)
    }
    /// Профиль, плейлист или трек по ссылке (JSON с полем kind).
    pub async fn resolve(&self, link: String) -> R {
        sjs(self.inner.resolve(&link).await)
    }
    pub async fn likes(&self, user_id: u64) -> R {
        sjs(self.inner.likes(user_id, 3000).await)
    }
    pub async fn playlists(&self, user_id: u64) -> R {
        sjs(self.inner.playlists(user_id).await)
    }
    pub async fn playlist(&self, id: u64) -> R {
        sjs(self.inner.playlist(id).await)
    }
    pub async fn stream_url(&self, id: String) -> R {
        self.inner.stream_url(&id).await.map_err(|e| YmError::Other { msg: e.to_string() })
    }
}
