# Reel Counter

An Android app that **counts the Reels you swipe through on Instagram** and shows
the running total in a **floating counter that hovers on top of Instagram**.

It works with two Android capabilities:

- **Accessibility service** — watches Instagram (`com.instagram.android`) in the
  background and detects each reel swipe (a debounced vertical scroll).
- **Overlay window** (`SYSTEM_ALERT_WINDOW` / `TYPE_APPLICATION_OVERLAY`) — the
  draggable bubble that floats the live count over Instagram. Tap it to open
  Instagram.

- Package: `com.reelcounter.app`
- Language: Java, pure Android SDK (no AndroidX dependencies)
- `minSdk` 26 (Android 8.0) · `targetSdk` / `compileSdk` 34 (Android 14)

## How it works

1. Install the APK (enable "install unknown apps" for your browser/file manager).
2. Open **Reel Counter** and complete the two setup steps:
   - **Grant overlay permission** → toggle Reel Counter on in the system screen.
   - **Enable accessibility service** → turn on "Reel Counter" under
     Settings → Accessibility.
3. Open Instagram and swipe through Reels. The floating bubble counts up live.
   - Drag the bubble anywhere; tap it to jump into Instagram; **Reset** in the
     app zeroes the total.
   - Toggle **"Only count inside the Reels player"** off if you'd rather count
     every vertical swipe in Instagram.

### Accuracy note

Instagram's UI is obfuscated and changes between versions, and it exposes no
clean "new reel" signal. Reel Counter therefore uses a **heuristic**: it counts
debounced vertical swipes while the Reels player is in the foreground (one
settled swipe ≈ one reel). It may occasionally over- or under-count on rapid
flings, and the Reels-player detection is best-effort. The debounce window
(`DEBOUNCE_MS`) and the detection markers live in `ReelCounterService.java` and
can be tuned for your Instagram version.

### Privacy

The accessibility service reads only scroll activity and a few view ids/content
descriptions to tell when you're in Reels. It does not read, store, or transmit
the content of what you view. The count is kept locally in `SharedPreferences`.

## Build

Requires **JDK 17** and the **Android SDK** (`platforms;android-34`,
`build-tools;34.0.0`).

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug -Dorg.gradle.java.home=/path/to/jdk-17
# -> app/build/outputs/apk/debug/app-debug.apk
```

## Signed release build

Signing credentials are **not** committed. Provide them via a
`keystore.properties` file in the project root:

```properties
storeFile=app/reel-counter-release.jks
storePassword=••••••
keyAlias=reelcounter
keyPassword=••••••
```

...or via environment variables `RC_STORE_FILE`, `RC_STORE_PASSWORD`,
`RC_KEY_ALIAS`, `RC_KEY_PASSWORD` (for CI). Generate a keystore once:

```bash
keytool -genkeypair -v -keystore app/reel-counter-release.jks \
  -alias reelcounter -keyalg RSA -keysize 2048 -validity 10000
```

Then build and verify:

```bash
./gradlew :app:assembleRelease -Dorg.gradle.java.home=/path/to/jdk-17
# -> app/build/outputs/apk/release/app-release.apk
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --verbose app-release.apk
```
