//! Проба альтернативных методов VK (только чтение) на сохранённом токене.
//! cargo run -q -p vk-core --example vk_probe

use serde_json::Value;
use vk_core::{hls, Audio, VkClient};

const UA: &str = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)";

fn short(v: &Value) -> String {
    let s = v.to_string();
    let s: String = s.chars().take(220).collect();
    s
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let path = std::path::PathBuf::from(std::env::var("APPDATA").unwrap()).join("ru.ruketsu.sonora").join("vk_token.json");
    let saved: Value = serde_json::from_str(&std::fs::read_to_string(path).expect("нет токена")).unwrap();
    let token = saved["token"].as_str().unwrap().to_owned();
    let uid = saved["userId"].as_i64().unwrap_or(0).to_string();
    let http = reqwest::Client::builder().user_agent(UA).build().unwrap();

    let probes: Vec<(&str, &str, Vec<(&str, String)>)> = vec![
        ("audio.get", "5.131", vec![("owner_id", uid.clone()), ("count", "3".into())]),
        ("audio.get", "5.199", vec![("owner_id", uid.clone()), ("count", "3".into())]),
        ("audio.search", "5.199", vec![("q", "Кино".into()), ("count", "3".into())]),
        ("catalog.getAudio", "5.199", vec![("need_blocks", "1".into())]),
        ("catalog.getAudioSearch", "5.199", vec![("query", "Кино".into())]),
        ("audio.getRecommendations", "5.199", vec![("count", "3".into())]),
        ("execute", "5.131", vec![("code", "return API.audio.get({\"count\":3});".into())]),
        ("execute", "5.131", vec![("code", "return API.audio.search({\"q\":\"Кино\",\"count\":3});".into())]),
        ("execute", "5.131", vec![("code", "var p=API.audio.getPlaylists({\"count\":1}).items[0];return API.audio.get({\"owner_id\":p.owner_id,\"playlist_id\":p.id,\"count\":3});".into())]),
        ("audio.getCatalog", "5.131", vec![("count", "3".into())]),
    ];
    for (method, v, params) in probes {
        let mut q: Vec<(&str, String)> = vec![("access_token", token.clone()), ("v", v.into())];
        q.extend(params);
        let r: Value = match http.post(format!("https://api.vk.com/method/{method}")).form(&q).send().await {
            Ok(r) => r.json().await.unwrap_or(Value::Null),
            Err(e) => Value::String(e.to_string()),
        };
        let ok = r.get("response").is_some();
        let body = r.get("response").or(r.get("error")).cloned().unwrap_or(r);
        let keys = body.as_object().map(|o| o.keys().cloned().collect::<Vec<_>>().join(",")).unwrap_or_default();
        println!("{} {method} v{v}: {}", if ok { "✓" } else { "✗" }, if ok { format!("ключи: {keys}") } else { short(&body) });
    }

    // Скачивание трека из VK Микса — главный риск.
    let vk = VkClient::new();
    vk.set_token(Some(token), uid.parse().unwrap_or(0));
    let mix: Vec<Audio> = match vk.mix(3).await {
        Ok(m) => m,
        Err(e) => return println!("✗ mix: {e}"),
    };
    let Some(a) = mix.into_iter().next() else { return println!("✗ mix пуст") };
    println!("трек: {} — {} | url: {}", a.artist, a.title, if a.url.is_empty() { "пустой" } else if a.url.contains(".m3u8") { "m3u8" } else { "другой" });
    let url = match vk.fresh_url(&a).await {
        Ok(u) => u,
        Err(e) => return println!("✗ ссылка: {e}"),
    };
    let t = std::time::Instant::now();
    match hls::download(vk.http(), &url).await {
        Ok((bytes, ext)) => {
            let out = std::env::temp_dir().join(format!("sonora-vk-check.{ext}"));
            std::fs::write(&out, &bytes).ok();
            println!("✓ скачано {:.1} МБ, {ext}, {:.1} с, начало: {:02X?} → {}", bytes.len() as f64 / 1048576.0, t.elapsed().as_secs_f64(), &bytes[..4.min(bytes.len())], out.display());
        }
        Err(e) => println!("✗ скачивание: {e}"),
    }
}
