# Spotifast Android

An experimental Android port of [Spotifast](https://github.com/crmne/spotifast)'s built-in librespot player. The Android application lives in [`android/`](android/) and uses a Rust JNI library for Spotify Connect and decoded audio, with AAudio for output.

**Current status:** the debug APK builds for ARM64 and x86_64, launches in an Android emulator, loads the native library, and starts its foreground media service. Spotify sign-in, Connect registration, and music playback have **not** been tested end to end with a Premium account. This is a development build, not a finished music app.

The intended player runs without the Spotify Android app. Playback requires a Spotify Premium account and authorization in a browser. No Spotify password is entered into this app.

## What is implemented

- Browser authorization with PKCE and an encrypted refresh token stored in Android Keystore.
- A librespot Connect session, URI playback commands, and an AAudio output sink.
- A foreground playback service with a media session and audio focus handling.
- A temporary screen for sign-in and manual `spotify:track:...` URI testing.

Library browsing, search, queue management, a finished Android interface, and recovery after process or network interruption are still planned. See [ANDROID_PORT.md](ANDROID_PORT.md) for the current verification and milestones.

## Get a debug APK

Open the [Android workflow](https://github.com/iambatuw/spotifast-android/actions/workflows/android.yml), select a successful run on `main`, and download its `spotifast-android-debug` artifact. The workflow packages both native libraries into the APK.

To compile the Java host locally, install Android SDK 35 and JDK 17, set `ANDROID_HOME`, then run:

```sh
cd android
./gradlew assembleDebug
```

A local Gradle build does not compile Rust automatically. Without the Rust libraries in `android/app/src/main/jniLibs/`, it produces an APK that reports playback as unavailable. Use the workflow artifact for the integrated build.

## Source and attribution

This port derives from [crmne/spotifast](https://github.com/crmne/spotifast), originally imported at version 0.18.0. The upstream MIT copyright and license notice are retained in [LICENSE](LICENSE). Spotifast Android is an independent development effort and is not affiliated with Spotify.

Spotify's service terms and third-party licenses apply separately from the source code license. Playback behavior and distribution requirements must be verified before a public release.
