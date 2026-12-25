# Malibu Drive — test build

This is a separate Android home-screen app made for the reported Android 11,
1024 × 600, 2 GB head unit in the 2014 Chevrolet Malibu. It is a test build,
not a verified installation or a firmware update.

## What the app does

- A light or dark home screen with large buttons and selectable accent colors.
- Automatic switching by the configured local times (initially 7 AM and 7 PM).
  A light-sensor option is available if the head unit exposes a working sensor;
  otherwise it uses the configured times.
- Optional separate brightness levels for this app's own foreground window.
  This does not write the system brightness and cannot exceed the screen's
  physical maximum. Other apps and Android Auto control their own displays.
- Assignable shortcuts to existing navigation, music, phone, projection,
  camera, and diagnostics apps. Play/pause sends an ordinary media key.
- An optional, user-initiated read of standard stored engine/emissions codes
  from a paired, compatible Bluetooth OBD-II adapter. It does not clear codes.
  It has not been tested on the Malibu or an actual OBD adapter.
- It can be opened as an ordinary app. It does not automatically select itself
  as the default home screen or change the device's firmware.

## Limits that remain

- It cannot install Android 17 or add RAM to the head unit.
- The Android Auto and iPhone buttons open apps already available on the radio.
  They do not implement Android Auto/CarPlay or guarantee a dongle-free
  connection. Android Auto's day/night theme is controlled separately.
- The existing reverse camera and head unit decide when the camera appears.
  This app uses a normal window, not a screen overlay; camera priority still
  must be tested on the actual unit before using the launcher as the default.
- The diagnostic read is on demand and covers standard stored emissions codes,
  not every fault, dashboard light, or manufacturer-specific system. Code
  explanations are starting points and do not prove which part has failed.
- No performance improvement, device compatibility, or car integration has
  yet been verified on the user's stereo.

## Build

The project uses Android's native APIs, not third-party runtime libraries.
Compile using Android SDK platform 30, Android build-tools, JDK 21, zip,
openssl, and keytool:

    ANDROID_JAR=/path/to/platforms/android-30/android.jar \
    ANDROID_BUILD_TOOLS=/path/to/build-tools/35.0.0 bash build.sh
    bash test.sh

The build script creates a separate local test-signing key on first use and
reuses it on later builds. A package signed with a different key cannot replace
the test build without uninstalling it, which would remove that app's saved
settings. Never publish or share the signing key. A release requires a
separately managed signing key and real-device verification.
