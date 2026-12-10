//! Статус в Discord «Слушает …» через локальный Discord (IPC). Вход не нужен:
//! Discord сам показывает статус в профиле того, кто запущен на этом компьютере.

use std::sync::Mutex;

use discord_rich_presence::activity::{Activity, ActivityType, Assets, StatusDisplayType, Timestamps};
use discord_rich_presence::{DiscordIpc, DiscordIpcClient};
use serde::Deserialize;
use tauri::State;

/// Приложение «Sonora» на портале Discord.
const APP_ID: &str = "1580538874474668184";

#[derive(Default)]
pub struct DiscordState {
    client: Mutex<Option<DiscordIpcClient>>,
}

/// Что сейчас играет (с фронтенда).
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Presence {
    title: String,
    artist: String,
    album: Option<String>,
    /// Обложка по https (локальные не подходят — Discord их не видит).
    cover: Option<String>,
    /// Откуда трек: «Яндекс Музыка», «VK Музыка», «С устройства».
    source: String,
    /// Позиция и длительность, секунды; на паузе — без таймера.
    position: f64,
    duration: f64,
    playing: bool,
}

fn cut(s: &str, n: usize) -> String {
    // Discord требует 2–128 символов.
    let mut t: String = s.chars().take(n).collect();
    while t.chars().count() < 2 {
        t.push(' ');
    }
    t
}

impl DiscordState {
    fn with<F: FnOnce(&mut DiscordIpcClient) -> Result<(), discord_rich_presence::error::Error>>(&self, f: F) {
        let mut guard = self.client.lock().unwrap();
        if guard.is_none() {
            let mut c = DiscordIpcClient::new(APP_ID);
            if c.connect().is_err() {
                return; // Discord не запущен — попробуем в следующий раз
            }
            *guard = Some(c);
        }
        if let Some(c) = guard.as_mut() {
            if f(c).is_err() {
                // Discord закрыли — переподключимся при следующем обновлении.
                let _ = c.close();
                *guard = None;
            }
        }
    }

    fn clear(&self) {
        let mut guard = self.client.lock().unwrap();
        if let Some(c) = guard.as_mut() {
            let _ = c.clear_activity();
            let _ = c.close();
        }
        *guard = None;
    }
}

#[tauri::command]
pub fn discord_presence(st: State<'_, DiscordState>, p: Option<Presence>) {
    let Some(p) = p else {
        st.clear();
        return;
    };
    st.with(|c| {
        let details = cut(&p.title, 128);
        let state = cut(&p.artist, 128);
        let large_text = cut(&p.album.clone().filter(|a| !a.is_empty()).unwrap_or_else(|| p.source.clone()), 128);
        let image = p.cover.clone().filter(|u| u.starts_with("https://")).unwrap_or_else(|| "logo".into());
        let mut a = Activity::new()
            .activity_type(ActivityType::Listening)
            .status_display_type(StatusDisplayType::Details)
            .details(details.as_str())
            .state(state.as_str())
            .assets(Assets::new().large_image(image.as_str()).large_text(large_text.as_str()).small_image("logo").small_text(p.source.as_str()));
        if p.playing && p.duration > 0.0 {
            let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0);
            let start = now - (p.position * 1000.0) as i64;
            a = a.timestamps(Timestamps::new().start(start).end(start + (p.duration * 1000.0) as i64));
        }
        c.set_activity(a)
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Ручная проверка с запущенным Discord: `cargo test --lib discord -- --ignored --nocapture`.
    #[test]
    #[ignore]
    fn shows_status() {
        let st = DiscordState::default();
        let mut c = DiscordIpcClient::new(APP_ID);
        println!("подключение к Discord: {:?}", c.connect().is_ok());
        let _ = c.close();
        st.with(|c| {
            c.set_activity(
                Activity::new()
                    .activity_type(ActivityType::Listening)
                    .status_display_type(StatusDisplayType::Details)
                    .details("Проклятый старый дом")
                    .state("Король и Шут")
                    .assets(Assets::new().large_image("logo").large_text("Проверка Sonora"))
                    .timestamps(Timestamps::new().start(std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_millis() as i64)),
            )
        });
        println!("статус отправлен, держу 45 секунд");
        std::thread::sleep(std::time::Duration::from_secs(45));
        st.clear();
    }
}
