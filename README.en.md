# Hyper-FCM

<p align="center">
  <a href="README.md">简体中文</a> | <strong>English</strong>
</p>

> Lightweight FCM keep-alive tool for Xiaomi HyperOS (launcher name: **HyperFCM**), built with a **native Rust daemon core** and a **Miuix** UI.  
> Runs via a native Root daemon by default, with automatic fallback to Shizuku when Root is unavailable.

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL%203.0-blue.svg)](LICENSE)
![Version](https://img.shields.io/badge/version-0.1.4-informational)
![Android](https://img.shields.io/badge/Android-13%2B-green)
![ABI](https://img.shields.io/badge/ABI-arm64--v8a-lightgrey)

<p align="center">
  <img src="docs/screenshots/home.png" width="24%" alt="Home" />
  <img src="docs/screenshots/apps.png" width="24%" alt="Apps" />
  <img src="docs/screenshots/app-detail.png" width="24%" alt="App detail sheet" />
  <img src="docs/screenshots/settings.png" width="24%" alt="Settings" />
</p>

## Overview

Hyper-FCM is an independent rewrite based on [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix). Long-running polling and policy enforcement live in a standalone native Rust daemon (`libhfc_daemon.so`) that keeps running even after the UI process is closed or force-stopped. The interface is built with **Miuix `0.9.5-rc06`**, featuring HyperOS 4-style progressive top-bar blur, a floating glass navigation bar, glass dropdown menus, bottom sheets, and optional Monet dynamic theming.

| Metric | Upstream `:guard` only | Upstream total (w/ bg UI) | Hyper-FCM Root Daemon |
| --- | ---: | ---: | ---: |
| Resident processes | `:guard` | Main process + `:guard` | `libhfc_daemon.so` |
| `TOTAL PSS` | 68.5 MiB | 108.4 MiB | **2.11 MiB** |
| `RSS` | 86.0 MiB | 263.6 MiB | **2.42 MiB** |
| Threads | 20 | 49 + 20 | **2** |

> Measured on Redmi K90 Ultra (`OS4.0.11.0.XHPCNXM`, KernelSU `3.3.2`) using `dumpsys meminfo` and `/proc/<pid>`. Hyper-FCM enables automatic background UI process exit by default so only `libhfc_daemon.so` stays resident; Shizuku compatibility mode runs its `UserService` inside Android ART and does not share the ~2 MiB Root footprint.

## Features

- **Dual backends, single active**
  - **Auto (Root first)**: uses the native Rust daemon when Root is available, otherwise falls back to an authorized Shizuku instance.
  - **Root only**: launches the native daemon via `su`, detached from the app UI lifecycle.
  - **Shizuku only**: runs the same Rust core inside a minimal Kotlin AIDL `UserService` via JNI.
  - Only one backend executes at any time; switching cleanly stops the previous backend and migrates config.
- **FCM protection policies**
  - Preserves existing `MILLET_NO_RESTRICT_APP` entries and keeps GMS protected.
  - Clears explicit Greezer restrictions on GMS and restores normal allowlisting.
  - Merges Aurogon broadcast rules owned by this app without overwriting cloud or third-party entries.
  - Optional **FCM reconnect**: probes live GMS sockets on ports `5228–5230` (displayed on Home & Diagnostics), supports automatic and one-tap manual reconnect, and includes a **Quick Settings tile**.
  - Optional **HyperOS 4 nighttime protection** (experimental, off by default): tracks ownership of `com.miui.game.allowlist` exemptions and only cleans up entries it added.
  - Per-**Android user** policy targeting (e.g., owner and dual-app profiles).
- **Per-app controls & auto-protection**
  - Direct toggle switches with `FCM Only` / `All Apps` filtering, plus Rescan and batch enable/disable actions in the top-right More menu.
  - **Auto-Protect New FCM Apps** (enabled by default): the daemon detects newly installed FCM apps automatically, enables protection, and posts an alert with an Undo action when Status Alerts are enabled.
  - Tap any app to configure Background Wakeup Allowlist, Auto-Unstop, Xiaomi autostart, AOSP battery optimization (`Unrestricted` / `Optimized` / `Restricted`), or jump straight to System App Info.
- **Backup, theming & alerts**
  - JSON configuration export/import via Android SAF with zero extra storage permissions.
  - System / Light / Dark color modes, Monet dynamic theming, flicker-free in-app EN/ZH language switching, and optional status alerts.
- **GitHub update check**
  - Configurable channel: Off / Stable / Pre-release via GitHub Releases API without sending device identifiers.

## Usage

1. Download the APK from [Releases](https://github.com/HCen229/Hyper-FCM/releases) or build from source (`arm64-v8a`, Android 13+).
2. **Root mode**:
   - KernelSU does not prompt automatically by default: open **KernelSU → Superuser**, enable **HyperFCM**, then return and tap **Reconnect**.
   - On Magisk / APatch, approve the root prompt when asked.
3. **Shizuku mode**: start Shizuku, grant permission, and select **Auto** or **Shizuku only** in **Settings → Backend mode**.
4. Open the **Apps** tab and toggle on the apps that need reliable FCM delivery; tap a row to fine-tune individual policies.

## Build

Requirements:

- JDK 21
- Android SDK Platform `37.2` / Build-Tools `37.0.0`
- Android NDK `29.0.14206865`
- Rust stable (`aarch64-linux-android` target)

```powershell
# Windows one-command build (Rust -> jniLibs -> debug APK)
.\scripts\build-android.ps1 -BuildType debug

# Run tests
cd core; cargo test -p hfc-core; cd ..
.\gradlew.bat :app:testDebugUnitTest
```

See `.github/workflows/ci.yml` for Linux/CI build and test steps.

## Project Layout

| Path | Description |
| --- | --- |
| `app/` | Android shell: Miuix UI, Root launcher bridge, Shizuku AIDL, notifications, update checker |
| `core/` | Rust workspace: `hfc-core`, `hfc-daemon`, `hfc-jni` |
| `app/src/main/jniLibs/arm64-v8a/` | Prebuilt `libhfc_core.so` and `libhfc_daemon.so` |
| `scripts/` | Build and memory sampling scripts |
| `docs/` | Architecture notes, verification records, and README screenshots |

## Security & Scope

- The Root daemon only exposes fixed RPC methods—no arbitrary shell execution. Package names, user IDs, and op codes are validated, and subprocess arguments are never passed through a shell.
- The Unix socket lives in app-private storage (`0600`) with `SO_PEERCRED` UID verification. The daemon checks package ownership every 20 seconds and exits cleanly if the app is uninstalled or its UID changes.
- **Disable and clean policies** only reverts Aurogon rules, managed battery optimization entries, and ownership-tracked nighttime exemptions.
- This project does not bundle or replace Google Play services and is not affiliated with Xiaomi.

## Credits

- [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix) — original approach and research docs
- [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) — Miuix Compose UI library

## License

[GPL 3.0](LICENSE)
