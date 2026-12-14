package dev.airq

import airq.Pattern
import airq.pulses
import airq.gapMs
import airq.Schedule
import airq.Silence
import android.Manifest
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val app = application as AirQ
            val config by app.config.collectAsStateWithLifecycle()
            val ready by app.ready.collectAsStateWithLifecycle()
            val dark = when (config.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DAY -> false
                ThemeMode.NIGHT -> true
            }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
            AirTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = ink.background, contentColor = ink.onBackground) {
                    if (ready) AirScreen(app)
                }
            }
        }
    }
}

private enum class Page(val title: String) {
    HOME("AirQ"), SETTINGS("Settings"), DEVICE("Delivery"), BAND("My Air"),
    ACCESS("Access"), APPS("Choose apps"), RULE("Pattern"), QUIET("Quiet hours"),
    WINDOW("Schedule"), PAUSE("Pause alerts"), TEST("Test alert"), DIAGNOSTICS("Checks"),
    PRIVACY("Privacy"), SYNC("Google Health")
}

private fun timeLabel(value: Int) = String.format(Locale.ROOT, "%02d:%02d", value / 60, value % 60)
private fun windowLabel(s: Schedule) = timeLabel(s.from) + " – " + timeLabel(s.until)
private fun daysLabel(mask: Int) = when (mask) {
    127 -> "Daily"
    31 -> "Weekdays"
    96 -> "Weekend"
    else -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        .filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(" ")
}

private data class DeviceState(
    val band: Presence = Presence.NONE, val grant: Boolean = false, val post: Boolean = false,
    val nearby: Boolean = false, val partner: Partner = Partner.NONE, val dnd: airq.Filter = airq.Filter.UNKNOWN
)

private fun AirQ.deviceState() = DeviceState(
    if (current.output == Output.PHONE || current.output == Output.NONE) Presence.NONE else checkBand(current.selection).state,
    listenerGranted(), current.output == Output.BRIDGE && bridgeChannelOn(), hasBluetooth(),
    if (current.output == Output.BRIDGE) partner() else Partner.NONE, dnd()
)

private fun Config.issue(device: DeviceState): String? = when {
    output == Output.NONE -> "Choose delivery"
    output != Output.PHONE && device.band != Presence.READY -> device.band.label
    output == Output.BRIDGE && (device.partner != partner || partner !in setOf(Partner.AIRBRIDGE, Partner.RELAY)) -> "Check bridge"
    output == Output.BRIDGE && !device.post -> "Allow signals"
    else -> null
}

