//! Офлайн-загрузки. Сами треки — в выбранной папке («Музыка\Sonora») с понятными именами и
//! тегами; обложки, тексты и индекс `index.json` — в папке данных приложения.

use std::{
    fs,
    path::{Path, PathBuf},
    sync::Mutex,
    time::{SystemTime, UNIX_EPOCH},
};

use serde::{Deserialize, Serialize};
use sonora_core::files::{base_name, write_tags, NamePattern};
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

/// Как сохранять файлы.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Options {
    /// Папка; пусто — «Музыка\Sonora».
    pub folder: Option<String>,
    pub pattern: NamePattern,
    /// Папки по исполнителям.
    pub by_artist: bool,
    /// Название, исполнитель и обложка внутри файла.
    pub tags: bool,
}

impl Default for Options {
    fn default() -> Self {
        Self { folder: None, pattern: NamePattern::default(), by_artist: false, tags: true }
    }
}

pub struct Downloads {
    dir: PathBuf,
    /// Папка по умолчанию.
    music: PathBuf,
    opts: Mutex<Options>,
    items: Mutex<Vec<Downloaded>>,
}

/// Переносит файл; между дисками — копированием.
fn move_file(from: &Path, to: &Path) -> std::io::Result<()> {
    if let Some(p) = to.parent() {
        fs::create_dir_all(p)?;
    }
    if fs::rename(from, to).is_ok() {
        return Ok(());
    }
    if let Err(e) = fs::copy(from, to) {
        let _ = fs::remove_file(to);
        return Err(e);
    }
    let _ = fs::remove_file(from);
    Ok(())
}

/// Теги — удобство, а не условие: если формат их не принял, трек всё равно сохраняем.
fn tag(track: &Track, file: &Path, cover: Option<&str>) {
    let artists = track.artists.iter().map(|a| a.name.as_str()).collect::<Vec<_>>().join(", ");
    let album = track.albums.first();
    let _ = write_tags(file, &track.title, &artists, album.map(|a| a.title.as_str()), album.and_then(|a| a.year), cover.map(Path::new));
}

/// Имя файла из id трека: только цифры/буквы, остальное отбрасываем.
fn safe(id: &str) -> String {
    // VK: «vk:owner_id» — имя «vk<owner>_<id>».
    if let Some(rest) = id.strip_prefix("vk:") {
        return format!("vk{}", rest.chars().filter(|c| c.is_ascii_digit() || *c == '_' || *c == '-').collect::<String>());
    }
    id.split(':').next().unwrap_or(id).chars().filter(|c| c.is_ascii_alphanumeric()).collect()
}

impl Downloads {
    pub fn load(dir: PathBuf, music: PathBuf) -> Self {
        let opts = fs::read_to_string(dir.join("options.json")).ok().and_then(|s| serde_json::from_str(&s).ok()).unwrap_or_default();
        let items: Vec<Downloaded> = fs::read_to_string(dir.join("index.json"))
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
        // Выкидываем записи, чьи файлы удалили вручную.
        let items = items.into_iter().filter(|d| Path::new(&d.file).exists()).collect();
        Self { dir, music, opts: Mutex::new(opts), items: Mutex::new(items) }
    }

    pub fn options(&self) -> Options {
        self.opts.lock().unwrap().clone()
    }

    /// Папка, куда сейчас сохраняются треки.
    pub fn folder(&self) -> PathBuf {
        self.opts.lock().unwrap().folder.as_ref().map(PathBuf::from).unwrap_or_else(|| self.music.clone())
    }

    /// Меняет настройки; папку сначала проверяет на запись.
    pub fn set_options(&self, o: Options) -> Result<(), String> {
        if let Some(f) = &o.folder {
            let probe = Path::new(f).join(".sonora-test");
            fs::create_dir_all(f).and_then(|_| fs::write(&probe, b"ok")).map_err(|e| format!("В эту папку нельзя записать: {e}"))?;
            let _ = fs::remove_file(probe);
        }
        fs::create_dir_all(&self.dir).map_err(|e| e.to_string())?;
        fs::write(self.dir.join("options.json"), serde_json::to_string(&o).unwrap_or_default()).map_err(|e| e.to_string())?;
        *self.opts.lock().unwrap() = o;
        Ok(())
    }

    /// Свободный путь для трека; `own` — нынешний файл этого же трека (он не считается занятым).
    fn target(&self, track: &Track, ext: &str, own: Option<&Path>) -> PathBuf {
        let o = self.options();
        let artists = track.artists.iter().map(|a| a.name.as_str()).collect::<Vec<_>>().join(", ");
        let title = match track.version.as_deref().filter(|v| !v.is_empty()) {
            Some(v) => format!("{} ({v})", track.title),
            None => track.title.clone(),
        };
        let base = base_name(&artists, &title, o.pattern, o.by_artist);
        let dir = self.folder();
        let free = |p: &PathBuf| own == Some(p.as_path()) || !p.exists();
        let p = dir.join(format!("{base}.{ext}"));
        if free(&p) {
            return p;
        }
        // Имя занято другим треком или чужим файлом — добавляем id, чужое не затираем.
        dir.join(format!("{base} [{}].{ext}", safe(&track.id)))
    }

    /// Теги и перенос готового файла из временного места в папку пользователя.
    fn finish(&self, track: &Track, tmp: &Path, ext: &str, cover: Option<&str>) -> Result<PathBuf, String> {
        if self.options().tags {
            tag(track, tmp, cover);
        }
        let to = self.target(track, ext, None);
        move_file(tmp, &to).map_err(|e| {
            let _ = fs::remove_file(tmp);
            format!("Не удалось сохранить в «{}»: {e}", self.folder().display())
        })?;
        Ok(to)
    }

