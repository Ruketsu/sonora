//! SoundCloud для Sonora.
//!
//! Вход не нужен: работаем с публичными данными так же, как сайт soundcloud.com, —
//! ключ веб-плеера берём со страницы и обновляем, когда он устаревает.
//! Треки с DRM (encrypted-hls) не играем: помечаем недоступными. Треки, которые
//! SoundCloud отдаёт отрывком (Go+), помечаем `preview`.

use reqwest::Url;
use serde::{de::DeserializeOwned, Serialize};
use serde_json::Value;
use std::sync::RwLock;
use tokio::sync::Mutex;

const API: &str = "https://api-v2.soundcloud.com";
const SITE: &str = "https://soundcloud.com/";
/// Отсюда идёт сам звук — у провайдера может быть закрыт отдельно от сайта.
const MEDIA: &str = "https://playback.media-streaming.soundcloud.cloud/";
/// Там, где SoundCloud закрыт, соединение обычно просто зависает — долго не ждём.
const CONNECT: std::time::Duration = std::time::Duration::from_secs(5);
const UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36";

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("SoundCloud недоступен — в некоторых сетях он открывается только через VPN или прокси")]
    Unreachable,
    #[error("{0}")]
    Proxy(String),
    #[error("SoundCloud: {0}")]
    Api(String),
    #[error("{0}")]
    Stream(#[from] vk_core::Error),
}

pub type Result<T> = std::result::Result<T, Error>;

impl From<reqwest::Error> for Error {
    fn from(e: reqwest::Error) -> Self {
        match e.status() {
            Some(s) if s.as_u16() == 404 => Error::Api("не найдено (возможно, удалено или закрыто)".into()),
            Some(s) if s.as_u16() == 429 => Error::Api("слишком много запросов, попробуйте позже".into()),
            Some(s) => Error::Api(format!("сервер ответил {s}")),
            None if e.is_decode() => Error::Api("не удалось разобрать ответ".into()),
            None => Error::Unreachable,
        }
    }
}

// ---------- модели: поля как у общего Track Sonora ----------

