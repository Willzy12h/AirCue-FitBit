# Android architecture

**Scope.** Android 17, one Google Health-managed Fitbit Air, personal-profile notifications. Opening the app after setup should usually mean changing a rule. No feeds, accounts, health-data integration, analytics or permanent connection are planned for v1.

## Current boundary

The Kotlin/JVM core, fake transport and browser studio are separate working artefacts. The studio models screen interactions with a small independent JavaScript state object. No Android API calls, wearable sessions or native dependencies are present. The design below specifies the integration work still to come.

```mermaid
flowchart TD
    UI[Compose screens] --> Config[Local rules and explicit selection]
    Listener[Personal notification listener] --> Map[Drop private and stale inputs]
    SIM[Optional SIM state] --> Map
    Map --> Policy[Policy and occurrence filter]
    Config --> Policy
    Time[Local time and interruption filter] --> Policy
    Policy --> Gate[One selected peer and current evidence]
    Gate -->|Indeterminate| Stop[Discard without replay]
    Gate -->|Verified| Lease[Existing link lease]
    Lease --> Guard[Check again before every pulse]
    Guard --> Return[Verify setting and release client]
    Return -->|Unknown result| Block[Persistent recovery hold]
```

## Planned project boundaries

Extend the current Gradle simulation build to two modules when the native shell is approved. Check the [build policy](TOOLCHAIN.md) before resolving any Android dependencies. Keep the present source paths.

| Location | Responsibility | State |
| --- | --- | --- |
| core/src/main/kotlin/airq | Event, schedule, identity, relay and adapter contracts | Working JVM implementation |
| core/src/test/kotlin/airq | Fake time, fake peer and synthetic regression suite | Working |
| design/ | Independent UX reference | Working |
| app/ui and app/data | Kotlin, Compose Material 3, ViewModel, immutable UI state, local DataStore, migration tests | Proposed |
| app/platform | Android notification listener, optional call callback, permission checks, time and profile mapping | Proposed |
| app/device | System association mapping, journal and existing-link adapter | Proposed |
| transport module | A separately reviewed, optional transport with no discovery or implicit target | Deferred until feasibility is established |

Keep production code behind abstractions while the UI uses fakes. Do not add a permission-bearing manifest or native binaries merely to demonstrate navigation. No application ID or signing identity has been allocated. A future app can store rules privately, exclude them from backup and keep any recovery marker in a separate durable, device-bound store.

## Notification ingress

1. Wait for unlock, a connected listener and valid local settings. Observe the current interruption filter on bind. Treat unknown status as silence when following DND.
2. Check the user handle, source package and allowlist before touching other fields. Reject own, managed, unknown-profile and unselected events. Do not read title, text, sender, action labels or OTPs.
3. Use notification flags, channel ranking and call type only. Treat silent channels, non-alerting group children, summaries, ongoing posts and updates conservatively. Reconcile cancellation and answered calls separately. On a listener rebind use existing records only as a baseline. Never forward the active list.
4. Map the package or call route to an ephemeral integer and assign a stable occurrence token across duplicate callbacks. Calculate original age conservatively from system posting time, then use elapsed time. Reject suspect timestamps. No raw notification keys should leave the transient Android adapter.
5. Capture an eligibility epoch on arrival. Increment it on idle-to-active transitions after loss, association change, reboot/rebind, change of relevant permissions, configuration or silence state. Discard pending items when eligibility changes. If process state is lost, initialise the new listener from current state without replay.

SIM calls are an independent opt-in permission and source. Do not notify twice through both the dialler and phone state. Give each subscription a distinct session, cancel when ringing ends and stop the remaining pattern. App calls need demonstrable incoming metadata. The core accepts an explicitly approved incoming event while active. Repeated ringing and caller exceptions are deferred.

## Policy and dispatch

- Rules default to disabled. A local schedule supports multiple selected-day windows. Use half-open intervals, anchored on start day, and device-local time. Recompute when the zone or clock changes. A duration pause needs a saved expiry across restarts. Reconcile wall time and elapsed time conservatively after reboot. Reject damaged settings.
- Quiet hours and manual pause take priority over a normal allowlist entry. Follow DND by default, conservatively muting any non-ALL filter. Samsung Sleep mode follows when it activates DND. Do not infer sleep from inactivity or health records.
- Dispatch directly on one serial worker, with no durable alert queue. Reject events aged 12 seconds or more. The first eligible event wins a five-second per-source cooldown. Remember up to 512 eligible occurrences for five minutes in RAM. Saturation fails closed. These thresholds are provisional. The platform must still reject old or replayed events after process death.
- Never start a background scan. A current matching association, bond, encrypted existing link and an idle channel must all be known. A failed lease acquisition backs off 15, 60 then 300 seconds. These are checks on subsequent fresh events, never timers to retry an old alert. No presence leads to no acquisition.
- Require independent identity evidence and recheck the returned lease. Set a durable recovery marker before signalling. Re-evaluate active call/event, permission, time, policy, peer and health contention immediately before each pulse. Only allow safe cleanup on the same verified peer. Close in all paths. Unknown outcomes, lost confirmation or handoff errors leave the marker set. There is no automatic recovery write. Details are in [decision 0001](decisions/0001-existing-link.md).

## Android lifecycle and permissions

Use system notification binding and a supported companion association where available. A connection can disappear with process death. Assess the connected-device foreground-service type, the lawful background start path and an unobtrusive notification with Pause/Stop if needed. A posted controls notification and notification-listener access are distinct. A force stop may require opening the app again. Diagnose Samsung deep sleep before recommending a per-app exception. No polling wake locks, recurring jobs or exact alarms for quiet hours.

Request Nearby devices connect for approved hardware work, notification access for rules, and optionally POST_NOTIFICATIONS for controls and READ_PHONE_STATE for SIM calls. Prefer a system picker without app-level scanning. No health, networking, accessibility, location, call log, contacts, all-packages inventory or policy modification in the v1 design. Verify the merged manifest for every dependency. Use curated or launcher-visible packages and explicit user selection.

## Diagnostics

An optional temporary panel may show only aggregate counts by outcome, with local expiry and immediate deletion. No identifier, time series of when the owner is active, content or export by default. Avoid logging entire state objects. A journal is private safety state, never analytics.

## References

[Notification listener](https://developer.android.com/reference/android/service/notification/NotificationListenerService) · [work profiles](https://developer.android.com/work/managed-profiles) · [Android 17 behaviour changes](https://developer.android.com/about/versions/17/behavior-changes-all) · [background BLE](https://developer.android.com/develop/connectivity/bluetooth/ble/background) · [foreground service restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) · [Samsung Sleep mode](https://www.samsung.com/us/support/answer/ANS10001357/) · [Health Connect write guidance](https://developer.android.com/health-and-fitness/health-connect/write-data).
