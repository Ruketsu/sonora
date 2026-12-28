use std::sync::{Arc, RwLock};

use reqwest::header::{HeaderMap, HeaderValue, USER_AGENT};
use serde::de::DeserializeOwned;
use serde::Serialize;
use serde_json::Value;

use crate::models::*;
use crate::{Error, Result};

/// Клиент Kate Mobile — для входа по паролю и через страницу.
const CLIENT_ID: &str = "2685278";
const CLIENT_SECRET: &str = "lxhD8OD7dMsqtXIm5IUY";
const UA: &str = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)";
const API: &str = "https://api.vk.ru/method";
const API_OLD: &str = "https://api.vk.com/method";
const V: &str = "5.199";
/// Веб-клиент vk.com: единственный найденный, чей токен со страницы входа открывает
/// «Мои аудио», поиск и каталог. Токен живёт сутки, продлевается той же страницей.
const WEB_ID: &str = "6287487";
const WEB_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

/// Приложение VK, от имени которого получен токен (от него зависят доступные методы).
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, serde::Deserialize)]
pub enum AppClient {
    /// Сайт vk.com — основной (вход через страницу VK ID).
    #[default]
    Web,
    Kate,
    /// Официальное приложение VK для Android: выдаёт QR-коды для входа.
    VkAndroid,
}

impl AppClient {
    fn id(self) -> &'static str {
        match self {
            AppClient::Web => WEB_ID,
            AppClient::Kate => CLIENT_ID,
            AppClient::VkAndroid => "2274003",
        }
    }
    fn secret(self) -> &'static str {
        match self {
            AppClient::Web => "",
            AppClient::Kate => CLIENT_SECRET,
            AppClient::VkAndroid => "hHbZxrka2uZ6jB1inYsH",
        }
    }
    pub fn ua(self) -> &'static str {
        match self {
            AppClient::Web => WEB_UA,
            AppClient::Kate => UA,
            AppClient::VkAndroid => "VKAndroidApp/8.52-14102 (Android 13; SDK 33; arm64-v8a; Sonora; ru; 2400x1080)",
        }
    }
}

/// Начатый вход по QR: `auth_url` нужно показать QR-кодом (или открыть на телефоне).
#[derive(Debug, Clone, Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct QrLogin {
    pub auth_url: String,
    pub auth_hash: String,
    /// Короткий код: VK ID присылает его на телефон для сверки («вход с нового устройства»).
    pub auth_code: String,
    pub expires_in: u64,
    anon: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(tag = "status", rename_all = "camelCase")]
pub enum QrStatus {
    Waiting,
    /// Код отсканирован, ждём подтверждения на телефоне.
    Scanned,
    /// VK ID прислал на телефон 6 цифр «Запрос входа с нового устройства» — их нужно ввести здесь.
    NeedCode,
    #[serde(rename_all = "camelCase")]
    Done { token: String, user_id: i64 },
    Expired,
    /// Неизвестный ответ (для диагностики — без значений токенов).
    Other { info: String },
}

/// Страница входа VK (OAuth, implicit flow) для того же клиента Kate Mobile.
/// Пользователь входит на сайте VK любым способом VK ID; после входа браузер
/// попадает на `oauth.vk.com/blank.html#access_token=…&user_id=…`.
pub fn auth_url() -> String {
    auth_url_for(AppClient::Web)
}

/// Страница входа для конкретного приложения. Без `revoke`: при живой сессии VK
/// страница сразу отдаёт новый токен — так работает тихое продление.
pub fn auth_url_for(app: AppClient) -> String {
    // redirect_uri закодирован: иначе часть браузеров склеивает его с остальными
    // параметрами («blank.html&display…» → 404 без токена).
    format!(
        "https://oauth.vk.ru/authorize?client_id={}&display=page&response_type=token&v={V}&scope=audio%2Coffline&redirect_uri=https%3A%2F%2Foauth.vk.com%2Fblank.html",
        app.id()
    )
}

