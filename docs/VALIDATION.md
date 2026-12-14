# Validation gates

## Simulation

Run bash scripts/check.sh before proposing changes. The Kotlin checks are executable assertions. Verify no lease for unknown identity or missing permission, no dispatch of suppressed events, no second pulse after cancellation, clean close on all exit paths and a recovery barrier after uncertainty. The UI checks use Node's built-in modules and synthetic state. They do not validate pixel layout or Bluetooth.

## Android checks with synthetic inputs

Test state restoration, empty rules, launcher visibility, unknown DND, lost access, managed-profile rejection, app updates, font scaling, TalkBack and configuration changes. Check the release manifest against the permission allowlist. Verify the fixture is absent. The user should be able to edit an existing rule in one screen. Reopen after reboot into silence until eligibility is known. Test the ring-to-active transition and exactly one call route.

## Own-device feasibility, later and only with permission

Only the owner's Air and phone may be used. No live negative tests with another person's tracker. Start with synthetic phone events and no wearable writes. Keep Google Health paired and avoid running two bridges simultaneously. Do not change settings, pause another app, install or access hardware without the owner's permission. Never request original notification or sleep records.

1. Verify continuity of the same association, bond and encrypted connection across Bluetooth restart, ordinary range loss, unlock and address rotation. Unresolved identity must stop before acquisition.
2. Establish that AirQ releases its opportunistic client and that a sync break drains current work. It cannot read Google Health’s private contention state. Compare the same sync operation with Google Health alone, AirQ idle and after one deliberate alert. Keep bridge runs separate. Leave Google Health in control. If ordinary sync or alarm access is disturbed, stop and revert to the known working setup.
3. Only after those pass, request a single deliberate test on the approved Air. Confirm the observed setting after the command and ask separately about the first felt pulse. Stop on unexpected strength changes, unrelated connection attempts or unconfirmed cleanup.
4. Check idle, locked and screen-off use, quiet transitions, phone restart, permission loss and intentional pause. Suppress events while away. Reconnect permits only fresh events.
5. Compare matched daily battery baselines. Collect only coarse aggregate counts and latencies with explicit opt-in. Never log addresses, contacts, package lists or notification payloads.

## Provisional acceptance targets

| Measure | Target before replacing the current app |
| --- | --- |
| Wrong device, quiet-period starts, missed-item replay | Zero |
| Eligible fresh alerts when the tracker is present and idle | At least 95 of 100 with no unexplained duplicates |
| First felt ordinary pulse | Median within 3 seconds, 95th percentile within 8 seconds. Assess calls separately. |
| Google Health and settings | No repeatable sync failures or unexplained strength changes |
| Long idle | Seven nights without unwanted alerts or manual recovery |
| Battery | Aim for at most two extra phone percentage points per matched day and no material tracker regression |

These are proposed acceptance targets. Actual results require separate measurement. Retain the existing solution if the acceptance criteria cannot be achieved safely.
