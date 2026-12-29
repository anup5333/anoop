# Reel Counter — Privacy Policy

_Last updated: 2026_

Reel Counter is a personal digital-wellbeing tool that shows how much you use
Instagram. Privacy is the default, not a setting.

## What data is collected

**None leaves your device.** Reel Counter has **no `INTERNET` permission**, so
it is technically incapable of sending any data off your phone. Verify it in
`AndroidManifest.xml` — there is no `android.permission.INTERNET`.

Stored locally in private app storage (`SharedPreferences`):

- Instagram time today and over the last 7 days
- Number of times you opened Instagram today
- Your daily goal and settings

No accounts, no analytics, no advertising IDs, no third-party SDKs.

## How usage is measured

Reel Counter uses Android's official **`UsageStatsManager`** API, which you
enable under **Settings → Usage access**. It reports per-app foreground time
and launch counts that Android already collects system-wide.

- It does **not** use the Accessibility API.
- It does **not** read, record, or transmit the content of anything you view.
- It only looks at Instagram's time/open figures.

A foreground service runs while monitoring is on so the count can update live;
it is clearly shown by an ongoing notification and can be stopped from that
notification or in the app.

## Permissions summary

| Permission | Why | Required? |
|---|---|---|
| `PACKAGE_USAGE_STATS` (Usage access) | Read Instagram time / opens | Yes |
| `FOREGROUND_SERVICE` (+ `SPECIAL_USE`) | Keep the live counter updating | Yes |
| `POST_NOTIFICATIONS` | Show the live count | Recommended |
| `SYSTEM_ALERT_WINDOW` | Optional floating bubble | Optional |
| `INTERNET` | — | **Not requested** |

## Contact

Open personal project — review the full source in this repository.
