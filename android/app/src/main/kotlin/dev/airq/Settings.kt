package dev.airq

import airq.Binding
import airq.Journal
import airq.Pattern
import airq.Schedule
import airq.Silence
import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.time.ZonedDateTime
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode(val label: String) { SYSTEM("System"), DAY("Day"), NIGHT("Night") }
enum class Output(val label: String) {
    NONE("Choose delivery"), DIRECT("Direct Bluetooth"), BRIDGE("Via a bridge"), PHONE("Phone only")
}

data class Rule(val pkg: String, val pattern: Pattern?, val calls: Boolean = false)
data class Selection(val id: Int, val generation: Long, val digest: String) {
    init { require(id > 0 && generation > 0 && digest.matches(Regex("[a-f0-9]{64}"))) }
    val binding get() = Binding(id, generation)
    override fun toString() = "Selection(private)"
}

data class Config(
    val output: Output = Output.NONE,
    val selection: Selection? = null,
    val partner: Partner = Partner.NONE,
    val enabled: Boolean = false,
    val confirmed: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val rules: List<Rule> = emptyList(),
    val schedules: List<Schedule> = listOf(Schedule(enabled = false)),
    val followDnd: Boolean = true,
    val pause: Silence = Silence.none,
    val sync: Silence = Silence.none,
    val counts: Boolean = false
) {
    init {
        require(rules.size <= 200 && rules.map { it.pkg }.distinct().size == rules.size)
        require(rules.all { it.pkg.length in 1..255 && it.pkg.matches(Regex("[A-Za-z0-9_.]+")) })
        require(schedules.size in 1..7)
        if (confirmed) require(output != Output.NONE)
        if (confirmed && output == Output.BRIDGE) require(partner in setOf(Partner.AIRBRIDGE, Partner.RELAY))
        if (enabled) require(confirmed)
        if (confirmed && output != Output.PHONE) require(selection != null)
    }

    fun put(rule: Rule): Config {
        val changed = rules.toMutableList()
        val i = changed.indexOfFirst { it.pkg == rule.pkg }
        if (i < 0) changed.add(rule) else changed[i] = rule
        return copy(rules = changed)
    }

    fun quiet(now: ZonedDateTime) = schedules.any { it.active(now) }
    override fun toString() = "Config(private)"
}

fun Silence.left() = remaining(System.currentTimeMillis(), SystemClock.elapsedRealtime())
fun silenceFor(ms: Long) = Silence.start(System.currentTimeMillis(), SystemClock.elapsedRealtime(), ms)
fun Context.permitted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
fun Context.listenerGranted(): Boolean = runCatching {
    getSystemService(NotificationManager::class.java)!!
        .isNotificationListenerAccessGranted(ComponentName(this, Alerts::class.java))
}.getOrDefault(false)

fun Context.canPost() = permitted(Manifest.permission.POST_NOTIFICATIONS) &&
    getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
fun Context.hasBluetooth() = permitted(Manifest.permission.BLUETOOTH_CONNECT)

internal fun pack(config: Config): String {
    fun Silence.json() = JSONArray().put(endMs).put(startedUptime).put(lengthMs)
    return with(config) {
        JSONObject().apply {
            put("version", 1)
            put("output", output.name)
            put("partner", partner.name)
            put("enabled", enabled)
            put("confirmed", confirmed)
            put("theme", theme.name)
            put("follow", followDnd)
            put("pause", pause.json())
            put("sync", sync.json())
            put("counts", counts)
            selection?.let { put("selection", JSONArray().put(it.id).put(it.generation).put(it.digest)) }
            put("rules", JSONArray().apply {
                rules.forEach { put(JSONArray().put(it.pkg).put(it.pattern?.name ?: "OFF").put(it.calls)) }
            })
            put("times", JSONArray().apply {
                schedules.forEach { put(JSONArray().put(it.mask).put(it.from).put(it.until).put(it.enabled)) }
            })
        }.toString()
    }
}

