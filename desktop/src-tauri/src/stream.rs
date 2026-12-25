//! Протокол `saudio://` — источник звука для плеера с CORS-заголовками.
//!
//! Эквалайзер и плавные переходы работают через Web Audio, а ему нужны потоки,
//! разрешающие чтение с другого источника. CDN Яндекса отвечает 403 на запросы
//! с заголовком Origin, а файлы через asset-протокол приходят без CORS. Поэтому
//! плеер берёт звук здесь: удалённый адрес мы скачиваем сами (кусками по Range),
//! локальный файл читаем с диска, и отдаём с `Access-Control-Allow-Origin: *`.

use std::io::{Read, Seek, SeekFrom};

use tauri::http::{header, Request, Response, StatusCode};

const CHUNK: u64 = 1 << 20; // 1 МБ за запрос: плеер сам дозапрашивает дальше

pub fn percent_decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        if b[i] == b'%' && i + 2 < b.len() {
            if let Some(v) = std::str::from_utf8(&b[i + 1..i + 3]).ok().and_then(|h| u8::from_str_radix(h, 16).ok()) {
                out.push(v);
                i += 3;
                continue;
            }
        }
        out.push(b[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// Начало и конец запрошенного диапазона («bytes=a-b»).
fn range(req: &Request<Vec<u8>>) -> (u64, Option<u64>) {
    let Some(r) = req.headers().get(header::RANGE).and_then(|v| v.to_str().ok()) else { return (0, None) };
    let r = r.trim_start_matches("bytes=");
    let (a, b) = r.split_once('-').unwrap_or((r, ""));
    (a.trim().parse().unwrap_or(0), b.trim().parse().ok())
}

fn mime(path: &str) -> &'static str {
    let p = path.to_ascii_lowercase();
    if p.ends_with(".flac") {
        "audio/flac"
    } else if p.ends_with(".ogg") || p.ends_with(".opus") {
        "audio/ogg"
    } else if p.ends_with(".m4a") || p.ends_with(".aac") || p.ends_with(".mp4") {
        "audio/mp4"
    } else if p.ends_with(".wav") {
        "audio/wav"
    } else {
        "audio/mpeg"
    }
}

fn reply(status: StatusCode, ctype: &str, body: Vec<u8>, content_range: Option<String>) -> Response<Vec<u8>> {
    let mut b = Response::builder()
        .status(status)
        .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, "*")
        .header(header::ACCESS_CONTROL_EXPOSE_HEADERS, "Content-Range, Content-Length, Accept-Ranges")
        .header(header::ACCEPT_RANGES, "bytes")
        .header(header::CONTENT_TYPE, ctype)
        .header(header::CONTENT_LENGTH, body.len().to_string());
    if let Some(cr) = content_range {
        b = b.header(header::CONTENT_RANGE, cr);
    }
    b.body(body).unwrap_or_else(|_| Response::new(Vec::new()))
}

fn error(msg: &str) -> Response<Vec<u8>> {
    reply(StatusCode::BAD_GATEWAY, "text/plain; charset=utf-8", msg.as_bytes().to_vec(), None)
}

fn local(path: &str, req: &Request<Vec<u8>>) -> Response<Vec<u8>> {
    let Ok(mut f) = std::fs::File::open(path) else { return reply(StatusCode::NOT_FOUND, "text/plain", b"not found".to_vec(), None) };
    let len = f.metadata().map(|m| m.len()).unwrap_or(0);
    let (start, end) = range(req);
    if start >= len && len > 0 {
        return reply(StatusCode::RANGE_NOT_SATISFIABLE, "text/plain", Vec::new(), Some(format!("bytes */{len}")));
    }
    let end = end.unwrap_or(u64::MAX).min(start + CHUNK - 1).min(len.saturating_sub(1));
    let mut buf = vec![0; (end + 1 - start) as usize];
    if f.seek(SeekFrom::Start(start)).is_err() || f.read_exact(&mut buf).is_err() {
        return error("read failed");
    }
    reply(StatusCode::PARTIAL_CONTENT, mime(path), buf, Some(format!("bytes {start}-{end}/{len}")))
}

async fn remote(http: &reqwest::Client, url: &str, req: &Request<Vec<u8>>) -> Response<Vec<u8>> {
    let (start, end) = range(req);
    let end = end.unwrap_or(u64::MAX).min(start + CHUNK - 1);
    // Без заголовка Origin — иначе CDN Яндекса отвечает 403.
    let r = match http.get(url).header("Range", format!("bytes={start}-{end}")).send().await {
        Ok(r) => r,
        Err(e) => return error(&e.to_string()),
    };
    let status = r.status();
    let cr = r.headers().get("content-range").and_then(|v| v.to_str().ok()).map(str::to_owned);
    let ctype = r.headers().get("content-type").and_then(|v| v.to_str().ok()).unwrap_or("audio/mpeg").to_owned();
    match r.bytes().await {
        Ok(b) => reply(StatusCode::from_u16(status.as_u16()).unwrap_or(StatusCode::OK), &ctype, b.to_vec(), cr),
        Err(e) => error(&e.to_string()),
    }
}

/// Обработчик протокола: путь запроса — закодированный адрес или путь к файлу.
pub async fn handle(http: reqwest::Client, req: Request<Vec<u8>>) -> Response<Vec<u8>> {
    let raw = req.uri().path().trim_start_matches('/');
    let target = percent_decode(raw);
    if target.starts_with("http://") || target.starts_with("https://") {
        remote(&http, &target, &req).await
    } else {
        local(&target, &req)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn req(uri: &str, range: Option<&str>) -> Request<Vec<u8>> {
        let mut b = Request::builder().uri(uri);
        if let Some(r) = range {
            b = b.header(header::RANGE, r);
        }
        b.body(Vec::new()).unwrap()
    }

    #[test]
    fn decodes_paths() {
        assert_eq!(percent_decode("C%3A%5CMusic%5C%D0%9F%D0%B5%D1%81%D0%BD%D1%8F.mp3"), r"C:\Music\Песня.mp3");
        assert_eq!(percent_decode("https%3A%2F%2Fa.b%2Fx%3Fq%3D1"), "https://a.b/x?q=1");
    }

    #[test]
    fn local_range_and_cors() {
        let dir = std::env::temp_dir().join("sonora_stream_test.mp3");
        std::fs::write(&dir, (0..=255u8).collect::<Vec<_>>()).unwrap();
        let path = dir.to_string_lossy().replace(std::path::MAIN_SEPARATOR, "%5C").replace(':', "%3A");
        let r = tauri::async_runtime::block_on(handle(reqwest::Client::new(), req(&format!("http://saudio.localhost/{path}"), Some("bytes=10-19"))));
        assert_eq!(r.status(), StatusCode::PARTIAL_CONTENT);
        assert_eq!(r.body(), &(10..=19u8).collect::<Vec<_>>());
        assert_eq!(r.headers()[header::ACCESS_CONTROL_ALLOW_ORIGIN], "*");
        assert_eq!(r.headers()[header::CONTENT_RANGE], "bytes 10-19/256");
        let open = tauri::async_runtime::block_on(handle(reqwest::Client::new(), req(&format!("http://saudio.localhost/{path}"), Some("bytes=250-"))));
        assert_eq!(open.body().len(), 6);
        let _ = std::fs::remove_file(dir);
    }
}
