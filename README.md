# Reel Counter

An Android app that **counts the Reels you swipe through on Instagram** and
floats a live, color-coded counter on top of the app — a lightweight
digital-wellbeing tracker for short-form video.

It works with two Android capabilities:

- **Accessibility service** — watches Instagram (`com.instagram.android`) in the
  background and detects each reel swipe (a debounced vertical scroll).
- **Notification** — the live count is shown in an ongoing notification (works
  everywhere, no special permission beyond `POST_NOTIFICATIONS`).
- **Overlay bubble (optional)** — if you grant "display over other apps", the
  count also floats on top of Instagram. If your phone blocks that permission
  (e.g. HyperOS/MIUI often does for sideloaded apps), the app still works via the
  notification.

**Safety:** Reel Counter has **no `INTERNET` permission** — data cannot leave
your device. See [PRIVACY.md](PRIVACY.md).

- Package: `com.reelcounter.app`
- Language: Java, pure Android SDK (no AndroidX dependencies)
- `minSdk` 26 (Android 8.0) · `targetSdk` / `compileSdk` 34 (Android 14)

## Download & install

Signed APK: [`dist/reel-counter-v1.3.apk`](dist/reel-counter-v1.3.apk)
(SHA-256 `202733f0d71eee2e211d3c5bb145f70657838a2c6a03cd55dca774e43b53be6e`).

Because the app uses an **Accessibility Service**, Google **Play Protect** shows
an "App blocked / can request sensitive data" warning when you sideload it. That
is expected for *any* accessibility app installed outside the Play Store — it
flags the capability, not actual malware. To install:

1. Play Store → profile → **Play Protect** → settings (gear) → turn **off**
   "Scan apps with Play Protect".
2. Install the APK (or choose **More details → Install anyway** if offered).
3. Turn Play Protect scanning back **on** afterwards.

## Features

- **Live reel counting** while you swipe Instagram Reels.
- **Floating bubble** with today's count + approximate watch time. It is
  **color-coded** against your daily goal: blue → amber (50%) → red (passed).
- **Fun bubble gestures:**
  - **Tap** → open Instagram
  - **Double-tap** → reset today's count
  - **Long-press** → minimise to a dot / restore
  - **Drag** → move; **magnet-snaps to the nearest screen edge** on release
- **Haptics + animations** — a short buzz and a count "bump" on every reel.
- **Stats:** today, all-time total, session, and approximate time spent, with an
  automatic **daily rollover** at midnight.
- **Adjustable daily goal** with a progress bar.
- **Adaptive launcher icon** (film-reel + play on a gradient).
- **Private by design:** all counts stay on the device; nothing is uploaded.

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
