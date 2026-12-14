# AirQ setup and recovery

## First use

1. Open AirQ and tap **Choose delivery**. **Phone only** needs Android 15 or later. Both wrist routes require Android 17 and the existing tracker pairing. Do not unpair the tracker.
2. For wrist delivery, connect your own Air in Google Health first. Grant Nearby devices in AirQ. **Confirm my Air** requests one exact Android association. Stop if the device is unfamiliar. No fallback device will be selected. **Forget selection** removes AirQ’s local selection. It leaves Android’s association and the Google Health pairing in place.
3. Add a single app from your personal profile. Pick **Single**, **Double**, **Triple** or **Spaced double**. Calls are optional for each app. AirQ accepts an incoming CallStyle event only when the publishing app provides the Android metadata. It does not read call history or keep ringing.
4. Review Android notification access. This special access is broad. Grant it only if you are comfortable with the scope. If your system or administrator blocks access, leave alerts off. An inactive listener can be checked in **Settings → Notification access**. AirQ does not request Accessibility service access.
5. Tap **Test**. The visual preview is separate. Only tap **I felt it** after feeling the correct device. Turn on the home switch once access and a rule are ready. Change an existing rule by tapping its row. **Off** keeps its place.

## Choosing wrist delivery

**Direct Bluetooth.** A short test looks for the standard Immediate Alert service on the selected, connected and encrypted Air. If absent, direct delivery is unavailable. AirQ sends only mild alert and stop requests. It never edits Fitbit’s intensity or takes over the private Google Health channel. Android submission is the strongest result AirQ can observe. Check the wrist separately. If a test is ambiguous, review **Settings → Checks**. Confirm an alert stopped only after checking the tracker. A missing service or disconnected tracker is a reason to stop, never to repair or reset pairing.

**Via a bridge.** AirQ will publish a short local notification. Other notification readers can see the pattern label. Select exactly one supported listener in Android, check the bridge has the same Air selected, enable only AirQ for the alerts it should relay, and disable overlapping rules. Enable **Signal permission** in AirQ. Keep the channel at default importance with sound and vibration off. The five-second expiry removes the local signal. It cannot retract commands already accepted by another app.

- [AirBridge Full](https://github.com/ashu-sa/AirBridge/releases/tag/v1.3.5) uses one pattern for the AirQ package. The calls-only edition cannot read these signals. AirQ checks the Full signing certificate against the public release fingerprint.
- [Air Relay](https://play.google.com/store/apps/details?id=dev.airpulse.airrelay) is checked by package, Play installer and enabled listener. This does not authenticate the installed version. For different rhythms, configure AirQ in that bridge and use **Single**, **Double**, **Triple** and **Spaced** as keyword rules. Its own consent, cooldown and quiet settings still apply.
- AirQ cannot guarantee a bridge’s target, radio use or delivery. Prefer phone delivery if these conditions cannot be verified. Direct mode never silently falls back to another delivery route.

## Quiet and sync

- **Quiet hours** supports up to seven windows. Choose the day the interval starts. Monday 22:30 to 07:00 includes Tuesday morning until 07:00. Times follow the phone. A quiet period mutes calls and manual tests. Samsung Sleep is followed when it enables Android Do Not Disturb. No sleep detection or Health Connect access is used.
- **Pause** offers 30 minutes, one hour, the next 07:00 or until resumed. **Google Health** offers 5, 15 or 30 minutes of silence, waits for AirQ to release its work, then opens the companion if installed. Refresh inside Google Health. AirQ cannot detect sync completion or force another bridge to release a connection. Ending a sync break leaves an independent pause intact.
- If out of range, AirQ waits for the same secure link and a new alert. It does not scan continuously, own a persistent connection or replay missed alerts. Android may stop background work, and a force stop can require reopening AirQ. If alerts stop, check Android notification access, Bluetooth, DND, rule state and app sleeping settings first.
- **Settings → Checks** can show temporary totals. These count automatic delivery attempts after app and event filtering. They are neither an inbox nor a count of felt vibrations. Disable them or exit the process to discard them.
- Resetting local rules leaves Android permissions and the safety hold unchanged. To stop use, turn alerts off and revoke notification access in system settings. Revoke Nearby devices if no longer needed. Never disable device protection or change an existing pairing to make this app work.
