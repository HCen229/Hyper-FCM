use serde::{Deserialize, Serialize};
use std::fmt;
use std::sync::Arc;
#[cfg(unix)]
use std::sync::atomic::{AtomicU64, Ordering};
#[cfg(unix)]
use std::time::{Duration, Instant};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum BackendKind {
    Root,
    Shizuku,
}

impl BackendKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Root => "root",
            Self::Shizuku => "shizuku",
        }
    }
}

#[derive(Debug, Clone)]
pub struct CmdResult {
    pub completed: bool,
    pub exit_code: Option<i32>,
    pub output: String,
    pub error: Option<String>,
}

impl CmdResult {
    pub fn ok(&self) -> bool {
        self.completed && self.exit_code == Some(0) && self.error.is_none()
    }

    pub fn success(output: String) -> Self {
        Self {
            completed: true,
            exit_code: Some(0),
            output,
            error: None,
        }
    }

    pub fn failure(message: impl Into<String>) -> Self {
        Self {
            completed: true,
            exit_code: Some(-1),
            output: String::new(),
            error: Some(message.into()),
        }
    }

    pub fn summary(&self) -> String {
        if let Some(error) = &self.error {
            return error.clone();
        }
        let code = self
            .exit_code
            .map(|value| value.to_string())
            .unwrap_or_else(|| "unknown".to_owned());
        if !self.completed {
            return "timed out".to_owned();
        }
        if self.output.is_empty() {
            format!("exit {code}")
        } else {
            let compact: String = self
                .output
                .lines()
                .take(8)
                .collect::<Vec<_>>()
                .join(" | ");
            let compact: String = compact.chars().take(240).collect();
            format!("exit {code}: {compact}")
        }
    }
}

impl fmt::Display for CmdResult {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.summary())
    }
}

pub trait SystemExecutor: Send + Sync {
    fn backend(&self) -> BackendKind;
    fn cmd(
        &self,
        service: &str,
        args: &[String],
        timeout_secs: u64,
        max_output: usize,
        preserve_whitespace: bool,
    ) -> CmdResult;
    fn dump(
        &self,
        service: &str,
        args: &[String],
        timeout_secs: u64,
        max_output: usize,
    ) -> CmdResult;
    fn read_file(&self, path: &str) -> Result<String, String>;
    fn send_event(&self, event: &str, title: &str, body: &str) -> Result<(), String>;
    fn set_event_token(&self, token: &str);
}

#[cfg(unix)]
enum SpawnOutcome {
    Exited(i32),
    TimedOut,
    Error(String),
}

#[cfg(unix)]
pub struct AndroidExecutor {
    backend: BackendKind,
    capture_dir: std::path::PathBuf,
    package_name: String,
    notify_token: std::sync::RwLock<String>,
    sequence: AtomicU64,
}

