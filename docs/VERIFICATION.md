# Verification record

**14 December 2026 · AirQ 0.3.0.** Synthetic inputs only. No owner phone, Bluetooth tracker, Google Health session, real notifications or sleep records were accessed.

- The standalone Gradle check passed **84 Kotlin cases** and **126 browser-state renders**. [Named checks](simulation-results.txt) include profile filtering, unknown identity, shared vs exclusive channels, new messages under a reused key, quiet-hour boundaries, backoff, cancellation, unconfirmed stops and recovery. The design harness uses a document stub.
- The Android module has a separate [workflow](../.github/workflows/android.yml). Its fixture emits generated events in a disposable emulator only. The debug package is distinct from the release package. Any confirmation button exercised by automation tests the UI transition only.
- Optimised unsigned release assembled using Gradle 9.9.4 with strict verification, offline. Debug and release lint reported no issues. The APK passed manifest, permission, native-library, 64-bit ELF and 16 KiB ZIP alignment checks. AndroidX graphics path was the only native library family.
- OSV returned zero advisory matches across 336 Android Maven coordinates including 100 release graph entries. All 530 retained artifact hashes matched after the toolchain update. The final inventory contains 561 artifact pins. Fresh upstream comparisons matched 23 selected downloads. All four packaged native libraries matched verified AndroidX bytes.
- The [toolchain review](TOOLCHAIN.md) lists the security scope and limitations. Never infer an absence of vulnerabilities from a clean lookup.
- Wrist service support, felt timing, encrypted link continuity, bridge behaviour, background survival on a specific phone, battery drain and Google Health sync times remain unmeasured. Use [the validation plan](VALIDATION.md) before relying on wrist delivery.
