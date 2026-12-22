use hfc_core::engine::{now_ms, Engine, EngineOptions};
use hfc_core::platform::BackendKind;
use std::fs;
use std::io::{BufRead, BufReader, Read, Write};
use std::os::fd::AsRawFd;
use std::os::unix::fs::{FileTypeExt, PermissionsExt};
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::Arc;
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

const DEFAULT_STATE_DIR: &str = "/data/adb/hyperos-fcm-fix";
const DEFAULT_PACKAGE: &str = "io.github.hcen229.hyperosfcmfix";
const MAX_REQUEST_BYTES: usize = 1_048_576;

#[derive(Default)]
struct Args {
    serve: bool,
    stop: bool,
    daemonize: bool,
    socket: Option<PathBuf>,
    state_dir: Option<PathBuf>,
    runtime_dir: Option<PathBuf>,
    client_uid: Option<u32>,
    package: Option<String>,
    token: Option<String>,
    version: Option<String>,
}

fn parse_args() -> Result<Args, String> {
    let mut args = Args::default();
    let mut iter = std::env::args().skip(1);
    while let Some(flag) = iter.next() {
        let mut value = |name: &str| -> Result<String, String> {
            iter.next()
                .ok_or_else(|| format!("missing value for {name}"))
        };
        match flag.as_str() {
            "--serve" => args.serve = true,
            "--stop" => args.stop = true,
            "--daemonize" => args.daemonize = true,
            "--socket" => args.socket = Some(PathBuf::from(value("--socket")?)),
            "--state-dir" => args.state_dir = Some(PathBuf::from(value("--state-dir")?)),
            "--runtime-dir" => args.runtime_dir = Some(PathBuf::from(value("--runtime-dir")?)),
            "--client-uid" => {
                args.client_uid = Some(
                    value("--client-uid")?
                        .parse::<u32>()
                        .map_err(|_| "--client-uid must be an unsigned integer".to_owned())?,
                );
            }
            "--package" => args.package = Some(value("--package")?),
            "--token" => args.token = Some(value("--token")?),
            "--version" => args.version = Some(value("--version")?),
            "-h" | "--help" => {
                println!(
                    "hfc-daemon --serve|--stop [--daemonize] --socket PATH --state-dir DIR \
                     --client-uid UID --package PACKAGE --token TOKEN [--version VERSION]"
                );
                std::process::exit(0);
            }
            other => return Err(format!("unknown argument: {other}")),
        }
    }
    Ok(args)
}

fn main() {
    let args = match parse_args() {
        Ok(args) => args,
        Err(error) => {
            eprintln!("{error}");
            std::process::exit(2);
        }
    };
    if args.stop {
        match stop_existing(&resolve_state_dir(&args)) {
            Ok(message) => {
                println!("{message}");
                std::process::exit(0);
            }
            Err(error) => {
                eprintln!("{error}");
                std::process::exit(1);
            }
        }
    }
    if !args.serve {
        eprintln!("expected --serve or --stop");
        std::process::exit(2);
    }
    unsafe {
        if libc::geteuid() != 0 {
            eprintln!("hfc-daemon must be started with root privileges");
            std::process::exit(1);
        }
    }
    if args.daemonize {
        daemonize(args);
    } else {
        match run_server(args, None) {
            Ok(()) => {}
            Err(error) => {
                eprintln!("{error}");
                std::process::exit(1);
            }
        }
    }
}

fn resolve_state_dir(args: &Args) -> PathBuf {
    args.state_dir
        .clone()
        .unwrap_or_else(|| PathBuf::from(DEFAULT_STATE_DIR))
}

fn pid_path(state_dir: &Path) -> PathBuf {
    state_dir.join("daemon.pid")
}

fn stop_existing(state_dir: &Path) -> Result<String, String> {
    let path = pid_path(state_dir);
    let Ok(text) = fs::read_to_string(&path) else {
        return Ok("daemon was not running".to_owned());
    };
    let Ok(pid) = text.trim().parse::<i32>() else {
        let _ = fs::remove_file(&path);
        return Ok("removed invalid stale pidfile".to_owned());
    };
    if pid <= 1 {
        let _ = fs::remove_file(&path);
        return Ok("removed invalid stale pidfile".to_owned());
    }
    let cmdline = fs::read(format!("/proc/{pid}/cmdline")).unwrap_or_default();
    let cmdline = String::from_utf8_lossy(&cmdline);
    if !cmdline.contains("hfc_daemon") && !cmdline.contains("hfc-daemon") {
        let _ = fs::remove_file(&path);
        return Ok("stale pidfile did not reference hfc-daemon".to_owned());
    }
    unsafe {
        libc::kill(pid, libc::SIGTERM);
    }
    let started = Instant::now();
    while started.elapsed() < Duration::from_secs(5) {
        if !Path::new(&format!("/proc/{pid}")).exists() {
            let _ = fs::remove_file(&path);
            return Ok(format!("stopped daemon pid {pid}"));
        }
        std::thread::sleep(Duration::from_millis(50));
    }
    unsafe {
        libc::kill(pid, libc::SIGKILL);
    }
    let _ = fs::remove_file(&path);
    Ok(format!("force-stopped daemon pid {pid}"))
}

