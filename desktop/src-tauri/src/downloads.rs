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

/// Где лежит файл.
#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum Place {
    /// Обычный файл в папке пользователя.
    #[default]
    Device,
    /// Внутри приложения — так выбрал пользователь.
    App,
    /// Внутри приложения, потому что в папку записать не вышло. Переносим при первой возможности.
    Stuck,
}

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
    #[serde(default)]
    pub place: Place,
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
    /// Кнопка «Скачать» хранит треки только внутри приложения.
    pub in_app: bool,
}

impl Default for Options {
    fn default() -> Self {
        Self { folder: None, pattern: NamePattern::default(), by_artist: false, tags: true, in_app: false }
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
        let mut items: Vec<Downloaded> = items.into_iter().filter(|d| Path::new(&d.file).exists()).collect();
        // Старые версии хранили треки внутри приложения — их тоже нужно вынести в «Музыку».
        for d in items.iter_mut().filter(|d| d.place == Place::Device) {
            if Path::new(&d.file).starts_with(&dir) {
                d.place = Place::Stuck;
            }
        }
        Self { dir, music, opts: Mutex::new(opts), items: Mutex::new(items) }
    }

    pub fn options(&self) -> Options {
        self.opts.lock().unwrap().clone()
    }

    /// Папка, куда сейчас сохраняются треки.
    pub fn folder(&self) -> PathBuf {
        self.opts.lock().unwrap().folder.as_ref().map(PathBuf::from).unwrap_or_else(|| self.music.clone())
    }

