//! HLS-поток VK → обычный аудиофайл.
//!
//! VK отдаёт трек как плейлист index.m3u8 из сегментов MPEG-TS; часть сегментов
//! зашифрована AES-128 (CBC). Здесь: разбор плейлиста, расшифровка, склейка и
//! извлечение аудиодорожки из TS. Результат — mp3 (или aac), который играют
//! и WebView на ПК, и ExoPlayer на Android, и любые плееры.

use std::collections::HashMap;

use cbc::cipher::{block_padding::Pkcs7, BlockDecryptMut, KeyIvInit};
use reqwest::Url;

use crate::{Error, Result};

type Aes128CbcDec = cbc::Decryptor<aes::Aes128>;

#[derive(Debug, Clone, PartialEq)]
pub struct Key {
    pub uri: String,
    pub iv: Option<[u8; 16]>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Segment {
    pub uri: String,
    pub key: Option<Key>,
    pub seq: u64,
}

fn attr<'a>(line: &'a str, name: &str) -> Option<&'a str> {
    let start = line.find(&format!("{name}="))? + name.len() + 1;
    let rest = &line[start..];
    if let Some(r) = rest.strip_prefix('"') {
        r.split('"').next()
    } else {
        rest.split(',').next()
    }
}

fn parse_iv(s: &str) -> Option<[u8; 16]> {
    let hex = s.trim_start_matches("0x").trim_start_matches("0X");
    let mut out = [0u8; 16];
    let bytes: Vec<u8> = (0..hex.len()).step_by(2).filter_map(|i| u8::from_str_radix(hex.get(i..i + 2)?, 16).ok()).collect();
    (bytes.len() == 16).then(|| {
        out.copy_from_slice(&bytes);
        out
    })
}

fn resolve(base: &Url, uri: &str) -> String {
    base.join(uri).map(|u| u.to_string()).unwrap_or_else(|_| uri.to_owned())
}

/// Разбор медиаплейлиста: сегменты с действующим на них ключом.
pub fn parse_playlist(text: &str, base: &Url) -> Vec<Segment> {
    let mut out = Vec::new();
    let mut key: Option<Key> = None;
    let mut seq: u64 = 0;
    for line in text.lines().map(str::trim) {
        if let Some(v) = line.strip_prefix("#EXT-X-MEDIA-SEQUENCE:") {
            seq = v.trim().parse().unwrap_or(0);
        } else if line.starts_with("#EXT-X-KEY:") {
            key = match attr(line, "METHOD") {
                Some("AES-128") => attr(line, "URI").map(|u| Key { uri: resolve(base, u), iv: attr(line, "IV").and_then(parse_iv) }),
                _ => None,
            };
        } else if !line.is_empty() && !line.starts_with('#') {
            out.push(Segment { uri: resolve(base, line), key: key.clone(), seq });
            seq += 1;
        }
    }
    out
}

/// AES-128-CBC; без IV в плейлисте IV = номер сегмента (big-endian), как в спецификации HLS.
pub fn decrypt(data: &[u8], key: &[u8], iv: Option<[u8; 16]>, seq: u64) -> Result<Vec<u8>> {
    let iv = iv.unwrap_or_else(|| {
        let mut b = [0u8; 16];
        b[8..].copy_from_slice(&seq.to_be_bytes());
        b
    });
    let key: [u8; 16] = key.try_into().map_err(|_| Error::Stream("ключ AES должен быть 16 байт".into()))?;
    Aes128CbcDec::new(&key.into(), &iv.into())
        .decrypt_padded_vec_mut::<Pkcs7>(data)
        .map_err(|_| Error::Stream("не удалось расшифровать сегмент".into()))
}

/// Достаёт аудиодорожку из MPEG-TS. Возвращает байты и расширение ("mp3" или "aac").
/// Если это не TS — возвращает данные как есть.
pub fn ts_to_audio(ts: &[u8]) -> (Vec<u8>, &'static str) {
    const PKT: usize = 188;
    let Some(start) = ts.iter().position(|&b| b == 0x47).filter(|&s| ts.get(s + PKT) == Some(&0x47) || ts.len() < s + 2 * PKT)
    else {
        return (ts.to_vec(), sniff(ts));
    };
    let mut audio_pid: Option<u16> = None;
    let mut out = Vec::with_capacity(ts.len());
    let mut i = start;
    while i + PKT <= ts.len() {
        let p = &ts[i..i + PKT];
        i += PKT;
        if p[0] != 0x47 {
            continue;
        }
        let pusi = p[1] & 0x40 != 0;
        let pid = (((p[1] & 0x1f) as u16) << 8) | p[2] as u16;
        let afc = (p[3] >> 4) & 0x3;
        if afc == 0 || afc == 2 {
            continue; // нет полезной нагрузки
        }
        let mut off = 4;
        if afc == 3 {
            off += 1 + p[4] as usize;
        }
        if off >= PKT {
            continue;
        }
        let payload = &p[off..];
        // Первый PES с аудио-stream_id (0xC0–0xDF) определяет дорожку.
        if audio_pid.is_none() && pusi && payload.len() > 3 && payload[..3] == [0, 0, 1] && (0xC0..=0xDF).contains(&payload[3]) {
            audio_pid = Some(pid);
        }
        if Some(pid) != audio_pid {
            continue;
        }
        if pusi && payload.len() > 9 && payload[..3] == [0, 0, 1] {
            let header = 9 + payload[8] as usize;
            if header < payload.len() {
                out.extend_from_slice(&payload[header..]);
            }
        } else {
            out.extend_from_slice(payload);
        }
    }
    if out.is_empty() {
        return (ts.to_vec(), sniff(ts));
    }
    let ext = sniff(&out);
    (out, ext)
}

