//! Сколько станций отдаёт Яндекс (по категориям). Токен берётся из настроек Sonora и не печатается.
//! cargo run -q -p ym-core --example stations_count
use std::collections::BTreeMap;

#[tokio::main(flavor = "current_thread")]
async fn main() {
    let path = std::path::PathBuf::from(std::env::var("APPDATA").unwrap()).join("ru.ruketsu.sonora").join("token");
    let token = std::fs::read_to_string(path).expect("нет токена").trim().to_owned();
    let c = ym_core::Client::new();
    c.set_token(Some(token));
    let dash = c.stations().await.map(|v| v.len());
    println!("подборка: {dash:?}");
    let all = c.stations_all().await.expect("список");
    let mut by: BTreeMap<String, Vec<String>> = BTreeMap::new();
    for s in &all {
        by.entry(s.kind.clone().unwrap_or_default()).or_default().push(s.name.clone());
    }
    println!("всего: {}", all.len());
    for (k, v) in by {
        println!("{k}: {} — {}", v.len(), v.iter().take(6).cloned().collect::<Vec<_>>().join(", "));
    }
}
