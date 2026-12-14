# Privacy and security

Report issues privately to the maintainer or use GitHub private vulnerability reporting if available. Never include live notification data, app lists, account details, Bluetooth addresses, photos of private screens, pairing material, secrets, personal health information or raw logs in public reports. Use synthetic reproductions.

AirQ has no internet permission, analytics service, health-data interface, app-level device scan, Accessibility service or telephone permission. The system notification grant is powerful. The OS can supply objects containing sensitive content. AirQ filters by user and selected source, uses alert metadata and discards content without parsing it. Keys remain transient. Local configuration contains the chosen package names, schedules, route, association reference and a hashed address check. It is stored in Android private non-backup storage. The separate recovery marker survives a process restart. Optional session totals can be cleared.

Phone vibration respects Android's own restrictions. Direct Bluetooth is limited to a selected, encrypted, bonded, live peer with the expected standard service. No support is assumed. Disable alerts if identity, encryption, cleanup or sync behaviour is uncertain. Android association metadata cannot establish ownership of a Google account or guarantee detection of an unobserved key change.

Bridge compatibility needs an explicit opt-in. All authorised notification readers, including other applications, can see a short-lived pattern label. AirQ cannot attest a third-party listener's active tracker, future behaviour, data collection, retry policy or Google Health coexistence. Do not enable that route if you do not trust the other listener. Disable overlapping rules.

See the [build review](docs/TOOLCHAIN.md) and [physical validation gates](docs/VALIDATION.md). No third-party Fitbit transport code or binaries are included. Keep keystores, passwords and signed builds outside Git. No general project licence has been chosen.
