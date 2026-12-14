package dev.airq

import airq.Kind
import airq.Occurrences
import airq.alertable
import airq.eligibleAge
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** System-bound, personal-profile only. No networking, contacts, call log or message parsing. */
class Alerts : NotificationListenerService() {
    private val app get() = application as AirQ
    private val seen = Occurrences<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var binding: Job? = null
    private var boundAt = Long.MAX_VALUE
    private var observing = false
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            boundAt = System.currentTimeMillis()
            app.engine.invalidate()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (getSystemService(UserManager::class.java)?.isManagedProfile != false) return
        app.engine.invalidate()
        app.listener.value = false
        boundAt = System.currentTimeMillis()
        binding?.cancel()
        binding = scope.launch {
            app.ready.first { it }
            app.config.map { c -> c.rules.map { it.pkg }.toSet() }.distinctUntilChanged().collect {
                app.listener.value = false
                boundAt = System.currentTimeMillis()
                val baseline = if (it.isEmpty()) emptyList() else runCatching { activeNotifications?.asSequence()
                    ?.filter { it.user == Process.myUserHandle() && selected(it.packageName) >= 0 }
                    ?.map { it.key }?.take(2049)?.toList() }.getOrNull() ?: return@collect
                seen.baseline(baseline)
                app.listener.value = baseline.size <= 2048
            }
        }
        if (!observing) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_USER_UNLOCKED)
            }
            registerReceiver(changes, filter, RECEIVER_NOT_EXPORTED)
            observing = true
        }
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        if (app.current.followDnd) app.engine.invalidate()
    }

    private fun selected(pkg: String): Int {
        if (pkg == packageName || pkg == AIRBRIDGE_PACKAGE || pkg == RELAY_PACKAGE) return -1
        return app.current.rules.indexOfFirst { it.pkg == pkg }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        if (!app.listener.value || sbn == null || sbn.user != Process.myUserHandle()) return
        val config = app.current
        val index = selected(sbn.packageName)
        val rule = config.rules.getOrNull(index) ?: return
        val n = sbn.notification
        val isCall = n.category == Notification.CATEGORY_CALL
        val incoming = isCall && runCatching {
            n.extras.getInt(Notification.EXTRA_CALL_TYPE, Notification.CallStyle.CALL_TYPE_UNKNOWN) ==
                Notification.CallStyle.CALL_TYPE_INCOMING
        }.getOrDefault(false)
        val ongoing = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0
        val key = sbn.key
        if ((isCall && !incoming) || (ongoing && !incoming)) {
            seen.end(key, sbn.postTime)
            return
        }
        val rank = Ranking()
        val ranked = rankingMap?.getRanking(key, rank) == true
        val now = System.currentTimeMillis()
        val sounded = if (ranked && n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0)
            rank.lastAudiblyAlertedMillis.takeIf { it in sbn.postTime..now } ?: 0L else 0L
        val token = seen.begin(key, sbn.postTime, incoming, sounded) ?: return
        val pattern = rule.pattern ?: return
        if (!config.enabled || !config.confirmed || !app.ready.value || app.storageFault.value) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || sbn.isGroup &&
            n.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY) return
        val age = eligibleAge(sbn.postTime, now, boundAt) ?: return
        if (!ranked) return
        val audible = rank.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            !rank.isAmbient && (!config.followDnd || rank.matchesInterruptionFilter()) &&
            (rank.channel?.let { it.sound != null || it.shouldVibrate() } == true)
        val kind = if (incoming) Kind.INCOMING_CALL else Kind.NEW_ALERT
        if (!alertable(kind, audible, rule.calls)) return
        app.engine.incoming(index, pattern, kind, age) {
            app.current === config && seen.active(key, token)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && sbn.user == Process.myUserHandle() && selected(sbn.packageName) >= 0)
            seen.end(sbn.key, sbn.postTime)
    }

    private fun stop() {
        binding?.cancel()
        binding = null
        boundAt = Long.MAX_VALUE
        app.listener.value = false
        seen.baseline(emptyList())
        app.engine.invalidate()
        if (observing) {
            unregisterReceiver(changes)
            observing = false
        }
    }
    override fun onListenerDisconnected() {
        stop()
        super.onListenerDisconnected()
    }
    override fun onDestroy() {
        stop()
        scope.cancel()
        super.onDestroy()
    }
}
