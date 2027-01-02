use serde::{Deserialize, Serialize};
use std::collections::{BTreeSet, HashMap};

pub const GMS_PACKAGE: &str = "com.google.android.gms";
pub const MILLET_SETTING: &str = "MILLET_NO_RESTRICT_APP";
pub const AUROGON_SETTING: &str = "aurogon_enable";
pub const AUROGON_MARKER_ACTION: &str = "__MIUI_POWERKEEPER_AUROGON_V1__";
pub const FCM_RECEIVE_ACTION: &str = "com.google.android.c2dm.intent.RECEIVE";
pub const GAME_ALLOWLIST_SETTING: &str = "com.miui.game.allowlist";
pub const GCM_RECONNECT_ACTION: &str = "com.google.android.intent.action.GCM_RECONNECT";
pub const MIPUSH_REFRESH_ALLOWLIST_ACTION: &str = "com.xiaomi.mipush.REFRESH_WHITE_LIST_ACTION";
pub const DEFAULT_POLL_SECONDS: u64 = 30;
pub const MIN_INTERVAL_MINUTES: u64 = 15;
pub const DEFAULT_INTERVAL_MINUTES: u64 = 60;
pub const RECOVERY_INTERVAL_MINUTES: u64 = 15;
pub const MAX_POLICIES_PER_BATCH: usize = 16;

pub fn valid_package_name(value: &str) -> bool {
    !value.is_empty()
        && value.split('.').all(|part| {
            !part.is_empty()
                && part
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b == b'_')
        })
}

pub fn normalize_poll_seconds(seconds: u64) -> u64 {
    if matches!(seconds, 10 | 15 | 30 | 60 | 120) {
        seconds
    } else {
        DEFAULT_POLL_SECONDS
    }
}

pub fn normalize_interval_minutes(minutes: u64) -> u64 {
    if minutes == 0 {
        0
    } else {
        minutes.max(MIN_INTERVAL_MINUTES)
    }
}

pub fn periodic_enforcement_enabled(minutes: u64) -> bool {
    minutes > 0
}

// ---------------------------------------------------------------------------
// MILLET_NO_RESTRICT_APP
// ---------------------------------------------------------------------------

pub fn parse_millet(raw: Option<&str>) -> Vec<String> {
    let Some(raw) = raw else {
        return Vec::new();
    };
    if raw.trim().is_empty() || raw.trim() == "null" {
        return Vec::new();
    }
    let mut out = Vec::new();
    for part in raw.split(',') {
        let item = part.trim();
        if !item.is_empty() && !out.iter().any(|existing| existing == item) {
            out.push(item.to_owned());
        }
    }
    out
}

pub fn append_gms(raw: Option<&str>) -> Vec<String> {
    let mut existing = parse_millet(raw);
    if !existing.iter().any(|package| package == GMS_PACKAGE) {
        existing.push(GMS_PACKAGE.to_owned());
    }
    existing
}

pub fn serialize_millet(packages: &[String]) -> String {
    packages.join(", ")
}

// ---------------------------------------------------------------------------
// Aurogon broadcast overlay
// ---------------------------------------------------------------------------

fn normalized_setting_value(raw: Option<&str>) -> String {
    let mut value = raw.unwrap_or("");
    if let Some(stripped) = value.strip_suffix('\n') {
        value = stripped;
    }
    if let Some(stripped) = value.strip_suffix('\r') {
        value = stripped;
    }
    if value == "null" {
        String::new()
    } else {
        value.to_owned()
    }
}

fn package_action(token: &str) -> Option<(&str, &str)> {
    let slash = token.find('/')?;
    if slash == 0 || slash + 1 >= token.len() {
        return None;
    }
    Some((&token[..slash], &token[slash + 1..]))
}

fn allows_fcm(action: Option<&str>) -> bool {
    matches!(action, Some("ALL"))
        || action
            .map(|value| value.split(',').any(|part| part == FCM_RECEIVE_ACTION))
            .unwrap_or(false)
}

#[derive(Default)]
struct BroadcastState {
    enabled: bool,
    package_actions: HashMap<String, String>,
}

fn parse_broadcast_state(sections: &[&str]) -> BroadcastState {
    let mut state = BroadcastState {
        enabled: true,
        package_actions: HashMap::new(),
    };
    for section in sections {
        let tokens: Vec<&str> = section.split('#').collect();
        let Some(header) = tokens.first() else {
            continue;
        };
        if !header.starts_with("broadcastctrl:") {
            continue;
        }
        if header.contains("false") {
            state.enabled = false;
        } else if header.contains("true") {
            state.enabled = true;
        }
        for token in tokens.iter().skip(1) {
            if let Some((package, action)) = package_action(token) {
                state
                    .package_actions
                    .insert(package.to_owned(), action.to_owned());
            }
        }
    }
    state
}

fn is_managed_section(section: &str, manager_package: &str) -> bool {
    let mut tokens = section.split('#');
    if !tokens
        .next()
        .map(|header| header.starts_with("broadcastctrl:"))
        .unwrap_or(false)
    {
        return false;
    }
    tokens.any(|token| package_action(token) == Some((manager_package, AUROGON_MARKER_ACTION)))
}

pub fn aurogon_rules_effective(raw: Option<&str>, packages: &[String]) -> bool {
    let normalized = normalized_setting_value(raw);
    let sections: Vec<&str> = normalized.split(';').collect();
    let state = parse_broadcast_state(&sections);
    if !state.enabled {
        return true;
    }
    packages.iter().all(|package| {
        allows_fcm(
            state
                .package_actions
                .get(package)
                .map(String::as_str),
        )
    })
}

