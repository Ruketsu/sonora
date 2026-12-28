//! Статистика прослушиваний: часы, топ исполнителей и треков.

use std::collections::HashMap;

use serde::{Deserialize, Serialize};

use crate::dupes::{groups, DupItem};
use crate::smart::Item;
use crate::{now, Result, Store};

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ArtistStat {
    pub artist: String,
    pub plays: u32,
    pub played_ms: u64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct TrackStat {
    pub key: String,
    pub plays: u32,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Summary {
    pub total_plays: u32,
    pub total_ms: u64,
    /// Прослушиваний за последние 7 / 30 дней.
    pub plays_week: u32,
    pub plays_month: u32,
    /// Сколько треков из набора хоть раз играло.
    pub played_tracks: u32,
    /// Дата первого прослушивания (Unix-секунды), 0 — истории нет.
    pub since: i64,
    pub top_artists: Vec<ArtistStat>,
    pub top_tracks: Vec<TrackStat>,
}

/// Сводка по всей истории. Исполнители берутся из `items` (ключи вне набора
/// учитываются в общих суммах, но не в топе исполнителей).
pub fn summary(store: &Store, items: &[Item], top: usize) -> Result<Summary> {
    let totals = store.totals()?;
    let stats = store.all_stats()?;
    let per_key_ms = store.played_ms_by_key()?;
    let artist_of: HashMap<&str, &str> = items.iter().map(|i| (i.key.as_str(), i.artist.as_str())).collect();

    let mut artists: HashMap<String, ArtistStat> = HashMap::new();
    for (key, st) in &stats {
        if let Some(a) = artist_of.get(key.as_str()).filter(|a| !a.is_empty()) {
            let e = artists.entry(a.to_lowercase()).or_insert_with(|| ArtistStat { artist: (*a).to_owned(), ..Default::default() });
            e.plays += st.plays;
            e.played_ms += per_key_ms.get(key).copied().unwrap_or(0);
        }
    }
    let mut top_artists: Vec<ArtistStat> = artists.into_values().collect();
    top_artists.sort_by(|a, b| b.played_ms.cmp(&a.played_ms).then(b.plays.cmp(&a.plays)));
    top_artists.truncate(top);

    let mut top_tracks: Vec<TrackStat> =
        stats.iter().map(|(k, s)| TrackStat { key: k.clone(), plays: s.plays }).collect();
    top_tracks.sort_by(|a, b| b.plays.cmp(&a.plays).then(a.key.cmp(&b.key)));
    top_tracks.truncate(top);

    let played_tracks = items.iter().filter(|i| stats.contains_key(&i.key)).count() as u32;
    Ok(Summary {
        total_plays: totals.plays,
        total_ms: totals.played_ms,
        plays_week: totals.week,
        plays_month: totals.month,
        played_tracks,
        since: totals.since,
        top_artists,
        top_tracks,
    })
}

/// Трек плейлиста «Сейчас на повторе».
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Repeat {
    /// Трек в формате клиента (JSON).
    pub track: String,
    pub plays: u32,
}

/// «Сейчас на повторе»: чаще всего слушали за `days` дней, минимум дважды. Прослушивания
/// одной песни в разных сервисах складываются.
pub fn on_repeat(store: &Store, days: u32, limit: usize) -> Result<Vec<Repeat>> {
    let rows = store.plays_since(now() - i64::from(days) * 86_400)?;
    let items: Vec<DupItem> = rows
        .iter()
        .map(|(key, json, _, _)| {
            let v: serde_json::Value = serde_json::from_str(json).unwrap_or_default();
            let s = |k: &str| v[k].as_str().unwrap_or("").to_owned();
            let names: Vec<&str> = v["artists"].as_array().into_iter().flatten().filter_map(|a| a["name"].as_str()).collect();
            // «vk:1_2», «sc:3» — сервис; у Яндекса id начинается с цифры.
            let src = key.split(':').next().filter(|p| !p.starts_with(|c: char| c.is_ascii_digit())).unwrap_or("ya");
            DupItem {
                key: key.clone(),
                src: src.to_owned(),
                artist: names.join(", "),
                title: format!("{} {}", s("title"), if s("version").is_empty() { String::new() } else { format!("({})", s("version")) }),
                duration_ms: v["durationMs"].as_u64().unwrap_or(0),
            }
        })
        .collect();
    let mut out: Vec<(u32, u64, usize)> = groups(&items)
        .into_iter()
        // Играем ту копию, что слушали чаще: строки уже отсортированы, она первая.
        .map(|g| (g.iter().map(|&i| rows[i].2).sum(), g.iter().map(|&i| rows[i].3).sum(), g[0]))
        .filter(|(plays, _, _)| *plays >= 2)
        .collect();
    out.sort_by(|a, b| b.0.cmp(&a.0).then(b.1.cmp(&a.1)));
    out.truncate(limit);
    Ok(out.into_iter().map(|(plays, _, i)| Repeat { track: rows[i].1.clone(), plays }).collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn on_repeat_counts_and_glues() {
        let s = Store::memory().unwrap();
        let t = |id: &str, title: &str| format!(r#"{{"id":"{id}","title":"{title}","artists":[{{"name":"Кино"}}],"durationMs":200000}}"#);
        for (id, title, n) in [("1", "Пачка сигарет", 2), ("2", "Звезда", 3), ("vk:5_5", "Пачка сигарет", 2), ("3", "Один раз", 1)] {
            s.history_add(id, &t(id, title)).unwrap();
            for _ in 0..n {
                s.record_play(id, 200_000, 200_000).unwrap();
            }
        }
        s.history_add("4", &t("4", "Пропуск")).unwrap();
        for _ in 0..5 {
            s.record_play("4", 3_000, 200_000).unwrap();
        }
        let r = on_repeat(&s, 30, 30).unwrap();
        assert_eq!(r.iter().map(|x| x.plays).collect::<Vec<_>>(), vec![4, 3]);
        assert!(r[0].track.contains("Пачка") && r[1].track.contains("Звезда"));
        assert_eq!(on_repeat(&s, 30, 1).unwrap().len(), 1);
    }

    #[test]
    fn summary_counts() {
        let s = Store::memory().unwrap();
        s.record_play("a", 200_000, 200_000).unwrap();
        s.record_play("a", 100_000, 200_000).unwrap();
        s.record_play("b", 60_000, 200_000).unwrap();
        s.record_play("x", 10_000, 200_000).unwrap(); // не в наборе
        let items = vec![
            Item { key: "a".into(), artist: "Кино".into(), ..Default::default() },
            Item { key: "b".into(), artist: "Ария".into(), ..Default::default() },
            Item { key: "c".into(), artist: "Кино".into(), ..Default::default() },
        ];
        let sum = summary(&s, &items, 10).unwrap();
        assert_eq!(sum.total_plays, 4);
        assert_eq!(sum.total_ms, 370_000);
        assert_eq!(sum.plays_week, 4);
        assert_eq!(sum.played_tracks, 2);
        assert_eq!(sum.top_artists[0].artist, "Кино");
        assert_eq!(sum.top_artists[0].played_ms, 300_000);
        assert_eq!(sum.top_tracks[0].key, "a");
    }
}
