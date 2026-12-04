# Собирает Rust-ядро под Android и генерирует Kotlin-биндинги UniFFI.
# Запуск: .\mobile\build-rust.ps1  (по умолчанию release, arm64 + x86_64 для эмулятора)
param(
    [string[]]$Targets = @("arm64-v8a", "x86_64"),
    [switch]$Debug
)
$ErrorActionPreference = "Stop"
$root = Resolve-Path "$PSScriptRoot\.."
$app = "$PSScriptRoot\app\src\main"

if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
if (-not $env:ANDROID_NDK_HOME) {
    $ndk = Get-ChildItem "$env:ANDROID_HOME\ndk" | Sort-Object Name -Descending | Select-Object -First 1
    $env:ANDROID_NDK_HOME = $ndk.FullName
}
Write-Host "NDK: $env:ANDROID_NDK_HOME"

Push-Location $root
try {
    $tArgs = @()
    foreach ($t in $Targets) { $tArgs += @("-t", $t) }
    $profileArgs = if ($Debug) { @() } else { @("--release") }
    cargo ndk @tArgs --platform 26 -o "$app\jniLibs" build -p ym-ffi @profileArgs
    if ($LASTEXITCODE -ne 0) { throw "cargo ndk завершился с ошибкой" }

    $profileDir = if ($Debug) { "debug" } else { "release" }
    $lib = "$root\target\aarch64-linux-android\$profileDir\libym_ffi.so"
    if (-not (Test-Path $lib)) { $lib = (Get-ChildItem "$root\target\*-linux-android*\$profileDir\libym_ffi.so" | Select-Object -First 1).FullName }
    cargo run -q -p uniffi-bindgen -- generate --library $lib --language kotlin --no-format --out-dir "$app\java"
    if ($LASTEXITCODE -ne 0) { throw "uniffi-bindgen завершился с ошибкой" }
    Write-Host "Готово: $app\jniLibs и Kotlin-биндинги в $app\java\uniffi"
}
finally {
    Pop-Location
}
