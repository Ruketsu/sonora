//! Перенос плейлистов в Яндекс Музыку: поиск совпадений и чтение публичных плейлистов Spotify.

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::{Client, Error, Result, Track};

/// Трек из другого сервиса, который нужно найти в Яндексе.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Wanted {
    pub artist: String,
    pub title: String,
    #[serde(default)]
    pub duration_ms: u64,
}

/// Нормализация для сравнения: регистр, ё, скобки (feat., remaster), знаки.
pub fn normalize(s: &str) -> String {
    let mut out = String::new();
    let mut depth = 0i32;
    for c in s.chars() {
        match c {
            '(' | '[' => depth += 1,
            ')' | ']' => depth = (depth - 1).max(0),
            _ if depth > 0 => {}
            _ => out.extend(c.to_lowercase()),
        }
    }
    let out = out.replace('ё', "е");
    let out = out.split(" feat").next().unwrap_or(&out).split(" ft.").next().unwrap_or(&out).split(" - ").next().unwrap_or(&out).to_owned();
    out.chars().map(|c| if c.is_alphanumeric() { c } else { ' ' }).collect::<String>().split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Артист без приписок: «Avantasia (2007)» → «Avantasia», «Юра Борисов - Topic» → «Юра Борисов».
pub fn clean_artist(a: &str) -> String {
    let mut out = String::new();
    let mut depth = 0i32;
    for c in a.chars() {
        match c {
            '(' | '[' => depth += 1,
            ')' | ']' => depth = (depth - 1).max(0),
            _ if depth > 0 => {}
            _ => out.push(c),
        }
    }
    let out = out.split(" - ").next().unwrap_or(&out).to_owned();
    let out = out.trim_end_matches("VEVO").trim_end_matches("Official").trim();
    if out.is_empty() { a.trim().to_owned() } else { out.to_owned() }
}

/// Оценка совпадения трека Яндекса с искомым; `None` — точно не тот.
pub fn score(t: &Track, w: &Wanted) -> Option<i32> {
    if t.available == Some(false) {
        return None;
    }
    let (wt, tt) = (normalize(&w.title), normalize(&t.title));
    if tt.is_empty() || !(tt == wt || tt.starts_with(&wt) || wt.starts_with(&tt)) {
        return None;
    }
    let wa = normalize(&w.artist);
    let first = wa.split(' ').take(3).collect::<Vec<_>>().join(" ");
    let names: Vec<String> = t.artists.iter().map(|a| normalize(&a.name)).collect();
    if !names.iter().any(|n| n == &wa || wa.contains(n.as_str()) || n.contains(&first)) {
        return None;
    }
    let exact = tt == wt && names.iter().any(|n| n == &wa);
    let mut s = 100;
    if tt == wt {
        s += 30;
    }
    if w.duration_ms > 0 {
        if let Some(d) = t.duration_ms {
            let diff = (w.duration_ms as i64 - d as i64).abs() / 1000;
            if diff > 15 {
                // Другая версия того же трека (ремастер, альбомная) — берём, только если
                // совпали и артист, и название; ниже по приоритету, чем близкая длина.
                if !exact {
                    return None;
                }
                s -= 60;
            } else {
                s -= diff as i32 * 3;
            }
        }
    }
    Some(s)
}

impl Client {
    /// Лучшее совпадение трека в Яндекс Музыке.
    pub async fn find_match(&self, w: &Wanted) -> Result<Option<Track>> {
        // Без приписок вроде « - Original Album Version» и «(feat. …)»: они сбивают поиск.
        let clean: String = {
            let t = w.title.split(" - ").next().unwrap_or(&w.title);
            let mut out = String::new();
            let mut depth = 0i32;
            for c in t.chars() {
                match c {
                    '(' | '[' => depth += 1,
                    ')' | ']' => depth = (depth - 1).max(0),
                    _ if depth > 0 => {}
                    _ => out.push(c),
                }
            }
            out.trim().to_owned()
        };
        let artist = clean_artist(&w.artist);
        let title = if clean.is_empty() { w.title.as_str() } else { clean.as_str() };
        let pick = |list: Vec<Track>| list.into_iter().filter_map(|t| score(&t, w).map(|s| (s, t))).max_by_key(|(s, _)| *s).map(|(_, t)| t);
        let r = self.search(&format!("{artist} {title}"), "track", 0).await?;
        if let Some(t) = pick(r.tracks.map(|b| b.results).unwrap_or_default()) {
            return Ok(Some(t));
        }
        // Запасной поиск только по названию: артист в другом сервисе бывает записан иначе.
        if title.chars().count() >= 3 {
            let r = self.search(title, "track", 0).await?;
            return Ok(pick(r.tracks.map(|b| b.results).unwrap_or_default()));
        }
        Ok(None)
    }

    /// Добавляет треки в конец своего плейлиста одним изменением (порциями по 100).
    pub async fn playlist_add_tracks(&self, kind: &str, tracks: &[Track]) -> Result<()> {
        for chunk in tracks.chunks(100) {
            let uid = self.uid()?;
            let pl: Value = self.get(&format!("/users/{uid}/playlists/{kind}"), &[]).await?;
            let revision = pl.get("revision").and_then(Value::as_u64).unwrap_or(1);
            let at = pl.get("trackCount").and_then(Value::as_u64).unwrap_or(0);
            let items: Vec<Value> = chunk
                .iter()
                .map(|t| serde_json::json!({ "id": t.id, "albumId": t.albums.first().map(|a| a.id.clone()).unwrap_or_default() }))
                .collect();
            let diff = serde_json::json!([{ "op": "insert", "at": at, "tracks": items }]);
            let _: Value = self
                .post_form(&format!("/users/{uid}/playlists/{kind}/change-relative"), &[("diff", diff.to_string()), ("revision", revision.to_string())])
                .await?;
        }
        Ok(())
    }
}

/// Публичный плейлист или альбом Spotify по ссылке: название и треки (без входа, до 100 треков).
pub async fn spotify_tracks(http: &reqwest::Client, url: &str) -> Result<(String, Vec<Wanted>)> {
    let (kind, id) = spotify_id(url).ok_or_else(|| Error::Api("это не ссылка на плейлист или альбом Spotify".into()))?;
    let html = http
        .get(format!("https://open.spotify.com/embed/{kind}/{id}"))
        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36")
        .send()
        .await?
        .error_for_status()?
        .text()
        .await?;
    let start = html.find(r#"<script id="__NEXT_DATA__" type="application/json">"#).ok_or_else(|| Error::Parse("Spotify: нет данных страницы".into()))?;
    let json = &html[start..];
    let json = &json[json.find('>').unwrap_or(0) + 1..];
    let json = &json[..json.find("</script>").unwrap_or(json.len())];
    let v: Value = serde_json::from_str(json).map_err(|e| Error::Parse(format!("Spotify: {e}")))?;
    let e = v.pointer("/props/pageProps/state/data/entity").ok_or_else(|| Error::Api("Spotify не отдал плейлист — он приватный или удалён".into()))?;
    let title = e.get("name").or(e.get("title")).and_then(Value::as_str).unwrap_or("Из Spotify").to_owned();
    let list = e
        .get("trackList")
        .and_then(Value::as_array)
        .map(|a| {
            a.iter()
                .filter_map(|t| {
                    let title = t.get("title")?.as_str()?.to_owned();
                    // Исполнители через запятую с неразрывным пробелом; берём первого.
                    let artist = t.get("subtitle").and_then(Value::as_str).unwrap_or("").split(',').next().unwrap_or("").replace('\u{a0}', " ").trim().to_owned();
                    let duration_ms = t.get("duration").and_then(Value::as_u64).unwrap_or(0);
                    Some(Wanted { artist, title, duration_ms })
                })
                .collect()
        })
        .unwrap_or_default();
    Ok((title, list))
}

/// («playlist» | «album», id) из ссылки open.spotify.com/… или spotify:playlist:…
fn spotify_id(url: &str) -> Option<(&'static str, String)> {
    let u = url.trim();
    for kind in ["playlist", "album"] {
        for sep in [format!("/{kind}/"), format!("spotify:{kind}:")] {
            if let Some(rest) = u.split(&sep).nth(1) {
                let id: String = rest.chars().take_while(|c| c.is_ascii_alphanumeric()).collect();
                if id.len() >= 10 {
                    return Some((if kind == "playlist" { "playlist" } else { "album" }, id));
                }
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Artist;

    fn track(artist: &str, title: &str, ms: u64) -> Track {
        Track { title: title.into(), duration_ms: Some(ms), artists: vec![Artist { name: artist.into(), ..Default::default() }], ..Default::default() }
    }

    #[test]
    fn ids_from_links() {
        assert_eq!(spotify_id("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"), Some(("playlist", "37i9dQZF1DXcBWIGoYBM5M".into())));
        assert_eq!(spotify_id("https://open.spotify.com/intl-ru/album/4aawyAB9vmqN3uQ7FjRGTy"), Some(("album", "4aawyAB9vmqN3uQ7FjRGTy".into())));
        assert_eq!(spotify_id("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"), Some(("playlist", "37i9dQZF1DXcBWIGoYBM5M".into())));
        assert_eq!(spotify_id("https://example.com"), None);
    }

    #[test]
    fn matching() {
        let w = Wanted { artist: "Король и Шут".into(), title: "Проклятый старый дом".into(), duration_ms: 254_000 };
        assert!(score(&track("Король и Шут", "Проклятый старый дом", 253_000), &w).is_some());
        assert!(score(&track("Король и Шут", "Лесник", 253_000), &w).is_none());
        assert!(score(&track("Другой", "Проклятый старый дом", 253_000), &w).is_none());
        let w2 = Wanted { artist: "Justice".into(), title: "Flower In A Hurricane (feat. Tame Impala)".into(), duration_ms: 224_877 };
        assert!(score(&track("Justice", "Flower In A Hurricane", 225_000), &w2).is_some());
    }
}
