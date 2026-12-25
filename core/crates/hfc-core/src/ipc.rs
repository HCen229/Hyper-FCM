use crate::config::Config;
use serde::{Deserialize, Serialize};
use serde_json::Value;

pub const PROTOCOL_VERSION: u32 = 1;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LogEntry {
    pub ts_ms: i64,
    pub level: String,
    pub tag: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Status {
    pub protocol: u32,
    pub version: String,
    pub backend: String,
    pub package_name: String,
    pub running: bool,
    pub busy: bool,
    pub generation: u64,
    pub config: Config,
    pub last_run_ms: Option<i64>,
    pub last_run_trigger: String,
    pub last_ok: Option<bool>,
    pub last_report: String,
    pub last_error: Option<String>,
    pub next_poll_ms: Option<i64>,
    pub next_recovery_ms: Option<i64>,
    pub next_enforcement_ms: Option<i64>,
    pub gms_present: Option<bool>,
    #[serde(default)]
    pub fcm_connected: Option<bool>,
    pub aurogon_effective: Option<bool>,
    pub nighttime_present: Option<bool>,
    pub notification_delivery: String,
    pub log_count: usize,
    pub uptime_seconds: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ApiError {
    pub code: String,
    pub message: String,
}

impl ApiError {
    pub fn new(code: &str, message: impl Into<String>) -> Self {
        Self {
            code: code.to_owned(),
            message: message.into(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Request {
    #[serde(default)]
    pub id: u64,
    pub method: String,
    #[serde(default)]
    pub params: Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Response {
    pub id: u64,
    pub ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub result: Option<Value>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<ApiError>,
}

impl Response {
    pub fn ok(id: u64, result: impl Serialize) -> Self {
        match serde_json::to_value(result) {
            Ok(value) => Self {
                id,
                ok: true,
                result: Some(value),
                error: None,
            },
            Err(error) => Self::err(id, "serialize_failed", error.to_string()),
        }
    }

    pub fn err(id: u64, code: &str, message: impl Into<String>) -> Self {
        Self {
            id,
            ok: false,
            result: None,
            error: Some(ApiError::new(code, message)),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReplaceConfigParams {
    pub config: Config,
    #[serde(default)]
    pub expected_generation: Option<u64>,
    #[serde(default = "default_true")]
    pub apply: bool,
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ShutdownParams {
    #[serde(default)]
    pub cleanup: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GetLogsParams {
    #[serde(default = "default_log_limit")]
    pub limit: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SetNotifyTokenParams {
    pub token: String,
}

fn default_log_limit() -> usize {
    200
}
