use std::sync::{Arc, RwLock};

use reqwest::header::{HeaderMap, HeaderValue, USER_AGENT};
use serde::de::DeserializeOwned;
use serde::Serialize;
use serde_json::Value;

use crate::models::*;
use crate::{Error, Result};

/// Клиент Kate Mobile — его токен открывает методы audio.*.
const CLIENT_ID: &str = "2685278";
const CLIENT_SECRET: &str = "lxhD8OD7dMsqtXIm5IUY";
const UA: &str = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)";
const API: &str = "https://api.vk.com/method";
const V: &str = "5.131";

/// Страница входа VK (OAuth, implicit flow) для того же клиента Kate Mobile.
/// Пользователь входит на сайте VK любым способом VK ID; после входа браузер
/// попадает на `oauth.vk.com/blank.html#access_token=…&user_id=…`.
pub fn auth_url() -> String {
    // redirect_uri закодирован: иначе часть браузеров склеивает его с остальными
    // параметрами («blank.html&display…» → 404 без токена).
    format!(
        "https://oauth.vk.com/authorize?client_id={CLIENT_ID}&display=page&response_type=token&revoke=1&v={V}&scope=audio%2Coffline&redirect_uri=https%3A%2F%2Foauth.vk.com%2Fblank.html"
    )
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
    session: Arc<RwLock<Session>>,
}

impl Default for VkClient {
    fn default() -> Self {
        Self::new()
    }
}

impl VkClient {
    pub fn new() -> Self {
        let mut h = HeaderMap::new();
        h.insert(USER_AGENT, HeaderValue::from_static(UA));
        let http = reqwest::Client::builder().default_headers(h).gzip(true).build().expect("http client");
        Self { http, session: Default::default() }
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

    pub async fn call<T: DeserializeOwned>(&self, method: &str, params: &[(&str, String)]) -> Result<T> {
        let token = self.token().ok_or_else(|| Error::Auth("не выполнен вход в VK".into()))?;
        let mut q: Vec<(&str, String)> = vec![("access_token", token), ("v", V.into())];
        q.extend(params.iter().cloned());
        let v: Value = self.http.post(format!("{API}/{method}")).form(&q).send().await?.json().await?;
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

    /// Добавить в «Мои аудио» (аналог лайка).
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