pub fn merge_aurogon(
    raw: Option<&str>,
    desired_packages: &[String],
    manager_package: &str,
) -> Result<String, String> {
    if !valid_package_name(manager_package) {
        return Err("Invalid manager package".to_owned());
    }
    if desired_packages.iter().any(|package| !valid_package_name(package)) {
        return Err("Invalid target package".to_owned());
    }
    let normalized = normalized_setting_value(raw);
    let sections: Vec<&str> = if normalized.is_empty() {
        Vec::new()
    } else {
        normalized.split(';').collect()
    };
    let base_sections: Vec<&str> = sections
        .iter()
        .copied()
        .filter(|section| !is_managed_section(section, manager_package))
        .collect();
    let base = parse_broadcast_state(&base_sections);
    if !base.enabled {
        return Ok(base_sections.join(";"));
    }
    let desired: BTreeSet<&String> = desired_packages.iter().collect();
    let mut tokens = vec![format!("{manager_package}/{AUROGON_MARKER_ACTION}")];
    for package in desired {
        let base_action = base.package_actions.get(package).map(String::as_str);
        if allows_fcm(base_action) {
            continue;
        }
        let action = match base_action.map(str::trim).filter(|value| !value.is_empty()) {
            Some(existing) => format!("{existing},{FCM_RECEIVE_ACTION}"),
            None => FCM_RECEIVE_ACTION.to_owned(),
        };
        tokens.push(format!("{package}/{action}"));
    }
    let managed = if tokens.len() > 1 {
        Some(format!("broadcastctrl:true#{}", tokens.join("#")))
    } else {
        None
    };
    let mut result = base_sections
        .into_iter()
        .map(str::to_owned)
        .collect::<Vec<_>>();
    if let Some(managed) = managed {
        result.push(managed);
    }
    Ok(result.join(";"))
}

// ---------------------------------------------------------------------------
// Xiaomi game allowlist / nighttime protection value helpers
// ---------------------------------------------------------------------------

pub fn game_value(raw: Option<&str>) -> String {
    normalized_setting_value(raw)
}

pub fn game_contains_gms(raw: Option<&str>) -> bool {
    game_value(raw).split('_').any(|part| part == GMS_PACKAGE)
}

pub fn game_append_gms(raw: Option<&str>) -> String {
    let current = game_value(raw);
    if game_contains_gms(Some(&current)) {
        return current;
    }
    if current.is_empty() {
        GMS_PACKAGE.to_owned()
    } else {
        format!("{current}_{GMS_PACKAGE}")
    }
}

pub fn game_remove_gms(raw: Option<&str>) -> String {
    game_value(raw)
        .split('_')
        .filter(|part| *part != GMS_PACKAGE)
        .collect::<Vec<_>>()
        .join("_")
}

pub fn game_signal_reload(current: &str) -> Result<String, String> {
    if !game_contains_gms(Some(current)) {
        return Err("Reload requires GMS membership".to_owned());
    }
    if current.ends_with('_') {
        Ok(current[..current.len() - 1].to_owned())
    } else {
        Ok(format!("{current}_"))
    }
}

pub trait NightIo {
    fn read(&mut self) -> Result<String, String>;
    fn write(&mut self, value: &str) -> Result<(), String>;
    fn thaw(&mut self) -> Result<(), String>;
    fn reconnect(&mut self) -> Result<(), String>;
}

#[derive(Debug, Clone)]
pub struct NightResult {
    pub report: String,
    pub action_taken: bool,
    pub failed: bool,
}

impl NightResult {
    fn ok(report: String, action_taken: bool) -> Self {
        Self {
            report,
            action_taken,
            failed: false,
        }
    }

    fn failed(action: &str, error: &str) -> Self {
        Self {
            report: format!("HyperOS 4 nighttime protection: FAILED: {action} ({error})"),
            action_taken: false,
            failed: true,
        }
    }
}

pub struct GameAllowlistProtection {
    enabled: bool,
    reload_pending: bool,
    recovery_pending: bool,
}

impl Default for GameAllowlistProtection {
    fn default() -> Self {
        Self::new()
    }
}

impl GameAllowlistProtection {
    pub fn new() -> Self {
        Self {
            enabled: false,
            reload_pending: false,
            recovery_pending: false,
        }
    }

    pub fn configure<I: NightIo>(
        &mut self,
        io: &mut I,
        enabled: bool,
        remove_gms_on_disable: bool,
    ) -> NightResult {
        if enabled && !self.enabled {
            self.reload_pending = true;
        }
        self.enabled = enabled;
        if enabled {
            return self.maintain(io);
        }
        self.reload_pending = false;
        self.recovery_pending = false;
        if remove_gms_on_disable {
            self.remove_owned_entry(io)
        } else {
            NightResult::ok("HyperOS 4 nighttime protection: disabled".to_owned(), false)
        }
    }

    pub fn maintain<I: NightIo>(&mut self, io: &mut I) -> NightResult {
        if !self.enabled {
            return NightResult::ok("HyperOS 4 nighttime protection: disabled".to_owned(), false);
        }
        let raw = match io.read() {
            Ok(raw) => raw,
            Err(error) => return NightResult::failed("read", &error),
        };
        let current = game_value(Some(&raw));
        let missing = !game_contains_gms(Some(&current));
        let mut action_taken = false;
        if missing || self.reload_pending {
            let candidate = if missing {
                game_append_gms(Some(&current))
            } else {
                match game_signal_reload(&current) {
                    Ok(value) => value,
                    Err(error) => return NightResult::failed("signal reload", &error),
                }
            };
            let stable = match io.read() {
                Ok(value) => value,
                Err(error) => return NightResult::failed("stability read", &error),
            };
            if stable != raw {
                return NightResult::ok(
                    "HyperOS 4 nighttime protection: changed concurrently; deferred".to_owned(),
                    false,
                );
            }
            if let Err(error) = io.write(&candidate) {
                return NightResult::failed("write", &error);
            }
            let verified = match io.read() {
                Ok(value) => value,
                Err(error) => return NightResult::failed("verification read", &error),
            };
            if verified != candidate {
                return NightResult::failed(
                    "verify updated value",
                    "value differs after write; retry needed",
                );
            }
            self.reload_pending = false;
            self.recovery_pending = true;
            action_taken = true;
        }
        if self.recovery_pending {
            if let Err(error) = io.thaw() {
                return NightResult::failed("owner GMS thaw", &error);
            }
            if let Err(error) = io.reconnect() {
                return NightResult::failed("owner GMS reconnect", &error);
            }
            self.recovery_pending = false;
            return NightResult::ok(
                "HyperOS 4 nighttime protection: GMS exempt; owner thaw/reconnect broadcasts sent"
                    .to_owned(),
                true,
            );
        }
        NightResult::ok(
            "HyperOS 4 nighttime protection: GMS present".to_owned(),
            action_taken,
        )
    }

