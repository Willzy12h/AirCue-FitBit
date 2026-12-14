# AirQ

A personal Android wrist-alert companion for one explicitly selected Fitbit Air. This independent project has no affiliation with Google or Fitbit.

**0.2.0 · Design and simulation.** The default branch contains no APK or Android app. An Android preview lives on a separate branch. This repository contains a self-contained design studio and a separate, executable Kotlin/JVM policy core. Neither can communicate with a wearable. The only transport implementation is a test double.

## Start here

- Download or clone the repository and open [design/index.html](design/index.html) in your browser. Compare **Day** and **Night** side by side on desktop or switch themes on mobile. It works offline.
- Try **Setup**, select the sample band, choose one app, simulate the double pulse and finish. Change a rule, try **Out of range**, send an alert, return to **Ready** and try a fresh alert.
- Review [design decisions](docs/DESIGN.md), [architecture](docs/ARCHITECTURE.md), [identity and handover](docs/decisions/0001-existing-link.md) and [validation gates](docs/VALIDATION.md).
- For development, read [AGENTS.md](AGENTS.md) and [the next milestone](docs/HANDOVER.md). See [the contribution guide](docs/GITHUB.md) before opening a pull request.
- See [security checks](docs/SECURITY-CHECKS.md) for dependency monitoring, update review and pre-release checks.

## Reproduce the checks

Use a patched JDK 21, Node.js 22 or newer, Python 3, Bash, curl, sha256sum and unzip on Linux or WSL. The Gradle 9.9.4 wrapper and Kotlin CLI 2.5.0 have verified pins. Review [build security and the advisory finding](docs/TOOLCHAIN.md) first.

```sh
bash scripts/check-pins.sh
./gradlew --no-daemon --warning-mode=fail check
```

The wrapper downloads the pinned Gradle binary on first use. The check task downloads a verified Kotlin compiler into a private temporary directory on each run unless AIRQ_KOTLIN_ZIP points to an existing official archive. For a fully offline check, first cache the Gradle distribution, provide the absolute path to that Kotlin ZIP and add --offline. The toolchain downloads are build-time only. No Android SDK, credentials, tracker or phone are needed. See [verification record](docs/VERIFICATION.md).

## What is here

| Directory | Responsibility |
| --- | --- |
| [core](core/README.md) | Pure Kotlin policy, identity evidence, bounded delivery and recovery contract |
| [design](design/README.md) | Browser prototype and interaction notes, independent of Kotlin |
| [docs](docs/ARCHITECTURE.md) | Engineering decisions, scope, acceptance criteria and continuation plan |
| [scripts](scripts/check.sh) | Local checks that also run in the CI workflow |
| [.github](.github/workflows/checks.yml) | Minimal read-only CI and pull request checklist |

The design studio uses synthetic conditions. It illustrates a proposed Android experience and is not a simulator of the Air radio or motor. No health or notification records are needed. Never rely on this project for medical, emergency or safety-critical alerts.
