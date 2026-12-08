//! Проба «Моей волны» с фильтрами-станциями (rotor/session). Токен из настроек Sonora, не печатается.
//! cargo run -q -p ym-core --example wave_seeds
use serde_json::{json, Value};

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let path = std::path::PathBuf::from(std::env::var("APPDATA").unwrap()).join("ru.ruketsu.sonora").join("token");
    let token = std::fs::read_to_string(path).expect("нет токена").trim().to_owned();
    let http = reqwest::Client::new();
    let base = "https://api.music.yandex.net";
    let auth = format!("OAuth {token}");
    let show = |v: &Value| -> String {
        let seq = v.pointer("/result/sequence").and_then(Value::as_array).cloned().unwrap_or_default();
        let names: Vec<String> = seq.iter().take(5).map(|i| {
            let t = &i["track"];
            format!("{} — {}", t["artists"][0]["name"].as_str().unwrap_or("?"), t["title"].as_str().unwrap_or("?"))
        }).collect();
        format!("session={} | {}", v.pointer("/result/radioSessionId").and_then(Value::as_str).unwrap_or("нет"), names.join(" | "))
    };
    for seeds in [
        json!(["user:onyourwave"]),
        json!(["user:onyourwave", "genre:rock"]),
        json!(["user:onyourwave", "mood:sad"]),
        json!(["user:onyourwave", "genre:rock", "mood:energetic"]),
    ] {
        let body = json!({ "seeds": seeds, "includeTracksInResponse": true, "includeWaveModel": true });
        let r = http.post(format!("{base}/rotor/session/new")).header("Authorization", &auth).json(&body).send().await;
        match r {
            Ok(r) => {
                let st = r.status();
                let v: Value = r.json().await.unwrap_or(Value::Null);
                if st.is_success() { println!("✓ {seeds}: {}", show(&v)) } else { println!("✗ {seeds}: {st} {}", v.to_string().chars().take(200).collect::<String>()) }
                if seeds.as_array().unwrap().len() == 2 {
                    if let Some(id) = v.pointer("/result/radioSessionId").and_then(Value::as_str) {
                        let last = v.pointer("/result/sequence/0/track/id").cloned().unwrap_or(Value::Null);
                        let body = json!({ "queue": [last], "allowExplicit": true });
                        let r2: Value = http.post(format!("{base}/rotor/session/{id}/tracks")).header("Authorization", &auth).json(&body).send().await.unwrap().json().await.unwrap_or(Value::Null);
                        println!("   продолжение: {}", show(&r2));
                    }
                }
            }
            Err(e) => println!("✗ {seeds}: {e}"),
        }
    }
}