    pub fn prepare_reconnect<I: NightIo>(&mut self, io: &mut I) -> Result<(), String> {
        if self.enabled {
            io.thaw()
        } else {
            Ok(())
        }
    }

    fn remove_owned_entry<I: NightIo>(&mut self, io: &mut I) -> NightResult {
        let raw = match io.read() {
            Ok(raw) => raw,
            Err(error) => return NightResult::failed("read", &error),
        };
        let current = game_value(Some(&raw));
        let candidate = game_remove_gms(Some(&current));
        let missing_key = raw == "null";
        if candidate == current && !missing_key {
            return NightResult::ok(
                "HyperOS 4 nighttime protection: disabled; GMS absent".to_owned(),
                false,
            );
        }
        let stable = match io.read() {
            Ok(value) => value,
            Err(error) => return NightResult::failed("cleanup stability read", &error),
        };
        if stable != raw {
            return NightResult::failed(
                "cleanup",
                "allowlist changed concurrently; retry needed",
            );
        }
        if let Err(error) = io.write(&candidate) {
            return NightResult::failed("cleanup write", &error);
        }
        let verified = match io.read() {
            Ok(value) => value,
            Err(error) => return NightResult::failed("cleanup verification read", &error),
        };
        if game_contains_gms(Some(&verified)) || verified == "null" {
            return NightResult::failed(
                "cleanup verification",
                "entry removal was not confirmed",
            );
        }
        NightResult::ok(
            "HyperOS 4 nighttime protection: disabled; removed app-added GMS, preserved other entries"
                .to_owned(),
            true,
        )
    }
}

// ---------------------------------------------------------------------------
// FCM socket probe
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SocketProbeResult {
    Matched,
    NoMatch,
    Unavailable,
}

pub fn has_established_fcm_socket<'a>(
    mut lines: impl Iterator<Item = &'a str>,
    gms_uid: i32,
) -> bool {
    lines.any(|line| {
        let fields: Vec<&str> = line.split_whitespace().collect();
        if fields.len() <= 7 || fields[3] != "01" {
            return false;
        }
        let Some((_, port_hex)) = fields[2].rsplit_once(':') else {
            return false;
        };
        let Ok(port) = u16::from_str_radix(port_hex, 16) else {
            return false;
        };
        let Ok(uid) = fields[7].parse::<i32>() else {
            return false;
        };
        uid == gms_uid && (5228..=5230).contains(&port)
    })
}

pub fn probe_fcm_socket(gms_uid: i32, files: &[Result<String, String>]) -> SocketProbeResult {
    let mut unavailable = false;
    for contents in files {
        match contents {
            Ok(contents) => {
                if has_established_fcm_socket(contents.lines(), gms_uid) {
                    return SocketProbeResult::Matched;
                }
            }
            Err(_) => unavailable = true,
        }
    }
    if unavailable {
        SocketProbeResult::Unavailable
    } else {
        SocketProbeResult::NoMatch
    }
}

pub fn parse_gcm_service_connected(output: &str) -> Option<bool> {
    let mut saw_client_connected_false = false;
    let mut saw_connected_endpoint = false;
    let mut saw_not_connected = false;
    for raw in output.lines() {
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(value) = line.strip_prefix("Is client connected:") {
            match value.trim().to_ascii_lowercase().as_str() {
                "true" => return Some(true),
                "false" => saw_client_connected_false = true,
                _ => {}
            }
            continue;
        }
        if let Some(value) = line.strip_prefix("connected=") {
            let val = value.trim();
            if !val.is_empty()
                && !val.eq_ignore_ascii_case("null")
                && !val.eq_ignore_ascii_case("none")
                && !val.eq_ignore_ascii_case("false")
            {
                saw_connected_endpoint = true;
            }
            continue;
        }
        if line.eq_ignore_ascii_case("not connected")
            || line.eq_ignore_ascii_case("not connected.")
            || line.starts_with("Not connected")
            || line.eq_ignore_ascii_case("disconnected")
        {
            saw_not_connected = true;
        }
    }
    if saw_client_connected_false {
        Some(false)
    } else if saw_connected_endpoint {
        Some(true)
    } else if saw_not_connected {
        Some(false)
    } else {
        None
    }
}

// ---------------------------------------------------------------------------
// Package manager / user output parsing
// ---------------------------------------------------------------------------

pub fn package_uid(output: &str, package: &str) -> Option<i32> {
    let package_field = format!("package:{package}");
    for line in output.lines() {
        let fields: Vec<&str> = line.split_whitespace().collect();
        if !fields.contains(&package_field.as_str()) {
            continue;
        }
        if let Some(uid) = fields
            .iter()
            .find_map(|field| field.strip_prefix("uid:"))
            .and_then(|value| value.parse::<i32>().ok())
        {
            return Some(uid);
        }
    }
    None
}

