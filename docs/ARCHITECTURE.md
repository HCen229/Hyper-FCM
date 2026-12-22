# 架构说明

## 1. 进程与模块

```text
Miuix Compose Activity（应用 UID）
  ├─ BackendController（自动 / Root / Shizuku，同一时刻单活）
  │    ├─ Root：su → 原生 libhfc_daemon.so
  │    │        └─ Unix socket RPC（文件路径 + SO_PEERCRED）
  │    └─ Shizuku：AIDL → UserService + JNI → 同一 hfc-core 引擎
  ├─ InstalledApps：PackageManager 查询 FCM 接收器
  ├─ SystemNotifier / NotificationReceiver
  └─ UpdateChecker → GitHub Releases API
```

- **壳进程不做特权操作，也不承担后台调度**。关闭界面、强制停止壳进程不会停止 Root daemon。
- **hfc-core** 同时编译为静态库（被 bin / cdylib 使用）：  
  - `domain.rs`：纯函数、状态机、命令计划、列表/规则/输出解析；  
  - `config.rs`：配置模型、校验、编码、旧字段解码测试；  
  - `platform.rs`：固定参数的 `/system/bin/cmd`、`/system/bin/dumpsys` 调用与通知广播；  
  - `engine.rs`：调度、对账、清理、持久化、RPC 处理；  
  - `ipc.rs`：RPC 数据结构。
- **hfc-daemon**：检查 euid=0，绑定应用私有目录 socket、chown/chmod、写 pidfile、守护化脱离 su 进程树、接收连接、卸载自停。
- **hfc-jni**：`ShizukuPrivilegedService` 的 JNI 入口，`nativeStart/nativeRequest/nativeStop`。策略与状态均不在 Kotlin 中重复实现。

## 2. 数据与持久化

Root 状态目录：`/data/adb/hyperos-fcm-fix`（0700）

| 文件 | 说明 |
| --- | --- |
| `config.json` | 权威配置；原子写 + `.bak` 回退 |
| `daemon.pid` | Root daemon PID |
| `logs/daemon.log` | 有界轮转日志（1 MiB × 2） |
| `runtime/` | 运行目录 |

Shizuku 状态目录：`/data/local/tmp/hfc-shizuku-<uid>/state`，同一配置格式；JNI 模式不监听 Unix socket。

配置字段：

- `enabled`：总开关；关闭时停止调度并执行清理。
- `interval_minutes`：完整策略周期；`0` 关闭，其他值最小 15。
- `poll_interval_secs`：FCM 状态轮询，仅允许 30/60/120。
- `fcm_reconnect_enabled`：FCM 连接保护。
- `nighttime_protection_enabled` / `nighttime_gms_preexisting`：夜间保护与所有权记录；后者只由当前后端维护，允许在切换到尚无记录的新后端时随配置交接。
- `apps`：包名 → 每应用策略；默认 Telegram 启用，其余发现的应用默认不启用。
- `android_users`：持久化用户选择；空列表代表 Android 默认 `[0, 999]`，实际可用用户由 `cmd package list users` 发现。
- `notifications_enabled`：普通系统通知开关，默认关闭。

## 3. 调度与对账

单个 `hfc-scheduler` 线程 + 互斥的操作锁；状态 Condvar 唤醒。

| 任务 | 触发 | 行为 |
| --- | --- | --- |
| Full | 启动、配置替换、手动 Apply、配置周期 | Greezer、MILLET、夜间保护、Aurogon、每应用 AppOps/DeviceIdle、自动解除停止、按需的连接检查 |
| Recovery | 每 15 分钟 | Greezer、MILLET、夜间保护、Aurogon、自动解除停止、强制 GCM 重连 |
| Poll | 30/60/120 秒 | MILLET、夜间维护/清理、可选的 FCM socket 探测与重连 |

不持有唤醒锁；设备休眠时线程暂停，恢复后按 wall clock 的到期时间补做。所有策略操作串行化，避免同一后端内部竞争。

### 3.1 关键状态机

