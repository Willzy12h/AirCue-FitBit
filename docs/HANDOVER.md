# Continue from 0.2.0

**13 December 2026.** AirQ combines Signal’s rhythm display with Comfort’s larger controls. Keep labels short and the same controls in the same positions across themes and status changes. Most returning visits should take a single tap to get to a rule.

## Completed

The studio shows linked day and night themes and a short architecture walkthrough. Pure Kotlin policy, the explicit identity resolver, a narrow existing-link contract and synthetic checks live in core. The project has a local verification script and a read-only simulation workflow. No Android shell, real Bluetooth client, notification access, health access, APK, signing key or release is part of this milestone.

## Security handover · 14 December 2026

Follow [security checks](SECURITY-CHECKS.md) and [decision 0003](decisions/0003-security-monitoring.md). The Android preview has progressed on `feature/airq-native-preview`. Keep its data-only scan separate from this branch until review. When integrating Android, reconcile Dependabot targets, enable resolved dependency submission on the trusted default branch and run the release gate. Review the candidate TLS upgrade before 28 March 2027.

If a registry limits Dependabot, inspect the independent Android release comparison. Check both jobs in Dependency security. A green inventory alone leaves feed coverage unconfirmed. Never add a personal token to work around an upstream error.

## Offline demo safety

Keep the design simulator’s screen and scenario names restricted to the fixed menu keys. Preserve empty clock edits for the existing validation message and accept only canonical minute values for saved valid times. Cover changes with the synthetic cases in `scripts/check-design.mjs` and both themes. The simulator has no Android delivery path.

## Original Android milestone plan

Build the selected design as a Kotlin/Compose Android shell with an injected fake event source and fake tracker. Preserve core and design as references. Keep this milestone free of real device, health, telephony and notification access. Do not install, sign, distribute or publish an app. Work through the following in order.

1. Run the simulation suite and record the baseline. Use [the design specification](DESIGN.md) for the shared layout and both palettes. Extend the verified Gradle 9.9.4 simulation wrapper with a compatible Android toolchain, version catalogue and app/core boundaries. Follow [toolchain policy](TOOLCHAIN.md) before adding dependencies. Verify tool and SDK compatibility at that time.
2. Implement UI state, back navigation, accessible reusable pattern rows, settings, setup and simulated failure paths. No automatically selected real device. Persist only private synthetic config during this stage. Include first-run and migration tests.
3. Connect the native UI to the Kotlin policy with a fake clock, fake journal, synthetic Android event mapper and in-memory lease. Test a listener rebind, time-zone changes, duplicate callbacks and transitions during a call. Exercise large text and both themes.
4. Present screenshots, test outcomes, permission inventory, remaining differences from the chosen concept and a short list of hardware questions. Update the decision records and this handover. Stop before hardware integration.

## Later gates

Review the fitbit_air native core at the exact revision in decision 0001. Do not assume the published package matches it. Require a safe way to confirm one existing peer, read contention status, respect per-pulse cancellation, preserve settings and release resources. A source dependency is optional. No pairing workaround is acceptable. If these conditions fail, keep the working solution and report why.

Read [validation](VALIDATION.md) before proposing a hardware test. Hardware and call compatibility still need separate validation. Do not request notification exports, health data or pairing identifiers.
