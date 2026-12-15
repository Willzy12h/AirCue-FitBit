# Verification record · 13 December 2026

- **Local build.** Passed the 64 synthetic Kotlin cases using Gradle 9.9.4, Kotlin CLI 2.5.0, JDK 21 and JVM target 17. Verified the archive digests and wrapper pins. The direct Gradle download was unavailable locally. The offline run used a preloaded, checksum-verified distribution cache and AIRQ_KOTLIN_ZIP. Ran the wrapper with --offline --no-daemon --warning-mode=fail check. See [test results](simulation-results.txt) and [toolchain review](TOOLCHAIN.md). See the Actions tab separately for hosted runner results.
- **Studio.** Node 24.24.0 rendered nine screens in seven states in both themes, producing 126 combinations. Additional assertions check setup, explicit selection, cancellation, invalid schedules, app order, new alerts after reconnect, suppression and navigation. These use a document stub.
- **Browser.** Compared the Home button positions across seven states in desktop Chromium and checked a keyboard pattern change, visual preview and save. Reviewed phone-width frames of 320, 360 and 412 CSS pixels in the same browser, including Night, quiet hours, patterns and setup. This is a browser layout check. A native phone, mobile browser and accessibility audit remain outstanding.
- **Hardware.** No Android service, real notification access, health record, BLE operation, Google Health contention, battery test or measured wrist response. The simulated lease is the only transport.

## Security monitor · 14 December 2026

- At simulator revision `460fbd7`, the existing 64 Kotlin cases and 126 theme and state combinations passed. The monitor passed 22 offline tests, including simulated advisory matches, timeouts, missing coverage, stale locks, linked files, unsupported dates, exclusion drift, a missing Android checkout and high-severity SARIF. Actionlint 1.7.12 passed both new workflows.
- The five preview files at `02fd3bb` yielded 336 verified Android versions including 100 on the app release runtime graph. OSV-Scanner 2.7.1 accounted for 622 distinct Maven versions across all scopes after deduplication. Nine additional source, Action and native queries returned no matches at review. The upstream comparison covered six GitHub advisory feeds and the TLS bulletin history. See [coverage limits](SECURITY-CHECKS.md).
- The initial hosted analysis detected two hostname pattern issues. Exact HTTPS repository roots replaced the pattern. Negative tests reject invalid hosts and paths. CodeQL 2.27.7 locally reported no results across five Python files and five core Kotlin files after the fix. Two Gradle Kotlin scripts remain outside that extraction. See the [analysis compatibility limits](SECURITY-CHECKS.md#temporary-kotlin-analysis-compatibility).
- The pre-release check refused the simulator as intended. No Android build, signing, package distribution, tracker or phone tests were part of this change. Hosted run outcomes are recorded in GitHub Actions.

## Offline simulator input handling · 14 December 2026

The first full default-branch CodeQL run flagged the demo’s screen selection. An unknown choice failed the original synthetic test. Only fixed menu keys now reach the renderer. Time edits are limited to the two expected fields and minute-format values or the empty editing state.

- CodeQL 2.27.7 JavaScript security-extended returned no findings locally across the demo and its test after the fix. The 126 existing theme and scenario renders and new negative input tests passed.
- Offline headless Chromium 151 compared the old and new Home, Setup, Quiet hours and Pattern views. All 28 screenshot pairs matched byte for byte across 1440, 320, 360 and 412 CSS pixels. Both themes, keyboard editing and saving, disabled setup, time synchronization and page widths were checked. The browser profile was disposable. No screenshots, user content or identifiers were added.
- The change concerns only the offline simulation. There is no update to the Android preview, pairing, app permissions, signing or distribution.

## Monitoring availability · 14 December 2026

The first hosted Android version update check encountered HTTP 429 from Maven Central. The subsequent direct comparison using Google Maven and the Gradle Plugin Portal verified the six declared stable versions. Dependabot remains separately configured. A later upstream lookup returned HTTP 403 and the audit failed closed. The local environment also exhausted its anonymous allowance.

The revised workflow separates the fixed-origin feed job from dependency scanning. A synthetic monthly run exercises all thirteen GitHub requests, failure codes, access isolation and redirect rejection. The 28 test cases include registry identity checks and prerelease filtering. Live upstream checks on the default branch are recorded separately in GitHub Actions.
