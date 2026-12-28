//! Дубли: один и тот же трек из разных сервисов и своих файлов.
//! Ремиксы, концертные записи и каверы — разные треки: сомневаемся — не склеиваем.

use std::collections::HashMap;

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct DupItem {
    /// Id трека: одинаковый id — точно тот же трек.
    pub key: String,
    /// Откуда трек. Внутри одного сервиса похожие треки не склеиваем: это сингл и альбом.
    pub src: String,
    /// Все исполнители через запятую.
    pub artist: String,
    /// Название вместе с версией («Песня (Remix)»).
    pub title: String,
    pub duration_ms: u64,
}

/// Насколько может отличаться длина одной записи в разных сервисах.
const GAP_MS: u64 = 4_000;

/// Приписки, которые не меняют саму запись.
const NOISE: [&str; 13] =
    ["feat", "ft", "prod", "official", "audio", "video", "lyric", "music video", "explicit", "клип", "официальн", "премьера", "текст"];

fn words(s: &str) -> String {
    let s = s.to_lowercase().replace('ё', "е");
    s.chars().map(|c| if c.is_alphanumeric() { c } else { ' ' }).collect::<String>().split_whitespace().collect::<Vec<_>>().join(" ")
}

fn artists(s: &str) -> Vec<String> {
    let mut s = format!(" {} ", s.to_lowercase());
    for sep in [" feat. ", " feat ", " ft. ", " ft ", " x ", " & ", ";", "/"] {
        s = s.replace(sep, ",");
    }
    s.split(',').map(words).filter(|a| !a.is_empty()).collect()
}

fn title(s: &str, artists_: &[String]) -> String {
    let mut s = s.to_lowercase();
    // «Исполнитель - Песня»: так подписывают в SoundCloud и в файлах.
    if let Some((l, r)) = s.split_once(" - ") {
        if artists(l).iter().any(|a| artists_.contains(a)) {
            s = r.to_owned();
        }
    }
    // Скобки: шум убираем, остальное («remix», «live») — часть названия.
    let mut out = String::new();
    let mut rest = s.as_str();
    while let Some(i) = rest.find(['(', '[']) {
        let close = if rest[i..].starts_with('(') { ')' } else { ']' };
        let Some(j) = rest[i..].find(close) else { break };
        let inner = words(&rest[i + 1..i + j]);
        out.push_str(&rest[..i]);
        if !NOISE.iter().any(|n| inner.starts_with(n)) {
            out.push(' ');
            out.push_str(&inner);
        }
        out.push(' ');
        rest = &rest[i + j + 1..];
    }
    out.push_str(rest);
    for cut in [" feat. ", " feat ", " ft. "] {
        if let Some(i) = out.find(cut) {
            out.truncate(i);
        }
    }
    words(&out)
}

/// Группы одинаковых треков (номера в `items`), в порядке первого появления.
pub fn groups(items: &[DupItem]) -> Vec<Vec<usize>> {
    let mut out: Vec<Vec<usize>> = Vec::new();
    let mut by_key: HashMap<&str, usize> = HashMap::new();
    let mut by_title: HashMap<String, Vec<usize>> = HashMap::new();
    let who: Vec<Vec<String>> = items.iter().map(|i| artists(&i.artist)).collect();
    for (n, it) in items.iter().enumerate() {
        if let Some(&g) = by_key.get(it.key.as_str()).filter(|_| !it.key.is_empty()) {
            out[g].push(n);
            continue;
        }
        let t = title(&it.title, &who[n]);
        let same = by_title.get(&t).filter(|_| !t.is_empty()).and_then(|gs| {
            gs.iter().copied().find(|&g| {
                out[g].iter().all(|&m| items[m].src != it.src)
                    && out[g].iter().all(|&m| who[m].iter().any(|a| who[n].contains(a)))
                    && out[g].iter().all(|&m| {
                        let (a, b) = (items[m].duration_ms, it.duration_ms);
                        a == 0 || b == 0 || a.abs_diff(b) <= GAP_MS
                    })
            })
        });
        let g = match same {
            Some(g) => {
                out[g].push(n);
                g
            }
            None => {
                out.push(vec![n]);
                by_title.entry(t).or_default().push(out.len() - 1);
                out.len() - 1
            }
        };
        by_key.insert(&it.key, g);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn it(src: &str, artist: &str, title: &str, sec: u64) -> DupItem {
        DupItem { key: format!("{src}:{artist}{title}{sec}"), src: src.into(), artist: artist.into(), title: title.into(), duration_ms: sec * 1000 }
    }

    #[test]
    fn glues_same_recording() {
        let g = groups(&[
            it("ya", "Кино", "Звёзды", 200),
            it("vk", "КИНО", "Звезды (Official Audio)", 202),
            it("file", "Кино", "Кино - Звезды", 0),
            it("ya", "Miyagi, Эндшпиль", "I Got Love", 280),
            it("sp", "Miyagi & Эндшпиль feat. Рем Дигга", "I Got Love (feat. Рем Дигга)", 281),
        ]);
        assert_eq!(g, vec![vec![0, 1, 2], vec![3, 4]]);
    }

    #[test]
    fn keeps_different_recordings() {
        let g = groups(&[
            it("ya", "Кино", "Группа крови", 280),
            it("vk", "Кино", "Группа крови (Remix)", 281),   // ремикс
            it("vk", "Кино", "Группа крови", 340),            // другая длина — концерт
            it("sp", "Кавер-группа", "Группа крови", 280),    // другой исполнитель
            it("ya", "Кино", "Группа крови", 281),            // тот же сервис: сингл и альбом
            it("sc", "Кино", "Группа крови - Live", 280),
        ]);
        assert_eq!(g.len(), 6);
    }

    #[test]
    fn same_id_is_one_track() {
        let a = it("ya", "А", "Б", 100);
        assert_eq!(groups(&[a.clone(), it("ya", "В", "Г", 100), a]), vec![vec![0, 2], vec![1]]);
        assert_eq!(groups(&[it("ya", "А", "???", 1), it("vk", "А", "!!!", 1)]).len(), 2);
    }
}
