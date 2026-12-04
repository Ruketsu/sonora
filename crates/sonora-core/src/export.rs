//! Экспорт списков в CSV / M3U и разбор импортируемых списков.

use serde::{Deserialize, Serialize};

use crate::smart::Item;

/// Трек для экспорта: `location` — путь к файлу или ссылка (для M3U).
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct ExportItem {
    #[serde(flatten)]
    pub item: Item,
    pub location: String,
}

fn csv_field(s: &str) -> String {
    if s.contains([',', '"', '\n', '\r']) {
        format!("\"{}\"", s.replace('"', "\"\""))
    } else {
        s.to_owned()
    }
}

/// CSV с заголовком; открывается в Excel/Google Таблицах (UTF-8 с BOM).
pub fn to_csv(items: &[ExportItem]) -> String {
    let mut out = String::from("\u{feff}artist,title,album,year,duration_sec,location\n");
    for e in items {
        let i = &e.item;
        out += &[
            csv_field(&i.artist),
            csv_field(&i.title),
            csv_field(&i.album),
            i.year.map(|y| y.to_string()).unwrap_or_default(),
            (i.duration_ms / 1000).to_string(),
            csv_field(&e.location),
        ]
        .join(",");
        out.push('\n');
    }
    out
}

/// Расширенный M3U: понимают VLC, AIMP, foobar2000 и большинство плееров.
pub fn to_m3u(items: &[ExportItem]) -> String {
    let mut out = String::from("#EXTM3U\n");
    for e in items {
        let i = &e.item;
        out += &format!("#EXTINF:{},{} - {}\n{}\n", i.duration_ms / 1000, i.artist, i.title, e.location);
    }
    out
}

/// Строка импорта: что искать в сервисе.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Wanted {
    pub artist: String,
    pub title: String,
}

fn parse_csv_line(line: &str) -> Vec<String> {
    let mut fields = Vec::new();
    let mut cur = String::new();
    let mut quoted = false;
    let mut chars = line.chars().peekable();
    while let Some(c) = chars.next() {
        match (c, quoted) {
            ('"', true) if chars.peek() == Some(&'"') => {
                cur.push('"');
                chars.next();
            }
            ('"', _) => quoted = !quoted,
            (',' | ';', false) => fields.push(std::mem::take(&mut cur)),
            _ => cur.push(c),
        }
    }
    fields.push(cur);
    fields.into_iter().map(|f| f.trim().to_owned()).collect()
}

fn split_dash(s: &str) -> Option<Wanted> {
    let s = s.trim();
    let (a, t) = s.split_once(" - ").or_else(|| s.split_once(" — ")).or_else(|| s.split_once(" – "))?;
    let (a, t) = (a.trim(), t.trim());
    (!a.is_empty() && !t.is_empty()).then(|| Wanted { artist: a.into(), title: t.into() })
}

/// Разбирает CSV (с колонками artist/title — или «исполнитель»/«название»),
/// M3U (#EXTINF:…,Исполнитель - Название) или просто строки «Исполнитель - Название».
pub fn parse_import(text: &str) -> Vec<Wanted> {
    let text = text.trim_start_matches('\u{feff}');
    let lines: Vec<&str> = text.lines().map(str::trim).filter(|l| !l.is_empty()).collect();
    let Some(first) = lines.first() else { return vec![] };
    let mut out = Vec::new();

    if first.starts_with("#EXTM3U") || lines.iter().any(|l| l.starts_with("#EXTINF")) {
        for l in &lines {
            if let Some(rest) = l.strip_prefix("#EXTINF:") {
                if let Some((_, name)) = rest.split_once(',') {
                    out.extend(split_dash(name));
                }
            }
        }
        return dedup(out);
    }

    let header: Vec<String> = parse_csv_line(first).iter().map(|h| h.to_lowercase()).collect();
    let col = |names: &[&str]| header.iter().position(|h| names.contains(&h.as_str()));
    if let (Some(a), Some(t)) = (col(&["artist", "исполнитель", "artists"]), col(&["title", "название", "track", "трек", "name"])) {
        for l in &lines[1..] {
            let f = parse_csv_line(l);
            if let (Some(artist), Some(title)) = (f.get(a), f.get(t)) {
                if !artist.is_empty() && !title.is_empty() {
                    out.push(Wanted { artist: artist.clone(), title: title.clone() });
                }
            }
        }
        return dedup(out);
    }

    for l in &lines {
        if l.starts_with('#') {
            continue;
        }
        // Имя файла «Исполнитель - Название.mp3» из обычного M3U без #EXTINF.
        let name = l.rsplit(['/', '\\']).next().unwrap_or(l);
        let name = name.rsplit_once('.').filter(|(_, ext)| ext.len() <= 4).map(|(n, _)| n).unwrap_or(name);
        out.extend(split_dash(name));
    }
    dedup(out)
}

fn dedup(list: Vec<Wanted>) -> Vec<Wanted> {
    let mut seen = std::collections::HashSet::new();
    list.into_iter()
        .filter(|w| seen.insert((w.artist.to_lowercase(), w.title.to_lowercase())))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn e(artist: &str, title: &str, loc: &str) -> ExportItem {
        ExportItem {
            item: Item { artist: artist.into(), title: title.into(), duration_ms: 240_000, ..Default::default() },
            location: loc.into(),
        }
    }

    #[test]
    fn csv_roundtrip() {
        let items = vec![e("Кино", "Группа крови", "https://music.yandex.ru/track/1"), e("A, B", "Say \"hi\"", "")];
        let csv = to_csv(&items);
        assert!(csv.contains("\"A, B\",\"Say \"\"hi\"\"\""));
        let back = parse_import(&csv);
        assert_eq!(back, vec![
            Wanted { artist: "Кино".into(), title: "Группа крови".into() },
            Wanted { artist: "A, B".into(), title: "Say \"hi\"".into() },
        ]);
    }

    #[test]
    fn m3u_and_plain() {
        let m3u = to_m3u(&[e("Кино", "Звезда", "/music/kino.mp3")]);
        assert!(m3u.starts_with("#EXTM3U\n#EXTINF:240,Кино - Звезда\n/music/kino.mp3"));
        assert_eq!(parse_import(&m3u), vec![Wanted { artist: "Кино".into(), title: "Звезда".into() }]);

        let plain = "Ария - Беспечный ангел\nкакой-то мусор\nD:\\Music\\Ария - Штиль.mp3\nАрия — Беспечный ангел";
        assert_eq!(parse_import(plain), vec![
            Wanted { artist: "Ария".into(), title: "Беспечный ангел".into() },
            Wanted { artist: "Ария".into(), title: "Штиль".into() },
        ]);
    }
}
