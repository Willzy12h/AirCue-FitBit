# Relay policy

[Policy.kt](src/main/kotlin/airq/Policy.kt) defines quiet windows, synthetic events and the delivery checklist. [Identity.kt](src/main/kotlin/airq/Identity.kt) checks that evidence refers to the same selected peer. [Transport.kt](src/main/kotlin/airq/Transport.kt) defines a narrow existing-link lease and journal. [Relay.kt](src/main/kotlin/airq/Relay.kt) serialises a decision on one caller-owned worker.

[Checks.kt](src/test/kotlin/airq/Checks.kt) contains a synthetic transport. [Timing.kt](src/main/kotlin/airq/Timing.kt) contains schedule, pause, occurrence and rhythm helpers. The production adapter lives in [Android](../android/app/src/main/kotlin/dev/airq/Band.kt). Start with the first scenario for a minimal example. Run the [root script](../scripts/check.sh) from the repository root.

A source token represents one personal app or a distinct call-only source. Occurrence is an ephemeral per-source event token stable across duplicate deliveries. Sequence increases for every candidate within a listener lifetime. Epoch changes whenever eligibility or identity continuity is broken. Use elapsed milliseconds for expiry and backoff, and zoned civil time for scheduling. Do not persist tokens or reuse a previous listener's feed.

The engine assumes a serial caller with immutable snapshot contents and bounded adapter calls. Before dispatching, the platform must reject pre-bind notifications, determine original age, invalidate stale epochs and supply fresh link evidence. No key, identifier or human-readable message is required. The core cannot verify whether an adapter has fabricated evidence, ignored cancellation or misreported physical behaviour. A conforming adapter is a separate validation gate.
