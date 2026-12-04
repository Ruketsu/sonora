//! Пробный вход в VK по SMS-коду (без пароля) от имени приложения VK для Android.
//! cargo run -q -p vk-core --example vk_sms --target-dir target\vksms
//!
//! Номер и код вводятся только здесь. Ответы VK печатаются без значений токенов.
//! При успехе токен сохраняется в %APPDATA%\ru.ruketsu.sonora\vk_token.json (как у vk_check).

use std::io::{self, Write};

use serde_json::Value;

const ID: &str = "2274003";
const SECRET: &str = "hHbZxrka2uZ6jB1inYsH";
const UA: &str = "VKAndroidApp/8.52-14102 (Android 13; SDK 33; arm64-v8a; Sonora; ru; 2400x1080)";
const API: &str = "https://api.vk.com/method";
const V: &str = "5.131";

fn ask(p: &str) -> String {
    print!("{p}");
    io::stdout().flush().ok();
    let mut s = String::new();
    io::stdin().read_line(&mut s).ok();
    s.trim().to_owned()
}

/// Ответ без секретов: ключи и короткие значения, токены скрыты.
fn show(v: &Value) -> String {
    let body = v.get("response").or(v.get("error")).unwrap_or(v);
    match body.as_object() {
        Some(o) => o
            .iter()
            .map(|(k, val)| {
                if k.contains("token") || k == "sid" || k.contains("hash") {
                    format!("{k}=…")
                } else {
                    let s = val.to_string();
                    format!("{k}={}", s.chars().take(60).collect::<String>())
                }
            })
            .collect::<Vec<_>>()
            .join(", "),
        None => body.to_string().chars().take(200).collect(),
    }
}

/// Вызов метода; на капчу (код 14) открывает картинку и повторяет с ответом пользователя.
async fn call(http: &reqwest::Client, method: &str, params: &[(&str, &str)]) -> Value {
    let mut captcha: Option<(String, String)> = None;
    for _ in 0..4 {
        let mut q: Vec<(&str, &str)> = vec![("v", V)];
        q.extend_from_slice(params);
        if let Some((sid, key)) = &captcha {
            q.push(("captcha_sid", sid));
            q.push(("captcha_key", key));
        }
        let r: Value = match http.post(format!("{API}/{method}")).form(&q).send().await {
            Ok(r) => r.json().await.unwrap_or(Value::Null),
            Err(e) => return Value::String(e.to_string()),
        };
        if r.pointer("/error/error_code").and_then(Value::as_i64) != Some(14) {
            return r;
        }
        let sid = r.pointer("/error/captcha_sid").and_then(Value::as_str).unwrap_or_default().to_owned();
        let img = r.pointer("/error/captcha_img").and_then(Value::as_str).unwrap_or_default().to_owned();
        println!("   VK просит капчу ({method}). Картинка откроется в браузере, если нет — откройте ссылку:\n   {img}");
        let _ = std::process::Command::new("rundll32").args(["url.dll,FileProtocolHandler", &img]).spawn();
        let key = ask("   Текст с картинки: ");
        captcha = Some((sid, key));
    }
    Value::String("капча не пройдена".into())
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let http = reqwest::Client::builder().user_agent(UA).build().unwrap();
    let r: Value = http
        .get("https://oauth.vk.com/get_anonym_token")
        .query(&[("client_id", ID), ("client_secret", SECRET), ("v", V)])
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap_or(Value::Null);
    let Some(anon) = r.get("token").or(r.get("access_token")).and_then(Value::as_str).map(str::to_owned) else {
        return println!("✗ анонимный токен: {}", show(&r));
    };
    println!("✓ анонимный токен приложения получен");

    let phone = ask("Номер телефона VK (например +79991234567): ");
    // 1. Какой способ входа VK предлагает для этого номера.
    let r = call(&http, "auth.validateAccount", &[("access_token", &anon), ("login", &phone), ("client_id", ID), ("supported_ways", "sms,push,callreset,email")]).await;
    println!("1) validateAccount: {}", show(&r));
    let sid = r.pointer("/response/sid").and_then(Value::as_str).unwrap_or_default().to_owned();

    // 2. Отправить SMS.
    let r = call(&http, "auth.validatePhone", &[("access_token", &anon), ("phone", &phone), ("sid", &sid), ("client_id", ID), ("allow_callreset", "0"), ("voice", "0")]).await;
    println!("2) validatePhone: {}", show(&r));
    let sid = r.pointer("/response/sid").and_then(Value::as_str).map(str::to_owned).unwrap_or(sid);
    if r.get("error").is_some() {
        return println!("✗ VK не отправил SMS — дальше не идём");
    }

    // 3. Подтвердить код (VK сам выбирает: SMS или пуш в приложении VK).
    let via = r.pointer("/response/validation_type").and_then(Value::as_str).unwrap_or("");
    let hint = if via.contains("push") { "пуш-уведомления в приложении VK" } else if via.contains("sms") { "SMS" } else { "SMS или пуш-уведомления" };
    let code = ask(&format!("Код из {hint}: "));
    let r = call(&http, "auth.validatePhoneConfirm", &[("access_token", &anon), ("phone", &phone), ("sid", &sid), ("code", &code), ("client_id", ID)]).await;
    println!("3) validatePhoneConfirm: {}", show(&r));
    let sid = r.pointer("/response/sid").and_then(Value::as_str).map(str::to_owned).unwrap_or(sid);

    // 4. Обменять подтверждение на токен.
    let q = [
        ("grant_type", "phone_confirmation_sid"),
        ("client_id", ID),
        ("client_secret", SECRET),
        ("sid", sid.as_str()),
        ("username", phone.as_str()),
        ("scope", "all"),
        ("2fa_supported", "1"),
        ("v", V),
    ];
    let r: Value = http.get("https://oauth.vk.com/token").query(&q).send().await.unwrap().json().await.unwrap_or(Value::Null);
    println!("4) token: {}", show(&r));
    if let Some(token) = r.get("access_token").and_then(Value::as_str) {
        let user_id = r.get("user_id").and_then(Value::as_i64).unwrap_or(0);
        let f = std::path::PathBuf::from(std::env::var("APPDATA").unwrap()).join("ru.ruketsu.sonora").join("vk_token.json");
        std::fs::create_dir_all(f.parent().unwrap()).ok();
        std::fs::write(&f, serde_json::json!({ "token": token, "userId": user_id, "app": "VkAndroid" }).to_string()).ok();
        println!("✓ Вход по SMS выполнен, токен сохранён. Теперь запустите vk_check — он возьмёт этот токен.");
    } else {
        println!("✗ Токен не получен — пришлите этот вывод, разберу ответ VK");
    }
}
