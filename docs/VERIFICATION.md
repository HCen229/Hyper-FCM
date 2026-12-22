# 真机验证记录

设备：Redmi K90 Ultra（`M332BF / warsaw`）  
系统：HyperOS `OS4.0.11.0.XHPCNXM`（Android 17 / API 37）  
Root：KernelSU `3.3.2`（内核 6.6.118）  
ABI：arm64-v8a，16 KB ELF 页对齐  
连接：无线 ADB（`adb-a46c76-z8O8xl`）

## 1. 旧版初始基线

原始文件见 `baseline/meminfo-old-*.txt` 与 `baseline/2026-12-22-initial.md`。采集时旧版主界面已退到后台，`:guard` 由 Shizuku 常驻。

| 进程 | dumpsys PSS | dumpsys SwapPss | dumpsys RSS | 线程 |
| --- | ---: | ---: | ---: | ---: |
| 旧版主进程 | 40,840 KiB | 25,967 KiB | 181,840 KiB | 49 |
| 旧版 `:guard` | 70,140 KiB | 52,920 KiB | 88,112 KiB | 20 |
| 合计 | 110,980 KiB（108.4 MiB） | 78,887 KiB（77.0 MiB） | 269,952 KiB（263.6 MiB） | 69 |

Shizuku server 自身为外部进程，不计入旧版自有占用。

## 2. 新版 0.5.0 最终 APK 的真机验证

### 2.1 纯净安装与 Root 首次启动

- 卸载旧测试构建并清理 `/data/adb/hyperos-fcm-fix`、`/data/local/tmp/hfc-*` 后安装 0.5.0（versionCode 3，应用 UID 10397）。
- KernelSU 对新 UID 尚未授权时，应用显示明确指引“KernelSU 默认不会弹出授权框，请在超级用户页手动开启”。未崩溃、未尝试绕过。
- 在 KernelSU 的 App Profile 中确认超级用户开关开启后点击“重新连接”，原生守护启动：`root 24712 PPID 1 libhfc_daemon.so`。
- 首次 Full 报告 `ok=true`；`MILLET_NO_RESTRICT_APP` 保留既有 4 个条目并补有 GMS；Greezer 的 `IM GMS disable` 与 `LM add` 均 `applied`；Aurogon 仅写入本应用 marker 的 Telegram 规则；自启动 AppOp 10053 可用。

### 2.2 应用策略与 Aurogon 所有权

- 在“应用”页搜索并启用 WhatsApp：配置写入 `com.whatsapp` 默认五项（Aurogon/解停/自启动管理开启，电池托管关闭）；`aurogon_enable` 增加本应用管理的 `com.whatsapp` 窄规则，既有其他 section 保留；AppOps 10008/10053 为 allow。
- 关闭 WhatsApp：本应用 managed section 被移除，其他 section 保留；由于电池未托管，未改写其电池策略。
- 关闭 Telegram：`RUN_IN_BACKGROUND`/`RUN_ANY_IN_BACKGROUND` 恢复 allow，deviceidle 白名单移除；自启动 AppOp 保持原值（符合设计）。
- 重新启用 Telegram：全部规则再次写入，Full 报告 `ok=true`。

### 2.3 电池策略切换

- 在应用详情玻璃 Sheet 内打开电池策略玻璃菜单，选择“无限制”：`doze_policy=unrestricted`，`dumpsys deviceidle whitelist` 出现 `org.telegram.messenger`。
- 切回“优化”：`doze_policy=default`，whitelist 条目移除。
- 第一版发现 Sheet 内打开的菜单位于 Sheet 之下；已改为在 Sheet 内部挂载独立 `OverlayController`，复测可见且可操作。

### 2.4 HyperOS 4 夜间保护

**GMS 原有，保留**：

- 基线 `com.miui.game.allowlist=com.google.android.gms_`。
- 开启夜间保护：记录 `nighttime_gms_preexisting=true`；使用 reload 信号改为 `com.google.android.gms`（成员不变）；日志确认依次写设置→thaw 广播→GCM 重连广播，均成功。
- 关闭：`nighttime_gms_preexisting=null`，`com.google.android.gms` 保留。

**GMS 原本不存在，清理**：

- 测试前由 ADB 设置 `com.example.game`（不含 GMS）。
- 开启：记录 `nighttime_gms_preexisting=false`，值变为 `com.example.game_com.google.android.gms`。
- 关闭：所有权清空，值恢复为 `com.example.game`，GMS 被移除、其他条目保留。
- 测试后恢复设备原值 `com.google.android.gms_`。

### 2.5 停用保护与清理

