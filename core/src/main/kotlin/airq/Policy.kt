package airq

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/** Local half-open intervals belong to the day on which they begin. */
class QuietWindow(days: Set<DayOfWeek>, private val start: LocalTime, private val end: LocalTime) {
    private val days = days.toSet()
    init { require(this.days.isNotEmpty() && start != end) }

    fun contains(at: ZonedDateTime): Boolean {
        val t = at.toLocalTime()
        return if (start < end) at.dayOfWeek in days && t >= start && t < end
        else (t >= start && at.dayOfWeek in days) ||
            (t < end && at.minusDays(1).dayOfWeek in days)
    }
}

/** Intent only. Actual motor pulses and strength are device-specific. */
enum class Pattern { SINGLE, DOUBLE, TRIPLE, SPACED_DOUBLE }
enum class Filter { ALL, RESTRICTED, UNKNOWN }
enum class Kind { NEW_ALERT, INCOMING_CALL, CALL_ENDED, UPDATE, ONGOING, SUMMARY, SELF }
enum class Availability { IDLE, STANDARD_SHARED, BUSY, UNKNOWN }

/** New local generation after any revoke, unpair or explicit re-association.
 * The platform adapter must establish continuity before emitting this value.
 * Neither an address nor an association number by itself is proof.
 */
data class Binding(val association: Int, val generation: Long) {
    init { require(association > 0 && generation > 0) }
    override fun toString() = "Binding(redacted)"
}

data class Link(
    val resolved: Binding? = null,
    val associated: Boolean = false,
    val leBonded: Boolean = false,
    val connected: Boolean = false,
    val encrypted: Boolean = false,
    val channel: Availability = Availability.UNKNOWN
)

data class Rules(
    val owner: Binding? = null,
    val enabled: Boolean = false,
    val allowed: Map<Int, Pattern> = emptyMap(),
    val incomingCalls: Set<Int> = emptySet(),
    val windows: List<QuietWindow> = emptyList(),
    val followDnd: Boolean = true,
    val standardOnly: Boolean = false
)

/** All tokens are local to one listener lifetime. No text, addresses or contact fields. */
class Event(
    val sequence: Long,
    val source: Int,
    val occurrence: Long,
    val receivedMs: Long,
    val kind: Kind,
    val personal: Boolean,
    val audible: Boolean,
    val epoch: Long
)

/** Re-sample on the serial worker, including between intended pulses.
 * active means the event is still current and, for a call, still incoming.
 */
data class Snapshot(
    val now: ZonedDateTime,
    val elapsedMs: Long,
    val rules: Rules,
    val link: Link,
    val unlocked: Boolean = false,
    val listener: Boolean = false,
    val nearby: Boolean = false,
    val paused: Boolean = false,
    val filter: Filter = Filter.UNKNOWN,
    val active: Boolean = false,
    val epoch: Long = 0L
)

enum class Outcome {
    VERIFIED, SUBMITTED, OFF, ACCESS, FILTERED, STALE, QUIET, UNVERIFIED, ABSENT, BUSY,
    DUPLICATE, BURST, BACKOFF, UNAVAILABLE, RECOVERY, CANCELLED
}

fun eventBlock(e: Event, s: Snapshot, pattern: Pattern?): Outcome? {
    val r = s.rules
    if (!s.unlocked || !s.listener || !s.nearby) return Outcome.ACCESS
    if (!r.enabled) return Outcome.OFF
    if (!e.personal || !e.audible || pattern == null || r.allowed[e.source] != pattern) return Outcome.FILTERED
    if (e.kind != Kind.NEW_ALERT && !(e.kind == Kind.INCOMING_CALL && e.source in r.incomingCalls))
        return Outcome.FILTERED
    if (s.epoch <= 0 || e.epoch != s.epoch || !s.active || e.receivedMs < 0 || s.elapsedMs < e.receivedMs ||
        s.elapsedMs - e.receivedMs >= 12_000) return Outcome.STALE
    if (s.paused || (r.followDnd && s.filter != Filter.ALL) || r.windows.any { it.contains(s.now) })
        return Outcome.QUIET
    return null
}

internal fun decide(e: Event, s: Snapshot, expected: Binding?, pattern: Pattern?): Outcome? {
    eventBlock(e, s, pattern)?.let { return it }
    val r = s.rules
    val l = s.link
    if (expected == null || r.owner != expected || l.resolved != expected ||
        !l.associated || !l.leBonded) return Outcome.UNVERIFIED
    if (!l.connected) return Outcome.ABSENT
    if (!l.encrypted) return Outcome.UNVERIFIED
    val requiredChannel = if (r.standardOnly) Availability.STANDARD_SHARED else Availability.IDLE
    if (l.channel != requiredChannel) return Outcome.BUSY
    return null
}