@Composable private fun AirScreen(app: AirQ) {
    val activity = checkNotNull(LocalActivity.current)
    val c by app.config.collectAsStateWithLifecycle()
    val listener by app.listener.collectAsStateWithLifecycle()
    val broken by app.storageFault.collectAsStateWithLifecycle()
    val hold by app.engine.holding.collectAsStateWithLifecycle()
    val running by app.engine.running.collectAsStateWithLifecycle()
    val result by app.engine.test.collectAsStateWithLifecycle()
    val counts by app.engine.counts.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var from by rememberSaveable { mutableStateOf(Page.HOME) }
    var editing by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable { mutableStateOf<Pattern?>(null) }
    var calls by rememberSaveable { mutableStateOf(false) }
    var trial by rememberSaveable { mutableStateOf(Pattern.DOUBLE) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var waiting by remember { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var device by remember { mutableStateOf(DeviceState()) }
    var apps by remember { mutableStateOf<List<LaunchApp>>(emptyList()) }
    var refreshed by remember { mutableIntStateOf(0) }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var associationRequest by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun message(s: String) = Toast.makeText(activity, s, Toast.LENGTH_SHORT).show()
    fun refresh() { refreshed++ }

    LaunchedEffect(lifecycle, refreshed, c.selection, c.output, listener) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            device = withContext(Dispatchers.IO) { app.deviceState() }
            apps = withContext(Dispatchers.IO) { app.availableApps() }
            while (true) {
                now = ZonedDateTime.now()
                delay(5_000)
                device = withContext(Dispatchers.IO) { app.deviceState() }
            }
        }
    }
    val names = remember(apps) { apps.associate { it.pkg to it.label } }
    fun display(pkg: String) = names[pkg] ?: pkg
    val pending = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != android.app.Activity.RESULT_OK) {
            associationRequest++
            waiting = false
            message("No Air selected")
        }
        refresh()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh()
        if (!it) message("Access remains off")
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (page == Page.TEST) app.engine.cancelTest()
    }
    fun go(next: Page) {
        if (page == Page.TEST) app.engine.cancelTest()
        if (next == Page.TEST) app.engine.clearResult()
        if (page == Page.BAND && waiting) {
            waiting = false
            associationRequest++
        }
        page = next
    }
    fun back() {
        go(when (page) {
            Page.RULE -> from
            Page.WINDOW -> Page.QUIET
            Page.BAND -> Page.DEVICE
            Page.PRIVACY, Page.DIAGNOSTICS -> Page.SETTINGS
            else -> Page.HOME
        })
    }
    BackHandler(page != Page.HOME) { back() }
    fun open(intent: Intent) {
        try { activity.startActivity(intent) } catch (_: RuntimeException) { message("Open this in Android settings") }
    }
    fun openApp(pkg: String) {
        val intent = app.packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) open(intent) else message("App unavailable")
    }
    fun allow() {
        val component = ComponentName(app, Alerts::class.java)
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
        if (detail.resolveActivity(app.packageManager) != null) open(detail)
        else open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    fun editRule(pkg: String) {
        val existing = c.rules.firstOrNull { it.pkg == pkg }
        from = page
        editing = pkg
        draft = if (existing == null) Pattern.DOUBLE else existing.pattern
        calls = existing?.calls == true
        go(Page.RULE)
    }
    fun saveRule() {
        if (c.rules.none { it.pkg == editing } && c.rules.size >= 200) return message("Rule limit reached")
        app.edit { it.put(Rule(editing, draft, calls)) }
        query = ""
        if (draft != null && !c.confirmed) {
            trial = draft ?: Pattern.DOUBLE
            go(if (c.output == Output.NONE) Page.DEVICE else if (!device.grant) Page.ACCESS else Page.TEST)
        } else go(Page.HOME)
    }
    fun testOrNext() {
        go(when {
            c.output == Output.NONE -> Page.DEVICE
            c.output != Output.PHONE && device.band != Presence.READY -> Page.BAND
            c.output == Output.BRIDGE && c.issue(device) != null -> Page.DEVICE
            c.rules.none { it.pattern != null } -> Page.APPS
            !device.grant || !listener -> Page.ACCESS
            else -> Page.TEST
        })
    }
    fun associate() {
        if (!app.hasBluetooth()) {
            request.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        val list = app.eligibleBands()
        if (list.size != 1) {
            message(if (list.isEmpty()) "Connect your Air in Google Health first" else "Keep only your Air connected")
            return
        }
        waiting = true
        val id = ++associationRequest
        app.associateBand(list.single(), { intent ->
            if (id == associationRequest && !activity.isFinishing && !activity.isDestroyed)
                pending.launch(IntentSenderRequest.Builder(intent).build())
        }) { selected ->
            if (id == associationRequest && !activity.isFinishing && !activity.isDestroyed) {
                waiting = false
                if (selected == null) message("Couldn’t verify your Air")
                else {
                    app.edit { it.copy(selection = selected, confirmed = false, enabled = false) }
                    message("Air verified")
                    go(Page.DEVICE)
                }
                refresh()
            }
        }
    }
    LaunchedEffect(waiting) {
        if (waiting) {
            delay(45_000)
            waiting = false
            associationRequest++
            message("Selection timed out")
        }
    }
    fun pause(ms: Long) {
        app.edit { it.copy(pause = if (ms == 0L) Silence.indefinite else silenceFor(ms)) }
        go(Page.HOME)
    }
    fun sync(ms: Long) {
        app.edit { if (it.sync.left() > ms) it else it.copy(sync = silenceFor(ms)) }
        go(Page.HOME)
        app.engine.afterIdle {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) openApp(HEALTH_PACKAGE)
        }
    }
    val syncLeft = c.sync.left()
    val pauseLeft = c.pause.left()
    val paused = syncLeft > 0 || pauseLeft > 0
    fun leftText(ms: Long) = if (ms == Long.MAX_VALUE) "" else " · " + ((ms + 59_999) / 60_000) + " min"
    val dnd = c.followDnd && device.dnd != airq.Filter.ALL
    val quiet = c.quiet(now)
    val issue = c.issue(device)
    val reason = when {
        broken -> "Storage error"
        hold && c.output != Output.PHONE -> "Check your Air"
        c.output == Output.NONE -> "Set up AirQ"
        syncLeft > 0 -> "Sync break" + leftText(syncLeft)
        pauseLeft > 0 -> "Paused" + leftText(pauseLeft)
        issue != null -> issue
        !device.grant -> "Access needed"
        !listener -> "Listener offline"
        !c.confirmed -> "Test needed"
        !c.enabled -> "Alerts off"
        c.rules.none { it.pattern != null } -> "No apps on"
        dnd -> if (device.dnd == airq.Filter.UNKNOWN) "DND unknown" else "Do Not Disturb"
        quiet -> "Quiet hours"
        else -> "Alerts active"
    }
    val activeWindows = c.schedules.filter { it.enabled }
    val summary = when (activeWindows.size) {
        0 -> if (c.followDnd) "Follows Do Not Disturb" else "Schedule off"
        1 -> windowLabel(activeWindows.first()) + " · " + daysLabel(activeWindows.first().mask)
        else -> activeWindows.size.toString() + " schedules"
    }
    val trialAllowed = !running && !broken && !paused && !dnd && !quiet && issue == null &&
        (!hold || c.output == Output.PHONE)
    val trialNote = when {
        hold && c.output != Output.PHONE -> "Review the previous alert in Checks."
        paused -> "Resume alerts to test."
        quiet || dnd -> "Quiet mode is active. Test later."
        issue != null -> issue
        result?.capability == Capability.MISSING && c.output == Output.DIRECT ->
            "This Air has no standard alert service. Choose a bridge or phone delivery."
        c.output == Output.BRIDGE -> "Your bridge controls the wrist pattern. Check the result on your Air."
        c.output == Output.DIRECT -> "This will try the standard alert service on your selected Air."
        else -> "This will vibrate your phone."
    }
    fun choose(output: Output) {
        if (output != c.output) app.edit {
            it.copy(output = output, enabled = false, confirmed = false, partner = Partner.NONE)
        }
        refresh()
        if (output != Output.PHONE && c.selection == null) go(Page.BAND)
    }
    fun resume() {
        app.edit { if (it.sync.left() > 0) it.copy(sync = Silence.none) else it.copy(pause = Silence.none) }
    }
    fun toggle(on: Boolean) {
        if (on && (!c.confirmed || issue != null || !device.grant || !listener)) {
            if (device.grant && !listener) go(Page.ACCESS) else testOrNext()
        } else app.edit { it.copy(enabled = on) }
    }
    val root = page == Page.HOME
    val title = if (page == Page.RULE) display(editing) else page.title
    val footer: @Composable ColumnScope.() -> Unit = {
        if (broken) {
            Action("Reset local rules") { dialog = "reset" }
        } else when (page) {
            Page.HOME -> {
                Panel { Choice("Quiet hours", summary, IconPath.Moon) { go(Page.QUIET) } }
                PairActions(if (syncLeft > 0) "End break" else if (paused) "Resume" else "Pause", "Test alert",
                    if (paused) IconPath.Play else IconPath.Pause, IconPath.Vibrate,
                    first = { if (paused) resume() else go(Page.PAUSE) },
                    second = { if (c.output == Output.NONE) go(Page.DEVICE) else go(Page.TEST) })
            }
            Page.DEVICE -> {
                Action(if (c.output != Output.PHONE && c.output != Output.NONE && device.band != Presence.READY)
                    "Verify Air" else if (c.confirmed) "Done" else "Continue",
                    enabled = c.output != Output.NONE && (c.output != Output.BRIDGE ||
                        device.band != Presence.READY || (issue == null && c.partner in setOf(Partner.AIRBRIDGE, Partner.RELAY)))
                ) { if (c.confirmed && issue == null) go(Page.HOME) else testOrNext() }
            }
            Page.ACCESS -> {
                if (device.grant && !listener) Action("Reconnect listener", primary = false) {
                    runCatching { NotificationListenerService.requestRebind(ComponentName(app, Alerts::class.java)) }
                        .onFailure { message("Review notification access") }
                }
                Action(if (device.grant) "Continue" else "Review access", enabled = !device.grant || listener) {
                    if (device.grant) testOrNext() else allow()
                }
            }
            Page.BAND -> {
                Action(if (waiting) "Waiting…" else if (!device.nearby) "Allow Nearby devices" else "Confirm my Air",
                    enabled = !waiting && Build.VERSION.SDK_INT >= 37) {
                    if (app.hasBluetooth()) dialog = "associate" else associate()
                }
            }
            Page.RULE -> Action("Save", enabled = draft != null || c.rules.any { it.pkg == editing }) { saveRule() }
            Page.TEST -> {
                if (issue != null || (result?.capability == Capability.MISSING && c.output == Output.DIRECT))
                    Action("Change delivery") { go(Page.DEVICE) }
                else if (hold && c.output != Output.PHONE)
                    Action("Review alert") { go(Page.DIAGNOSTICS) }
                else PairActions(if (running) "Sending…" else "Test", if (c.confirmed) "Done" else "I felt it",
                    IconPath.Vibrate, null, trialAllowed, !running && (c.confirmed || result?.submitted == true),
                    first = { app.engine.tryAlert(trial) },
                    second = {
                        if (!c.confirmed && result?.submitted == true) {
                            app.edit { it.copy(confirmed = true, enabled = device.grant && listener &&
                                it.rules.any { rule -> rule.pattern != null }) }
                        }
                        go(Page.HOME)
                    })
            }
            Page.APPS -> Action("Done") { go(Page.HOME) }
            else -> Unit
        }
    }
    val homeInfo = when {
        hold && c.output != Output.PHONE -> Page.DIAGNOSTICS
        c.output == Output.NONE -> Page.DEVICE
        c.output != Output.PHONE && device.band != Presence.READY -> Page.BAND
        issue != null -> Page.DEVICE
        c.rules.none { it.pattern != null } -> Page.APPS
        !device.grant || !listener -> Page.ACCESS
        !c.confirmed -> Page.TEST
        else -> Page.DEVICE
    }
    val steps = when (homeInfo) {
        Page.DEVICE -> "Choose delivery" to "Select where to send alerts."
        Page.ACCESS -> "Notification access" to "Review Android access."
        Page.APPS -> "Choose an app" to "Start with one vibration rule."
        Page.TEST -> "Try a pattern" to "Confirm what you feel."
        Page.BAND -> "Verify your Air" to "Only your paired tracker."
        else -> "Review delivery" to "Check the previous alert."
    }
    if (dialog.isNotEmpty()) {
        val description = when (dialog) {
            "recovery" -> "Check your Air and its settings in Google Health. Clear the hold only after the alert has stopped."
            "forget" -> "Remove AirQ’s selection and stop alerts. Google Health stays paired."
            "reset" -> "Erase AirQ rules, pauses and preferences. Android permissions stay unchanged."
            "remove" -> "Remove this app from your alert list?"
            "associate" -> "Confirm this is your own Fitbit Air. Keep its Google Health pairing. AirQ will ask Android to remember it."
            else -> "Leave AirQ settings unchanged?"
        }
        AlertDialog(onDismissRequest = { dialog = "" }, title = {
            Text(when (dialog) {
                "recovery" -> "Alert stopped?"
                "forget" -> "Forget Air?"
                "reset" -> "Reset AirQ?"
                "associate" -> "My Fitbit Air"
                else -> "Remove rule?"
            })
        }, text = { Text(description) }, confirmButton = {
            TextButton(onClick = {
                when (dialog) {
                    "recovery" -> app.engine.acknowledge()
                    "forget" -> {
                        app.edit { it.copy(selection = null, confirmed = false, enabled = false, partner = Partner.NONE) }
                        go(Page.HOME)
                    }
                    "associate" -> associate()
                    "reset" -> { app.clearRules(); go(Page.HOME) }
                    "remove" -> { app.edit { it.copy(rules = it.rules.filterNot { r -> r.pkg == editing }) }; go(Page.HOME) }
                }
                dialog = ""
            }) { Text(if (dialog == "recovery") "Yes, stopped" else if (dialog == "associate") "Confirm Air" else "Confirm") }
        }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } })
    }

    val content: @Composable ColumnScope.() -> Unit = {
        when (page) {
            Page.HOME -> {
                Hero(when (c.output) {
                    Output.NONE -> "Welcome"
                    Output.DIRECT -> "Fitbit Air"
                    Output.PHONE -> "Phone only"
                    Output.BRIDGE -> "Fitbit Air · Bridge"
                }, reason, c.enabled, reason == "Alerts active", { go(homeInfo) }, ::toggle)
                if (broken) Note("AirQ couldn’t read or save settings. Alerts are off.")
                else if (!c.confirmed) {
                    Panel { Choice(steps.first, steps.second, IconPath.Band) { go(homeInfo) } }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Section("App alerts")
                    TextButton(onClick = { query = ""; go(Page.APPS) }) {
                        Glyph(IconPath.Add, size = 18)
                        Text(" Apps", fontWeight = FontWeight.SemiBold)
                    }
                }
                if (c.rules.isEmpty()) {
                    Panel { Choice("Add your first app", "Only chosen apps can alert.", IconPath.Add) { go(Page.APPS) } }
                } else Panel {
                    c.rules.forEachIndexed { i, rule ->
                        if (i != 0) RuleLine()
                        Choice(display(rule.pkg), if (apps.isNotEmpty() && rule.pkg !in names) "Unavailable"
                            else (rule.pattern?.label ?: "Off") + if (rule.calls && rule.pattern != null) " · Calls" else "",
                            lead = { AppIcon(rule.pkg) }, end = {
                            Box(Modifier.width(52.dp).height(32.dp).clip(corners).background(ink.primaryContainer),
                                contentAlignment = Alignment.Center) { Marks(rule.pattern) }
                            Glyph(IconPath.Next, ink.onSurfaceVariant, 16)
                        }) { editRule(rule.pkg) }
                    }
                }
                if (c.output != Output.PHONE && c.output != Output.NONE) {
                    Panel {
                        if (c.confirmed && (issue != null || hold || !device.grant || !listener)) {
                            Choice(steps.first, steps.second, IconPath.Info) { go(homeInfo) }
                            RuleLine()
                        }
                        Choice("Google Health", if (syncLeft > 0) "Sync break active" else "Pause for sync",
                            IconPath.Sync) { go(Page.SYNC) }
                    }
                }
            }
            Page.SETTINGS -> {
                Panel {
                    Choice("Delivery", c.output.label, IconPath.Band) { go(Page.DEVICE) }
                    RuleLine()
                    Choice("Notification access", if (listener) "Connected" else "Review access", IconPath.Bell) { go(Page.ACCESS) }
                    RuleLine()
                    Choice("Google Health", "Pause for sync", IconPath.Sync) { go(Page.SYNC) }
                    RuleLine()
                    Choice("Quiet hours", summary, IconPath.Moon) { go(Page.QUIET) }
                }
                Section("Appearance")
                Panel {
                    ThemeMode.entries.forEach { theme ->
                        Choice(theme.label, icon = when (theme) {
                            ThemeMode.DAY -> IconPath.Sun
                            ThemeMode.NIGHT -> IconPath.Moon
                            ThemeMode.SYSTEM -> IconPath.Phone
                        }, selected = c.theme == theme) { app.edit { it.copy(theme = theme) } }
                    }
                }
                Panel {
                    Choice("Checks", if (hold) "Review needed" else "Access and delivery", IconPath.Tick) { go(Page.DIAGNOSTICS) }
                    RuleLine()
                    Choice("Privacy", "On this phone", IconPath.Lock) { go(Page.PRIVACY) }
                }
                Hint("AirQ · " + app.packageManager.getPackageInfo(app.packageName, 0).versionName)
            }
            Page.DEVICE -> {
                Section("Where to alert")
                Panel {
                    Choice("Direct Bluetooth", "Check standard alert support.", IconPath.Bt, c.output == Output.DIRECT) {
                        choose(Output.DIRECT)
                    }
                    Choice("Via a bridge", "AirBridge Full or Air Relay.", IconPath.Band, c.output == Output.BRIDGE) {
                        choose(Output.BRIDGE)
                    }
                    Choice("Phone only", "Use this phone’s vibration.", IconPath.Phone, c.output == Output.PHONE) {
                        choose(Output.PHONE)
                    }
                }
                if (c.output == Output.NONE) Note("AirQ starts with alerts off. Choose a route and try a pattern before enabling it.")
                if (c.output == Output.PHONE) Hint("No tracker connection. Other apps may still vibrate independently.")
                if (c.output == Output.DIRECT || c.output == Output.BRIDGE) {
                    Panel { Choice("My Fitbit Air", device.band.label, IconPath.Band) { go(Page.BAND) } }
                }
                if (c.output == Output.DIRECT) {
                    Note("Fitbit Air may lack the standard alert service. A manual test checks support. No private Fitbit settings are changed.")
                    Hint("Use only one wrist app. AirQ closes its own Bluetooth client after each attempt.")
                }
                if (c.output == Output.BRIDGE) {
                    val partner = device.partner
                    Note("Other notification readers may see the pattern name for 5 seconds. Keep default importance, sound and vibration off.")
                    Panel {
                        Choice(partner.label, "Review bridge access", IconPath.Bell) {
                            open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                        RuleLine()
                        Choice("Signal permission", if (device.post) "Allowed" else "Review", IconPath.Tick) {
                            if (app.permitted(Manifest.permission.POST_NOTIFICATIONS)) {
                                open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName))
                            } else request.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (partner == Partner.AIRBRIDGE || partner == Partner.RELAY) {
                        Hint(if (partner == Partner.AIRBRIDGE)
                            "Select AirQ in AirBridge Full. It uses one pattern and manages its own Bluetooth link."
                        else "In Air Relay select AirQ. Use Single, Double, Triple or Spaced as keywords. Choose your own alert for each.")
                        Hint("Turn off overlapping rules. AirQ cannot inspect or stop the bridge’s own connection.")
                        Action("Open " + partner.label, primary = false) {
                            openApp(if (partner == Partner.AIRBRIDGE) AIRBRIDGE_PACKAGE else RELAY_PACKAGE)
                        }
                        Panel { CheckRow("Same Air selected", "I checked the target in my bridge.", c.partner == partner) { yes ->
                            app.edit { it.copy(partner = if (yes) partner else Partner.NONE, confirmed = false, enabled = false) }
                        } }
                    } else Hint("Enable one bridge in Android notification access. Use the signed Full release or Air Relay from Google Play.")
                }
            }
            Page.BAND -> {
                Hero("Fitbit Air", device.band.label, c.enabled, device.band == Presence.READY, ::refresh, ::toggle)
                if (Build.VERSION.SDK_INT < 37) Note("Wrist verification requires Android 17. Phone delivery still works.")
                else {
                    Section("One paired Air")
                    Hint("Connect your Air in Google Health. Keep only your own Air connected while confirming.")
                    Hint("Nearby devices lets AirQ check the existing bond and encryption. No background scanning.")
                    Panel {
                        Choice("Open Google Health", icon = IconPath.Sync) { openApp(HEALTH_PACKAGE) }
                        RuleLine()
                        Choice("Refresh", icon = IconPath.Reset) { refresh() }
                    }
                    if (c.selection != null) TextButton(onClick = { dialog = "forget" }) { Text("Forget selection") }
                    if (device.nearby) Hint("Only the selected tracker is eligible. An uncertain identity blocks alerts.")
                }
            }
            Page.ACCESS -> {
                Section("Personal notifications")
                Note("Android access is broad. AirQ only uses the app, timing, alert flags and incoming call status. It ignores message text and work profiles.")
                Panel {
                    Choice("Notification access", if (device.grant) "Allowed" else "Off", IconPath.Bell) { allow() }
                    RuleLine()
                    Choice("Listener", if (listener) "Connected" else "Offline", IconPath.Reset) { refresh() }
                }
                Hint("No contacts, call log, sleep records or internet access. Android may limit sensitive alerts.")
                Hint("If Android stops AirQ, reopen it to check access. Battery limits can affect delivery.")
                TextButton(onClick = { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", app.packageName, null))) }) { Text("Android app settings") }
            }
            Page.APPS -> Unit
            Page.RULE -> {
                PatternPicker(draft, allowOff = true) { draft = it }
                Panel { CheckRow("Incoming calls", "Also allow verified call alerts from this app.", calls) { calls = it } }
                Hint("Call alerts use one pattern. No continuous ringing.")
                if (c.output == Output.BRIDGE) Hint("The bridge decides which pattern reaches your wrist.")
                if (c.rules.any { it.pkg == editing }) {
                    TextButton(onClick = { dialog = "remove" }) { Text("Remove rule") }
                }
            }
            Page.TEST -> {
                PatternPicker(trial, allowOff = false) { p -> if (!running && p != null) { trial = p; app.engine.clearResult() } }
                Note(trialNote)
                Text(if (running) "Requesting alert…" else result?.label ?: "Ready to test",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.SemiBold)
                if (result?.submitted == true && !c.confirmed) {
                    Hint("Only confirm if you felt it on the expected device.")
                    TextButton(onClick = { go(Page.DEVICE) }) { Text("Didn’t feel it") }
                }
            }
            Page.QUIET -> {
                Section("Schedules")
                c.schedules.forEachIndexed { i, schedule ->
                    Panel {
                        CheckRow(if (c.schedules.size == 1) "Use schedule" else "Schedule " + (i + 1),
                            on = schedule.enabled) { enabled ->
                            app.edit { it.copy(schedules = it.schedules.toMutableList().apply {
                                set(i, schedule.copy(enabled = enabled))
                            }) }
                        }
                        RuleLine()
                        Choice(windowLabel(schedule), daysLabel(schedule.mask), IconPath.Moon) {
                            index = i
                            go(Page.WINDOW)
                        }
                    }
                }
                if (c.schedules.size < 7) TextButton(onClick = { index = c.schedules.size; go(Page.WINDOW) }) {
                    Glyph(IconPath.Add); Text(" Add schedule")
                }
                Panel { CheckRow("Follow Do Not Disturb", "Includes Sleep when it activates DND.", c.followDnd) { on ->
                    app.edit { it.copy(followDnd = on) }
                } }
                Hint("Times follow your phone. Calls stay quiet too. Missed alerts won’t replay.")
            }
            Page.WINDOW -> {
                val schedule = c.schedules.getOrNull(index)
                EditWindow(schedule, save = { next ->
                    app.edit { old -> old.copy(schedules = old.schedules.toMutableList().apply {
                        if (index < size) set(index, next) else add(next)
                    }) }
                    go(Page.QUIET)
                }, remove = if (schedule != null && c.schedules.size > 1) ({
                    app.edit { old -> old.copy(schedules = old.schedules.filterIndexed { i, _ -> i != index }) }
                    go(Page.QUIET)
                }) else null)
            }
            Page.PAUSE -> {
                Section("Silence AirQ")
                Panel {
                    Choice("30 minutes", icon = IconPath.Pause) { pause(1_800_000L) }
                    RuleLine()
                    Choice("1 hour", icon = IconPath.Pause) { pause(3_600_000L) }
                    RuleLine()
                    Choice("Until 07:00", icon = IconPath.Moon) {
                        val here = ZonedDateTime.now()
                        val morning = here.with(LocalTime.of(7, 0))
                        pause(Duration.between(here, if (morning.isAfter(here)) morning else morning.plusDays(1)).toMillis())
                    }
                    RuleLine()
                    Choice("Until resumed", icon = IconPath.Play) { pause(0L) }
                }
                Panel { Choice("Pause for sync", "Open Google Health", IconPath.Sync) { go(Page.SYNC) } }
            }
            Page.SYNC -> {
                Section("Give sync time")
                Hint("Pause alerts and open Google Health. Pull down there to refresh.")
                Panel {
                    Choice("5 minutes", icon = IconPath.Sync) { sync(300_000L) }
                    RuleLine()
                    Choice("15 minutes", icon = IconPath.Sync) { sync(900_000L) }
                    RuleLine()
                    Choice("30 minutes", icon = IconPath.Sync) { sync(1_800_000L) }
                }
                if (syncLeft > 0) Action("End sync break") { app.edit { it.copy(sync = Silence.none) }; go(Page.HOME) }
                Note("AirQ releases its own connection. It can’t see sync progress or stop another bridge. Missed alerts stay silent.")
                if (device.partner == Partner.AIRBRIDGE)
                    Hint("AirBridge Full also has Open companion app. Use it to pause that bridge separately.")
            }
            Page.DIAGNOSTICS -> {
                if (hold) {
                    Note("The previous direct alert may not have stopped. Check your Air before resuming.")
                    Action("Review hold") { dialog = "recovery" }
                }
                Panel {
                    Choice("Delivery", c.output.label, IconPath.Band) { go(Page.DEVICE) }
                    RuleLine()
                    Choice("Listener", if (listener) "Connected" else "Offline", IconPath.Bell) { go(Page.ACCESS) }
                    RuleLine()
                    Choice("Do Not Disturb", when (device.dnd) {
                        airq.Filter.RESTRICTED -> "On"
                        airq.Filter.ALL -> "Off"
                        airq.Filter.UNKNOWN -> "Unknown"
                    }, IconPath.Moon) { go(Page.QUIET) }
                }
                Panel { CheckRow("Local counts", "No content or event history.", c.counts) { on -> app.edit { it.copy(counts = on) } } }
                if (c.counts) {
                    Section("This session")
                    Hint("Requested  " + counts.requested + "     Skipped  " + counts.skipped + "     Interrupted  " + counts.interrupted)
                    TextButton(onClick = { app.engine.clearCounts() }) { Text("Clear counts") }
                    Hint("Automatic requests only. Counts clear on process exit.")
                }
            }
            Page.PRIVACY -> {
                Section("Stored locally")
                Hint("Your app choices, schedule and tracker selection stay in private storage on this phone. No account, network or health access.")
                Section("Notification access")
                Hint("AirQ filters personal alerts on this phone. It never stores notification content, contacts or call numbers.")
                Section("Bridge signals")
                Hint("This optional route posts the pattern name for other notification readers. Their permissions and Bluetooth connections are separate.")
                Panel {
                    Choice("Android permissions", icon = IconPath.Lock) { go(Page.ACCESS) }
                    RuleLine()
                    Choice("Reset local rules", "Leaves Google Health paired.", IconPath.Reset) { dialog = "reset" }
                }
                Hint("Independent app. No affiliation with Google or Fitbit. Don’t rely on this for emergency alerts.")
            }
        }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 580.dp).fillMaxSize().padding(horizontal = 17.dp)) {
            val tight = maxHeight < 475.dp || LocalDensity.current.fontScale > 1.45f
            Column(Modifier.fillMaxSize()) {
                Brand(title, root, ::back) { go(Page.SETTINGS) }
                key(page) {
                    if (page == Page.APPS) {
                        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Search apps") }, shape = corners)
                        Spacer(Modifier.height(10.dp))
                        val filtered = apps.filter { it.label.contains(query, true) || it.pkg.contains(query, true) }
                        LazyColumn(Modifier.fillMaxWidth().weight(1f).clip(corners).background(ink.surface)) {
                            if (filtered.isEmpty()) item { Hint("No matching apps", Modifier.padding(18.dp)) }
                            items(filtered, key = { it.pkg }) { entry ->
                                val rule = c.rules.firstOrNull { it.pkg == entry.pkg }
                                Choice(entry.label, rule?.pattern?.label ?: "Off", lead = { AppIcon(entry.pkg) },
                                    end = { Glyph(if (rule?.pattern != null) IconPath.Tick else IconPath.Add) }
                                ) { editRule(entry.pkg) }
                                RuleLine()
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                                .padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            content()
                            if (tight) footer()
                        }
                    }
                    if (!tight || page == Page.APPS) {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp), content = footer)
                    }
                }
            }
        }
    }
}

