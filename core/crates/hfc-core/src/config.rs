use crate::domain::{
    normalize_interval_minutes, normalize_poll_seconds, periodic_enforcement_enabled,
    valid_package_name, AndroidUserSelection, AppDozePolicy, AppPolicy,
    DEFAULT_INTERVAL_MINUTES, DEFAULT_POLL_SECONDS,
};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

pub const CONFIG_SCHEMA_VERSION: u32 = 1;
pub const DEFAULT_ENABLED_USER_IDS: [i32; 2] = [0, 999];

fn default_schema() -> u32 {
    CONFIG_SCHEMA_VERSION
}
fn default_interval() -> u64 {
    DEFAULT_INTERVAL_MINUTES
}
fn default_poll() -> u64 {
    DEFAULT_POLL_SECONDS
}
fn default_apps() -> BTreeMap<String, AppPolicy> {
    let mut apps = BTreeMap::new();
    let telegram = AppPolicy::for_package("org.telegram.messenger");
    apps.insert(telegram.package_name.clone(), telegram);
    apps
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(default)]
pub struct Config {
    pub schema_version: u32,
    pub enabled: bool,
    pub interval_minutes: u64,
    pub poll_interval_secs: u64,
    pub fcm_reconnect_enabled: bool,
    pub nighttime_protection_enabled: bool,
    /// Ownership is set by the daemon on the first enable. The app may echo it,
    /// but the engine never trusts an incoming value over its own record.
    pub nighttime_gms_preexisting: Option<bool>,
    pub apps: BTreeMap<String, AppPolicy>,
    pub android_users: Vec<AndroidUserSelection>,
    pub notifications_enabled: bool,
    pub auto_protect_new_apps: bool,
}

impl Default for Config {
    fn default() -> Self {
        Self {
            schema_version: default_schema(),
            enabled: true,
            interval_minutes: default_interval(),
            poll_interval_secs: default_poll(),
            fcm_reconnect_enabled: true,
            nighttime_protection_enabled: false,
            nighttime_gms_preexisting: None,
            apps: default_apps(),
            android_users: Vec::new(),
            notifications_enabled: false,
            auto_protect_new_apps: true,
        }
    }
}

impl Config {
    pub fn normalized(mut self) -> Result<Self, String> {
        if self.schema_version == 0 {
            self.schema_version = CONFIG_SCHEMA_VERSION;
        }
        if self.schema_version > CONFIG_SCHEMA_VERSION {
            return Err(format!(
                "Unsupported config schema version {}",
                self.schema_version
            ));
        }
        self.interval_minutes = normalize_interval_minutes(self.interval_minutes);
        self.poll_interval_secs = normalize_poll_seconds(self.poll_interval_secs);
        for (package, policy) in self.apps.iter_mut() {
            if !valid_package_name(package) {
                return Err(format!("Invalid package name in config: {package}"));
            }
            policy.package_name = package.clone();
        }
        let mut users = BTreeMap::new();
        for mut user in self.android_users.drain(..) {
            if user.user_id < 0 {
                return Err(format!("Invalid Android user id: {}", user.user_id));
            }
            if user.name.trim().is_empty() {
                user.name = format!("User {}", user.user_id);
            }
            users.insert(user.user_id, user);
        }
        self.android_users = users.into_values().collect();
        Ok(self)
    }

    pub fn enabled_app_policies(&self) -> Vec<&AppPolicy> {
        let mut policies: Vec<&AppPolicy> = self.apps.values().filter(|p| p.app_enabled).collect();
        policies.sort_by(|a, b| a.package_name.cmp(&b.package_name));
        policies
    }

    pub fn aurogon_packages(&self) -> Vec<String> {
        let mut out: Vec<String> = self
            .apps
            .values()
            .filter(|p| p.app_enabled && p.aurogon_enabled)
            .map(|p| p.package_name.clone())
            .collect();
        out.sort();
        out.dedup();
        out
    }