#[derive(Debug, Clone, Default, Serialize)]
pub struct Named {
    pub id: String,
    pub name: String,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Track {
    /// «sc:123».
    pub id: String,
    pub title: String,
    pub duration_ms: u64,
    pub artists: Vec<Named>,
    pub cover_uri: Option<String>,
    pub available: bool,
    pub source: &'static str,
    /// Страница трека на SoundCloud.
    pub link: Option<String>,
    /// Доступен только 30-секундный отрывок.
    pub preview: bool,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Playlist {
    pub id: u64,
    pub title: String,
    pub author: String,
    pub count: u64,
    pub cover: Option<String>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub tracks: Vec<Track>,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct User {
    pub id: u64,
    pub name: String,
    pub avatar: Option<String>,
    pub link: String,
    pub likes: u64,
    pub playlists: u64,
}

/// На что ведёт ссылка.
#[derive(Debug, Clone, Serialize)]
#[serde(tag = "kind", rename_all = "camelCase")]
pub enum Resolved {
    User { user: User },
    Playlist { playlist: Playlist },
    Track { track: Track },
}

fn text(v: &Value, k: &str) -> String {
    v.get(k).and_then(Value::as_str).unwrap_or_default().to_owned()
}

/// Обложка 500×500 вместо 100×100.
fn cover(v: &Value) -> Option<String> {
    let own = v.get("artwork_url").and_then(Value::as_str);
    let user = v.pointer("/user/avatar_url").and_then(Value::as_str);
    own.or(user).map(|u| u.replace("-large.", "-t500x500."))
}

/// Незащищённые варианты потока, лучшие первыми: (адрес, отрывок ли).
fn streams(t: &Value) -> Vec<(String, bool)> {
    let mut out: Vec<(u32, String, bool)> = t
        .pointer("/media/transcodings")
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter_map(|x| {
            let proto = x.pointer("/format/protocol")?.as_str()?;
            if proto != "hls" && proto != "progressive" {
                return None; // cbc-/ctr-encrypted-hls — DRM
            }
            let snipped = x.get("snipped").and_then(Value::as_bool).unwrap_or(false);
            let preset = x.get("preset").and_then(Value::as_str).unwrap_or_default();
            let kbps: u32 = preset.split('_').find_map(|p| p.strip_suffix('k').and_then(|n| n.parse().ok())).unwrap_or(0);
            // Полный трек важнее качества. Полный берём потоком, отрывок — файлом:
            // плеер на телефоне выбирает способ по `preview` ещё до запроса адреса.
            let rank = if snipped { 0 } else { 10_000 } + if (proto == "progressive") == snipped { 5_000 } else { 0 } + kbps;
            Some((rank, x.get("url")?.as_str()?.to_owned(), snipped))
        })
        .collect();
    out.sort_by(|a, b| b.0.cmp(&a.0));
    out.into_iter().map(|(_, u, s)| (u, s)).collect()
}

/// Трек из ответа API; `None` — заглушка (в плейлистах у части треков есть только id).
fn track(t: &Value) -> Option<Track> {
    let id = t.get("id")?.as_u64()?;
    let title = t.get("title")?.as_str()?.to_owned();
    let s = streams(t);
    // Издатель указывает настоящего исполнителя, иначе — имя профиля.
    let artist = t
        .pointer("/publisher_metadata/artist")
        .and_then(Value::as_str)
        .filter(|a| !a.trim().is_empty())
        .or_else(|| t.pointer("/user/username").and_then(Value::as_str))
        .unwrap_or_default();
    Some(Track {
        id: format!("sc:{id}"),
        title,
        duration_ms: t.get("full_duration").and_then(Value::as_u64).filter(|d| *d > 0).or_else(|| t.get("duration").and_then(Value::as_u64)).unwrap_or(0),
        artists: vec![Named { id: String::new(), name: artist.to_owned() }],
        cover_uri: cover(t),
        available: !s.is_empty() && t.get("policy").and_then(Value::as_str) != Some("BLOCK"),
        source: "sc",
        link: t.get("permalink_url").and_then(Value::as_str).map(str::to_owned),
        preview: s.first().is_some_and(|x| x.1),
    })
}

fn playlist(p: &Value) -> Playlist {
    Playlist {
        id: p.get("id").and_then(Value::as_u64).unwrap_or(0),
        title: text(p, "title"),
        author: p.pointer("/user/username").and_then(Value::as_str).unwrap_or_default().to_owned(),
        count: p.get("track_count").and_then(Value::as_u64).unwrap_or(0),
        cover: p
            .get("artwork_url")
            .and_then(Value::as_str)
            .map(|u| u.replace("-large.", "-t500x500."))
            .or_else(|| p.get("tracks").and_then(Value::as_array).and_then(|t| t.iter().find_map(|t| t.get("artwork_url").and_then(|_| cover(t))))),
        tracks: Vec::new(),
    }
}

fn user(u: &Value) -> User {
    User {
        id: u.get("id").and_then(Value::as_u64).unwrap_or(0),
        name: text(u, "username"),
        avatar: u.get("avatar_url").and_then(Value::as_str).map(str::to_owned),
        link: text(u, "permalink_url"),
        likes: u.get("likes_count").and_then(Value::as_u64).unwrap_or(0),
        playlists: u.get("playlist_count").and_then(Value::as_u64).unwrap_or(0),
    }
}

/// Ключ веб-плеера из страницы soundcloud.com.
fn parse_key(html: &str) -> Option<String> {
    let at = html.find("\"hydratable\":\"apiClient\"")?;
    let rest = &html[at..];
    let v = &rest[rest.find("\"id\":\"")? + 6..];
    let id = v.split('"').next()?;
    (id.len() >= 16 && id.chars().all(|c| c.is_ascii_alphanumeric())).then(|| id.to_owned())
}

/// Только ссылки самого SoundCloud; можно без https и просто имя профиля.
fn clean_link(input: &str) -> Result<Url> {
    let s = input.trim();
    let full = if s.starts_with("http://") || s.starts_with("https://") {
        s.to_owned()
    } else if s.contains("soundcloud.com") {
        format!("https://{s}")
    } else {
        format!("{SITE}{}", s.trim_start_matches('@'))
    };
    let mut u = Url::parse(&full).map_err(|_| Error::Api("это не похоже на ссылку".into()))?;
    let host = u.host_str().unwrap_or_default().to_owned();
    if host != "soundcloud.com" && !host.ends_with(".soundcloud.com") {
        return Err(Error::Api("нужна ссылка на soundcloud.com".into()));
    }
    let _ = u.set_scheme("https");
    u.set_fragment(None);
    Ok(u)
}

fn digits(id: &str) -> Result<&str> {
    let n = id.trim_start_matches("sc:");
    if n.is_empty() || !n.chars().all(|c| c.is_ascii_digit()) {
        return Err(Error::Api("неверный id трека".into()));
    }
    Ok(n)
}

/// На SoundCloud исполнитель часто записан в названии («Артист - Трек»), а автор — канал.
fn best_match(found: Vec<Track>, artist: &str, title: &str, duration_ms: u64) -> Option<Track> {
    let score = |t: &Track| {
        let uploader = t.artists.first().map(|a| a.name.clone()).unwrap_or_default();
        let mut forms = vec![(uploader, t.title.clone())];
        if let Some((a, n)) = t.title.split_once(" - ") {
            forms.push((a.to_owned(), n.to_owned()));
        }
        forms
            .into_iter()
            .filter_map(|(artist_, title_)| {
                let a = vk_core::Audio { artist: artist_, title: title_, duration: (t.duration_ms / 1000) as u32, ..Default::default() };
                vk_core::transfer::score(&a, artist, title, (duration_ms / 1000) as u32)
            })
            .max()
    };
    found.into_iter().filter(|t| t.available && !t.preview && !vk_core::transfer::other_version(&t.title, title)).filter_map(|t| score(&t).map(|s| (s, t))).max_by_key(|(s, _)| *s).map(|(_, t)| t)
}

pub struct ScClient {
    http: RwLock<reqwest::Client>,
    key: Mutex<Option<String>>,
}

impl Default for ScClient {
    fn default() -> Self {
        Self::new()
    }
}

fn client(proxy: Option<&str>) -> Result<reqwest::Client> {
    let mut b = reqwest::Client::builder()
        .user_agent(UA)
        .gzip(true)
        .connect_timeout(CONNECT)
        .read_timeout(std::time::Duration::from_secs(12));
    if let Some(p) = proxy {
        // socks5h: имена сайтов узнаёт сам прокси — у провайдера они могут быть подменены.
        let p = p.replacen("socks5://", "socks5h://", 1);
        b = b.proxy(reqwest::Proxy::all(p).map_err(|_| Error::Proxy(BAD_PROXY.into()))?);
    }
    b.build().map_err(|_| Error::Proxy(BAD_PROXY.into()))
}

const BAD_PROXY: &str = "Не похоже на адрес прокси. Нужен вид «адрес:порт» или «socks5://логин:пароль@адрес:порт»";

/// Разбирает прокси в любом ходовом виде: «хост:порт», «хост:порт:логин:пароль», «логин:пароль@хост:порт»,
/// с http:// или socks5:// впереди. Возвращает полные адреса; если вид не указан — оба варианта.
pub fn parse_proxy(text: &str) -> Result<Vec<String>> {
    let t = text.trim();
    let bad = || Error::Proxy(BAD_PROXY.into());
    let low = t.to_lowercase();
    if low.starts_with("tg://") || low.contains("t.me/") {
        return Err(Error::Proxy("Это прокси для Telegram — для SoundCloud он не подходит. Нужен HTTP или SOCKS5".into()));
    }
    let (kinds, rest): (&[&str], &str) = match low.split_once("://") {
        None => (&["http", "socks5"], t),
        Some(("http", r)) => (&["http"], &t[t.len() - r.len()..]),
        Some(("socks5" | "socks5h" | "socks", r)) => (&["socks5"], &t[t.len() - r.len()..]),
        Some(_) => return Err(Error::Proxy("Подходят только HTTP и SOCKS5".into())),
    };
    let rest = rest.trim_end_matches('/');
    // «@» может быть и в пароле, поэтому после него должен идти адрес с портом.
    let is_addr = |h: &str| h.rsplit_once(':').is_some_and(|(h, p)| !h.is_empty() && p.parse::<u16>().is_ok());
    let (auth, addr) = match rest.rsplit_once('@').filter(|(_, h)| is_addr(h)) {
        Some((a, h)) => (Some(a.split_once(':').unwrap_or((a, ""))), h.to_owned()),
        None => {
            let p: Vec<&str> = rest.splitn(4, ':').collect();
            match p[..] {
                [h, port, user, pass] if !h.starts_with('[') => (Some((user, pass)), format!("{h}:{port}")),
                _ => (None, rest.to_owned()),
            }
        }
    };
    let (host, port) = addr.rsplit_once(':').ok_or_else(bad)?;
    let port: u16 = port.parse().map_err(|_| bad())?;
    let host_ok = !host.is_empty() && host.chars().all(|c| c.is_ascii_alphanumeric() || ".-_[]:".contains(c));
    if port == 0 || !host_ok {
        return Err(bad());
    }
    let auth = auth.map(|(u, p)| format!("{}:{}@", encode(u), encode(p))).unwrap_or_default();
    Ok(kinds.iter().map(|k| format!("{k}://{auth}{host}:{port}")).collect())
}

/// Процентное кодирование; уже закодированное («%40») не трогает.
fn encode(s: &str) -> String {
    let b = s.as_bytes();
    let hex = |i: usize| b.get(i).is_some_and(u8::is_ascii_hexdigit);
    b.iter()
        .enumerate()
        .map(|(i, &c)| match c {
            b'a'..=b'z' | b'A'..=b'Z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' => (c as char).to_string(),
            b'%' if hex(i + 1) && hex(i + 2) => "%".into(),
            _ => format!("%{c:02X}"),
        })
        .collect()
}

async fn reachable(http: &reqwest::Client, wait: std::time::Duration) -> bool {
    let ok = |url: &'static str| async move {
        // 407 — это ответ самого прокси, а не SoundCloud.
        http.head(url).timeout(wait).send().await.is_ok_and(|r| r.status().as_u16() != 407)
    };
    let (api, media) = tokio::join!(ok(API), ok(MEDIA));
    api && media
}

impl ScClient {
    pub fn new() -> Self {
        Self { http: RwLock::new(client(None).expect("http client")), key: Mutex::new(None) }
    }

    fn http(&self) -> reqwest::Client {
        self.http.read().unwrap().clone()
    }

    /// Прокси, сохранённый раньше (вид — как вернул `connect_proxy`); None — напрямую.
    pub fn use_proxy(&self, proxy: Option<&str>) -> Result<()> {
        *self.http.write().unwrap() = client(proxy)?;
        Ok(())
    }

    /// Проверяет прокси и, если через него открывается SoundCloud, включает. Возвращает полный адрес.
    pub async fn connect_proxy(&self, text: &str) -> Result<String> {
        for p in parse_proxy(text)? {
            let http = client(Some(&p))?;
            if reachable(&http, std::time::Duration::from_secs(10)).await {
                *self.http.write().unwrap() = http;
                return Ok(p);
            }
        }
        Err(Error::Proxy("Через этот прокси SoundCloud не открывается. Проверьте адрес, порт, логин и пароль".into()))
    }

    /// Обложка с серверов SoundCloud — для ПК, когда они доступны только через прокси.
    pub async fn image(&self, url: &str) -> Result<(Vec<u8>, String)> {
        let u = reqwest::Url::parse(url).map_err(|_| Error::Api("плохой адрес обложки".into()))?;
        if u.scheme() != "https" || !u.host_str().is_some_and(|h| h.ends_with(".sndcdn.com")) {
            return Err(Error::Api("чужой адрес обложки".into()));
        }
        let r = self.http().get(u).send().await?.error_for_status()?;
        let kind = r.headers().get("content-type").and_then(|v| v.to_str().ok()).unwrap_or("image/jpeg").to_owned();
        Ok((r.bytes().await?.to_vec(), kind))
    }

    /// Доступен ли SoundCloud из этой сети. Любой ответ сервера — «да», важна только связь.
    pub async fn ping(&self) -> bool {
        reachable(&self.http(), CONNECT).await
    }

    /// Ключ из памяти или со страницы; `stale` — ключ, который только что не подошёл.
    async fn key(&self, stale: Option<&str>) -> Result<String> {
        let mut k = self.key.lock().await;
        if let Some(v) = k.as_ref().filter(|v| Some(v.as_str()) != stale) {
            return Ok(v.clone());
        }
        let html = self.http().get(SITE).send().await?.error_for_status()?.text().await?;
        let v = parse_key(&html).ok_or_else(|| Error::Api("не удалось получить ключ — сайт изменился, нужно обновление Sonora".into()))?;
        *k = Some(v.clone());
        Ok(v)
    }

    /// GET к API; при отказе в доступе один раз обновляет ключ.
    async fn get<T: DeserializeOwned>(&self, url: &str, q: &[(&str, String)]) -> Result<T> {
        let mut key = self.key(None).await?;
        for fresh in [false, true] {
            let r = self.http().get(url).query(q).query(&[("client_id", key.as_str())]).send().await?;
            if !fresh && matches!(r.status().as_u16(), 401 | 403) {
                key = self.key(Some(&key)).await?;
                continue;
            }
            return Ok(r.error_for_status()?.json().await?);
        }
        unreachable!("вторая попытка всегда возвращает результат")
    }

    async fn api(&self, path: &str, q: &[(&str, String)]) -> Result<Value> {
        self.get(&format!("{API}{path}"), q).await
    }

    fn items(v: &Value) -> impl Iterator<Item = &Value> {
        v.get("collection").and_then(Value::as_array).into_iter().flatten()
    }

    pub async fn search(&self, q: &str) -> Result<Vec<Track>> {
        let v = self.api("/search/tracks", &[("q", q.into()), ("limit", "40".into())]).await?;
        Ok(Self::items(&v).filter_map(track).collect())
    }

    /// Тот же трек на SoundCloud — для замены недоступного. Отрывки не подходят.
    pub async fn find_match(&self, artist: &str, title: &str, duration_ms: u64) -> Result<Option<Track>> {
        let clean = vk_core::transfer::normalize(title);
        let found = self.search(&format!("{artist} {}", if clean.is_empty() { title } else { &clean })).await?;
        Ok(best_match(found, artist, title, duration_ms))
    }

    pub async fn search_playlists(&self, q: &str) -> Result<Vec<Playlist>> {
        let v = self.api("/search/playlists", &[("q", q.into()), ("limit", "20".into())]).await?;
        Ok(Self::items(&v).map(playlist).collect())
    }

    /// Похожие — для волны по треку.
    pub async fn related(&self, id: &str) -> Result<Vec<Track>> {
        let v = self.api(&format!("/tracks/{}/related", digits(id)?), &[("limit", "20".into())]).await?;
        Ok(Self::items(&v).filter_map(track).collect())
    }

    /// Профиль, плейлист или трек по ссылке (в том числе короткой on.soundcloud.com).
    pub async fn resolve(&self, link: &str) -> Result<Resolved> {
        let mut u = clean_link(link)?;
        if u.host_str() == Some("on.soundcloud.com") {
            u = clean_link(self.http().get(u).send().await?.url().as_str())?;
        }
        let v = self.api("/resolve", &[("url", u.to_string())]).await?;
        match v.get("kind").and_then(Value::as_str) {
            Some("user") => Ok(Resolved::User { user: user(&v) }),
            Some("playlist") => Ok(Resolved::Playlist { playlist: self.fill(&v).await? }),
            Some("track") => track(&v).map(|track| Resolved::Track { track }).ok_or_else(|| Error::Api("трек недоступен".into())),
            _ => Err(Error::Api("по этой ссылке нет музыки".into())),
        }
    }

    /// Публичные лайки профиля, до `limit`.
    pub async fn likes(&self, user_id: u64, limit: usize) -> Result<Vec<Track>> {
        let mut out = Vec::new();
        let mut v = self.api(&format!("/users/{user_id}/track_likes"), &[("limit", "200".into())]).await?;
        loop {
            out.extend(Self::items(&v).filter_map(|x| x.get("track")).filter_map(track));
            let next = v.get("next_href").and_then(Value::as_str).filter(|n| n.starts_with(API)).map(str::to_owned);
            match next {
                Some(n) if out.len() < limit => v = self.get(&n, &[]).await?,
                _ => break,
            }
        }
        out.truncate(limit);
        Ok(out)
    }

    pub async fn playlists(&self, user_id: u64) -> Result<Vec<Playlist>> {
        let v = self.api(&format!("/users/{user_id}/playlists"), &[("limit", "100".into())]).await?;
        Ok(Self::items(&v).map(playlist).collect())
    }

    pub async fn playlist(&self, id: u64) -> Result<Playlist> {
        let v = self.api(&format!("/playlists/{id}"), &[]).await?;
        self.fill(&v).await
    }

    /// Дополняет плейлист: у большинства треков в ответе есть только id.
    async fn fill(&self, v: &Value) -> Result<Playlist> {
        let mut p = playlist(v);
        let raw = v.get("tracks").and_then(Value::as_array).cloned().unwrap_or_default();
        let mut found: std::collections::HashMap<u64, Track> = Default::default();
        let mut missing = Vec::new();
        for t in &raw {
            let Some(id) = t.get("id").and_then(Value::as_u64) else { continue };
            match track(t) {
                Some(x) => drop(found.insert(id, x)),
                None => missing.push(id.to_string()),
            }
        }
        for chunk in missing.chunks(50) {
            let list = self.api("/tracks", &[("ids", chunk.join(","))]).await?;
            for t in list.as_array().into_iter().flatten() {
                if let (Some(id), Some(x)) = (t.get("id").and_then(Value::as_u64), track(t)) {
                    found.insert(id, x);
                }
            }
        }
        p.tracks = raw.iter().filter_map(|t| t.get("id").and_then(Value::as_u64)).filter_map(|id| found.remove(&id)).collect();
        Ok(p)
    }

    /// Адрес потока (m3u8 или файл). Живёт недолго — запрашивать перед игрой.
    pub async fn stream_url(&self, id: &str) -> Result<String> {
        let t = self.api(&format!("/tracks/{}", digits(id)?), &[]).await?;
        let auth = text(&t, "track_authorization");
        let list = streams(&t);
        if list.is_empty() {
            return Err(Error::Api("трек защищён и играет только на сайте SoundCloud".into()));
        }
        let mut last = Error::Api("нет потока".into());
        // Часть вариантов SoundCloud объявляет, но не отдаёт (404) — идём к следующему.
        for (url, _) in list {
            match self.get::<Value>(&url, &[("track_authorization", auth.clone())]).await {
                Ok(v) => match v.get("url").and_then(Value::as_str) {
                    Some(u) => return Ok(u.to_owned()),
                    None => continue,
                },
                Err(e) => last = e,
            }
        }
        Err(last)
    }

    /// Весь трек в память: для кэша плеера на ПК.
    pub async fn fetch(&self, id: &str) -> Result<(Vec<u8>, &'static str)> {
        let url = self.stream_url(id).await?;
        Ok(vk_core::hls::download(&self.http(), &url).await?)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn tc(preset: &str, proto: &str, snipped: bool) -> Value {
        json!({ "url": format!("https://x/{preset}/{proto}"), "preset": preset, "snipped": snipped, "format": { "protocol": proto } })
    }

    #[test]
    fn picks_best_plain_stream() {
        let t = json!({ "id": 5, "title": "T", "duration": 1000, "policy": "MONETIZE", "user": { "username": "U" },
            "media": { "transcodings": [tc("aac_256k", "ctr-encrypted-hls", false), tc("aac_96k", "hls", false), tc("aac_160k", "hls", false), tc("mp3_1_0", "progressive", true)] } });
        assert_eq!(streams(&t)[0], ("https://x/aac_160k/hls".into(), false));
        let x = track(&t).unwrap();
        assert!(x.available && !x.preview);
        assert_eq!((x.id.as_str(), x.artists[0].name.as_str()), ("sc:5", "U"));
    }

    #[test]
    fn drm_only_is_unavailable_and_snipped_is_preview() {
        let drm = json!({ "id": 1, "title": "D", "media": { "transcodings": [tc("aac_160k", "cbc-encrypted-hls", false)] } });
        assert!(!track(&drm).unwrap().available);
        let cut = json!({ "id": 2, "title": "S", "media": { "transcodings": [tc("mp3_1_0", "progressive", true)] } });
        let c = track(&cut).unwrap();
        assert!(c.available && c.preview);
        assert!(track(&json!({ "id": 3 })).is_none());
    }

    #[test]
    fn links_and_key() {
        assert_eq!(clean_link("@someone").unwrap().as_str(), "https://soundcloud.com/someone");
        assert_eq!(clean_link("m.soundcloud.com/a/b").unwrap().as_str(), "https://m.soundcloud.com/a/b");
        assert!(clean_link("https://evil.example/soundcloud.com").is_err());
        assert!(clean_link("https://notsoundcloud.com/a").is_err());
        assert_eq!(parse_key(r#"x{"hydratable":"apiClient","data":{"id":"abcdefghijklmnop1234","isExpiring":true}}"#).unwrap(), "abcdefghijklmnop1234");
        assert!(digits("sc:12a").is_err());
    }

    #[test]
    fn match_rejects_other_tracks() {
        let t = |a: &str, n: &str, s: u64, preview| Track { title: n.into(), duration_ms: s * 1000, artists: vec![Named { id: String::new(), name: a.into() }], available: true, preview, ..Default::default() };
        let list = || vec![t("канал", "Маяк - Огни", 200, false), t("Маяк", "Огни", 30, true), t("Другой", "Огни", 200, false), t("Маяк", "Огни (live)", 420, false)];
        assert_eq!(best_match(list(), "Маяк", "Огни", 201_000).unwrap().title, "Маяк - Огни");
        assert!(best_match(vec![t("Маяк", "Маяк - Огни (COVER)", 0, false)], "Маяк", "Огни", 0).is_none());
        assert!(best_match(list(), "Прибой", "Огни", 201_000).is_none());
        assert!(best_match(list(), "Маяк", "Берег", 201_000).is_none());
    }

    #[test]
    fn proxy_forms() {
        let p = |s: &str| parse_proxy(s).unwrap();
        assert_eq!(p(" 1.2.3.4:8080 "), ["http://1.2.3.4:8080", "socks5://1.2.3.4:8080"]);
        assert_eq!(p("1.2.3.4:1080:me:p@:ss"), p("me:p%40%3Ass@1.2.3.4:1080"));
        assert_eq!(p("SOCKS5://Me:pA@host.net:1080/"), ["socks5://Me:pA@host.net:1080"]);
        assert_eq!(p("http://h:80"), ["http://h:80"]);
        for bad in ["", "host", "host:0", "host:99999", "https://h:1", "tg://proxy?server=a&port=1", "ho st:80"] {
            assert!(parse_proxy(bad).is_err(), "{bad}");
        }
        for ok in p("me:p%40ss@h:1") {
            assert!(client(Some(&ok)).is_ok());
        }
    }

    /// Живая проверка своего прокси: SC_PROXY="адрес;адрес" cargo test -p sc-core via_proxy -- --ignored
    #[tokio::test]
    #[ignore]
    async fn via_proxy() {
        for p in std::env::var("SC_PROXY").unwrap().split(';') {
            let c = ScClient::new();
            let full = c.connect_proxy(p).await.unwrap();
            let t = c.search("lofi").await.unwrap().into_iter().find(|t| t.cover_uri.is_some()).unwrap();
            let (img, kind) = c.image(t.cover_uri.as_deref().unwrap()).await.unwrap();
            let (audio, _) = c.fetch(&t.id).await.unwrap();
            println!("{full}: обложка {} {kind}, звук {}", img.len(), audio.len());
            assert!(c.connect_proxy(&p.replace("ss@", "xx@")).await.is_err(), "неверный пароль принят");
        }
    }

    /// Закрытая сеть: ответ быстрый и с понятной причиной.
    #[tokio::test]
    async fn blocked_network_is_unreachable() {
        let dead = reqwest::Proxy::all("http://127.0.0.1:9").unwrap();
        let c = ScClient { http: RwLock::new(reqwest::Client::builder().proxy(dead).connect_timeout(CONNECT).build().unwrap()), key: Mutex::new(None) };
        assert!(!c.ping().await);
        assert!(matches!(c.search("x").await, Err(Error::Unreachable)));
    }

    /// Живая проверка: `cargo test -p sc-core -- --ignored --nocapture`.
    #[tokio::test]
    #[ignore]
    async fn live() {
        let c = ScClient::new();
        let t0 = std::time::Instant::now();
        let list = c.search("lofi").await.unwrap();
        assert!(c.ping().await);
        println!("поиск: {} за {:?}, доступно {}", list.len(), t0.elapsed(), list.iter().filter(|t| t.available).count());
        let t = list.iter().find(|t| t.available && !t.preview && t.duration_ms < 400_000).unwrap();
        let t1 = std::time::Instant::now();
        let (b, ext) = c.fetch(&t.id).await.unwrap();
        println!("трек {} мс: {} КБ {ext} за {:?}", t.duration_ms, b.len() / 1024, t1.elapsed());
        if let Ok(p) = std::env::var("SC_OUT") {
            std::fs::write(p, &b).unwrap();
        }
        println!("похожие: {}", c.related(&t.id).await.unwrap().len());
        let Resolved::User { user } = c.resolve("https://soundcloud.com/chillhopdotcom").await.unwrap() else { panic!() };
        println!("лайки: {} из {}", c.likes(user.id, 1000).await.unwrap().len(), user.likes);
        let pl = c.playlists(user.id).await.unwrap();
        let full = c.playlist(pl[0].id).await.unwrap();
        println!("плейлисты: {}, в первом {} из {}", pl.len(), full.tracks.len(), full.count);
        assert!(!full.tracks.is_empty());
    }
}
