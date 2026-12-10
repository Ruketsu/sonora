//! Ядро клиента Яндекс Музыки: авторизация, каталог, коллекция, Моя волна,
//! прямые ссылки на аудио и тексты песен. Без UI — используется и на ПК, и на телефоне.

mod client;
pub mod import;
mod error;
mod models;

pub use client::{auth_url, token_from_url, Client, CLIENT_ID};
pub use error::{Error, Result};
pub use models::*;
