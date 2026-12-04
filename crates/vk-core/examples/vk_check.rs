//! Проверка прототипа VK Музыки на вашем аккаунте.
//! Запуск: cargo run -q -p vk-core --example vk_check
//!
//! Логин и пароль вводятся здесь, в вашем терминале, и никуда не сохраняются.
//! Сохраняется только токен — в %APPDATA%\ru.ruketsu.sonora\vk_token.json
//! (тот же, что потом возьмёт приложение). Чтобы войти заново — удалите этот файл.

use std::io::{self, Write};
use std::path::PathBuf;

use vk_core::{hls, LoginResult, VkClient};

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

fn save_token(token: &str, user_id: i64) {
    let f = token_file();
    std::fs::create_dir_all(f.parent().unwrap()).ok();
    std::fs::write(&f, serde_json::json!({ "token": token, "userId": user_id }).to_string()).ok();
    println!("✓ Вход выполнен, токен сохранён в {}", f.display());
}

/// Вход через страницу VK: ссылка открывается в браузере, адрес после входа вставляется сюда.
fn login_via_page(vk: &VkClient) -> bool {
    let url = vk_core::auth_url();
    println!("\n1) Сейчас откроется страница входа VK (если не открылась — скопируйте ссылку в браузер):\n   {url}");
    // Открыть в браузере по умолчанию (только просмотр страницы VK).
    // rundll32 передаёт ссылку браузеру без искажений (explorer может испортить «&»).
    let _ = std::process::Command::new("rundll32").args(["url.dll,FileProtocolHandler", &url]).spawn();
    println!("2) Войдите в VK любым способом и разрешите доступ.");
    println!("3) Браузер покажет страницу oauth.vk.com/blank.html — скопируйте адрес из адресной строки целиком.");
    let pasted = ask("Вставьте адрес сюда и нажмите Enter: ");
    match vk_core::token_from_url(&pasted) {
        Some((token, user_id)) => {
            vk.set_token(Some(token.clone()), user_id);
            save_token(&token, user_id);
            true
        }
        None => {
            println!("✗ В адресе нет access_token — скопируйте ссылку именно со страницы blank.html");
            false
        }
    }
}

async fn login(vk: &VkClient) -> bool {
    let way = ask("Как войти? 1 — через страницу VK (рекомендуется), 2 — логин и пароль [1]: ");
    if way != "2" {
        return login_via_page(vk);
    }
    let user = ask("Логин VK (телефон или почта): ");
    // Подсказку печатаем сами: rpassword пишет её байтами UTF-8 прямо в консоль,
    // и в Windows-консоли кириллица превращается в кракозябры.
    print!("Пароль (ввод скрыт): ");
    io::stdout().flush().ok();
    let pass = rpassword::read_password().unwrap_or_default();
    let mut code: Option<String> = None;
    let mut captcha: Option<(String, String)> = None;
    for _ in 0..5 {
        let cap = captcha.as_ref().map(|(s, k)| (s.as_str(), k.as_str()));
        match vk.login(&user, &pass, code.as_deref(), cap).await {
            Ok(LoginResult::Ok { token, user_id }) => {
                save_token(&token, user_id);
                return true;
            }
            Ok(LoginResult::NeedCode { kind, phone_mask, .. }) => {
                let hint = if kind == "sms" {
                    format!("код из SMS{}", phone_mask.map(|m| format!(" на {m}")).unwrap_or_default())
                } else {
                    "код из приложения-генератора или из сообщения от VK".into()
                };
                code = Some(ask(&format!("Двухфакторка: введите {hint}: ")));
            }
            Ok(LoginResult::NeedCaptcha { sid, img }) => {
                println!("VK просит капчу. Откройте картинку в браузере:\n  {img}");
                captcha = Some((sid, ask("Текст с картинки: ")));
            }
            Err(e) => {
                println!("✗ Вход не удался: {e}");
                return false;
            }
        }
    }
    println!("✗ Слишком много попыток");
    false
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
    let vk = VkClient::new();
    let saved: Option<serde_json::Value> = std::fs::read_to_string(token_file()).ok().and_then(|s| serde_json::from_str(&s).ok());
    match saved {
        Some(v) => {
            vk.set_token(v["token"].as_str().map(str::to_owned), v["userId"].as_i64().unwrap_or(0));
            println!("Использую сохранённый токен (удалите {} для нового входа)", token_file().display());
        }
        None => {
            if !login(&vk).await {
                return;
            }
        }
    }

    let names = |items: &[vk_core::Audio]| items.iter().take(3).map(|a| format!("{} — {}", a.artist, a.title)).collect::<Vec<_>>().join("; ");
    step!("профиль", vk.me(), |u: &vk_core::VkUser| format!("{} {}", u.first_name, u.last_name));
    let mine = step!("мои аудио", vk.my_audios(10, 0), |r: &vk_core::Items<vk_core::Audio>| format!("{} всего: {}", r.count, names(&r.items)));
    step!("поиск «Кино»", vk.search("Кино", 5, 0), |r: &vk_core::Items<vk_core::Audio>| names(&r.items));
    step!("рекомендации", vk.recommendations(5, None), |r: &vk_core::Items<vk_core::Audio>| names(&r.items));
    step!("VK Микс", vk.mix(5), |r: &Vec<vk_core::Audio>| names(r));
    step!("популярное", vk.popular(5), |r: &Vec<vk_core::Audio>| names(r));
    step!("плейлисты", vk.playlists(5), |r: &vk_core::Items<vk_core::AudioPlaylist>| {
        format!("{} всего: {}", r.count, r.items.iter().take(3).map(|p| p.title.clone()).collect::<Vec<_>>().join("; "))
    });

    // Скачивание одного трека — главный риск прототипа.
    let Some(first) = mine.and_then(|m| m.items.into_iter().next()) else {
        println!("— нет треков в «Моих аудио», скачивание не проверено");
        return;
    };
    let Some(url) = step!("ссылка на поток", vk.fresh_url(&first), |u: &String| {
        if u.contains(".m3u8") { "HLS (m3u8)".to_string() } else { "прямой файл".to_string() }
    }) else {
        return;
    };
    let started = std::time::Instant::now();
    match hls::download(vk.http(), &url).await {
        Ok((bytes, ext)) => {
            let out = std::env::temp_dir().join(format!("sonora-vk-check.{ext}"));
            std::fs::write(&out, &bytes).ok();
            println!(
                "✓ {:<22} {} — {}: {:.1} МБ, формат {ext}, за {:.1} с\n  Файл: {}\n  Откройте его любым плеером — должна играть песня целиком.",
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
