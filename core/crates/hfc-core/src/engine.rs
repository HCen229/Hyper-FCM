use crate::config::Config;
use crate::domain::{
    activity_command, append_gms, aurogon_rules_effective, component_query_matches_package,
    doze_whitelist_command, game_contains_gms, merge_aurogon, package_uid,
    parse_gcm_service_connected, parse_millet, parse_package_list, parse_pm_list_users,
    policy_commands, probe_fcm_socket, selected_stopped_packages, serialize_millet,
    settings_command, AppPolicy, GameAllowlistProtection, NightIo, NightResult, SocketProbeResult,
    SystemServiceCommand, AUROGON_SETTING, GAME_ALLOWLIST_SETTING, GCM_RECONNECT_ACTION,
    GMS_PACKAGE, MILLET_SETTING, MIPUSH_REFRESH_ALLOWLIST_ACTION, RECOVERY_INTERVAL_MINUTES,
};
use crate::ipc::{
    ApiError, GetLogsParams, LogEntry, ReplaceConfigParams, Request, Response, SetNotifyTokenParams,
    ShutdownParams, Status, PROTOCOL_VERSION,
};
use crate::platform::{AndroidExecutor, BackendKind, CmdResult, SystemExecutor};
use serde_json::json;
use std::collections::{BTreeMap, BTreeSet, VecDeque};
use std::fs::{self, File, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicI8, Ordering};
use std::sync::{Arc, Condvar, Mutex, Weak};
use std::thread::JoinHandle;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

pub const MANAGER_PACKAGE: &str = "io.github.hcen229.hyperosfcmfix";
const CONFIG_FILE: &str = "config.json";
const BACKUP_CONFIG_FILE: &str = "config.json.bak";
const KNOWN_PACKAGES_FILE: &str = "known_user_packages.txt";
const MAX_LOG_ENTRIES: usize = 800;
const MAX_LOG_FILE_BYTES: u64 = 1_048_576;
const MAX_REPORT_CHARS: usize = 12_000;
const MAX_COMMAND_OUTPUT: usize = 64_000;
const MAX_PACKAGE_LIST_OUTPUT: usize = 512_000;
const MAX_POLICY_COMMANDS: usize = 4_096;

pub fn now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_millis() as i64)
        .unwrap_or(0)
}

pub struct EngineOptions {
    pub backend: BackendKind,
    pub state_dir: PathBuf,
    pub runtime_dir: PathBuf,
    pub package_name: String,
    pub notify_token: String,
    pub version: Option<String>,
}

impl EngineOptions {
    pub fn version(&self) -> String {
        self.version
            .clone()
            .unwrap_or_else(|| env!("CARGO_PKG_VERSION").to_owned())
    }
}

struct LogStore {
    log_dir: PathBuf,
    entries: VecDeque<LogEntry>,
    file: Option<File>,
    count: u64,
}

impl LogStore {
    fn new(state_dir: &Path) -> Self {
        let log_dir = state_dir.join("logs");
        let _ = fs::create_dir_all(&log_dir);
        let mut store = Self {
            log_dir,
            entries: VecDeque::with_capacity(128),
            file: None,
            count: 0,
        };
        store.open_log();
        store
    }

    fn open_log(&mut self) {
        let path = self.log_dir.join("daemon.log");
        if fs::metadata(&path)
            .map(|meta| meta.len() >= MAX_LOG_FILE_BYTES)
            .unwrap_or(false)
        {
            let rotated = self.log_dir.join("daemon.log.1");
            let _ = fs::remove_file(&rotated);
            let _ = fs::rename(&path, &rotated);
        }
        self.file = OpenOptions::new().create(true).append(true).open(path).ok();
    }

    fn push(&mut self, level: &str, tag: &str, message: &str) {
        let mut message: String = message.chars().take(8_000).collect();
        if message.is_empty() {
            message = "(empty)".to_owned();
        }
        let entry = LogEntry {
            ts_ms: now_ms(),
            level: level.to_owned(),
            tag: tag.to_owned(),
            message,
        };
        if let Some(file) = self.file.as_mut() {
            let flat = entry.message.replace('\n', " | ");
            let line = format!(
                "{} {}/{}: {}\n",
                entry.ts_ms, entry.level, entry.tag, flat
            );
            if file.write_all(line.as_bytes()).is_err() {
                self.file = None;
            }
        }
        self.entries.push_back(entry);
        self.count = self.count.saturating_add(1);
        while self.entries.len() > MAX_LOG_ENTRIES {
            self.entries.pop_front();
        }
        if self.file.is_none() {
            self.open_log();
        }
    }

    fn tail(&self, limit: usize) -> Vec<LogEntry> {
        let take = limit.min(MAX_LOG_ENTRIES);
        let skip = self.entries.len().saturating_sub(take);
        self.entries.iter().skip(skip).cloned().collect()
    }
}

struct EngineState {
    config: Config,
    generation: u64,
    last_run_ms: Option<i64>,
    last_run_trigger: String,
    last_ok: Option<bool>,
    last_report: String,
    last_error: Option<String>,
    next_poll_ms: Option<i64>,
    next_recovery_ms: Option<i64>,
    next_enforcement_ms: Option<i64>,
    startup_full_pending: bool,
    gms_present: Option<bool>,
    fcm_connected: Option<bool>,
    aurogon_effective: Option<bool>,
    nighttime_present: Option<bool>,
    last_health: Option<bool>,
    had_run: bool,
    notification_delivery: String,
    night: GameAllowlistProtection,
}

#[derive(Default)]
struct Report {
    lines: Vec<String>,
    failed: bool,
    warnings: usize,
}

impl Report {
    fn new(header: impl Into<String>) -> Self {
        Self {
            lines: vec![header.into()],
            failed: false,
            warnings: 0,
        }
    }

    fn line(&mut self, line: impl Into<String>) {
        self.lines.push(line.into());
    }

    fn fail(&mut self, line: impl Into<String>) {
        self.failed = true;
        self.lines.push(line.into());
    }

    fn warn(&mut self, line: impl Into<String>) {
        self.warnings += 1;
        self.lines.push(line.into());
    }

    fn finish(self) -> String {
        let mut text = self.lines.join("\n");
        if text.chars().count() > MAX_REPORT_CHARS {
            text = text.chars().take(MAX_REPORT_CHARS).collect::<String>();
            text.push_str("\n[report truncated]");
        }
        text
    }
}

#[derive(Default)]
struct OperationOutcome {
    ok: bool,
    report: String,
    gms_present: Option<bool>,
    fcm_connected: Option<bool>,
    aurogon_effective: Option<bool>,
    nighttime_present: Option<bool>,
}

struct BusyGuard<'a>(&'a AtomicBool);
impl Drop for BusyGuard<'_> {
    fn drop(&mut self) {
        self.0.store(false, Ordering::SeqCst);
    }
}

pub struct Engine {
    options: EngineOptions,
    executor: Arc<dyn SystemExecutor>,
    state: Mutex<EngineState>,
    wake: Condvar,
    stop: AtomicBool,
    busy: AtomicBool,
    op_lock: Mutex<()>,
    logs: Mutex<LogStore>,
    cached_gms_uid: Mutex<Option<i32>>,
    last_notify_token: Mutex<String>,
    known_user_packages: Mutex<Option<BTreeSet<String>>>,
    last_packages_stamp: Mutex<Option<(u64, u64)>>,
    autostart_switch_available: AtomicI8,
    started: Instant,
    scheduler: Mutex<Option<JoinHandle<()>>>,
    package_watcher: Mutex<Option<JoinHandle<()>>>,
}

impl Engine {
    pub fn start(options: EngineOptions) -> Result<Arc<Self>, String> {
        prepare_private_dir(&options.state_dir)?;
        prepare_private_dir(&options.runtime_dir)?;
        let executor = AndroidExecutor::new(
            options.backend,
            options.runtime_dir.clone(),
            options.package_name.clone(),
            options.notify_token.clone(),
        )?;
        Self::start_with_executor(options, executor)
    }

