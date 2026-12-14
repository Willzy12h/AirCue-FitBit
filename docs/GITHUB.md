# Contributing to AirQ

The project is public. Keep all examples synthetic. Do not attach user data, account details, keys, pairing records, logs, exports, signed builds or hosting metadata. For security reports see [SECURITY.md](../SECURITY.md).

1. Branch from the current main. Read the [project instructions](../AGENTS.md) and the relevant module notes.
2. Keep changes focused. Add a regression case for behaviour changes. Run the [local checks](../README.md#reproduce-the-checks) before opening a pull request.
3. Describe user-visible changes, evidence, risk and rollback in the pull request. Use sample data for screenshots. Review the full diff, including workflow and binary changes.
4. Both workflows use read-only repository access. The Android job builds an unsigned release and runs a copy signed with a disposable test key on the virtual phone. No distribution signing or publication is configured. Dependency updates require human review. Keep repository permissions narrow.

No general project licence has been adopted yet. The Gradle wrapper retains its upstream terms. Do not import third-party code or assets without provenance and licence review.
