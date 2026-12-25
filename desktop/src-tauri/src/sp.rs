//! Spotify на ПК: обычный веб-плеер open.spotify.com в своём окне.
//! Пользователь входит на странице Spotify сам; дальше окно скрыто и играет музыку,
//! а мост (shared/spotify-bridge.js) передаёт Sonora библиотеку и слушает команды.
//! Окно живёт в отдельном профиле: выход из Spotify не трогает остальные сервисы.

use std::path::PathBuf;

use tauri::{AppHandle, Emitter, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder, WindowEvent};

const LABEL: &str = "spotify";
const HOME: &str = "https://open.spotify.com/";
const LOGIN: &str = "https://accounts.spotify.com/ru/login?continue=https%3A%2F%2Fopen.spotify.com%2F";
const BRIDGE: &str = include_str!("../../../shared/spotify-bridge.js");
/// Первые три — то, что Tauri ставит сам; дальше: звук без нажатия в скрытом окне,
/// медиаклавиши остаются за Sonora, скрытая страница не засыпает.
const ARGS: &str = "--disable-features=msWebOOUI,msPdfOOUI,msSmartScreenProtection,HardwareMediaKeyHandling,CalculateNativeWinOcclusion \
--autoplay-policy=no-user-gesture-required --disable-background-timer-throttling --disable-renderer-backgrounding --disable-backgrounding-occluded-windows";

type R<T> = Result<T, String>;

/// В отладочной сборке к окну можно подключиться инструментами разработчика.
fn args() -> String {
    match std::env::var("SONORA_SP_PORT") {
        Ok(p) if cfg!(debug_assertions) => {
            // Переменная с портом главного окна перебила бы наш.
            std::env::remove_var("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS");
            format!("{ARGS} --remote-debugging-port={p} --remote-allow-origins=*")
        }
        _ => ARGS.into(),
    }
}

fn profile(app: &AppHandle) -> R<PathBuf> {
    Ok(app.path().app_local_data_dir().map_err(|e| e.to_string())?.join("spotify"))
}

fn build(app: &AppHandle, url: &str, visible: bool) -> R<WebviewWindow> {
    let w = WebviewWindowBuilder::new(app, LABEL, WebviewUrl::External(url.parse().map_err(|e| format!("{e}"))?))
        .title("Вход в Spotify")
        .inner_size(1000.0, 760.0)
        .center()
        .visible(visible)
        .skip_taskbar(!visible)
        .data_directory(profile(app)?)
        .additional_browser_args(&args())
        .initialization_script(BRIDGE)
        .build()
        .map_err(|e| e.to_string())?;
    let h = app.clone();
    w.on_window_event(move |e| {
        // Крестик только прячет окно: в нём может играть музыка.
        if let WindowEvent::CloseRequested { api, .. } = e {
            api.prevent_close();
            if let Some(w) = h.get_webview_window(LABEL) {
                let _ = w.hide();
                let _ = w.set_skip_taskbar(true);
            }
            let _ = h.emit_to("main", "sp-hidden", ());
        }
    });
    Ok(w)
}

/// Тихо поднять плеер (вход уже был).
#[tauri::command]
pub async fn sp_start(app: AppHandle) -> R<()> {
    if app.get_webview_window(LABEL).is_none() {
        build(&app, HOME, false)?;
    }
    Ok(())
}

/// Показать страницу входа Spotify.
#[tauri::command]
pub async fn sp_open_login(app: AppHandle) -> R<()> {
    let Some(w) = app.get_webview_window(LABEL) else {
        build(&app, LOGIN, true)?;
        return Ok(());
    };
    w.navigate(LOGIN.parse().map_err(|e| format!("{e}"))?).map_err(|e| e.to_string())?;
    show(&w);
    Ok(())
}

fn show(w: &WebviewWindow) {
    let _ = w.set_skip_taskbar(false);
    let _ = w.show();
    let _ = w.set_focus();
}

/// Показать само окно Spotify: например, если он просит что-то подтвердить.
#[tauri::command]
pub async fn sp_show(app: AppHandle) -> R<()> {
    match app.get_webview_window(LABEL) {
        Some(w) => {
            let _ = w.set_title("Spotify");
            show(&w);
        }
        None => {
            build(&app, HOME, true)?;
        }
    }
    Ok(())
}

#[tauri::command]
pub async fn sp_hide(app: AppHandle) {
    if let Some(w) = app.get_webview_window(LABEL) {
        let _ = w.hide();
        let _ = w.set_skip_taskbar(true);
    }
}

#[tauri::command]
pub async fn sp_reload(app: AppHandle) -> R<()> {
    match app.get_webview_window(LABEL) {
        Some(w) => w.navigate(HOME.parse().map_err(|e| format!("{e}"))?).map_err(|e| e.to_string()),
        None => build(&app, HOME, false).map(|_| ()),
    }
}

/// Команда мосту. Имя метода и параметры уходят как JSON — в код страницы они не подставляются.
#[tauri::command]
pub async fn sp_call(app: AppHandle, id: u32, method: String, args: serde_json::Value) -> R<()> {
    let w = app.get_webview_window(LABEL).ok_or("Spotify не запущен")?;
    let method = serde_json::to_string(&method).map_err(|e| e.to_string())?;
    w.eval(format!("window.__sonoraSp && window.__sonoraSp.call({id}, {method}, {args})")).map_err(|e| e.to_string())
}

/// Выход: стираем профиль окна вместе с сессией Spotify.
#[tauri::command]
pub async fn sp_logout(app: AppHandle) -> R<()> {
    if let Some(w) = app.get_webview_window(LABEL) {
        let _ = w.clear_all_browsing_data();
        let _ = w.destroy();
    }
    if let Ok(p) = profile(&app) {
        // Браузерный процесс закрывается не мгновенно и держит файлы.
        for _ in 0..10 {
            tokio::time::sleep(std::time::Duration::from_millis(400)).await;
            if !p.exists() || std::fs::remove_dir_all(&p).is_ok() {
                break;
            }
        }
    }
    Ok(())
}
