# Reel Counter

A lightweight, **privacy-first Instagram usage tracker** for Android. It shows
how long you spend on Instagram today and how often you open it, with a live
notification and an optional floating bubble — using only Android's official,
Play-compliant APIs.

- Package: `com.reelcounter.app`
- Language: Java, pure Android SDK (no AndroidX dependencies)
- `minSdk` 26 (Android 8.0) · `targetSdk` / `compileSdk` 34 (Android 14)

## Why v2.0 changed

v1.x counted individual reels via the **Accessibility API**. That works, but
Google Play policy restricts accessibility to disability-assist tools, and
phones (and Play Protect) block such sideloaded apps. v2.0 is **re-architected
to be Play-installable**:

- **No accessibility service** and **no screen reading.**
- Usage is read through **`UsageStatsManager`** ("Usage access"), the official
  digital-wellbeing API.
- **No `INTERNET` permission** — data cannot leave the device.

Trade-off: usage stats expose app *time* and *open counts*, not individual
reels. So v2.0 tracks **Instagram time + opens**, not a per-reel tally. The
original accessibility edition remains available at tag **`v1.3`**.

## Features

- **Live Instagram time today** with a daily **time goal** and color-coded
  progress (blue → amber at 50% → red when passed).
- **Opens today** and **this week** totals.
- **Ongoing notification** with the live time (works without any overlay).
- **Optional floating bubble** (`SYSTEM_ALERT_WINDOW`) shown over Instagram:
  tap opens Instagram, long-press minimises, drag snaps to the nearest edge.
- Press animations, haptics, adaptive-style PNG launcher icon.
- **Private by design:** no internet, no accounts, no analytics. See
  [PRIVACY.md](PRIVACY.md).

## Download & install

Signed APK: [`dist/reel-counter-v2.4.apk`](dist/reel-counter-v2.4.apk).

1. Install the APK.
2. Open Reel Counter → **Grant Usage access** (Settings → Usage access → enable
   Reel Counter).
3. Tap **Start monitoring** and allow the notification.
4. (Optional) allow the floating bubble if your phone permits "display over
   other apps".

Because v2.0 uses only Usage Access + notifications (no accessibility), it does
not trigger the Play Protect "sensitive data" block.

## Credits

Hero burst artwork is the "superhero" glyph from **[OpenMoji](https://openmoji.org)**,
the open-source emoji project, licensed **CC BY-SA 4.0**. See [NOTICE.md](NOTICE.md).
All other graphics are original to this project.

## Build

Requires **JDK 17** and the Android SDK (`platforms;android-34`,
`build-tools;34.0.0`).

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease -Dorg.gradle.java.home=/path/to/jdk-17
# -> app/build/outputs/apk/release/app-release.apk
```

## Signed release build

Signing credentials are **not** committed. Provide a `keystore.properties` in
the project root (or `RC_STORE_FILE` / `RC_STORE_PASSWORD` / `RC_KEY_ALIAS` /
`RC_KEY_PASSWORD` env vars for CI):

```properties
storeFile=app/reel-counter-release.jks
storePassword=••••••
keyAlias=reelcounter
keyPassword=••••••
```

Verify:

```bash
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --verbose app-release.apk
```