    pub fn auto_unstop_packages(&self) -> Vec<String> {
        let mut out: Vec<String> = self
            .apps
            .values()
            .filter(|p| p.app_enabled && p.auto_unstop_enabled)
            .map(|p| p.package_name.clone())
            .collect();
        out.sort();
        out.dedup();
        out
    }

    pub fn enabled_user_ids(&self) -> Vec<i32> {
        if self.android_users.is_empty() {
            return DEFAULT_ENABLED_USER_IDS.to_vec();
        }
        let mut ids: Vec<i32> = self
            .android_users
            .iter()
            .filter(|user| user.enabled)
            .map(|user| user.user_id)
            .collect();
        ids.sort();
        ids.dedup();
        ids
    }

    pub fn periodic_enforcement_enabled(&self) -> bool {
        periodic_enforcement_enabled(self.interval_minutes)
    }

    pub fn policy_for(&self, package: &str) -> AppPolicy {
        self.apps
            .get(package)
            .cloned()
            .unwrap_or_else(|| AppPolicy::for_package(package))
    }
}

pub fn encode_app_policy(policy: &AppPolicy) -> String {
    [
        policy.package_name.clone(),
        if policy.app_enabled { "1" } else { "0" }.to_owned(),
        if policy.aurogon_enabled { "1" } else { "0" }.to_owned(),
        if policy.auto_unstop_enabled { "1" } else { "0" }.to_owned(),
        if policy.autostart_managed { "1" } else { "0" }.to_owned(),
        if policy.autostart_enabled { "1" } else { "0" }.to_owned(),
        if policy.doze_managed { "1" } else { "0" }.to_owned(),
        policy.doze_policy.as_str().to_owned(),
    ]
    .join("|")
}

pub fn decode_app_policy(encoded: &str) -> Option<AppPolicy> {
    let fields: Vec<&str> = encoded.split('|').collect();
    if fields.len() != 8 || !valid_package_name(fields[0]) {
        return None;
    }
    let bit = |value: &str| match value {
        "0" => Some(false),
        "1" => Some(true),
        _ => None,
    };
    Some(AppPolicy {
        package_name: fields[0].to_owned(),
        app_enabled: bit(fields[1])?,
        aurogon_enabled: bit(fields[2])?,
        auto_unstop_enabled: bit(fields[3])?,
        autostart_managed: bit(fields[4])?,
        autostart_enabled: bit(fields[5])?,
        doze_managed: bit(fields[6])?,
        doze_policy: match fields[7] {
            "unrestricted" => AppDozePolicy::Unrestricted,
            "default" => AppDozePolicy::Default,
            "restricted" => AppDozePolicy::Restricted,
            _ => AppDozePolicy::Default,
        },
    })
}

