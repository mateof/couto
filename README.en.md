# Couto

[Castellano](README.md)

Parental controls for Android that the family manages from [Trebello](docs/PRIVACY.md#trebello). In Galician, "poñer couto" means setting limits.

> **Status: in development.** This version only prepares the phone and checks that Couto is its administrator. It does not enforce any limits yet. Do not install it on your child's phone.

## What it does today

- Runs as the device administrator (*Device Owner*), without root, so it cannot be uninstalled from the phone.
- Shows whether the phone is ready, in Spanish, Galician and English.
- Keeps a service running with a visible notification, also after a restart.

The code already includes app suspension, the lock screen and releasing the phone, but in this version they can only be used from the development build.

## Planned

- Total and per-app daily limits, and schedules.
- A PIN for parents and an alert on failed attempts.
- Managing several devices from a Trebello app.
- Remote lock, requests for more time, location and messages.
- Automatic updates from the published releases.

## What Couto will not do

- Hide itself: it is always visible and explains the limits.
- Read messages, or record the screen, camera or microphone.
- Block emergency calls, the dialer or Settings.

## Requirements

- Android 11 or later.
- A freshly reset phone with no accounts, and a computer with `adb`.

The steps are in [docs/SETUP.md](docs/SETUP.md) (in Spanish).

## Development

You need JDK 17 or later and the Android 35 SDK.

```bash
./gradlew test lint assembleDebug
node --test .github/scripts/next-version.test.mjs
```

- `engine/`: rules in pure Kotlin, with no Android dependencies.
- `app/`: the Android app.

The development build accepts commands over `adb`. No other app can send them:

```bash
adb shell am broadcast -a lock -n io.github.mateof.couto/.debug.DebugCommandReceiver
```

Commands: `status`, `essentials`, `suspend` and `resume` (with `--es packages one,two`), `restrict`, `lock`, `unlock` and `release`. Add `--ei delaySeconds 10` to delay them. Results appear in `adb logcat -s CoutoDebug`.

Releases are published automatically on every merge to `main`: [docs/RELEASING.md](docs/RELEASING.md) (in Spanish).

## License

[GPL-3.0](LICENSE).
