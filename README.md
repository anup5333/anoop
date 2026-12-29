# Reel Counter

A simple, **wall-free reel counter** for Android. Tap **+1** as you watch Reels
(with a fun manga-style burst), track today's count against a daily goal, and
keep an optional notification with a **+1** button so you can count from the
shade without leaving Instagram.

- Package: `com.reelcounter.app`
- Language: Java, pure Android SDK (no AndroidX)
- `minSdk` 26 (Android 8.0) · `targetSdk` / `compileSdk` 34 (Android 14)
- **Only permission: notifications.** No internet, no accessibility, no usage
  access, no overlay — so it installs and runs on any phone with zero setup walls.

## Why manual?

Automatically counting reels requires the **Accessibility API**, and Android
blocks that (and Usage Access) for *sideloaded* apps behind the "restricted
settings" gate — it can only be enabled via ADB or a Play Store install. To make
an app that **just works** when you sideload it, v3.0 counts manually: you tap
+1. The automatic (accessibility) edition is preserved at tag **`v2.4`** for
anyone who can enable it via ADB or Play.

## Features

- Big **+1** button with a manga burst (speed lines, impact star, shockwave,
  spark particles, and an OpenMoji hero/boom pop).
- Today's count vs an adjustable **daily goal**, with color-coded progress
  (blue → amber at 50% → red when passed) and an all-time total.
- **−1** and **Reset today**.
- Optional **ongoing notification** with **+1** and **Reset** actions — count
  from the notification shade while watching, no app switch.
- **Private:** counts stay on the device; no network.

## Download & install

Signed APK: [`dist/reel-counter-v3.0.apk`](dist/reel-counter-v3.0.apk).
Install it, allow the notification when asked, and tap **+1**. That's it — no
other permissions or unlocks.

## Credits

Hero + impact artwork from **[OpenMoji](https://openmoji.org)** (the open-source
emoji project), licensed **CC BY-SA 4.0**. See [NOTICE.md](NOTICE.md). All other
graphics are original.

## Build

Requires **JDK 17** and the Android SDK (`platforms;android-34`,
`build-tools;34.0.0`).

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease -Dorg.gradle.java.home=/path/to/jdk-17
# -> app/build/outputs/apk/release/app-release.apk
```

## Signed release build

Signing credentials are not committed. Provide a `keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) or the `RC_*` env vars,
then verify:

```bash
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --verbose app-release.apk
```