pub fn decode_legacy_app_policy(encoded: &str) -> Option<AppPolicy> {
    let fields: Vec<&str> = encoded.split('|').collect();
    if (fields.len() != 8 && fields.len() != 9) || !valid_package_name(fields[0]) {
        return None;
    }
    let has_auto_unstop = fields.len() == 9;
    let bit = |value: &str| match value {
        "0" => Some(false),
        "1" => Some(true),
        _ => None,
    };
    let app_enabled = bit(fields[1])?;
    let aurogon_enabled = bit(fields[2])?;
    let auto_unstop_enabled = if has_auto_unstop {
        bit(fields[3])?
    } else {
        app_enabled
    };
    let offset = if has_auto_unstop { 4 } else { 3 };
    let autostart_managed = bit(fields[offset])?;
    let autostart_enabled = bit(fields[offset + 1])?;
    let doze_managed = bit(fields[offset + 2])?;
    let doze_policy = match fields[offset + 3] {
        "unrestricted" => AppDozePolicy::Unrestricted,
        "default" => AppDozePolicy::Default,
        "restricted" => AppDozePolicy::Restricted,
        _ => AppDozePolicy::Default,
    };
    // The legacy periodic flag is deliberately ignored.
    let _ = bit(fields[offset + 4])?;
    Some(AppPolicy {
        package_name: fields[0].to_owned(),
        app_enabled,
        aurogon_enabled,
        auto_unstop_enabled,
        autostart_managed,
        autostart_enabled,
        doze_managed,
        doze_policy,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::domain::MIN_INTERVAL_MINUTES;

    #[test]
    fn defaults_match_upstream() {
        let config = Config::default();
        assert!(config.enabled);
        assert_eq!(config.interval_minutes, 60);
        assert_eq!(config.poll_interval_secs, 30);
        assert!(config.fcm_reconnect_enabled);
        assert!(!config.nighttime_protection_enabled);
        assert!(!config.notifications_enabled);
        assert_eq!(config.enabled_user_ids(), vec![0, 999]);
        let telegram = config.policy_for("org.telegram.messenger");
        assert!(telegram.app_enabled);
        assert!(telegram.doze_managed);
        assert_eq!(telegram.doze_policy, AppDozePolicy::Default);
        assert_eq!(
            config.policy_for("com.example.push"),
            AppPolicy::for_package("com.example.push")
        );
    }

    #[test]
    fn normalization_enforces_intervals_and_packages() {
        let mut config = Config::default();
        config.schema_version = 0;
        config.interval_minutes = 3;
        config.poll_interval_secs = 17;
        config.android_users = vec![
            AndroidUserSelection {
                user_id: 999,
                name: "".to_owned(),
                enabled: false,
            },
            AndroidUserSelection {
                user_id: 0,
                name: "Owner".to_owned(),
                enabled: true,
            },
        ];
        let normalized = config.normalized().unwrap();
        assert_eq!(normalized.schema_version, 1);
        assert_eq!(normalized.interval_minutes, MIN_INTERVAL_MINUTES);
        assert_eq!(normalized.poll_interval_secs, 30);
        assert_eq!(normalized.enabled_user_ids(), vec![0]);
        assert_eq!(normalized.android_users[0].user_id, 0);
        assert_eq!(normalized.android_users[1].name, "User 999");

        let mut bad = Config::default();
        bad.apps.insert(
            "com.bad;reboot".to_owned(),
            AppPolicy::default(),
        );
        assert!(bad.normalized().is_err());

        let mut future = Config::default();
        future.schema_version = 99;
        assert!(future.normalized().is_err());
    }

    #[test]
    fn app_policy_codec_preserves_controls() {
        let policy = AppPolicy {
            package_name: "com.example.push".to_owned(),
            app_enabled: true,
            aurogon_enabled: true,
            auto_unstop_enabled: true,
            autostart_managed: true,
            autostart_enabled: false,
            doze_managed: true,
            doze_policy: AppDozePolicy::Restricted,
        };
        let encoded = encode_app_policy(&policy);
        assert_eq!(encoded.split('|').count(), 8);
        assert_eq!(decode_app_policy(&encoded), Some(policy));
    }

    #[test]
    fn legacy_policy_decoder_handles_both_versions() {
        let nine = decode_legacy_app_policy("com.example.push|1|1|1|1|0|1|restricted|0").unwrap();
        assert_eq!(nine.doze_policy, AppDozePolicy::Restricted);
        assert!(nine.auto_unstop_enabled && nine.autostart_managed && !nine.autostart_enabled);
        let eight = decode_legacy_app_policy("com.example.push|1|1|1|0|1|default|1").unwrap();
        assert!(eight.app_enabled && eight.aurogon_enabled && eight.auto_unstop_enabled);
        assert!(eight.autostart_managed && !eight.autostart_enabled && eight.doze_managed);
        assert!(decode_legacy_app_policy("com.example.push|1|1|1|default|default|1").is_none());
    }

    #[test]
    fn config_json_round_trip_is_stable() {
        let mut config = Config::default();
        config.notifications_enabled = true;
        config.poll_interval_secs = 120;
        let json = serde_json::to_string(&config).unwrap();
        let decoded: Config = serde_json::from_str(&json).unwrap();
        assert_eq!(decoded, config);
    }
}