    /// Хранилище внутри приложения.
    fn inner(&self) -> PathBuf {
        self.dir.join("files")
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
    fn target(&self, dir: &Path, track: &Track, ext: &str, own: Option<&Path>) -> PathBuf {
        let o = self.options();
        let artists = track.artists.iter().map(|a| a.name.as_str()).collect::<Vec<_>>().join(", ");
        let title = match track.version.as_deref().filter(|v| !v.is_empty()) {
            Some(v) => format!("{} ({v})", track.title),
            None => track.title.clone(),
        };
        let base = base_name(&artists, &title, o.pattern, o.by_artist);
        let free = |p: &PathBuf| own == Some(p.as_path()) || !p.exists();
        let p = dir.join(format!("{base}.{ext}"));
        if free(&p) {
            return p;
        }
        // Имя занято другим треком или чужим файлом — добавляем id, чужое не затираем.
        dir.join(format!("{base} [{}].{ext}", safe(&track.id)))
    }

    /// Теги и перенос готового файла из временного места туда, куда просили. Если в папку
    /// пользователя записать нельзя, трек не теряем: оставляем внутри приложения.
    fn finish(&self, track: &Track, tmp: &Path, ext: &str, cover: Option<&str>, in_app: bool) -> Result<(PathBuf, Place), String> {
        if self.options().tags {
            tag(track, tmp, cover);
        }
        if !in_app {
            let to = self.target(&self.folder(), track, ext, None);
            if move_file(tmp, &to).is_ok() {
                return Ok((to, Place::Device));
            }
        }
        let to = self.target(&self.inner(), track, ext, None);
        move_file(tmp, &to).map_err(|e| {
            let _ = fs::remove_file(tmp);
            format!("Не удалось сохранить файл: {e}")
        })?;
        Ok((to, if in_app { Place::App } else { Place::Stuck }))
    }

    /// Приводит уже скачанное к нынешним настройкам: место, имена, теги. Возвращает (сделано, не вышло).
    pub fn rearrange(&self) -> (usize, usize) {
        let o = self.options();
        self.relocate(o.in_app, o.tags, |_| true)
    }

    /// Выносит в папку пользователя то, что застряло внутри приложения.
    pub fn unstick(&self) -> (usize, usize) {
        self.relocate(false, false, |d| d.place == Place::Stuck)
    }

    /// «Сохранить файлом»: трек из приложения становится обычным файлом (без второй копии).
    pub fn to_device(&self, id: &str) -> Result<Downloaded, String> {
        let key = safe(id);
        let (ok, _) = self.relocate(false, false, |d| safe(&d.track.id) == key);
        if ok == 0 {
            return Err(format!("Не удалось сохранить в «{}». Проверьте папку в настройках загрузок.", self.folder().display()));
        }
        self.get(id).ok_or_else(|| "трек не найден".into())
    }

    fn relocate(&self, in_app: bool, tags: bool, pick: impl Fn(&Downloaded) -> bool) -> (usize, usize) {
        let mut items = self.items.lock().unwrap();
        let (mut ok, mut bad) = (0, 0);
        let root = if in_app { self.inner() } else { self.folder() };
        for d in items.iter_mut().filter(|d| pick(d)) {
            let from = PathBuf::from(&d.file);
            if !from.exists() {
                continue;
            }
            let ext = from.extension().and_then(|e| e.to_str()).unwrap_or("mp3").to_owned();
            if tags {
                tag(&d.track, &from, d.cover.as_deref());
            }
            let to = self.target(&root, &d.track, &ext, Some(&from));
            if to != from {
                if move_file(&from, &to).is_err() {
                    bad += 1;
                    continue;
                }
                self.drop_empty(&from);
                d.file = to.to_string_lossy().into_owned();
            }
            d.place = if in_app { Place::App } else { Place::Device };
            d.size = fs::metadata(&to).map(|m| m.len()).unwrap_or(d.size);
            ok += 1;
        }
        if ok > 0 {
            self.save(&items);
        }
        (ok, bad)
    }

    /// Убирает опустевшую папку исполнителя (саму папку загрузок не трогает).
    fn drop_empty(&self, file: &Path) {
        if let Some(p) = file.parent() {
            let (out, inner) = (self.folder(), self.inner());
            if p != out && p != inner && (p.parent() == Some(out.as_path()) || p.parent() == Some(inner.as_path())) {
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
    pub async fn add_file(&self, track: Track, src: &Path, cover_url: Option<&str>, http: &reqwest::Client, in_app: Option<bool>) -> Result<Downloaded, String> {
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
        let (file, place) = self.finish(&track, &tmp, ext, cover.as_deref(), in_app.unwrap_or(self.options().in_app))?;
        let size = fs::metadata(&file).map(|m| m.len()).unwrap_or(0);
        let d = Downloaded {
            track,
            file: file.to_string_lossy().into_owned(),
            cover,
            size,
            added: SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs(),
            lyrics: None,
            place,
        };
        let mut items = self.items.lock().unwrap();
        items.retain(|x| safe(&x.track.id) != name);
        items.insert(0, d.clone());
        self.save(&items);
        Ok(d)
    }

    /// Скачивает трек (если ещё нет) вместе с обложкой и текстом.
    pub async fn download(&self, client: &Client, track: Track, in_app: Option<bool>) -> ym_core::Result<Downloaded> {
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
        let in_app = in_app.unwrap_or(self.options().in_app);
        let (file, place) = self.finish(&track, &tmp, "mp3", cover.as_deref(), in_app).map_err(ym_core::Error::Api)?;
        let size = fs::metadata(&file).map(|m| m.len()).unwrap_or(0);

        let d = Downloaded {
            track,
            file: file.to_string_lossy().into_owned(),
            cover,
            size,
            added: SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs(),
            lyrics,
            place,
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
        let (f, place) = d.finish(&t, &tmp, "mp3", None, false).unwrap();
        assert_eq!(place, Place::Device);
        assert_eq!(f, music.join("А - Б [7].mp3"));
        assert_eq!(fs::read(music.join("А - Б.mp3")).unwrap(), b"mine");
        d.items.lock().unwrap().push(Downloaded { track: t, file: f.to_string_lossy().into(), cover: None, size: 5, added: 0, lyrics: None, place });
        d.set_options(Options { by_artist: true, pattern: NamePattern::Title, ..Default::default() }).unwrap();
        assert_eq!(d.rearrange(), (1, 0));
        assert_eq!(PathBuf::from(&d.list()[0].file), music.join("А").join("Б.mp3"));
        assert_eq!(d.rearrange(), (1, 0)); // повтор ничего не ломает
        // Только в приложении → файлом: одна копия, пустых папок не остаётся.
        d.set_options(Options { by_artist: true, pattern: NamePattern::Title, in_app: true, ..Default::default() }).unwrap();
        assert_eq!(d.rearrange(), (1, 0));
        assert_eq!(PathBuf::from(&d.list()[0].file), data.join("files").join("А").join("Б.mp3"));
        assert_eq!(d.unstick(), (0, 0)); // выбор пользователя не трогаем
        let moved = d.to_device("7").unwrap();
        assert_eq!((moved.place, PathBuf::from(moved.file)), (Place::Device, music.join("А").join("Б.mp3")));
        assert!(!data.join("files").join("А").exists());
        // Папка недоступна — трек остаётся в приложении и переезжает, когда папка появилась.
        fs::write(root.join("busy"), b"x").unwrap();
        d.opts.lock().unwrap().folder = Some(root.join("busy").to_string_lossy().into());
        let t8 = track("8", "В", "Г");
        fs::copy(&src, &tmp).unwrap();
        let (f, place) = d.finish(&t8, &tmp, "mp3", None, false).unwrap();
        assert!(place == Place::Stuck && f.starts_with(&data));
        d.items.lock().unwrap().push(Downloaded { track: t8, file: f.to_string_lossy().into(), cover: None, size: 5, added: 0, lyrics: None, place });
        assert_eq!(d.unstick(), (0, 1));
        d.opts.lock().unwrap().folder = None;
        assert_eq!(d.unstick(), (1, 0));
        assert!(music.join("В").join("Г.mp3").exists());
        d.remove("8");
        // Настройки и список переживают перезапуск, удаление убирает и пустую папку.
        let again = Downloads::load(data, music.clone());
        assert!(again.options().by_artist);
        again.remove("7");
        assert!(!music.join("А").exists() && music.exists());
        let _ = fs::remove_dir_all(&root);
    }
}
