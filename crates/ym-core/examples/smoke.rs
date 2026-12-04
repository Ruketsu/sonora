//! Живая проверка всех методов ядра на токене ПК-клиента.
//! Ничего не меняет в аккаунте (лайки/плейлисты не трогает). Токен не печатает.
//! Запуск: cargo run -p ym-core --example smoke

use std::time::Instant;

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let path = std::env::var("APPDATA").unwrap() + "\\ru.ruketsu.sonora\\token";
    let token = std::fs::read_to_string(&path).expect("нет файла токена — сначала войдите в ПК-клиенте");
    let c = ym_core::Client::new();
    c.set_token(Some(token.trim().to_owned()));

    macro_rules! check {
        ($name:expr, $fut:expr, $describe:expr) => {{
            let t = Instant::now();
            match $fut.await {
                Ok(v) => {
                    let d: String = ($describe)(&v);
                    println!("OK   {:<22} {:>5} мс  {}", $name, t.elapsed().as_millis(), d);
                    Some(v)
                }
                Err(e) => {
                    println!("FAIL {:<22} {:>5} мс  {}", $name, t.elapsed().as_millis(), e);
                    None
                }
            }
        }};
    }

    let acc = check!("account_status", c.account_status(), |a: &ym_core::AccountStatus| format!(
        "plus={:?}",
        a.plus.as_ref().map(|p| p.has_plus)
    ));
    if acc.is_none() {
        return;
    }

    let liked = check!("liked_ids", c.liked_ids(), |v: &Vec<String>| format!("{} шт", v.len()));
    if let Some(ids) = &liked {
        let first: Vec<String> = ids.iter().take(5).cloned().collect();
        check!("tracks(5)", c.tracks(&first), |v: &Vec<ym_core::Track>| format!(
            "{} шт, первый: {}",
            v.len(),
            v.first().map(|t| t.title.as_str()).unwrap_or("-")
        ));
    }
    check!("liked_albums", c.liked_albums(), |v: &Vec<ym_core::Album>| format!("{} шт", v.len()));
    check!("liked_artists", c.liked_artists(), |v: &Vec<ym_core::Artist>| format!("{} шт", v.len()));
    check!("liked_playlists", c.liked_playlists(), |v: &Vec<ym_core::Playlist>| format!("{} шт", v.len()));
    let mine = check!("user_playlists", c.user_playlists(), |v: &Vec<ym_core::Playlist>| format!("{} шт", v.len()));
    if let Some(p) = mine.as_ref().and_then(|v| v.first()) {
        check!("playlist(мой)", c.playlist(&p.uid, &p.kind), |p: &ym_core::Playlist| format!(
            "«{}» треков с данными: {}/{}",
            p.title,
            p.tracks.iter().filter(|i| i.track.is_some()).count(),
            p.tracks.len()
        ));
    }

    let pers = check!("personal_playlists", c.personal_playlists(), |v: &Vec<ym_core::Playlist>| v
        .iter()
        .map(|p| p.title.clone())
        .collect::<Vec<_>>()
        .join(", "));
    if let Some(p) = pers.as_ref().and_then(|v| v.first()) {
        check!("playlist(персональный)", c.playlist(&p.uid, &p.kind), |p: &ym_core::Playlist| format!(
            "«{}» {} треков",
            p.title,
            p.tracks.len()
        ));
    }
    check!("chart", c.chart(), |p: &ym_core::Playlist| format!(
        "{} треков, с данными {}",
        p.tracks.len(),
        p.tracks.iter().filter(|i| i.track.is_some()).count()
    ));
    check!("new_releases", c.new_releases(), |v: &Vec<ym_core::Album>| format!("{} шт", v.len()));
    check!("new_playlists", c.new_playlists(), |v: &Vec<ym_core::Playlist>| format!("{} шт", v.len()));

    let s = check!("search(all)", c.search("Кино", "all", 0), |r: &ym_core::SearchResult| format!(
        "треков {} артистов {} альбомов {} плейлистов {}",
        r.tracks.as_ref().map(|b| b.results.len()).unwrap_or(0),
        r.artists.as_ref().map(|b| b.results.len()).unwrap_or(0),
        r.albums.as_ref().map(|b| b.results.len()).unwrap_or(0),
        r.playlists.as_ref().map(|b| b.results.len()).unwrap_or(0)
    ));
    check!("search_suggest", c.search_suggest("кин"), |v: &Vec<String>| v.iter().take(3).cloned().collect::<Vec<_>>().join(" | "));

    let track = s.as_ref().and_then(|r| r.tracks.as_ref()).and_then(|b| b.results.first()).cloned();
    if let Some(t) = &track {
        if let Some(a) = t.albums.first() {
            check!("album", c.album(&a.id), |a: &ym_core::Album| format!(
                "«{}» дисков {}",
                a.title,
                a.volumes.as_ref().map(|v| v.len()).unwrap_or(0)
            ));
        }
        if let Some(ar) = t.artists.first() {
            check!("artist", c.artist(&ar.id), |b: &ym_core::ArtistBrief| format!(
                "«{}» популярных {} альбомов {} похожих {}",
                b.artist.name,
                b.popular_tracks.len(),
                b.albums.len(),
                b.similar_artists.len()
            ));
            check!("artist_tracks", c.artist_tracks(&ar.id, 0), |v: &Vec<ym_core::Track>| format!("{} шт", v.len()));
            check!("artist_albums", c.artist_albums(&ar.id, 0), |v: &Vec<ym_core::Album>| format!("{} шт", v.len()));
        }
        check!("similar_tracks", c.similar_tracks(&t.id), |v: &Vec<ym_core::Track>| format!("{} шт", v.len()));
        let url = check!("track_url", c.track_url(&t.id), |u: &String| u
            .split('/')
            .take(3)
            .collect::<Vec<_>>()
            .join("/"));
        if let Some(u) = url {
            let t0 = Instant::now();
            match reqwest::Client::new().get(&u).header("Range", "bytes=0-1023").send().await {
                Ok(r) => {
                    let status = r.status();
                    let range = r.headers().get("content-range").and_then(|v| v.to_str().ok()).unwrap_or("").to_owned();
                    let bytes = r.bytes().await.unwrap_or_default();
                    let kind = if bytes.starts_with(b"ID3") {
                        "mp3 (ID3)"
                    } else if bytes.len() > 1 && bytes[0] == 0xFF && bytes[1] & 0xE0 == 0xE0 {
                        "mp3 (кадр MPEG)"
                    } else {
                        "НЕ mp3 — возможно, зашифровано"
                    };
                    let host = u.split('/').nth(2).unwrap_or("");
                    println!(
                        "{}   {:<22} {:>5} мс  HTTP {} {} размер {} хост {}",
                        if status.is_success() { "OK " } else { "FAIL" },
                        "скачивание аудио",
                        t0.elapsed().as_millis(),
                        status,
                        kind,
                        range,
                        host
                    );
                }
                Err(e) => println!("FAIL {:<22} {}", "скачивание аудио", e),
            }
        }
        let dest = std::env::temp_dir().join("sonora-smoke").join(format!("{}.mp3", t.id));
        check!("download_track", c.download_track(&t.id, &dest), |n: &u64| format!(
            "{} байт, файл есть: {}, .part удалён: {}",
            n,
            dest.exists(),
            !dest.with_extension("part").exists()
        ));
        let _ = std::fs::remove_dir_all(std::env::temp_dir().join("sonora-smoke"));
        check!("lyrics", c.lyrics(&t.id), |l: &Option<ym_core::Lyrics>| match l {
            Some(l) => format!("synced={} {} символов", l.synced, l.text.len()),
            None => "нет текста".into(),
        });
    }

    check!("stations", c.stations(), |v: &Vec<ym_core::StationInfo>| format!(
        "{} шт, напр. {}",
        v.len(),
        v.iter().take(3).map(|s| format!("{} ({})", s.name, s.id)).collect::<Vec<_>>().join(", ")
    ));
    let wave = check!("station_tracks", c.station_tracks("user:onyourwave", None), |r: &ym_core::StationTracks| format!(
        "batch={} треков {}",
        !r.batch_id.is_empty(),
        r.sequence.len()
    ));
    if let Some(w) = wave {
        check!(
            "station_feedback",
            c.station_feedback("user:onyourwave", Some(&w.batch_id), "radioStarted", None, None),
            |_: &()| String::new()
        );
    }
}