    /// Приводит уже скачанное к нынешним настройкам: папка, имена, теги. Возвращает (сделано, не вышло).
    pub fn rearrange(&self) -> (usize, usize) {
        let mut items = self.items.lock().unwrap();
        let (mut ok, mut bad) = (0, 0);
        let tags = self.options().tags;
        for d in items.iter_mut() {
            let from = PathBuf::from(&d.file);
            if !from.exists() {
                continue;
            }
            let ext = from.extension().and_then(|e| e.to_str()).unwrap_or("mp3").to_owned();
            if tags {
                tag(&d.track, &from, d.cover.as_deref());
            }
            let to = self.target(&d.track, &ext, Some(&from));
            if to != from {
                if move_file(&from, &to).is_err() {
                    bad += 1;
                    continue;
                }
                self.drop_empty(&from);
                d.file = to.to_string_lossy().into_owned();
            }
            d.size = fs::metadata(&to).map(|m| m.len()).unwrap_or(d.size);
            ok += 1;
        }
        self.save(&items);
        (ok, bad)
    }

    /// Убирает опустевшую папку исполнителя (саму папку загрузок не трогает).
    fn drop_empty(&self, file: &Path) {
        if let Some(p) = file.parent() {
            if p != self.folder() && p.parent() == Some(self.folder().as_path()) {
                let _ = fs::remove_dir(p); // непустую система не удалит
            }
        }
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
                self.drop_empty(Path::new(&d.file));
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
            self.drop_empty(Path::new(&d.file));
            if let Some(c) = &d.cover {
                let _ = fs::remove_file(c);
            }
        }
        items.clear();
        self.save(&items);
    }

    /// Добавляет уже скачанный файл (VK) в загрузки, с обложкой по прямой ссылке.
    pub async fn add_file(&self, track: Track, src: &Path, cover_url: Option<&str>, http: &reqwest::Client) -> Result<Downloaded, String> {
        let name = safe(&track.id);
        let ext = src.extension().and_then(|e| e.to_str()).unwrap_or("mp3");
        fs::create_dir_all(&self.dir).map_err(|e| e.to_string())?;
        let tmp = self.dir.join(format!("{name}.part.{ext}"));
        fs::copy(src, &tmp).map_err(|e| e.to_string())?;
        let mut cover = None;
        if let Some(url) = cover_url {
            if let Ok(r) = http.get(url).send().await {
                if let Ok(b) = r.bytes().await {
                    let dest = self.dir.join("covers").join(format!("{name}.jpg"));
                    let _ = fs::create_dir_all(self.dir.join("covers"));
                    if fs::write(&dest, &b).is_ok() {
                        cover = Some(dest.to_string_lossy().into_owned());
                    }
                }
            }
        }
        let file = self.finish(&track, &tmp, ext, cover.as_deref())?;
        let size = fs::metadata(&file).map(|m| m.len()).unwrap_or(0);
        let d = Downloaded {
            track,
            file: file.to_string_lossy().into_owned(),
            cover,
            size,
            added: SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs(),
            lyrics: None,
        };
        let mut items = self.items.lock().unwrap();
        items.retain(|x| safe(&x.track.id) != name);
        items.insert(0, d.clone());
        self.save(&items);
        Ok(d)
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
        let tmp = self.dir.join(format!("{name}.part.mp3"));
        client.download_track(&track.id, &tmp).await?;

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
        let file = self.finish(&track, &tmp, "mp3", cover.as_deref()).map_err(ym_core::Error::Api)?;
        let size = fs::metadata(&file).map(|m| m.len()).unwrap_or(0);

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

#[cfg(test)]
mod tests {
    use super::*;

    fn track(id: &str, artist: &str, title: &str) -> Track {
        Track { id: id.into(), title: title.into(), artists: vec![ym_core::Artist { name: artist.into(), ..Default::default() }], ..Default::default() }
    }

    #[test]
    fn saves_renames_and_never_overwrites() {
        let root = std::env::temp_dir().join(format!("sonora-dl-{}", std::process::id()));
        let _ = fs::remove_dir_all(&root);
        let (data, music) = (root.join("data"), root.join("music"));
        fs::create_dir_all(&data).unwrap();
        fs::create_dir_all(&music).unwrap();
        // Чужой файл с тем же именем должен уцелеть.
        fs::write(music.join("А - Б.mp3"), b"mine").unwrap();
        let d = Downloads::load(data.clone(), music.clone());
        let src = root.join("src.mp3");
        fs::write(&src, b"audio").unwrap();
        let t = track("7", "А", "Б");
        let tmp = data.join("7.part.mp3");
        fs::copy(&src, &tmp).unwrap();
        let f = d.finish(&t, &tmp, "mp3", None).unwrap();
        assert_eq!(f, music.join("А - Б [7].mp3"));
        assert_eq!(fs::read(music.join("А - Б.mp3")).unwrap(), b"mine");
        d.items.lock().unwrap().push(Downloaded { track: t, file: f.to_string_lossy().into(), cover: None, size: 5, added: 0, lyrics: None });
        d.set_options(Options { by_artist: true, pattern: NamePattern::Title, ..Default::default() }).unwrap();
        assert_eq!(d.rearrange(), (1, 0));
        assert_eq!(PathBuf::from(&d.list()[0].file), music.join("А").join("Б.mp3"));
        assert_eq!(d.rearrange(), (1, 0)); // повтор ничего не ломает
        // Настройки и список переживают перезапуск, удаление убирает и пустую папку.
        let again = Downloads::load(data, music.clone());
        assert!(again.options().by_artist);
        again.remove("7");
        assert!(!music.join("А").exists() && music.exists());
        let _ = fs::remove_dir_all(&root);
    }
}
