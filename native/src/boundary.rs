//! Closed, typed boundary between Kotlin and the in-process Codex client.
//!
//! The Android side can choose only the eight operations below. It cannot
//! submit a JSON-RPC method, request id, token, shell command, plugin, MCP
//! server, or arbitrary protocol payload.

use serde::Serialize;
use serde_json::Value;
use std::fmt;
use std::path::PathBuf;
use std::sync::OnceLock;

use codex_app_server_protocol::{RateLimitSnapshot, RateLimitWindow};

use crate::runtime::RuntimeController;
use crate::{UPSTREAM_COMMIT, UPSTREAM_TAG};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Method {
    Start,
    BeginDeviceLogin,
    PollLogin,
    ReadRateLimits,
    ReadUsage,
    ReadModels,
    Logout,
    Shutdown,
}

pub const ALLOWED_METHODS: &[&str] = &[
    "start",
    "beginDeviceLogin",
    "pollLogin",
    "readRateLimits",
    "readUsage",
    "readModels",
    "logout",
    "shutdown",
];

impl Method {
    pub fn parse(method: &str) -> Result<Self, ErrorCode> {
        match method {
            "start" => Ok(Self::Start),
            "beginDeviceLogin" => Ok(Self::BeginDeviceLogin),
            "pollLogin" => Ok(Self::PollLogin),
            "readRateLimits" => Ok(Self::ReadRateLimits),
            "readUsage" => Ok(Self::ReadUsage),
            "readModels" => Ok(Self::ReadModels),
            "logout" => Ok(Self::Logout),
            "shutdown" => Ok(Self::Shutdown),
            _ => Err(ErrorCode::MethodNotAllowed),
        }
    }
}

/// Stable, non-secret error classes exposed through JSON/JNI.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ErrorCode {
    InvalidJson,
    InvalidRequest,
    SecretFieldRejected,
    MethodNotAllowed,
    NotReady,
    AlreadyShutdown,
    RuntimeUnavailable,
    LoginInProgress,
    LoginFailed,
    LoginStartTransport,
    LoginStartTls,
    LoginStartTlsRevoked,
    LoginStartDns,
    LoginStartNotSupported,
    LoginStartServer,
    LoginStartHttp4xx,
    LoginStartHttp5xx,
    LoginStartRateLimited,
    LoginStartDeserialize,
    LoginStartTimeout,
    LoginTimeout,
    RateLimitsAuthRequired,
    RateLimitsBackend,
    RateLimitsHttp401,
    RateLimitsHttp403,
    RateLimitsHttp429,
    RateLimitsHttp4xx,
    RateLimitsHttp5xx,
    RateLimitsEmpty,
    RateLimitsServer,
    RateLimitsTransport,
    RateLimitsTimeout,
    RateLimitsDeserialize,
    RateLimitsUnavailable,
    LogoutFailed,
    JniError,
}

impl ErrorCode {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::InvalidJson => "INVALID_JSON",
            Self::InvalidRequest => "INVALID_REQUEST",
            Self::SecretFieldRejected => "SECRET_FIELD_REJECTED",
            Self::MethodNotAllowed => "METHOD_NOT_ALLOWED",
            Self::NotReady => "NOT_READY",
            Self::AlreadyShutdown => "ALREADY_SHUTDOWN",
            Self::RuntimeUnavailable => "RUNTIME_UNAVAILABLE",
            Self::LoginInProgress => "LOGIN_IN_PROGRESS",
            Self::LoginFailed => "LOGIN_FAILED",
            Self::LoginStartTransport => "LOGIN_START_TRANSPORT",
            Self::LoginStartTls => "LOGIN_START_TLS",
            Self::LoginStartTlsRevoked => "LOGIN_START_TLS_REVOKED",
            Self::LoginStartDns => "LOGIN_START_DNS",
            Self::LoginStartNotSupported => "LOGIN_START_NOT_SUPPORTED",
            Self::LoginStartServer => "LOGIN_START_SERVER",
            Self::LoginStartHttp4xx => "LOGIN_START_HTTP_4XX",
            Self::LoginStartHttp5xx => "LOGIN_START_HTTP_5XX",
            Self::LoginStartRateLimited => "LOGIN_START_RATE_LIMITED",
            Self::LoginStartDeserialize => "LOGIN_START_DESERIALIZE",
            Self::LoginStartTimeout => "LOGIN_START_TIMEOUT",
            Self::LoginTimeout => "LOGIN_TIMEOUT",
            Self::RateLimitsAuthRequired => "RATE_LIMITS_AUTH_REQUIRED",
            Self::RateLimitsBackend => "RATE_LIMITS_BACKEND",
            Self::RateLimitsHttp401 => "RATE_LIMITS_HTTP_401",
            Self::RateLimitsHttp403 => "RATE_LIMITS_HTTP_403",
            Self::RateLimitsHttp429 => "RATE_LIMITS_HTTP_429",
            Self::RateLimitsHttp4xx => "RATE_LIMITS_HTTP_4XX",
            Self::RateLimitsHttp5xx => "RATE_LIMITS_HTTP_5XX",
            Self::RateLimitsEmpty => "RATE_LIMITS_EMPTY",
            Self::RateLimitsServer => "RATE_LIMITS_SERVER",
            Self::RateLimitsTransport => "RATE_LIMITS_TRANSPORT",
            Self::RateLimitsTimeout => "RATE_LIMITS_TIMEOUT",
            Self::RateLimitsDeserialize => "RATE_LIMITS_DESERIALIZE",
            Self::RateLimitsUnavailable => "RATE_LIMITS_UNAVAILABLE",
            Self::LogoutFailed => "LOGOUT_FAILED",
            Self::JniError => "JNI_ERROR",
        }
    }
}

