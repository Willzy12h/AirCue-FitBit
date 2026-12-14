package airq

import java.time.DayOfWeek.*
import java.time.LocalTime
import java.time.ZonedDateTime

private val a = Binding(1, 7)
private val b = Binding(2, 2)
private val monday = ZonedDateTime.parse("2026-12-14T09:41:00Z[Europe/London]")
private val overnight = QuietWindow(setOf(MONDAY), LocalTime.of(22,30), LocalTime.of(7,0))
private val policy = Rules(a, true, mapOf(1 to Pattern.DOUBLE, 2 to Pattern.SINGLE), setOf(2), listOf(overnight))
private val verified = Link(a, true, true, true, true, Availability.IDLE)
private val base = Snapshot(monday, 100_000, policy, verified, unlocked = true, listener = true,
    nearby = true, filter = Filter.ALL, active = true, epoch = 1)
private fun event(id: Long = 1, source: Int = 1, kind: Kind = Kind.NEW_ALERT, at: Long = 100_000,
                  occurrence: Long = id, personal: Boolean = true, audible: Boolean = true) =
    Event(id, source, occurrence, at, kind, personal, audible, 1)

private class Lab : ExistingLink, Journal {
    override var blocked = false
    var current = base
    var peer = a
    val acquisitions = mutableListOf<Binding>()
    var writes = 0
    var closes = 0
    var unavailable = false
    var closeFails = false
    var throwDuringWrite = false
    var uncertain = false
    var ignoreGuard = false
    var onAcquire = {}
    var afterPulse = {}
    val engine = Relay(this, this)
    fun run(input: Event = event()) = engine.dispatch(input) { current }
    fun advance(ms: Long) { current = current.copy(elapsedMs = current.elapsedMs + ms) }
    override fun acquire(owner: Binding): Lease? {
        check(owner == a)
        acquisitions += owner
        onAcquire()
        if (unavailable) return null
        return object : Lease {
            override val peer get() = this@Lab.peer
            override fun signal(pattern: Pattern, authorised: () -> Boolean): Receipt {
                check(blocked)
                if (ignoreGuard) return Receipt.VERIFIED_AND_RESTORED
                val count = when (pattern) {
                    Pattern.SINGLE -> 1
                    Pattern.TRIPLE -> 3
                    else -> 2
                }
                repeat(count) {
                    if (!authorised()) return Receipt.CANCELLED_AND_SAFE
                    check(peer == a)
                    writes++
                    if (throwDuringWrite) error("Simulated interrupted operation")
                    if (uncertain) return Receipt.UNKNOWN
                    afterPulse()
                }
                return Receipt.VERIFIED_AND_RESTORED
            }
            override fun close() { closes++; if (closeFails) error("Simulated handoff failure") }
        }
    }
}

private var passed = 0
private fun case(label: String, test: Lab.() -> Unit) {
    try { Lab().test() } catch (e: Throwable) { throw AssertionError(label, e) }
    println("PASS " + label)
    passed++
}
private fun drop(label: String, outcome: Outcome, s: Snapshot = base, input: Event = event()) =
    case(label) {
        current = s
        check(run(input) == outcome)
        check(acquisitions.isEmpty() && writes == 0)
    }

