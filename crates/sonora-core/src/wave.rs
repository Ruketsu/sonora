//! Своя волна: бесконечный поток по заданному набору треков (скачанные, локальные, лайки)
//! без серверных рекомендаций.
//!
//! Следующий трек выбирается случайно, но с весами:
//! - лайкнутые и часто дослушиваемые — чаще, часто пропускаемые — реже;
//! - недавно игравшие — сильно реже (не крутим одно и то же), давно забытые любимые — чуть чаще;
//! - похожие на текущий трек (граф похожести из сервиса) — значительно чаще: волна «течёт»;
//! - тот же исполнитель, что сейчас, — немного чаще, но не три раза подряд.

use std::collections::{HashMap, HashSet};

use rand::distributions::{Distribution, WeightedIndex};
use rand::Rng;
use serde::{Deserialize, Serialize};

use crate::{now, Result, Stats, Store};

/// Трек-кандидат для волны. `key` — тот же ключ, что в истории и графе похожести.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Candidate {
    pub key: String,
    /// Основной исполнитель (для разнесения и непрерывности); регистр не важен.
    pub artist: String,
    pub liked: bool,
}

/// Подобрать `count` следующих треков волны.
///
/// `seed` — текущий трек (от него «течёт» волна), `session` — уже сыгранное/стоящее
/// в очереди в этой сессии (не повторяем).
pub fn next(store: &Store, pool: &[Candidate], seed: Option<&str>, session: &[String], count: usize) -> Result<Vec<String>> {
    next_with(store, pool, seed, session, count, &mut rand::thread_rng())
}

pub fn next_with(
    store: &Store,
    pool: &[Candidate],
    seed: Option<&str>,
    session: &[String],
    count: usize,
    rng: &mut impl Rng,
) -> Result<Vec<String>> {
    if pool.is_empty() || count == 0 {
        return Ok(vec![]);
    }
    let stats = store.all_stats()?;
    let recent: HashMap<String, usize> =
        store.recent(50)?.into_iter().enumerate().map(|(i, k)| (k, i)).collect();
    let by_key: HashMap<&str, &Candidate> = pool.iter().map(|c| (c.key.as_str(), c)).collect();
    let t = now();

    let mut used: HashSet<String> = session.iter().cloned().collect();
    // Если пул меньше сессии — разрешаем повторы, иначе волна остановится.
    if pool.iter().all(|c| used.contains(&c.key)) {
        used.clear();
    }
    let mut out = Vec::with_capacity(count);
    let mut seed: Option<String> = seed.map(str::to_owned);
    let mut last_artists: Vec<String> = seed
        .as_deref()
        .and_then(|k| by_key.get(k))
        .map(|c| vec![norm(&c.artist)])
        .unwrap_or_default();

    for _ in 0..count {
        let (fwd, back) = match &seed {
            Some(s) => (store.similar(s)?, store.similar_to(s)?.into_iter().collect::<HashSet<_>>()),
            None => (vec![], HashSet::new()),
        };
        let fwd_rank: HashMap<&str, usize> = fwd.iter().enumerate().map(|(i, k)| (k.as_str(), i)).collect();
        let seed_artist = last_artists.last().cloned().unwrap_or_default();

        let collect = |strict: bool| {
            let mut keys = Vec::new();
            let mut weights = Vec::new();
            for c in pool {
                if used.contains(&c.key) {
                    continue;
                }
                let artist = norm(&c.artist);
                if strict && third_in_row(&artist, &last_artists) {
                    continue;
                }
                let w = weight(c, stats.get(&c.key), recent.get(&c.key).copied(), t)
                    * similarity(c, &fwd_rank, fwd.len(), &back)
                    * artist_factor(&artist, &seed_artist);
                if w > 0.0 {
                    keys.push(c.key.clone());
                    weights.push(w);
                }
            }
            (keys, weights)
        };
        // Сначала без третьего трека исполнителя подряд; если остался только он — разрешаем.
        let (mut keys, mut weights) = collect(true);
        if keys.is_empty() {
            (keys, weights) = collect(false);
        }
        if keys.is_empty() {
            if used.is_empty() {
                break;
            }
            used.clear(); // круг пройден — начинаем новый
            continue;
        }
        let idx = WeightedIndex::new(&weights).map(|d| d.sample(rng)).unwrap_or(0);
        let picked = keys.swap_remove(idx);
        if let Some(c) = by_key.get(picked.as_str()) {
            last_artists.push(norm(&c.artist));
            if last_artists.len() > 2 {
                last_artists.remove(0);
            }
        }
        used.insert(picked.clone());
        seed = Some(picked.clone());
        out.push(picked);
    }
    Ok(out)
}

fn norm(s: &str) -> String {
    s.trim().to_lowercase()
}

