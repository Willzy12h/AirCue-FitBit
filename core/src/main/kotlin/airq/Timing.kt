package airq

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/** Monday is bit 0. Times follow the phone, including overnight and DST changes. */
data class Schedule(val mask: Int = 127, val from: Int = 1350, val until: Int = 420, val enabled: Boolean = true) {
    init {
        require(mask in 1..127 && from in 0..1439 && until in 0..1439 && from != until)
    }
    val window = QuietWindow(
        DayOfWeek.entries.filter { mask and (1 shl it.ordinal) != 0 }.toSet(),
        LocalTime.ofSecondOfDay(from * 60L), LocalTime.ofSecondOfDay(until * 60L)
    )
    fun active(now: ZonedDateTime) = enabled && window.contains(now)
}

/** A clock jump cannot end a pause early. A reboot may conservatively extend it. */
data class Silence(val endMs: Long, val startedUptime: Long, val lengthMs: Long) {
    init { require(endMs >= 0 && startedUptime >= 0 && lengthMs in 0..172_800_000) }
    fun remaining(wall: Long, uptime: Long): Long {
        if (endMs == Long.MAX_VALUE || wall < 0 || uptime < 0) return Long.MAX_VALUE
        val elapsed = if (uptime < startedUptime) uptime else uptime - startedUptime
        return maxOf(0L, endMs - wall, lengthMs - elapsed)
    }
    fun muted(wall: Long, uptime: Long) = remaining(wall, uptime) > 0
    companion object {
        val none = Silence(0, 0, 0)
        val indefinite = Silence(Long.MAX_VALUE, 0, 0)
        fun start(wall: Long, uptime: Long, length: Long) =
            Silence(Math.addExact(wall, length), uptime, length)
    }
}

fun eligibleAge(posted: Long, now: Long, boundAt: Long): Long? {
    if (posted <= boundAt || posted > now || posted <= 0) return null
    return (now - posted).takeIf { it in 0..11_999 }
}

fun alertable(kind: Kind, audible: Boolean, calls: Boolean) =
    audible && (kind == Kind.NEW_ALERT || (kind == Kind.INCOMING_CALL && calls))

/** A key is an ephemeral handle owned by the Android listener, never persisted or logged.
 * Repeated posts need a new Android audible-alert timestamp, never message text.
 */
class Occurrences<K> {
    private data class Slot(val token: Long, val last: Long, val call: Boolean, val sounded: Long = 0)
    private var next = 0L
    private val active = mutableMapOf<K, Slot>()
    private val ended = linkedMapOf<K, Long>()
    private var saturated = false

    @Synchronized fun baseline(keys: List<K>) {
        active.clear()
        ended.clear()
        saturated = keys.size > 2048
        if (!saturated) keys.forEach { active[it] = Slot(0, 0, false) }
    }

    @Synchronized fun begin(key: K, postTime: Long, incoming: Boolean, sounded: Long = 0): Long? {
        val slot = active[key]
        if (slot != null) {
            // Some chat apps reuse one ID. Only a fresh OS alert is a new occurrence.
            if (!slot.call && !incoming && postTime > slot.last && sounded >= postTime && sounded > slot.sounded) {
                active[key] = Slot(++next, postTime, false, sounded)
                return next
            }
            // Allow an existing non-call notification to turn into a confirmed incoming call.
            if (incoming && !slot.call && postTime > slot.last && slot.token != 0L) {
                active[key] = Slot(++next, postTime, true)
                return next
            }
            if (postTime > slot.last) active[key] = slot.copy(last = postTime)
            return null
        }
        if (saturated || postTime <= (ended[key] ?: 0L)) return null
        if (active.size >= 2048) {
            saturated = true
            return null
        }
        active[key] = Slot(++next, postTime, incoming, sounded)
        return next
    }

    @Synchronized fun end(key: K, postTime: Long) {
        if ((active[key]?.last ?: 0L) > postTime) return
        active.remove(key)
        ended[key] = maxOf(ended[key] ?: 0, postTime)
        if (ended.size > 2048) ended.remove(ended.keys.first())
    }

    @Synchronized fun active(key: K, token: Long) =
        !saturated && token > 0 && active[key]?.token == token
}

val Pattern.pulses: Int get() = when (this) {
    Pattern.SINGLE -> 1
    Pattern.DOUBLE, Pattern.SPACED_DOUBLE -> 2
    Pattern.TRIPLE -> 3
}

val Pattern.gapMs: Long get() = if (this == Pattern.SPACED_DOUBLE) 470 else 175
const val PULSE_MS = 165L

/** Each start has a matching stop on the same authenticated peer, even on cancellation.
 * A write-without-response callback proves only submission to the stack.
 */
fun runRhythm(
    pattern: Pattern,
    authorised: () -> Boolean,
    level: (Boolean) -> Boolean,
    waitMs: (Long) -> Unit
): Receipt {
    return try {
        repeat(pattern.pulses) { i ->
            if (i != 0) waitMs(pattern.gapMs)
            if (!authorised()) return Receipt.CANCELLED_AND_SAFE
            val stopped: Boolean
            try {
                if (!level(true)) return Receipt.UNKNOWN
                waitMs(PULSE_MS)
            } finally {
                stopped = level(false)
            }
            if (!stopped) return Receipt.UNKNOWN
        }
        Receipt.SUBMITTED
    } catch (_: Exception) {
        Receipt.UNKNOWN
    }
}
