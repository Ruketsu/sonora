//! VK Музыка для Sonora.
//!
//! Официального API для музыки у VK нет. Вход — через страницу VK ID от имени сайта
//! vk.com (QR, номер, пароль — на стороне VK); приложение получает только токен. Музыка отдаётся HLS-потоком (AES-128);
//! [`hls`] скачивает его и достаёт обычный mp3/aac, который играет на любой платформе.

mod client;
pub mod hls;
mod models;
pub mod transfer;

pub use client::{auth_url, auth_url_for, token_from_url, token_info_from_url, AppClient, LoginResult, QrLogin, QrStatus, VkClient};
pub use models::*;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("ошибка сети: {}", net_text(.0))]
    Http(#[from] reqwest::Error),
    /// Неверный логин/пароль, истёкший токен и т. п.
    #[error("{0}")]
    Auth(String),
    #[error("VK: {0}")]
    Api(String),
    /// VK просит капчу посреди работы: показать картинку и повторить с ответом.
    #[error("нужна капча")]
    Captcha { sid: String, img: String },
    #[error("не удалось разобрать ответ VK: {0}")]
    Parse(String),
    #[error("поток: {0}")]
    Stream(String),
}

impl serde::Serialize for Error {
    fn serialize<S: serde::Serializer>(&self, s: S) -> std::result::Result<S::Ok, S::Error> {
        s.serialize_str(&self.to_string())
    }
}

/// Причина сетевой ошибки без длинной ссылки (в ней токены) — с цепочкой источников.
fn net_text(e: &reqwest::Error) -> String {
    let kind = if e.is_timeout() {
        "сервер не ответил вовремя"
    } else if e.is_connect() {
        "не удалось подключиться"
    } else if let Some(s) = e.status() {
        return format!("сервер ответил {s}");
    } else {
        "соединение прервано"
    };
    let mut why = Vec::new();
    let mut src = std::error::Error::source(e);
    while let Some(x) = src {
        why.push(x.to_string());
        src = x.source();
    }
    let host = e.url().and_then(|u| u.host_str()).unwrap_or("");
    let mut out = format!("{kind} ({host})");
    if let Some(w) = why.last() {
        out += &format!(": {w}");
    }
    out
}

pub type Result<T> = std::result::Result<T, Error>;
