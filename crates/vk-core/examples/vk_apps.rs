//! Какие приложения VK дают доступ к музыке через вход на странице VK.
//! cargo run -q -p vk-core --example vk_apps
//!
//! Для выбранного приложения открывается страница входа VK. После входа
//! скопируйте адрес из браузера (oauth.vk.com/blank.html#access_token=…)
//! и вставьте его — ввод скрыт, токен не печатается и не сохраняется.

use serde_json::Value;
use std::io::{self, Write};

const KATE_UA: &str = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)";
const ANDROID_UA: &str = "VKAndroidApp/8.52-14102 (Android 13; SDK 33; arm64-v8a; Sonora; ru; 2400x1080)";
const IOS_UA: &str = "com.vk.vkclient/1654 (iPhone, iOS 16.0, iPhone14,2, Scale/3.0)";

struct App {
    name: &'static str,
    id: &'static str,
    ua: &'static str,
}

const APPS: &[App] = &[
    App { name: "VK для Windows", id: "3697615", ua: KATE_UA },
    App { name: "VK для iPhone", id: "3140623", ua: IOS_UA },
    App { name: "VK для Android", id: "2274003", ua: ANDROID_UA },
    App { name: "VK Admin", id: "6121396", ua: ANDROID_UA },
    App { name: "VK Мессенджер (VK Me)", id: "6146827", ua: ANDROID_UA },
    App { name: "BOOM (музыка VK)", id: "5776857", ua: ANDROID_UA },
];

fn line(prompt: &str) -> String {
    print!("{prompt}");
    io::stdout().flush().ok();
    let mut s = String::new();
    io::stdin().read_line(&mut s).ok();
    s.trim().to_owned()
}

fn token_from(url: &str) -> Option<(String, String)> {
    let part = url.split_once('#').map(|x| x.1).or_else(|| url.split_once('?').map(|x| x.1))?;
    let get = |n: &str| part.split('&').find_map(|kv| kv.strip_prefix(&format!("{n}=")[..]).map(str::to_owned));
    Some((get("access_token").filter(|t| !t.is_empty())?, get("user_id").unwrap_or_default()))
}

async fn call(http: &reqwest::Client, ua: &str, token: &str, method: &str, params: &[(&str, String)]) -> Result<Value, String> {
    let mut q: Vec<(&str, String)> = vec![("access_token", token.to_owned()), ("v", "5.199".into())];
    q.extend(params.iter().cloned());
    let r: Value = http
        .post(format!("https://api.vk.com/method/{method}"))
        .header("User-Agent", ua)
        .form(&q)
        .send()
        .await
        .map_err(|e| e.to_string())?
        .json()
        .await
        .map_err(|e| e.to_string())?;
    if let Some(v) = r.get("response") {
        return Ok(v.clone());
    }
    let e = &r["error"];
    Err(format!("код {}: {}", e["error_code"], e["error_msg"].as_str().unwrap_or("?")))
}

fn count(v: &Value) -> String {
    if let Some(n) = v.get("count") {
        return format!("count={n}");
    }
    if let Some(a) = v.as_array() {
        return format!("{} шт.", a.len());
    }
    v.as_object().map(|o| o.keys().take(5).cloned().collect::<Vec<_>>().join(",")).unwrap_or_default()
}

async fn probe(app: &App, token: &str, uid: &str) {
    let http = reqwest::Client::new();
    let tests: Vec<(&str, Vec<(&str, String)>)> = vec![
        ("audio.get", vec![("owner_id", uid.to_owned()), ("count", "3".into())]),
        ("audio.search", vec![("q", "Кино".into()), ("count", "3".into())]),
        ("audio.getRecommendations", vec![("count", "3".into())]),
        ("audio.getPlaylists", vec![("owner_id", uid.to_owned()), ("count", "3".into())]),
        ("audio.getStreamMixAudios", vec![("mix_id", "common".into()), ("count", "3".into())]),
        ("catalog.getAudio", vec![("need_blocks", "1".into())]),
    ];
    println!("\n== {} ({}) ==", app.name, app.id);
    for ua in [app.ua, KATE_UA] {
        println!("-- User-Agent: {}", if ua == KATE_UA { "Kate" } else { "своего приложения" });
        for (m, p) in &tests {
            match call(&http, ua, token, m, p).await {
                Ok(v) => println!("  ✓ {m}: {}", count(&v)),
                Err(e) => println!("  ✗ {m}: {e}"),
            }
        }
        if app.ua == KATE_UA {
            break;
        }
    }
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    println!("Проба приложений VK для музыки. Выберите приложение:");
    for (i, a) in APPS.iter().enumerate() {
        println!("  {}. {} (id {})", i + 1, a.name, a.id);
    }
    println!("  или введите свой client_id числом; пусто — выход");
    loop {
        let pick = line("\nНомер: ");
        if pick.is_empty() {
            break;
        }
        let custom;
        let app = match pick.parse::<usize>() {
            Ok(n) if (1..=APPS.len()).contains(&n) => &APPS[n - 1],
            Ok(_) => {
                custom = App { name: "своё приложение", id: Box::leak(pick.clone().into_boxed_str()), ua: ANDROID_UA };
                &custom
            }
            Err(_) => continue,
        };
        let url = format!(
            "https://oauth.vk.com/authorize?client_id={}&display=page&response_type=token&revoke=1&v=5.131&scope=audio%2Coffline&redirect_uri=https%3A%2F%2Foauth.vk.com%2Fblank.html",
            app.id
        );
        println!("Открываю страницу входа VK для «{}».", app.name);
        println!("Если браузер не открылся: {url}");
        let _ = std::process::Command::new("rundll32").args(["url.dll,FileProtocolHandler", &url]).spawn();
        println!("Если VK показал ошибку (например «Security Error» или «приложение недоступно») — просто нажмите Enter.");
        // Подсказку печатаем сами: rpassword выводит кириллицу в консоль Windows кракозябрами.
        print!("Вставьте адрес из браузера после входа (ввод скрыт): ");
        io::stdout().flush().ok();
        let pasted = rpassword::read_password().unwrap_or_default();
        match token_from(&pasted) {
            Some((t, uid)) => probe(app, &t, &uid).await,
            None => println!("== {} ({}) == ✗ токен не получен (страница входа не пустила)", app.name, app.id),
        }
    }
}
