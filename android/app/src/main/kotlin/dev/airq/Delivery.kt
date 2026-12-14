package dev.airq

import airq.*
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.os.UserManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationManagerCompat
import java.time.ZonedDateTime
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow

const val HEALTH_PACKAGE = "com.fitbit.FitbitMobile"
const val AIRBRIDGE_PACKAGE = "com.vibebridge.fitbit"
const val RELAY_PACKAGE = "dev.airpulse.airrelay"
private const val CHANNEL = "airq.bridge.v1"
private const val SIGNAL = 119
private const val OFFICIAL = "92804cbff23efd818e9efd0f7262c064537fe2336520c04d3f2ef90b2643c58d"

enum class Partner(val label: String) {
    AIRBRIDGE("AirBridge Full"), RELAY("Air Relay"), NONE("Bridge unavailable"), MULTIPLE("Two bridges active")
}

/** This checks for enabled listeners. The receiving app's saved tracker remains private to it. */
fun Context.partner(): Partner = runCatching {
    val packages = NotificationManagerCompat.getEnabledListenerPackages(this)
    val bridge = AIRBRIDGE_PACKAGE in packages
    val relay = RELAY_PACKAGE in packages
    when {
        bridge && relay -> Partner.MULTIPLE
        bridge && packageManager.hasSigningCertificate(
            AIRBRIDGE_PACKAGE, OFFICIAL.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
            PackageManager.CERT_INPUT_SHA256
        ) -> Partner.AIRBRIDGE
        relay && packageManager.getInstallSourceInfo(RELAY_PACKAGE).installingPackageName == "com.android.vending" ->
            Partner.RELAY
        else -> Partner.NONE
    }
}.getOrDefault(Partner.NONE)

fun Context.dnd(): Filter = when (runCatching {
    getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
}.getOrNull()) {
    NotificationManager.INTERRUPTION_FILTER_ALL -> Filter.ALL
    NotificationManager.INTERRUPTION_FILTER_NONE, NotificationManager.INTERRUPTION_FILTER_ALARMS,
    NotificationManager.INTERRUPTION_FILTER_PRIORITY -> Filter.RESTRICTED
    else -> Filter.UNKNOWN
}

val Pattern.label: String get() = when (this) {
    Pattern.SINGLE -> "Single"
    Pattern.DOUBLE -> "Double"
    Pattern.TRIPLE -> "Triple"
    Pattern.SPACED_DOUBLE -> "Spaced double"
}

fun Context.bridgeChannelOn(): Boolean {
    if (!canPost()) return false
    val nm = getSystemService(NotificationManager::class.java) ?: return false
    val channel = nm.getNotificationChannel(CHANNEL) ?: return true
    // Air Relay filters LOW channels. Keep default importance but never make a second phone sound.
    return channel.importance == NotificationManager.IMPORTANCE_DEFAULT &&
        channel.sound == null && !channel.shouldVibrate()
}

private fun AirQ.postSignal(pattern: Pattern): Boolean {
    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
    val nm = getSystemService(NotificationManager::class.java) ?: return false
    val channel = NotificationChannel(CHANNEL, "Bridge signals", NotificationManager.IMPORTANCE_DEFAULT).apply {
        description = "One brief, generic notification for an enabled alert."
        setSound(null, null)
        enableVibration(false)
        setShowBadge(false)
        lockscreenVisibility = Notification.VISIBILITY_SECRET
    }
    nm.createNotificationChannel(channel)
    if (!bridgeChannelOn()) return false
    val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    // No package, sender, message, number or identifier ever leaves the listener.
    val n = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_signal)
        .setContentTitle("AirQ")
        .setContentText(if (pattern == Pattern.SPACED_DOUBLE) "Spaced" else pattern.label)
        .setContentIntent(open)
        .setLocalOnly(true)
        .setShowWhen(false)
        .setAutoCancel(true)
        .setTimeoutAfter(5_000)
        .setVisibility(Notification.VISIBILITY_SECRET)
        .build()
    nm.notify(SIGNAL, n)
    return true
}

