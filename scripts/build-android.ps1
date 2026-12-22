param(
    [ValidateSet("debug", "release")]
    [string]$BuildType = "debug",
    [switch]$SkipRust,
    [string]$NdkVersion = "29.0.14206865"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Sdk = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "D:\Android\Sdk" }
$Ndk = Join-Path $Sdk "ndk\$NdkVersion"
$Toolchain = Join-Path $Ndk "toolchains\llvm\prebuilt\windows-x86_64\bin"
$Clang = Join-Path $Toolchain "aarch64-linux-android30-clang.cmd"
if (-not (Test-Path -LiteralPath $Clang)) {
    throw "NDK toolchain not found: $Clang"
}

if (-not $SkipRust) {
    $env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = $Clang
    $env:CC_aarch64_linux_android = $Clang
    $env:AR_aarch64_linux_android = Join-Path $Toolchain "llvm-ar.exe"
    Write-Host "==> Building Rust core (aarch64-linux-android)"
    Push-Location (Join-Path $Root "core")
    try {
        cargo build --release --target aarch64-linux-android -p hfc-daemon -p hfc-jni
        if ($LASTEXITCODE -ne 0) { throw "cargo build failed" }
    } finally {
        Pop-Location
    }
    $Out = Join-Path $Root "core\target\aarch64-linux-android\release"
    $Jni = Join-Path $Root "app\src\main\jniLibs\arm64-v8a"
    New-Item -ItemType Directory -Force -Path $Jni | Out-Null
    Copy-Item -LiteralPath (Join-Path $Out "libhfc_core.so") -Destination (Join-Path $Jni "libhfc_core.so") -Force
    Copy-Item -LiteralPath (Join-Path $Out "hfc-daemon") -Destination (Join-Path $Jni "libhfc_daemon.so") -Force
}

$Task = if ($BuildType -eq "release") { ":app:assembleRelease" } else { ":app:assembleDebug" }
Push-Location $Root
try {
    & (Join-Path $Root "gradlew.bat") $Task --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
} finally {
    Pop-Location
}

$Apk = if ($BuildType -eq "release") {
    Join-Path $Root "app\build\outputs\apk\release\app-release-unsigned.apk"
} else {
    Join-Path $Root "app\build\outputs\apk\debug\app-debug.apk"
}
Write-Host "APK: $Apk"
