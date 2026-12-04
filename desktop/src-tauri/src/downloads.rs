//! Офлайн-загрузки: mp3 + обложка + текст песни в папке данных приложения
//! (`%APPDATA%\ru.ruketsu.sonora\downloads`) и индекс `index.json` с метаданными треков.

use std::{
    fs,
    path::{Path, PathBuf},
    sync::Mutex,
    time::{SystemTime, UNIX_EPOCH},
};

use serde::{Deserialize, Serialize};
use ym_core::{Client, Lyrics, Track};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Downloaded {
    pub track: Track,
    /// Абсолютный путь к mp3.
    pub file: String,
    /// Абсолютный путь к обложке, если скачалась.
    pub cover: Option<String>,
    pub size: u64,
    /// Unix-время добавления, секунды.
    pub added: u64,
    #[serde(default)]
    pub lyrics: Option<Lyrics>,
}

pub struct Downloads {
    dir: PathBuf,
    items: Mutex<Vec<Downloaded>>,
}

/// Имя файла из id трека: только цифры/буквы, остальное отбрасываем.
fn safe(id: &str) -> String {
    id.split(':').next().unwrap_or(id).chars().filter(|c| c.is_ascii_alphanumeric()).collect()
}

impl Downloads {
    pub fn load(dir: PathBuf) -> Self {
        let items: Vec<Downloaded> = fs::read_to_string(dir.join("index.json"))
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
        // Выкидываем записи, чьи файлы удалили вручную.
        let items = items.into_iter().filter(|d| Path::new(&d.file).exists()).collect();
        Self { dir, items: Mutex::new(items) }
    }

    fn save(&self, items: &[Downloaded]) {
        let _ = fs::create_dir_all(&self.dir);
        let tmp = self.dir.join("index.json.tmp");
        if let Ok(s) = serde_json::to_string(items) {
            if fs::write(&tmp, s).is_ok() {
                let _ = fs::rename(&tmp, self.dir.join("index.json"));
            }
        }
    }

    pub fn list(&self) -> Vec<Downloaded> {
        self.items.lock().unwrap().clone()
    }

    pub fn get(&self, id: &str) -> Option<Downloaded> {
        let key = safe(id);
        self.items.lock().unwrap().iter().find(|d| safe(&d.track.id) == key).cloned()
    }

    pub fn remove(&self, id: &str) {
        let key = safe(id);
        let mut items = self.items.lock().unwrap();
        items.retain(|d| {
            if safe(&d.track.id) == key {
                let _ = fs::remove_file(&d.file);
                if let Some(c) = &d.cover {
                    let _ = fs::remove_file(c);
                }
                false
            } else {
                true
            }
        });
        self.save(&items);
    }

    pub fn remove_all(&self) {
        let mut items = self.items.lock().unwrap();
        for d in items.iter() {
            let _ = fs::remove_file(&d.file);
            if let Some(c) = &d.cover {
                let _ = fs::remove_file(c);
            }
        }
        items.clear();
        self.save(&items);
    }

    /// Скачивает трек (если ещё нет) вместе с обложкой и текстом.
    pub async fn download(&self, client: &Client, track: Track) -> ym_core::Result<Downloaded> {
        if let Some(d) = self.get(&track.id) {
            return Ok(d);
        }
        let name = safe(&track.id);
        if name.is_empty() {
            return Err(ym_core::Error::Api("у трека нет id".into()));
        }
        let file = self.dir.join(format!("{name}.mp3"));
        let size = client.download_track(&track.id, &file).await?;

        let cover_uri = track.cover_uri.clone().or_else(|| track.albums.first().and_then(|a| a.cover_uri.clone()));
        let mut cover = None;
        if let Some(uri) = cover_uri {
            let dest = self.dir.join("covers").join(format!("{name}.jpg"));
            let url = format!("https://{}", uri.replace("%%", "400x400"));
            if client.download_url(&url, &dest).await.is_ok() {
                cover = Some(dest.to_string_lossy().into_owned());
            }
        }
        let lyrics = client.lyrics(&track.id).await.ok().flatten();

        let d = Downloaded {
            track,
            file: file.to_string_lossy().into_owned(),
            cover,
            size,
            added: SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs(),
            lyrics,
        };
        let mut items = self.items.lock().unwrap();
        items.retain(|x| safe(&x.track.id) != name);
        items.insert(0, d.clone());
        self.save(&items);
        Ok(d)
    }
}
