use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Thumb {
    pub photo_300: Option<String>,
    pub photo_600: Option<String>,
    pub photo_1200: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AudioAlbum {
    pub id: i64,
    pub owner_id: i64,
    pub title: String,
    pub access_key: Option<String>,
    pub thumb: Option<Thumb>,
}

/// Аудиозапись VK (поля как в API, snake_case).
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Audio {
    pub id: i64,
    pub owner_id: i64,
    pub artist: String,
    pub title: String,
    /// Длительность, секунды.
    pub duration: u32,
    /// Ссылка на HLS (index.m3u8) или mp3; пустая — нужно запросить заново (audio.getById).
    pub url: String,
    pub access_key: Option<String>,
    pub album: Option<AudioAlbum>,
    pub is_explicit: bool,
    pub subtitle: Option<String>,
}

impl Audio {
    /// Ключ трека в Sonora: `vk:<owner>_<id>`.
    pub fn key(&self) -> String {
        format!("vk:{}_{}", self.owner_id, self.id)
    }

    /// Идентификатор для audio.getById / audio.add: «owner_id_id[_access_key]».
    pub fn full_id(&self) -> String {
        match self.access_key.as_deref().filter(|k| !k.is_empty()) {
            Some(k) => format!("{}_{}_{}", self.owner_id, self.id, k),
            None => format!("{}_{}", self.owner_id, self.id),
        }
    }

    pub fn cover(&self) -> Option<&str> {
        let t = self.album.as_ref()?.thumb.as_ref()?;
        t.photo_600.as_deref().or(t.photo_300.as_deref()).or(t.photo_1200.as_deref())
    }
}

/// Плейлист (альбом) VK.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AudioPlaylist {
    pub id: i64,
    pub owner_id: i64,
    pub title: String,
    pub description: String,
    pub count: u32,
    pub access_key: Option<String>,
    pub photo: Option<Thumb>,
    pub thumbs: Vec<Thumb>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Items<T> {
    pub count: u32,
    pub items: Vec<T>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct VkUser {
    pub id: i64,
    pub first_name: String,
    pub last_name: String,
    pub photo_100: Option<String>,
}

/// Блок каталога VK Музыки: заголовок и треки или плейлисты.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct CatalogBlock {
    pub title: String,
    pub audios: Vec<Audio>,
    pub playlists: Vec<AudioPlaylist>,
}
