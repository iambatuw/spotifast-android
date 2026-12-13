# Android port plan

This port started from Spotifast 0.18.0. The Android application and its Rust
playback library live in `android/`. The upstream desktop source remains
available in [Spotifast](https://github.com/crmne/spotifast); it is not bundled
in this Android repository. Spotify streaming has not been verified with a
Premium account.

## Current verification

- ARM64 and x86_64 native libraries compile in GitHub Actions, and the debug
  APK is assembled with both libraries.
- The shared audio resampler's five tests pass in the Android workflow.
- The APK launches in an x86_64 Android emulator and calls Rust through JNI.
- The sign-in button starts a foreground media service and opens the browser.
- AAudio output and audio focus handling compile, but have not been exercised
  with a real Spotify stream.
- Spotify authorization, Connect registration, audio playback, token renewal,
  and playback after interruption still need an end-to-end Premium account test.
- The URI field is a temporary diagnostic control, not the finished library UI.

## Playback design

The intended player uses Spotifast's built-in librespot path. It requires a
Spotify Premium account, but it must not require the Spotify Android app. The
Android client will own its librespot session and Spotify Connect device.

The current implementation uses a pinned revision of the upstream librespot
fork for Connect and decoding. The sample rate converter was adapted from the
upstream desktop code and now lives in `android/native/src/resample.rs`. The
Android AAudio sink, OAuth flow, credential store, activity, and media service
are separate platform implementations.

The Android host will be responsible for the activity, foreground playback
service, media session, audio focus, notifications, secure credential storage,
and runtime permissions. A JNI boundary will connect it to a Rust playback
library. Network and decoding work must stay off the Android UI thread.

## Delivery milestones

1. Build and launch an Android host application and establish a JNI boundary
   with a Rust library. **Build and emulator launch verified.**
2. Authenticate a Premium account and store credentials in Android protected
   storage. **Implemented, but authorization has not been tested with an account.**
3. Start a librespot session and expose a Spotify Connect device. Play decoded
   audio through an Android sink. **Implemented experimentally; playback is unverified.**
4. Add a foreground playback service, media session, audio focus, headset and
   lock-screen controls, and recovery after process or network interruption.
   **Service and basic controls implemented; interruption recovery is pending.**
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
