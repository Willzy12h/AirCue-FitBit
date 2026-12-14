# Native architecture

The system binds a personal-profile notification listener. AirQ keeps rules between visits, with no persistent Bluetooth connection, periodic scan, wake lock or foreground-service notification. Its UI and listener share an application-scoped model. The browser [studio](../design/README.md) is an independent design reference.

```mermaid
flowchart TD
    UI[Compose controls] --> Rules[Atomic private settings]
    N[System notification listener] --> Gate[Source, profile, occurrence, age]
    Gate --> Policy[Permission, quiet hours, DND, pause]
    Rules --> Policy
    Policy -->|No match or uncertain| Drop[Discard]
    Policy -->|Phone| Local[Bounded Android vibration]
    Policy -->|Wrist| Owner[Selected association and live encrypted LE bond]
    Owner -->|Unavailable| Drop
    Owner -->|Direct| Check[Short opportunistic GATT client]
    Owner -->|Bridge| Signal[Temporary local pattern label]
    Check -->|Immediate Alert available| Guard[Guard and journal each request]
    Check -->|Missing or busy| Release[Close only this client]
    Guard --> Release
    Release -->|Uncertain outcome| Hold[Persistent recovery hold]
```

## Responsibilities

| File | Responsibility |
| --- | --- |
| [MainActivity.kt](../android/app/src/main/kotlin/dev/airq/MainActivity.kt), [Components.kt](../android/app/src/main/kotlin/dev/airq/Components.kt) | Compose screens, permissions, confirmation and Day/Night palettes |
| [Settings.kt](../android/app/src/main/kotlin/dev/airq/Settings.kt) | Versioned rules, selection, non-backup atomic files and delivery marker |
| [Alerts.kt](../android/app/src/main/kotlin/dev/airq/Alerts.kt) | Personal notification metadata, baseline, occurrence lifetime and cancellation |
| [Delivery.kt](../android/app/src/main/kotlin/dev/airq/Delivery.kt) | One non-queuing worker, optional bridge, phone output and aggregate counters |
| [Band.kt](../android/app/src/main/kotlin/dev/airq/Band.kt) | Association, security checks and bounded standard-service adapter |
| [Core](../core/README.md) | Timing, duplicate suppression, lease policy, outcomes and synthetic transports |
| [Fixture](../android/fixture) | Isolated emulator event source. No app dependency or distribution. |

## Notification ingress

- Start after unlock, valid settings and a connected listener. A baseline after bind or allowlist change treats already posted keys as old. Android may deliver broad notification objects. Discard foreign profiles, unknown sources, bridge packages and AirQ before reading alert metadata. Titles, senders, bodies, phone numbers, actions and OTPs are never used.
- Accept an alerting, non-ambient channel with sound or vibration. Drop summaries, group children suppressed by a summary, ongoing events and ordinary updates. App calls require explicit per-app opt-in and Android incoming CallStyle metadata. A transition to active or removed ends the occurrence. There is no second telephony path or repeating call loop.
- Keep notification keys transiently in the listener. A key reuse needs a fresh OS audible-alert timestamp or a new occurrence after removal. Ignore suspect post times and events at least 12 seconds old. Pending events are invalidated on listener loss, relevant settings changes and time changes. No queue is restored after process death.
- One event runs at a time. Coalesce within 1.5 seconds globally and five seconds per source. Standard client failures back off for 15, 60 and 300 seconds, evaluated on the next fresh eligible event. No timed attempt replays an old alert. A rapid series may yield one vibration. Recheck eligibility before each new pulse.

## Quiet and handover

Seven optional local windows use the starting day's weekday, including across midnight. Intervals include the start and exclude the end. The schedule follows the phone's time zone. Durations compare both wall time and elapsed time, so a clock change or reboot can conservatively extend a pause. With DND following on, restrictive and unknown states both block delivery. Samsung Sleep is followed only through DND. Health records are unnecessary.

A sync break updates local policy, invalidates in-flight work and waits for the worker to drain before launching Google Health. It cannot measure sync, release another application's client or observe a private session. AirQ itself never asks for a high-priority link, negotiates a new MTU, creates a bond or disconnects the shared physical link. Out-of-range events are discarded.

## Ownership and delivery

Read [decision 0001](decisions/0001-existing-link.md) and [the standard service boundary](decisions/0002-standard-alert.md). The Android adapter obtains the exact selected app association, checks its saved digest and independently checks the current transport-specific bond, connected state and AES encryption for that device. It constructs a Link only after these checks. The pure identity resolver is a separate evidence model. There is no privileged permanent identity API in this app.

AirQ uses one of three routes. There is no silent fallback. Phone requests use Android's notification vibration policy. Direct Bluetooth checks a standard service with a bounded opportunistic client. A separately opted-in bridge receives a pattern label through the normal notification system. The bridge controls its own delivery, pairing, latency, retries and sync. Submitted and felt remain different outcomes.

## Persistence and permissions

Rules, schedules, a selection generation and a hashed address check live in private non-backup storage. A digest is pseudonymous, not an encryption mechanism. A separate persistent marker blocks wrist attempts after an interrupted direct operation until the owner checks it. Storage errors block delivery. Optional counts clear on process exit. No event history is persisted.

Notification access uses the Android system binding permission. Nearby devices connect is for wrist verification and direct output. Notification posting is requested only for bridge mode. Vibration is for phone delivery. The app queries launcher-visible apps and a short integration list. It requests no Internet, location, BLE scan, health, telephony, contacts, Accessibility, unrestricted package inventory or DND modification permissions.

## References

[Notification listener](https://developer.android.com/reference/android/service/notification/NotificationListenerService) · [work profiles](https://developer.android.com/work/managed-profiles) · [Android 17 behaviour changes](https://developer.android.com/about/versions/17/behavior-changes-all) · [background BLE](https://developer.android.com/develop/connectivity/bluetooth/ble/background) · [foreground service restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) · [Samsung Sleep mode](https://www.samsung.com/us/support/answer/ANS10001357/) · [Health Connect write guidance](https://developer.android.com/health-and-fitness/health-connect/write-data).