impl fmt::Display for ErrorCode {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

#[derive(Debug, Serialize)]
struct ErrorBody {
    code: &'static str,
    message: &'static str,
}

#[derive(Debug, Serialize)]
struct Response<'a, T: Serialize> {
    ok: bool,
    method: &'a str,
    #[serde(skip_serializing_if = "Option::is_none")]
    result: Option<T>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error: Option<ErrorBody>,
}

#[derive(Debug, Serialize)]
struct Metadata {
    implementation: &'static str,
    upstream_tag: &'static str,
    upstream_commit: &'static str,
    telemetry: bool,
    plugins: bool,
    mcp: bool,
    shell: bool,
    auth_refresh_supported: bool,
}

#[derive(Debug, Serialize)]
pub(crate) struct StartResult {
    status: &'static str,
    metadata: Metadata,
}

impl StartResult {
    pub(crate) const fn ready() -> Self {
        Self {
            status: "ready",
            metadata: Metadata {
                implementation: "codex-in-process",
                upstream_tag: UPSTREAM_TAG,
                upstream_commit: UPSTREAM_COMMIT,
                telemetry: false,
                plugins: false,
                mcp: false,
                shell: false,
                // Explicit forced auth refresh is not exposed through this
                // boundary; AuthManager proactive refresh remains internal.
                auth_refresh_supported: false,
            },
        }
    }
}

#[derive(Debug, Serialize)]
pub(crate) struct LoginResult {
    status: &'static str,
    verification_url: String,
    user_code: String,
}

impl LoginResult {
    pub(crate) fn challenge(verification_url: String, user_code: String) -> Self {
        Self {
            status: "waiting",
            verification_url,
            user_code,
        }
    }
}

#[derive(Debug, Serialize)]
pub(crate) struct RateLimitsResult {
    pub(crate) groups: Vec<Group>,
    pub(crate) plan: Option<codex_protocol::account::PlanType>,
    #[serde(rename = "resetCount")]
    reset_count: Option<i64>,
    #[serde(rename = "resetExpiresAt")]
    reset_expires_at: Option<i64>,
    auth_refresh_observed: bool,
}
#[derive(Debug, Serialize)]
pub(crate) struct Group {
    id: String,
    name: Option<String>,
    primary: Option<RateLimitWindow>,
    secondary: Option<RateLimitWindow>,
    credits: Option<codex_app_server_protocol::CreditsSnapshot>,
    blocked: bool,
}

impl RateLimitsResult {
    pub(crate) fn from_response(response: codex_app_server_protocol::GetAccountRateLimitsResponse, observed: bool) -> Self {
        let defaults = response.rate_limits;
        let mut snapshots: Vec<(String, RateLimitSnapshot)> = response.rate_limits_by_limit_id
            .unwrap_or_default().into_iter().collect();
        if snapshots.is_empty() {
            snapshots.push((defaults.limit_id.clone().unwrap_or_else(|| "default".to_string()), defaults));
        }
        snapshots.sort_by(|a,b| (a.0 != "codex", &a.0).cmp(&(b.0 != "codex", &b.0)));
        let plan = snapshots.iter().find_map(|(_, s)| s.plan_type);
        let reset_count = response.rate_limit_reset_credits.as_ref().map(|r| r.available_count);
        let reset_expires_at = response.rate_limit_reset_credits
            .and_then(|r| r.credits)
            .and_then(|rows| rows.into_iter().filter_map(|row| row.expires_at).min());
        let groups = snapshots.into_iter().map(|(key, snapshot)| Group {
            id: key,
            name: snapshot.limit_name,
            primary: snapshot.primary,
            secondary: snapshot.secondary,
            credits: snapshot.credits,
            blocked: snapshot.spend_control_reached == Some(true) || snapshot.rate_limit_reached_type.is_some(),
        }).collect();
        Self { groups, plan, reset_count, reset_expires_at, auth_refresh_observed: observed }
    }
}

