//! Глобальные горячие клавиши (работают, когда Sonora свёрнута) и мини-плеер поверх окон.

use tauri::{AppHandle, Emitter, Manager, PhysicalPosition, WebviewUrl, WebviewWindowBuilder};
use tauri_plugin_global_shortcut::{GlobalShortcutExt, Shortcut, ShortcutState};

/// Сочетание → действие, которое выполнит фронтенд главного окна.
pub const KEYS: &[(&str, &str)] = &[
    ("ctrl+alt+Space", "toggle"),
    ("ctrl+alt+ArrowRight", "next"),
    ("ctrl+alt+ArrowLeft", "prev"),
    ("ctrl+alt+ArrowUp", "volUp"),
    ("ctrl+alt+ArrowDown", "volDown"),
    ("ctrl+alt+KeyM", "mini"),
];

pub fn plugin() -> tauri::plugin::TauriPlugin<tauri::Wry> {
    tauri_plugin_global_shortcut::Builder::new()
        .with_handler(|app, shortcut, event| {
            if event.state() != ShortcutState::Pressed {
                return;
            }
            let Some(action) = KEYS.iter().find(|(k, _)| k.parse::<Shortcut>().ok().as_ref() == Some(shortcut)).map(|(_, a)| *a) else {
                return;
            };
            // Мини-плеер тоже решает главное окно: его можно выключить в настройках.
            let _ = app.emit_to("main", "hotkey", action);
        })
        .build()
}

/// Включает или выключает горячие клавиши. Занятые другой программой сочетания пропускаются.
#[tauri::command]
pub fn hotkeys_enable(app: AppHandle, enabled: bool) -> Vec<String> {
    let gs = app.global_shortcut();
    let _ = gs.unregister_all();
    let mut busy = Vec::new();
    if enabled {
        for (k, _) in KEYS {
            if let Ok(s) = k.parse::<Shortcut>() {
                if gs.register(s).is_err() {
                    busy.push((*k).to_owned());
                }
            }
        }
    }
    busy
}

/// Показывает или закрывает мини-плеер: маленькое окно поверх остальных в правом нижнем углу.
/// Асинхронная: на Windows создание окна в синхронной команде намертво вешает программу.
#[tauri::command]
pub async fn mini_toggle(app: AppHandle) -> Result<bool, String> {
    if let Some(w) = app.get_webview_window("mini") {
        let _ = w.close();
        let _ = app.emit_to("main", "mini-open", false);
        return Ok(false);
    }
    let w = WebviewWindowBuilder::new(&app, "mini", WebviewUrl::App("index.html#mini".into()))
        .title("Sonora — мини-плеер")
        .inner_size(380.0, 92.0)
        .resizable(false)
        .decorations(false)
        .always_on_top(true)
        .skip_taskbar(true)
        .visible(false)
        .build()
        .map_err(|e| e.to_string())?;
    // Правый нижний угол основного экрана, над панелью задач.
    if let Ok(Some(m)) = w.primary_monitor() {
        let scale = m.scale_factor();
        let size = m.size();
        let pos = m.position();
        let x = pos.x + size.width as i32 - (380.0 * scale) as i32 - (20.0 * scale) as i32;
        let y = pos.y + size.height as i32 - (92.0 * scale) as i32 - (70.0 * scale) as i32;
        let _ = w.set_position(PhysicalPosition::new(x, y));
    }
    let _ = w.show();
    let _ = app.emit_to("main", "mini-open", true);
    Ok(true)
}

#[cfg(test)]
mod tests {
    #[test]
    fn all_keys_parse() {
        for (k, _) in super::KEYS {
            assert!(k.parse::<tauri_plugin_global_shortcut::Shortcut>().is_ok(), "{k}");
        }
    }
}