/// Базовый вес трека по лайку и истории.
fn weight(c: &Candidate, st: Option<&Stats>, recent_pos: Option<usize>, now: i64) -> f64 {
    let mut w = 1.0;
    if c.liked {
        w *= 1.4;
    }
    if let Some(s) = st {
        if s.plays > 0 {
            let completion = (s.completes as f64 + 1.0) / (s.plays as f64 + 2.0);
            w *= 0.5 + completion; // 0.5..1.5
            w *= 0.8f64.powi(s.skips.min(5) as i32);
        }
        let age = now - s.last_at;
        if s.last_at > 0 {
            w *= match age {
                a if a < 2 * 3600 => 0.05,
                a if a < 24 * 3600 => 0.3,
                a if a < 7 * 24 * 3600 => 0.7,
                a if a > 30 * 24 * 3600 && s.completes > 0 => 1.3, // забытое любимое
                _ => 1.0,
            };
        }
    }
    if let Some(pos) = recent_pos {
        // Среди последних 50 прослушиваний: чем свежее, тем сильнее штраф.
        w *= 0.1 + 0.9 * (pos as f64 / 50.0);
    }
    w
}

/// Насколько кандидат похож на текущий трек по графу.
fn similarity(c: &Candidate, fwd_rank: &HashMap<&str, usize>, fwd_len: usize, back: &HashSet<String>) -> f64 {
    let mut m = 1.0;
    if let Some(&r) = fwd_rank.get(c.key.as_str()) {
        m *= 4.0 - 2.5 * (r as f64 / fwd_len.max(1) as f64); // 4.0 у самого похожего .. 1.5
    }
    if back.contains(&c.key) {
        m *= 2.0;
    }
    m
}

/// Был бы третьим подряд треком того же исполнителя.
fn third_in_row(artist: &str, last: &[String]) -> bool {
    !artist.is_empty() && last.len() >= 2 && last.iter().all(|a| a == artist)
}

/// Непрерывность по исполнителю: тот же, что сейчас, — немного чаще.
fn artist_factor(artist: &str, seed_artist: &str) -> f64 {
    if !artist.is_empty() && artist == seed_artist {
        1.6
    } else {
        1.0
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use rand::rngs::StdRng;
    use rand::SeedableRng;

    fn c(key: &str, artist: &str) -> Candidate {
        Candidate { key: key.into(), artist: artist.into(), liked: false }
    }

    #[test]
    fn no_repeats_within_pool() {
        let s = Store::memory().unwrap();
        let pool: Vec<_> = (0..20).map(|i| c(&format!("t{i}"), &format!("a{}", i % 5))).collect();
        let picked = next_with(&s, &pool, None, &[], 20, &mut StdRng::seed_from_u64(1)).unwrap();
        let uniq: HashSet<_> = picked.iter().collect();
        assert_eq!(picked.len(), 20);
        assert_eq!(uniq.len(), 20, "за один круг треки не повторяются");
    }

    #[test]
    fn same_artist_not_three_in_row() {
        let s = Store::memory().unwrap();
        let mut pool: Vec<_> = (0..10).map(|i| c(&format!("x{i}"), "One")).collect();
        pool.extend((0..10).map(|i| c(&format!("y{i}"), &format!("other{i}"))));
        for seed in 0..20 {
            let picked = next_with(&s, &pool, None, &[], 15, &mut StdRng::seed_from_u64(seed)).unwrap();
            let artists: Vec<bool> = picked.iter().map(|k| k.starts_with('x')).collect();
            assert!(!artists.windows(3).any(|w| w.iter().all(|&b| b)), "три подряд от одного исполнителя: {picked:?}");
        }
    }

    #[test]
    fn similar_tracks_preferred() {
        let s = Store::memory().unwrap();
        let pool: Vec<_> = (0..50).map(|i| c(&format!("t{i}"), &format!("a{i}"))).collect();
        s.set_similar("t0", &["t1".into()]).unwrap();
        let mut hits = 0;
        for seed in 0..200 {
            let p = next_with(&s, &pool, Some("t0"), &["t0".into()], 1, &mut StdRng::seed_from_u64(seed)).unwrap();
            if p[0] == "t1" {
                hits += 1;
            }
        }
        // Без графа шанс ~1/49 (≈4 из 200); с графом — заметно выше.
        assert!(hits > 12, "похожий трек выбран лишь {hits} раз из 200");
    }

    #[test]
    fn just_played_is_avoided() {
        let s = Store::memory().unwrap();
        let pool = vec![c("a", "1"), c("b", "2")];
        s.record_play("a", 200_000, 200_000).unwrap();
        let mut a = 0;
        for seed in 0..200 {
            if next_with(&s, &pool, None, &[], 1, &mut StdRng::seed_from_u64(seed)).unwrap()[0] == "a" {
                a += 1;
            }
        }
        assert!(a < 20, "только что игравший трек выбран {a} раз из 200");
    }
}
