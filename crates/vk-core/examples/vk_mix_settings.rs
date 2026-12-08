//! Поиск настроек VK Микса (настроение, жанр…) на токене Sonora. Токен не печатается.
//! cargo run -q -p vk-core --example vk_mix_settings

use serde_json::Value;
use vk_core::VkClient;

fn short(v: &Value) -> String {
    v.to_string().chars().take(600).collect()
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let path = std::path::PathBuf::from(std::env::var("APPDATA").unwrap()).join("ru.ruketsu.sonora").join("vk_token.json");
    let saved: Value = serde_json::from_str(&std::fs::read_to_string(path).expect("нет токена")).unwrap();
    let vk = VkClient::new();
    vk.set_token(saved["token"].as_str().map(str::to_owned), saved["userId"].as_i64().unwrap_or(0));

    let cat: Value = vk.call("catalog.getAudio", &[("need_blocks", "1".into())]).await.unwrap_or(Value::Null);
    println!("микс в каталоге: {}", short(&cat["audio_stream_mixes"]));

    let st: Value = vk.call("audio.getStreamMixSettings", &[("mix_id", "common".into())]).await.unwrap_or(Value::Null);
    let keys: Vec<_> = st.as_object().map(|o| o.keys().cloned().collect()).unwrap_or_default();
    println!("ключи ответа: {keys:?}");
    let s2 = &st["settings"];
    println!("ключи settings: {:?}", s2.as_object().map(|o| o.keys().cloned().collect::<Vec<_>>()));
    for c in s2["mix_categories"].as_array().cloned().unwrap_or_default() {
        let opts: Vec<String> = c["options"].as_array().cloned().unwrap_or_default().iter()
            .map(|o| format!("{}={}", o["id"].as_str().unwrap_or("?"), o["title"].as_str().unwrap_or(""))).collect();
        let other: Vec<_> = c.as_object().map(|o| o.keys().filter(|k| *k != "options").cloned().collect()).unwrap_or_default();
        println!("категория {} {:?}: {}", c["id"], other, opts.join(", "));
    }
    // Какие параметры VK понимает: неверное значение должно дать ошибку.
    let tries: Vec<(&str, &str)> = vec![
        ("options", r#"{"langs":["instrumental"]}"#), ("options", r#"{"langs":["international"]}"#),
        ("options", r#"{"vibes":["sad"],"recognitions":["fresh"]}"#),
    ];
    for (k, v) in tries {
        let p = vec![("mix_id", "common".to_string()), ("count", "10".to_string()), (k, v.to_string())];
        let r: Result<Value, _> = vk.call("audio.getStreamMixAudios", &p).await;
        match r {
            Ok(v) => {
                let names: Vec<String> = v.as_array().cloned().unwrap_or_default().iter().take(6)
                    .map(|a| format!("{} — {}", a["artist"].as_str().unwrap_or(""), a["title"].as_str().unwrap_or(""))).collect();
                println!("✓ {k}={} → {}", p[2].1, names.join(" | "))
            }
            Err(e) => println!("✗ {k}={v}: {e}"),
        }
    }
}
