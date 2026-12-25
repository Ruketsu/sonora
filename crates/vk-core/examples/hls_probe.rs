//! Проверка загрузки потока: `cargo run -p vk-core --example hls_probe -- <m3u8> <файл>`.
#[tokio::main(flavor = "current_thread")]
async fn main() {
    let a: Vec<String> = std::env::args().collect();
    let t = std::time::Instant::now();
    let (b, ext) = vk_core::hls::download(&reqwest::Client::new(), &a[1]).await.expect("поток");
    println!("{} КБ .{ext} за {:?}", b.len() / 1024, t.elapsed());
    std::fs::write(&a[2], b).unwrap();
}