// Only account-wide counters and day buckets cross JNI. Never pass a thread,
// a login identity, model instructions, or a redeemable reset id to the UI.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct UsageResult {
    pub summary: codex_app_server_protocol::AccountTokenUsageSummary,
    pub daily_usage_buckets: Option<Vec<codex_app_server_protocol::AccountTokenUsageDailyBucket>>,
}

#[derive(Serialize)]
pub(crate) struct ModelInfo {
    pub name: String,
    pub default: bool,
    pub efforts: Vec<codex_protocol::openai_models::ReasoningEffort>,
}

#[derive(Serialize)]
pub(crate) struct ModelResult {
    pub models: Vec<ModelInfo>,
}

#[derive(Debug, Serialize)]
struct PollResult {
    status: &'static str,
}

#[derive(Debug, Serialize)]
struct EmptyResult {
    status: &'static str,
}

static CONTROLLER: OnceLock<Option<RuntimeController>> = OnceLock::new();

fn controller() -> Result<&'static RuntimeController, ErrorCode> {
    CONTROLLER
        .get_or_init(|| RuntimeController::new().ok())
        .as_ref()
        .ok_or(ErrorCode::RuntimeUnavailable)
}

/// Dispatch an allowlisted operation. `start` accepts exactly
/// `{ "filesDir": "...", "schemaVersion": 1 }`; all other methods accept
/// only `null` or `{}`. No request body is passed to Codex unchanged.
pub fn dispatch_json(method: &str, request_json: &str) -> String {
    let parsed_method = Method::parse(method);
    let method_for_response = if parsed_method.is_ok() {
        method
    } else {
        "unknown"
    };
    let method = match parsed_method {
        Ok(method) => method,
        Err(code) => return error_json(method_for_response, code),
    };
    let value: Value = match serde_json::from_str(request_json) {
        Ok(value) => value,
        Err(_) => return error_json(method_for_response, ErrorCode::InvalidJson),
    };
    if contains_secret_field(&value) {
        return error_json(method_for_response, ErrorCode::SecretFieldRejected);
    }

    if method == Method::Start {
        let Some(files_dir) = parse_start_request(&value) else {
            return error_json(method_for_response, ErrorCode::InvalidRequest);
        };
        return match controller().and_then(|runtime| runtime.start(files_dir).map_err(|e| e.code()))
        {
            Ok(result) => success_json(method_for_response, result),
            Err(code) => error_json(method_for_response, code),
        };
    }
    if !is_empty_request(&value) {
        return error_json(method_for_response, ErrorCode::InvalidRequest);
    }

    let result = match method {
        Method::BeginDeviceLogin => controller()
            .and_then(|runtime| runtime.begin_device_login().map_err(|e| e.code()))
            .map(|result| success_json(method_for_response, result)),
        Method::PollLogin => controller()
            .and_then(|runtime| runtime.poll_login().map_err(|e| e.code()))
            .map(|status| success_json(method_for_response, PollResult { status })),
        Method::ReadRateLimits => controller()
            .and_then(|runtime| runtime.read_rate_limits().map_err(|e| e.code()))
            .map(|result| success_json(method_for_response, result)),
        Method::ReadUsage => controller()
            .and_then(|runtime| runtime.read_usage().map_err(|e| e.code()))
            .map(|result| success_json(method_for_response, result)),
        Method::ReadModels => controller()
            .and_then(|runtime| runtime.read_models().map_err(|e| e.code()))
            .map(|result| success_json(method_for_response, result)),
        Method::Logout => controller()
            .and_then(|runtime| runtime.logout().map_err(|e| e.code()))
            .map(|_| success_json(method_for_response, EmptyResult { status: "ok" })),
        Method::Shutdown => controller()
            .and_then(|runtime| runtime.shutdown().map_err(|e| e.code()))
            .map(|_| success_json(method_for_response, EmptyResult { status: "stopped" })),
        Method::Start => unreachable!("start handled above"),
    };
    result.unwrap_or_else(|code| error_json(method_for_response, code))
}