data class Totals(val requested: Int = 0, val skipped: Int = 0, val interrupted: Int = 0)
data class TestResult(val output: Output, val outcome: Outcome, val capability: Capability) {
    val submitted get() = outcome == Outcome.SUBMITTED
    val label get() = when (outcome) {
        Outcome.SUBMITTED -> when (output) {
            Output.DIRECT -> "Sent to Bluetooth"
            Output.BRIDGE -> "Signal posted"
            else -> "Phone pulse requested"
        }
        Outcome.QUIET -> "Quiet or paused"
        Outcome.ACCESS -> "Check access"
        Outcome.ABSENT -> "Out of range"
        Outcome.UNVERIFIED -> "Verify your Air"
        Outcome.RECOVERY -> "Check your Air first"
        Outcome.UNAVAILABLE -> if (capability == Capability.MISSING) "Direct alerts unsupported" else "Air unavailable"
        Outcome.BACKOFF -> "Try again later"
        Outcome.BURST, Outcome.BUSY -> "Please wait"
        Outcome.OFF -> "Alerts off"
        Outcome.STALE, Outcome.CANCELLED -> "Alert ended"
        else -> "No alert sent"
    }
}

class Engine(private val app: AirQ) {
    private val worker = Executors.newSingleThreadExecutor()
    private val occupied = AtomicBoolean()
    private val testing = AtomicBoolean()
    private val epoch = AtomicLong(1)
    private val events = AtomicLong()
    private val direct = DirectAlert(app)
    private var transport = Relay(direct, app.recovery)
    private val recent = mutableMapOf<Int, Long>()
    private val phone get() = app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    val counts = MutableStateFlow(Totals())
    val test = MutableStateFlow<TestResult?>(null)
    val running = MutableStateFlow(false)
    val holding = MutableStateFlow(app.recovery.blocked)
    private var lastDispatch = -10_000L
    private var lastSelection = app.current.selection
    val generation get() = epoch.get()

    @Synchronized fun clearCounts() { counts.value = Totals() }
    fun clearResult() { test.value = null }
    fun cancelTest() {
        if (testing.get()) invalidate() else clearResult()
    }
    fun invalidate() {
        epoch.incrementAndGet()
        clearResult()
        // Cancel only our own phone vibration and temporary compatibility notification.
        try { phone?.cancel() } catch (_: RuntimeException) { /* No active phone output. */ }
        try { app.getSystemService(NotificationManager::class.java)?.cancel(SIGNAL) } catch (_: RuntimeException) { /* Signal expires. */ }
    }

    fun afterIdle(block: () -> Unit) = worker.execute { app.mainExecutor.execute(block) }

    fun acknowledge() {
        if (occupied.get()) return
        worker.execute {
            try {
                app.recovery.blocked = false
                transport = Relay(direct, app.recovery)
            } catch (_: Exception) { app.storageFault.value = true }
            holding.value = app.recovery.blocked
        }
    }

    @Synchronized private fun remember(outcome: Outcome) {
        if (!app.current.counts) return
        val n = counts.value
        counts.value = when (outcome) {
            Outcome.SUBMITTED, Outcome.VERIFIED -> n.copy(requested = n.requested + 1)
            Outcome.RECOVERY, Outcome.CANCELLED -> n.copy(interrupted = n.interrupted + 1)
            else -> n.copy(skipped = n.skipped + 1)
        }
    }

    /** Deliberate test. Does not grant permission or turn on background delivery. */
    fun tryAlert(pattern: Pattern) {
        dispatch(-1, pattern, Kind.NEW_ALERT, 0, true) { true }
    }

    fun incoming(index: Int, pattern: Pattern, kind: Kind, age: Long, active: () -> Boolean) {
        dispatch(index, pattern, kind, age, false, active)
    }