fun main() {
    case("resolve all independent observations of the selected bond") {
        val handle = PeerHandle()
        val selected = SelectedPeer(a, handle)
        val evidence = Evidence(a, handle, handle, handle, handle, true, Availability.IDLE)
        check(resolveLink(selected, evidence) == verified)
        check(resolveLink(null, evidence) == Link() && resolveLink(selected, null) == Link())
    }
    for (part in listOf("generation", "association", "bond", "connected", "encrypted", "continuity")) {
        case("reject mismatched evidence for " + part) {
            val handle = PeerHandle()
            fun fact(key: String) = if (part == key) PeerHandle() else handle
            val evidence = Evidence(if (part == "generation") b else a, fact("association"),
                fact("bond"), fact("connected"), fact("encrypted"), part != "continuity", Availability.IDLE)
            current = base.copy(link = resolveLink(SelectedPeer(a, handle), evidence))
            check(run() == Outcome.UNVERIFIED && acquisitions.isEmpty())
        }
    }
    case("missing connection never promotes a cached identity") {
        val h = PeerHandle()
        val evidence = Evidence(a, h, h, null, h, true, Availability.IDLE)
        current = base.copy(link = resolveLink(SelectedPeer(a, h), evidence))
        check(run() == Outcome.ABSENT && acquisitions.isEmpty())
    }
    drop("shared client cannot authorise exclusive settings access", Outcome.BUSY,
        base.copy(link = verified.copy(channel = Availability.STANDARD_SHARED)))
    drop("standard client requires explicit shared-mode support", Outcome.BUSY,
        base.copy(rules = policy.copy(standardOnly = true)))
    drop("missing channel evidence cannot authorise a standard client", Outcome.BUSY,
        base.copy(link = verified.copy(channel = Availability.UNKNOWN), rules = policy.copy(standardOnly = true)))
    case("standard scope still checks ownership and releases one client") {
        current = base.copy(
            link = verified.copy(channel = Availability.STANDARD_SHARED), rules = policy.copy(standardOnly = true))
        afterPulse = { current = current.copy(link = current.link.copy(encrypted = false)) }
        check(run() == Outcome.CANCELLED && writes == 1 && closes == 1)
    }
    case("role of DND can be disabled independently of the schedule") {
        current = base.copy(rules = policy.copy(followDnd = false), filter = Filter.RESTRICTED)
        check(run() == Outcome.VERIFIED)
        current = current.copy(now = monday.withHour(23))
        check(run(event(2)) == Outcome.QUIET)
    }
    case("owner data is redacted in diagnostic formatting") {
        check(a.toString() == "Binding(redacted)")
        check(PeerHandle().toString() == "PeerHandle(redacted)")
    }

    case("explicit owner only, verified result and clean handover") {
        check(run() == Outcome.VERIFIED)
        check(acquisitions == listOf(a) && writes == 2 && closes == 1 && !blocked)
    }
    drop("initially off", Outcome.OFF, base.copy(rules = Rules(owner = a, allowed = policy.allowed)))
    drop("no confirmed owner", Outcome.UNVERIFIED, base.copy(rules = policy.copy(owner = null)))
    for ((label, link) in listOf(
        "unresolved rotation" to verified.copy(resolved = null),
        "different Air" to verified.copy(resolved = b),
        "same association after replacement" to verified.copy(resolved = Binding(1,8)),
        "revoked association" to verified.copy(associated = false),
        "lost bond" to verified.copy(leBonded = false),
        "no link encryption" to verified.copy(encrypted = false)
    )) drop(label, Outcome.UNVERIFIED, base.copy(link = link))
    drop("absent Air", Outcome.ABSENT, base.copy(link = verified.copy(connected = false)))
    drop("Health syncing", Outcome.BUSY, base.copy(link = verified.copy(channel = Availability.BUSY)))
    drop("unknown channel", Outcome.BUSY, base.copy(link = verified.copy(channel = Availability.UNKNOWN)))
    drop("no permission", Outcome.ACCESS, base.copy(nearby = false))
    drop("listener gone", Outcome.ACCESS, base.copy(listener = false))
    drop("boot locked", Outcome.ACCESS, base.copy(unlocked = false))
    drop("work profile", Outcome.FILTERED, input = event(personal = false))
    drop("silent", Outcome.FILTERED, input = event(audible = false))
    drop("other source", Outcome.FILTERED, input = event(source = 3))
    for (kind in Kind.entries.filter { it != Kind.NEW_ALERT })
        drop("unapproved " + kind, Outcome.FILTERED, input = event(kind = kind))
    drop("stale at deadline", Outcome.STALE, input = event(at = 88_000))
    drop("future clock", Outcome.STALE, input = event(at = 100_001))
    drop("previous connection epoch", Outcome.STALE, base.copy(epoch = 2))
    drop("notification removed", Outcome.STALE, base.copy(active = false))
    drop("DND", Outcome.QUIET, base.copy(filter = Filter.RESTRICTED))
    drop("unknown DND", Outcome.QUIET, base.copy(filter = Filter.UNKNOWN))
    drop("paused", Outcome.QUIET, base.copy(paused = true))
    drop("overnight", Outcome.QUIET, base.copy(now = monday.plusDays(1).withHour(6)))
    case("quiet start inclusive, next day end exclusive, correct start day") {
        val start = monday.withHour(22).withMinute(30)
        check(!overnight.contains(start.minusSeconds(1)) && overnight.contains(start))
        check(!overnight.contains(start.plusDays(1)))
        val end = start.plusDays(1).withHour(7).withMinute(0)
        check(overnight.contains(end.minusSeconds(1)) && !overnight.contains(end))
    }
    case("two distinct daily windows and UK daylight-saving transitions") {
        val weekend = QuietWindow(setOf(SATURDAY), LocalTime.of(23,0), LocalTime.of(8,0))
        for (instant in listOf("2026-03-29T02:01:00+01:00", "2026-10-25T01:20:00+01:00", "2026-10-25T01:20:00Z"))
            check(weekend.contains(ZonedDateTime.parse(instant + "[Europe/London]")))
        val lunch = QuietWindow(setOf(MONDAY), LocalTime.NOON, LocalTime.of(13,0))
        check(lunch.contains(monday.withHour(12)) && !lunch.contains(monday.withHour(13)))
        check(runCatching { QuietWindow(setOf(MONDAY), LocalTime.NOON, LocalTime.NOON) }.isFailure)
    }
    case("new event after reconnect, no replay") {
        current = base.copy(link = verified.copy(connected = false))
        check(run() == Outcome.ABSENT)
        current = base
        check(run() == Outcome.DUPLICATE && run(event(2, occurrence = 1)) == Outcome.DUPLICATE)
        check(run(event(3)) == Outcome.VERIFIED && acquisitions.size == 1)
    }
    case("no wake-up backlog") {
        current = base.copy(paused = true)
        check(run() == Outcome.QUIET)
        current = base
        check(run(event(2, occurrence = 1)) == Outcome.DUPLICATE && writes == 0)
    }
    case("burst cooldown and occurrence dedupe") {
        check(run() == Outcome.VERIFIED && run(event(2)) == Outcome.BURST)
        advance(5_000)
        check(run(event(3, occurrence = 1)) == Outcome.DUPLICATE && run(event(4)) == Outcome.VERIFIED)
    }
    case("call class opt-in only") {
        check(run(event(source = 2, kind = Kind.INCOMING_CALL)) == Outcome.VERIFIED && writes == 1)
    }
    case("call ended before initial write") {
        onAcquire = { current = base.copy(active = false) }
        check(run(event(source = 2, kind = Kind.INCOMING_CALL)) == Outcome.CANCELLED && writes == 0 && closes == 1)
    }
    case("wrong lease closed before writing") {
        peer = b
        check(run() == Outcome.UNVERIFIED && closes == 1 && writes == 0)
    }
    case("replacement after acquire cancels without retargeting") {
        onAcquire = { current = base.copy(rules = policy.copy(owner = b), link = verified.copy(resolved = b)) }
        check(run() == Outcome.CANCELLED && writes == 0 && closes == 1)
    }
    for ((label, next) in listOf(
        "DND" to base.copy(filter = Filter.RESTRICTED),
        "revoke" to base.copy(nearby = false),
        "busy" to base.copy(link = verified.copy(channel = Availability.BUSY)),
        "range" to base.copy(link = verified.copy(connected = false)),
        "time" to base.copy(elapsedMs = 112_000),
        "new rule" to base.copy(rules = policy.copy(allowed = mapOf(1 to Pattern.SINGLE)))
    )) case("cancel between pulses on " + label) {
        afterPulse = { current = next }
        check(run() == Outcome.CANCELLED && writes == 1 && closes == 1 && !blocked)
    }
    case("no reentrant write") {
        afterPulse = { if (writes == 1) check(run(event(2, source = 2)) == Outcome.BUSY) }
        check(run() == Outcome.VERIFIED && acquisitions.size == 1)
    }
    case("bounded backoff without polling") {
        unavailable = true
        var seq = 0L
        fun attempt() = run(event(++seq, at = current.elapsedMs))
        for (delay in listOf(15_000L,60_000L,300_000L,300_000L)) {
            check(attempt() == Outcome.UNAVAILABLE)
            advance(delay - 1)
            check(attempt() == Outcome.BACKOFF)
            advance(1)
        }
        unavailable = false
        check(attempt() == Outcome.VERIFIED && acquisitions.size == 5)
    }
    for (fault in listOf("unknown receipt","write error","handoff error","missing guard")) case(fault) {
        uncertain = fault == "unknown receipt"
        throwDuringWrite = fault == "write error"
        closeFails = fault == "handoff error"
        ignoreGuard = fault == "missing guard"
        check(run() == Outcome.RECOVERY && blocked && closes == 1)
        check(Relay(this, this).dispatch(event(2)) { base } == Outcome.RECOVERY && acquisitions.size == 1)
    }
    case("journal refuses to persist, no write") {
        val bad = object : Journal {
            override var blocked: Boolean
                get() = false
                set(value) { if (value) error("storage unavailable") }
        }
        val relay = Relay(this, bad)
        check(relay.dispatch(event()) { base } == Outcome.RECOVERY && writes == 0 && closes == 1)
        check(relay.dispatch(event(2)) { base } == Outcome.RECOVERY && acquisitions.size == 1)
    }
    case("schedule stays attached to the start day across DST") {
        val late = Schedule(1 shl 5, 1350, 420)
        check(late.active(ZonedDateTime.parse("2026-03-29T02:30+01:00[Europe/London]")))
        check(!late.active(ZonedDateTime.parse("2026-03-29T07:00+01:00[Europe/London]")))
        check(!late.active(monday))
        check(late.active(ZonedDateTime.parse("2026-10-25T01:30+00:00[Europe/London]")))
    }
    case("disabled hours retain an editable schedule") {
        check(!Schedule(127, 0, 1439, false).active(monday))
        check(runCatching { Schedule(0, 0, 420) }.isFailure)
        check(runCatching { Schedule(127, 420, 420) }.isFailure)
    }
    case("clock changes and reboot do not silently shorten a pause") {
        val p = Silence.start(1_000, 200, 300_000)
        check(p.muted(999_000, 300))
        check(p.muted(400_000, 10))
        check(!p.muted(301_000, 300_200))
        check(Silence.indefinite.muted(1_000_000, 222_000))
        check(!Silence.none.muted(0, 0))
    }
    case("old or future-dated alerts and pre-bind events are discarded") {
        check(eligibleAge(2_000, 2_000, 2_000) == null)
        check(eligibleAge(2_000, 30_000, 1_000) == null)
        check(eligibleAge(2_500, 2_000, 1_000) == null)
        check(eligibleAge(2_000, 2_250, 1_000) == 250L)
    }
    case("ignore summaries, updates, suppressed and ongoing events") {
        for (k in listOf(Kind.SUMMARY, Kind.ONGOING, Kind.UPDATE, Kind.CALL_ENDED, Kind.SELF)) {
            check(!alertable(k, true, true))
        }
        check(!alertable(Kind.NEW_ALERT, false, true))
        check(!alertable(Kind.INCOMING_CALL, true, false))
    }
    case("baseline, duplicate callback, cancellation and repeated key") {
        val gate = Occurrences<String>()
        gate.baseline(listOf("a"))
        check(gate.begin("a", 20, false) == null)
        val first = checkNotNull(gate.begin("b", 21, false))
        check(gate.begin("b", 22, false) == null)
        check(gate.active("b", first))
        gate.end("b", 21)
        check(gate.active("b", first))
        gate.end("b", 22)
        check(!gate.active("b", first))
        check(gate.begin("b", 22, false) == null)
        check(gate.begin("b", 23, false) != first)
    }
    case("incoming call is a single bounded event until answered") {
        val gate = Occurrences<Int>()
        val token = checkNotNull(gate.begin(1, 500, true))
        check(gate.begin(1, 501, true) == null)
        gate.end(1, 501)
        check(!gate.active(1, token))
    }
    case("a listener rebind invalidates everything in flight") {
        val g = Occurrences<Int>()
        val token = checkNotNull(g.begin(1, 200, false))
        g.baseline(listOf(1, 2))
        check(!g.active(1, token) && g.begin(1, 300, false) == null)
    }
    case("handover cancels remaining pulses and stops the current alert") {
        var allowed = true
        val levels = mutableListOf<Boolean>()
        val receipt = runRhythm(Pattern.TRIPLE, { allowed }, { levels.add(it); true }, { allowed = false })
        check(receipt == Receipt.CANCELLED_AND_SAFE && levels == listOf(true, false))
    }
    case("failure to stop an alert requires manual recovery") {
        check(runRhythm(Pattern.SINGLE, { true }, { it }, {}) == Receipt.UNKNOWN)
        var stopped = false
        check(runRhythm(Pattern.DOUBLE, { true }, { if (!it) stopped = true; true }, { error("cancel") }) == Receipt.UNKNOWN)
        check(stopped)
    }
    case("expired permission before a pulse prevents all writes") {
        check(runRhythm(Pattern.DOUBLE, { false }, { error("write") }, {}) == Receipt.CANCELLED_AND_SAFE)
    }
    case("a reused chat ID needs a new audible alert from Android") {
        val g = Occurrences<Int>()
        val first = checkNotNull(g.begin(1, 100, false, 110))
        check(g.begin(1, 200, false, 110) == null)
        check(g.begin(1, 300, false, 0) == null)
        check(g.active(1, first))
        val next = checkNotNull(g.begin(1, 400, false, 420))
        check(!g.active(1, first) && g.active(1, next))
        check(g.begin(1, 400, false, 430) == null)
        check(g.begin(1, 410, false, 420) == null)
    }
    case("an audible update cannot repeat a ringing call") {
        val g = Occurrences<Int>()
        check(g.begin(1, 100, true, 105) != null)
        check(g.begin(1, 200, true, 207) == null)
        check(g.begin(1, 300, false, 305) == null)
    }
    case("a new chat alert can follow a prebind notification") {
        val g = Occurrences<Int>()
        g.baseline(listOf(1))
        check(g.begin(1, 100, false) == null)
        check(g.begin(1, 200, false, 207) != null)
    }
    case("failed starts still request a stop once and retain uncertainty") {
        val levels = mutableListOf<Boolean>()
        check(runRhythm(Pattern.DOUBLE, { true }, { levels.add(it); !it }, {}) == Receipt.UNKNOWN)
        check(levels == listOf(true, false))
    }
    case("never repeat calls or a failed command") {
        for (p in Pattern.entries) {
            var starts = 0
            check(runRhythm(p, { true }, { if (it) starts++; true }, {}) == Receipt.SUBMITTED)
            check(starts in 1..3)
        }
    }
    println("Passed " + passed + " Kotlin cases.")
    checkMatrices()
}
