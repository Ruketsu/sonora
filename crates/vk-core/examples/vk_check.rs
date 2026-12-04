//! Проверка прототипа VK Музыки на вашем аккаунте.
//! Запуск: cargo run -q -p vk-core --example vk_check
//!
//! Вход: QR-код (сканируете телефоном, где открыт VK), страница VK или пароль.
//! Пароль, если выбран, вводится только здесь и не сохраняется. Сохраняется только
//! токен — в %APPDATA%\ru.ruketsu.sonora\vk_token.json. Для нового входа удалите файл.

use std::io::{self, Write};
use std::path::PathBuf;
use std::time::{Duration, Instant};

use qrcode::render::unicode::Dense1x2;
use qrcode::QrCode;
use vk_core::{hls, AppClient, LoginResult, QrStatus, VkClient};

fn ask(prompt: &str) -> String {
    print!("{prompt}");
    io::stdout().flush().ok();
    let mut s = String::new();
    io::stdin().read_line(&mut s).ok();
    s.trim().to_owned()
}

fn token_file() -> PathBuf {
    PathBuf::from(std::env::var("APPDATA").unwrap_or_else(|_| ".".into())).join("ru.ruketsu.sonora").join("vk_token.json")
}

fn save_token(token: &str, user_id: i64, app: AppClient) {
    let f = token_file();
    std::fs::create_dir_all(f.parent().unwrap()).ok();
    std::fs::write(&f, serde_json::json!({ "token": token, "userId": user_id, "app": app }).to_string()).ok();
    println!("✓ Вход выполнен, токен сохранён в {}", f.display());
}

/// Вход по QR-коду от имени официального приложения VK для Android.
async fn login_qr() -> Option<VkClient> {
    let vk = VkClient::for_app(AppClient::VkAndroid);
    let qr = match vk.qr_start().await {
        Ok(q) => q,
        Err(e) => {
            println!("✗ {e}");
            return None;
        }
    };
    let code = QrCode::new(qr.auth_url.as_bytes()).ok()?;
    // Инверсия цветов — чтобы код читался на тёмном фоне терминала.
    let art = code.render::<Dense1x2>().dark_color(Dense1x2::Light).light_color(Dense1x2::Dark).quiet_zone(true).build();
    println!("\nОтсканируйте камерой телефона, где открыт VK, и подтвердите вход:\n{art}");
    println!("Или откройте ссылку на телефоне: {}", qr.auth_url);
    let deadline = Instant::now() + Duration::from_secs(qr.expires_in.max(60));
    let mut last = String::new();
    let mut code: Option<String> = None;
    while Instant::now() < deadline {
        tokio::time::sleep(Duration::from_secs(2)).await;
        match vk.qr_check_code(&qr, code.as_deref()).await {
            Ok(QrStatus::NeedCode) if code.is_none() => {
                println!("  VK прислал на телефон «Запрос входа в ваш VK ID с нового устройства».");
                println!("  Сверьте цифры: здесь {} — на телефоне должны быть такие же.", qr.auth_code);
                println!("  Если совпадают — подтвердите вход в уведомлении на телефоне.");
                code = Some(qr.auth_code.clone());
                continue;
            }
            Ok(QrStatus::Done { token, user_id }) => {
                save_token(&token, user_id, AppClient::VkAndroid);
                return Some(vk);
            }
            Ok(QrStatus::Expired) => {
                println!("✗ Код устарел — запустите проверку заново");
                return None;
            }
            Ok(s) => {
                let now = match &s {
                    QrStatus::Waiting => "ждём сканирования…".to_string(),
                    QrStatus::Scanned => "отсканировано, подтвердите вход на телефоне…".to_string(),
                    QrStatus::NeedCode => "код отправлен, ждём подтверждения VK…".to_string(),
                    QrStatus::Other { info } => format!("ответ VK: {info}"),
                    _ => String::new(),
                };
                if now != last {
                    println!("  {now}");
                    last = now;
                }
            }
            Err(e) => println!("  ошибка проверки: {e}"),
        }
    }
    println!("✗ Время ожидания вышло");
    None
}

/// Вход через страницу VK: ссылка открывается в браузере, адрес после входа вставляется сюда.
fn login_page() -> Option<VkClient> {
    let vk = VkClient::new();
    let url = vk_core::auth_url();
    println!("\n1) Откроется страница входа VK (если нет — скопируйте ссылку в браузер):\n   {url}");
    let _ = std::process::Command::new("rundll32").args(["url.dll,FileProtocolHandler", &url]).spawn();
    println!("2) Войдите и разрешите доступ. 3) Скопируйте адрес страницы blank.html целиком.");
    let (token, user_id) = vk_core::token_from_url(&ask("Вставьте адрес: "))?;
    vk.set_token(Some(token.clone()), user_id);
    save_token(&token, user_id, AppClient::Kate);
    Some(vk)
}

