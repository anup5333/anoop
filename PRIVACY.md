# Reel Counter — Privacy Policy

_Last updated: 2026_

Reel Counter is a personal digital-wellbeing tool. It counts the Instagram
Reels you swipe through and shows you the total. Your privacy is the default,
not a setting.

## What data is collected

**None leaves your device.** Reel Counter has **no `INTERNET` permission**, so
it is technically incapable of sending any data off your phone. You can verify
this in the app's manifest (`AndroidManifest.xml`) — there is no
`android.permission.INTERNET`.

The app stores locally, in private app storage (`SharedPreferences`):

- Your reel counts (today, all-time, current session)
- Approximate time spent, your daily goal, and your settings

That's it. No accounts, no analytics, no advertising IDs, no third-party SDKs.

## How the Accessibility service is used

Counting reels requires Android's Accessibility API, limited to Instagram
(`com.instagram.android`). The service is used **only** to:

- detect scroll/swipe events so it can increment the counter, and
- make a best-effort check of whether the Reels player is on screen.

It does **not** read, record, log, or transmit the content of posts, messages,
captions, usernames, or anything else you view. It does not interact with other
apps. You can disable it at any time in **Settings → Accessibility**.

## Permissions summary

| Permission | Why | Required? |
|---|---|---|
| Accessibility (`BIND_ACCESSIBILITY_SERVICE`) | Detect reel swipes in Instagram | Yes, to count |
| `POST_NOTIFICATIONS` | Show the live count in a notification | Optional |
| `SYSTEM_ALERT_WINDOW` (display over other apps) | Floating counter bubble | Optional |
| `INTERNET` | — | **Not requested** |

## Distribution note

Because it relies on the Accessibility API to observe another app, Reel Counter
is intended as a **personal / sideloaded tool**. It is not designed for Google
Play distribution, where Accessibility use is restricted to services that
primarily assist users with disabilities.

## Contact

This is an open personal project. Review the full source in this repository.
