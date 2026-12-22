use hfc_core::engine::{Engine, EngineOptions};
use hfc_core::platform::BackendKind;
use jni::objects::{JObject, JString};
use jni::sys::jlong;
use jni::JNIEnv;
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

fn java_string(env: &mut JNIEnv, value: JString) -> Result<String, String> {
    env.get_string(&value)
        .map(|string| string.to_string_lossy().into_owned())
        .map_err(|error| error.to_string())
}

fn start_engine(
    env: &mut JNIEnv,
    state_dir: JString,
    runtime_dir: JString,
    package_name: JString,
    token: JString,
    version: JString,
) -> Result<Arc<Engine>, String> {
    let state_dir = PathBuf::from(java_string(env, state_dir)?);
    let runtime_dir = PathBuf::from(java_string(env, runtime_dir)?);
    let package_name = java_string(env, package_name)?;
    let token = java_string(env, token)?;
    let version = java_string(env, version)?;
    Engine::start(EngineOptions {
        backend: BackendKind::Shizuku,
        state_dir,
        runtime_dir,
        package_name,
        notify_token: token,
        version: Some(version),
    })
}

fn throw(env: &mut JNIEnv, class: &str, message: &str) {
    let _ = env.throw_new(class, message);
}

#[no_mangle]
pub extern "system" fn Java_io_github_hcen229_hyperosfcmfix_shizuku_ShizukuPrivilegedService_nativeStart(
    mut env: JNIEnv,
    _this: JObject,
    state_dir: JString,
    runtime_dir: JString,
    package_name: JString,
    token: JString,
    version: JString,
) -> jlong {
    match start_engine(
        &mut env,
        state_dir,
        runtime_dir,
        package_name,
        token,
        version,
    ) {
        Ok(engine) => Box::into_raw(Box::new(engine)) as jlong,
        Err(error) => {
            throw(&mut env, "java/lang/IllegalStateException", &error);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_hcen229_hyperosfcmfix_shizuku_ShizukuPrivilegedService_nativeRequest(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    request: JString,
) -> jni::sys::jstring {
    if handle == 0 {
        throw(&mut env, "java/lang/IllegalStateException", "native engine is not running");
        return std::ptr::null_mut();
    }
    let input = match java_string(&mut env, request) {
        Ok(value) => value,
        Err(error) => {
            throw(&mut env, "java/lang/IllegalArgumentException", &error);
            return std::ptr::null_mut();
        }
    };
    let engine = unsafe { &*(handle as *const Arc<Engine>) };
    let response = engine.handle_request_json(&input);
    match env.new_string(response) {
        Ok(value) => value.into_raw(),
        Err(error) => {
            throw(&mut env, "java/lang/IllegalStateException", &error.to_string());
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_hcen229_hyperosfcmfix_shizuku_ShizukuPrivilegedService_nativeStop(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    let engine = unsafe { Box::from_raw(handle as *mut Arc<Engine>) };
    engine.shutdown(false);
    if !engine.wait_for_scheduler(Duration::from_secs(2)) {
        // The scheduler uses only weak references and will observe the stop flag.
    }
    drop(engine);
    let _ = &mut env;
}