/// Токен, id пользователя и срок жизни (секунды; 0 — бессрочный) из адреса после входа.
pub fn token_info_from_url(url: &str) -> Option<(String, i64, u64)> {
    let (token, user_id) = token_from_url(url)?;
    let part = url.split_once('#').map(|x| x.1).unwrap_or("");
    let exp = part.split('&').find_map(|kv| kv.strip_prefix("expires_in=")).and_then(|v| v.parse().ok()).unwrap_or(0);
    Some((token, user_id, exp))
}

/// Токен и id пользователя из адреса после входа (или из вставленной ссылки).
pub fn token_from_url(url: &str) -> Option<(String, i64)> {
    let part = url.split_once('#').map(|x| x.1).or_else(|| url.split_once('?').map(|x| x.1))?;
    let get = |name: &str| part.split('&').find_map(|kv| kv.strip_prefix(&format!("{name}=")[..]));
    let token = get("access_token").filter(|t| !t.is_empty())?.to_owned();
    let user_id = get("user_id").and_then(|u| u.parse().ok()).unwrap_or(0);
    Some((token, user_id))
}

/// Результат попытки входа.
#[derive(Debug, Clone, Serialize)]
#[serde(tag = "status", rename_all = "camelCase")]
pub enum LoginResult {
    /// Вход выполнен.
    Ok { token: String, user_id: i64 },
    /// Нужен код двухфакторки: из SMS (`sms`) или приложения-генератора/личных сообщений (`app`).
    #[serde(rename_all = "camelCase")]
    NeedCode { kind: String, phone_mask: Option<String>, validation_sid: Option<String> },
    /// Нужна капча: показать картинку, повторить вход с `captcha_sid` и ответом.
    #[serde(rename_all = "camelCase")]
    NeedCaptcha { sid: String, img: String },
}

#[derive(Default)]
struct Session {
    token: Option<String>,
    user_id: i64,
}

#[derive(Clone)]
pub struct VkClient {
    http: reqwest::Client,
    app: AppClient,
    session: Arc<RwLock<Session>>,
}

impl Default for VkClient {
    fn default() -> Self {
        Self::new()
    }
}

impl VkClient {
    pub fn new() -> Self {
        Self::for_app(AppClient::Web)
    }

    /// Клиент от имени конкретного приложения VK (UA и id должны совпадать с токеном).
    pub fn for_app(app: AppClient) -> Self {
        let mut h = HeaderMap::new();
        h.insert(USER_AGENT, HeaderValue::from_static(app.ua()));
        let http = reqwest::Client::builder()
            .default_headers(h)
            .gzip(true)
            .connect_timeout(std::time::Duration::from_secs(8))
            .read_timeout(std::time::Duration::from_secs(15))
            .build()
            .expect("http client");
        Self { http, app, session: Default::default() }
    }

    pub fn app(&self) -> AppClient {
        self.app
    }

    // ---------- вход по QR ----------

    /// Начинает вход по QR-коду: анонимный токен приложения → auth.getAuthCode.
    pub async fn qr_start(&self) -> Result<QrLogin> {
        let q = [("client_id", self.app.id()), ("client_secret", self.app.secret()), ("v", V)];
        let r: Value = self.http.get("https://oauth.vk.com/get_anonym_token").query(&q).send().await?.json().await?;
        let anon = r
            .get("token")
            .or(r.get("access_token"))
            .and_then(Value::as_str)
            .ok_or_else(|| Error::Auth(format!("VK не выдал анонимный токен: {}", r.get("error").unwrap_or(&r))))?
            .to_owned();
        let q = [("access_token", anon.as_str()), ("client_id", self.app.id()), ("device_name", "Sonora"), ("v", V), ("force_regenerate", "1")];
        let r: Value = self.http.post(format!("{API}/auth.getAuthCode")).form(&q).send().await?.json().await?;
        let resp = r.get("response").ok_or_else(|| Error::Auth(format!("VK не выдал QR-код: {}", r.pointer("/error/error_msg").unwrap_or(&r))))?;
        Ok(QrLogin {
            auth_url: resp.get("auth_url").and_then(Value::as_str).unwrap_or_default().to_owned(),
            auth_hash: resp.get("auth_hash").and_then(Value::as_str).unwrap_or_default().to_owned(),
            auth_code: resp.get("auth_code").map(|c| c.as_str().map(str::to_owned).unwrap_or_else(|| c.to_string())).unwrap_or_default(),
            expires_in: resp.get("expires_in").and_then(Value::as_u64).unwrap_or(120),
            anon,
        })
    }

