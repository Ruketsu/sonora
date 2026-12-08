//! VK Музыка для Sonora.
//!
//! Официального API для музыки у VK нет. Вход — через страницу VK ID от имени сайта
//! vk.com (QR, номер, пароль — на стороне VK); приложение получает только токен. Музыка отдаётся HLS-потоком (AES-128);
//! [`hls`] скачивает его и достаёт обычный mp3/aac, который играет на любой платформе.

mod client;
pub mod hls;
mod models;

pub use client::{auth_url, auth_url_for, token_from_url, token_info_from_url, AppClient, LoginResult, QrLogin, QrStatus, VkClient};
pub use models::*;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("ошибка сети: {0}")]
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

pub type Result<T> = std::result::Result<T, Error>;
