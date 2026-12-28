# Reel Counter

A minimal native Android tally counter. Tap **+** / **−** to adjust a running
count and **Reset** to zero it. The count survives screen rotation. Useful for
counting anything in reels — fishing line, film, thread, laps, reps.

- Package: `com.reelcounter.app`
- Language: Java, pure Android SDK (no AndroidX dependencies)
- `minSdk` 24 (Android 7.0) · `targetSdk` / `compileSdk` 34 (Android 14)

## Download

A signed release APK is attached to the latest [GitHub Release](../../releases/latest).

## Build

The Android Gradle Plugin 8.x requires **JDK 17** and the **Android SDK**
(`platforms;android-34`, `build-tools;34.0.0`).

```bash
# Point Gradle at a JDK 17 and your Android SDK
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug -Dorg.gradle.java.home=/path/to/jdk-17
```

The debug APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

## Signed release build

Signing credentials are **not** committed. Provide them either via a
`keystore.properties` file in the project root:

```properties
storeFile=app/reel-counter-release.jks
storePassword=••••••
keyAlias=reelcounter
keyPassword=••••••
```

...or via environment variables `RC_STORE_FILE`, `RC_STORE_PASSWORD`,
`RC_KEY_ALIAS`, `RC_KEY_PASSWORD` (handy for CI).

Generate a keystore once:

```bash
keytool -genkeypair -v -keystore app/reel-counter-release.jks \
  -alias reelcounter -keyalg RSA -keysize 2048 -validity 10000
```

Then build:

```bash
./gradlew :app:assembleRelease -Dorg.gradle.java.home=/path/to/jdk-17
```

The signed APK lands at `app/build/outputs/apk/release/app-release.apk`.

## Verify the APK

```bash
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --verbose app-release.apk
$ANDROID_HOME/build-tools/34.0.0/zipalign -c -v 4 app-release.apk
```