- 通过 GlassDialog 确认“停用并清理”：`enabled=false`，Aurogon 回到 `null`（本应用 managed section 已移除），Telegram 的托管电池策略回到优化；自启动未伪装成已撤销。
- 在首页重新开启后台守护：Full 重新建立 Aurogon 与全部策略，`ok=true`。

### 2.6 Shizuku 兼容模式

- 通过 Shizuku 管理器以 root 启动 `shizuku_server 13.6`，在应用内请求并允许 Shizuku 权限。
- 选择“仅 Shizuku”：Root daemon 退出（pidfile 删除），出现 `io.github.hcen229.hyperosfcmfix:shizuku` UserService 进程；同一 Rust 核心 JNI 启动成功，日志 `backend=shizuku`，配置经 `replace_config` 交接后 Full `ok=true`。
- 选择“自动”：Shizuku UserService 退出，Root 原生守护重启并接管配置；同一时刻只有一个活跃后端。
- Shizuku 模式进程仍为 ART/app_process，实测 RSS 约 153 MiB，不适用 Root 原生守护的 2 MiB 级指标。未在无 Root、Shizuku 以 ADB shell 启动的设备上重复测试。

### 2.7 普通系统通知

- 授予 POST_NOTIFICATIONS 后，测试通知进入 HyperOS 通知栏，截图见 `docs/screenshots/hyperos-notification.png`：原生卡片、应用图标、标题、正文、时间，无自定义 RemoteViews 或岛参数。
- 将应用切到后台，用与 daemon 相同的显式 `am broadcast --receiver-foreground` + 私密 token 触发 `NotificationReceiver`；通知栏和 UI dump 均出现“后台保护告警测试”，进程为后台状态。
- 说明：仅验证本机 HyperOS 4.0 对显式高优先级广播唤醒后本地通知的表现，不代表所有 HyperOS 版本都放行后台本地通知。

### 2.8 卸载自停

- 在 0.4.1 测试构建上执行 `adb uninstall io.github.hcen229.hyperosfcmfix`；卸载前 root daemon PID 31469 仍在运行。
- 等待 24 秒后复查：应用与 `libhfc_daemon.so` 进程均不存在，`daemon.pid`/socket 已清理，`/data/adb/hyperos-fcm-fix/config.json` 保留（供重装读取；重新安装为同包名但新 UID 时新进程会校验 UID）。

### 2.9 内存采样（0.5.0）

强制停止壳进程后等待后台轮询并采样：

| 指标 | 值 |
| --- | ---: |
| 进程 | `root 24712 PPID 1 libhfc_daemon.so` |
| VmRSS | 2,476 KiB |
| VmHWM | 2,476 KiB |
| VmSwap | 0 KiB |
| smaps_rollup Pss | 2,160 KiB |
| Anonymous | 1,712 KiB |
| 线程 | 2 |
| dumpsys TOTAL PSS | 2,096 KiB |
| UI 进程 | 已强制停止，不存在 |

相比旧版自有进程：PSS 从 108.4 MiB 降至 2.11 MiB（约 **-98.1%**），RSS 从 263.6 MiB 降至 2.42 MiB（约 **-99.1%**）。

连续采样：`baseline/memory-final-0.5.0-3min.csv` 共 19 个样本（每 10 秒，跨至少 6 个 30 秒轮询周期，强制停止 UI 后采集），PSS 恒为 **2,160 KiB**、RSS 恒为 **2,476 KiB**、HWM 2,476 KiB、线程 2、Swap 0，无随时间增长的迹象。24 小时长期采样脚本为 `scripts/mem-sample.ps1`，本次交付前未完整运行 24 小时。

## 3. 构建验证

- `cargo test -p hfc-core`：21 项通过。
- `:app:testDebugUnitTest`：GitHub 版本比较测试通过。
- `:app:assembleDebug`：成功（0.5.0 / versionCode 3）。
- GitHub 仓库已创建：`https://github.com/HCen229/Hyper-FCM`；CI/Release 工作流已加入源码目录，首个 tag/Release 由维护者推送后触发。

## 4. 已知限制

- 仅构建 `arm64-v8a`。
- `minSdk=33`：Miuix blur/glass 依赖要求 Android 13+。
- 当前只在 HyperOS 4.0 / Redmi K90 Ultra / KernelSU 上做了完整端到端测试；未覆盖其他 HyperOS 版本、Magisk/APatch 或非 Root 的 Shizuku shell 模式。
- 未完整执行 24 小时持续采样与重启（`adb reboot` 会断开当前无线调试，需重新配对）。
- GitHub Release 自动构建暂使用 debug 签名，正式发布应换用维护者发布密钥。