fn parse_start_request(value: &Value) -> Option<PathBuf> {
    let Value::Object(map) = value else {
        return None;
    };
    if map.len() != 2 || map.get("schemaVersion")?.as_u64()? != 1 {
        return None;
    }
    let path = map.get("filesDir")?.as_str()?;
    if path.is_empty() || path.contains('\0') {
        return None;
    }
    let path = PathBuf::from(path);
    path.is_absolute().then_some(path)
}

fn success_json<T: Serialize>(method: &str, result: T) -> String {
    serde_json::to_string(&Response {
        ok: true,
        method,
        result: Some(result),
        error: None,
    })
    .unwrap_or_else(|_| error_json(method, ErrorCode::RuntimeUnavailable))
}

pub(crate) fn jni_error_json(method: &str) -> String {
    error_json(method, ErrorCode::JniError)
}

fn error_json(method: &str, code: ErrorCode) -> String {
    let message = match code {
        ErrorCode::InvalidJson => "request must be valid JSON",
        ErrorCode::InvalidRequest => "request shape is not accepted",
        ErrorCode::SecretFieldRejected => "secret-bearing fields are not accepted",
        ErrorCode::MethodNotAllowed => "method is not in the native allowlist",
        ErrorCode::NotReady => "native runtime has not been started",
        ErrorCode::AlreadyShutdown => "native runtime is already shut down",
        ErrorCode::RuntimeUnavailable => "Codex in-process runtime is unavailable",
        ErrorCode::LoginInProgress => "device login is already in progress",
        ErrorCode::LoginFailed => "device login failed",
        ErrorCode::LoginStartTransport => "device login transport failed",
        ErrorCode::LoginStartTls => "device login TLS verification failed",
        ErrorCode::LoginStartTlsRevoked => "device login TLS revocation verification failed",
        ErrorCode::LoginStartDns => "device login DNS resolution failed",
        ErrorCode::LoginStartNotSupported => "device login is not supported",
        ErrorCode::LoginStartServer => "device login server rejected the request",
        ErrorCode::LoginStartHttp4xx => "device login server returned a client error",
        ErrorCode::LoginStartHttp5xx => "device login server returned a server error",
        ErrorCode::LoginStartRateLimited => "device login request was rate limited",
        ErrorCode::LoginStartDeserialize => "device login response was invalid",
        ErrorCode::LoginStartTimeout => "device login start timed out",
        ErrorCode::LoginTimeout => "device login timed out",
        ErrorCode::RateLimitsAuthRequired => {
            "ChatGPT authentication is required to read rate limits"
        }
        ErrorCode::RateLimitsBackend => "rate limit backend request failed",
        ErrorCode::RateLimitsHttp401 => "rate limit server rejected authentication",
        ErrorCode::RateLimitsHttp403 => "rate limit server denied access",
        ErrorCode::RateLimitsHttp429 => "rate limit server throttled the request",
        ErrorCode::RateLimitsHttp4xx => "rate limit server rejected the request",
        ErrorCode::RateLimitsHttp5xx => "rate limit server failed",
        ErrorCode::RateLimitsEmpty => "rate limit server returned no snapshots",
        ErrorCode::RateLimitsServer => "rate limit server rejected the request",
        ErrorCode::RateLimitsTransport => "rate limit transport failed",
        ErrorCode::RateLimitsTimeout => "rate limit request timed out",
        ErrorCode::RateLimitsDeserialize => "rate limit response was invalid",
        ErrorCode::RateLimitsUnavailable => "rate limits are unavailable",
        ErrorCode::LogoutFailed => "logout failed",
        ErrorCode::JniError => "JNI string conversion failed",
    };
    serde_json::to_string(&Response::<()> {
        ok: false,
        method,
        result: None,
        error: Some(ErrorBody {
            code: code.as_str(),
            message,
        }),
    })
    .unwrap_or_else(|_| {
        "{\"ok\":false,\"method\":\"unknown\",\"error\":{\"code\":\"RUNTIME_UNAVAILABLE\",\"message\":\"native boundary error\"}}".to_string()
    })
}

fn is_empty_request(value: &Value) -> bool {
    matches!(value, Value::Null) || matches!(value, Value::Object(map) if map.is_empty())
}

