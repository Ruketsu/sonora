# Builds the Rust core for Android and generates UniFFI Kotlin bindings.
# Usage: .\mobile\build-rust.ps1            (release, arm64 + x86_64 for the emulator)
#        .\mobile\build-rust.ps1 -Debug
# Keep this file ASCII-only: Windows PowerShell 5.1 reads BOM-less scripts as ANSI.
param(
    [string[]]$Targets = @("arm64-v8a", "x86_64"),
    [switch]$Debug
)
# Not "Stop": cargo writes normal progress to stderr, which PS 5.1 would treat as an error.
# Failures are detected via $LASTEXITCODE instead.
$ErrorActionPreference = "Continue"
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
    # Build as an explicit array: "if" would unroll a 1-element array into a string,
    # and splatting a string passes it character by character.
    $profileArgs = @()
    if (-not $Debug) { $profileArgs += "--release" }
    # Keep local paths (user name) out of the published library.
    $cargoHome = if ($env:CARGO_HOME) { $env:CARGO_HOME } else { "$env:USERPROFILE\.cargo" }
    $env:RUSTFLAGS = "--remap-path-prefix=$cargoHome=cargo --remap-path-prefix=$root=src"
    cargo ndk @tArgs --platform 26 -o "$app\jniLibs" build -p ym-ffi @profileArgs
    $env:RUSTFLAGS = $null
    if ($LASTEXITCODE -ne 0) { throw "cargo ndk failed" }

    # Bindings come from an unstripped host (debug) build: release .so files are stripped,
    # which removes the UniFFI metadata. The interface is identical on every platform.
    cargo build -q -p ym-ffi
    if ($LASTEXITCODE -ne 0) { throw "host build of ym-ffi failed" }
    $lib = "$root\target\debug\ym_ffi.dll"
    cargo run -q -p uniffi-bindgen -- generate --library $lib --language kotlin --no-format --out-dir "$app\java"
    if ($LASTEXITCODE -ne 0) { throw "uniffi-bindgen failed" }
    Write-Host "Done: $app\jniLibs and Kotlin bindings in $app\java\uniffi"
}
finally {
    Pop-Location
}