@Composable private fun PatternPicker(value: Pattern?, allowOff: Boolean, pick: (Pattern?) -> Unit) {
    var play by remember { mutableIntStateOf(0) }
    var pulse by remember { mutableIntStateOf(-1) }
    val animate = android.animation.ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(value, play) {
        pulse = -1
        if (value == null || play == 0 || !animate) return@LaunchedEffect
        repeat(value.pulses) { i ->
            pulse = i
            delay(210)
            pulse = 9
            delay(value.gapMs)
        }
        pulse = -1
    }
    Column(Modifier.fillMaxWidth().clip(corners).background(ink.primaryContainer).padding(15.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) {
            Marks(value, large = true, playing = pulse)
        }
        Text(value?.label ?: "Off", color = ink.onPrimaryContainer)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Section("Pattern")
        TextButton(onClick = { play++ }, enabled = value != null) { Text("Visual preview") }
    }
    Panel {
        val choices = if (allowOff) listOf(null) + Pattern.entries else Pattern.entries
        choices.forEachIndexed { i, option ->
            if (i > 0) RuleLine()
            Choice(option?.label ?: "Off", selected = value == option, lead = {
                Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) { Marks(option) }
            }) { play = 0; pick(option) }
        }
    }
}

@Composable private fun EditWindow(current: Schedule?, save: (Schedule) -> Unit, remove: (() -> Unit)?) {
    val context = LocalContext.current
    val initial = current ?: Schedule()
    val pickerTheme = if (isNight) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert
    var mask by rememberSaveable { mutableIntStateOf(initial.mask) }
    var start by rememberSaveable { mutableIntStateOf(initial.from) }
    var end by rememberSaveable { mutableIntStateOf(initial.until) }
    fun choose(time: Int, set: (Int) -> Unit) {
        TimePickerDialog(context, pickerTheme, { _, hour, minute -> set(hour * 60 + minute) }, time / 60, time % 60,
            android.text.format.DateFormat.is24HourFormat(context)).show()
    }
    Section("Start days")
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, day ->
            val flag = 1 shl i
            val selected = mask and flag != 0
            FilterChip(selected, { mask = mask xor flag }, label = { Text(day) },
                modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    Panel {
        Choice("From", timeLabel(start), IconPath.Moon) { choose(start) { start = it } }
        RuleLine()
        Choice("Until", timeLabel(end), IconPath.Sun) { choose(end) { end = it } }
    }
    Hint(when {
        mask == 0 -> "Choose at least one day."
        start == end -> "Choose two different times."
        start > end -> "Ends the next morning."
        else -> "Ends on the same day."
    })
    Action("Save schedule", enabled = mask != 0 && start != end) { save(Schedule(mask, start, end, true)) }
    if (remove != null) TextButton(onClick = remove) { Text("Remove schedule") }
}