    /// Проверяет, подтвердил ли пользователь вход на телефоне. При успехе токен запоминается.
    pub async fn qr_check(&self, qr: &QrLogin) -> Result<QrStatus> {
        self.qr_check_code(qr, None).await
    }

    /// То же, но с кодом из уведомления VK ID «Запрос входа с нового устройства»
    /// (VK ждёт его на статусе [`QrStatus::NeedCode`]).
    pub async fn qr_check_code(&self, qr: &QrLogin, code: Option<&str>) -> Result<QrStatus> {
        // 6 цифр из приложения VK («вход с нового устройства») VK принимает отдельным
        // методом auth.validateAuthCode; после него checkAuthCode отдаёт токен.
        if let Some(c) = code.map(|c| c.chars().filter(char::is_ascii_digit).collect::<String>()).filter(|c| !c.is_empty()) {
            let q = [("access_token", qr.anon.as_str()), ("auth_hash", qr.auth_hash.as_str()), ("validation_code", c.as_str()), ("client_id", self.app.id()), ("v", V)];
            let r: Value = self.http.post(format!("{API}/auth.validateAuthCode")).form(&q).send().await?.json().await?;
            if let Some(msg) = r.pointer("/error/error_msg").and_then(Value::as_str) {
                return Ok(QrStatus::Other { info: format!("код не принят: {msg}") });
            }
        }
        let q = [("access_token", qr.anon.as_str()), ("auth_hash", qr.auth_hash.as_str()), ("client_id", self.app.id()), ("v", V)];
        let r: Value = self.http.post(format!("{API}/auth.checkAuthCode")).form(&q).send().await?.json().await?;
        let Some(resp) = r.get("response") else {
            let msg = r.pointer("/error/error_msg").and_then(Value::as_str).unwrap_or("ошибка");
            return Ok(QrStatus::Other { info: msg.to_owned() });
        };
        if let Some(token) = resp.get("access_token").and_then(Value::as_str) {
            let user_id = resp.get("user_id").and_then(Value::as_i64).unwrap_or(0);
            self.set_token(Some(token.to_owned()), user_id);
            return Ok(QrStatus::Done { token: token.to_owned(), user_id });
        }
        let status = resp.get("status").and_then(Value::as_i64).unwrap_or(-1);
        Ok(match status {
            0 => QrStatus::Waiting,
            1 | 2 => QrStatus::Scanned,
            4 => QrStatus::Expired,
            5 => QrStatus::NeedCode,
            _ => QrStatus::Other {
                info: format!(
                    "статус {status}, поля: {}",
                    resp.as_object().map(|o| o.keys().cloned().collect::<Vec<_>>().join(",")).unwrap_or_default()
                ),
            },
        })
    }

    pub fn http(&self) -> &reqwest::Client {
        &self.http
    }

    pub fn set_token(&self, token: Option<String>, user_id: i64) {
        let mut s = self.session.write().unwrap();
        s.token = token;
        s.user_id = user_id;
    }

    pub fn token(&self) -> Option<String> {
        self.session.read().unwrap().token.clone()
    }

    pub fn user_id(&self) -> i64 {
        self.session.read().unwrap().user_id
    }

    // ---------- вход ----------

