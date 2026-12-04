#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("ошибка сети: {0}")]
    Http(#[from] reqwest::Error),
    #[error("{0}")]
    Api(String),
    #[error("нужно войти в аккаунт ({0})")]
    Unauthorized(String),
    #[error("не выполнен вход")]
    NoToken,
    #[error("не удалось разобрать ответ: {0}")]
    Parse(String),
}

// Чтобы ошибку можно было вернуть из команды Tauri строкой.
impl serde::Serialize for Error {
    fn serialize<S: serde::Serializer>(&self, s: S) -> std::result::Result<S::Ok, S::Error> {
        s.serialize_str(&self.to_string())
    }
}

pub type Result<T> = std::result::Result<T, Error>;