    pub fn start_with_executor(
        options: EngineOptions,
        executor: Arc<dyn SystemExecutor>,
    ) -> Result<Arc<Self>, String> {
        prepare_private_dir(&options.state_dir)?;
        prepare_private_dir(&options.runtime_dir)?;
        let (config, loaded_existing) = load_config(&options.state_dir)?;
        if !loaded_existing {
            persist_config(&options.state_dir, &config)?;
        }
        let now = now_ms();
        let enabled = config.enabled;
        let interval = config.interval_minutes;
        let state = EngineState {
            next_poll_ms: enabled.then_some(now + config.poll_interval_secs as i64 * 1000),
            next_recovery_ms: enabled
                .then_some(now + RECOVERY_INTERVAL_MINUTES as i64 * 60_000),
            next_enforcement_ms: if enabled && interval > 0 {
                Some(now + interval as i64 * 60_000)
            } else {
                None
            },
            startup_full_pending: enabled,
            notification_delivery: if config.notifications_enabled {
                "system_managed".to_owned()
            } else {
                "off".to_owned()
            },
            config,
            generation: 0,
            last_run_ms: None,
            last_run_trigger: String::new(),
            last_ok: None,
            last_report: String::new(),
            last_error: None,
            gms_present: None,
            fcm_connected: None,
            aurogon_effective: None,
            nighttime_present: None,
            last_health: None,
            had_run: false,
            night: GameAllowlistProtection::new(),
        };
        let logs = LogStore::new(&options.state_dir);
        let initial_notify_token = options.notify_token.clone();
        let initial_known_packages = load_known_packages(&options.state_dir);
        let engine = Arc::new(Self {
            options,
            executor,
            state: Mutex::new(state),
            wake: Condvar::new(),
            stop: AtomicBool::new(false),
            busy: AtomicBool::new(false),
            op_lock: Mutex::new(()),
            logs: Mutex::new(logs),
            cached_gms_uid: Mutex::new(None),
            last_notify_token: Mutex::new(initial_notify_token),
            known_user_packages: Mutex::new(initial_known_packages),
            last_packages_stamp: Mutex::new(None),
            autostart_switch_available: AtomicI8::new(-1),
            started: Instant::now(),
            scheduler: Mutex::new(None),
            package_watcher: Mutex::new(None),
        });
        engine.log(
            "I",
            "Engine",
            &format!(
                "started backend={} version={} config_enabled={}",
                engine.options.backend.as_str(),
                engine.options.version(),
                engine.config_enabled()
            ),
        );
        let weak = Arc::downgrade(&engine);
        let handle = std::thread::Builder::new()
            .name("hfc-scheduler".to_owned())
            .spawn(move || scheduler_loop(weak))
            .map_err(|error| format!("spawn scheduler: {error}"))?;
        *engine.scheduler.lock().unwrap() = Some(handle);
        #[cfg(any(target_os = "android", target_os = "linux"))]
        if engine.options.backend == BackendKind::Root {
            let weak_watch = Arc::downgrade(&engine);
            if let Ok(watch_handle) = std::thread::Builder::new()
                .name("hfc-pkg-watch".to_owned())
                .spawn(move || package_watcher_loop(weak_watch))
            {
                *engine.package_watcher.lock().unwrap() = Some(watch_handle);
            }
        }
        Ok(engine)
    }

    pub fn backend(&self) -> BackendKind {
        self.options.backend
    }

    pub fn is_stopped(&self) -> bool {
        self.stop.load(Ordering::SeqCst)
    }

    pub fn version(&self) -> String {
        self.options.version()
    }

    pub fn package_name(&self) -> &str {
        &self.options.package_name
    }

    pub fn state_dir(&self) -> &Path {
        &self.options.state_dir
    }

    fn config_enabled(&self) -> bool {
        self.state
            .lock()
            .map(|state| state.config.enabled)
            .unwrap_or(false)
    }

    fn log(&self, level: &str, tag: &str, message: &str) {
        if let Ok(mut logs) = self.logs.lock() {
            logs.push(level, tag, message);
        }
    }

    fn log_result(&self, level: &str, tag: &str, label: &str, result: &CmdResult) {
        self.log(
            level,
            tag,
            &format!("{label}: ok={} {}", result.ok(), result.summary()),
        );
    }

    pub fn status(&self) -> Status {
        let state = self.state.lock().unwrap();
        let log_count = self.logs.lock().map(|logs| logs.count as usize).unwrap_or(0);
        Status {
            protocol: PROTOCOL_VERSION,
            version: self.options.version(),
            backend: self.options.backend.as_str().to_owned(),
            package_name: self.options.package_name.clone(),
            running: state.config.enabled && !self.stop.load(Ordering::SeqCst),
            busy: self.busy.load(Ordering::SeqCst),
            generation: state.generation,
            config: state.config.clone(),
            last_run_ms: state.last_run_ms,
            last_run_trigger: state.last_run_trigger.clone(),
            last_ok: state.last_ok,
            last_report: state.last_report.clone(),
            last_error: state.last_error.clone(),
            next_poll_ms: state.next_poll_ms,
            next_recovery_ms: state.next_recovery_ms,
            next_enforcement_ms: state.next_enforcement_ms,
            gms_present: state.gms_present,
            fcm_connected: state.fcm_connected,
            aurogon_effective: state.aurogon_effective,
            nighttime_present: state.nighttime_present,
            notification_delivery: state.notification_delivery.clone(),
            log_count,
            uptime_seconds: self.started.elapsed().as_secs(),
        }
    }

    pub fn logs(&self, limit: usize) -> Vec<LogEntry> {
        self.logs
            .lock()
            .map(|logs| logs.tail(limit.clamp(1, 2_000)))
            .unwrap_or_default()
    }

    fn persist_locked(&self, state: &EngineState) -> Result<(), String> {
        persist_config(&self.options.state_dir, &state.config)
    }

    pub fn replace_config(
        &self,
        incoming: Config,
        expected_generation: Option<u64>,
        apply: bool,
    ) -> Result<Status, ApiError> {
        let incoming = incoming
            .normalized()
            .map_err(|message| ApiError::new("invalid_config", message))?;
        let _op = self.op_lock.lock().unwrap();
        let mut state = self.state.lock().unwrap();
        if let Some(expected) = expected_generation {
            if expected != state.generation {
                return Err(ApiError::new(
                    "generation_conflict",
                    format!(
                        "Config generation changed: expected {expected}, actual {}",
                        state.generation
                    ),
                ));
            }
        }
        let old = state.config.clone();
        let mut next = incoming;
        // The active backend owns the preexisting-membership record. Accept it
        // only during a handoff to a backend that has no record yet; afterwards
        // stale echoes cannot overwrite the daemon's own bookkeeping.
        if old.nighttime_gms_preexisting.is_some() {
            next.nighttime_gms_preexisting = old.nighttime_gms_preexisting;
        }
        if next.enabled && !old.enabled {
            state.last_health = None;
            state.had_run = false;
        }
        state.generation = state.generation.saturating_add(1);
        state.config = next.clone();
        state.last_error = None;
        if !next.enabled {
            state.next_poll_ms = None;
            state.next_recovery_ms = None;
            state.next_enforcement_ms = None;
            state.startup_full_pending = false;
        }
        state.notification_delivery = if next.notifications_enabled {
            "system_managed".to_owned()
        } else {
            "off".to_owned()
        };
        self.persist_locked(&state)
            .map_err(|error| ApiError::new("persist_failed", error))?;
        let generation = state.generation;
        drop(state);
        self.log(
            "I",
            "Config",
            &format!(
                "replace generation={} enabled={} apps={} users={:?} poll={}s interval={}m reconnect={} nighttime={} notify={} apply={}",
                generation,
                next.enabled,
                next.apps.len(),
                next.enabled_user_ids(),
                next.poll_interval_secs,
                next.interval_minutes,
                next.fcm_reconnect_enabled,
                next.nighttime_protection_enabled,
                next.notifications_enabled,
                apply
            ),
        );
        let cleanup = if old.enabled || next.enabled {
            let cleanup = self.cleanup_transition(&old, &next);
            if cleanup.failed {
                let text = cleanup.lines.join("\n");
                self.log("E", "Cleanup", &text);
            }
            cleanup
        } else {
            Report::new("Cleanup: protection already disabled")
        };
        if !next.enabled {
            let report = cleanup.finish();
            let ok = !report.contains("FAILED");
            self.record_outcome("config:disable", ok, report, false);
        } else if apply {
            self.run_full_with_prefix("config", &next, cleanup);
        } else {
            let mut state = self.state.lock().unwrap();
            let now = now_ms();
            state.next_poll_ms = Some(now + next.poll_interval_secs as i64 * 1000);
            state.next_recovery_ms = Some(now + RECOVERY_INTERVAL_MINUTES as i64 * 60_000);
            state.next_enforcement_ms = if next.interval_minutes > 0 {
                Some(now + next.interval_minutes as i64 * 60_000)
            } else {
                None
            };
            state.startup_full_pending = false;
        }
        self.wake.notify_all();
        Ok(self.status())
    }

    pub fn apply_now(&self) -> Status {
        let _op = self.op_lock.lock().unwrap();
        let config = self.state.lock().unwrap().config.clone();
        if !config.enabled {
            self.log("W", "Apply", "apply requested while protection is disabled");
            return self.status();
        }
        let busy = BusyGuard(&self.busy);
        self.busy.store(true, Ordering::SeqCst);
        let outcome = self.run_full_locked("manual:apply", &config, Report::new("Apply now"));
        drop(busy);
        self.finish_action(Action::Full, "manual:apply", &config, outcome);
        self.wake.notify_all();
        self.status()
    }

    pub fn reconnect_fcm_now(&self) -> Status {
        let _op = self.op_lock.lock().unwrap();
        let busy = BusyGuard(&self.busy);
        self.busy.store(true, Ordering::SeqCst);
        let mut report = Report::new("Manual FCM reconnect");
        let sent = self.force_fcm_reconnect("Reconnect", &mut report);
        let connected = self.probe_fcm_connected();
        if let Some(is_connected) = connected {
            report.line(if is_connected {
                "FCM socket: established"
            } else {
                "FCM socket: reconnecting"
            });
        }
        {
            let mut state = self.state.lock().unwrap();
            if connected.is_some() {
                state.fcm_connected = connected;
            }
        }
        drop(busy);
        self.record_outcome("manual:reconnect", sent && !report.failed, report.finish(), false);
        self.status()
    }

