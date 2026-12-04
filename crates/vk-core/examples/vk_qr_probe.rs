//! Проба: выдаёт ли VK код для входа по QR нашему клиенту (без участия пользователя).
//! cargo run -q -p vk-core --example vk_qr_probe

use serde_json::Value;

const UA: &str = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)";

fn brief(r: &Value) -> String {
    let body = r.get("response").or(r.get("error")).cloned().unwrap_or(r.clone());
    if let Some(m) = body.get("error_msg").and_then(Value::as_str) {
        return m.to_owned();
    }
    if let Some(m) = r.get("error_description").and_then(Value::as_str).or(r.get("error").and_then(Value::as_str)) {
        return m.to_owned();
    }
    body.as_object().map(|o| o.keys().cloned().collect::<Vec<_>>().join(",")).unwrap_or_else(|| body.to_string())
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let http = reqwest::Client::builder().user_agent(UA).build().unwrap();
    // Kate Mobile, VK Admin, официальный VK для Android.
    let clients = [
        ("Kate Mobile", "2685278", "lxhD8OD7dMsqtXIm5IUY"),
        ("VK Admin", "6146827", "qVxWRF1CwHERuIrKBnqe"),
        ("VK Android", "2274003", "hHbZxrka2uZ6jB1inYsH"),
    ];
    for (name, id, secret) in clients {
        let q = [("client_id", id), ("client_secret", secret), ("v", "5.131")];
        let r: Value = match http.get("https://oauth.vk.com/get_anonym_token").query(&q).send().await {
            Ok(r) => r.json().await.unwrap_or(Value::Null),
            Err(e) => Value::String(e.to_string()),
        };
        let Some(anon) = r.get("token").or(r.get("access_token")).and_then(Value::as_str) else {
            println!("✗ {name}: анонимный токен — {}", brief(&r));
            continue;
        };
        println!("✓ {name}: анонимный токен получен");
        let q = [("access_token", anon), ("client_id", id), ("device_name", "Sonora"), ("v", "5.131"), ("force_regenerate", "1")];
        let r: Value = http.post("https://api.vk.com/method/auth.getAuthCode").form(&q).send().await.unwrap().json().await.unwrap_or(Value::Null);
        println!("  {} getAuthCode: {}", if r.get("response").is_some() { "✓" } else { "✗" }, brief(&r));
        if let Some(url) = r.pointer("/response/auth_url").and_then(Value::as_str) {
            println!("  ссылка для QR: {}…", url.chars().take(40).collect::<String>());
        }
    }
}