pub fn parse_package_list(output: &str) -> BTreeSet<String> {
    let mut packages = BTreeSet::new();
    for raw in output.lines() {
        let line = raw.trim();
        let Some(pkg) = line.strip_prefix("package:") else {
            continue;
        };
        let pkg = pkg.split_whitespace().next().unwrap_or("");
        if valid_package_name(pkg) {
            packages.insert(pkg.to_owned());
        }
    }
    packages
}

pub fn component_query_matches_package(output: &str, package: &str) -> bool {
    let prefix = format!("{package}/");
    output.lines().any(|raw| raw.trim().starts_with(&prefix))
}

pub fn selected_stopped_packages(output: &str, selected: &[String]) -> Vec<String> {
    let selected: BTreeSet<&str> = selected.iter().map(String::as_str).collect();
    let mut result = BTreeSet::new();
    for line in output.lines() {
        let fields: Vec<&str> = line.split_whitespace().collect();
        if !fields.contains(&"stopped=true") {
            continue;
        }
        for field in fields {
            if let Some(package) = field.strip_prefix("package:") {
                if selected.contains(package) {
                    result.insert(package.to_owned());
                }
            }
        }
    }
    result.into_iter().collect()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AndroidUserSelection {
    pub user_id: i32,
    pub name: String,
    pub enabled: bool,
}

pub fn parse_pm_list_users(output: &str) -> Vec<AndroidUserSelection> {
    let mut users: Vec<AndroidUserSelection> = Vec::new();
    for line in output.lines() {
        let Some(start) = line.find("UserInfo{") else {
            continue;
        };
        let body = &line[start + "UserInfo{".len()..];
        let Some(end) = body.find('}') else {
            continue;
        };
        let fields: Vec<&str> = body[..end].splitn(3, ':').collect();
        if fields.len() < 2 {
            continue;
        }
        let Ok(user_id) = fields[0].parse::<i32>() else {
            continue;
        };
        let name = fields[1];
        let name = if name.trim().is_empty() || name == "null" {
            format!("User {user_id}")
        } else {
            name.to_owned()
        };
        if !users.iter().any(|user| user.user_id == user_id) {
            users.push(AndroidUserSelection {
                user_id,
                name,
                enabled: user_id == 0 || user_id == 999,
            });
        }
    }
    users.sort_by_key(|user| user.user_id);
    users
}

/// Merge persisted enabled flags with a newly discovered user list while keeping
/// default-enabled users (owner and XSpace) enabled on first discovery.
pub fn merge_users(
    discovered: Vec<(i32, String)>,
    persisted: &[AndroidUserSelection],
) -> Vec<AndroidUserSelection> {
    let mut unique = std::collections::BTreeMap::new();
    for (user_id, name) in discovered {
        unique.entry(user_id).or_insert(name);
    }
    unique
        .into_iter()
        .map(|(user_id, name)| AndroidUserSelection {
            user_id,
            name,
            enabled: persisted
                .iter()
                .find(|user| user.user_id == user_id)
                .map(|user| user.enabled)
                .unwrap_or(user_id == 0 || user_id == 999),
        })
        .collect()
}

// ---------------------------------------------------------------------------
// App policy and enforcement commands
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum AppDozePolicy {
    #[serde(rename = "unrestricted")]
    Unrestricted,
    #[default]
    #[serde(rename = "default")]
    Default,
    #[serde(rename = "restricted")]
    Restricted,
}

impl AppDozePolicy {
    pub fn code(self) -> i32 {
        match self {
            Self::Unrestricted => 1,
            Self::Default => 2,
            Self::Restricted => 3,
        }
    }

    pub fn from_code(code: i32) -> Self {
        match code {
            1 => Self::Unrestricted,
            3 => Self::Restricted,
            _ => Self::Default,
        }
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Self::Unrestricted => "unrestricted",
            Self::Default => "default",
            Self::Restricted => "restricted",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AppPolicy {
    pub package_name: String,
    pub app_enabled: bool,
    pub aurogon_enabled: bool,
    pub auto_unstop_enabled: bool,
    pub autostart_managed: bool,
    pub autostart_enabled: bool,
    pub doze_managed: bool,
    pub doze_policy: AppDozePolicy,
}

impl Default for AppPolicy {
    fn default() -> Self {
        Self {
            package_name: String::new(),
            app_enabled: false,
            aurogon_enabled: false,
            auto_unstop_enabled: false,
            autostart_managed: false,
            autostart_enabled: false,
            doze_managed: false,
            doze_policy: AppDozePolicy::Default,
        }
    }
}

impl AppPolicy {
    pub fn for_package(package_name: &str) -> Self {
        if package_name == "org.telegram.messenger" {
            Self {
                package_name: package_name.to_owned(),
                app_enabled: true,
                aurogon_enabled: true,
                auto_unstop_enabled: true,
                autostart_managed: true,
                autostart_enabled: true,
                doze_managed: true,
                doze_policy: AppDozePolicy::Default,
            }
        } else {
            Self {
                package_name: package_name.to_owned(),
                ..Self::default()
            }
        }
    }

    pub fn with_app_enabled(&self, enabled: bool, initialize_defaults: bool) -> Self {
        let mut next = self.clone();
        if !enabled {
            next.app_enabled = false;
        } else if initialize_defaults {
            next.app_enabled = true;
            next.aurogon_enabled = true;
            next.auto_unstop_enabled = true;
            next.autostart_managed = true;
            next.autostart_enabled = true;
        } else {
            next.app_enabled = true;
        }
        next
    }

    pub fn app_off_cleanup_policy(&self) -> Option<Self> {
        if self.doze_managed {
            Some(Self {
                package_name: self.package_name.clone(),
                app_enabled: true,
                doze_managed: true,
                doze_policy: AppDozePolicy::Default,
                ..Self::default()
            })
        } else {
            None
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SystemServiceCommand {
    pub service: String,
    pub arguments: Vec<String>,
}

impl SystemServiceCommand {
    pub fn diagnostic(&self) -> String {
        let mut out = format!("cmd {}", self.service);
        for arg in &self.arguments {
            out.push(' ');
            out.push_str(arg);
        }
        out
    }
}

pub const MIUI_BOOT_COMPLETED_OP: &str = "10007";
pub const MIUI_AUTOSTART_OP: &str = "10008";
pub const MIUI_BACKGROUND_START_ACTIVITY_OP: &str = "10021";
pub const MIUI_SERVICE_FOREGROUND_OP: &str = "10023";
pub const MIUI_AUTOSTART_SWITCH_OP: &str = "10053";
pub const RUN_IN_BACKGROUND: &str = "RUN_IN_BACKGROUND";
pub const RUN_ANY_IN_BACKGROUND: &str = "RUN_ANY_IN_BACKGROUND";

pub fn appop(user_id: i32, package: &str, operation: &str, mode: &str) -> SystemServiceCommand {
    SystemServiceCommand {
        service: "appops".to_owned(),
        arguments: vec![
            "set".to_owned(),
            "--user".to_owned(),
            user_id.to_string(),
            package.to_owned(),
            operation.to_owned(),
            mode.to_owned(),
        ],
    }
}

pub fn policy_commands(
    policy: &AppPolicy,
    user_id: i32,
    include_autostart_switch_op: bool,
) -> Result<Vec<SystemServiceCommand>, String> {
    if !valid_package_name(&policy.package_name) {
        return Err("Invalid package name".to_owned());
    }
    if user_id < 0 {
        return Err("Invalid Android user ID".to_owned());
    }
    let mut commands = Vec::new();
    if policy.autostart_managed {
        let mode = if policy.autostart_enabled {
            "allow"
        } else {
            "ignore"
        };
        commands.push(appop(
            user_id,
            &policy.package_name,
            MIUI_AUTOSTART_OP,
            mode,
        ));
        if include_autostart_switch_op {
            commands.push(appop(
                user_id,
                &policy.package_name,
                MIUI_AUTOSTART_SWITCH_OP,
                mode,
            ));
        }
    }
    if policy.doze_managed {
        let mode = if policy.doze_policy == AppDozePolicy::Restricted {
            "ignore"
        } else {
            "allow"
        };
        commands.push(appop(
            user_id,
            &policy.package_name,
            RUN_IN_BACKGROUND,
            mode,
        ));
        commands.push(appop(
            user_id,
            &policy.package_name,
            RUN_ANY_IN_BACKGROUND,
            mode,
        ));
    }
    Ok(commands)
}

pub fn doze_whitelist_command(policy: &AppPolicy) -> Result<Option<SystemServiceCommand>, String> {
    if !valid_package_name(&policy.package_name) {
        return Err("Invalid package name".to_owned());
    }
    if !policy.doze_managed {
        return Ok(None);
    }
    let operation = if policy.doze_policy == AppDozePolicy::Unrestricted {
        "+"
    } else {
        "-"
    };
    Ok(Some(SystemServiceCommand {
        service: "deviceidle".to_owned(),
        arguments: vec![
            "whitelist".to_owned(),
            format!("{operation}{}", policy.package_name),
        ],
    }))
}

pub fn split_policy_batches(policies: &[AppPolicy]) -> Vec<Vec<AppPolicy>> {
    let mut enabled: Vec<&AppPolicy> = policies.iter().filter(|p| p.app_enabled).collect();
    enabled.sort_by(|a, b| a.package_name.cmp(&b.package_name));
    enabled
        .chunks(MAX_POLICIES_PER_BATCH)
        .map(|chunk| chunk.iter().map(|policy| (*policy).clone()).collect())
        .collect()
}

pub fn settings_command(arguments: &[&str]) -> SystemServiceCommand {
    SystemServiceCommand {
        service: "settings".to_owned(),
        arguments: arguments.iter().map(|arg| (*arg).to_owned()).collect(),
    }
}

pub fn package_command(arguments: &[&str]) -> SystemServiceCommand {
    SystemServiceCommand {
        service: "package".to_owned(),
        arguments: arguments.iter().map(|arg| (*arg).to_owned()).collect(),
    }
}

pub fn activity_command(arguments: &[&str]) -> SystemServiceCommand {
    SystemServiceCommand {
        service: "activity".to_owned(),
        arguments: arguments.iter().map(|arg| (*arg).to_owned()).collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn millet_preserves_entries_and_is_idempotent() {
        assert_eq!(parse_millet(None), Vec::<String>::new());
        assert_eq!(parse_millet(Some("null")), Vec::<String>::new());
        assert_eq!(
            parse_millet(Some("com.a, com.b,com.a,, com.c")),
            vec!["com.a", "com.b", "com.c"]
        );
        let parsed = append_gms(Some("com.a, com.b"));
        assert_eq!(parsed, vec!["com.a", "com.b", GMS_PACKAGE]);
        assert_eq!(serialize_millet(&parsed), "com.a, com.b, com.google.android.gms");
        assert_eq!(append_gms(Some(&serialize_millet(&parsed))), parsed);
    }

    #[test]
    fn aurogon_empty_value_gets_narrow_managed_rule() {
        let manager = "io.github.hcen229.hyperosfcmfix";
        let target = vec!["com.example.push".to_owned()];
        let merged = merge_aurogon(None, &target, manager).unwrap();
        assert!(merged.starts_with(&format!("broadcastctrl:true#{manager}/")));
        assert!(merged.contains(&format!("#com.example.push/{FCM_RECEIVE_ACTION}")));
        assert!(aurogon_rules_effective(Some(&merged), &target));
        assert_eq!(merge_aurogon(Some(&merged), &target, manager).unwrap(), merged);
    }

    #[test]
    fn aurogon_preserves_unknown_sections_and_disabled_cloud_flag() {
        let manager = "io.github.hcen229.hyperosfcmfix";
        let target = vec!["com.example.push".to_owned()];
        let original = "extrememode:true;doubleapp:false";
        let merged = merge_aurogon(Some(original), &target, manager).unwrap();
        assert!(merged.starts_with(&format!("{original};")));
        assert_eq!(merge_aurogon(Some(&merged), &target, manager).unwrap(), merged);

        let disabled = "extrememode:true;broadcastctrl:false#com.other/ALL";
        assert_eq!(merge_aurogon(Some(disabled), &target, manager).unwrap(), disabled);
        assert!(aurogon_rules_effective(Some(disabled), &target));
    }

    #[test]
    fn aurogon_disables_only_managed_overlay_and_keeps_existing_actions() {
        let manager = "io.github.hcen229.hyperosfcmfix";
        let target = vec!["com.example.push".to_owned()];
        let enabled = merge_aurogon(None, &target, manager).unwrap();
        let disabled = merge_aurogon(Some(&enabled), &[], manager).unwrap();
        assert!(!disabled.contains("com.example.push"));
        assert!(!aurogon_rules_effective(Some(&disabled), &target));

        let existing = format!("broadcastctrl:true#com.example.push/android.intent.action.BOOT_COMPLETED");
        let merged = merge_aurogon(Some(&existing), &target, manager).unwrap();
        assert!(merged.contains(&format!(
            "com.example.push/android.intent.action.BOOT_COMPLETED,{FCM_RECEIVE_ACTION}"
        )));
        let all = "broadcastctrl:true#com.example.push/ALL";
        assert_eq!(merge_aurogon(Some(all), &target, manager).unwrap(), all);
        let partial = format!("broadcastctrl:true#com.example.push/{FCM_RECEIVE_ACTION}.FAKE");
        let merged = merge_aurogon(Some(&partial), &target, manager).unwrap();
        assert!(merged.contains(&format!("{FCM_RECEIVE_ACTION}.FAKE,{FCM_RECEIVE_ACTION}")));
        assert!(aurogon_rules_effective(Some(&merged), &target));
    }

    #[test]
    fn game_allowlist_uses_exact_underscore_tokens() {
        assert!(!game_contains_gms(Some("null")));
        assert!(!game_contains_gms(Some("com.google.android.gms.extra")));
        assert!(!game_contains_gms(Some(" com.google.android.gms")));
        assert!(game_contains_gms(Some(&format!("com.example.game_{GMS_PACKAGE}_"))));
        assert_eq!(
            game_append_gms(Some("com.example.game")),
            format!("com.example.game_{GMS_PACKAGE}")
        );
        assert_eq!(
            game_remove_gms(Some(&format!("{GMS_PACKAGE}_com.example.game_{GMS_PACKAGE}"))),
            "com.example.game"
        );
        assert_eq!(
            game_append_gms(Some(" com.example.game ")),
            format!(" com.example.game _{GMS_PACKAGE}")
        );
    }

    struct Fixture {
        raw: String,
        events: Vec<&'static str>,
        write_result: Result<(), String>,
        thaw_result: Result<(), String>,
        reconnect_result: Result<(), String>,
        before_read: Box<dyn FnMut(usize, &mut String)>,
        after_write: Box<dyn FnMut(&mut String)>,
    }

    impl Fixture {
        fn new(raw: &str) -> Self {
            Self {
                raw: raw.to_owned(),
                events: Vec::new(),
                write_result: Ok(()),
                thaw_result: Ok(()),
                reconnect_result: Ok(()),
                before_read: Box::new(|_, _| {}),
                after_write: Box::new(|_| {}),
            }
        }
    }

    impl NightIo for Fixture {
        fn read(&mut self) -> Result<String, String> {
            self.events.push("read");
            let mut reads = 0;
            for event in &self.events {
                if *event == "read" {
                    reads += 1;
                }
            }
            (self.before_read)(reads, &mut self.raw);
            Ok(self.raw.clone())
        }
        fn write(&mut self, value: &str) -> Result<(), String> {
            self.events.push("write");
            if self.write_result.is_ok() {
                self.raw = value.to_owned();
            }
            (self.after_write)(&mut self.raw);
            self.write_result.clone()
        }
        fn thaw(&mut self) -> Result<(), String> {
            self.events.push("thaw");
            self.thaw_result.clone()
        }
        fn reconnect(&mut self) -> Result<(), String> {
            self.events.push("reconnect");
            self.reconnect_result.clone()
        }
    }

    #[test]
    fn night_repair_preserves_others_and_sequences_recovery() {
        let mut io = Fixture::new("com.example.game");
        let mut protection = GameAllowlistProtection::new();
        let result = protection.configure(&mut io, true, false);
        assert!(!result.failed);
        assert_eq!(io.raw, format!("com.example.game_{GMS_PACKAGE}"));
        assert_eq!(
            io.events,
            vec!["read", "read", "write", "read", "thaw", "reconnect"]
        );
        io.events.clear();
        assert!(!protection.maintain(&mut io).failed);
        assert!(!protection.configure(&mut io, true, false).failed);
        assert_eq!(io.events, vec!["read", "read"]);
    }

    #[test]
    fn night_disable_removes_only_owned_entry_and_empty_values_are_written() {
        let mut io = Fixture::new("com.example.game");
        let mut protection = GameAllowlistProtection::new();
        protection.configure(&mut io, true, false);
        io.raw = format!("com.example.newgame_{GMS_PACKAGE}_com.example.game");
        let result = protection.configure(&mut io, false, true);
        assert!(!result.failed);
        assert_eq!(io.raw, "com.example.newgame_com.example.game");

        for raw in [GMS_PACKAGE, "null"] {
            let mut io = Fixture::new(raw);
            let mut protection = GameAllowlistProtection::new();
            io.events.clear();
            let result = protection.configure(&mut io, false, true);
            assert!(!result.failed);
            assert_eq!(io.raw, "");
            assert_eq!(io.events, vec!["read", "read", "write", "read"]);
        }
    }

    #[test]
    fn night_concurrent_writer_defers_and_retries() {
        let mut io = Fixture::new("com.example.game");
        io.before_read = Box::new(|reads, raw| {
            if reads == 2 {
                *raw = "com.example.newgame".to_owned();
            }
        });
        let mut protection = GameAllowlistProtection::new();
        let result = protection.configure(&mut io, true, false);
        assert!(!result.failed);
        assert!(!io.events.contains(&"write"));
        io.before_read = Box::new(|_, _| {});
        assert!(!protection.maintain(&mut io).failed);
        assert_eq!(io.raw, format!("com.example.newgame_{GMS_PACKAGE}"));
    }

    #[test]
    fn night_failed_write_or_verify_never_claims_recovery() {
        let mut io = Fixture::new("null");
        io.write_result = Err("denied".to_owned());
        let mut protection = GameAllowlistProtection::new();
        assert!(protection.configure(&mut io, true, false).failed);
        assert!(!io.events.contains(&"thaw"));

        let mut io = Fixture::new("null");
        io.after_write = Box::new(|raw| *raw = String::new());
        let mut protection = GameAllowlistProtection::new();
        assert!(protection.configure(&mut io, true, false).failed);
        assert!(!io.events.contains(&"thaw"));
    }

    #[test]
    fn night_reload_signal_is_not_a_same_value_write_and_retries_recovery() {
        let original = format!("com.example.game_{GMS_PACKAGE}");
        let mut io = Fixture::new(&original);
        io.write_result = Ok(());
        let original_for_closure = original.clone();
        io.after_write = Box::new(move |raw| *raw = original_for_closure.clone());
        let mut protection = GameAllowlistProtection::new();
        // The fixture's after_write overwrites even a successful write.
        assert!(protection.configure(&mut io, true, false).failed);
        assert!(!io.events.contains(&"thaw"));
        io.after_write = Box::new(|_| {});
        assert!(!protection.maintain(&mut io).failed);
        assert_eq!(io.raw, format!("{original}_"));
        assert!(io.events.contains(&"reconnect"));
    }

    #[test]
    fn night_failed_thaw_or_reconnect_is_retried_without_rewrite() {
        let mut io = Fixture::new("null");
        io.thaw_result = Err("unavailable".to_owned());
        let mut protection = GameAllowlistProtection::new();
        assert!(protection.configure(&mut io, true, false).failed);
        assert!(!io.events.contains(&"reconnect"));
        io.events.clear();
        io.thaw_result = Ok(());
        assert!(!protection.maintain(&mut io).failed);
        assert_eq!(io.events, vec!["read", "thaw", "reconnect"]);

        let mut io = Fixture::new("null");
        io.reconnect_result = Err("unavailable".to_owned());
        let mut protection = GameAllowlistProtection::new();
        assert!(protection.configure(&mut io, true, false).failed);
        io.reconnect_result = Ok(());
        io.events.clear();
        assert!(!protection.maintain(&mut io).failed);
        assert_eq!(io.events, vec!["read", "thaw", "reconnect"]);
        io.events.clear();
        protection.prepare_reconnect(&mut io).unwrap();
        assert_eq!(io.events, vec!["thaw"]);
    }

    #[test]
    fn fcm_socket_probe_matches_established_gms_connection_only() {
        let line_ok = "  0: 0100007F:1F90 00000000:146C 01 00000000:00000000 00:00000000 00000000 10234 0 0 2 0 0";
        let line_other_uid = line_ok.replace("10234", "10235");
        let line_other_port = line_ok.replace("146C", "146F");
        let line_closed = line_ok.replace(" 01 ", " 08 ");
        assert!(has_established_fcm_socket([line_ok].into_iter(), 10234));
        assert!(!has_established_fcm_socket([line_other_uid.as_str()].into_iter(), 10234));
        assert!(!has_established_fcm_socket([line_other_port.as_str()].into_iter(), 10234));
        assert!(!has_established_fcm_socket([line_closed.as_str()].into_iter(), 10234));
        assert_eq!(
            probe_fcm_socket(10234, &[Err("no file".to_owned()), Ok(String::new())]),
            SocketProbeResult::Unavailable
        );
        assert_eq!(
            probe_fcm_socket(10234, &[Ok(line_ok.to_owned())]),
            SocketProbeResult::Matched
        );
    }

    #[test]
    fn gcm_service_dump_parser_handles_connected_and_disconnected_states() {
        let connected_dump = "\
SERVICE com.google.android.gms/.gcm.GcmService 7cab88f pid=21261 user=0
  Client:
    DeviceID: 12345
    connected=mtalk.google.com/108.177.98.188,port=443
    Is client connected: true
    12-27 19:03:08.179 net=17: Connecting using McsConnection{type=0, isVpnConnected=true}
";
        assert_eq!(parse_gcm_service_connected(connected_dump), Some(true));

        let disconnected_with_vpn_history = "\
SERVICE com.google.android.gms/.gcm.GcmService 7cab88f pid=21261 user=0
  Client:
    Not connected
    Is client connected: false
    12-27 19:03:08.179 net=17: Connecting using McsConnection{type=0, isVpnConnected=true}
";
        assert_eq!(
            parse_gcm_service_connected(disconnected_with_vpn_history),
            Some(false)
        );

        let endpoint_only = "  Client:\n    connected=mtalk.google.com/142.250.0.188,port=443\n";
        assert_eq!(parse_gcm_service_connected(endpoint_only), Some(true));

        let not_connected_only = "  Client:\n    Not connected.\n";
        assert_eq!(parse_gcm_service_connected(not_connected_only), Some(false));

        assert_eq!(parse_gcm_service_connected("(nothing)"), None);
        assert_eq!(parse_gcm_service_connected(""), None);
    }

    #[test]
    fn package_output_parsers_are_token_exact() {
        let out = "package:com.example.push uid:10123\npackage:com.example.push.other uid:10124\n";
        assert_eq!(package_uid(out, "com.example.push"), Some(10123));
        assert_eq!(package_uid(out, "com.example.pus"), None);

        let stopped = "package:com.example.a stopped=true\npackage:com.example.b stopped=false\npackage:com.example.c stopped=true\n";
        let selected = vec![
            "com.example.a".to_owned(),
            "com.example.b".to_owned(),
            "com.example.missing".to_owned(),
        ];
        assert_eq!(
            selected_stopped_packages(stopped, &selected),
            vec!["com.example.a"]
        );

        let third_party = "package:com.google.android.youtube\npackage:org.telegram.messenger\ninvalid line\n";
        let parsed = parse_package_list(third_party);
        assert!(parsed.contains("com.google.android.youtube"));
        assert!(parsed.contains("org.telegram.messenger"));
        assert_eq!(parsed.len(), 2);

        assert!(component_query_matches_package(
            "com.google.android.youtube/com.google.firebase.iid.FirebaseInstanceIdReceiver\n",
            "com.google.android.youtube"
        ));
        assert!(!component_query_matches_package(
            "No receivers found\n",
            "com.google.android.youtube"
        ));
    }

    #[test]
    fn policy_defaults_and_cleanup_match_upstream() {
        let telegram = AppPolicy::for_package("org.telegram.messenger");
        assert!(telegram.app_enabled && telegram.aurogon_enabled && telegram.doze_managed);
        let fresh = AppPolicy::for_package("com.example.push");
        assert!(!fresh.app_enabled && !fresh.doze_managed);
        let enabled = fresh.with_app_enabled(true, true);
        assert!(enabled.app_enabled && enabled.aurogon_enabled && enabled.auto_unstop_enabled);
        assert!(enabled.autostart_managed && enabled.autostart_enabled && !enabled.doze_managed);
        let disabled = enabled.with_app_enabled(false, false);
        assert!(!disabled.app_enabled && disabled.aurogon_enabled);
        assert_eq!(disabled.with_app_enabled(true, false), {
            let mut expected = disabled.clone();
            expected.app_enabled = true;
            expected
        });

        let cleanup = AppPolicy {
            package_name: "com.example.push".to_owned(),
            autostart_managed: true,
            autostart_enabled: true,
            doze_managed: true,
            doze_policy: AppDozePolicy::Unrestricted,
            ..AppPolicy::default()
        }
        .app_off_cleanup_policy()
        .unwrap();
        assert!(cleanup.doze_managed && cleanup.doze_policy == AppDozePolicy::Default);
        assert!(!cleanup.autostart_managed);
        assert!(AppPolicy::for_package("com.example.push").app_off_cleanup_policy().is_none());
    }

    #[test]
    fn enforcement_command_plan_matches_upstream() {
        let policy = AppPolicy {
            package_name: "com.example.push".to_owned(),
            app_enabled: true,
            autostart_managed: true,
            autostart_enabled: false,
            doze_managed: true,
            doze_policy: AppDozePolicy::Restricted,
            ..AppPolicy::default()
        };
        let commands = policy_commands(&policy, 999, true).unwrap();
        assert_eq!(commands.len(), 4);
        assert_eq!(commands[0].arguments[4], MIUI_AUTOSTART_OP);
        assert_eq!(commands[0].arguments[5], "ignore");
        assert_eq!(commands[1].arguments[4], MIUI_AUTOSTART_SWITCH_OP);
        assert_eq!(commands[2].arguments[4], RUN_IN_BACKGROUND);
        assert_eq!(commands[3].arguments[4], RUN_ANY_IN_BACKGROUND);
        let without_switch = policy_commands(&policy, 0, false).unwrap();
        assert_eq!(without_switch.len(), 3);
        assert!(!without_switch.iter().any(|c| c.arguments.iter().any(|a| a == MIUI_AUTOSTART_SWITCH_OP)));
        assert_eq!(
            doze_whitelist_command(&policy).unwrap().unwrap().arguments,
            vec!["whitelist", "-com.example.push"]
        );
        let mut unrestricted = policy.clone();
        unrestricted.doze_policy = AppDozePolicy::Unrestricted;
        assert_eq!(
            doze_whitelist_command(&unrestricted).unwrap().unwrap().arguments,
            vec!["whitelist", "+com.example.push"]
        );
        assert!(policy_commands(&policy, -1, true).is_err());
        let mut bad = policy.clone();
        bad.package_name = "com.bad;reboot".to_owned();
        assert!(policy_commands(&bad, 0, true).is_err());
    }

    #[test]
    fn intervals_and_batches_match_upstream() {
        assert_eq!(normalize_interval_minutes(0), 0);
        assert!(!periodic_enforcement_enabled(0));
        assert_eq!(normalize_interval_minutes(1), 15);
        assert!(periodic_enforcement_enabled(15));
        assert_eq!(normalize_poll_seconds(10), 10);
        assert_eq!(normalize_poll_seconds(15), 15);
        assert_eq!(normalize_poll_seconds(45), 30);
        assert_eq!(normalize_poll_seconds(120), 120);

        let policies: Vec<AppPolicy> = (0..19)
            .rev()
            .map(|index| AppPolicy {
                package_name: format!("com.example.app{index:02}"),
                app_enabled: index != 18,
                ..AppPolicy::default()
            })
            .collect();
        let batches = split_policy_batches(&policies);
        assert_eq!(batches.len(), 2);
        assert_eq!(batches[0].len(), 16);
        assert_eq!(batches[1].len(), 2);
        assert_eq!(batches[0][0].package_name, "com.example.app00");
        assert_eq!(batches[1][1].package_name, "com.example.app17");
    }
}
