# Native Android work

Follow the root [AGENTS.md](../AGENTS.md), [architecture](../docs/ARCHITECTURE.md), [handover](../docs/HANDOVER.md) and [delivery decision](../docs/decisions/0002-standard-alert.md).

- Keep one application and one unrelated emulator fixture. Never reference the fixture in the shipping package. No network, scanner, health reader, call log, private APIs, imported tracker SDK, automatic pairing or perpetual Bluetooth session.
- Verify the association, bonded transport, encrypted live peer, policy and current event at the boundary. Never trust a display name. A missing standard service is a valid failure. No retries of an ambiguous write. Preserve a same-device stop attempt and the crash barrier.
- Keep notification objects and opaque occurrence keys transient. Filter the user and source first. Never read message content. No source names or identifiers in diagnostics. The optional bridge posts only a documented generic pattern label.
- Keep the main UI stateless outside saved local configuration and transient drafts. Manual confirmation gates activation. Maintain large touch targets, stable row order, theme parity and scrolling at high font scale.
- Verify selected versions, strict artifact hashes and lockfiles before invoking build scripts. Run both root and Android commands in the README. Never resolve a verification failure by switching Gradle verification off. Review new artifact checksums against upstream and repeat advisory checks.
- Inspect the merged release manifest and run the APK policy check. Exercise setup and filtering only on the disposable emulator. CI never receives the private key, real notifications or access to a physical tracker. Never put build artifacts or signing configuration in commits.