#[cfg(target_os = "android")]
fn daemonize(mut args: Args) -> ! {
    let mut fds = [0i32; 2];
    if unsafe { libc::pipe(fds.as_mut_ptr()) } != 0 {
        eprintln!("pipe failed");
        std::process::exit(1);
    }
    let read_fd = fds[0];
    let write_fd = fds[1];
    let pid = unsafe { libc::fork() };
    if pid < 0 {
        eprintln!("fork failed");
        std::process::exit(1);
    }
    if pid > 0 {
        unsafe {
            libc::close(write_fd);
        }
        let mut status = [0u8; 1];
        let read = unsafe {
            libc::read(
                read_fd,
                status.as_mut_ptr().cast::<libc::c_void>(),
                status.len(),
            )
        };
        unsafe {
            libc::close(read_fd);
        }
        if read == 1 && status[0] == b'1' {
            std::process::exit(0);
        }
        eprintln!("daemon failed to start");
        std::process::exit(1);
    }
    // Child: create a new session and detach from the su/adb process tree.
    unsafe {
        libc::close(read_fd);
        libc::setsid();
        libc::umask(0o077);
    }
    let _ = std::env::set_current_dir("/");
    redirect_stdio_to_devnull();
    args.daemonize = false;
    match run_server(args, Some(write_fd)) {
        Ok(()) => std::process::exit(0),
        Err(_) => {
            let _ = unsafe {
                libc::write(
                    write_fd,
                    b"0".as_ptr().cast::<libc::c_void>(),
                    1,
                )
            };
            std::process::exit(1);
        }
    }
}

#[cfg(not(target_os = "android"))]
fn daemonize(_args: Args) -> ! {
    eprintln!("--daemonize is only supported on Android");
    std::process::exit(1);
}

fn redirect_stdio_to_devnull() {
    if let Ok(null) = fs::OpenOptions::new()
        .read(true)
        .write(true)
        .open("/dev/null")
    {
        let fd = null.as_raw_fd();
        unsafe {
            libc::dup2(fd, 0);
            libc::dup2(fd, 1);
            libc::dup2(fd, 2);
        }
    }
}

fn make_private_dir(path: &Path) -> Result<(), String> {
    fs::create_dir_all(path).map_err(|error| format!("create {}: {error}", path.display()))?;
    fs::set_permissions(path, fs::Permissions::from_mode(0o700))
        .map_err(|error| format!("chmod {}: {error}", path.display()))
}

fn run_server(args: Args, ready_fd: Option<i32>) -> Result<(), String> {
    let state_dir = resolve_state_dir(&args);
    let runtime_dir = args
        .runtime_dir
        .clone()
        .unwrap_or_else(|| state_dir.join("runtime"));
    let socket_path = args
        .socket
        .clone()
        .ok_or_else(|| "--socket is required".to_owned())?;
    let client_uid = args
        .client_uid
        .ok_or_else(|| "--client-uid is required".to_owned())?;
    let package = args
        .package
        .clone()
        .unwrap_or_else(|| DEFAULT_PACKAGE.to_owned());
    let token = args.token.clone().unwrap_or_default();
    make_private_dir(&state_dir)?;
    make_private_dir(&runtime_dir)?;

    let pid_file = pid_path(&state_dir);
    if let Ok(existing) = fs::read_to_string(&pid_file) {
        if let Ok(existing_pid) = existing.trim().parse::<i32>() {
            if existing_pid > 1 && Path::new(&format!("/proc/{existing_pid}")).exists() {
                return Err(format!("daemon already running with pid {existing_pid}"));
            }
        }
    }
    if let Some(parent) = socket_path.parent() {
        fs::create_dir_all(parent).map_err(|error| format!("create socket parent: {error}"))?;
    }
    if let Ok(metadata) = fs::symlink_metadata(&socket_path) {
        if metadata.file_type().is_socket() {
            let _ = fs::remove_file(&socket_path);
        } else {
            return Err(format!(
                "refusing to replace non-socket path {}",
                socket_path.display()
            ));
        }
    }
    let listener = UnixListener::bind(&socket_path)
        .map_err(|error| format!("bind {}: {error}", socket_path.display()))?;
    unsafe {
        use std::ffi::CString;
        if let Ok(path) = CString::new(socket_path.to_string_lossy().as_bytes()) {
            if libc::chown(path.as_ptr(), client_uid, client_uid) != 0 {
                let _ = fs::remove_file(&socket_path);
                return Err("chown socket to client failed".to_owned());
            }
        }
    }
    fs::set_permissions(&socket_path, fs::Permissions::from_mode(0o600))
        .map_err(|error| format!("chmod socket: {error}"))?;
    listener
        .set_nonblocking(true)
        .map_err(|error| format!("nonblocking socket: {error}"))?;
    fs::write(&pid_file, format!("{}\n", std::process::id()))
        .map_err(|error| format!("write pidfile: {error}"))?;

    let engine = match Engine::start(EngineOptions {
        backend: BackendKind::Root,
        state_dir: state_dir.clone(),
        runtime_dir,
        package_name: package.clone(),
        notify_token: token,
        version: args.version,
    }) {
        Ok(engine) => engine,
        Err(error) => {
            let _ = fs::remove_file(&socket_path);
            let _ = fs::remove_file(&pid_file);
            return Err(error);
        }
    };
    if let Some(fd) = ready_fd {
        let _ = unsafe { libc::write(fd, b"1".as_ptr().cast::<libc::c_void>(), 1) };
        unsafe {
            libc::close(fd);
        }
    }
    let mut handles: Vec<JoinHandle<()>> = Vec::new();
    let last_install_check = AtomicI64::new(now_ms());
    let check_interval_ms = 20_000i64;
    loop {
        if engine.is_stopped() {
            break;
        }
        let now = now_ms();
        if now - last_install_check.load(Ordering::Relaxed) >= check_interval_ms {
            last_install_check.store(now, Ordering::Relaxed);
            match package_installed_for_uid(&package, client_uid) {
                Some(true) => {}
                Some(false) => {
                    engine.shutdown(false);
                    break;
                }
                None => {}
            }
        }
        match listener.accept() {
            Ok((stream, _)) => {
                let peer_uid = peer_uid(&stream);
                if peer_uid != Some(client_uid) {
                    drop(stream);
                    continue;
                }
                let engine = Arc::clone(&engine);
                match std::thread::Builder::new()
                    .name("hfc-client".to_owned())
                    .spawn(move || handle_client(engine, stream))
                {
                    Ok(handle) => handles.push(handle),
                    Err(_) => {}
                }
                handles.retain(|handle| !handle.is_finished());
            }
            Err(error) if error.kind() == std::io::ErrorKind::WouldBlock => {}
            Err(error) => {
                eprintln!("accept error: {error}");
                std::thread::sleep(Duration::from_millis(50));
            }
        }
        std::thread::sleep(Duration::from_millis(40));
    }
    for handle in handles {
        let _ = handle.join();
    }
    engine.shutdown(false);
    let _ = engine.wait_for_scheduler(Duration::from_secs(2));
    let _ = fs::remove_file(&socket_path);
    if fs::read_to_string(&pid_file)
        .ok()
        .and_then(|value| value.trim().parse::<i32>().ok())
        == Some(std::process::id() as i32)
    {
        let _ = fs::remove_file(&pid_file);
    }
    Ok(())
}

