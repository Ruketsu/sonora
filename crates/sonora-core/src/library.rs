//! Локальная библиотека: свои файлы из выбранных папок.
//! Теги и обложки читаются один раз и кэшируются в [`Store`] по (mtime, size).

use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

use lofty::file::{AudioFile, TaggedFileExt};
use lofty::tag::Accessor;
use serde::{Deserialize, Serialize};

use crate::{Result, Store};

const AUDIO_EXT: &[&str] = &["mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "alac", "aiff"];

/// Трек из локальной папки. `key` = `local:<путь>` — ключ для истории и волны.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct LocalTrack {
    pub key: String,
    pub file: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub year: Option<u32>,
    pub duration_ms: u64,
    /// Путь к обложке, извлечённой из тегов (в папке кэша), если она была.
    pub cover: Option<String>,
}

pub fn key_for(path: &str) -> String {
    format!("local:{path}")
}

/// Сканирует папки рекурсивно. Неизменившиеся файлы берутся из кэша, обложки
/// складываются в `cover_dir`. Файлы, которых больше нет, удаляются из кэша.
pub fn scan(store: &Store, folders: &[String], cover_dir: &Path) -> Result<Vec<LocalTrack>> {
    let mut files = Vec::new();
    for f in folders {
        walk(Path::new(f), &mut files, 0);
    }
    files.sort();
    files.dedup();

    let mut out = Vec::with_capacity(files.len());
    let mut seen = HashSet::new();
    for path in files {
        let Ok(meta) = fs::metadata(&path) else { continue };
        let mtime = meta
            .modified()
            .ok()
            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
            .map(|d| d.as_secs() as i64)
            .unwrap_or(0);
        let size = meta.len() as i64;
        let p = path.to_string_lossy().into_owned();
        seen.insert(p.clone());
        let track = match store.cached_local(&p, mtime, size)? {
            Some(t) => t,
            None => {
                let t = read_tags(&path, cover_dir);
                store.put_local(&t, mtime, size)?;
                t
            }
        };
        out.push(track);
    }
    store.prune_local(&seen)?;
    Ok(out)
}

fn walk(dir: &Path, out: &mut Vec<PathBuf>, depth: u32) {
    if depth > 12 {
        return;
    }
    let Ok(rd) = fs::read_dir(dir) else { return };
    for e in rd.flatten() {
        let p = e.path();
        let name = e.file_name();
        if name.to_string_lossy().starts_with('.') {
            continue;
        }
        if p.is_dir() {
            walk(&p, out, depth + 1);
        } else if p
            .extension()
            .and_then(|x| x.to_str())
            .is_some_and(|x| AUDIO_EXT.contains(&x.to_ascii_lowercase().as_str()))
        {
            out.push(p);
        }
    }
}

/// Читает теги; если их нет — название из имени файла, исполнитель из имени папки.
fn read_tags(path: &Path, cover_dir: &Path) -> LocalTrack {
    let file = path.to_string_lossy().into_owned();
    let stem = path.file_stem().and_then(|s| s.to_str()).unwrap_or("").to_owned();
    let mut t = LocalTrack { key: key_for(&file), file: file.clone(), ..Default::default() };

    // «Исполнитель - Название.mp3» — частый формат имён без тегов.
    match stem.split_once(" - ") {
        Some((a, b)) => {
            t.artist = a.trim().to_owned();
            t.title = b.trim().to_owned();
        }
        None => t.title = stem.clone(),
    }

    if let Ok(tagged) = lofty::read_from_path(path) {
        t.duration_ms = tagged.properties().duration().as_millis() as u64;
        if let Some(tag) = tagged.primary_tag().or_else(|| tagged.first_tag()) {
            if let Some(v) = tag.title().filter(|v| !v.trim().is_empty()) {
                t.title = v.trim().to_owned();
            }
            if let Some(v) = tag.artist().filter(|v| !v.trim().is_empty()) {
                t.artist = v.trim().to_owned();
            }
            if let Some(v) = tag.album().filter(|v| !v.trim().is_empty()) {
                t.album = v.trim().to_owned();
            }
            t.year = tag.year();
            if let Some(pic) = tag.pictures().first() {
                let name = format!("{:016x}.jpg", hash(&file));
                let dest = cover_dir.join(name);
                if fs::create_dir_all(cover_dir).is_ok() && fs::write(&dest, pic.data()).is_ok() {
                    t.cover = Some(dest.to_string_lossy().into_owned());
                }
            }
        }
    }
    if t.artist.is_empty() {
        t.artist = path
            .parent()
            .and_then(|p| p.file_name())
            .and_then(|s| s.to_str())
            .unwrap_or("")
            .to_owned();
    }
    t
}

/// Стабильный хэш FNV-1a для имён файлов обложек.
fn hash(s: &str) -> u64 {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in s.bytes() {
        h ^= b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    h
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scans_and_caches() {
        let dir = tempfile::tempdir().unwrap();
        let music = dir.path().join("Кино");
        fs::create_dir_all(&music).unwrap();
        // Не настоящий mp3 — теги не прочтутся, но имя файла и папка разберутся.
        fs::write(music.join("Кино - Группа крови.mp3"), b"not really mp3").unwrap();
        fs::write(music.join("cover.jpg"), b"img").unwrap();
        fs::write(music.join("Звезда.flac"), b"x").unwrap();

        let store = Store::memory().unwrap();
        let folders = vec![dir.path().to_string_lossy().into_owned()];
        let covers = dir.path().join("covers");
        let mut list = scan(&store, &folders, &covers).unwrap();
        list.sort_by(|a, b| a.title.cmp(&b.title));
        assert_eq!(list.len(), 2, "jpg не считается музыкой");
        assert_eq!(list[0].title, "Группа крови");
        assert_eq!(list[0].artist, "Кино");
        assert_eq!(list[1].title, "Звезда");
        assert_eq!(list[1].artist, "Кино", "исполнитель из имени папки");
        assert!(list[0].key.starts_with("local:"));

        // Второй проход берёт из кэша, удалённый файл исчезает.
        fs::remove_file(music.join("Звезда.flac")).unwrap();
        assert_eq!(scan(&store, &folders, &covers).unwrap().len(), 1);
    }
}