    private fun dispatch(
        source: Int, pattern: Pattern, kind: Kind, age: Long, manual: Boolean, active: () -> Boolean
    ) {
        val config = app.current
        val started = generation
        if (!occupied.compareAndSet(false, true)) {
            if (manual) test.value = TestResult(config.output, Outcome.BUSY, Capability.UNKNOWN)
            else remember(Outcome.BUSY)
            return
        }
        testing.set(manual)
        running.value = true
        if (manual) clearResult()
        val id = events.incrementAndGet()
        val event = Event(id, source, id, SystemClock.elapsedRealtime() - age, kind, true, true, started)
        worker.execute {
            try {
                val result = execute(event, config, pattern, manual, active)
                if (!manual) remember(result)
                if (manual && started == generation) test.value = TestResult(config.output, result, direct.capability)
            } catch (_: Exception) {
                if (manual && started == generation) test.value = TestResult(config.output, Outcome.UNAVAILABLE, Capability.UNKNOWN)
                else if (!manual) remember(Outcome.UNAVAILABLE)
            } finally {
                holding.value = app.recovery.blocked
                testing.set(false)
                running.value = false
                occupied.set(false)
            }
        }
    }

    private fun execute(
        event: Event, config: Config, pattern: Pattern, manual: Boolean, active: () -> Boolean
    ): Outcome {
        val output = config.output
        if (output == Output.NONE || !app.ready.value || app.storageFault.value) return Outcome.ACCESS
        if (config.selection != lastSelection) {
            lastSelection = config.selection
            transport = Relay(direct, app.recovery)
            direct.reset()
        }
        if (!manual && (!config.confirmed || !config.enabled)) return Outcome.OFF
        if (output != Output.PHONE && app.recovery.blocked) return Outcome.RECOVERY
        val now = SystemClock.elapsedRealtime()
        if (now - lastDispatch < 1_500L || (!manual && now - (recent[event.source] ?: -10_000) < 5_000L))
            return Outcome.BURST
        val rule = config.rules.getOrNull(event.source)
        if (!manual && rule?.pattern != pattern) return Outcome.FILTERED
        val rules = Rules(config.selection?.binding, manual || config.enabled, mapOf(event.source to pattern),
            if (rule?.calls == true) setOf(event.source) else emptySet(),
            config.schedules.filter { it.enabled }.map { it.window }, config.followDnd,
            standardOnly = output == Output.DIRECT)

        fun read(): Snapshot {
            val band = if (output == Output.PHONE) Link() else app.checkBand(config.selection).asLink(config.selection)
            return Snapshot(
                now = ZonedDateTime.now(), elapsedMs = SystemClock.elapsedRealtime(), rules = rules, link = band,
                unlocked = app.getSystemService(UserManager::class.java)?.isUserUnlocked == true,
                listener = manual || (app.listener.value && app.listenerGranted()),
                nearby = output == Output.PHONE || app.hasBluetooth(),
                paused = config.pause.left() > 0 || config.sync.left() > 0,
                filter = app.dnd(), active = active() && app.current === config && !app.storageFault.value,
                epoch = generation
            )
        }

        fun check(): Outcome? {
            val state = read()
            eventBlock(event, state, pattern)?.let { return it }
            if (output != Output.PHONE) {
                if (!state.link.associated || !state.link.leBonded) return Outcome.UNVERIFIED
                if (!state.link.connected) return Outcome.ABSENT
                if (!state.link.encrypted) return Outcome.UNVERIFIED
            }
            return null
        }

        check()?.let { return it }
        lastDispatch = now
        recent[event.source] = now
        return when (output) {
            Output.NONE -> Outcome.OFF
            Output.DIRECT -> transport.dispatch(event, ::read)
            Output.BRIDGE -> {
                if (!app.bridgeChannelOn() || config.partner !in setOf(Partner.AIRBRIDGE, Partner.RELAY) ||
                    app.partner() != config.partner) return Outcome.ACCESS
                check()?.let { return it }
                if (!app.postSignal(pattern)) Outcome.ACCESS else Outcome.SUBMITTED
            }
            Output.PHONE -> {
                val motor = phone?.takeIf { it.hasVibrator() } ?: return Outcome.UNAVAILABLE
                val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION)
                repeat(pattern.pulses) { i ->
                    if (i > 0) Thread.sleep(pattern.gapMs)
                    check()?.let { return it }
                    motor.vibrate(VibrationEffect.createOneShot(PULSE_MS, VibrationEffect.DEFAULT_AMPLITUDE), attrs)
                    Thread.sleep(PULSE_MS)
                }
                Outcome.SUBMITTED
            }
        }
    }
}
