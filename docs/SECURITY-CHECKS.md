# AirQ security checks

[Dependency security](https://github.com/Willzy12h/AirCue-FitBit/actions/workflows/security.yml) · [CodeQL](https://github.com/Willzy12h/AirCue-FitBit/actions/workflows/codeql.yml) · [Dependabot](https://github.com/Willzy12h/AirCue-FitBit/security/dependabot)

## What runs

| Trigger | Work | Response |
| --- | --- | --- |
| Pull request and push to `main` | Verify tool pins, run negative tests, scan exact public coordinates and source revisions with OSV. Run CodeQL on checked-out Kotlin, Python, JavaScript and Actions. | Fail on any OSV match, missing inputs, unavailable data, expired TLS support, CodeQL errors or security severity ≥ 7. Review lower-severity alerts in GitHub. |
| Daily at 05:23 UTC, manual run and push to `main` | Repeat the dependency scan. Check six upstream GitHub advisory feeds, the Mbed TLS bulletin history, the 3.6 patch line and Bluetooth source revisions. | A changed advisory feed or TLS patch requires review. New Bluetooth revisions raise a warning. No source updates are applied. |
| Monday | Dependabot checks the Gradle wrapper, Android preview version catalog and GitHub Actions. The audit independently compares the six directly versioned Android entries against Google Maven and the Gradle Plugin Portal on Mondays, on changes and on manual runs. | Review proposed PRs. Cross-check official checksums and refresh locks before merging. |
| Tuesday at 04:17 UTC | Repeat CodeQL to catch changes to the query set. | Inspect the Security tab and failing jobs. |
| First day of the month at 06:43 UTC and manual run | Include stable Gradle, Kotlin and OSV-Scanner release comparisons. | Review support and compatibility for the remaining tools below. |
| Before an APK | Run the local release gate from the exact reviewed Android checkout. | Stop on missing evidence. No automated release or signing. |

Schedules use the default branch and can be delayed. Check the last successful runs after changes. Enable GitHub Actions failure notifications and Dependabot alerts and security updates in the respective user and repository settings. Workflow files cannot toggle those settings. GitHub [can pause public schedules after 60 days of inactivity](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#schedule). Re-enable both workflows and run them manually after a pause. No public issue, chat message or automatic merge is created by the audit.

## Inventory and trust boundaries

- **Current code**. The default branch contains the simulator. CodeQL analyzes the checked-out sources. The simulation build and tests use Kotlin 2.5.0. The separate CodeQL classpath is described below. The only extra write permission is `security-events: write` in the CodeQL job for GitHub code scanning. No project secrets, phone access, custom telemetry or retained checkout credentials are required. The upstream job runs separately from the inventory and scanner. Its feed step on trusted `main` uses GitHub’s temporary read-only job token. It accepts only the fixed GitHub API origin and public feed paths, rejects redirects and never passes the token to subprocesses. Pull requests exercise the logic with synthetic responses.
- **Android**. When `android/` is absent, the monitor reads five data files from `feature/airq-native-preview`, covering the catalog, three lockfiles and Gradle verification metadata. It never runs preview build logic. A daily scan reflects the branch at checkout time. The app release runtime graph, test/build inputs and extra verified metadata are distinguished. A runtime graph can include a platform BOM or a library subsequently removed by shrinking. It cannot identify what is installed on a phone.
- **Native candidate**. [Source inventory](../security/sources.lock) records the twelve public download pins of a separate build experiment. Google Health API [Golden Gate](https://github.com/Google-Health-API/golden-gate/tree/b8a6f2552e12aaf92c1549dc88a41c9b7e73f1aa), [BitGatt](https://github.com/Google-Health-API/bitgatt/tree/0828a683bc77925c5f459c09acd3fb1bcab3258a), [Mbed TLS 3.6.8](https://github.com/Mbed-TLS/mbedtls/releases/tag/mbedtls-3.6.8) and five Maven artifacts are candidates only. A commit lookup and the extra OSS-Fuzz version query can miss advisories. No third-party source is executed or included in AirQ by this workflow. No hardware behavior is implied.
- **Build tools**. Only verified Gradle and Kotlin archives are indexed. The excluded Kotlin scripting host is checked in the build and monitor. Dependencies also present in included JARs remain in scope. See [toolchain limitations](TOOLCHAIN.md). The scanner binary is [OSV-Scanner 2.7.1](https://github.com/google/osv-scanner/releases/tag/v2.7.1) for Linux x86-64, checked against a fixed SHA-256 before execution.
- **External services**. OSV receives public package versions or source commits. GitHub serves public releases, commits and advisory metadata, and receives CodeQL results. Public logs can show counts, package coordinates and advisory IDs. Never place private dependencies, user records, credentials or proprietary sources in this inventory.

[Dependabot version updates for the preview](https://docs.github.com/en/code-security/reference/supply-chain-security/dependabot-options-reference#target-branch) do not provide preview security PRs. GitHub security updates rely on the default-branch dependency graph. When Android moves to `main` remove `target-branch`, retire the sparse checkout and verify [Gradle dependency submission](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories). The read-only OSV job provides independent coverage today. If C/C++ sources are added, extend the inventory and add native CodeQL analysis before release.

## Temporary Kotlin analysis compatibility

[CodeQL 2.27.7 cannot extract Kotlin 2.5.0](https://github.com/github/codeql/issues/23167). Keep the product and simulation build at 2.5.0. Only the CodeQL job uses [2.4.21](https://github.com/JetBrains/kotlin/releases/tag/v2.4.21), the latest compatible stable release at review. It verifies the archive checksum and extracts four JVM JARs. The compiler receives only the core Kotlin source files, a standard library and fixed options. It uses a restrictive serial filter. Generated classes are discarded without execution. The inventory includes these four packages under `codeql-jvm-only`.

[JetBrains identifies four issues fixed in 2.5.0](https://blog.jetbrains.com/kotlin/2026/12/kotlin-ecosystem-security-digest-1-copy/) affecting KAPT snapshots, Multiplatform metadata, Native distribution unpacking and Kotlin/JS packages. The isolated JVM analysis does not invoke those features or load compiler plugins. Do not extend this temporary compiler to Gradle, Android, scripts, build artifacts or tests. Review the exception monthly and remove `scripts/codeql_kotlin.py` plus the associated pins when CodeQL supports the current compiler. Recheck any future advisory against both versions. The extraction covers the five core and test Kotlin files. Review Gradle Kotlin DSL scripts and changes in compiler semantics separately.

## Run locally

Use a patched Linux x86-64 environment with Python 3.11+, curl, Git, unzip, Node and JDK 21. From the repository root with the preview branch fetched, run these commands in a new shell. The preview directory holds data only.

```bash
set -euo pipefail
preview="$(mktemp -d)"
git archive origin/feature/airq-native-preview android/app/gradle.lockfile \
  android/fixture/gradle.lockfile android/settings-gradle.lockfile \
  android/gradle/verification-metadata.xml android/gradle/libs.versions.toml | tar -x -C "$preview"
bash scripts/check-pins.sh
python3 -B scripts/test_security_monitor.py
python3 -B scripts/security_monitor.py --preview "$preview" --monthly
./gradlew --no-daemon --warning-mode=fail check
```

Use `--registries` for a direct version comparison alongside the inventory. The comparator only reports stable versions and does not edit the project. Use `--feeds-only` to isolate upstream failures when investigating a job. It cannot replace the inventory or release gate. Local feed checks use public anonymous requests. If GitHub reports an exhausted allowance, wait for its reset or use the trusted main workflow. Do not add personal credentials.

Use `--cache` with an owner-only directory to reuse checksum-verified public tools. The local Maven inventory is `build/security/maven.cdx.json`. The scanner must return exactly its expected set of names and versions. Separate OSV batch responses must account for every query. Inspect the run conclusion even if the previous inventory file remains on disk.

## Respond to a failure

1. **Identify the scope.** Distinguish an advisory match from an incomplete service response or a revised upstream notice. Retry transient service errors without suppressing the check. If a high-impact issue might affect shipped code, suspend distribution and investigate privately.
2. **Establish impact.** Check affected and fixed versions, source provenance, enabled features and the resolved release graph. Consult the original bulletin. Use synthetic regression inputs. An empty OSV response cannot attest to safety, ownership or device compatibility.
3. **Update deliberately.** Select a maintained compatible fix. Verify release checksums independently. Update the version catalog, dependency locks and verification metadata together. Review any new transitive artifact. Match Action tags to full commit SHAs. Keep Gradle, Kotlin, scanner and wrapper hashes consistent across all checks. For a native change reproduce the source build and verify its licence and complete inventory before changing the lock digest.
4. **Reconcile upstream notices.** Review each new or revised bulletin first. The six GitHub feed fingerprints in `scripts/security_monitor.py` cover sorted GHSA IDs and update times via `feed_hash`. A feed change requires a documented impact decision. Check [Mbed TLS notices](https://mbed-tls.readthedocs.io/en/latest/security-advisories/) against the latest commit touching `security-advisories` in [mbedtls-docs](https://github.com/Mbed-TLS/mbedtls-docs). Never refresh a digest merely to turn a job green.
5. **Verify before release.** Require green simulation, dependency and CodeQL checks on the reviewed source. Run `bash scripts/check-release.sh` with the Android SDK available. It reruns the monitor, simulation, release unit-test task and lint, refusing a preview substitute. Run the Android fixture and emulator tests separately. Inspect the final unsigned package with `scripts/verify-apk.py` from the Android project and review permissions and native libraries before any separately authorised signing. A local script cannot prevent a developer bypassing it with a direct build.
6. **Record and recover.** Document the affected scope, fix and test evidence. If there is no safe fix, hold release or disable the affected feature. Revert only to a reviewed safe version. No dependency PR is merged automatically.

## Maintenance dates

[Mbed TLS 3.6 support ends on 28 March 2027](https://github.com/Mbed-TLS/mbedtls/releases). The monitor warns from 90 days before that date and blocks on the date itself. Plan a tested migration to a supported line or retire the candidate. A major TLS upgrade needs compatibility review.

Monthly, also check the [Android Gradle plugin](https://developer.android.com/build/releases/gradle-plugin), [SDK and build tools](https://developer.android.com/tools/releases/build-tools), [NDK](https://developer.android.com/ndk/downloads/revision_history), CMake, JVM, Node, hosted runner image and upstream maintenance status. Review vendor notices, shaded libraries, firmware and native build options separately. These have no complete automated coverage.