- **MILLET**：读取 → 包含 GMS 则仅报告 → 否则保留现有条目并追加 GMS → 写后由下一轮/报告确认。
- **Aurogon**：只过滤包含本应用 marker 的 managed section；保留云端 disabled flag、其他管理者的 section 与其他包动作。写入前复读，写入后校验收敛。
- **夜间保护**：首次启用读取并记录 GMS 是否原本存在；启动/重新启用时使用改变尾随下划线的 reload 信号（同值 PUT 不触发 Settings observer）；修复后先 thaw 再重连；失败保留 pending 状态在下一次重试；关闭时仅在所有权为“原本不存在”时移除 GMS，写空值而非删除键，保留其他条目。
- **FCM 重连**：`cmd package list packages --user 0 -U com.google.android.gms` 解析 UID，扫描 `/proc/net/tcp{,6}` 的 ESTABLISHED 且远端端口 5228–5230；无匹配或 proc 不可读时请求 GCM 重连。
- **每应用策略**：仅对已启用且安装在目标用户上的包执行；AppOps 10008/10053 与 RUN_*，随后按用户检查安装再执行 `deviceidle whitelist +/-`。关闭托管时仅对之前托管过电池优化的应用恢复默认策略，自启动状态保留。

### 3.2 特权执行路径

`AndroidExecutor` 通过 `std::process::Command` 直接传参数数组，不经过 shell 拼接。子进程 stdout/stderr 重定向到 `/data/local/tmp/hfc-capture-<euid>/` 下的短命文件，而不是 `/data/adb`：`cmd settings/appops/package` 会让 system_server 接续写这些文件描述符，`/data/adb` 的 SELinux 标签导致 `FAILED_TRANSACTION`；`/data/local/tmp` 是实测可用的 capture 位置。命令结束后读取有界输出并立即删除临时文件。

每次命令有超时与输出上限；超时会 kill 并回收子进程。`am broadcast` 仅用于夜间解冻/重连和通知事件，参数全部由引擎生成。

## 4. IPC 协议

Root Unix socket，换行分隔 JSON，每行一请求/响应：

```json
{"id": 12, "method": "replace_config", "params": {"config": {}, "expected_generation": 3, "apply": true}}
{"id": 12, "ok": true, "result": {"protocol": 1, "generation": 4, "...": "Status"}}
```

方法：`ping`、`get_status`、`replace_config`、`apply_now`、`list_users`、`get_logs`、`set_event_token`、`shutdown`。

- 不提供 `run_shell` 或任意文件/命令接口。
- `replace_config` 使用 `expected_generation` 乐观并发；冲突返回 `generation_conflict`。
- 单连接读超时 30 s、写超时 90 s；单请求上限 1 MiB，响应上限 2 MiB；输出/报告/日志均有截断。
- socket `0600`，归属启动时传入的应用 UID；accept 后用 `SO_PEERCRED` 二次校验。

## 5. 普通系统通知链路

```text
Engine 发现健康状态切换
  → AndroidExecutor 执行 am broadcast（显式组件、receiver-foreground、随机 token）
  → 壳进程 NotificationReceiver（导出，仅校验 token 后处理）
  → SystemNotifier.post()
       NotificationChannel("hfc_protection_events", IMPORTANCE_DEFAULT)
       Notification.Builder(context, channel)
         .setSmallIcon / title / text / BigTextStyle / contentIntent
       NotificationManager.notify()
  → HyperOS SystemUI 绘制
```

应用 UID 才能调用 `NotificationManager`；Root/Shizuku daemon 不冒充应用 UID。系统通知仅在应用健康状态由正常转失败，或由失败转正常时发送一次，按健康状态去重；不因每次轮询都提醒。

## 6. 双后端交接

1. UI 读取当前配置作为快照。
2. 调用旧后端 `shutdown(cleanup=false)`，停止旧调度器/进程，不撤销已生效策略。
3. 启动新后端并握手。
4. 将快照用 `replace_config` 提交给新后端；新后端首次 Full 对账接管所有受管状态。若新后端原本没有夜间所有权记录，接受快照中的记录。
5. UI 只展示新后端返回的 `Status`；中途失败显示真实“未连接”，不会出现两个后端都报成功的状态。

## 7. 测试位置

- Rust：`cd core && cargo test -p hfc-core`（纯域/配置/状态机 21 项）。
- Kotlin：`./gradlew :app:testDebugUnitTest`（GitHub 更新版本比较）。
- 真机记录：`docs/VERIFICATION.md` 与 `baseline/`。