fn handle_client(engine: Arc<Engine>, stream: UnixStream) {
    let _ = stream.set_nonblocking(false);
    let _ = stream.set_read_timeout(Some(Duration::from_secs(30)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(90)));
    let Ok(writer_stream) = stream.try_clone() else {
        return;
    };
    let mut writer = writer_stream;
    let mut reader = BufReader::new(stream);
    loop {
        let mut line = Vec::new();
        let read = reader.by_ref().take((MAX_REQUEST_BYTES + 1) as u64).read_until(b'\n', &mut line);
        let count = match read {
            Ok(0) => break,
            Ok(count) => count,
            Err(_) => break,
        };
        if count > MAX_REQUEST_BYTES {
            let _ = writer.write_all(b"{\"id\":0,\"ok\":false,\"error\":{\"code\":\"too_large\",\"message\":\"request exceeds limit\"}}\n");
            break;
        }
        while line.last() == Some(&b'\n') || line.last() == Some(&b'\r') {
            line.pop();
        }
        if line.is_empty() {
            continue;
        }
        let Ok(text) = String::from_utf8(line) else {
            let _ = writer.write_all(b"{\"id\":0,\"ok\":false,\"error\":{\"code\":\"invalid_utf8\",\"message\":\"request is not UTF-8\"}}\n");
            break;
        };
        let response = engine.handle_request_json(&text);
        if writer.write_all(response.as_bytes()).is_err() || writer.write_all(b"\n").is_err() || writer.flush().is_err() {
            break;
        }
        if text.contains("\"method\":\"shutdown\"") || text.contains("\"method\": \"shutdown\"") {
            break;
        }
    }
}

fn peer_uid(stream: &UnixStream) -> Option<u32> {
    let mut credentials: libc::ucred = unsafe { std::mem::zeroed() };
    let mut length = std::mem::size_of::<libc::ucred>() as libc::socklen_t;
    let result = unsafe {
        libc::getsockopt(
            stream.as_raw_fd(),
            libc::SOL_SOCKET,
            libc::SO_PEERCRED,
            (&mut credentials as *mut libc::ucred).cast::<libc::c_void>(),
            &mut length,
        )
    };
    if result == 0 {
        Some(credentials.uid)
    } else {
        None
    }
}

fn package_installed_for_uid(package: &str, uid: u32) -> Option<bool> {
    let text = fs::read_to_string("/data/system/packages.list").ok()?;
    let mut matched = false;
    for line in text.lines() {
        let mut fields = line.split_whitespace();
        let name = fields.next()?;
        if name != package {
            continue;
        }
        let installed_uid = fields.next()?.parse::<u32>().ok()?;
        matched = installed_uid == uid;
        break;
    }
    Some(matched)
}
