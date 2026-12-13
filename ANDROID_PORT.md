# Android port plan

This repository starts from Spotifast 0.18.0. Its desktop application is kept as
the reference implementation while the Android application is developed in
`android/`. The Android app has an experimental playback path, but Spotify
streaming has not been verified with a Premium account.

## Current verification

- ARM64 and x86_64 native libraries compile in GitHub Actions, and the debug
  APK is assembled with both libraries.
- The APK launches in an x86_64 Android emulator and calls Rust through JNI.
- The sign-in button starts a foreground media service and opens the browser.
- Spotify authorization, Connect registration, audio playback, token renewal,
  and playback after interruption still need an end-to-end Premium account test.
- The URI field is a temporary diagnostic control, not the finished library UI.

## Playback design

The intended player uses Spotifast's built-in librespot path. It requires a
Spotify Premium account, but it must not require the Spotify Android app. The
Android client will own its librespot session and Spotify Connect device.

The reusable parts are the Connect state machine in `src/player.rs`, the Spotify
API models, authentication flow, and playback state. The existing `src/sink.rs`
uses fastframe-audio and desktop output devices, so Android needs a new sink
backed by Android's audio APIs. Desktop credential stores, filesystem paths,
window management, the system tray, and media controls also need Android
implementations.

The Android host will be responsible for the activity, foreground playback
service, media session, audio focus, notifications, secure credential storage,
and runtime permissions. A JNI boundary will connect it to a Rust playback
library. Network and decoding work must stay off the Android UI thread.

## Delivery milestones

1. Build and launch an Android host application and establish a tested JNI
   boundary with a small Rust library.
2. Authenticate a Premium account and store credentials in Android protected
   storage. Keep tokens out of logs and ordinary app state files.
3. Start a librespot session and expose a Spotify Connect device. Play decoded
   audio through an Android sink.
4. Add a foreground playback service, media session, audio focus, headset and
   lock-screen controls, and recovery after process or network interruption.
5. Adapt the library, search, queue, and settings interface for touch screens.
6. Test on physical Android devices, including background playback, Bluetooth,
   incoming calls, and different CPU architectures.

Each milestone needs a working build and focused verification before the next
one is considered complete. A source import or an Android shell alone does not
establish that Spotify playback works on Android.

## Distribution

Spotifast's MIT license permits a code port when its copyright and license
notice is retained. Spotify service access is governed separately by Spotify's
developer terms and policies. A public Android release needs a review of those
terms, third-party dependencies, branding, and the chosen Spotify integration.