    /// Вход по логину (телефон/почта) и паролю. Повторный вызов с `code` — после запроса
    /// двухфакторки; с `captcha` — после капчи. При успехе токен запоминается в клиенте.
    pub async fn login(
        &self,
        username: &str,
        password: &str,
        code: Option<&str>,
        captcha: Option<(&str, &str)>,
    ) -> Result<LoginResult> {
        let mut q: Vec<(&str, &str)> = vec![
            ("grant_type", "password"),
            ("client_id", CLIENT_ID),
            ("client_secret", CLIENT_SECRET),
            ("username", username),
            ("password", password),
            ("v", V),
            ("2fa_supported", "1"),
            ("scope", "audio,offline"),
        ];
        if let Some(c) = code {
            q.push(("code", c));
        }
        if let Some((sid, key)) = captcha {
            q.push(("captcha_sid", sid));
            q.push(("captcha_key", key));
        }
        let v: Value = self.http.get("https://oauth.vk.com/token").query(&q).send().await?.json().await?;

        if let Some(token) = v.get("access_token").and_then(Value::as_str) {
            let user_id = v.get("user_id").and_then(Value::as_i64).unwrap_or(0);
            self.set_token(Some(token.to_owned()), user_id);
            return Ok(LoginResult::Ok { token: token.to_owned(), user_id });
        }
        let err = v.get("error").and_then(Value::as_str).unwrap_or("");
        let desc = v.get("error_description").and_then(Value::as_str).unwrap_or(err);
        match err {
            "need_validation" => {
                let vtype = v.get("validation_type").and_then(Value::as_str).unwrap_or("");
                let sid = v.get("validation_sid").and_then(Value::as_str).map(str::to_owned);
                let kind = if vtype.contains("sms") { "sms" } else { "app" };
                if kind == "sms" {
                    if let Some(s) = &sid {
                        // Просим VK прислать SMS (без этого код может не прийти).
                        let _ = self.http.get(format!("{API}/auth.validatePhone")).query(&[("sid", s.as_str()), ("v", V)]).send().await;
                    }
                }
                Ok(LoginResult::NeedCode {
                    kind: kind.into(),
                    phone_mask: v.get("phone_mask").and_then(Value::as_str).map(str::to_owned),
                    validation_sid: sid,
                })
            }
            "need_captcha" => Ok(LoginResult::NeedCaptcha {
                sid: v.get("captcha_sid").and_then(Value::as_str).unwrap_or_default().to_owned(),
                img: v.get("captcha_img").and_then(Value::as_str).unwrap_or_default().to_owned(),
            }),
            "invalid_client" | "invalid_request" => Err(Error::Auth(if desc.is_empty() { "Неверный логин или пароль".into() } else { desc.into() })),
            _ => Err(Error::Auth(if desc.is_empty() { format!("VK отказал во входе: {v}") } else { desc.into() })),
        }
    }

    // ---------- вызов методов ----------

    /// Вызов метода; при «слишком много запросов в секунду» (код 6) ждёт и повторяет.
    pub async fn call<T: DeserializeOwned>(&self, method: &str, params: &[(&str, String)]) -> Result<T> {
        let mut attempt = 0u64;
        loop {
            match self.call_once(method, params).await {
                Err(Error::Api(m)) if m.ends_with("(код 6)") && attempt < 5 => {
                    attempt += 1;
                    tokio::time::sleep(std::time::Duration::from_millis(700 * attempt)).await;
                }
                r => return r,
            }
        }
    }

    async fn call_once<T: DeserializeOwned>(&self, method: &str, params: &[(&str, String)]) -> Result<T> {
        let token = self.token().ok_or_else(|| Error::Auth("не выполнен вход в VK".into()))?;
        let mut q: Vec<(&str, String)> = vec![("access_token", token), ("v", V.into())];
        q.extend(params.iter().cloned());
        // Основной адрес — api.vk.ru: api.vk.com из части сетей в России не отвечает.
        let v: Value = match self.http.post(format!("{API}/{method}")).form(&q).send().await {
            Ok(r) => r.json().await?,
            Err(_) => self.http.post(format!("{API_OLD}/{method}")).form(&q).send().await?.json().await?,
        };
        if let Some(e) = v.get("error") {
            let code = e.get("error_code").and_then(Value::as_i64).unwrap_or(0);
            let msg = e.get("error_msg").and_then(Value::as_str).unwrap_or("ошибка").to_owned();
            return Err(match code {
                5 => Error::Auth(format!("токен VK недействителен: {msg}")),
                14 => Error::Captcha {
                    sid: e.get("captcha_sid").and_then(Value::as_str).unwrap_or_default().into(),
                    img: e.get("captcha_img").and_then(Value::as_str).unwrap_or_default().into(),
                },
                _ => Error::Api(format!("{msg} (код {code})")),
            });
        }
        let r = v.get("response").cloned().unwrap_or(Value::Null);
        serde_json::from_value(r).map_err(|e| Error::Parse(format!("{method}: {e}")))
    }

