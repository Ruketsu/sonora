//! Перенос плейлиста из другого сервиса в VK: поиск лучшего совпадения трека.

use crate::models::Audio;

/// Нормализация для сравнения: регистр, ё, скобки (feat., remix-пометки), знаки.
pub fn normalize(s: &str) -> String {
    let mut out = String::new();
    let mut depth = 0;
    for c in s.chars() {
        match c {
            '(' | '[' => depth += 1,
            ')' | ']' => depth = (depth - 1).max(0),
            _ if depth > 0 => {}
            _ => out.extend(c.to_lowercase()),
        }
    }
    let out = out.replace('ё', "е");
    let out = out.split(" feat").next().unwrap_or(&out).split(" ft.").next().unwrap_or(&out).to_owned();
    out.chars().map(|c| if c.is_alphanumeric() { c } else { ' ' }).collect::<String>().split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Похоже ли найденное на другую запись (кавер, ремикс, концерт…), хотя просили не её.
pub fn other_version(found: &str, wanted: &str) -> bool {
    const MARKS: [&str; 19] = [
        "cover", "кавер", "remix", "ремикс", "karaoke", "караоке", "instrumental", "минус", "минусовка", "live", "концерт", "slowed", "speed", "sped", "nightcore", "reverb", "bass", "acoustic", "пародия",
    ];
    let words = |s: &str| s.to_lowercase().split(|c: char| !c.is_alphanumeric()).map(str::to_owned).collect::<Vec<_>>();
    let (f, w) = (words(found), words(wanted));
    MARKS.iter().any(|m| f.iter().any(|x| x == m) && !w.iter().any(|x| x == m))
}

/// Оценка совпадения (больше — лучше); `None` — точно не тот трек.
pub fn score(a: &Audio, artist: &str, title: &str, duration_s: u32) -> Option<i32> {
    let (ta, tt) = (normalize(artist), normalize(title));
    let (va, vt) = (normalize(&a.artist), normalize(&a.title));
    let title_ok = vt == tt || (!tt.is_empty() && (vt.starts_with(&tt) || tt.starts_with(&vt)));
    if !title_ok {
        return None;
    }
    // Первый артист Яндекса должен встречаться у VK (там артисты часто склеены через запятую).
    let first = ta.split(' ').take(3).collect::<Vec<_>>().join(" ");
    let artist_ok = va == ta || va.contains(&first) || ta.contains(&va);
    if !artist_ok {
        return None;
    }
    let exact = vt == tt && va == ta;
    let mut s = 100;
    if vt == tt {
        s += 30;
    }
    if va == ta {
        s += 20;
    }
    if duration_s > 0 && a.duration > 0 {
        let d = (duration_s as i32 - a.duration as i32).abs();
        if d > 15 {
            // Другая версия того же трека — только при точном совпадении артиста и названия.
            if !exact {
                return None;
            }
            s -= 60;
        } else {
            s -= d * 3;
        }
    }
    Some(s)
}

/// Лучшее совпадение из выдачи поиска.
pub fn best<'a>(found: &'a [Audio], artist: &str, title: &str, duration_s: u32) -> Option<&'a Audio> {
    found
        .iter()
        .filter(|a| !a.url.contains("audio_api_unavailable") || a.url.is_empty())
        .filter_map(|a| score(a, artist, title, duration_s).map(|s| (s - if other_version(&a.title, title) { 50 } else { 0 }, a)))
        .max_by_key(|(s, _)| *s)
        .map(|(_, a)| a)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn audio(artist: &str, title: &str, d: u32) -> Audio {
        Audio { artist: artist.into(), title: title.into(), duration: d, ..Default::default() }
    }

    #[test]
    fn matches_with_feat_and_brackets() {
        let a = audio("Король и Шут", "Проклятый старый дом", 254);
        assert!(score(&a, "Король и Шут", "Проклятый старый дом", 253).is_some());
        let b = audio("Artist feat. Other", "Song (Remastered 2011)", 200);
        assert!(score(&b, "Artist", "Song", 201).is_some());
    }

    #[test]
    fn sees_other_versions() {
        assert!(other_version("Группа Крови (GERMAN COVER)", "Группа крови"));
        assert!(!other_version("Song (Remix)", "Song (Remix)"));
        assert!(!other_version("Alive", "Alive"));
    }

    #[test]
    fn rejects_wrong_track_or_length() {
        assert!(score(&audio("A", "Other song", 200), "A", "Song", 200).is_none());
        assert!(score(&audio("A feat. B", "Song (Live)", 300), "A", "Song", 200).is_some());
        assert!(score(&audio("Ab", "Song", 300), "A", "Song", 200).is_none());
        assert!(score(&audio("B", "Song", 200), "A", "Song", 200).is_none());
    }

    #[test]
    fn picks_closest_duration() {
        let list = [audio("A", "Song", 190), audio("A", "Song", 201)];
        assert_eq!(best(&list, "A", "Song", 200).unwrap().duration, 201);
    }
}
