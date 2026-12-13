//! JNI entry points for the Android host.
//!
//! Keep Spotify network and playback work inside this library rather than
//! running it on Android's main thread. This first entry point verifies that
//! the Java host can load a Rust library linked against librespot.

use jni::JNIEnv;
use jni::objects::JClass;
use jni::sys::jstring;
use librespot_core::config::SessionConfig;

#[cfg(target_os = "android")]
use std::sync::{Mutex, OnceLock};

#[cfg(target_os = "android")]
use jni::objects::JString;

#[cfg(target_os = "android")]
pub mod audio;
#[cfg(target_os = "android")]
pub mod engine;
#[cfg(target_os = "android")]
#[path = "../../../src/resample.rs"]
mod resample;

#[cfg(target_os = "android")]
static ENGINE: OnceLock<Mutex<Option<engine::Engine>>> = OnceLock::new();

#[cfg(target_os = "android")]
fn engine_slot() -> &'static Mutex<Option<engine::Engine>> {
    ENGINE.get_or_init(|| Mutex::new(None))
}

#[cfg(target_os = "android")]
fn java_string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<String, String> {
    env.get_string(value)
        .map(String::from)
        .map_err(|error| error.to_string())
}

#[cfg(target_os = "android")]
fn java_result(env: JNIEnv<'_>, result: Result<(), String>) -> jstring {
    let message = match result {
        Ok(()) => "OK".to_string(),
        Err(error) => error,
    };
    env.new_string(message)
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[cfg(target_os = "android")]
fn with_engine(action: impl FnOnce(&engine::Engine) -> Result<(), String>) -> Result<(), String> {
    let slot = engine_slot()
        .lock()
        .map_err(|_| "The player lock is unavailable".to_string())?;
    let engine = slot
        .as_ref()
        .ok_or_else(|| "The player is not connected".to_string())?;
    action(engine)
}

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_rocks_spotifast_android_MainActivity_nativeConnect(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    token: JString<'_>,
    name: JString<'_>,
    id: JString<'_>,
) -> jstring {
    let result = (|| {
        let token = java_string(&mut env, &token)?;
        let name = java_string(&mut env, &name)?;
        let id = java_string(&mut env, &id)?;
        let connected = engine::Engine::connect(token, name, id)?;
        let mut slot = engine_slot()
            .lock()
            .map_err(|_| "The player lock is unavailable".to_string())?;
        if let Some(previous) = slot.take() {
            let _ = previous.shutdown();
        }
        *slot = Some(connected);
        Ok(())
    })();
    java_result(env, result)
}

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_rocks_spotifast_android_MainActivity_nativePlayUri(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    uri: JString<'_>,
) -> jstring {
    let result =
        java_string(&mut env, &uri).and_then(|uri| with_engine(|engine| engine.play_uri(uri)));
    java_result(env, result)
}

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_rocks_spotifast_android_MainActivity_nativeResume(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    java_result(env, with_engine(engine::Engine::play))
}

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_rocks_spotifast_android_MainActivity_nativePause(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    java_result(env, with_engine(engine::Engine::pause))
}

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_rocks_spotifast_android_MainActivity_nativeDisconnect(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    let result = engine_slot()
        .lock()
        .map_err(|_| "The player lock is unavailable".to_string())
        .and_then(|mut slot| {
            let engine = slot
                .take()
                .ok_or_else(|| "The player is not connected".to_string())?;
            engine.shutdown()
        });
    java_result(env, result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_rocks_spotifast_android_MainActivity_nativeStatus(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    let _ = SessionConfig::default();
    env.new_string("Rust and librespot loaded. Playback is not connected yet.")
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