    // ---------- профиль и аудио ----------

    pub async fn me(&self) -> Result<VkUser> {
        let list: Vec<VkUser> = self.call("users.get", &[("fields", "photo_100".into())]).await?;
        list.into_iter().next().ok_or_else(|| Error::Parse("users.get пуст".into()))
    }

    /// «Мои аудио» (они же лайки VK).
    pub async fn my_audios(&self, count: u32, offset: u32) -> Result<Items<Audio>> {
        self.call("audio.get", &[("count", count.to_string()), ("offset", offset.to_string())]).await
    }

    /// Все «Мои аудио» постранично (до `limit`).
    pub async fn all_my_audios(&self, limit: u32) -> Result<Vec<Audio>> {
        let mut out = Vec::new();
        let mut offset = 0;
        loop {
            let page = self.my_audios(1000.min(limit - offset), offset).await?;
            let got = page.items.len() as u32;
            out.extend(page.items);
            offset += got;
            if got == 0 || offset >= page.count || offset >= limit {
                break;
            }
        }
        Ok(out)
    }

    pub async fn search(&self, q: &str, count: u32, offset: u32) -> Result<Items<Audio>> {
        self.call(
            "audio.search",
            &[("q", q.into()), ("count", count.to_string()), ("offset", offset.to_string()), ("auto_complete", "1".into()), ("sort", "2".into())],
        )
        .await
    }

    /// Рекомендации; с `target` — похожие на конкретный трек («owner_id_id»).
    pub async fn recommendations(&self, count: u32, target: Option<&str>) -> Result<Items<Audio>> {
        let mut p = vec![("count", count.to_string())];
        if let Some(t) = target {
            p.push(("target_audio", t.to_owned()));
        }
        self.call("audio.getRecommendations", &p).await
    }

    pub async fn popular(&self, count: u32) -> Result<Vec<Audio>> {
        self.call("audio.getPopular", &[("count", count.to_string()), ("only_eng", "0".into())]).await
    }

    /// VK Микс — бесконечный поток рекомендаций. Не у всех токенов доступен:
    /// при ошибке вызывающий переключается на свою волну по рекомендациям.
    pub async fn mix(&self, count: u32) -> Result<Vec<Audio>> {
        let v: Value = self.call("audio.getStreamMixAudios", &[("mix_id", "common".into()), ("count", count.to_string())]).await?;
        let items = if v.is_array() { v } else { v.get("items").cloned().unwrap_or(Value::Null) };
        serde_json::from_value(items).map_err(|e| Error::Parse(format!("mix: {e}")))
    }

    pub async fn playlists(&self, count: u32) -> Result<Items<AudioPlaylist>> {
        let owner = self.user_id().to_string();
        self.call("audio.getPlaylists", &[("owner_id", owner), ("count", count.to_string())]).await
    }

    pub async fn playlist_audios(&self, owner_id: i64, playlist_id: i64, access_key: Option<&str>) -> Result<Items<Audio>> {
        let mut p = vec![("owner_id", owner_id.to_string()), ("playlist_id", playlist_id.to_string()), ("count", "1000".into())];
        if let Some(k) = access_key {
            p.push(("access_key", k.into()));
        }
        self.call("audio.get", &p).await
    }

    /// Треки по полным id («owner_id_id[_access_key]»), со свежими ссылками.
    pub async fn by_ids(&self, ids: &[String]) -> Result<Vec<Audio>> {
        let mut out = Vec::new();
        for chunk in ids.chunks(100) {
            let list: Vec<Audio> = self.call("audio.getById", &[("audios", chunk.join(","))]).await?;
            out.extend(list);
        }
        Ok(out)
    }

    /// Главная страница каталога VK Музыки: блоки с треками и плейлистами.
    pub async fn catalog(&self) -> Result<Vec<CatalogBlock>> {
        let v: Value = self.call("catalog.getAudio", &[("need_blocks", "1".into())]).await?;
        Ok(parse_catalog(&v))
    }

