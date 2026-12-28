use std::collections::HashMap;
use std::sync::{Arc, RwLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use base64::Engine as _;
use hmac::{Hmac, Mac};
use md5::{Digest, Md5};
use reqwest::header::{HeaderMap, HeaderValue};
use serde::de::DeserializeOwned;
use serde_json::{json, Value};
use sha2::Sha256;

use crate::models::*;
use crate::{Error, Result};

/// OAuth-клиент официального Android-приложения: после входа Яндекс
/// перенаправляет на `https://music.yandex.ru/#access_token=...`.
pub const CLIENT_ID: &str = "23cabbbdc6cd418abb4b39c32c41195d";
const BASE: &str = "https://api.music.yandex.net";
/// Соль подписи прямой ссылки на mp3 (download-info → get-mp3).
const SIGN_SALT: &str = "XGRlBW9FXlekgbPrRHuSiA";
/// Ключ HMAC для запроса текстов песен.
const LYRICS_KEY: &[u8] = b"p93jhgh689SBReK6ghtw62";

pub fn auth_url() -> String {
    format!("https://oauth.yandex.ru/authorize?response_type=token&client_id={CLIENT_ID}")
}

/// Достаёт `access_token` из адреса редиректа (или из вставленной вручную ссылки).
pub fn token_from_url(url: &str) -> Option<String> {
    let part = url.split_once('#').map(|x| x.1).or_else(|| url.split_once('?').map(|x| x.1))?;
    part.split('&')
        .find_map(|kv| kv.strip_prefix("access_token="))
        .filter(|t| !t.is_empty())
        .map(str::to_owned)
}

#[derive(Default)]
struct Session {
    token: Option<String>,
    uid: Option<String>,
}

/// Клиент API. Дешёво клонируется (внутри Arc), безопасен для разных потоков.
#[derive(Clone)]
pub struct Client {
    http: reqwest::Client,
    session: Arc<RwLock<Session>>,
    /// Сессии «Моей волны» с фильтрами: id станции «wave:…» → radioSessionId.
    waves: Arc<RwLock<std::collections::HashMap<String, String>>>,
}

impl Default for Client {
    fn default() -> Self {
        Self::new()
    }
}

impl Client {
    pub fn new() -> Self {
        let mut h = HeaderMap::new();
        h.insert("X-Yandex-Music-Client", HeaderValue::from_static("YandexMusicAndroid/24023621"));
        h.insert("Accept-Language", HeaderValue::from_static("ru"));
        let http = reqwest::Client::builder()
            .default_headers(h)
            .user_agent("Yandex-Music-API")
            .gzip(true)
            // Зависшее соединение не должно держать загрузку вечно. Ограничиваем «тишину», а не
            // общее время: медленный интернет не рвём.
            .connect_timeout(Duration::from_secs(10))
            .read_timeout(Duration::from_secs(15))
            .build()
            .expect("http client");
        Self { http, session: Default::default(), waves: Default::default() }
    }

    pub fn set_token(&self, token: Option<String>) {
        let mut s = self.session.write().unwrap();
        s.token = token;
        s.uid = None;
    }

    pub fn token(&self) -> Option<String> {
        self.session.read().unwrap().token.clone()
    }

    pub(crate) fn uid(&self) -> Result<String> {
        let s = self.session.read().unwrap();
        if s.token.is_none() {
            return Err(Error::NoToken);
        }
        s.uid.clone().ok_or_else(|| Error::Api("аккаунт ещё не загружен".into()))
    }

    // ---------- транспорт ----------

    async fn send<T: DeserializeOwned>(&self, rb: reqwest::RequestBuilder) -> Result<T> {
        let rb = match self.token() {
            Some(t) => rb.header("Authorization", format!("OAuth {t}")),
            None => rb,
        };
        let resp = rb.send().await?;
        let status = resp.status();
        let text = resp.text().await?;
        let body: Value = match serde_json::from_str(&text) {
            Ok(v) => v,
            Err(_) if !status.is_success() => return Err(Error::Api(format!("HTTP {status}"))),
            Err(e) => return Err(Error::Parse(e.to_string())),
        };
        if let Some(err) = body.get("error").filter(|e| !e.is_null()) {
            let msg = err
                .as_str()
                .or_else(|| err.get("message").and_then(Value::as_str))
                .or_else(|| err.get("name").and_then(Value::as_str))
                .map(str::to_owned)
                .unwrap_or_else(|| err.to_string());
            return Err(if status.as_u16() == 401 || status.as_u16() == 403 {
                Error::Unauthorized(msg)
            } else {
                Error::Api(msg)
            });
        }
        if !status.is_success() {
            return Err(Error::Api(format!("HTTP {status}")));
        }
        let result = body.get("result").cloned().unwrap_or(Value::Null);
        serde_json::from_value(result).map_err(|e| Error::Parse(e.to_string()))
    }

    pub(crate) async fn get<T: DeserializeOwned>(&self, path: &str, q: &[(&str, String)]) -> Result<T> {
        self.send(self.http.get(format!("{BASE}{path}")).query(q)).await
    }

    pub(crate) async fn post_form<T: DeserializeOwned>(&self, path: &str, form: &[(&str, String)]) -> Result<T> {
        self.send(self.http.post(format!("{BASE}{path}")).form(form)).await
    }

    // ---------- аккаунт ----------

    /// Проверяет токен и запоминает uid — его требуют все запросы коллекции.
    pub async fn account_status(&self) -> Result<AccountStatus> {
        let st: AccountStatus = self.get("/account/status", &[]).await?;
        if st.account.uid.is_empty() {
            return Err(Error::Unauthorized("токен не принят".into()));
        }
        self.session.write().unwrap().uid = Some(st.account.uid.clone());
        Ok(st)
    }

    // ---------- треки и коллекция ----------

    pub async fn tracks(&self, ids: &[String]) -> Result<Vec<Track>> {
        let mut out = Vec::with_capacity(ids.len());
        for chunk in ids.chunks(250) {
            let mut part: Vec<Track> = self
                .post_form("/tracks", &[("track-ids", chunk.join(",")), ("with-positions", "false".into())])
                .await?;
            out.append(&mut part);
        }
        Ok(out)
    }

    /// id лайкнутых треков, новые первыми.
    pub async fn liked_ids(&self) -> Result<Vec<String>> {
        let uid = self.uid()?;
        let v: Value = self.get(&format!("/users/{uid}/likes/tracks"), &[]).await?;
        Ok(v.pointer("/library/tracks")
            .and_then(Value::as_array)
            .map(|a| a.iter().filter_map(|t| t.get("id").map(val_to_id)).collect())
            .unwrap_or_default())
    }

    pub async fn liked_tracks(&self) -> Result<Vec<Track>> {
        let ids = self.liked_ids().await?;
        self.tracks(&ids).await
    }

    pub async fn set_track_like(&self, id: &str, like: bool) -> Result<()> {
        let uid = self.uid()?;
        let action = if like { "add-multiple" } else { "remove" };
        let _: Value = self
            .post_form(&format!("/users/{uid}/likes/tracks/{action}"), &[("track-ids", id.to_owned())])
            .await?;
        Ok(())
    }

    /// Лайк/дизлайк альбома, исполнителя или плейлиста (`kind`: album | artist | playlist).
    /// Для плейлиста `id` — «uid:kind» владельца.
    pub async fn set_like(&self, kind: &str, id: &str, like: bool) -> Result<()> {
        let uid = self.uid()?;
        let action = if like { "add-multiple" } else { "remove" };
        let field = format!("{kind}-ids");
        let _: Value = self
            .send(
                self.http
                    .post(format!("{BASE}/users/{uid}/likes/{kind}s/{action}"))
                    .form(&[(field.as_str(), id)]),
            )
            .await?;
        Ok(())
    }

    pub async fn track_dislike(&self, id: &str) -> Result<()> {
        let uid = self.uid()?;
        let _: Value = self
            .post_form(&format!("/users/{uid}/dislikes/tracks/add-multiple"), &[("track-ids", id.to_owned())])
            .await?;
        Ok(())
    }

    pub async fn liked_albums(&self) -> Result<Vec<Album>> {
        let uid = self.uid()?;
        let v: Vec<Value> = self.get(&format!("/users/{uid}/likes/albums"), &[("rich", "true".into())]).await?;
        Ok(v.into_iter()
            .filter_map(|x| x.get("album").cloned())
            .filter_map(|a| serde_json::from_value(a).ok())
            .collect())
    }

    pub async fn liked_artists(&self) -> Result<Vec<Artist>> {
        let uid = self.uid()?;
        let v: Vec<Value> = self
            .get(&format!("/users/{uid}/likes/artists"), &[("with-timestamps", "false".into())])
            .await?;
        Ok(v.into_iter()
            .map(|x| x.get("artist").cloned().unwrap_or(x))
            .filter_map(|a| serde_json::from_value(a).ok())
            .collect())
    }

    pub async fn liked_playlists(&self) -> Result<Vec<Playlist>> {
        let uid = self.uid()?;
        let v: Vec<Value> = self.get(&format!("/users/{uid}/likes/playlists"), &[]).await?;
        Ok(v.into_iter()
            .filter_map(|x| x.get("playlist").cloned())
            .filter_map(|p| serde_json::from_value(p).ok())
            .collect())
    }

    // ---------- плейлисты ----------

    pub async fn user_playlists(&self) -> Result<Vec<Playlist>> {
        let uid = self.uid()?;
        self.get(&format!("/users/{uid}/playlists/list"), &[]).await
    }

    pub async fn playlist(&self, owner: &str, kind: &str) -> Result<Playlist> {
        let mut pl: Playlist = self
            .get(&format!("/users/{owner}/playlists/{kind}"), &[("rich-tracks", "true".into())])
            .await?;
        self.fill_tracks(&mut pl).await?;
        Ok(pl)
    }

    pub async fn create_playlist(&self, title: &str) -> Result<Playlist> {
        let uid = self.uid()?;
        self.post_form(
            &format!("/users/{uid}/playlists/create"),
            &[("title", title.to_owned()), ("visibility", "public".into())],
        )
        .await
    }

    pub async fn delete_playlist(&self, kind: &str) -> Result<()> {
        let uid = self.uid()?;
        let _: Value = self.post_form(&format!("/users/{uid}/playlists/{kind}/delete"), &[]).await?;
        Ok(())
    }

    pub async fn rename_playlist(&self, kind: &str, title: &str) -> Result<Playlist> {
        let uid = self.uid()?;
        self.post_form(&format!("/users/{uid}/playlists/{kind}/name"), &[("value", title.to_owned())])
            .await
    }

    /// Добавляет трек в конец своего плейлиста. Нужна актуальная ревизия плейлиста.
    pub async fn playlist_add_track(&self, kind: &str, track: &Track) -> Result<Playlist> {
        let uid = self.uid()?;
        let pl: Value = self.get(&format!("/users/{uid}/playlists/{kind}"), &[]).await?;
        let revision = pl.get("revision").and_then(Value::as_u64).unwrap_or(1);
        let at = pl.get("trackCount").and_then(Value::as_u64).unwrap_or(0);
        let album_id = track.albums.first().map(|a| a.id.clone()).unwrap_or_default();
        let diff = json!([{ "op": "insert", "at": at, "tracks": [{ "id": track.id, "albumId": album_id }] }]);
        self.post_form(
            &format!("/users/{uid}/playlists/{kind}/change-relative"),
            &[("diff", diff.to_string()), ("revision", revision.to_string())],
        )
        .await
    }

    /// Удаляет из своего плейлиста трек на позиции `index`.
    pub async fn playlist_remove_track(&self, kind: &str, index: u32) -> Result<Playlist> {
        let uid = self.uid()?;
        let pl: Value = self.get(&format!("/users/{uid}/playlists/{kind}"), &[]).await?;
        let revision = pl.get("revision").and_then(Value::as_u64).unwrap_or(1);
        let diff = json!([{ "op": "delete", "from": index, "to": index + 1 }]);
        self.post_form(
            &format!("/users/{uid}/playlists/{kind}/change-relative"),
            &[("diff", diff.to_string()), ("revision", revision.to_string())],
        )
        .await
    }

    /// Догружает полные данные треков, если API отдал в плейлисте только id.
    async fn fill_tracks(&self, pl: &mut Playlist) -> Result<()> {
        let missing: Vec<String> =
            pl.tracks.iter().filter(|i| i.track.is_none() && !i.id.is_empty()).map(|i| i.id.clone()).collect();
        if missing.is_empty() {
            return Ok(());
        }
        let map: HashMap<String, Track> =
            self.tracks(&missing).await?.into_iter().map(|t| (t.id.clone(), t)).collect();
        for it in pl.tracks.iter_mut().filter(|i| i.track.is_none()) {
            let key = it.id.split(':').next().unwrap_or(&it.id);
            it.track = map.get(key).cloned();
        }
        Ok(())
    }

    // ---------- каталог ----------

    /// `kind`: all | track | album | artist | playlist | podcast | podcast_episode
    pub async fn search(&self, text: &str, kind: &str, page: u32) -> Result<SearchResult> {
        self.get(
            "/search",
            &[
                ("text", text.to_owned()),
                ("type", kind.to_owned()),
                ("page", page.to_string()),
                ("nocorrect", "false".into()),
            ],
        )
        .await
    }

    pub async fn search_suggest(&self, part: &str) -> Result<Vec<String>> {
        let v: Value = self.get("/search/suggest", &[("part", part.to_owned())]).await?;
        Ok(v.get("suggestions")
            .and_then(Value::as_array)
            .map(|a| a.iter().filter_map(|s| s.as_str().map(str::to_owned)).collect())
            .unwrap_or_default())
    }

    pub async fn album(&self, id: &str) -> Result<Album> {
        self.get(&format!("/albums/{id}/with-tracks"), &[]).await
    }

    pub async fn artist(&self, id: &str) -> Result<ArtistBrief> {
        self.get(&format!("/artists/{id}/brief-info"), &[]).await
    }

    pub async fn artist_tracks(&self, id: &str, page: u32) -> Result<Vec<Track>> {
        let v: Value = self
            .get(
                &format!("/artists/{id}/tracks"),
                &[("page", page.to_string()), ("page-size", "100".into())],
            )
            .await?;
        Ok(v.get("tracks").cloned().and_then(|t| serde_json::from_value(t).ok()).unwrap_or_default())
    }

    pub async fn artist_albums(&self, id: &str, page: u32) -> Result<Vec<Album>> {
        let v: Value = self
            .get(
                &format!("/artists/{id}/direct-albums"),
                &[("page", page.to_string()), ("page-size", "50".into()), ("sort-by", "year".into())],
            )
            .await?;
        Ok(v.get("albums").cloned().and_then(|t| serde_json::from_value(t).ok()).unwrap_or_default())
    }

    pub async fn similar_tracks(&self, id: &str) -> Result<Vec<Track>> {
        let v: Value = self.get(&format!("/tracks/{id}/similar"), &[]).await?;
        Ok(v.get("similarTracks").cloned().and_then(|t| serde_json::from_value(t).ok()).unwrap_or_default())
    }

    /// Персональные плейлисты: Плейлист дня, Дежавю, Премьера, Тайник и т. п.
    pub async fn personal_playlists(&self) -> Result<Vec<Playlist>> {
        let v: Value = self.get("/landing3", &[("blocks", "personalplaylists".into())]).await?;
        let mut out = Vec::new();
        for b in v.get("blocks").and_then(Value::as_array).into_iter().flatten() {
            for e in b.get("entities").and_then(Value::as_array).into_iter().flatten() {
                if let Some(p) = e.pointer("/data/data") {
                    if let Ok(pl) = serde_json::from_value::<Playlist>(p.clone()) {
                        out.push(pl);
                    }
                }
            }
        }
        Ok(out)
    }

    pub async fn chart(&self) -> Result<Playlist> {
        let v: Value = self.get("/landing3/chart", &[]).await?;
        let mut pl: Playlist = v
            .get("chart")
            .cloned()
            .and_then(|c| serde_json::from_value(c).ok())
            .ok_or_else(|| Error::Parse("нет чарта в ответе".into()))?;
        self.fill_tracks(&mut pl).await?;
        Ok(pl)
    }

    pub async fn new_releases(&self) -> Result<Vec<Album>> {
        let v: Value = self.get("/landing3/new-releases", &[]).await?;
        let ids: Vec<String> = v
            .get("newReleases")
            .and_then(Value::as_array)
            .map(|a| a.iter().take(60).map(val_to_id).collect())
            .unwrap_or_default();
        if ids.is_empty() {
            return Ok(vec![]);
        }
        self.post_form("/albums", &[("album-ids", ids.join(","))]).await
    }

    pub async fn new_playlists(&self) -> Result<Vec<Playlist>> {
        let v: Value = self.get("/landing3/new-playlists", &[]).await?;
        let ids: Vec<String> = v
            .get("newPlaylists")
            .and_then(Value::as_array)
            .map(|a| {
                a.iter()
                    .take(40)
                    .filter_map(|p| Some(format!("{}:{}", val_to_id(p.get("uid")?), val_to_id(p.get("kind")?))))
                    .collect()
            })
            .unwrap_or_default();
        if ids.is_empty() {
            return Ok(vec![]);
        }
        self.post_form("/playlists/list", &[("playlistIds", ids.join(","))]).await
    }

    // ---------- Моя волна / радио ----------

    /// Персональная подборка станций (около десятка).
    pub async fn stations(&self) -> Result<Vec<StationInfo>> {
        let v: Value = self.get("/rotor/stations/dashboard", &[]).await?;
        Ok(parse_stations(v.get("stations")))
    }

    /// Все станции Яндекса: жанры, настроения, занятия, эпохи и т. д.
    pub async fn stations_all(&self) -> Result<Vec<StationInfo>> {
        let v: Value = self.get("/rotor/stations/list", &[("language", "ru".to_string())]).await?;
        Ok(parse_stations(Some(&v)))
    }

    /// Следующая порция треков станции. `queue` — id последнего трека, чтобы не было повторов.
    pub async fn station_tracks(&self, station: &str, queue: Option<&str>) -> Result<StationTracks> {
        if let Some(seeds) = station.strip_prefix("wave:") {
            return self.wave_tracks(station, seeds, queue).await;
        }
        let mut q = vec![("settings2", "true".to_string())];
        if let Some(id) = queue {
            q.push(("queue", id.to_owned()));
        }
        self.get(&format!("/rotor/station/{station}/tracks"), &q).await
    }

    /// «Моя волна» с фильтрами-станциями, как в приложении Яндекса.
    /// `station` — «wave:genre:rock+mood:sad»; без `queue` начинается новая сессия.
    async fn wave_tracks(&self, station: &str, seeds: &str, queue: Option<&str>) -> Result<StationTracks> {
        let existing = self.waves.read().unwrap().get(station).cloned();
        let v: Value = match (existing, queue) {
            (Some(sid), Some(q)) => {
                let body = json!({ "queue": [q], "allowExplicit": true });
                self.send(self.http.post(format!("{BASE}/rotor/session/{sid}/tracks")).json(&body)).await?
            }
            _ => {
                let mut list = vec!["user:onyourwave".to_owned()];
                list.extend(seeds.split('+').filter(|s| !s.is_empty() && *s != "user:onyourwave").map(str::to_owned));
                let body = json!({ "seeds": list, "includeTracksInResponse": true, "includeWaveModel": false });
                let v: Value = self.send(self.http.post(format!("{BASE}/rotor/session/new")).json(&body)).await?;
                if let Some(sid) = v.get("radioSessionId").and_then(Value::as_str) {
                    self.waves.write().unwrap().insert(station.to_owned(), sid.to_owned());
                }
                v
            }
        };
        Ok(StationTracks {
            batch_id: v.get("batchId").and_then(Value::as_str).unwrap_or_default().to_owned(),
            sequence: serde_json::from_value(v.get("sequence").cloned().unwrap_or(Value::Array(vec![])))
                .map_err(|e| Error::Parse(format!("волна: {e}")))?,
        })
    }

    /// Обратная связь станции: radioStarted | trackStarted | trackFinished | skip.
    /// `track_id` — «trackId:albumId». От неё зависят рекомендации волны.
    pub async fn station_feedback(
        &self,
        station: &str,
        batch_id: Option<&str>,
        kind: &str,
        track_id: Option<&str>,
        played_seconds: Option<f64>,
    ) -> Result<()> {
        let mut body = json!({
            "type": kind,
            "timestamp": chrono::Utc::now().to_rfc3339(),
            "from": "desktop_win-radio-user-main",
        });
        if let Some(t) = track_id {
            body["trackId"] = t.into();
        }
        if let Some(p) = played_seconds {
            body["totalPlayedSeconds"] = p.into();
        }
        if station.starts_with("wave:") {
            // Моя волна с фильтрами: обратная связь в её сессию.
            let Some(sid) = self.waves.read().unwrap().get(station).cloned() else { return Ok(()) };
            let mut b = json!({ "event": body });
            if let Some(bid) = batch_id {
                b["batchId"] = bid.into();
            }
            let _: Value = self.send(self.http.post(format!("{BASE}/rotor/session/{sid}/feedback")).json(&b)).await?;
            return Ok(());
        }
        let mut rb = self.http.post(format!("{BASE}/rotor/station/{station}/feedback")).json(&body);
        if let Some(b) = batch_id {
            rb = rb.query(&[("batch-id", b)]);
        }
        let _: Value = self.send(rb).await?;
        Ok(())
    }

    // ---------- аудио и тексты ----------

    /// Прямая ссылка на mp3 лучшего доступного качества.
    /// Без подписки Плюс API отдаёт только 30-секундный фрагмент.
    pub async fn track_url(&self, id: &str) -> Result<String> {
        self.track_url_q(id, 0).await
    }

    /// Ссылка на поток с битрейтом не выше `max_kbps` (0 — лучший доступный).
    /// Если ниже нет — самый низкий из доступных.
    pub async fn track_url_q(&self, id: &str, max_kbps: u32) -> Result<String> {
        let tid = id.split(':').next().unwrap_or(id);
        let infos: Vec<DownloadInfo> = self.get(&format!("/tracks/{tid}/download-info"), &[]).await?;
        let fits = |i: &&DownloadInfo| max_kbps == 0 || i.bitrate_in_kbps as u32 <= max_kbps;
        let mp3 = || infos.iter().filter(|i| i.codec == "mp3");
        let best = mp3()
            .filter(fits)
            .max_by_key(|i| (!i.preview, i.bitrate_in_kbps))
            .or_else(|| mp3().min_by_key(|i| (i.preview, i.bitrate_in_kbps)).filter(|_| max_kbps > 0))
            .or_else(|| mp3().max_by_key(|i| (!i.preview, i.bitrate_in_kbps)))
            .or_else(|| infos.iter().max_by_key(|i| (!i.preview, i.bitrate_in_kbps)))
            .ok_or_else(|| Error::Api("трек недоступен для прослушивания".into()))?;

        let xml = self.http.get(&best.download_info_url).send().await?.text().await?;
        let host = xml_tag(&xml, "host").ok_or_else(|| Error::Parse("download-info: host".into()))?;
        let path = xml_tag(&xml, "path").ok_or_else(|| Error::Parse("download-info: path".into()))?;
        let ts = xml_tag(&xml, "ts").ok_or_else(|| Error::Parse("download-info: ts".into()))?;
        let s = xml_tag(&xml, "s").ok_or_else(|| Error::Parse("download-info: s".into()))?;

        let digest = Md5::digest(format!("{SIGN_SALT}{}{s}", path.trim_start_matches('/')).as_bytes());
        let sign: String = digest.iter().map(|b| format!("{b:02x}")).collect();
        Ok(format!("https://{host}/get-mp3/{sign}/{ts}{path}"))
    }

    /// Скачивает трек в файл `dest` (сначала во временный `.part`, потом переименовывает,
    /// чтобы оборванная загрузка не выглядела готовой). Возвращает размер в байтах.
    pub async fn download_track(&self, id: &str, dest: &std::path::Path) -> Result<u64> {
        let mut tries = 0u32;
        loop {
            // Ссылка живёт недолго, поэтому на каждую попытку берём новую.
            let r = match self.track_url(id).await {
                Ok(url) => self.download_url(&url, dest).await,
                Err(e) => Err(e),
            };
            match r {
                Err(Error::Http(_)) if tries < 1 => {
                    tries += 1;
                    tokio::time::sleep(Duration::from_secs(tries as u64)).await;
                }
                r => return r,
            }
        }
    }

    /// Скачивает произвольный адрес (обложку и т. п.) в файл. Оборвалось или зависло —
    /// продолжает с того же места.
    pub async fn download_url(&self, url: &str, dest: &std::path::Path) -> Result<u64> {
        use std::io::Write;
        if let Some(dir) = dest.parent() {
            std::fs::create_dir_all(dir).map_err(|e| Error::Api(format!("папка загрузок: {e}")))?;
        }
        // Временный файл с тем же расширением в конце («x.part.mp3»): Android 11+ разрешает
        // создавать в общей папке «Музыка» только файлы с аудио-расширением.
        let ext = dest.extension().and_then(|e| e.to_str()).unwrap_or("tmp");
        let part = dest.with_extension(format!("part.{ext}"));
        let io = |e: std::io::Error| Error::Api(format!("запись файла: {e}"));
        let mut file = std::fs::File::create(&part).map_err(io)?;
        let mut size = 0u64;
        let mut tries = 0u32;
        loop {
            match self.pull(url, &mut file, &mut size).await {
                Ok(()) => break,
                // Отказ сервера (ссылка протухла, файла нет) повтором не лечится.
                Err(Error::Http(e)) if tries < 3 && !e.status().is_some_and(|s| s.is_client_error()) => {
                    tries += 1;
                    tokio::time::sleep(Duration::from_millis(400 << tries)).await;
                }
                Err(e) => {
                    drop(file);
                    let _ = std::fs::remove_file(&part);
                    return Err(e);
                }
            }
        }
        file.flush().map_err(io)?;
        drop(file);
        std::fs::rename(&part, dest).map_err(io)?;
        Ok(size)
    }

    /// Одна попытка: дописывает файл, начиная с уже скачанного `size`.
    async fn pull(&self, url: &str, file: &mut std::fs::File, size: &mut u64) -> Result<()> {
        use std::io::{Seek, Write};
        let io = |e: std::io::Error| Error::Api(format!("запись файла: {e}"));
        let mut rb = self.http.get(url);
        if *size > 0 {
            rb = rb.header("Range", format!("bytes={size}-"));
        }
        let mut resp = rb.send().await?.error_for_status()?;
        // Сервер не умеет продолжать и отдал файл целиком — пишем заново.
        if *size > 0 && resp.status() != reqwest::StatusCode::PARTIAL_CONTENT {
            file.set_len(0).map_err(io)?;
            file.rewind().map_err(io)?;
            *size = 0;
        }
        while let Some(chunk) = resp.chunk().await? {
            file.write_all(&chunk).map_err(io)?;
            *size += chunk.len() as u64;
        }
        Ok(())
    }

    /// Текст песни: сначала синхронный LRC, если нет — обычный текст.
    pub async fn lyrics(&self, id: &str) -> Result<Option<Lyrics>> {
        let tid = id.split(':').next().unwrap_or(id);
        for (format, synced) in [("LRC", true), ("TEXT", false)] {
            let ts = SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs().to_string();
            let mut mac = Hmac::<Sha256>::new_from_slice(LYRICS_KEY).expect("hmac key");
            mac.update(format!("{tid}{ts}").as_bytes());
            let sign = base64::engine::general_purpose::STANDARD.encode(mac.finalize().into_bytes());
            let r: Result<Value> = self
                .get(
                    &format!("/tracks/{tid}/lyrics"),
                    &[("format", format.into()), ("timeStamp", ts), ("sign", sign)],
                )
                .await;
            if let Some(url) = r.ok().as_ref().and_then(|v| v.get("downloadUrl")).and_then(Value::as_str) {
                let text = self.http.get(url).send().await?.text().await?;
                return Ok(Some(Lyrics { synced, text }));
            }
        }
        Ok(None)
    }
}

fn xml_tag<'a>(xml: &'a str, tag: &str) -> Option<&'a str> {
    let open = format!("<{tag}>");
    let close = format!("</{tag}>");
    let start = xml.find(&open)? + open.len();
    let end = xml[start..].find(&close)? + start;
    Some(&xml[start..end])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn token_parsing() {
        assert_eq!(
            token_from_url("https://music.yandex.ru/#access_token=abc123&token_type=bearer&expires_in=31536000"),
            Some("abc123".into())
        );
        assert_eq!(token_from_url(&auth_url()), None);
    }

    /// Сервер замолкает на середине файла: загрузка должна продолжиться с того же места.
    #[tokio::test]
    async fn resumes_stalled_download() {
        use std::io::{Read, Write};
        let srv = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/a.mp3", srv.local_addr().unwrap());
        let h = std::thread::spawn(move || {
            let mut keep = Vec::new();
            for i in 0..2 {
                let (mut s, _) = srv.accept().unwrap();
                let mut b = [0u8; 2048];
                let n = s.read(&mut b).unwrap();
                let req = String::from_utf8_lossy(&b[..n]).to_lowercase();
                if i == 0 {
                    s.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nhello").unwrap();
                    keep.push(s); // соединение открыто, но данных больше нет
                } else {
                    assert!(req.contains("range: bytes=5-"), "{req}");
                    s.write_all(b"HTTP/1.1 206 Partial Content\r\nContent-Length: 5\r\n\r\nworld").unwrap();
                }
            }
        });
        let mut c = Client::new();
        c.http = reqwest::Client::builder().no_proxy().read_timeout(Duration::from_millis(300)).build().unwrap();
        let dest = std::env::temp_dir().join(format!("sonora-resume-{}.mp3", std::process::id()));
        assert_eq!(c.download_url(&url, &dest).await.unwrap(), 10);
        assert_eq!(std::fs::read(&dest).unwrap(), b"helloworld");
        let _ = std::fs::remove_file(&dest);
        h.join().unwrap();
    }

    #[test]
    fn xml_parsing() {
        let xml = "<download-info><host>s1.storage.yandex.net</host><path>/rmusic/U2FsdGVk</path><ts>0005f</ts><region>-1</region><s>abcd</s></download-info>";
        assert_eq!(xml_tag(xml, "host"), Some("s1.storage.yandex.net"));
        assert_eq!(xml_tag(xml, "s"), Some("abcd"));
    }
}

fn parse_stations(list: Option<&Value>) -> Vec<StationInfo> {
    list.and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter_map(|s| {
            let st = s.get("station")?;
            let id = st.get("id")?;
            let kind = id.get("type")?.as_str()?;
            Some(StationInfo {
                id: format!("{}:{}", kind, id.get("tag")?.as_str()?),
                name: st.get("name").and_then(Value::as_str).unwrap_or_default().to_owned(),
                icon_uri: st.pointer("/icon/imageUrl").and_then(Value::as_str).map(str::to_owned),
                color: st.pointer("/icon/backgroundColor").and_then(Value::as_str).map(str::to_owned),
                kind: Some(kind.to_owned()),
            })
        })
        .collect()
}
