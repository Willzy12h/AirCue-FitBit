# AirQ

AirQ turns selected personal Android notifications into short vibration requests. It is designed for one owner-selected Fitbit Air. Google Health keeps its pairing. This independent project has no affiliation with Google or Fitbit.

**0.3.0 · native Android app.** Phone vibration works independently of a tracker. Wrist delivery is conditional. Neither a successful build nor a Bluetooth write proves a felt pulse. Read [setup](docs/SETUP.md) and [what was tested](docs/VERIFICATION.md) before relying on it.

| Delivery | What AirQ does | Boundary |
| --- | --- | --- |
| Direct Bluetooth | Uses an already bonded, encrypted, selected Air and an opportunistic Android 17 GATT client. Checks the Bluetooth SIG Immediate Alert service at test time. | No public Fitbit notification SDK was found. The Air may lack this service. An unsupported tracker is blocked. |
| Via a bridge | Posts a five-second generic pattern label for a separately enabled AirBridge Full or Air Relay installation. | The other app controls its tracker, pattern, retry policy and Health coexistence. AirQ cannot verify those choices or release its connection. |
| Phone only | Requests one of four short rhythms through Android's vibrator. | Requires a phone with vibration enabled. No tracker or nearby device permission is needed. |

## Start here

- Choose delivery. For wrist delivery, confirm the existing pairing in Google Health and select exactly one Air. Add a personal app, choose a pattern, review notification access and send a manual test. Only confirm a result you actually felt.
- Set overnight or selected-day quiet hours. Do Not Disturb following starts on. A Google Health sync break stops AirQ work before opening the companion. No missed alerts are replayed by AirQ.
- AirQ needs no account, internet, sleep records or analytics. Android notification access is broad. Only the necessary metadata of selected personal events is used. See [privacy and limits](SECURITY.md).
- Keep one wrist app active at a time. Never rely on this for emergency or medical alerts.

## Reproduce the checks

Use Linux, a patched JDK 21, Node.js 22 or newer, Python 3, Bash, curl, sha256sum and unzip. Native builds also need Android SDK Platform 37.2 and Build Tools 37.0.0 in ANDROID_HOME. Read [the toolchain review](docs/TOOLCHAIN.md) before upgrading.

```sh
bash scripts/check-pins.sh
./gradlew --no-daemon --warning-mode=fail check
./gradlew -p android --no-daemon --warning-mode=fail --dependency-verification=strict \
  :app:assembleDebug :fixture:assembleDebug :app:lintDebug :app:assembleRelease :app:lintRelease
python3 scripts/verify-apk.py android/app/build/outputs/apk/release/app-release-unsigned.apk
```

The root check uses a pinned Kotlin compiler ZIP and a browser-state harness. Set AIRQ_KOTLIN_ZIP to the absolute path of a verified archive to reuse it. Once the SDK, wrapper and Gradle dependencies are cached, add `--offline` to both Gradle commands. The Android release output is unsigned by design. Do not commit or publish keys, secrets, APKs, traces or personal data.

## Project map

| Directory | Responsibility |
| --- | --- |
| [android/app](android/app/src/main/kotlin/dev/airq) | Compose UI, local settings, system notification binding, delivery and Bluetooth |
| [android/fixture](android/fixture) | Disposable emulator stimulus with no production dependency |
| [core](core/README.md) | Pure Kotlin timing, identity and delivery rules with synthetic checks |
| [design](design/README.md) | Offline design reference using sample data |
| [docs](docs/ARCHITECTURE.md) | Architecture, [handover](docs/HANDOVER.md), [device criteria](docs/VALIDATION.md) and [design](docs/DESIGN.md) |
| [.github](.github/workflows/android.yml) | Read-only checks with no release signing or deployment |

See [AGENTS.md](AGENTS.md) and [contribution guidance](docs/GITHUB.md). No general licence has been selected for this repository.
