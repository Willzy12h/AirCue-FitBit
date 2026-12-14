# Privacy and security

AirQ is at the simulation stage. For a security issue, use GitHub private vulnerability reporting if available, or contact the maintainer privately. Never include sensitive details in a public issue. Stop delivery if identity, encryption or recovery is uncertain. Do not post raw traces, screenshots of real notifications or phone state, credentials, MAC addresses or health information. Reproduce with synthetic events before considering any approved hardware session.

The current project has no Android permissions, live Bluetooth implementation or network runtime. Treat the public project references as research. No native third-party transport or signing material is bundled. No external distribution licence has been chosen.

Follow the [toolchain security review](docs/TOOLCHAIN.md). The Gradle wrapper JAR is a verified build tool. No third-party Bluetooth binaries are included. No known relevant unmitigated vulnerability should ship.

## Monitoring and updates

Review [dependency checks and CodeQL](docs/SECURITY-CHECKS.md). Every dependency change requires human review. Hold releases for unresolved relevant vulnerabilities, missing scan evidence, unverified inputs or expired support. Review the affected scope before drawing conclusions about a build. The native experiment is tracked separately from application code. Never include secrets or user data in public findings.
