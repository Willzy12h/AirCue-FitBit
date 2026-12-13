# AirQ design studio

Download the source and open [index.html](index.html) in a browser. No server, dependencies or permissions are needed. Reset or reload to clear changes.

- On a wide screen, compare Day and Night. On mobile, switch between them. The previews share state.
- Tap an app, choose a pattern, preview it and save. Switching Off preserves the row. Add a new app using **+ Apps**.
- Use **Screen** for setup, patterns, quiet hours and settings. Use **Scenario** for simulated DND, schedule, range loss, busy sync, permission and identity changes. Reconnect by choosing Ready. A fresh test is required.
- Try the three-step setup. Finish replaces the sample rules with one selected app.

The clock is illustrative. Resume a pause manually. The quiet-hours editor demonstrates one selected-day window. The scenario selector drives simulated conditions independently of the displayed time. This file uses its own JavaScript model. It never runs Kotlin, reads a notification, connects to a device or vibrates the phone.
