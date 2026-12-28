use std::collections::HashMap;
use std::path::Path;
use std::sync::Mutex;

use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};

use crate::library::LocalTrack;
use crate::{now, Result};

/// Сводка прослушиваний одного трека.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Stats {
    pub plays: u32,
    /// Дослушано (≥ 80% или до конца).
    pub completes: u32,
    /// Пропущено в первые 30 секунд.
    pub skips: u32,
    /// Последнее прослушивание, Unix-секунды; 0 — ни разу.
    pub last_at: i64,
}

/// Общие суммы по истории прослушиваний.
#[derive(Debug, Clone, Default)]
pub struct Totals {
    pub plays: u32,
    pub played_ms: u64,
    pub since: i64,
    pub week: u32,
    pub month: u32,
}

/// Запись истории: трек (JSON клиента), время последнего прослушивания (unix, сек) и сколько раз подряд.
#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HistoryItem {
    pub key: String,
    pub track: String,
    pub at: i64,
    pub count: u32,
}

/// SQLite-хранилище Sonora. Потокобезопасно (одно соединение под мьютексом —
/// нагрузка маленькая, а так проще и надёжнее на Android).
pub struct Store {
    conn: Mutex<Connection>,
}

const SCHEMA: &str = r#"
CREATE TABLE IF NOT EXISTS plays (
    key TEXT NOT NULL,
    at INTEGER NOT NULL,
    played_ms INTEGER NOT NULL,
    duration_ms INTEGER NOT NULL,
    completed INTEGER NOT NULL,
    skipped INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS plays_key ON plays(key);
CREATE INDEX IF NOT EXISTS plays_at ON plays(at);

CREATE TABLE IF NOT EXISTS similar (
    key TEXT NOT NULL,
    other TEXT NOT NULL,
    rank INTEGER NOT NULL,
    PRIMARY KEY (key, other)
);
CREATE TABLE IF NOT EXISTS similar_done (
    key TEXT PRIMARY KEY,
    at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS local_files (
    path TEXT PRIMARY KEY,
    mtime INTEGER NOT NULL,
    size INTEGER NOT NULL,
    json TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    key TEXT NOT NULL,
    track TEXT NOT NULL,
    at INTEGER NOT NULL,
    count INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS settings (
    name TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
"#;

impl Store {
    pub fn open(path: impl AsRef<Path>) -> Result<Self> {
        if let Some(dir) = path.as_ref().parent() {
            std::fs::create_dir_all(dir)?;
        }
        let conn = Connection::open(path)?;
        conn.pragma_update(None, "journal_mode", "WAL")?;
        conn.execute_batch(SCHEMA)?;
        Ok(Self { conn: Mutex::new(conn) })
    }

    #[cfg(test)]
    pub fn memory() -> Result<Self> {
        let conn = Connection::open_in_memory()?;
        conn.execute_batch(SCHEMA)?;
        Ok(Self { conn: Mutex::new(conn) })
    }

    // ---------- история ----------

    /// Записывает прослушивание. Пропуском считается < 30 сек и < половины трека,
    /// дослушиванием — ≥ 80% длительности.
    pub fn record_play(&self, key: &str, played_ms: u64, duration_ms: u64) -> Result<()> {
        let completed = duration_ms > 0 && played_ms * 10 >= duration_ms * 8;
        let skipped = played_ms < 30_000 && (duration_ms == 0 || played_ms * 2 < duration_ms);
        self.conn.lock().unwrap().execute(
            "INSERT INTO plays(key, at, played_ms, duration_ms, completed, skipped) VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params![key, now(), played_ms as i64, duration_ms as i64, completed, skipped],
        )?;
        Ok(())
    }

    /// История треков для показа. Повторы подряд (репит) — одна запись со счётчиком.
    /// `track_json` — трек в формате клиента, чтобы показать его без сети.
    pub fn history_add(&self, key: &str, track_json: &str) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        let last: Option<(i64, String)> =
            conn.query_row("SELECT id, key FROM history ORDER BY id DESC LIMIT 1", [], |r| Ok((r.get(0)?, r.get(1)?))).optional()?;
        match last {
            Some((id, k)) if k == key => {
                conn.execute("UPDATE history SET count = count + 1, at = ?1, track = ?2 WHERE id = ?3", params![now(), track_json, id])?;
            }
            _ => {
                conn.execute("INSERT INTO history(key, track, at) VALUES (?1, ?2, ?3)", params![key, track_json, now()])?;
                // Храним последние 5000 записей — это несколько месяцев истории по дням.
                conn.execute("DELETE FROM history WHERE id <= (SELECT MAX(id) FROM history) - 5000", [])?;
            }
        }
        Ok(())
    }

    /// Последние записи истории, новые сверху.
    pub fn history(&self, limit: u32) -> Result<Vec<HistoryItem>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare("SELECT key, track, at, count FROM history ORDER BY id DESC LIMIT ?1")?;
        let rows = st.query_map([limit], |r| {
            Ok(HistoryItem { key: r.get(0)?, track: r.get(1)?, at: r.get(2)?, count: r.get::<_, i64>(3)? as u32 })
        })?;
        Ok(rows.collect::<std::result::Result<Vec<_>, _>>()?)
    }

    /// Слушали с момента `since`: (ключ, трек из истории, сколько раз, сколько мс). Пропуски не считаются.
    pub(crate) fn plays_since(&self, since: i64) -> Result<Vec<(String, String, u32, u64)>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare(
            "SELECT p.key, h.track, p.n, p.ms FROM
               (SELECT key, COUNT(*) AS n, SUM(played_ms) AS ms, MAX(at) AS last FROM plays WHERE at >= ?1 AND skipped = 0 GROUP BY key) p
             JOIN (SELECT key, MAX(id) AS id FROM history GROUP BY key) l ON l.key = p.key
             JOIN history h ON h.id = l.id
             ORDER BY p.n DESC, p.ms DESC, p.last DESC",
        )?;
        let rows = st.query_map([since], |r| Ok((r.get(0)?, r.get(1)?, r.get::<_, i64>(2)? as u32, r.get::<_, i64>(3)? as u64)))?;
        Ok(rows.collect::<std::result::Result<Vec<_>, _>>()?)
    }

    pub fn history_clear(&self) -> Result<()> {
        self.conn.lock().unwrap().execute("DELETE FROM history", [])?;
        Ok(())
    }

    /// Сводка по всем трекам, у которых есть история.
    pub fn all_stats(&self) -> Result<HashMap<String, Stats>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare(
            "SELECT key, COUNT(*), SUM(completed), SUM(skipped), MAX(at) FROM plays GROUP BY key",
        )?;
        let rows = st.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                Stats {
                    plays: r.get::<_, i64>(1)? as u32,
                    completes: r.get::<_, i64>(2)? as u32,
                    skips: r.get::<_, i64>(3)? as u32,
                    last_at: r.get(4)?,
                },
            ))
        })?;
        Ok(rows.collect::<std::result::Result<_, _>>()?)
    }

    /// Общие суммы по истории.
    pub fn totals(&self) -> Result<Totals> {
        let t = now();
        let conn = self.conn.lock().unwrap();
        Ok(conn.query_row(
            "SELECT COUNT(*), COALESCE(SUM(played_ms), 0), COALESCE(MIN(at), 0),
                    COALESCE(SUM(at >= ?1), 0), COALESCE(SUM(at >= ?2), 0) FROM plays",
            params![t - 7 * 86_400, t - 30 * 86_400],
            |r| {
                Ok(Totals {
                    plays: r.get::<_, i64>(0)? as u32,
                    played_ms: r.get::<_, i64>(1)? as u64,
                    since: r.get(2)?,
                    week: r.get::<_, i64>(3)? as u32,
                    month: r.get::<_, i64>(4)? as u32,
                })
            },
        )?)
    }

    /// Сколько миллисекунд прослушано по каждому треку.
    /// Для наград питомца: сколько всего наслушано (сек) и самая длинная серия ночей подряд с музыкой.
    pub fn listened(&self) -> Result<(u64, u32)> {
        let c = self.conn.lock().unwrap();
        let ms: i64 = c.query_row("SELECT COALESCE(SUM(played_ms), 0) FROM plays", [], |r| r.get(0))?;
        let mut st = c.prepare(
            "SELECT DISTINCT CAST(julianday(date(at, 'unixepoch', 'localtime')) AS INTEGER) FROM plays
             WHERE played_ms > 30000 AND CAST(strftime('%H', at, 'unixepoch', 'localtime') AS INTEGER) < 5 ORDER BY 1",
        )?;
        let days = st.query_map([], |r| r.get::<_, i64>(0))?.collect::<std::result::Result<Vec<_>, _>>()?;
        let (mut best, mut run, mut last) = (0u32, 0u32, i64::MIN);
        for d in days {
            run = if last != i64::MIN && d == last + 1 { run + 1 } else { 1 };
            best = best.max(run);
            last = d;
        }
        Ok((ms as u64 / 1000, best))
    }

    pub fn played_ms_by_key(&self) -> Result<HashMap<String, u64>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare("SELECT key, SUM(played_ms) FROM plays GROUP BY key")?;
        let rows = st.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)? as u64)))?;
        Ok(rows.collect::<std::result::Result<_, _>>()?)
    }

    /// Ключи последних `limit` прослушанных треков, новые первыми.
    pub fn recent(&self, limit: u32) -> Result<Vec<String>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare("SELECT key FROM plays ORDER BY at DESC, rowid DESC LIMIT ?1")?;
        let rows = st.query_map([limit], |r| r.get(0))?;
        Ok(rows.collect::<std::result::Result<_, _>>()?)
    }

    // ---------- граф похожести ----------

    /// Сохраняет список похожих для трека (в порядке убывания похожести).
    pub fn set_similar(&self, key: &str, others: &[String]) -> Result<()> {
        let mut conn = self.conn.lock().unwrap();
        let tx = conn.transaction()?;
        tx.execute("DELETE FROM similar WHERE key = ?1", [key])?;
        for (i, o) in others.iter().enumerate() {
            tx.execute(
                "INSERT OR REPLACE INTO similar(key, other, rank) VALUES (?1, ?2, ?3)",
                params![key, o, i as i64],
            )?;
        }
        tx.execute("INSERT OR REPLACE INTO similar_done(key, at) VALUES (?1, ?2)", params![key, now()])?;
        tx.commit()?;
        Ok(())
    }

    /// Похожие для трека в порядке похожести.
    pub fn similar(&self, key: &str) -> Result<Vec<String>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare("SELECT other FROM similar WHERE key = ?1 ORDER BY rank")?;
        let rows = st.query_map([key], |r| r.get(0))?;
        Ok(rows.collect::<std::result::Result<_, _>>()?)
    }

    /// Обратные связи: треки, у которых `key` значится среди похожих.
    pub fn similar_to(&self, key: &str) -> Result<Vec<String>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare("SELECT key FROM similar WHERE other = ?1")?;
        let rows = st.query_map([key], |r| r.get(0))?;
        Ok(rows.collect::<std::result::Result<_, _>>()?)
    }

    /// Из `keys` — те, для которых похожие ещё не собирались.
    pub fn missing_similar(&self, keys: &[String]) -> Result<Vec<String>> {
        let conn = self.conn.lock().unwrap();
        let mut st = conn.prepare("SELECT 1 FROM similar_done WHERE key = ?1")?;
        let mut out = Vec::new();
        for k in keys {
            if st.query_row([k], |_| Ok(())).optional()?.is_none() {
                out.push(k.clone());
            }
        }
        Ok(out)
    }

    // ---------- локальная библиотека ----------

    pub(crate) fn cached_local(&self, path: &str, mtime: i64, size: i64) -> Result<Option<LocalTrack>> {
        let conn = self.conn.lock().unwrap();
        let json: Option<String> = conn
            .query_row(
                "SELECT json FROM local_files WHERE path = ?1 AND mtime = ?2 AND size = ?3",
                params![path, mtime, size],
                |r| r.get(0),
            )
            .optional()?;
        Ok(json.and_then(|j| serde_json::from_str(&j).ok()))
    }

    pub(crate) fn put_local(&self, t: &LocalTrack, mtime: i64, size: i64) -> Result<()> {
        let json = serde_json::to_string(t).unwrap_or_default();
        self.conn.lock().unwrap().execute(
            "INSERT OR REPLACE INTO local_files(path, mtime, size, json) VALUES (?1, ?2, ?3, ?4)",
            params![t.file, mtime, size, json],
        )?;
        Ok(())
    }

    /// Удаляет из кэша файлы, которых больше нет в списке `keep`.
    pub(crate) fn prune_local(&self, keep: &std::collections::HashSet<String>) -> Result<()> {
        let conn = self.conn.lock().unwrap();
        let paths: Vec<String> = {
            let mut st = conn.prepare("SELECT path FROM local_files")?;
            let rows = st.query_map([], |r| r.get(0))?;
            rows.collect::<std::result::Result<_, _>>()?
        };
        for p in paths.iter().filter(|p| !keep.contains(*p)) {
            conn.execute("DELETE FROM local_files WHERE path = ?1", [p])?;
        }
        Ok(())
    }

    // ---------- настройки ----------

    pub fn setting(&self, name: &str) -> Result<Option<String>> {
        Ok(self
            .conn
            .lock()
            .unwrap()
            .query_row("SELECT value FROM settings WHERE name = ?1", [name], |r| r.get(0))
            .optional()?)
    }

    pub fn set_setting(&self, name: &str, value: &str) -> Result<()> {
        self.conn
            .lock()
            .unwrap()
            .execute("INSERT OR REPLACE INTO settings(name, value) VALUES (?1, ?2)", params![name, value])?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn history_collapses_repeats() {
        let s = Store::memory().unwrap();
        s.history_add("a", "{}").unwrap();
        s.history_add("a", "{}").unwrap();
        s.history_add("b", "{}").unwrap();
        s.history_add("a", "{}").unwrap();
        let h = s.history(10).unwrap();
        assert_eq!(h.iter().map(|x| (x.key.as_str(), x.count)).collect::<Vec<_>>(), vec![("a", 1), ("b", 1), ("a", 2)]);
    }

    #[test]
    fn plays_and_stats() {
        let s = Store::memory().unwrap();
        s.record_play("a", 200_000, 210_000).unwrap(); // дослушан
        s.record_play("a", 5_000, 210_000).unwrap(); // пропущен
        s.record_play("b", 100_000, 210_000).unwrap(); // ни то ни другое
        let st = s.all_stats().unwrap();
        assert_eq!(st["a"].plays, 2);
        assert_eq!(st["a"].completes, 1);
        assert_eq!(st["a"].skips, 1);
        assert_eq!(st["b"].completes, 0);
        assert_eq!(st["b"].skips, 0);
        assert_eq!(s.recent(10).unwrap()[0], "b");
    }

    #[test]
    fn similar_graph() {
        let s = Store::memory().unwrap();
        assert_eq!(s.missing_similar(&["a".into(), "b".into()]).unwrap().len(), 2);
        s.set_similar("a", &["x".into(), "y".into()]).unwrap();
        assert_eq!(s.similar("a").unwrap(), vec!["x", "y"]);
        assert_eq!(s.missing_similar(&["a".into(), "b".into()]).unwrap(), vec!["b"]);
        s.set_setting("k", "v").unwrap();
        assert_eq!(s.setting("k").unwrap().as_deref(), Some("v"));
    }

    #[test]
    fn listened_counts_time_and_nights() {
        let s = Store::memory().unwrap();
        s.record_play("a", 3_600_000, 3_600_000).unwrap();
        assert_eq!(s.listened().unwrap().0, 3600);
        {
            let c = s.conn.lock().unwrap();
            c.execute("DELETE FROM plays", []).unwrap();
            for day in [1, 2, 3, 5] {
                c.execute("INSERT INTO plays VALUES ('a', CAST(strftime('%s', ?1, 'utc') AS INTEGER), 60000, 60000, 1, 0)", [format!("2026-03-0{day} 02:00:00")]).unwrap();
            }
        }
        assert_eq!(s.listened().unwrap(), (240, 3));
    }
}
