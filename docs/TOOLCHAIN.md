# Toolchain and advisory review

**Checked 14 December 2026.** Prefer the newest stable, supported, patched toolchain that passes compatibility and security checks. Retain precise version pins. Review fresh upstream data before each native build or release. Do not treat this dated snapshot as a permanent safety claim.

## Actual build

| Item | Pin and verification |
| --- | --- |
| Gradle | [9.9.4](https://docs.gradle.org/9.9.4/release-notes.html), binary archive and official wrapper JAR [SHA-256 values](https://gradle.org/release-checksums/) |
| Kotlin/JVM CLI | [2.5.0](https://github.com/JetBrains/kotlin/releases/tag/v2.5.0), public compiler ZIP SHA-256 from the upstream release asset metadata, enforced in scripts/check.sh |
| CI | [actions/checkout v7.0.1](https://github.com/actions/checkout/releases/tag/v7.0.1) at full commit 3d3c42e5aac5ba805825da76410c181273ba90b1, read-only token without stored credentials |
| Local runtime | OpenJDK 21.0.13.1 and Node 24.24.0. The runner must maintain patched runtimes. No npm dependencies. |
| Root simulation | Kotlin standard library and offline studio. The separate Android build is described below. |

Gradle 9.9.4 supersedes 9.9.3. Its 10 December release fixes [GHSA-586q-8676-p43g](https://github.com/gradle/gradle/security/advisories/GHSA-586q-8676-p43g) and [GHSA-882j-w269-vr32](https://github.com/gradle/gradle/security/advisories/GHSA-882j-w269-vr32). Kotlin 2.5.0 includes fixes affecting KAPT, Native and Multiplatform tooling. None of those three workflows is used. Gradle's own embedded Kotlin for build scripts is distinct from the reviewed standalone CLI for project sources. See [JetBrains advisories](https://www.jetbrains.com/privacy-security/issues-fixed/?product=Kotlin).

## What the scan found

We inspected the Maven metadata in the two verified tool distributions. 317 distinct versioned coordinates were checked with [OSV batch queries](https://google.github.io/osv.dev/post-v1-querybatch/). One matched advisory was [GHSA-xxph-c9ww-hj94](https://github.com/advisories/GHSA-xxph-c9ww-hj94), Guava 33.6.0-jre bundled in the optional Kotlin main-kts scripting host. The checked build omits that JAR during extraction and asserts its absence. The official upstream ZIP still contains it. The Gradle distribution has Guava 33.7.2-jre.

The compiler contains some embedded Guava classes whose exact version could not be established from Maven metadata. As defence in depth, the Kotlin compilation and test JVMs reject Java object deserialisation with a restrictive serial filter. Only synthetic, local test data is used. Do not apply the same JVM option to Gradle itself without separate compatibility testing.

Separate OSV queries for Kotlin stdlib, compiler and compiler-embeddable 2.5.0 and checkout v7.0.1 plus the pinned checkout commit returned no matches at the time. The public Gradle advisories and release notes are the primary checks for Gradle itself.

A matching package name is not proof of exploitability. Likewise, absence of a match cannot establish there are no vulnerabilities. This review does not cover every shaded component, the transitive JavaScript dependencies within GitHub's own action bundle, all host binaries, device firmware or unlisted dependencies. No clean security certification is claimed.

## Repeating the review

1. Confirm the exact published releases, compare wrapper JAR and ZIP digests to independent upstream release metadata and review changes to the launcher scripts. Never accept new checksums automatically after a failure.
2. Place the two official, unchanged ZIPs (gradle-9.9.4-bin.zip and kotlin-compiler-2.5.0.zip) in a temporary directory. Run `python3 scripts/audit-tools.py /path/to/archives`. It checks both digests, queries OSV with public component names and versions only, reports any excluded match and fails on other matches or service failure. It never submits source files. Review the extraction rule when refreshing pins. An offline build does not rerun the online audit.
3. Run `bash scripts/check-pins.sh` before executing the wrapper, then `./gradlew --no-daemon --warning-mode=fail check`. Review all new advisories and exposures. For any relevant unmitigated issue, patch, replace or remove the component before release. Document reachability, impact, owner and next review for any residual concern.
4. Check GitHub dependency graph coverage and available vulnerability alerts after import. Weekly update proposals are configured for Gradle and Actions. The standalone CLI URL, SHA pins and distribution components also require manual review. Never auto-merge a toolchain change.

## Android build

The native project uses the same Gradle wrapper. Android Gradle Plugin **9.5.3** supplies built-in Kotlin, with the Compose compiler plugin **2.5.0**, Compose BOM **2026.12.00**, Activity **1.13.0**, Lifecycle **2.11.1** and Core **1.19.1**. Compile with SDK **37.2** and Build Tools **37.0.0**. Target API 37, minimum 35. Wrist features require 37. The SDK minor version is required by the selected libraries.

See the [AGP notes](https://developer.android.com/build/releases/agp-9-5-0-release-notes), [Kotlin matrix](https://kotlinlang.org/docs/gradle-configure-project.html), [Android Kotlin support](https://developer.android.com/build/kotlin-support) and [Compose BOM](https://developer.android.com/develop/ui/compose/bom). The standalone Kotlin Gradle plugin's documented fully supported range may lag the Gradle and Android pins. Keep the Gradle plugin and built-in Kotlin distinct. Treat build and lint evidence as local compatibility evidence only.

- Pin exact direct versions in the [catalogue](../android/gradle/libs.versions.toml). Restrict repositories to Google Maven and Maven Central. [Lockfiles](../android/app/gradle.lockfile) cover resolved project configurations. [Verification metadata](../android/gradle/verification-metadata.xml) covers the Android dependency and plugin graph with SHA-256 verification. This is checksum verification, without a general author-signature guarantee. The Linux AAPT2 binary is explicitly pinned.
- The first Android advisory lookup found no matches on the 100 release graph entries. Nine tool or metadata entries required review. Some older coordinates were requested metadata or only selected by the fixture. [Build and lint constraints](../android/build.gradle.kts) select these patches without rewriting release dependencies.

| Tooling | Pinned fix | Advisory |
| --- | --- | --- |
| Guava | 33.8.0-jre | [GHSA-xxph-c9ww-hj94](https://github.com/advisories/GHSA-xxph-c9ww-hj94) |
| Commons Lang | 3.22.0 | [GHSA-j288-q9x7-2f5v](https://github.com/advisories/GHSA-j288-q9x7-2f5v) |
| HttpClient | 4.5.14 | [GHSA-7r82-7xv7-xcpj](https://github.com/advisories/GHSA-7r82-7xv7-xcpj) |
| jose4j | 0.9.7 | [GHSA-3677-xxcr-wjqv](https://github.com/advisories/GHSA-3677-xxcr-wjqv) |
| Bouncy Castle PKIX, Provider and Util | 1.87 | [GHSA-wg6q-6289-32hp](https://github.com/advisories/GHSA-wg6q-6289-32hp), [GHSA-9pwp-9qqc-pr26](https://github.com/advisories/GHSA-9pwp-9qqc-pr26), [GHSA-qp49-qgx5-5m26](https://github.com/advisories/GHSA-qp49-qgx5-5m26) |
| JDOM | 2.0.6.1 | [GHSA-2363-cqg2-863c](https://github.com/advisories/GHSA-2363-cqg2-863c) |
| Kotlin Gradle plugin | 2.5.0 | [GHSA-r937-wjx7-w2jp](https://github.com/advisories/GHSA-r937-wjx7-w2jp) |

Repeat `python3 scripts/audit-android.py` for OSV metadata queries and `python3 scripts/audit-origin.py` for fresh upstream comparisons of the primary dependencies and reviewed patches. The latter re-fetches selected bytes over HTTPS. It cannot detect compromise of the upstream repository itself. Do not accept an unexplained checksum mismatch. For upgrades, examine the resolved dependency tree and lock diff, review advisories and independently compare hashes before accepting new verification entries.

The [APK check](../scripts/verify-apk.py) limits native code to AndroidX graphics path. Inspect native alignment, final permissions and release exports separately. No proprietary tracker libraries, third-party Bluetooth binaries or private signing credentials belong in Git. CI uses pinned [upload-artifact v7.0.2](https://github.com/actions/upload-artifact/releases/tag/v7.0.2) for short-lived synthetic screenshots only. The fixture uses the standard debug identity. A [test script](../scripts/optimised-ui.sh) copies the optimised app with a fresh one-day test certificate for the isolated virtual phone. It verifies the copy’s contents. The production output stays unsigned in CI and the runner never receives a distribution key.

The virtual phone uses Android Command-line Tools 22.0 to create the AVD and checks the target before boot. Older image tools can incorrectly resolve minor API versions. See the [runner report](https://github.com/ReactiveCircus/android-emulator-runner/issues/482#issuecomment-5915604980) and the [Android Emulator memory requirement](https://developer.android.com/studio/releases/emulator). Allow 4 GiB RAM and a writable 8 GiB data partition. Test only after unlock, storage and service checks pass. The SDK manager selects a stable system image and emulator for synthetic testing. Neither ships inside AirQ.
