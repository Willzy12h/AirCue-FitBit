# Toolchain and advisory review

**Checked 13 December 2026.** Prefer the newest stable, supported, patched toolchain that passes compatibility and security checks. Retain precise version pins. Review fresh upstream data before each native build or release. Do not treat this dated snapshot as a permanent safety claim.

## Actual build

| Item | Pin and verification |
| --- | --- |
| Gradle | [9.9.4](https://docs.gradle.org/9.9.4/release-notes.html), binary archive and official wrapper JAR [SHA-256 values](https://gradle.org/release-checksums/) |
| Kotlin/JVM CLI | [2.5.0](https://github.com/JetBrains/kotlin/releases/tag/v2.5.0), public compiler ZIP SHA-256 from the upstream release asset metadata, enforced in scripts/check.sh |
| CI | [actions/checkout v7.0.1](https://github.com/actions/checkout/releases/tag/v7.0.1) at full commit 3d3c42e5aac5ba805825da76410c181273ba90b1, read-only token without stored credentials |
| Local runtime | OpenJDK 21.0.13.1 and Node 24.24.0. The runner must maintain patched runtimes. No npm dependencies. |
| Application runtime | JVM simulation uses the Kotlin standard library only. No external repositories in this Gradle project, Android packages, wearable libraries or Gradle plugins from outside the distribution. |

Gradle 9.9.4 supersedes 9.9.3. Its 10 December release fixes [GHSA-586q-8676-p43g](https://github.com/gradle/gradle/security/advisories/GHSA-586q-8676-p43g) and [GHSA-882j-w269-vr32](https://github.com/gradle/gradle/security/advisories/GHSA-882j-w269-vr32). Kotlin 2.5.0 includes fixes affecting KAPT, Native and Multiplatform tooling. None of those three workflows is used. Gradle's own embedded Kotlin for build scripts is distinct from the reviewed standalone CLI for project sources. See [JetBrains advisories](https://www.jetbrains.com/privacy-security/issues-fixed/?product=Kotlin).

## What the scan found

We inspected the Maven metadata in the two verified tool distributions. 317 distinct versioned coordinates were checked with [OSV batch queries](https://google.github.io/osv.dev/post-v1-querybatch/). One matched advisory was [GHSA-xxph-c9ww-hj94](https://github.com/advisories/GHSA-xxph-c9ww-hj94), Guava 33.6.0-jre bundled in the optional Kotlin main-kts scripting host. The checked build omits that JAR during extraction and asserts its absence. The official upstream ZIP still contains it. The Gradle distribution has Guava 33.7.2-jre.

The compiler contains some embedded Guava classes whose exact version could not be established from Maven metadata. As defence in depth, the Kotlin compilation and test JVMs reject Java object deserialisation with a restrictive serial filter. Only synthetic, local test data is used. Do not apply the same JVM option to Gradle itself without separate compatibility testing.

Separate OSV queries for Kotlin stdlib, compiler and compiler-embeddable 2.5.0 and checkout v7.0.1 plus the pinned checkout commit returned no matches at the time. The public Gradle advisories and release notes are the primary checks for Gradle itself.

A matching package name is not proof of exploitability. Likewise, absence of a match cannot establish there are no vulnerabilities. This review does not cover every shaded component, the transitive JavaScript dependencies within GitHub's own action bundle, all host binaries, future Android/native dependencies or firmware. No clean security certification is claimed.

## Repeating the review

1. Confirm the exact published releases, compare wrapper JAR and ZIP digests to independent upstream release metadata and review changes to the launcher scripts. Never accept new checksums automatically after a failure.
2. Place the two official, unchanged ZIPs (gradle-9.9.4-bin.zip and kotlin-compiler-2.5.0.zip) in a temporary directory. Run `python3 scripts/audit-tools.py /path/to/archives`. It checks both digests, queries OSV with public component names and versions only, reports any excluded match and fails on other matches or service failure. It never submits source files. Review the extraction rule when refreshing pins. An offline build does not rerun the online audit.
3. Run `bash scripts/check-pins.sh` before executing the wrapper, then `./gradlew --no-daemon --warning-mode=fail check`. Review all new advisories and exposures. For any relevant unmitigated issue, patch, replace or remove the component before release. Document reachability, impact, owner and next review for any residual concern.
4. Check GitHub dependency graph coverage and available vulnerability alerts after import. Weekly update proposals are configured for Gradle and Actions. The standalone CLI URL, SHA pins and distribution components also require manual review. Never auto-merge a toolchain change.

## First native milestone

Recheck the [AGP release notes](https://developer.android.com/build/releases/agp-9-5-0-release-notes), [Kotlin compatibility matrix](https://kotlinlang.org/docs/gradle-configure-project.html), [Android Kotlin support](https://developer.android.com/build/kotlin-support) and [Compose BOM](https://developer.android.com/develop/ui/compose/bom). AGP 9.5.0 and BOM 2026.12.00 are dated candidates only. Kotlin Gradle plugin 2.5.0 lists full support through Gradle 9.8.1 and AGP 9.4.1. Newer versions need verification. The present build uses the Kotlin CLI to avoid depending on that plugin combination. No Android compatibility claim follows from a passing JVM build.

For Android use supported built-in Kotlin where appropriate, check D8/R8 support, pin exact versions in a catalogue, permit only reviewed repositories and use [dependency locking](https://docs.gradle.org/current/userguide/dependency_locking.html) plus [strict dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html). Review the initial trust material independently. Reject dynamic and preview versions by default. Generate an inventory of direct, transitive and native components including source revisions and licences, check current OSV, GitHub and upstream advisories, inspect merged permissions and run lint and tests on every release candidate. No unreviewed AARs, native blobs or release signing in CI.