#[cfg(unix)]
impl AndroidExecutor {
    pub fn new(
        backend: BackendKind,
        runtime_dir: impl Into<std::path::PathBuf>,
        package_name: impl Into<String>,
        notify_token: impl Into<String>,
    ) -> Result<Arc<Self>, String> {
        let runtime_dir = runtime_dir.into();
        std::fs::create_dir_all(&runtime_dir)
            .map_err(|error| format!("create runtime dir: {error}"))?;
        // System services write `cmd` results back through the stdout/stderr file
        // descriptors. Files under /data/adb carry a label system_server may not
        // write, which makes `cmd settings/appops/package` fail with
        // FAILED_TRANSACTION. /data/local/tmp is the shell-data location Android
        // allows for these short-lived command captures.
        let capture_dir = std::path::PathBuf::from(format!(
            "/data/local/tmp/hfc-capture-{}",
            unsafe { libc::geteuid() }
        ));
        std::fs::create_dir_all(&capture_dir)
            .map_err(|error| format!("create command capture dir: {error}"))?;
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = std::fs::set_permissions(&capture_dir, std::fs::Permissions::from_mode(0o700));
        }
        Ok(Arc::new(Self {
            backend,
            capture_dir,
            package_name: package_name.into(),
            notify_token: std::sync::RwLock::new(notify_token.into()),
            sequence: AtomicU64::new(0),
        }))
    }

    fn run_process(
        &self,
        program: &str,
        args: &[String],
        timeout: Duration,
        max_output: usize,
        preserve_whitespace: bool,
    ) -> CmdResult {
        let sequence = self.sequence.fetch_add(1, Ordering::Relaxed);
        let base = self.capture_dir.join(format!(
            ".command-{}-{}",
            std::process::id(),
            sequence
        ));
        let stdout_path = base.with_extension("out");
        let stderr_path = base.with_extension("err");
        let cleanup = |paths: &[&std::path::Path]| {
            for path in paths {
                let _ = std::fs::remove_file(path);
            }
        };
        let stdout_file = match std::fs::File::create(&stdout_path) {
            Ok(file) => file,
            Err(error) => return CmdResult::failure(format!("cannot create output capture: {error}")),
        };
        let stderr_file = match std::fs::File::create(&stderr_path) {
            Ok(file) => file,
            Err(error) => {
                cleanup(&[&stdout_path]);
                return CmdResult::failure(format!("cannot create error capture: {error}"));
            }
        };
        let mut command = std::process::Command::new(program);
        command
            .args(args)
            .env("PATH", "/system/bin:/system/xbin:/vendor/bin")
            .stdin(std::process::Stdio::null())
            .stdout(std::process::Stdio::from(stdout_file))
            .stderr(std::process::Stdio::from(stderr_file));
        let mut child = match command.spawn() {
            Ok(child) => child,
            Err(error) => {
                cleanup(&[&stdout_path, &stderr_path]);
                return CmdResult::failure(format!("spawn {program}: {error}"));
            }
        };
        let started = Instant::now();
        let outcome = loop {
            match child.try_wait() {
                Ok(Some(status)) => break SpawnOutcome::Exited(status.code().unwrap_or(-1)),
                Ok(None) => {
                    if started.elapsed() >= timeout {
                        let _ = child.kill();
                        let _ = child.wait();
                        break SpawnOutcome::TimedOut;
                    }
                    std::thread::sleep(Duration::from_millis(8));
                }
                Err(error) => {
                    let _ = child.kill();
                    let _ = child.wait();
                    break SpawnOutcome::Error(error.to_string());
                }
            }
        };
        let stdout = read_bounded(&stdout_path, max_output).unwrap_or_default();
        let stderr = read_bounded(&stderr_path, max_output.min(16 * 1024)).unwrap_or_default();
        cleanup(&[&stdout_path, &stderr_path]);
        let combining = |mut stdout: String, stderr: &str| {
            let stderr = stderr.trim();
            if !stderr.is_empty() {
                if !stdout.is_empty() && !stdout.ends_with('\n') {
                    stdout.push('\n');
                }
                stdout.push_str(stderr);
            }
            if preserve_whitespace {
                stdout
            } else {
                stdout.trim().to_owned()
            }
        };
        match outcome {
            SpawnOutcome::Exited(code) => CmdResult {
                completed: true,
                exit_code: Some(code),
                output: combining(stdout, &stderr),
                error: None,
            },
            SpawnOutcome::TimedOut => CmdResult {
                completed: false,
                exit_code: None,
                output: combining(stdout, &stderr),
                error: Some(format!("timed out after {}s", timeout.as_secs())),
            },
            SpawnOutcome::Error(error) => CmdResult {
                completed: true,
                exit_code: Some(-1),
                output: combining(stdout, &stderr),
                error: Some(error),
            },
        }
    }

    fn invoke_cmd(&self, service: &str, args: &[String], timeout_secs: u64, max_output: usize, preserve: bool) -> CmdResult {
        if service.is_empty()
            || !service
                .bytes()
                .all(|byte| byte.is_ascii_lowercase() || byte == b'_')
        {
            return CmdResult::failure("invalid service name");
        }
        let mut full_args = Vec::with_capacity(args.len() + 1);
        full_args.push(service.to_owned());
        full_args.extend(args.iter().cloned());
        let result = self.run_process(
            "/system/bin/cmd",
            &full_args,
            Duration::from_secs(timeout_secs.max(1)),
            max_output,
            preserve,
        );
        if result.ok() {
            let lower = result.output.to_ascii_lowercase();
            if lower.contains("can't find service")
                || lower.contains("unknown service")
                || lower.contains("no shell command implementation")
            {
                return CmdResult {
                    completed: true,
                    exit_code: Some(-1),
                    output: result.output,
                    error: Some("system service unavailable".to_owned()),
                };
            }
        }
        result
    }
}

#[cfg(unix)]
impl SystemExecutor for AndroidExecutor {
    fn backend(&self) -> BackendKind {
        self.backend
    }