    pub fn shutdown(&self, cleanup: bool) {
        if cleanup {
            let _op = self.op_lock.lock().unwrap();
            let mut config = self.state.lock().unwrap().config.clone();
            if config.enabled {
                config.enabled = false;
                let old = self.state.lock().unwrap().config.clone();
                let cleanup_report = self.cleanup_transition(&old, &config);
                {
                    let mut state = self.state.lock().unwrap();
                    state.config.enabled = false;
                    state.generation = state.generation.saturating_add(1);
                    state.next_poll_ms = None;
                    state.next_recovery_ms = None;
                    state.next_enforcement_ms = None;
                    state.startup_full_pending = false;
                    let _ = self.persist_locked(&state);
                }
                let report = cleanup_report.finish();
                let ok = !report.contains("FAILED");
                self.record_outcome("shutdown:cleanup", ok, report, false);
            }
        }
        self.log("I", "Engine", "shutdown requested");
        self.stop.store(true, Ordering::SeqCst);
        self.wake.notify_all();
    }

    pub fn wait_for_scheduler(&self, timeout: Duration) -> bool {
        let deadline = Instant::now() + timeout;
        if let Some(watcher) = self.package_watcher.lock().unwrap().take() {
            while !watcher.is_finished() && Instant::now() < deadline {
                std::thread::sleep(Duration::from_millis(10));
            }
            if watcher.is_finished() {
                let _ = watcher.join();
            } else {
                *self.package_watcher.lock().unwrap() = Some(watcher);
            }
        }
        let handle = self.scheduler.lock().unwrap().take();
        if let Some(handle) = handle {
            while !handle.is_finished() && Instant::now() < deadline {
                std::thread::sleep(Duration::from_millis(10));
            }
            if handle.is_finished() {
                let _ = handle.join();
                return true;
            }
            *self.scheduler.lock().unwrap() = Some(handle);
        }
        false
    }

    pub fn handle_request_json(&self, input: &str) -> String {
        let request: Request = match serde_json::from_str(input) {
            Ok(request) => request,
            Err(error) => {
                return serde_json::to_string(&Response::err(
                    0,
                    "invalid_json",
                    error.to_string(),
                ))
                .unwrap_or_else(|_| "{\"ok\":false}".to_owned());
            }
        };
        let response = self.handle_request(request);
        serde_json::to_string(&response).unwrap_or_else(|error| {
            serde_json::to_string(&Response::err(0, "serialize_failed", error.to_string()))
                .unwrap_or_else(|_| "{\"ok\":false}".to_owned())
        })
    }

    pub fn handle_request(&self, request: Request) -> Response {
        let id = request.id;
        match request.method.as_str() {
            "ping" => Response::ok(
                id,
                json!({
                    "version": self.options.version(),
                    "protocol": PROTOCOL_VERSION,
                    "backend": self.options.backend.as_str(),
                    "now_ms": now_ms(),
                }),
            ),
            "get_status" => Response::ok(id, self.status()),
            "get_logs" => {
                let params: GetLogsParams = match serde_json::from_value(request.params) {
                    Ok(params) => params,
                    Err(error) => return Response::err(id, "invalid_params", error.to_string()),
                };
                Response::ok(
                    id,
                    json!({
                        "items": self.logs(params.limit),
                        "log_count": self.status().log_count,
                    }),
                )
            }
            "replace_config" => {
                let params: ReplaceConfigParams = match serde_json::from_value(request.params) {
                    Ok(params) => params,
                    Err(error) => return Response::err(id, "invalid_params", error.to_string()),
                };
                match self.replace_config(params.config, params.expected_generation, params.apply) {
                    Ok(status) => Response::ok(id, status),
                    Err(error) => Response {
                        id,
                        ok: false,
                        result: None,
                        error: Some(error),
                    },
                }
            }
            "apply_now" => Response::ok(id, self.apply_now()),
            "reconnect_fcm" => Response::ok(id, self.reconnect_fcm_now()),
            "list_users" => match self.list_users() {
                Ok(users) => Response::ok(id, json!({ "users": users })),
                Err(error) => Response {
                    id,
                    ok: false,
                    result: None,
                    error: Some(error),
                },
            },
            "set_event_token" => {
                let params: SetNotifyTokenParams = match serde_json::from_value(request.params) {
                    Ok(params) => params,
                    Err(error) => return Response::err(id, "invalid_params", error.to_string()),
                };
                if params.token.len() > 256
                    || !params
                        .token
                        .bytes()
                        .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_'))
                {
                    return Response::err(id, "invalid_params", "invalid notification token");
                }
                self.executor.set_event_token(&params.token);
                let mut last_token = self.last_notify_token.lock().unwrap();
                if *last_token != params.token {
                    *last_token = params.token;
                    drop(last_token);
                    self.log("I", "Notify", "event token updated");
                }
                Response::ok(id, json!({ "updated": true }))
            }
            "shutdown" => {
                let params: ShutdownParams = serde_json::from_value(request.params).unwrap_or_default();
                self.shutdown(params.cleanup);
                Response::ok(id, json!({ "stopping": true, "cleanup": params.cleanup }))
            }
            _ => Response::err(
                id,
                "method_not_found",
                format!("Unknown RPC method: {}", request.method),
            ),
        }
    }