fn contains_secret_field(value: &Value) -> bool {
    match value {
        Value::Object(map) => map
            .iter()
            .any(|(key, child)| is_secret_key(key) || contains_secret_field(child)),
        Value::Array(items) => items.iter().any(contains_secret_field),
        _ => false,
    }
}

fn is_secret_key(key: &str) -> bool {
    let normalized = key
        .chars()
        .filter(|ch| ch.is_ascii_alphanumeric())
        .flat_map(char::to_lowercase)
        .collect::<String>();
    const SECRET_KEYS: &[&str] = &[
        "access_token",
        "accesstoken",
        "api_key",
        "apikey",
        "authorization",
        "cookie",
        "credential",
        "credentials",
        "id_token",
        "idtoken",
        "jwt",
        "password",
        "private_key",
        "privatekey",
        "refresh_token",
        "refreshtoken",
        "secret",
        "secrets",
        "token",
        "tokens",
        "headers",
        "shell",
        "command",
        "tools",
        "mcp",
        "plugins",
        "rpc",
        "method",
    ];
    SECRET_KEYS.iter().any(|candidate| {
        let normalized_candidate = candidate
            .chars()
            .filter(|ch| ch.is_ascii_alphanumeric())
            .flat_map(char::to_lowercase)
            .collect::<String>();
        normalized == normalized_candidate
            || normalized.contains(&normalized_candidate)
            || normalized_candidate.contains(&normalized)
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use pretty_assertions::assert_eq;

    #[test]
    fn allowlist_is_exact_and_complete() {
        assert_eq!(
            ALLOWED_METHODS,
            [
                "start",
                "beginDeviceLogin",
                "pollLogin",
                "readRateLimits",
                "readUsage",
                "readModels",
                "logout",
                "shutdown"
            ]
        );
        assert_eq!(
            Method::parse("account/rateLimits/read"),
            Err(ErrorCode::MethodNotAllowed)
        );
        assert_eq!(Method::parse("exec"), Err(ErrorCode::MethodNotAllowed));
    }

    #[test]
    fn tls_revoked_message_is_neutral_about_certificate_state() {
        let response = error_json("beginDeviceLogin", ErrorCode::LoginStartTlsRevoked);
        assert!(response.contains("TLS revocation verification failed"));
        assert!(!response.contains("revoked"));
    }

    #[test]
    fn start_requires_files_dir_and_schema() {
        assert_eq!(
            serde_json::from_str::<Value>(&dispatch_json("start", "null")).unwrap()["error"]["code"],
            "INVALID_REQUEST"
        );
        assert_eq!(
            serde_json::from_str::<Value>(&dispatch_json("start", "{}")).unwrap()["error"]["code"],
            "INVALID_REQUEST"
        );
        let response = dispatch_json("start", r#"{"filesDir":"relative","schemaVersion":1}"#);
        assert_eq!(
            serde_json::from_str::<Value>(&response).unwrap()["error"]["code"],
            "INVALID_REQUEST"
        );
    }

    #[test]
    fn nested_secret_fields_are_rejected_without_echoing_values() {
        for request in [
            r#"{"token":"do-not-echo"}"#,
            r#"{"options":{"Authorization":"Bearer do-not-echo"}}"#,
            r#"{"nested":[{"api_key":"do-not-echo"}]}"#,
        ] {
            let response = dispatch_json("start", request);
            assert_eq!(
                serde_json::from_str::<Value>(&response).unwrap()["error"]["code"],
                "SECRET_FIELD_REJECTED"
            );
            assert!(!response.contains("do-not-echo"));
        }
    }

    #[test]
    fn aggregate_reads_reject_thread_and_rpc_parameters() {
        for method in ["readUsage", "readModels"] {
            assert!(dispatch_json(method, r#"{"threadId":"x"}"#).contains("INVALID_REQUEST"));
            assert!(dispatch_json(method, r#"{"method":"exec"}"#).contains("SECRET_FIELD_REJECTED"));
        }
    }

    #[test]
    fn all_groups_survive_with_unknown_periods() {
        let snapshot=serde_json::json!({"limitId":"codex","primary":{"usedPercent":37,"windowDurationMins":60}});
        let input=serde_json::json!({"rateLimits":snapshot,"rateLimitsByLimitId":{"test":{},"codex":snapshot}});
        let dto=RateLimitsResult::from_response(serde_json::from_value(input).unwrap(),false);
        let out=serde_json::to_value(dto).unwrap();
        assert_eq!(out["groups"].as_array().unwrap().len(),2);
        assert_eq!(out["groups"][0]["primary"]["windowDurationMins"],60);
    }
}
