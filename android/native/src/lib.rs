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
pub mod audio;
#[cfg(target_os = "android")]
pub mod engine;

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
