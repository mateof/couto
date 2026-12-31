# Couto

[Castellano](README.md)

Parental controls for Android that the family manages from [Trebello](docs/PRIVACY.md#trebello). In Galician, "poñer couto" means setting limits.

> **Status: in development.** Couto already enforces limits on the phone itself, offline. It receives limits and locks from Trebello and sends it status, usage and alerts. It has only been tested on an Android 16 emulator.

## What it does today

- Runs as the device administrator (*Device Owner*), without root, so it cannot be uninstalled from the phone.
- Total and per-app daily limits, with different values for weekends. It warns when 5 minutes and 1 minute are left.
- Downtime and school schedules, with the apps you choose allowed.
- Locks the phone until you unlock it or until a set time. Emergency calls stay available.
- Extra time for today, for everything or for a single app.
- New apps stay blocked until you review them.
- A parent panel on the phone, with a 6 to 12 digit PIN and a recovery code. Five failed attempts leave an alert and force a wait of 1 hour at most.
- Links to Trebello with a QR or a code. It receives limits, schedules, locks and approved extra time from there, and keeps the last ones offline.
- Sends status, daily usage, installed apps and alerts to Trebello. Offline, it keeps them and sends them later. Details in [docs/PRIVACY.md](docs/PRIVACY.md#qué-se-envía-a-trebello) (in Spanish).
- Changes made in Trebello arrive in seconds. It also accepts five orders: tell where the phone is, ring it, send its status, update Couto and release it. The panel has no buttons for them yet.
- Follows the route of the phone if it is turned on in Trebello, also offline. The person using it always sees it: a permanent notification and a card on the home screen. During a lock or a limit, the screen itself says so. The phone keeps 7 days. The panel has no button to turn it on yet.
- Lost mode: shows your message and phone number, rings even in silent mode and records the route until you turn it off from Trebello or with the PIN. The panel has no button to turn it on yet.
- The person using the phone can ask for more time and see the answer.
- One-time codes, created in Trebello, to unlock the phone over a call without sharing the PIN. The phone does not need a connection.
- "Unlock as administrator" on every lock screen. It works offline.
- A "What my parents see" screen for the person using the phone.
- Works offline and after a restart, in Spanish, Galician and English.
- Updates itself from the releases published on GitHub, without asking and keeping the limits. Also from "For parents", "Updates". Details in [docs/RELEASING.md](docs/RELEASING.md#cómo-se-actualizan-los-móviles) (in Spanish).

## Planned

- Messages.

## Known limits

- Android does not allow pausing some system apps, such as Google Play Store. Couto reports it in the notices and covers them when they are opened. Anything installed from it stays blocked until you review it.
- Resetting the phone from the recovery menu removes Couto. It is also the only way out if both the PIN and the code are lost.
- Browsers built into Settings or into the Wi-Fi sign-in page are neither counted nor blocked.
- Time only counts while the app is on screen. Background audio and widgets do not add up.
- Couto prevents changing the time in Settings, but it trusts the time received from the network. A network that forges it can bring limits forward or delay them.
- If the live connection with Trebello is lost, a change can take 1 minute with the screen on and up to 9 with it off, or until it is turned on. If the loss is not noticed right away, about 2 minutes with the screen on and up to 15 with it off.
- Ringing the phone works in silent mode, but not if Do Not Disturb silences alarms. Trebello shows it as failed. The same happens in lost mode, which shows it in the status.
- In lost mode the phone can be turned off. When it is turned on it rings and shows the message again, but if it has an Android PIN it neither records the route nor receives changes from Trebello until someone enters it. This has not been tested on a real device.
- Location depends on the sensors of the device. A tablet without GPS only has the one from the network, which can be hundreds of meters off or missing. Inside a building it can take long or not arrive.
- With the screen off and the phone still, the route checks the position every 5 minutes. When it starts moving, those first minutes can be missing.
- The route has not been tried on a real device: neither the battery it uses nor whether the battery savers of each brand stop it is known.
- No app can draw floating windows over the others. Normal notifications and toasts work.
- During a lock, an allowed app cannot open others that are not allowed, including Settings. To pick files, allow the Files app too.
- With several launchers installed, Android may ask which one to use after a lock.
- If a blocked keyboard, dialer or launcher is the only one that works, Couto does not pause it, so the phone is not left without one. Its time counts and it is covered when opened, except during a call. The same happens on Android 13 or earlier with a default dialer other than the system one.
- A keyboard can still be used over other apps when it is the only one left and it is blocked: only its own screen is covered.
- Without usage access, time cannot be measured. Until it is back, apps with a limit are blocked and, if there is a total limit, so are all others except the always allowed ones.
- While it updates, Couto closes and starts again. Meanwhile it neither counts time nor shows its screens, but whatever was blocked stays blocked.
- If a published version fails on start, Couto first looks for another one that fixes it. [Not every failure is covered](docs/RELEASING.md#si-una-versión-falla-al-arrancar) (in Spanish), and Android does not allow going back to the previous one.
- If the app fails three times in 5 minutes, it releases the lock screen for 30 minutes so the phone stays usable. The other restrictions remain and a notice is recorded.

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

Every saved file has a version number. If you change what it holds, even just a new field or value, add a migration to its `Format`, which raises the version, and a real file from the previous version in `app/src/test/resources/formats`. An app older than its data reads it if it can, but does not change it.

The development build accepts commands over `adb`. No other app can send them:

```bash
adb shell am broadcast -a lock -n io.github.mateof.couto/.debug.DebugCommandReceiver
```

| Command | Parameters |
|---|---|
| `state`, `snapshot`, `notices`, `essentials`, `controllable` | |
| `setup` | `--es pin 123456 --es code ABCD-EFGH-JKLM-NPQR` |
| `total` | `--ei minutes 60` |
| `limit` | `--es app package --ei minutes 30` |
| `access` | `--es app package --es access ALWAYS`, `ALLOWED` or `BLOCKED` |
| `schedule` | `--es start 22:00 --es end 07:00 --es app one,two` |
| `extra` | `--ei minutes 15`, plus `--es app package` for a single app |
| `receive-lock` | `--es id identifier` |
| `notices-add` | `--ei count 40`: adds failed PIN alerts |
| `update-server` | `--es url http://10.0.2.2:8000`: looks for releases on that server instead of GitHub. Without parameters, it goes back to GitHub |
| `update-crash` | `--ei versionCode 2000`: that version crashes on start. With 0, it stops crashing |
| `update-check`, `update-now`, `update-soon`, `update-status` | |
| `rules-clear`, `lock`, `unlock`, `release`, `release-status`, `crash` | |
| `locked-crash` | `--ei count 2`: fails that many times before the first unlock, 8 seconds after each start |
| `break-speaker` | Simulates that the alarm cannot sound. With `--ez isBroken false`, it stops simulating |
| `refuse-resume` | `--es app package`: simulates that Android does not resume it. Without parameters, it stops simulating |
| `abandon` | Stops being the administrator without undoing anything. For testing only |

Add `--ei delaySeconds 10` to delay them. Results appear in `adb logcat -s CoutoDebug`.

Releases are published automatically on every merge to `main`: [docs/RELEASING.md](docs/RELEASING.md) (in Spanish).

## License

[GPL-3.0](LICENSE).
