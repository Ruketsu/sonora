// В релизе не открывать консольное окно на Windows.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    sonora_lib::run()
}