    /// Добавить в «Мои аудио» (аналог лайка).
    /// Поиск трека из другого сервиса: лучшее совпадение по названию, артисту и длительности.
    pub async fn find_match(&self, artist: &str, title: &str, duration_s: u32) -> Result<Option<Audio>> {
        // Без приписок вроде « - Remastered» и «(feat. …)»: они сбивают поиск.
        let clean: String = {
            let t = title.split(" - ").next().unwrap_or(title);
            let mut out = String::new();
            let mut depth = 0i32;
            for c in t.chars() {
                match c {
                    '(' | '[' => depth += 1,
                    ')' | ']' => depth = (depth - 1).max(0),
                    _ if depth > 0 => {}
                    _ => out.push(c),
                }
            }
            out.trim().to_owned()
        };
        let q = format!("{artist} {}", if clean.is_empty() { title } else { &clean });
        let found = self.search(&q, 20, 0).await?;
        if let Some(a) = crate::transfer::best(&found.items, artist, title, duration_s) {
            return Ok(Some(a.clone()));
        }
        // Запасной поиск: только по названию (артист у VK бывает записан иначе — латиницей, через «x» и т. п.).
        let t = if clean.is_empty() { title } else { &clean };
        if t.chars().count() >= 3 {
            let found = self.search(t, 30, 0).await?;
            if let Some(a) = crate::transfer::best(&found.items, artist, title, duration_s) {
                return Ok(Some(a.clone()));
            }
        }
        Ok(None)
    }

    /// Новый плейлист в «Моей музыке».
    pub async fn create_playlist(&self, title: &str) -> Result<AudioPlaylist> {
        let owner = self.user_id().to_string();
        self.call("audio.createPlaylist", &[("owner_id", owner), ("title", title.into())]).await
    }

    /// Свои плейлисты с таким названием (для дописывания вместо дубля).
    pub async fn find_own_playlist(&self, title: &str) -> Result<Option<AudioPlaylist>> {
        let list = self.playlists(200).await?;
        let me = self.user_id();
        Ok(list.items.into_iter().find(|p| p.owner_id == me && p.title.trim() == title.trim()))
    }

    /// Id треков («owner_id_id») своего плейлиста.
    pub async fn playlist_ids(&self, playlist_id: i64) -> Result<Vec<String>> {
        let items = self.playlist_audios(self.user_id(), playlist_id, None).await?;
        Ok(items.items.iter().map(|a| format!("{}_{}", a.owner_id, a.id)).collect())
    }

    /// Обложка плейлиста из картинки по ссылке. Лучшее усилие: VK может не дать загрузить.
    pub async fn set_playlist_cover(&self, playlist_id: i64, image_url: &str) -> Result<()> {
        let bytes = self.http.get(image_url).send().await?.error_for_status()?.bytes().await?;
        let owner = self.user_id().to_string();
        let server: Value = self
            .call("photos.getAudioPlaylistCoverUploadServer", &[("owner_id", owner.clone()), ("playlist_id", playlist_id.to_string())])
            .await?;
        let url = server.get("upload_url").and_then(Value::as_str).ok_or_else(|| Error::Parse("upload_url".into()))?;
        let part = reqwest::multipart::Part::bytes(bytes.to_vec()).file_name("cover.jpg").mime_str("image/jpeg").map_err(|e| Error::Parse(e.to_string()))?;
        let up: Value = self.http.post(url).multipart(reqwest::multipart::Form::new().part("photo", part)).send().await?.json().await?;
        let hash = up.get("hash").and_then(Value::as_str).unwrap_or_default().to_owned();
        let photo = up.get("photo").and_then(Value::as_str).unwrap_or_default().to_owned();
        if photo.is_empty() {
            return Err(Error::Parse("VK не принял картинку".into()));
        }
        let _: Value = self
            .call("audio.setPlaylistCoverPhoto", &[("owner_id", owner), ("playlist_id", playlist_id.to_string()), ("hash", hash), ("photo", photo)])
            .await?;
        Ok(())
    }