async fn login_password() -> Option<VkClient> {
    let vk = VkClient::new();
    let user = ask("Логин VK (телефон или почта): ");
    // Подсказку печатаем сами: rpassword пишет её байтами UTF-8, и в консоли Windows — кракозябры.
    print!("Пароль (ввод скрыт): ");
    io::stdout().flush().ok();
    let pass = rpassword::read_password().unwrap_or_default();
    let mut code: Option<String> = None;
    let mut captcha: Option<(String, String)> = None;
    for _ in 0..5 {
        let cap = captcha.as_ref().map(|(s, k)| (s.as_str(), k.as_str()));
        match vk.login(&user, &pass, code.as_deref(), cap).await {
            Ok(LoginResult::Ok { token, user_id }) => {
                save_token(&token, user_id, AppClient::Kate);
                return Some(vk);
            }
            Ok(LoginResult::NeedCode { kind, phone_mask, .. }) => {
                let hint = if kind == "sms" {
                    format!("код из SMS{}", phone_mask.map(|m| format!(" на {m}")).unwrap_or_default())
                } else {
                    "код из приложения-генератора или сообщения от VK".into()
                };
                code = Some(ask(&format!("Двухфакторка: введите {hint}: ")));
            }
            Ok(LoginResult::NeedCaptcha { sid, img }) => {
                println!("VK просит капчу. Откройте картинку: {img}");
                captcha = Some((sid, ask("Текст с картинки: ")));
            }
            Err(e) => {
                println!("✗ Вход не удался: {e}");
                return None;
            }
        }
    }
    None
}

macro_rules! step {
    ($name:expr, $fut:expr, $show:expr) => {
        match $fut.await {
            Ok(v) => {
                println!("✓ {:<22} {}", $name, ($show)(&v));
                Some(v)
            }
            Err(e) => {
                println!("✗ {:<22} {}", $name, e);
                None
            }
        }
    };
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let saved: Option<serde_json::Value> = std::fs::read_to_string(token_file()).ok().and_then(|s| serde_json::from_str(&s).ok());
    let vk = match saved {
        Some(v) => {
            let app: AppClient = serde_json::from_value(v["app"].clone()).unwrap_or_default();
            let vk = VkClient::for_app(app);
            vk.set_token(v["token"].as_str().map(str::to_owned), v["userId"].as_i64().unwrap_or(0));
            println!("Использую сохранённый токен ({app:?}). Для нового входа удалите {}", token_file().display());
            vk
        }
        None => {
            let way = ask("Как войти? 1 — QR-код (рекомендуется), 2 — страница VK, 3 — логин и пароль [1]: ");
            let vk = match way.as_str() {
                "2" => login_page(),
                "3" => login_password().await,
                _ => login_qr().await,
            };
            let Some(vk) = vk else { return };
            vk
        }
    };

    let names = |items: &[vk_core::Audio]| items.iter().take(3).map(|a| format!("{} — {}", a.artist, a.title)).collect::<Vec<_>>().join("; ");
    step!("профиль", vk.me(), |u: &vk_core::VkUser| format!("{} {}", u.first_name, u.last_name));
    let mine = step!("мои аудио", vk.my_audios(10, 0), |r: &vk_core::Items<vk_core::Audio>| format!("{} всего: {}", r.count, names(&r.items)));
    step!("поиск «Кино»", vk.search("Кино", 5, 0), |r: &vk_core::Items<vk_core::Audio>| names(&r.items));
    step!("рекомендации", vk.recommendations(5, None), |r: &vk_core::Items<vk_core::Audio>| names(&r.items));
    let mix = step!("VK Микс", vk.mix(5), |r: &Vec<vk_core::Audio>| names(r));
    step!("популярное", vk.popular(5), |r: &Vec<vk_core::Audio>| names(r));
    step!("плейлисты", vk.playlists(5), |r: &vk_core::Items<vk_core::AudioPlaylist>| {
        format!("{} всего: {}", r.count, r.items.iter().take(3).map(|p| p.title.clone()).collect::<Vec<_>>().join("; "))
    });

    // Скачивание: трек из «Моих аудио», а если их не дали — из VK Микса.
    let first = mine.and_then(|m| m.items.into_iter().next()).or_else(|| mix.and_then(|m| m.into_iter().next()));
    let Some(first) = first else {
        println!("— нет треков, скачивание не проверено");
        return;
    };
    let Some(url) = step!("ссылка на поток", vk.fresh_url(&first), |u: &String| {
        if u.contains(".m3u8") { "HLS (m3u8)".to_string() } else { "прямой файл".to_string() }
    }) else {
        return;
    };
    let started = Instant::now();
    match hls::download(vk.http(), &url).await {
        Ok((bytes, ext)) => {
            let out = std::env::temp_dir().join(format!("sonora-vk-check.{ext}"));
            std::fs::write(&out, &bytes).ok();
            println!(
                "✓ {:<22} {} — {}: {:.1} МБ, {ext}, за {:.1} с\n  Файл: {}",
                "скачивание",
                first.artist,
                first.title,
                bytes.len() as f64 / 1_048_576.0,
                started.elapsed().as_secs_f64(),
                out.display()
            );
        }
        Err(e) => println!("✗ {:<22} {e}", "скачивание"),
    }
}
