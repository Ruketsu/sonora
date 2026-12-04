//! Умные плейлисты: правила-фильтры над набором треков с учётом истории прослушиваний.
//! «Давно не слушал» — готовый набор правил ([`Rules::forgotten`]).

use std::collections::HashMap;

use rand::seq::SliceRandom;
use serde::{Deserialize, Serialize};

use crate::{now, Result, Stats, Store};

/// Минимальное описание трека для правил (любой источник).
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct Item {
    pub key: String,
    pub artist: String,
    pub title: String,
    pub album: String,
    pub year: Option<u32>,
    pub duration_ms: u64,
    pub downloaded: bool,
}

#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub enum SortBy {
    /// Как в исходном списке (для лайков — сначала новые).
    #[default]
    Original,
    MostPlayed,
    /// Сначала те, что слушали давнее всего (никогда не слушанные — в начале).
    LeastRecent,
    Random,
}

/// Правила умного плейлиста. Пустые поля не фильтруют.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct Rules {
    pub name: String,
    /// Подстрока в исполнителе (без учёта регистра).
    pub artist: Option<String>,
    /// Подстрока в исполнителе, названии или альбоме.
    pub text: Option<String>,
    pub year_from: Option<u32>,
    pub year_to: Option<u32>,
    pub min_duration_sec: Option<u32>,
    pub max_duration_sec: Option<u32>,
    /// Ни разу не слушал.
    pub never_played: bool,
    /// Слушал не меньше N раз.
    pub min_plays: Option<u32>,
    /// Последний раз слушал больше N дней назад (никогда не слушанные — подходят).
    pub not_played_days: Option<u32>,
    pub downloaded_only: bool,
    pub sort: SortBy,
    pub limit: Option<u32>,
}

impl Rules {
    /// «Давно не слушал»: слушал хотя бы раз, но не меньше 30 дней назад; давние — первыми.
    pub fn forgotten() -> Self {
        Rules {
            name: "Давно не слушал".into(),
            min_plays: Some(1),
            not_played_days: Some(30),
            sort: SortBy::LeastRecent,
            ..Default::default()
        }
    }

    /// Лайкнуто, но ни разу не слушал в Sonora.
    pub fn never() -> Self {
        Rules { name: "Ещё не слушал".into(), never_played: true, sort: SortBy::Random, ..Default::default() }
    }
}

fn contains(hay: &str, needle: &Option<String>) -> bool {
    match needle {
        Some(n) if !n.trim().is_empty() => hay.to_lowercase().contains(&n.trim().to_lowercase()),
        _ => true,
    }
}

fn matches(it: &Item, r: &Rules, st: Option<&Stats>, t: i64) -> bool {
    if !contains(&it.artist, &r.artist) {
        return false;
    }
    if !contains(&format!("{} {} {}", it.artist, it.title, it.album), &r.text) {
        return false;
    }
    if r.year_from.is_some() || r.year_to.is_some() {
        let Some(y) = it.year else { return false };
        if r.year_from.is_some_and(|f| y < f) || r.year_to.is_some_and(|to| y > to) {
            return false;
        }
    }
    let sec = (it.duration_ms / 1000) as u32;
    if r.min_duration_sec.is_some_and(|m| sec < m) || r.max_duration_sec.is_some_and(|m| sec > m) {
        return false;
    }
    let plays = st.map(|s| s.plays).unwrap_or(0);
    if r.never_played && plays > 0 {
        return false;
    }
    if r.min_plays.is_some_and(|m| plays < m) {
        return false;
    }
    if let Some(days) = r.not_played_days {
        let last = st.map(|s| s.last_at).unwrap_or(0);
        if last > 0 && t - last < days as i64 * 86_400 {
            return false;
        }
    }
    if r.downloaded_only && !it.downloaded {
        return false;
    }
    true
}

/// Ключи треков, подходящих под правила, в нужном порядке.
pub fn apply(store: &Store, items: &[Item], rules: &Rules) -> Result<Vec<String>> {
    let stats = store.all_stats()?;
    Ok(apply_with(&stats, items, rules, now()))
}

pub(crate) fn apply_with(stats: &HashMap<String, Stats>, items: &[Item], r: &Rules, t: i64) -> Vec<String> {
    let mut out: Vec<&Item> = items.iter().filter(|it| matches(it, r, stats.get(&it.key), t)).collect();
    let plays = |it: &Item| stats.get(&it.key).map(|s| s.plays).unwrap_or(0);
    let last = |it: &Item| stats.get(&it.key).map(|s| s.last_at).unwrap_or(0);
    match r.sort {
        SortBy::Original => {}
        SortBy::MostPlayed => out.sort_by_key(|it| std::cmp::Reverse(plays(it))),
        SortBy::LeastRecent => out.sort_by_key(|it| last(it)),
        SortBy::Random => out.shuffle(&mut rand::thread_rng()),
    }
    if let Some(l) = r.limit.filter(|l| *l > 0) {
        out.truncate(l as usize);
    }
    out.into_iter().map(|it| it.key.clone()).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn it(key: &str, artist: &str, year: u32, sec: u64) -> Item {
        Item { key: key.into(), artist: artist.into(), title: key.into(), year: Some(year), duration_ms: sec * 1000, ..Default::default() }
    }

    #[test]
    fn filters_and_sorts() {
        let t = 100 * 86_400;
        let mut stats = HashMap::new();
        stats.insert("a".to_string(), Stats { plays: 5, completes: 5, skips: 0, last_at: t - 40 * 86_400 });
        stats.insert("b".to_string(), Stats { plays: 2, completes: 1, skips: 1, last_at: t - 1 * 86_400 });
        stats.insert("c".to_string(), Stats { plays: 1, completes: 1, skips: 0, last_at: t - 90 * 86_400 });
        let items = vec![it("a", "Кино", 1988, 240), it("b", "Кино", 2005, 200), it("c", "Ария", 1987, 400), it("d", "Ария", 2010, 180)];

        // Давно не слушал: a (40 дней) и c (90 дней), c — первым; b слушали вчера, d — ни разу.
        assert_eq!(apply_with(&stats, &items, &Rules::forgotten(), t), vec!["c", "a"]);
        // Ни разу не слушал.
        let mut never = Rules::never();
        never.sort = SortBy::Original;
        assert_eq!(apply_with(&stats, &items, &never, t), vec!["d"]);
        // Исполнитель + годы + сортировка по прослушиваниям.
        let r = Rules { artist: Some("кино".into()), year_from: Some(1980), year_to: Some(2010), sort: SortBy::MostPlayed, ..Default::default() };
        assert_eq!(apply_with(&stats, &items, &r, t), vec!["a", "b"]);
        // Длительность и лимит.
        let r = Rules { min_duration_sec: Some(190), limit: Some(2), ..Default::default() };
        assert_eq!(apply_with(&stats, &items, &r, t), vec!["a", "b"]);
    }
}