    /// Добавляет треки («owner_id_id») в свой плейлист, порциями.
    pub async fn add_to_playlist(&self, playlist_id: i64, ids: &[String]) -> Result<()> {
        let owner = self.user_id().to_string();
        for chunk in ids.chunks(50) {
            let _: serde_json::Value =
                self.call("audio.addToPlaylist", &[("owner_id", owner.clone()), ("playlist_id", playlist_id.to_string()), ("audio_ids", chunk.join(","))]).await?;
        }
        Ok(())
    }

    pub async fn add(&self, a: &Audio) -> Result<i64> {
        let mut p = vec![("audio_id", a.id.to_string()), ("owner_id", a.owner_id.to_string())];
        if let Some(k) = &a.access_key {
            p.push(("access_key", k.clone()));
        }
        self.call("audio.add", &p).await
    }

    /// Убрать из «Моих аудио» (для своих копий: owner_id = свой id).
    pub async fn delete(&self, a: &Audio) -> Result<i64> {
        self.call("audio.delete", &[("audio_id", a.id.to_string()), ("owner_id", a.owner_id.to_string())]).await
    }

    /// Свежая ссылка на поток: в списках `url` бывает пустым или устаревшим.
    pub async fn fresh_url(&self, a: &Audio) -> Result<String> {
        if !a.url.is_empty() && !a.url.contains("audio_api_unavailable") {
            return Ok(a.url.clone());
        }
        let list: Vec<Audio> = self.call("audio.getById", &[("audios", a.full_id())]).await?;
        list.into_iter()
            .map(|x| x.url)
            .find(|u| !u.is_empty() && !u.contains("audio_api_unavailable"))
            .ok_or_else(|| Error::Api("VK не отдал ссылку на трек (возможно, он недоступен в вашем регионе)".into()))
    }
}

/// Разбор ответа catalog.getAudio: блоки ссылаются на треки/плейлисты по «owner_id_id».
fn parse_catalog(v: &Value) -> Vec<CatalogBlock> {
    use std::collections::HashMap;
    let audios: HashMap<String, Audio> = v
        .get("audios")
        .and_then(|a| serde_json::from_value::<Vec<Audio>>(a.clone()).ok())
        .unwrap_or_default()
        .into_iter()
        .map(|a| (format!("{}_{}", a.owner_id, a.id), a))
        .collect();
    let playlists: HashMap<String, AudioPlaylist> = v
        .get("playlists")
        .and_then(|a| serde_json::from_value::<Vec<AudioPlaylist>>(a.clone()).ok())
        .unwrap_or_default()
        .into_iter()
        .map(|p| (format!("{}_{}", p.owner_id, p.id), p))
        .collect();
    let ids = |b: &Value, key: &str| -> Vec<String> {
        b.get(key)
            .and_then(Value::as_array)
            .map(|a| a.iter().filter_map(|x| x.as_str().map(str::to_owned)).collect())
            .unwrap_or_default()
    };
    let mut out = Vec::new();
    let sections = v.pointer("/catalog/sections").and_then(Value::as_array).cloned().unwrap_or_default();
    let Some(section) = sections.first() else { return out };
    let mut title = String::new();
    for b in section.get("blocks").and_then(Value::as_array).cloned().unwrap_or_default() {
        // Заголовки идут отдельными блоками перед содержимым.
        if let Some(t) = b.pointer("/layout/title").and_then(Value::as_str) {
            if !t.is_empty() {
                title = t.to_owned();
            }
        }
        let a: Vec<Audio> = ids(&b, "audios_ids").iter().filter_map(|k| audios.get(k).cloned()).collect();
        let p: Vec<AudioPlaylist> = ids(&b, "playlists_ids").iter().filter_map(|k| playlists.get(k).cloned()).collect();
        if a.is_empty() && p.is_empty() {
            continue;
        }
        let t = if title.is_empty() { "Подборка".to_owned() } else { std::mem::take(&mut title) };
        // Соседние блоки одного раздела склеиваем.
        match out.last_mut() {
            Some(CatalogBlock { title: lt, audios: la, playlists: lp }) if t == "Подборка" && !lt.is_empty() => {
                la.extend(a);
                lp.extend(p);
            }
            _ => out.push(CatalogBlock { title: t, audios: a, playlists: p }),
        }
    }
    out
}
