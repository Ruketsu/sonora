//! Проба VK Микса на токене Sonora (только чтение, токен не печатается).
//! cargo run -q -p vk-core --example vk_mix

use serde_json::Value;
use vk_core::VkClient;

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let path = std::path::PathBuf::from(std::env::var("APPDATA").unwrap()).join("ru.ruketsu.sonora").join("vk_token.json");
    let saved: Value = serde_json::from_str(&std::fs::read_to_string(path).expect("нет токена")).unwrap();
    let vk = VkClient::new();
    vk.set_token(saved["token"].as_str().map(str::to_owned), saved["userId"].as_i64().unwrap_or(0));

    // Какие миксы VK показывает в каталоге.
    let cat: Result<Value, _> = vk.call("catalog.getAudio", &[("need_blocks", "1".into())]).await;
    let mut ids = vec!["common".to_owned()];
    match &cat {
        Ok(v) => {
            let mixes = v.get("audio_stream_mixes").cloned().unwrap_or(Value::Null);
            let list = mixes.as_array().cloned().unwrap_or_default();
            println!("миксов в каталоге: {}", list.len());
            for m in list.iter().take(10) {
                let id = m.get("id").or(m.get("mix_id")).and_then(Value::as_str).unwrap_or("?");
                let title = m.get("title").and_then(Value::as_str).unwrap_or("");
                let keys: Vec<_> = m.as_object().map(|o| o.keys().cloned().collect()).unwrap_or_default();
                println!("  {id} «{title}» поля: {}", keys.join(","));
                if id != "?" && !ids.contains(&id.to_owned()) {
                    ids.push(id.to_owned());
                }
            }
        }
        Err(e) => println!("✗ catalog: {e}"),
    }

    for id in ids.iter().take(4) {
        for (m, extra) in [
            ("audio.getStreamMixAudios", vec![("mix_id", id.clone()), ("count", "10".to_owned())]),
            ("audio.getStreamMixAudiosWithSettings", vec![("mix_id", id.clone()), ("count", "10".to_owned())]),
        ] {
            let r: Result<Value, _> = vk.call(m, &extra).await;
            match r {
                Ok(v) => {
                    let items = if v.is_array() { v.clone() } else { v.get("items").cloned().unwrap_or(Value::Null) };
                    let n = items.as_array().map(|a| a.len()).unwrap_or(0);
                    let url = items.get(0).and_then(|a| a.get("url")).and_then(Value::as_str).unwrap_or("");
                    println!("✓ {m} [{id}]: {n} треков, ссылка {}", if url.is_empty() { "пустая" } else if url.contains("vkuseraudio") { "настоящая" } else { "другая" });
                }
                Err(e) => println!("✗ {m} [{id}]: {e}"),
            }
        }
    }
}
