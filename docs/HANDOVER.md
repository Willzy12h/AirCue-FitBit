# Continue from AirQ 0.3.0

AirQ now has a native app in **android/app** and a separate synthetic event fixture. The original Day and Night studio remains a design reference. The root project runs independent policy checks without the Android SDK. Use the same root wrapper with **-p android** for the app. Follow [the README](../README.md), [native contributor notes](../android/AGENTS.md) and [verification record](VERIFICATION.md).

## Current product decisions

- Keep a personal notification listener available between visits. Never hold the radio open in anticipation of an alert. The sync-break action waits for AirQ’s worker to complete and then opens Google Health. It does not read health data or control another app.
- Test the same explicitly selected tracker before activation. Direct Bluetooth uses only the standard service if available. An Android stack submission is not receipt by the wrist. No vendor settings, session reset, automatic fallback or repeated ringing.
- Phone output works independently. Bridge compatibility is opt-in, depends on another app and is subject to that app's own selection and sync policy. AirBridge Full sets one pattern per source package. Air Relay keyword rules can distinguish the short labels.
- Day and Night keep the same structure. Use concise labels. Fixed primary actions yield to scrolling on small-height or enlarged-text configurations. Every release should check the relevant layouts.
- One active source has one rhythm. Calls require explicit per-app selection. Schedules, DND, time-limited silence and manual pauses apply to all routes. Personal app data and the mapping to a tracker remain on the phone.

## Future work requiring evidence

1. Only with specific permission, run [the physical device plan](VALIDATION.md) on the owner's devices. Start with phone-only synthetic inputs and no wrist writes. Establish a Google Health sync baseline. Never use someone else's device as a negative test.
2. Determine whether the chosen Air actually supports the standard service and whether Android can resolve the existing encrypted LE identity. If either is absent, retain the block. Do not escalate to a private protocol, copy keys or reset a session.
3. If an existing bridge is used, measure its own routing, cooldowns and sync side effects separately. Stop on unexpected writes, interference, unresolved ownership or ambiguous cleanup. Verify no missed alerts replay.
4. Review Android and Samsung background behaviour, screen-off delivery, text scaling, TalkBack and battery consumption. Recheck all pins and build advisories before an update. Keep the signing identity stable and outside source control.

Never treat a CI pass as hardware evidence. A request to build or review code by itself does not grant access to the owner’s phone, notifications or health records.
