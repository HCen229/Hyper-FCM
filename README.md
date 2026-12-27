# Hyper-FCM

<p align="center">
  <strong>简体中文</strong> | <a href="README.en.md">English</a>
</p>

> 面向 Xiaomi HyperOS 的轻量 FCM 保活工具（桌面显示名：**HyperFCM**）：**Rust 原生守护核心 + Miuix 界面**。  
> 优先使用 Root 原生守护进程；无可用 Root 时支持切换到 Shizuku 后端。

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL%203.0-blue.svg)](LICENSE)
![Version](https://img.shields.io/badge/version-0.1.4-informational)
![Android](https://img.shields.io/badge/Android-13%2B-green)
![ABI](https://img.shields.io/badge/ABI-arm64--v8a-lightgrey)

<p align="center">
  <img src="docs/screenshots/home.png" width="24%" alt="首页" />
  <img src="docs/screenshots/apps.png" width="24%" alt="应用列表" />
  <img src="docs/screenshots/app-detail.png" width="24%" alt="应用详情面板" />
  <img src="docs/screenshots/settings.png" width="24%" alt="设置" />
</p>

## 简介

本项目基于 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix) 独立重写。长期运行的轮询与策略同步迁移到了独立的原生 Rust 守护进程（`libhfc_daemon.so`），关闭或强制停止界面进程后仍可继续工作；界面使用 **Miuix `0.9.5-rc06`** 构建，适配 HyperOS 4 风格（渐进模糊顶栏、悬浮玻璃导航栏、玻璃下拉菜单与底栏面板、莫奈取色）。

| 指标 | 上游 `:guard`（仅守护） | 上游总计（含后台主进程） | 本项目 Root 守护 |
| --- | ---: | ---: | ---: |
| 常驻进程 | `:guard` | 主进程 + `:guard` | `libhfc_daemon.so` |
| `TOTAL PSS` | 68.5 MiB | 108.4 MiB | **2.11 MiB** |
| `RSS` | 86.0 MiB | 263.6 MiB | **2.42 MiB** |
| 线程数 | 20 | 49 + 20 | **2** |

> 数据采集于 Redmi K90 Ultra（`OS4.0.11.0.XHPCNXM`，KernelSU `3.3.2`），同一口径使用 `dumpsys meminfo` 与 `/proc/<pid>`。本项目默认开启「退后台自动释放进程」，切后台后仅保留 `libhfc_daemon.so`；Shizuku 兼容模式因 `UserService` 运行在 Android ART 中，不适用该 2 MiB 指标。

## 主要功能

- **双后端，单活切换**
  - **自动（Root 优先）**：检测到可用 Root 时启动原生 Rust 守护，否则回退到已授权的 Shizuku。
  - **仅 Root**：通过 `su` 启动原生守护，脱离界面生命周期。
  - **仅 Shizuku**：通过精简 Kotlin AIDL UserService + JNI 调用同一套 Rust 核心。
  - 同一时刻只运行一个后端，切换时自动停止旧后端并迁移配置。
- **FCM 保护策略**
  - 维护 `MILLET_NO_RESTRICT_APP` 中的 GMS 条目，关闭 Greezer 对 GMS 的显式限制。
  - 合并本应用托管的 Aurogon 广播规则，不覆盖云端与其他来源的规则。
  - 可选 **FCM 断线重连**：实时探测 GMS 的 5228–5230 长连接状态并在首页/诊断页展示，断开时自动或一键手动重连，同时提供控制中心**快捷设置磁贴**。
  - 可选 **HyperOS 4 夜间保护**（实验性，默认关闭）：按所有权维护 `com.miui.game.allowlist` 临时豁免，关闭时仅清理本应用添加的条目。
  - 支持按 **Android 用户**（如机主与双开空间）应用自启动、解除停止与电池策略。
- **逐应用精细控制与自动守护**
  - 应用列表外置开关，支持「仅看 FCM / 全部应用」筛选，右上角「更多」菜单提供重新扫描与批量开启/关闭保护。
  - 默认开启「新装应用自动守护」：守护进程自动感知新安装的 FCM 应用并开启保护，开启状态通知时弹出带「撤销」按钮的提醒。
  - 点击应用行打开详情面板，可单独调整：后台唤醒白名单、自动解除停止、小米自启动、AOSP 电池优化策略（无限制 / 优化 / 受限），并可直达系统应用信息。
- **配置备份与主题通知**
  - 支持通过 Android 系统文件选择器（SAF）导出/导入 JSON 配置备份，无需额外存储权限。
  - 颜色模式（跟随系统 / 浅色 / 深色）、莫奈取色、应用内中英双语无感切换与可选状态通知。
- **GitHub 更新检查**
  - 设置页可切换更新通道：关闭 / 稳定版 / 预发布。
  - 通过 GitHub Releases API 检查版本，不发送任何设备标识。

## 使用说明

1. 从 [Releases](https://github.com/HCen229/Hyper-FCM/releases) 下载 APK 或自行构建后安装（`arm64-v8a`，Android 13+）。
2. **Root 模式**：
   - KernelSU 默认不弹出授权框：打开 KernelSU 管理器 → 超级用户 → 开启 **HyperFCM** 开关后返回应用点击“重新连接”。
   - Magisk / APatch 按管理器提示授权即可。
3. **Shizuku 模式**：先启动 Shizuku 并授予本应用权限，在“设置 → 后端模式”中选择“自动”或“仅 Shizuku”。
4. 在“应用”页直接打开需要保活 FCM 推送的应用开关；如有特殊需求再点击该行调整细项。

## 环境与构建

构建依赖：

- JDK 21
- Android SDK Platform `37.2` / Build-Tools `37.0.0`
- Android NDK `29.0.14206865`
- Rust stable（target: `aarch64-linux-android`）

```powershell
# Windows 一键构建（Rust → jniLibs → debug APK）
.\scripts\build-android.ps1 -BuildType debug

# 运行测试
cd core; cargo test -p hfc-core; cd ..
.\gradlew.bat :app:testDebugUnitTest
```

CI 构建与测试配置见 `.github/workflows/ci.yml`。

## 目录结构

| 路径 | 说明 |
| --- | --- |
| `app/` | Android 壳：Miuix UI、Root 启动桥、Shizuku AIDL、通知、更新检查 |
| `core/` | Rust workspace：`hfc-core`、`hfc-daemon`、`hfc-jni` |
| `app/src/main/jniLibs/arm64-v8a/` | 预构建 `libhfc_core.so` 与 `libhfc_daemon.so` |
| `scripts/` | 构建与内存采样脚本 |
| `docs/` | 架构说明、验收记录与截图 |

## 安全与说明

- Root 守护仅响应固定 RPC 方法，不提供任意 shell 执行接口；所有包名、用户 ID 与操作码均经过校验，子进程参数不经过 shell 拼接。
- Socket 位于应用私有目录（权限 `0600`），通过 `SO_PEERCRED` 校验调用方 UID；每 20 秒检查应用归属，卸载或 UID 变更后自动退出并清理。
- “停用并清理策略”仅撤销本应用管理的 Aurogon 规则、托管过的电池优化策略与按所有权记录的夜间豁免。
- 本项目不内置或替代 Google Play 服务，与小米官方无关联。

## 致谢

- [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix) — 原始方案与研究文档
- [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) — Miuix Compose UI 组件库

## 许可

[GPL 3.0](LICENSE)
