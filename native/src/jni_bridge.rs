use jni::objects::{JClass, JClassLoader, JObject, JString};
use jni::sys::jstring;
use jni::{Env, EnvUnowned, Outcome};

use crate::boundary::{dispatch_json, jni_error_json};

// Cache Android's process-wide VM at library load, before creating any global refs.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn JNI_OnLoad(vm: *mut jni::sys::JavaVM, _: *mut std::ffi::c_void) -> jni::sys::jint {
    if vm.is_null() { return jni::sys::JNI_ERR; }
    // SAFETY: the Android runtime supplies the live VM when loading this library.
    unsafe { jni::JavaVM::from_raw(vm); }
    jni::sys::JNI_VERSION_1_6
}

/// Run JNI work through `EnvUnowned::with_env`, which catches Rust panics so
/// no unwind can cross the Java ABI. Conversion and verifier failures become a
/// sanitized JSON error; pending Java exceptions are cleared explicitly.
fn with_jni(mut unowned: EnvUnowned<'_>, f: impl FnOnce(&mut Env<'_>) -> jstring) -> jstring {
    let outcome = unowned.with_env(|env| Ok::<jstring, jni::errors::Error>(f(env)));
    match outcome.into_outcome() {
        Outcome::Ok(value) => value,
        Outcome::Err(_) | Outcome::Panic(_) => std::ptr::null_mut(),
    }
}

fn request_string(env: &mut Env<'_>, request: JString<'_>) -> Result<String, ()> {
    if request.is_null() {
        return Ok("null".to_string());
    }
    request
        .mutf8_chars(env)
        .map(|value| value.to_string())
        .map_err(|_| {
            env.exception_clear();
        })
}

fn response_string(env: &mut Env<'_>, response: String) -> jstring {
    env.new_string(response)
        .map(|value| value.into_raw())
        .unwrap_or_else(|_| {
            env.exception_clear();
            std::ptr::null_mut()
        })
}

fn dispatch_from_jni(env: &mut Env<'_>, method: &'static str, request: JString<'_>) -> jstring {
    let response = request_string(env, request)
        .map(|request| dispatch_json(method, &request))
        .unwrap_or_else(|_| jni_error_json(method));
    response_string(env, response)
}

/// Android's TLS verifier must be initialized with the application Context so
/// rustls can call the platform TrustManager. Other targets do not need this.
#[cfg(target_os = "android")]
fn init_platform_verifier(env: &mut Env<'_>, context: JObject<'_>, loader: JClassLoader<'_>) -> Result<(), ()> {
    if context.is_null() || loader.is_null() {
        return Err(());
    }
    // Use the application loader supplied by Android directly. This is also valid
    // on Native Bridge devices where calling Context.getClassLoader via JNI can fail.
    let prepare = || -> Result<(), jni::errors::Error> {
        rustls_platform_verifier::android::init_with_refs(
            env.get_java_vm()?, env.new_global_ref(context)?, env.new_global_ref(loader)?,
        );
        Ok(())
    };
    prepare().map_err(|_| env.exception_clear())
}

#[cfg(not(target_os = "android"))]
fn init_platform_verifier(_env: &mut Env<'_>, _context: JObject<'_>, _loader: JClassLoader<'_>) -> Result<(), ()> {
    Ok(())
}

/// Java package/class contract for the Android wrapper:
/// `io.github.yunhyok.usagering.data.NativeCodexBridgeNative`.
///
/// `start` receives the application Context, request and a separate local storage key so
/// Android system trust can be initialized without hidden ActivityThread APIs.
/// The other five operations retain `(String) -> String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_start(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    context: JObject<'_>,
    request: JString<'_>,
    loader: JClassLoader<'_>,
    word0: i64, word1: i64, word2: i64, word3: i64,
) -> jstring {
    with_jni(env, |env| {
        // Fixed-size JNI primitives avoid a second heap copy of the 32-byte storage key.
        let mut key = [0_u8; 32];
        key[..8].copy_from_slice(&word0.to_be_bytes());
        key[8..16].copy_from_slice(&word1.to_be_bytes());
        key[16..24].copy_from_slice(&word2.to_be_bytes());
        key[24..].copy_from_slice(&word3.to_be_bytes());
        let unlocked = pocket_vault::set(&key);
        key.fill(0);
        if unlocked.is_err() { return response_string(env, jni_error_json("start")); }
        if init_platform_verifier(env, context, loader).is_err() {
            pocket_vault::clear();
            return response_string(env, jni_error_json("start"));
        }
        dispatch_from_jni(env, "start", request)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_beginDeviceLogin(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| {
        dispatch_from_jni(env, "beginDeviceLogin", request)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_pollLogin(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| dispatch_from_jni(env, "pollLogin", request))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_readRateLimits(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| dispatch_from_jni(env, "readRateLimits", request))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_readUsage(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| dispatch_from_jni(env, "readUsage", request))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_readModels(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| dispatch_from_jni(env, "readModels", request))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_logout(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| dispatch_from_jni(env, "logout", request))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_yunhyok_usagering_data_NativeCodexBridgeNative_shutdown(
    env: EnvUnowned<'_>,
    _class: JClass<'_>,
    request: JString<'_>,
) -> jstring {
    with_jni(env, |env| {
        let result = dispatch_from_jni(env, "shutdown", request);
        pocket_vault::clear();
        result
    })
}
