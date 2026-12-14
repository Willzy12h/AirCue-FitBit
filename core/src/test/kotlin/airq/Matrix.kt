package airq

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Compare civil time to a minute-of-week reference, including repeated and skipped hours. */
private fun checkWeekMasks() {
    var checks = 0
    val cases = listOf(
        "2026-03-23" to "Europe/London", "2026-10-19" to "Europe/London",
        "2026-03-02" to "America/New_York", "2026-10-26" to "America/New_York",
        "2026-03-30" to "Australia/Lord_Howe", "2026-09-28" to "Australia/Lord_Howe",
        "2026-12-07" to "Asia/Kathmandu")
    for ((day, zone) in cases) {
        val start = LocalDate.parse(day).atStartOfDay(ZoneId.of(zone))
        val length = Duration.between(start, start.plusWeeks(1)).toMinutes().toInt()
        val week = List(length) { start.plusMinutes(it.toLong()) }
        check(week.first().dayOfWeek == DayOfWeek.MONDAY)
        for ((from, until) in listOf(1350 to 420, 60 to 119, 1380 to 0, 0 to 1439)) {
            val expected = IntArray(10080)
            val duration = Math.floorMod(until - from, 1440)
            for (d in 0..6) for (t in 0 until duration)
                expected[(d * 1440 + from + t) % 10080] = 1 shl d
            for (mask in 1..127) {
                val q = Schedule(mask, from, until)
                check(!q.copy(enabled = false).active(start))
                for (at in week) {
                    val local = at.dayOfWeek.ordinal * 1440 + at.hour * 60 + at.minute
                    check(q.active(at) == ((expected[local] and mask) != 0)) {
                        "Schedule mask $mask, $from to $until failed at $at"
                    }
                    checks++
                }
            }
        }
    }
    println("PASS $checks local-minute comparisons (127 weekday selections, 4 windows, 7 weeks with full/half-hour DST and fixed offset)")
}

/** Vary each prerequisite independently. Only a fully matched shared client may proceed. */
private fun checkCombinations() {
    val start = ZonedDateTime.parse("2026-12-14T12:00:00Z")
    val owner = Binding(10, 11L)
    val prior = Binding(10, 10L)
    val chosen = Rules(owner, true, mapOf(1 to Pattern.DOUBLE), standardOnly = true)
    var n = 0
    var allow = 0
    for (bits in 0 until (1 shl 16)) {
        fun has(i: Int) = (bits and (1 shl i)) != 0
        val e = Event(1, 1, 1, if (has(12)) 1 else 0, Kind.NEW_ALERT, has(0), has(1), 1)
        val rule = chosen.copy(enabled = has(2), owner = if (has(3)) owner else prior)
        val current = Snapshot(start, 12000, rule, Link(if (has(4)) owner else prior, has(5), has(6), has(7), has(8)),
            unlocked = has(9), listener = has(10), nearby = has(11), paused = !has(13), active = has(14), epoch = if (has(15)) 1 else 2)
        for (channel in Availability.entries) for (mode in Filter.entries) {
            val state = current.copy(link = current.link.copy(channel = channel), filter = mode)
            val yes = decide(e, state, owner, Pattern.DOUBLE) == null
            check(yes == (bits == 65535 && channel == Availability.STANDARD_SHARED && mode == Filter.ALL)) {
                "Unexpected decision for $bits at $channel, $mode"
            }
            if (yes) allow++
            n++
        }
    }
    check(allow == 1)
    println("PASS $n synthetic permission, ownership, time, DND, epoch and link combinations. Only one fully eligible state.")
}

/** Inject cancellation at each gap, then rejection or failure at each start and stop. */
private fun checkInterruptedPatterns() {
    var n = 0
    for (p in Pattern.entries) {
        for (cancelAt in 0..p.pulses) {
            val sent = mutableListOf<Boolean>()
            val result = runRhythm(p, { sent.size / 2 < cancelAt }, { sent.add(it) }, {})
            check(sent.size == 2 * cancelAt && sent.withIndex().all { it.value == (it.index % 2 == 0) })
            check(result == if (cancelAt == p.pulses) Receipt.SUBMITTED else Receipt.CANCELLED_AND_SAFE)
            n++
        }
        for (failed in 1..p.pulses * 2) for (throws in listOf(false, true)) {
            val sent = mutableListOf<Boolean>()
            val result = runRhythm(p, { true }, {
                sent.add(it)
                if (sent.size == failed && throws) error("synthetic operation error")
                sent.size != failed
            }, {})
            check(result == Receipt.UNKNOWN && sent.last() == false && sent.size == failed + failed % 2)
            n++
        }
    }
    println("PASS $n pattern scenarios, all possible cancellation points and single start/stop rejection or exception.")
}

internal fun checkMatrices() {
    checkWeekMasks()
    checkCombinations()
    checkInterruptedPatterns()
}