    pub fn list_users(&self) -> Result<Vec<crate::domain::AndroidUserSelection>, ApiError> {
        let result = self.executor.cmd(
            "package",
            &["list".to_owned(), "users".to_owned()],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if !result.ok() {
            return Err(ApiError::new(
                "system_operation_failed",
                format!("list users failed: {}", result.summary()),
            ));
        }
        Ok(parse_pm_list_users(&result.output))
    }

    fn run_full_with_prefix(&self, trigger: &str, config: &Config, cleanup: Report) {
        let busy = BusyGuard(&self.busy);
        self.busy.store(true, Ordering::SeqCst);
        let outcome = self.run_full_locked(trigger, config, cleanup);
        drop(busy);
        self.finish_action(Action::Full, trigger, config, outcome);
    }

    fn finish_action(&self, action: Action, trigger: &str, config: &Config, outcome: OperationOutcome) {
        let now = now_ms();
        let ok = outcome.ok;
        {
            let mut state = self.state.lock().unwrap();
            state.last_run_ms = Some(now);
            state.last_run_trigger = trigger.to_owned();
            state.last_ok = Some(ok);
            state.last_report = truncate_chars(&outcome.report, MAX_REPORT_CHARS);
            state.last_error = if ok {
                None
            } else {
                Some("One or more protection operations failed".to_owned())
            };
            if let Some(value) = outcome.gms_present {
                state.gms_present = Some(value);
            }
            if let Some(value) = outcome.fcm_connected {
                state.fcm_connected = Some(value);
            }
            if let Some(value) = outcome.aurogon_effective {
                state.aurogon_effective = Some(value);
            }
            if let Some(value) = outcome.nighttime_present {
                state.nighttime_present = Some(value);
            }
            if config.enabled {
                match action {
                    Action::Full => {
                        state.next_poll_ms = Some(now + config.poll_interval_secs as i64 * 1000);
                        state.next_recovery_ms =
                            Some(now + RECOVERY_INTERVAL_MINUTES as i64 * 60_000);
                        state.next_enforcement_ms = if config.interval_minutes > 0 {
                            Some(now + config.interval_minutes as i64 * 60_000)
                        } else {
                            None
                        };
                        state.startup_full_pending = false;
                    }
                    Action::Recovery => {
                        state.next_recovery_ms =
                            Some(now + RECOVERY_INTERVAL_MINUTES as i64 * 60_000);
                        state.next_poll_ms = Some(now + config.poll_interval_secs as i64 * 1000);
                    }
                    Action::Poll => {
                        state.next_poll_ms = Some(now + config.poll_interval_secs as i64 * 1000);
                    }
                }
            }
        }
        self.record_outcome(trigger, ok, outcome.report, config.enabled);
    }

    fn record_outcome(
        &self,
        trigger: &str,
        ok: bool,
        report: String,
        allow_notification: bool,
    ) {
        let now = now_ms();
        let (previous, notify, notifications_enabled, summary) = {
            let mut state = self.state.lock().unwrap();
            state.last_run_ms = Some(now);
            state.last_run_trigger = trigger.to_owned();
            state.last_ok = Some(ok);
            state.last_report = truncate_chars(&report, MAX_REPORT_CHARS);
            state.last_error = if ok {
                None
            } else {
                Some("One or more protection operations failed".to_owned())
            };
            let previous = state.last_health;
            state.last_health = Some(ok);
            let had_run = state.had_run;
            state.had_run = true;
            let notify = if allow_notification && state.config.enabled && state.config.notifications_enabled {
                match (had_run, previous, ok) {
                    (true, Some(true), false) => Some("protection_failed"),
                    (true, Some(false), true) => Some("protection_recovered"),
                    (false, _, false) => Some("protection_failed"),
                    _ => None,
                }
            } else {
                None
            };
            (
                previous,
                notify,
                state.config.notifications_enabled,
                report.lines().next().unwrap_or("").to_owned(),
            )
        };
        self.log(
            if ok { "I" } else { "E" },
            "Run",
            &format!(
                "trigger={trigger} ok={ok} previous={previous:?} notifications={notifications_enabled} first_line={summary}"
            ),
        );
        if let Some(event) = notify {
            let (title, body) = if event == "protection_failed" {
                (
                    "FCM 保护需要检查",
                    format!("保护任务出现失败：{summary}。打开应用查看诊断。"),
                )
            } else {
                ("FCM 保护已恢复", "后台保护已重新生效。".to_owned())
            };
            match self.executor.send_event(event, &title, &body) {
                Ok(()) => {
                    self.log("I", "Notify", &format!("queued event={event} via system notification API"));
                    let mut state = self.state.lock().unwrap();
                    state.notification_delivery = "system_managed".to_owned();
                }
                Err(error) => {
                    self.log("W", "Notify", &format!("event={event} delivery failed: {error}"));
                    let mut state = self.state.lock().unwrap();
                    state.notification_delivery = format!("broadcast_failed: {error}");
                }
            }
        }
    }

    fn run_full_locked(&self, trigger: &str, config: &Config, mut report: Report) -> OperationOutcome {
        report.line(format!("Trigger: {trigger}"));
        let mut gms_present = None;
        let mut aurogon_effective = None;
        let mut nighttime_present = None;
        let mut ok = true;

        self.apply_greezer(&mut report);
        match self.ensure_gms_no_restrict("Run", &mut report) {
            Some(value) => gms_present = Some(value),
            None => ok = false,
        }
        match self.configure_and_maintain_nighttime(config, "Run", &mut report) {
            NightOutcome::Done { present } => nighttime_present = present,
            NightOutcome::Failed => ok = false,
        }
        match self.ensure_aurogon(config, &mut report) {
            Some(value) => aurogon_effective = Some(value),
            None => ok = false,
        }
        let fcm_connected = if !config.enabled {
            report.line("Protection disabled; skipping per-app enforcement");
            self.probe_fcm_connected()
        } else {
            self.apply_app_policies(config, "Run", &mut report);
            self.auto_unstop(config, "Run", &mut report);
            if config.fcm_reconnect_enabled {
                self.run_reconnect_protection("Run", &mut report)
            } else {
                self.probe_fcm_connected()
            }
        };
        self.log(
            if ok { "I" } else { "E" },
            "Run",
            &format!("trigger={trigger} completed lines={}", report.lines.len()),
        );
        self.ensure_known_packages_initialized();
        OperationOutcome {
            ok: ok && !report.failed,
            report: report.finish(),
            gms_present,
            fcm_connected,
            aurogon_effective,
            nighttime_present,
        }
    }

    fn run_recovery_locked(&self, trigger: &str, config: &Config) -> OperationOutcome {
        let mut report = Report::new(format!("FCM recovery ({trigger})"));
        self.apply_greezer(&mut report);
        let mut ok = true;
        let mut gms_present = None;
        let mut aurogon_effective = None;
        let mut nighttime_present = None;
        match self.ensure_gms_no_restrict("Recovery", &mut report) {
            Some(value) => gms_present = Some(value),
            None => ok = false,
        }
        match self.configure_and_maintain_nighttime(config, "Recovery", &mut report) {
            NightOutcome::Done { present } => nighttime_present = present,
            NightOutcome::Failed => ok = false,
        }
        match self.ensure_aurogon(config, &mut report) {
            Some(value) => aurogon_effective = Some(value),
            None => ok = false,
        }
        self.auto_unstop(config, "Recovery", &mut report);
        if config.fcm_reconnect_enabled {
            self.force_fcm_reconnect("Recovery", &mut report);
        } else {
            report.line("FCM reconnect: disabled");
        }
        let fcm_connected = self.probe_fcm_connected();
        OperationOutcome {
            ok: ok && !report.failed,
            report: report.finish(),
            gms_present,
            fcm_connected,
            aurogon_effective,
            nighttime_present,
        }
    }

    fn run_poll_locked(&self, trigger: &str, config: &Config) -> OperationOutcome {
        let mut report = Report::new(format!("FCM poll ({trigger})"));
        let mut ok = true;
        let mut gms_present = None;
        let mut nighttime_present = None;
        match self.ensure_gms_no_restrict("Poll", &mut report) {
            Some(value) => gms_present = Some(value),
            None => ok = false,
        }
        match self.maintain_nighttime(config, "Poll", &mut report) {
            NightOutcome::Done { present } => nighttime_present = present,
            NightOutcome::Failed => ok = false,
        }
        let fcm_connected = if config.fcm_reconnect_enabled {
            self.run_reconnect_protection("Poll", &mut report)
        } else {
            self.probe_fcm_connected()
        };
        self.check_newly_installed_apps_locked("Poll", false, Some(&mut report));
        OperationOutcome {
            ok: ok && !report.failed,
            report: report.finish(),
            gms_present,
            fcm_connected,
            aurogon_effective: None,
            nighttime_present,
        }
    }

    fn run_command(
        &self,
        command: &SystemServiceCommand,
        timeout_secs: u64,
        max_output: usize,
        preserve_whitespace: bool,
    ) -> CmdResult {
        self.executor.cmd(
            &command.service,
            &command.arguments,
            timeout_secs,
            max_output,
            preserve_whitespace,
        )
    }

    fn read_setting(&self, namespace: &str, key: &str, preserve_whitespace: bool) -> CmdResult {
        self.executor.cmd(
            "settings",
            &[
                "get".to_owned(),
                namespace.to_owned(),
                key.to_owned(),
            ],
            10,
            MAX_COMMAND_OUTPUT,
            preserve_whitespace,
        )
    }

    fn apply_greezer(&self, report: &mut Report) {
        for (label, args) in [
            ("Disable explicit GMS limiter", vec!["IM", "GMS", "disable"]),
            ("Restore ordinary GMS allowlist", vec!["LM", "add", GMS_PACKAGE]),
        ] {
            let args: Vec<String> = args.into_iter().map(str::to_owned).collect();
            let result = self.executor.dump("greezer", &args, 20, MAX_COMMAND_OUTPUT);
            self.log(
                if result.ok() { "I" } else { "W" },
                "Greezer",
                &format!("args={args:?} ok={} {}", result.ok(), result.summary()),
            );
            if result.ok() {
                report.line(format!("{label}: applied"));
            } else {
                report.warn(format!("{label}: unavailable ({})", result.summary()));
            }
        }
    }

    fn ensure_gms_no_restrict(&self, tag: &str, report: &mut Report) -> Option<bool> {
        let initial = self.read_setting("system", MILLET_SETTING, false);
        if !initial.ok() {
            report.fail(format!(
                "MILLET no-restrict: FAILED to read ({})",
                initial.summary()
            ));
            self.log("E", tag, &format!("MILLET read failed {}", initial.summary()));
            return None;
        }
        let existing = parse_millet(Some(&initial.output));
        if existing.iter().any(|package| package == GMS_PACKAGE) {
            report.line(format!(
                "MILLET no-restrict: GMS present; preserved {} entries",
                existing.len()
            ));
            return Some(true);
        }
        let updated = append_gms(Some(&initial.output));
        let serialized = serialize_millet(&updated);
        let write = self.run_command(
            &settings_command(&[
                "--user",
                "0",
                "put",
                "system",
                MILLET_SETTING,
                &serialized,
            ]),
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if !write.ok() {
            report.fail(format!(
                "MILLET no-restrict: FAILED to append GMS ({})",
                write.summary()
            ));
            self.log("E", tag, &format!("MILLET append failed {}", write.summary()));
            return None;
        }
        self.log(
            "I",
            tag,
            &format!("MILLET append completed existing={existing:?} updated={updated:?}"),
        );
        report.line(format!(
            "MILLET no-restrict: append write completed after preserving {} entries",
            existing.len()
        ));
        Some(true)
    }

    fn set_night_ownership(&self, value: Option<bool>) -> Result<(), String> {
        let mut state = self.state.lock().unwrap();
        if state.config.nighttime_gms_preexisting == value {
            return Ok(());
        }
        let old = state.config.nighttime_gms_preexisting;
        state.config.nighttime_gms_preexisting = value;
        if let Err(error) = self.persist_locked(&state) {
            state.config.nighttime_gms_preexisting = old;
            return Err(error);
        }
        Ok(())
    }

    fn read_game_allowlist(&self) -> Result<String, String> {
        let result = self.read_setting("system", GAME_ALLOWLIST_SETTING, true);
        if !result.ok() {
            return Err(result.summary());
        }
        let mut value = result.output;
        if let Some(stripped) = value.strip_suffix('\n') {
            value = stripped.to_owned();
        }
        if let Some(stripped) = value.strip_suffix('\r') {
            value = stripped.to_owned();
        }
        Ok(value)
    }

    fn night_io<'a>(&'a self, tag: &'a str) -> EngineNightIo<'a> {
        EngineNightIo { engine: self, tag }
    }

    fn acquire_night_ownership(&self, report: &mut Report, tag: &str) -> bool {
        let current = self.state.lock().unwrap().config.nighttime_gms_preexisting;
        if current.is_some() {
            return true;
        }
        match self.read_game_allowlist() {
            Ok(raw) => {
                let baseline = game_contains_gms(Some(&raw));
                if let Err(error) = self.set_night_ownership(Some(baseline)) {
                    report.fail(format!(
                        "HyperOS 4 nighttime protection: FAILED: could not record initial membership ({error})"
                    ));
                    return false;
                }
                self.log(
                    "I",
                    tag,
                    &format!("nighttime ownership recorded preexisting_gms={baseline}"),
                );
                true
            }
            Err(error) => {
                report.fail(format!(
                    "HyperOS 4 nighttime protection: FAILED: could not record initial membership ({error})"
                ));
                false
            }
        }
    }

    fn take_night(&self) -> GameAllowlistProtection {
        let mut state = self.state.lock().unwrap();
        std::mem::replace(&mut state.night, GameAllowlistProtection::new())
    }

    fn put_night(&self, night: GameAllowlistProtection) {
        self.state.lock().unwrap().night = night;
    }

    fn configure_and_maintain_nighttime(
        &self,
        desired: &Config,
        tag: &str,
        report: &mut Report,
    ) -> NightOutcome {
        let ownership = self.state.lock().unwrap().config.nighttime_gms_preexisting;
        let enabled = desired.nighttime_protection_enabled;
        if enabled && ownership.is_none() && !self.acquire_night_ownership(report, tag) {
            let mut night = self.take_night();
            let mut io = self.night_io(tag);
            let _ = night.configure(&mut io, false, false);
            self.put_night(night);
            return NightOutcome::Failed;
        }
        let ownership = self.state.lock().unwrap().config.nighttime_gms_preexisting;
        let mut night = self.take_night();
        let result = {
            let mut io = self.night_io(tag);
            if enabled {
                night.configure(&mut io, true, false)
            } else if ownership.is_some() {
                night.configure(&mut io, false, ownership == Some(false))
            } else {
                night.maintain(&mut io)
            }
        };
        self.put_night(night);
        self.log_night(&result, tag);
        if result.failed {
            report.fail(result.report.clone());
            return NightOutcome::Failed;
        }
        if !enabled && ownership.is_some() {
            if let Err(error) = self.set_night_ownership(None) {
                report.fail(format!(
                    "HyperOS 4 nighttime protection: FAILED: could not clear ownership ({error})"
                ));
                return NightOutcome::Failed;
            }
        }
        if result.action_taken || result.report.contains("GMS present") || result.report.contains("disabled") {
            report.line(result.report.clone());
        } else {
            report.warn("HyperOS 4 nighttime protection: changed concurrently; deferred");
        }
        let present = if enabled {
            let raw = self.read_game_allowlist().ok();
            raw.map(|value| game_contains_gms(Some(&value)))
        } else {
            Some(false)
        };
        NightOutcome::Done { present }
    }

    fn maintain_nighttime(&self, desired: &Config, tag: &str, report: &mut Report) -> NightOutcome {
        let ownership = self.state.lock().unwrap().config.nighttime_gms_preexisting;
        if desired.nighttime_protection_enabled {
            if ownership.is_none() && !self.acquire_night_ownership(report, tag) {
                return NightOutcome::Failed;
            }
            let mut night = self.take_night();
            let result = {
                let mut io = self.night_io(tag);
                night.configure(&mut io, true, false)
            };
            self.put_night(night);
            self.log_night(&result, tag);
            if result.failed {
                report.fail(result.report.clone());
                return NightOutcome::Failed;
            }
            return NightOutcome::Done {
                present: Some(game_contains_gms(Some(&self.read_game_allowlist().unwrap_or_default()))),
            };
        }
        if ownership.is_some() {
            let mut night = self.take_night();
            let result = {
                let mut io = self.night_io(tag);
                night.configure(&mut io, false, ownership == Some(false))
            };
            self.put_night(night);
            if result.failed {
                self.log_night(&result, tag);
                report.fail(result.report.clone());
                return NightOutcome::Failed;
            }
            if let Err(error) = self.set_night_ownership(None) {
                report.fail(format!("HyperOS 4 nighttime cleanup ownership: {error}"));
                return NightOutcome::Failed;
            }
            self.log_night(&result, tag);
        }
        NightOutcome::Done {
            present: Some(false),
        }
    }

    fn log_night(&self, result: &NightResult, tag: &str) {
        if result.action_taken || result.failed {
            self.log(
                if result.failed { "E" } else { "I" },
                tag,
                &result.report,
            );
        }
    }

    fn ensure_aurogon(&self, config: &Config, report: &mut Report) -> Option<bool> {
        let desired = config.aurogon_packages();
        let initial = self.executor.cmd(
            "settings",
            &["get".to_owned(), "global".to_owned(), AUROGON_SETTING.to_owned()],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if !initial.ok() {
            report.fail(format!("Aurogon: FAILED to read ({})", initial.summary()));
            return None;
        }
        let candidate = match merge_aurogon(Some(&initial.output), &desired, MANAGER_PACKAGE) {
            Ok(candidate) => candidate,
            Err(error) => {
                report.fail(format!("Aurogon: FAILED ({error})"));
                return None;
            }
        };
        let current = if initial.output == "null" {
            ""
        } else {
            initial.output.as_str()
        };
        if candidate == current && aurogon_rules_effective(Some(current), &desired) {
            report.line(format!("Aurogon: {} enabled rules present", desired.len()));
            return Some(true);
        }
        let stable = self.executor.cmd(
            "settings",
            &["get".to_owned(), "global".to_owned(), AUROGON_SETTING.to_owned()],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if !stable.ok() {
            report.fail(format!(
                "Aurogon: FAILED stability read ({})",
                stable.summary()
            ));
            return Some(false);
        }
        let stable_current = if stable.output == "null" {
            ""
        } else {
            stable.output.as_str()
        };
        if stable_current != current {
            report.warn("Aurogon: changed concurrently; deferred");
            return Some(false);
        }
        let command = if candidate.is_empty() {
            settings_command(&["delete", "global", AUROGON_SETTING])
        } else {
            settings_command(&["put", "global", AUROGON_SETTING, &candidate])
        };
        let write = self.run_command(&command, 10, MAX_COMMAND_OUTPUT, false);
        if !write.ok() {
            report.fail(format!("Aurogon: FAILED to write ({})", write.summary()));
            self.log("E", "Aurogon", &format!("write failed {}", write.summary()));
            return Some(false);
        }
        let verification = self.executor.cmd(
            "settings",
            &["get".to_owned(), "global".to_owned(), AUROGON_SETTING.to_owned()],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if !verification.ok() || !aurogon_rules_effective(Some(&verification.output), &desired) {
            report.fail(format!(
                "Aurogon: FAILED verification ({})",
                verification.summary()
            ));
            return Some(false);
        }
        let verified_current = if verification.output == "null" {
            ""
        } else {
            verification.output.as_str()
        };
        let converged = merge_aurogon(Some(&verification.output), &desired, MANAGER_PACKAGE)
            .unwrap_or_default();
        if converged != verified_current {
            report.fail("Aurogon: FAILED convergence verification");
            return Some(false);
        }
        self.log(
            "I",
            "Aurogon",
            &format!("updated desired={desired:?} value_len={}", candidate.len()),
        );
        report.line(format!(
            "Aurogon: updated managed rules ({} enabled)",
            desired.len()
        ));
        Some(aurogon_rules_effective(Some(&candidate), &desired))
    }

    fn autostart_switch_available(&self) -> bool {
        let cached = self.autostart_switch_available.load(Ordering::Relaxed);
        if cached >= 0 {
            return cached == 1;
        }
        let command = SystemServiceCommand {
            service: "appops".to_owned(),
            arguments: vec![
                "set".to_owned(),
                "--user".to_owned(),
                "0".to_owned(),
                self.options.package_name.clone(),
                crate::domain::MIUI_AUTOSTART_SWITCH_OP.to_owned(),
                "allow".to_owned(),
            ],
        };
        let result = self.run_command(&command, 10, MAX_COMMAND_OUTPUT, false);
        let available = result.ok();
        self.autostart_switch_available
            .store(if available { 1 } else { 0 }, Ordering::Relaxed);
        self.log(
            "I",
            "AppOps",
            &format!("autostart switch op 10053 available={available} ({})", result.summary()),
        );
        available
    }

    fn installed_packages_for_user(&self, user_id: i32, report: &mut Report) -> BTreeSet<String> {
        let result = self.executor.cmd(
            "package",
            &[
                "list".to_owned(),
                "packages".to_owned(),
                "--user".to_owned(),
                user_id.to_string(),
            ],
            10,
            MAX_PACKAGE_LIST_OUTPUT,
            false,
        );
        if !result.ok() {
            report.fail(format!(
                "Installed packages user {user_id}: FAILED ({})",
                result.summary()
            ));
            return BTreeSet::new();
        }
        let packages: BTreeSet<String> = result
            .output
            .lines()
            .filter_map(|line| line.strip_prefix("package:"))
            .map(str::trim)
            .filter(|line| !line.is_empty())
            .map(str::to_owned)
            .collect();
        report.line(format!(
            "Installed packages user {user_id}: {} found",
            packages.len()
        ));
        packages
    }

    fn apply_policy_to_users(
        &self,
        policy: &crate::domain::AppPolicy,
        users: &[i32],
        installed: &BTreeMap<i32, BTreeSet<String>>,
        include_switch: bool,
        tag: &str,
        report: &mut Report,
    ) -> bool {
        let mut all_ok = true;
        let mut installed_any = false;
        for user_id in users {
            if !installed
                .get(user_id)
                .map(|packages| packages.contains(&policy.package_name))
                .unwrap_or(false)
            {
                report.line(format!(
                    "{} user {user_id}: skipped (not installed)",
                    policy.package_name
                ));
                continue;
            }
            installed_any = true;
            let commands = match policy_commands(policy, *user_id, include_switch) {
                Ok(commands) => commands,
                Err(error) => {
                    report.fail(format!("{}: FAILED ({error})", policy.package_name));
                    all_ok = false;
                    continue;
                }
            };
            for command in commands {
                let result = self.run_command(&command, 10, MAX_COMMAND_OUTPUT, false);
                if !result.ok() {
                    report.fail(format!(
                        "FAILED [{}]: {}",
                        command.diagnostic(),
                        result.summary()
                    ));
                    self.log("E", tag, &format!("{} -> {}", command.diagnostic(), result.summary()));
                    all_ok = false;
                }
            }
        }
        if installed_any {
            if let Ok(Some(command)) = doze_whitelist_command(policy) {
                let result = self.run_command(&command, 10, MAX_COMMAND_OUTPUT, false);
                if !result.ok() {
                    report.fail(format!(
                        "FAILED [{}]: {}",
                        command.diagnostic(),
                        result.summary()
                    ));
                    all_ok = false;
                }
            }
        }
        all_ok
    }

    fn apply_app_policies(&self, config: &Config, tag: &str, report: &mut Report) {
        let users = config.enabled_user_ids();
        let include_switch = self.autostart_switch_available();
        let mut installed = BTreeMap::new();
        for user in &users {
            installed.insert(*user, self.installed_packages_for_user(*user, report));
        }
        let mut attempts = 0usize;
        for policy in config.enabled_app_policies() {
            if !policy.autostart_managed && !policy.doze_managed {
                report.line(format!("{}: no per-app policy selected", policy.package_name));
                continue;
            }
            if attempts >= MAX_POLICY_COMMANDS {
                report.fail("FAILED: per-app policy command budget exhausted");
                break;
            }
            attempts += 1;
            self.apply_policy_to_users(policy, &users, &installed, include_switch, tag, report);
            report.line(format!(
                "{}: autostart={} doze={}",
                policy.package_name,
                if policy.autostart_managed {
                    if policy.autostart_enabled { "allow" } else { "ignore" }
                } else {
                    "unmanaged"
                },
                if policy.doze_managed {
                    policy.doze_policy.as_str()
                } else {
                    "unmanaged"
                }
            ));
        }
    }

    fn auto_unstop(&self, config: &Config, tag: &str, report: &mut Report) {
        let packages = config.auto_unstop_packages();
        let users = config.enabled_user_ids();
        if packages.is_empty() || users.is_empty() {
            report.line("Auto unstop: no packages or Android users selected");
            return;
        }
        let mut checked = 0usize;
        let mut unstopped = 0usize;
        let mut failed = 0usize;
        for user_id in users {
            let state = self.executor.cmd(
                "package",
                &[
                    "list".to_owned(),
                    "packages".to_owned(),
                    "--user".to_owned(),
                    user_id.to_string(),
                    "--show-stopped".to_owned(),
                ],
                10,
                MAX_PACKAGE_LIST_OUTPUT,
                false,
            );
            if !state.ok() {
                failed += 1;
                report.fail(format!(
                    "Auto unstop: FAILED to list user {user_id} ({})",
                    state.summary()
                ));
                continue;
            }
            for package in selected_stopped_packages(&state.output, &packages) {
                checked += 1;
                let result = self.executor.cmd(
                    "package",
                    &[
                        "unstop".to_owned(),
                        "--user".to_owned(),
                        user_id.to_string(),
                        package.clone(),
                    ],
                    10,
                    MAX_COMMAND_OUTPUT,
                    false,
                );
                if result.ok() {
                    unstopped += 1;
                    self.log("I", tag, &format!("auto unstop user={user_id} package={package}"));
                } else {
                    failed += 1;
                    report.fail(format!(
                        "Auto unstop: FAILED user {user_id} package {package} ({})",
                        result.summary()
                    ));
                }
            }
        }
        report.line(format!(
            "Auto unstop summary: checked={checked} unstopped={unstopped} failed={failed}"
        ));
    }

    fn refresh_gms_uid(&self) -> Option<i32> {
        let result = self.executor.cmd(
            "package",
            &[
                "list".to_owned(),
                "packages".to_owned(),
                "--user".to_owned(),
                "0".to_owned(),
                "-U".to_owned(),
                GMS_PACKAGE.to_owned(),
            ],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        let uid = if result.ok() {
            package_uid(&result.output, GMS_PACKAGE)
        } else {
            None
        };
        if uid.is_some() {
            *self.cached_gms_uid.lock().unwrap() = uid;
        }
        uid
    }

    fn force_fcm_reconnect(&self, tag: &str, report: &mut Report) -> bool {
        let mut night = self.take_night();
        let thaw = {
            let mut io = self.night_io(tag);
            night.prepare_reconnect(&mut io)
        };
        self.put_night(night);
        if let Err(error) = thaw {
            report.fail(format!(
                "FCM reconnect: FAILED: owner GMS thaw ({error})"
            ));
            return false;
        }
        let result = self.run_command(
            &activity_command(&[
                "broadcast",
                "--user",
                "0",
                "-a",
                GCM_RECONNECT_ACTION,
                "-p",
                GMS_PACKAGE,
            ]),
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if result.ok() {
            report.line("FCM reconnect: broadcast sent");
            true
        } else {
            report.fail(format!(
                "FCM reconnect: FAILED to send broadcast ({})",
                result.summary()
            ));
            false
        }
    }

    fn list_third_party_packages(&self) -> Option<BTreeSet<String>> {
        let result = self.executor.cmd(
            "package",
            &[
                "list".to_owned(),
                "packages".to_owned(),
                "-3".to_owned(),
                "--user".to_owned(),
                "0".to_owned(),
            ],
            10,
            MAX_PACKAGE_LIST_OUTPUT,
            false,
        );
        if !result.ok() {
            return None;
        }
        Some(parse_package_list(&result.output))
    }

    fn is_fcm_package(&self, package: &str) -> bool {
        let receiver = self.executor.cmd(
            "package",
            &[
                "query-receivers".to_owned(),
                "--components".to_owned(),
                "--user".to_owned(),
                "0".to_owned(),
                "-a".to_owned(),
                "com.google.android.c2dm.intent.RECEIVE".to_owned(),
                package.to_owned(),
            ],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        if receiver.ok() && component_query_matches_package(&receiver.output, package) {
            return true;
        }
        let service = self.executor.cmd(
            "package",
            &[
                "query-services".to_owned(),
                "--components".to_owned(),
                "--user".to_owned(),
                "0".to_owned(),
                "-a".to_owned(),
                "com.google.firebase.MESSAGING_EVENT".to_owned(),
                package.to_owned(),
            ],
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        service.ok() && component_query_matches_package(&service.output, package)
    }

    fn ensure_known_packages_initialized(&self) {
        if self.known_user_packages.lock().unwrap().is_some() {
            return;
        }
        if let Some(current) = self.list_third_party_packages() {
            let _ = persist_known_packages(&self.options.state_dir, &current);
            *self.known_user_packages.lock().unwrap() = Some(current);
            *self.last_packages_stamp.lock().unwrap() = packages_list_stamp();
        }
    }

    #[cfg(any(target_os = "android", target_os = "linux"))]
    fn check_newly_installed_apps_triggered(&self) {
        let _op = self.op_lock.lock().unwrap();
        if self.stop.load(Ordering::SeqCst) {
            return;
        }
        let mut report = Report::new("Auto-protect check");
        self.check_newly_installed_apps_locked("AutoProtect", true, Some(&mut report));
    }

    fn check_newly_installed_apps_locked(
        &self,
        tag: &str,
        force_scan: bool,
        mut report: Option<&mut Report>,
    ) {
        if !force_scan {
            if let Some(stamp) = packages_list_stamp() {
                let mut last = self.last_packages_stamp.lock().unwrap();
                if *last == Some(stamp) && self.known_user_packages.lock().unwrap().is_some() {
                    return;
                }
                *last = Some(stamp);
            }
        } else if let Some(stamp) = packages_list_stamp() {
            *self.last_packages_stamp.lock().unwrap() = Some(stamp);
        }

        let Some(current) = self.list_third_party_packages() else {
            return;
        };
        let previous = {
            let mut guard = self.known_user_packages.lock().unwrap();
            let prev = guard.clone();
            *guard = Some(current.clone());
            prev
        };
        let _ = persist_known_packages(&self.options.state_dir, &current);

        let Some(previous) = previous else {
            return;
        };
        let added: Vec<String> = current
            .difference(&previous)
            .filter(|pkg| {
                let s = pkg.as_str();
                s != MANAGER_PACKAGE && s != self.options.package_name && s != GMS_PACKAGE
            })
            .cloned()
            .collect();
        if added.is_empty() {
            return;
        }

        let (enabled, auto_protect) = {
            let state = self.state.lock().unwrap();
            (state.config.enabled, state.config.auto_protect_new_apps)
        };
        if !enabled || !auto_protect {
            return;
        }

        let mut newly_protected: Vec<String> = Vec::new();
        for pkg in added {
            let already_enabled = {
                let state = self.state.lock().unwrap();
                state
                    .config
                    .apps
                    .get(&pkg)
                    .map(|p| p.app_enabled)
                    .unwrap_or(false)
            };
            if already_enabled {
                continue;
            }
            if !self.is_fcm_package(&pkg) {
                continue;
            }
            newly_protected.push(pkg);
        }
        if newly_protected.is_empty() {
            return;
        }

        let (updated_config, notifications_enabled) = {
            let mut state = self.state.lock().unwrap();
            for pkg in &newly_protected {
                let policy = state
                    .config
                    .apps
                    .get(pkg)
                    .cloned()
                    .unwrap_or_else(|| AppPolicy::for_package(pkg))
                    .with_app_enabled(true, true);
                state.config.apps.insert(pkg.clone(), policy);
            }
            state.generation = state.generation.saturating_add(1);
            let _ = self.persist_locked(&state);
            (state.config.clone(), state.config.notifications_enabled)
        };

        let mut local_report = Report::new("Auto-protect new FCM apps");
        let _ = self.ensure_aurogon(&updated_config, &mut local_report);
        self.apply_app_policies(&updated_config, tag, &mut local_report);
        self.auto_unstop(&updated_config, tag, &mut local_report);

        for pkg in &newly_protected {
            self.log("I", "AutoProtect", &format!("enabled newly installed FCM app: {pkg}"));
            if let Some(ref mut r) = report {
                r.line(format!("Auto-protect: enabled {pkg}"));
            }
            if notifications_enabled {
                match self.executor.send_event("auto_protect", pkg, "") {
                    Ok(()) => {
                        self.log("I", "Notify", &format!("queued auto_protect notification for {pkg}"));
                    }
                    Err(error) => {
                        self.log("W", "Notify", &format!("auto_protect notify failed for {pkg}: {error}"));
                    }
                }
            }
        }
    }

    fn probe_gcm_service_connected(&self) -> Option<bool> {
        let result = self.executor.dump(
            "activity",
            &[
                "service".to_owned(),
                "com.google.android.gms/.gcm.GcmService".to_owned(),
            ],
            5,
            24_576,
        );
        if !result.ok() {
            return None;
        }
        parse_gcm_service_connected(&result.output)
    }

    fn probe_fcm_connected(&self) -> Option<bool> {
        let previously_cached = *self.cached_gms_uid.lock().unwrap();
        let gms_uid = match previously_cached {
            Some(uid) => Some(uid),
            None => self.refresh_gms_uid(),
        };
        let socket_result = gms_uid.map(|uid| {
            let files = [
                self.executor.read_file("/proc/net/tcp"),
                self.executor.read_file("/proc/net/tcp6"),
            ];
            probe_fcm_socket(uid, &files)
        });
        if socket_result == Some(SocketProbeResult::Matched) {
            return Some(true);
        }
        if let Some(connected) = self.probe_gcm_service_connected() {
            return Some(connected);
        }
        match socket_result {
            Some(SocketProbeResult::Matched) => Some(true),
            Some(SocketProbeResult::NoMatch) => Some(false),
            Some(SocketProbeResult::Unavailable) | None => None,
        }
    }

    fn run_reconnect_protection(&self, tag: &str, report: &mut Report) -> Option<bool> {
        let previously_cached = *self.cached_gms_uid.lock().unwrap();
        let gms_uid = match previously_cached {
            Some(uid) => Some(uid),
            None => self.refresh_gms_uid(),
        };
        if let Some(uid) = gms_uid {
            let files = [
                self.executor.read_file("/proc/net/tcp"),
                self.executor.read_file("/proc/net/tcp6"),
            ];
            let socket_result = probe_fcm_socket(uid, &files);
            if socket_result == SocketProbeResult::Matched {
                report.line("FCM reconnect: established GCM socket present");
                return Some(true);
            }
            if let Some(connected) = self.probe_gcm_service_connected() {
                if connected {
                    report.line("FCM reconnect: GcmService reports connected");
                    return Some(true);
                }
                self.log("I", tag, "GcmService reports disconnected; requesting reconnect");
                self.force_fcm_reconnect(tag, report);
                return Some(false);
            }
            match socket_result {
                SocketProbeResult::Matched => {
                    report.line("FCM reconnect: established GCM socket present");
                    Some(true)
                }
                SocketProbeResult::NoMatch => {
                    self.log("I", tag, &format!("socket no match cached gmsUid={uid}"));
                    if previously_cached.is_some() {
                        let _ = self.refresh_gms_uid();
                    }
                    self.force_fcm_reconnect(tag, report);
                    Some(false)
                }
                SocketProbeResult::Unavailable => {
                    self.force_fcm_reconnect(tag, report);
                    None
                }
            }
        } else {
            if let Some(connected) = self.probe_gcm_service_connected() {
                if connected {
                    report.line("FCM reconnect: GcmService reports connected");
                    return Some(true);
                }
                self.log("I", tag, "GcmService reports disconnected; requesting reconnect");
                self.force_fcm_reconnect(tag, report);
                return Some(false);
            }
            self.log("I", tag, "gms uid unavailable; requesting reconnect");
            self.force_fcm_reconnect(tag, report);
            None
        }
    }

    fn cleanup_transition(&self, old: &Config, new: &Config) -> Report {
        let mut report = Report::new("Cleanup");
        let users = new.enabled_user_ids();
        let mut installed = BTreeMap::new();
        for user_id in &users {
            installed.insert(
                *user_id,
                self.installed_packages_for_user(*user_id, &mut report),
            );
        }
        let mut disabled_apps: Vec<crate::domain::AppPolicy> = Vec::new();
        for (package, old_policy) in &old.apps {
            let still_enabled = new.enabled
                && new
                    .apps
                    .get(package)
                    .map(|policy| policy.app_enabled)
                    .unwrap_or(false);
            if old_policy.app_enabled && !still_enabled {
                disabled_apps.push(old_policy.clone());
            }
        }
        if !disabled_apps.is_empty() {
            for policy in &disabled_apps {
                if let Some(cleanup) = policy.app_off_cleanup_policy() {
                    self.apply_policy_to_users(
                        &cleanup,
                        &users,
                        &installed,
                        true,
                        "Cleanup",
                        &mut report,
                    );
                    report.line(format!(
                        "{}: battery management returned to optimized",
                        policy.package_name
                    ));
                }
            }
        }
        if !new.enabled {
            // Nighttime cleanup is tracked by ownership: GMS is removed only when
            // the daemon recorded that it was absent before protection first ran.
            let ownership = self.state.lock().unwrap().config.nighttime_gms_preexisting;
            if ownership.is_some() {
                let mut night = self.take_night();
                let result = {
                    let mut io = self.night_io("Cleanup");
                    night.configure(&mut io, false, ownership == Some(false))
                };
                self.put_night(night);
                self.log_night(&result, "Cleanup");
                if result.failed {
                    report.fail(result.report);
                } else if let Err(error) = self.set_night_ownership(None) {
                    report.fail(format!("Nighttime cleanup ownership: {error}"));
                } else {
                    report.line(result.report);
                }
            }
            // Remove only our managed Aurogon section.
            let desired: Vec<String> = Vec::new();
            let initial = self.executor.cmd(
                "settings",
                &["get".to_owned(), "global".to_owned(), AUROGON_SETTING.to_owned()],
                10,
                MAX_COMMAND_OUTPUT,
                false,
            );
            if initial.ok() {
                if let Ok(candidate) = merge_aurogon(Some(&initial.output), &desired, MANAGER_PACKAGE) {
                    let current = if initial.output == "null" {
                        ""
                    } else {
                        initial.output.as_str()
                    };
                    if candidate != current {
                        let cleanup_command = if candidate.is_empty() {
                            settings_command(&["delete", "global", AUROGON_SETTING])
                        } else {
                            settings_command(&["put", "global", AUROGON_SETTING, &candidate])
                        };
                        let write = self.run_command(
                            &cleanup_command,
                            10,
                            MAX_COMMAND_OUTPUT,
                            false,
                        );
                        if !write.ok() {
                            report.fail(format!(
                                "Aurogon cleanup: FAILED ({})",
                                write.summary()
                            ));
                        }
                    }
                }
            } else {
                report.fail(format!(
                    "Aurogon cleanup: FAILED to read ({})",
                    initial.summary()
                ));
            }
        }
        report.line("Installed apps and Android per-app autostart state were left intact");
        report
    }
}

#[derive(Debug, Clone, Copy)]
enum Action {
    Full,
    Recovery,
    Poll,
}

enum NightOutcome {
    Done { present: Option<bool> },
    Failed,
}

struct EngineNightIo<'a> {
    engine: &'a Engine,
    tag: &'a str,
}

impl NightIo for EngineNightIo<'_> {
    fn read(&mut self) -> Result<String, String> {
        self.engine.read_game_allowlist()
    }

    fn write(&mut self, value: &str) -> Result<(), String> {
        let result = self.engine.run_command(
            &settings_command(&["put", "system", GAME_ALLOWLIST_SETTING, value]),
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        self.engine.log_result(
            if result.ok() { "I" } else { "E" },
            self.tag,
            "nighttime settings write",
            &result,
        );
        if result.ok() {
            Ok(())
        } else {
            Err(result.summary())
        }
    }

    fn thaw(&mut self) -> Result<(), String> {
        let result = self.engine.run_command(
            &activity_command(&[
                "broadcast",
                "--user",
                "0",
                "-a",
                MIPUSH_REFRESH_ALLOWLIST_ACTION,
                "-p",
                "android",
                "--es",
                "pkgName",
                GMS_PACKAGE,
                "--ei",
                "option",
                "-1",
            ]),
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        self.engine.log_result(
            if result.ok() { "I" } else { "E" },
            self.tag,
            "nighttime owner thaw",
            &result,
        );
        if result.ok() {
            Ok(())
        } else {
            Err(result.summary())
        }
    }

    fn reconnect(&mut self) -> Result<(), String> {
        let result = self.engine.run_command(
            &activity_command(&[
                "broadcast",
                "--user",
                "0",
                "-a",
                GCM_RECONNECT_ACTION,
                "-p",
                GMS_PACKAGE,
            ]),
            10,
            MAX_COMMAND_OUTPUT,
            false,
        );
        self.engine.log_result(
            if result.ok() { "I" } else { "E" },
            self.tag,
            "nighttime gms reconnect",
            &result,
        );
        if result.ok() {
            Ok(())
        } else {
            Err(result.summary())
        }
    }
}

fn scheduler_loop(weak: Weak<Engine>) {
    loop {
        let Some(engine) = weak.upgrade() else {
            return;
        };
        if engine.stop.load(Ordering::SeqCst) {
            return;
        }
        let due = {
            let state = engine.state.lock().unwrap();
            let now = now_ms();
            if !state.config.enabled {
                None
            } else if state.startup_full_pending {
                Some((Action::Full, "schedule:startup".to_owned()))
            } else if state.next_enforcement_ms.map(|at| now >= at).unwrap_or(false) {
                Some((Action::Full, "schedule:enforcement".to_owned()))
            } else if state.next_recovery_ms.map(|at| now >= at).unwrap_or(false) {
                Some((Action::Recovery, "schedule:recovery".to_owned()))
            } else if state.next_poll_ms.map(|at| now >= at).unwrap_or(false) {
                Some((Action::Poll, "schedule:poll".to_owned()))
            } else {
                None
            }
        };
        if let Some((action, trigger)) = due {
            run_due(engine, action, trigger);
            continue;
        }
        let state = engine.state.lock().unwrap();
        if engine.stop.load(Ordering::SeqCst) {
            return;
        }
        let now = now_ms();
        let next = if state.config.enabled {
            [
                state.next_poll_ms,
                state.next_recovery_ms,
                state.next_enforcement_ms,
            ]
            .into_iter()
            .flatten()
            .min()
        } else {
            None
        };
        let wait = next
            .map(|at| (at - now).clamp(1, 2_000) as u64)
            .unwrap_or(2_000);
        let _ = engine
            .wake
            .wait_timeout(state, Duration::from_millis(wait))
            .unwrap();
    }
}

fn run_due(engine: Arc<Engine>, action: Action, trigger: String) {
    let _op = engine.op_lock.lock().unwrap();
    let (config, run_action, trigger) = {
        let mut state = engine.state.lock().unwrap();
        if !state.config.enabled || engine.stop.load(Ordering::SeqCst) {
            return;
        }
        let now = now_ms();
        let mut chosen = None;
        match action {
            Action::Full => {
                if state.startup_full_pending {
                    state.startup_full_pending = false;
                    chosen = Some((Action::Full, "schedule:startup".to_owned()));
                } else if state.next_enforcement_ms.map(|at| now >= at).unwrap_or(false) {
                    chosen = Some((Action::Full, "schedule:enforcement".to_owned()));
                }
            }
            Action::Recovery => {
                if state.next_recovery_ms.map(|at| now >= at).unwrap_or(false) {
                    chosen = Some((Action::Recovery, trigger.clone()));
                }
            }
            Action::Poll => {
                if state.next_poll_ms.map(|at| now >= at).unwrap_or(false) {
                    chosen = Some((Action::Poll, trigger.clone()));
                }
            }
        }
        let Some((chosen_action, chosen_trigger)) = chosen else {
            return;
        };
        (state.config.clone(), chosen_action, chosen_trigger)
    };
    let busy = BusyGuard(&engine.busy);
    engine.busy.store(true, Ordering::SeqCst);
    let outcome = match run_action {
        Action::Full => engine.run_full_locked(&trigger, &config, Report::new("Scheduled full protection")),
        Action::Recovery => engine.run_recovery_locked(&trigger, &config),
        Action::Poll => engine.run_poll_locked(&trigger, &config),
    };
    drop(busy);
    engine.finish_action(run_action, &trigger, &config, outcome);
}

fn prepare_private_dir(path: &Path) -> Result<(), String> {
    fs::create_dir_all(path).map_err(|error| format!("create {}: {error}", path.display()))?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = fs::set_permissions(path, fs::Permissions::from_mode(0o700));
    }
    Ok(())
}

pub fn load_config(state_dir: &Path) -> Result<(Config, bool), String> {
    let current = state_dir.join(CONFIG_FILE);
    if !current.exists() {
        return Ok((Config::default(), false));
    }
    match read_config_file(&current) {
        Ok(config) => Ok((config, true)),
        Err(primary_error) => {
            let backup = state_dir.join(BACKUP_CONFIG_FILE);
            if backup.exists() {
                let config = read_config_file(&backup).map_err(|backup_error| {
                    format!("config and backup are invalid: {primary_error}; backup: {backup_error}")
                })?;
                let _ = fs::copy(&backup, &current);
                Ok((config, true))
            } else {
                Err(format!("config is invalid and no backup exists: {primary_error}"))
            }
        }
    }
}

fn read_config_file(path: &Path) -> Result<Config, String> {
    let bytes = fs::read(path).map_err(|error| error.to_string())?;
    let config: Config =
        serde_json::from_slice(&bytes).map_err(|error| format!("parse json: {error}"))?;
    config.normalized()
}

pub fn persist_config(state_dir: &Path, config: &Config) -> Result<(), String> {
    fs::create_dir_all(state_dir).map_err(|error| error.to_string())?;
    let bytes = serde_json::to_vec_pretty(config).map_err(|error| error.to_string())?;
    let current = state_dir.join(CONFIG_FILE);
    let backup = state_dir.join(BACKUP_CONFIG_FILE);
    let temp = state_dir.join("config.json.tmp");
    {
        let mut file = File::create(&temp).map_err(|error| error.to_string())?;
        file.write_all(&bytes).map_err(|error| error.to_string())?;
        file.write_all(b"\n").map_err(|error| error.to_string())?;
        file.sync_all().map_err(|error| error.to_string())?;
    }
    if current.exists() {
        let _ = fs::copy(&current, &backup);
    }
    fs::rename(&temp, &current).map_err(|error| error.to_string())?;
    #[cfg(unix)]
    if let Ok(dir) = File::open(state_dir) {
        let _ = dir.sync_all();
    }
    Ok(())
}

fn load_known_packages(state_dir: &Path) -> Option<BTreeSet<String>> {
    let path = state_dir.join(KNOWN_PACKAGES_FILE);
    let raw = fs::read_to_string(path).ok()?;
    let mut set = BTreeSet::new();
    for line in raw.lines() {
        let pkg = line.trim();
        if !pkg.is_empty() {
            set.insert(pkg.to_owned());
        }
    }
    Some(set)
}

fn persist_known_packages(state_dir: &Path, packages: &BTreeSet<String>) -> Result<(), String> {
    let path = state_dir.join(KNOWN_PACKAGES_FILE);
    let temp = state_dir.join("known_user_packages.txt.tmp");
    let mut buf = String::new();
    for pkg in packages {
        buf.push_str(pkg);
        buf.push('\n');
    }
    fs::write(&temp, buf.as_bytes()).map_err(|e| e.to_string())?;
    fs::rename(&temp, &path).map_err(|e| e.to_string())
}

fn packages_list_stamp() -> Option<(u64, u64)> {
    let meta = fs::metadata("/data/system/packages.list").ok()?;
    let secs = meta
        .modified()
        .ok()?
        .duration_since(UNIX_EPOCH)
        .ok()?
        .as_secs();
    Some((secs, meta.len()))
}

#[cfg(any(target_os = "android", target_os = "linux"))]
fn package_watcher_loop(weak: Weak<Engine>) {
    let fd = unsafe { libc::inotify_init1(libc::IN_NONBLOCK | libc::IN_CLOEXEC) };
    if fd < 0 {
        return;
    }
    let Ok(dir) = std::ffi::CString::new("/data/system") else {
        unsafe { libc::close(fd) };
        return;
    };
    let wd = unsafe {
        libc::inotify_add_watch(fd, dir.as_ptr(), libc::IN_MOVED_TO | libc::IN_CLOSE_WRITE)
    };
    if wd < 0 {
        unsafe { libc::close(fd) };
        return;
    }

    let mut buf = [0u8; 4096];
    loop {
        let Some(engine) = weak.upgrade() else {
            break;
        };
        if engine.stop.load(Ordering::SeqCst) {
            break;
        }
        drop(engine);

        let mut pfd = libc::pollfd {
            fd,
            events: libc::POLLIN,
            revents: 0,
        };
        let ready = unsafe { libc::poll(&mut pfd, 1, 1000) };
        if ready <= 0 {
            continue;
        }
        let mut packages_changed = false;
        loop {
            let n = unsafe {
                libc::read(
                    fd,
                    buf.as_mut_ptr() as *mut libc::c_void,
                    buf.len(),
                )
            };
            if n <= 0 {
                break;
            }
            let total = n as usize;
            let mut offset = 0usize;
            let header_size = std::mem::size_of::<libc::inotify_event>();
            while offset + header_size <= total {
                let event = unsafe {
                    std::ptr::read_unaligned(buf.as_ptr().add(offset) as *const libc::inotify_event)
                };
                let name_len = event.len as usize;
                let name_start = offset + header_size;
                let name_end = (name_start + name_len).min(total);
                if name_len > 0 && name_start < name_end {
                    let slice = &buf[name_start..name_end];
                    let end = slice.iter().position(|&b| b == 0).unwrap_or(slice.len());
                    if &slice[..end] == b"packages.list" {
                        packages_changed = true;
                    }
                }
                offset = name_start + name_len;
            }
        }
        if packages_changed {
            std::thread::sleep(Duration::from_millis(500));
            if let Some(engine) = weak.upgrade() {
                if !engine.stop.load(Ordering::SeqCst) {
                    engine.check_newly_installed_apps_triggered();
                }
            }
        }
    }

    unsafe {
        libc::close(fd);
    }
}

fn truncate_chars(value: &str, max: usize) -> String {
    if value.chars().count() <= max {
        value.to_owned()
    } else {
        let mut truncated: String = value.chars().take(max).collect();
        truncated.push_str("\n[truncated]");
        truncated
    }
}