internal fun unpack(value: String): Config {
    fun JSONArray.silence() = Silence(getLong(0), getLong(1), getLong(2))
    val obj = JSONObject(value)
    require(obj.getInt("version") == 1)
    val rules = obj.getJSONArray("rules")
    val times = obj.getJSONArray("times")
    require(rules.length() <= 200 && times.length() in 1..7)
    return Config(
        output = Output.valueOf(obj.getString("output")),
        partner = Partner.valueOf(obj.getString("partner")),
        selection = obj.optJSONArray("selection")?.let { Selection(it.getInt(0), it.getLong(1), it.getString(2)) },
        enabled = obj.getBoolean("enabled"),
        confirmed = obj.getBoolean("confirmed"),
        theme = ThemeMode.valueOf(obj.getString("theme")),
        followDnd = obj.getBoolean("follow"),
        counts = obj.getBoolean("counts"),
        pause = obj.getJSONArray("pause").silence(),
        sync = obj.getJSONArray("sync").silence(),
        rules = List(rules.length()) { i ->
            val r = rules.getJSONArray(i)
            Rule(r.getString(0), r.getString(1).takeUnless { it == "OFF" }?.let(Pattern::valueOf), r.getBoolean(2))
        },
        schedules = List(times.length()) { i ->
            val s = times.getJSONArray(i)
            Schedule(s.getInt(0), s.getInt(1), s.getInt(2), s.getBoolean(3))
        }
    )
}

private fun AtomicFile.writeFully(data: String) {
    val out = startWrite()
    try {
        out.write(data.toByteArray())
        out.fd.sync()
        finishWrite(out)
        check(readFully().contentEquals(data.toByteArray()))
    } catch (e: Exception) {
        failWrite(out)
        throw e
    }
}

/** Private crash marker. Absence means that no direct alert was started. */
class Recovery(context: Context) : Journal {
    private val file = AtomicFile(File(context.noBackupFilesDir, "delivery"))
    @Volatile private var hold = runCatching {
        file.baseFile.exists() && String(file.readFully()) != "clear"
    }.getOrDefault(true)
    override var blocked: Boolean
        get() = hold
        @Synchronized set(value) {
            hold = true
            file.writeFully(if (value) "pending" else "clear")
            hold = value
        }
}

class AirQ : Application() {
    private val file by lazy { AtomicFile(File(noBackupFilesDir, "rules")) }
    private val writer = Executors.newSingleThreadExecutor()
    private val model = MutableStateFlow(Config())
    val config = model.asStateFlow()
    val current get() = model.value
    val storageFault = MutableStateFlow(false)
    val ready = MutableStateFlow(false)
    val listener = MutableStateFlow(false)
    val recovery by lazy { Recovery(this) }
    val engine by lazy { Engine(this) }

    override fun onCreate() {
        super.onCreate()
        watchBondLoss()
        writer.execute {
            try {
                if (file.baseFile.exists()) {
                    require(file.baseFile.length() <= 256 * 1024)
                    model.value = unpack(String(file.readFully())).copy(counts = false)
                }
                recovery.blocked
            } catch (_: Exception) {
                storageFault.value = true
            } finally {
                ready.value = true
            }
        }
    }

    /** Write the whole snapshot off the UI thread. Changes invalidate in-flight work. */
    @Synchronized fun edit(change: (Config) -> Config) {
        if (!ready.value || storageFault.value) return
        val next = change(current)
        if (next == current) return
        model.value = next
        engine.invalidate()
        if (!next.counts) engine.clearCounts()
        save(next)
    }

    private fun save(value: Config) {
        writer.execute {
            try {
                file.writeFully(pack(value.copy(counts = false)))
            } catch (_: Exception) {
                storageFault.value = true
                engine.invalidate()
            }
        }
    }

    @Synchronized fun clearRules() {
        model.value = Config()
        storageFault.value = false
        engine.invalidate()
        engine.clearCounts()
        save(current)
    }
}

data class LaunchApp(val pkg: String, val label: String)

fun Context.availableApps(): List<LaunchApp> {
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val skip = setOf(packageName, "com.vibebridge.fitbit", "com.vibebridge.fitbit.calls", "dev.airpulse.airrelay")
    return packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
        .filter { it.activityInfo.packageName !in skip && it.activityInfo.applicationInfo.enabled }
        .map { LaunchApp(it.activityInfo.packageName, it.loadLabel(packageManager).toString().take(100)) }
        .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
}
