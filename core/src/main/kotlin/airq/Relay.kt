package airq

/** One instance on one serial worker per listener lifetime. No queue or replay.
 * Sequence numbers must increase for every delivery candidate, even across profile filters.
 * Platform must discard active snapshots and pre-bind/reposted items on listener rebind.
 */
class Relay(private val links: ExistingLink, private val journal: Journal) {
    private var highest = 0L
    private var busy = false
    private var storageFault = false
    private var cooldownUntil = 0L
    private var failures = 0
    private val recent = mutableMapOf<Pair<Int, Long>, Long>()
    private val lastAttempt = mutableMapOf<Int, Long>()

    private fun unavailable(now: Long): Outcome {
        cooldownUntil = now + listOf(15_000L, 60_000L, 300_000L)[failures]
        failures = minOf(2, failures + 1)
        return Outcome.UNAVAILABLE
    }

    fun dispatch(e: Event, read: () -> Snapshot): Outcome {
        if (e.sequence <= highest) return Outcome.DUPLICATE
        highest = e.sequence
        if (busy) return Outcome.BUSY
        busy = true
        return try {
            route(e, read)
        } catch (_: Exception) {
            // Treat journal failures, unexpected adapter errors and failed handoff conservatively.
            storageFault = true
            try { journal.blocked = true } catch (_: Exception) { /* keep the in-memory lock */ }
            Outcome.RECOVERY
        } finally {
            busy = false
        }
    }

    private fun route(e: Event, read: () -> Snapshot): Outcome {
        if (storageFault || journal.blocked) return Outcome.RECOVERY
        val s = read()
        val owner = s.rules.owner
        val pattern = s.rules.allowed[e.source]
        val now = s.elapsedMs
        // Consume even suppressed eligible occurrences so a later repost cannot replay them.
        if (!e.personal || pattern == null) return Outcome.FILTERED
        if (now < 0) return Outcome.STALE
        recent.entries.removeAll { it.value <= now }
        lastAttempt.entries.removeAll { now - it.value >= 5_000 }
        val key = e.source to e.occurrence
        if (key in recent) return Outcome.DUPLICATE
        if (recent.size >= 512) return Outcome.BUSY
        recent[key] = now + 300_000
        decide(e, s, owner, pattern)?.let { return it }
        if (now < cooldownUntil) return Outcome.BACKOFF
        if (e.source in lastAttempt && e.kind != Kind.INCOMING_CALL) return Outcome.BURST
        val target = owner ?: return Outcome.UNVERIFIED
        val lease = links.acquire(target) ?: return unavailable(now)
        var result = Outcome.UNVERIFIED
        lease.use {
            if (it.peer != target) return Outcome.UNVERIFIED
            val guard = { it.peer == target && decide(e, read(), target, pattern) == null }
            if (!guard()) return Outcome.CANCELLED
            lastAttempt[e.source] = now
            journal.blocked = true
            var refused = false
            var checked = false
            val receipt = it.signal(pattern) {
                checked = true
                if (!guard()) refused = true
                !refused
            }
            result = when (receipt) {
                Receipt.UNKNOWN -> Outcome.RECOVERY
                Receipt.SUBMITTED -> if (refused || !checked) Outcome.RECOVERY else Outcome.SUBMITTED
                Receipt.CANCELLED_AND_SAFE -> Outcome.CANCELLED
                Receipt.VERIFIED_AND_RESTORED ->
                    if (refused || !checked) Outcome.RECOVERY else Outcome.VERIFIED
            }
        }
        // Clear only after successful handoff and any required setting readback.
        if (result != Outcome.RECOVERY) journal.blocked = false
        if (result == Outcome.VERIFIED || result == Outcome.SUBMITTED) {
            failures = 0
            cooldownUntil = 0
        }
        return result
    }
}