    fn cmd(
        &self,
        service: &str,
        args: &[String],
        timeout_secs: u64,
        max_output: usize,
        preserve_whitespace: bool,
    ) -> CmdResult {
        self.invoke_cmd(service, args, timeout_secs, max_output, preserve_whitespace)
    }

    fn dump(
        &self,
        service: &str,
        args: &[String],
        timeout_secs: u64,
        max_output: usize,
    ) -> CmdResult {
        let mut full_args = vec![service.to_owned()];
        full_args.extend(args.iter().cloned());
        let result = self.run_process(
            "/system/bin/dumpsys",
            &full_args,
            Duration::from_secs(timeout_secs.max(1)),
            max_output,
            false,
        );
        if result.ok() {
            let lower = result.output.to_ascii_lowercase();
            if lower.contains("can't find service")
                || lower.contains("unknown service")
                || lower.contains("no shell command implementation")
            {
                return CmdResult {
                    completed: true,
                    exit_code: Some(-1),
                    output: result.output,
                    error: Some("dump service unavailable".to_owned()),
                };
            }
        }
        result
    }

    fn read_file(&self, path: &str) -> Result<String, String> {
        std::fs::read_to_string(path).map_err(|error| error.to_string())
    }

    fn send_event(&self, event: &str, title: &str, body: &str) -> Result<(), String> {
        let token = self.notify_token.read().unwrap().clone();
        if token.is_empty() {
            return Err("notification token is not configured".to_owned());
        }
        let action = format!("{}.HFC_EVENT", self.package_name);
        let component = format!(
            "{pkg}/{pkg}.core.NotificationReceiver",
            pkg = self.package_name
        );
        let args: Vec<String> = vec![
            "broadcast".to_owned(),
            "--user".to_owned(),
            "0".to_owned(),
            "--receiver-foreground".to_owned(),
            "-a".to_owned(),
            action,
            "-n".to_owned(),
            component,
            "--es".to_owned(),
            "token".to_owned(),
            token,
            "--es".to_owned(),
            "event".to_owned(),
            event.to_owned(),
            "--es".to_owned(),
            "title".to_owned(),
            title.to_owned(),
            "--es".to_owned(),
            "body".to_owned(),
            body.to_owned(),
        ];
        let result = self.run_process(
            "/system/bin/am",
            &args,
            Duration::from_secs(10),
            8 * 1024,
            false,
        );
        if result.ok() && !result.output.contains("Error:") {
            Ok(())
        } else {
            Err(format!("notification broadcast: {}", result.summary()))
        }
    }

    fn set_event_token(&self, token: &str) {
        *self.notify_token.write().unwrap() = token.to_owned();
    }
}

#[cfg(unix)]
fn read_bounded(path: &std::path::Path, max_output: usize) -> std::io::Result<String> {
    use std::io::Read;
    let file = std::fs::File::open(path)?;
    let mut bytes = Vec::with_capacity(max_output.min(64 * 1024));
    file.take(max_output as u64).read_to_end(&mut bytes)?;
    let mut output = String::from_utf8_lossy(&bytes).into_owned();
    if bytes.len() >= max_output {
        output.push_str("\n[output truncated]");
    }
    Ok(output)
}

#[cfg(not(unix))]
pub struct AndroidExecutor;

#[cfg(not(unix))]
impl AndroidExecutor {
    pub fn new(
        _backend: BackendKind,
        _runtime_dir: impl Into<std::path::PathBuf>,
        _package_name: impl Into<String>,
        _notify_token: impl Into<String>,
    ) -> Result<Arc<Self>, String> {
        Err("AndroidExecutor is only supported on Unix targets".to_owned())
    }
}

#[cfg(not(unix))]
impl SystemExecutor for AndroidExecutor {
    fn backend(&self) -> BackendKind {
        BackendKind::Root
    }
    fn cmd(&self, _: &str, _: &[String], _: u64, _: usize, _: bool) -> CmdResult {
        CmdResult::failure("unsupported host")
    }
    fn dump(&self, _: &str, _: &[String], _: u64, _: usize) -> CmdResult {
        CmdResult::failure("unsupported host")
    }
    fn read_file(&self, _: &str) -> Result<String, String> {
        Err("unsupported host".to_owned())
    }
    fn send_event(&self, _: &str, _: &str, _: &str) -> Result<(), String> {
        Err("unsupported host".to_owned())
    }
    fn set_event_token(&self, _: &str) {}
}