/// ADTS (AAC): 0xFFF + layer 00; иначе считаем MP3.
fn sniff(b: &[u8]) -> &'static str {
    match b {
        [0xFF, x, ..] if x & 0xF6 == 0xF0 => "aac",
        _ => "mp3",
    }
}

/// Скачивает трек по ссылке VK (m3u8 или прямой mp3) и возвращает аудио + расширение.
/// GET с повторами: мобильная сеть и CDN VK иногда рвут соединение на полпути.
async fn get(http: &reqwest::Client, url: &str) -> Result<Vec<u8>> {
    let mut last = None;
    for attempt in 0..4u32 {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(500 << attempt)).await;
        }
        let r = async { http.get(url).timeout(std::time::Duration::from_secs(60)).send().await?.error_for_status()?.bytes().await }.await;
        match r {
            Ok(b) => return Ok(b.to_vec()),
            // 403/404 — ссылка протухла, повтор не поможет.
            Err(e) if e.status().is_some_and(|s| s.is_client_error()) => return Err(e.into()),
            Err(e) => last = Some(e),
        }
    }
    Err(last.expect("хотя бы одна попытка").into())
}

pub async fn download(http: &reqwest::Client, url: &str) -> Result<(Vec<u8>, &'static str)> {
    let base = Url::parse(url).map_err(|e| Error::Stream(format!("ссылка: {e}")))?;
    if !base.path().ends_with(".m3u8") {
        let bytes = get(http, url).await?;
        return Ok((bytes.to_vec(), sniff(&bytes)));
    }
    let mut text = String::from_utf8_lossy(&get(http, url).await?).into_owned();
    let mut base = base;
    // Мастер-плейлист: берём первый вариант потока.
    if text.contains("#EXT-X-STREAM-INF") {
        let variant = text.lines().map(str::trim).find(|l| !l.is_empty() && !l.starts_with('#')).map(str::to_owned);
        let Some(v) = variant else { return Err(Error::Stream("пустой мастер-плейлист".into())) };
        base = Url::parse(&resolve(&base, &v)).map_err(|e| Error::Stream(e.to_string()))?;
        text = String::from_utf8_lossy(&get(http, base.as_str()).await?).into_owned();
    }
    let segments = parse_playlist(&text, &base);
    if segments.is_empty() {
        return Err(Error::Stream("в плейлисте нет сегментов".into()));
    }
    let mut keys: HashMap<String, Vec<u8>> = HashMap::new();
    let mut ts = Vec::new();
    for s in &segments {
        let data = get(http, &s.uri).await?;
        match &s.key {
            Some(k) => {
                if !keys.contains_key(&k.uri) {
                    let kb = get(http, &k.uri).await?;
                    keys.insert(k.uri.clone(), kb.to_vec());
                }
                ts.extend(decrypt(&data, &keys[&k.uri], k.iv, s.seq)?);
            }
            None => ts.extend_from_slice(&data),
        }
    }
    Ok(ts_to_audio(&ts))
}

#[cfg(test)]
mod tests {
    use super::*;
    use cbc::cipher::BlockEncryptMut;

    #[test]
    fn playlist_keys_and_decrypt() {
        let base = Url::parse("https://cs.vk.example/s/v1/ac/abc/index.m3u8?extra=1").unwrap();
        let text = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:5\n#EXT-X-KEY:METHOD=AES-128,URI=\"https://cs.vk.example/key.pub\"\n#EXTINF:5.0,\nseg-1.ts\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:5.0,\nseg-2.ts\n";
        let segs = parse_playlist(text, &base);
        assert_eq!(segs.len(), 2);
        assert_eq!(segs[0].uri, "https://cs.vk.example/s/v1/ac/abc/seg-1.ts");
        assert_eq!(segs[0].seq, 5);
        assert!(segs[0].key.is_some() && segs[1].key.is_none());

        // Шифруем «как VK» (IV = номер сегмента) и расшифровываем.
        let key = [7u8; 16];
        let mut iv = [0u8; 16];
        iv[8..].copy_from_slice(&5u64.to_be_bytes());
        let plain = b"hello sonora, this is a segment".to_vec();
        let enc = cbc::Encryptor::<aes::Aes128>::new(&key.into(), &iv.into()).encrypt_padded_vec_mut::<Pkcs7>(&plain);
        assert_eq!(decrypt(&enc, &key, None, 5).unwrap(), plain);
    }

    #[test]
    fn ts_demux_extracts_mp3() {
        // Два TS-пакета с PES (stream_id 0xC0), внутри — «MP3»-кадр.
        let mp3 = [0xFFu8, 0xFB, 0x90, 0x00, 1, 2, 3, 4];
        let mut pkt = vec![0x47, 0x41, 0x00, 0x10]; // PUSI, PID 0x100, только payload
        pkt.extend_from_slice(&[0, 0, 1, 0xC0, 0, 0, 0x80, 0x00, 0x00]); // PES-заголовок без доп. полей
        pkt.extend_from_slice(&mp3);
        pkt.resize(188, 0xFF);
        let mut pkt2 = vec![0x47, 0x01, 0x00, 0x11];
        pkt2.extend_from_slice(&mp3);
        pkt2.resize(188, 0xFF);
        let mut ts = pkt.clone();
        ts.extend(pkt2);
        let (out, ext) = ts_to_audio(&ts);
        assert_eq!(ext, "mp3");
        assert_eq!(&out[..8], &mp3);
        // Первый пакет даёт 188 − 4 (TS) − 9 (PES) = 175 байт, дальше — второй пакет без заголовка.
        assert_eq!(&out[175..183], &mp3);
    }
}
