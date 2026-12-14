# 0003 · Security monitoring across branches

**14 December 2026.** The simulation, Android preview and prospective Bluetooth libraries have different release status. Conflating the three would make an advisory misleading.

Monitor the preview through a sparse data checkout until Android reaches the default branch. Parse the lockfiles, version catalog and SHA-256 metadata without executing another branch. Maintain a separate native source inventory. Require a current Android project for the local release gate. Use pinned actions, independent OSV checks, upstream publication checks and CodeQL with only security result write access. Keep credentials, automatic merges, signing and distribution outside the workflows.

A service outage stops the audit. A new bulletin can require review even when irrelevant to AirQ. The maintainer verifies affected ranges and updates the recorded review only with evidence. See [operating instructions](../SECURITY-CHECKS.md).
