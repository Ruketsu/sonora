//! Файлы скачанной музыки: понятные имена и теги с обложкой — чтобы треки нормально
//! выглядели в проводнике и в любом другом плеере.

use std::fs;
use std::path::Path;

use lofty::config::WriteOptions;
use lofty::file::{AudioFile, TaggedFileExt};
use lofty::picture::{MimeType, Picture, PictureType};
use lofty::tag::{Accessor, Tag};
use serde::{Deserialize, Serialize};

use crate::{Error, Result};

/// Вид имени файла.
#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum NamePattern {
    /// «Исполнитель - Название»
    #[default]
    ArtistTitle,
    /// «Название - Исполнитель»
    TitleArtist,
    /// «Название»
    Title,
}

impl NamePattern {
    pub fn parse(s: &str) -> Self {
        match s {
            "titleArtist" => Self::TitleArtist,
            "title" => Self::Title,
            _ => Self::ArtistTitle,
        }
    }
}

/// Часть пути без запрещённых знаков (правила Windows — самые строгие, годятся и для Android).
fn clean(s: &str, max: usize) -> String {
    let s: String = s.chars().map(|c| if c.is_control() || r#"\/:*?"<>|"#.contains(c) { '_' } else { c }).collect();
    let s: String = s.split_whitespace().collect::<Vec<_>>().join(" ").chars().take(max).collect();
    let s = s.trim_matches(|c: char| c == '.' || c == ' ').to_owned();
    // CON, NUL, COM1… Windows не даёт использовать даже с расширением.
    let up = s.split('.').next().unwrap_or("").to_uppercase();
    let reserved = ["CON", "PRN", "AUX", "NUL"].contains(&up.as_str())
        || (up.len() == 4 && (up.starts_with("COM") || up.starts_with("LPT")) && up.ends_with(|c: char| c.is_ascii_digit()));
    if reserved {
        format!("_{s}")
    } else {
        s
    }
}

/// Обрезает строку до `max` байт, не разрывая букву.
fn cut(s: &str, max: usize) -> &str {
    let mut n = max.min(s.len());
    while !s.is_char_boundary(n) {
        n -= 1;
    }
    s[..n].trim_end_matches([' ', '.', ','])
}

/// Android и Linux принимают имена до 255 байт, а русская буква — это два. Оставляем запас
/// на « - », id трека и расширение.
const NAME_BYTES: usize = 210;

/// Путь файла внутри папки загрузок без расширения: «Исполнитель/Исполнитель - Название».
/// `artists` — все исполнители через запятую; папка — по первому.
pub fn base_name(artists: &str, title: &str, pattern: NamePattern, by_artist: bool) -> String {
    let (a, t) = (clean(artists, 80), clean(title, 100));
    let t = if t.is_empty() { "Без названия".to_owned() } else { t };
    let (mut a, mut t) = (a.as_str(), t.as_str());
    if a.len() + t.len() > NAME_BYTES {
        t = cut(t, NAME_BYTES.saturating_sub(a.len()).max(120));
        a = cut(a, NAME_BYTES - t.len());
    }
    let name = match pattern {
        _ if a.is_empty() => t.to_owned(),
        NamePattern::ArtistTitle => format!("{a} - {t}"),
        NamePattern::TitleArtist => format!("{t} - {a}"),
        NamePattern::Title => t.to_owned(),
    };
    if !by_artist {
        return name;
    }
    let dir = clean(artists.split(',').next().unwrap_or(""), 80);
    format!("{}/{name}", if dir.is_empty() { "Неизвестный исполнитель" } else { cut(&dir, NAME_BYTES) })
}

/// Записывает в файл название, исполнителя, альбом, год и обложку. Прочие теги не трогает.
pub fn write_tags(path: &Path, title: &str, artists: &str, album: Option<&str>, year: Option<u32>, cover: Option<&Path>) -> Result<()> {
    let bad = |e: lofty::error::LoftyError| Error::Other(format!("теги: {e}"));
    let mut f = lofty::read_from_path(path).map_err(bad)?;
    if f.primary_tag().is_none() {
        let kind = f.primary_tag_type();
        f.insert_tag(Tag::new(kind));
    }
    let tag = f.primary_tag_mut().expect("тег только что добавлен");
    tag.set_title(title.to_owned());
    if !artists.is_empty() {
        tag.set_artist(artists.to_owned());
    }
    if let Some(a) = album.filter(|a| !a.trim().is_empty()) {
        tag.set_album(a.to_owned());
    }
    if let Some(y) = year {
        tag.set_year(y);
    }
    if let Some(img) = cover.and_then(|c| fs::read(c).ok()) {
        let mime = match img.get(..4) {
            Some([0xFF, 0xD8, ..]) => Some(MimeType::Jpeg),
            Some([0x89, b'P', b'N', b'G']) => Some(MimeType::Png),
            _ => None, // webp и прочее многие плееры не понимают
        };
        if let Some(m) = mime {
            tag.remove_picture_type(PictureType::CoverFront);
            tag.push_picture(Picture::new_unchecked(PictureType::CoverFront, Some(m), None, img));
        }
    }
    f.save_to_path(path, WriteOptions::default()).map_err(bad)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn names() {
        use NamePattern::*;
        assert_eq!(base_name("Кино", "Группа крови", ArtistTitle, false), "Кино - Группа крови");
        assert_eq!(base_name("AC/DC, X", "What?  \"Yes\"", TitleArtist, true), "AC_DC/What_ _Yes_ - AC_DC, X");
        assert_eq!(base_name("", "a...", Title, false), "a");
        assert_eq!(base_name("", "", ArtistTitle, true), "Неизвестный исполнитель/Без названия");
        assert_eq!(base_name("..", "con", Title, false), "_con");
        // Длинное русское имя должно влезать в 255 байт вместе с id и расширением.
        let long = base_name(&"Ж".repeat(200), &"Ы".repeat(200), ArtistTitle, false);
        assert!(long.len() <= 213 && long.contains(" - "), "{}", long.len());
        assert!(base_name("", &"😀".repeat(200), Title, false).len() <= 210);
        // Выйти за пределы папки именем нельзя.
        let p = base_name("../../x", "..\\y", ArtistTitle, true);
        assert_eq!(p.split('/').count(), 2);
        assert!(p.split('/').all(|c| c != ".." && !c.contains('\\')));
    }

    #[test]
    fn tags_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let (f, c) = (dir.path().join("a.mp3"), dir.path().join("c.jpg"));
        // 30 кадров MPEG-1 Layer III 128 кбит/с 44,1 кГц (тишина).
        let mut frame = vec![0xFFu8, 0xFB, 0x90, 0x00];
        frame.resize(417, 0);
        fs::write(&f, frame.repeat(30)).unwrap();
        fs::write(&c, [0xFF, 0xD8, 0xFF, 0xE0, 1, 2, 3]).unwrap();
        write_tags(&f, "Название", "Кто-то, Ещё", Some("Альбом"), Some(2020), Some(&c)).unwrap();
        write_tags(&f, "Новое", "Кто-то, Ещё", None, None, Some(&c)).unwrap();
        let t = lofty::read_from_path(&f).unwrap();
        let tag = t.primary_tag().unwrap();
        assert_eq!((tag.title().as_deref(), tag.artist().as_deref(), tag.album().as_deref()), (Some("Новое"), Some("Кто-то, Ещё"), Some("Альбом")));
        assert_eq!(tag.pictures().len(), 1);
        assert!(t.properties().duration().as_millis() > 500);
    }
}
