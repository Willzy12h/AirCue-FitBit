package dev.airq

import airq.Availability
import airq.Binding
import airq.ExistingLink
import airq.Lease
import airq.Link
import airq.Pattern
import airq.Receipt
import airq.runRhythm
import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattConnectionSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresPermission
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private const val CONNECT = Manifest.permission.BLUETOOTH_CONNECT
private const val LE = BluetoothDevice.TRANSPORT_LE
private val airName = Regex("\\bfitbit[\\s_-]+air\\b", RegexOption.IGNORE_CASE)

private fun pin(address: String): String =
    MessageDigest.getInstance("SHA-256").digest(address.uppercase().toByteArray())
        .joinToString("") { "%02x".format(it) }

enum class Presence(val label: String) {
    NONE("Choose your Air"), OLD("Android 17 needed"), ACCESS("Nearby access needed"),
    RADIO("Bluetooth is off"), VERIFY("Verify your Air"), AWAY("Out of range"),
    LOCKED("Link not encrypted"), READY("Air connected")
}

data class Checked(val state: Presence, val device: BluetoothDevice? = null) {
    fun asLink(selection: Selection?): Link {
        if (selection == null || state !in setOf(Presence.AWAY, Presence.READY)) return Link()
        val ready = state == Presence.READY
        // This flag describes our standard alert endpoint only. The private Health
        // channel is never opened or assumed idle.
        return Link(selection.binding, true, true, ready, ready,
            if (ready) Availability.STANDARD_SHARED else Availability.UNKNOWN)
    }
    override fun toString() = state.name
}

@RequiresApi(37)
@RequiresPermission(CONNECT)
private fun secure(d: BluetoothDevice): Boolean {
    if (d.bondState != BluetoothDevice.BOND_BONDED || d.getBondStatus(LE) == null || !d.isConnected(LE)) return false
    val crypto = d.getEncryptionStatus(LE) ?: return false
    return crypto.algorithm == BluetoothDevice.ENCRYPTION_ALGORITHM_AES && crypto.keySize == 16
}

/** The app watches for revocation, never for new trackers. A protected system
 * broadcast can only turn a selection off. It cannot start or authorise a write.
 */
fun AirQ.watchBondLoss() {
    if (Build.VERSION.SDK_INT < 37) return
    val filter = IntentFilter().apply {
        addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        addAction(BluetoothDevice.ACTION_KEY_MISSING)
    }
    registerReceiver(object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val saved = current.selection ?: return
            if (intent.action != BluetoothDevice.ACTION_KEY_MISSING &&
                (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED ||
                    intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1) != BluetoothDevice.BOND_NONE)) return
            val source = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            if (pin(source.address) != saved.digest) return
            edit { config ->
                if (config.selection != saved) config
                else if (config.output == Output.PHONE) config.copy(selection = null)
                else config.copy(selection = null, partner = Partner.NONE, confirmed = false, enabled = false)
            }
        }
    }, filter, CONNECT, null, Context.RECEIVER_EXPORTED)
}

/** Never enumerate the neighbourhood. Only Android's own previously bonded devices are candidates. */
fun Context.eligibleBands(): List<BluetoothDevice> {
    if (Build.VERSION.SDK_INT < 37 || checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
    return runCatching {
        getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            .filter { d -> airName.containsMatchIn(d.name.orEmpty()) && secure(d) }
    }.getOrDefault(emptyList())
}

/** Each operation must independently resolve the app's association and the current LE security state. */
fun Context.checkBand(selection: Selection?): Checked {
    if (Build.VERSION.SDK_INT < 37) return Checked(Presence.OLD)
    if (selection == null) return Checked(Presence.NONE)
    if (checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return Checked(Presence.ACCESS)
    return try {
        val association = getSystemService(CompanionDeviceManager::class.java)?.myAssociations
            ?.singleOrNull { it.id == selection.id && !it.isSelfManaged }
        val address = association?.deviceMacAddress?.toString()?.uppercase()
        if (address == null || pin(address) != selection.digest) return Checked(Presence.VERIFY)
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return Checked(Presence.RADIO)
        val d = adapter.getRemoteDevice(address)
        when {
            d.bondState != BluetoothDevice.BOND_BONDED || d.getBondStatus(LE) == null -> Checked(Presence.VERIFY)
            !d.isConnected(LE) -> Checked(Presence.AWAY)
            !secure(d) -> Checked(Presence.LOCKED)
            else -> Checked(Presence.READY, d)
        }
    } catch (_: SecurityException) { Checked(Presence.ACCESS) }
    catch (_: RuntimeException) { Checked(Presence.VERIFY) }
}

/** Invoked only from a deliberate, visible action after selecting one already secure device. */
fun Context.associateBand(
    device: BluetoothDevice,
    show: (IntentSender) -> Unit,
    complete: (Selection?) -> Unit
) {
    if (Build.VERSION.SDK_INT < 37 || checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        complete(null)
        return
    }
    try {
        val service = getSystemService(CompanionDeviceManager::class.java) ?: return complete(null)
        if (!secure(device) || eligibleBands().singleOrNull() != device) return complete(null)
        val address = device.address
        fun accept(info: AssociationInfo) {
            if (info.isSelfManaged || !address.equals(info.deviceMacAddress?.toString(), true)) return complete(null)
            val chosen = Selection(info.id, System.currentTimeMillis().coerceAtLeast(1), pin(address))
            complete(chosen.takeIf { checkBand(it).device == device })
        }
        service.myAssociations.singleOrNull { address.equals(it.deviceMacAddress?.toString(), true) }?.let {
            accept(it)
            return
        }
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .addDeviceFilter(BluetoothLeDeviceFilter.Builder()
                .setScanFilter(ScanFilter.Builder().setDeviceAddress(address).build()).build())
            .setSingleDevice(true)
            .build()
        service.associate(request, mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = show(intentSender)
            override fun onAssociationCreated(associationInfo: AssociationInfo) = accept(associationInfo)
            override fun onFailure(error: CharSequence?) = complete(null)
        })
    } catch (_: RuntimeException) { complete(null) }
}

// Bluetooth SIG Immediate Alert only. No vendor settings, pairing or private protocol.
private val immediateAlert = UUID.fromString("00001802-0000-1000-8000-00805f9b34fb")
private val alertLevel = UUID.fromString("00002a06-0000-1000-8000-00805f9b34fb")

enum class Capability { UNKNOWN, PRESENT, MISSING, TIMEOUT }

class DirectAlert(private val app: AirQ) : ExistingLink {
    @Volatile var capability = Capability.UNKNOWN
        private set
    fun reset() { capability = Capability.UNKNOWN }

    override fun acquire(owner: Binding): Lease? {
        val selection = app.current.selection?.takeIf { it.binding == owner } ?: return null
        if (Build.VERSION.SDK_INT < 37 || app.checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val device = app.checkBand(selection).device ?: return null
        if (app.current.sync.left() > 0 || app.recovery.blocked) return null
        val session = StandardSession(app, selection, device)
        var transfer = false
        try {
            capability = session.prepare()
            transfer = capability == Capability.PRESENT
            return session.takeIf { transfer }
        } finally {
            if (!transfer) session.close()
        }
    }
}

/** Single caller on the relay worker. Direct callbacks do no work beyond signalling it.
 * The API 37 opportunistic client cannot hold a physical link open on its own.
 */
@RequiresApi(37)
private class StandardSession(
    private val app: AirQ, private val selection: Selection, private val target: BluetoothDevice
) : BluetoothGattCallback(), Lease {
    private enum class Step { CONNECTED, SERVICES, SENT, FAILED }
    private val steps = LinkedBlockingQueue<Step>(8)
    @Volatile private var linkLost = false
    private val deadline = SystemClock.elapsedRealtime() + 5_000
    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    override val peer = selection.binding

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        val linked = gatt.device == target && status == BluetoothGatt.GATT_SUCCESS &&
            newState == BluetoothProfile.STATE_CONNECTED
        if (!linked) linkLost = true
        steps.offer(if (linked && !linkLost) Step.CONNECTED else Step.FAILED)
    }

    override fun onServiceChanged(gatt: BluetoothGatt) {
        linkLost = true
        steps.offer(Step.FAILED)
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        steps.offer(if (gatt.device == target && status == BluetoothGatt.GATT_SUCCESS) Step.SERVICES else Step.FAILED)
    }

    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        steps.offer(if (gatt.device == target && status == BluetoothGatt.GATT_SUCCESS &&
            characteristic.uuid == alertLevel && characteristic.service?.uuid == immediateAlert) Step.SENT else Step.FAILED)
    }

    private fun await(step: Step, limit: Long): Boolean {
        val ms = minOf(deadline - SystemClock.elapsedRealtime(), limit)
        return ms > 0 && steps.poll(ms, TimeUnit.MILLISECONDS) == step
    }

    private fun sameLink() = !linkLost && app.checkBand(selection).device == target && !linkLost

    @RequiresPermission(CONNECT)
    fun prepare(): Capability {
        val settings = BluetoothGattConnectionSettings.Builder().setTransport(LE)
            .setAutoConnectEnabled(false).setOpportunisticEnabled(true)
            .setAutomaticMtuEnabled(false).build()
        if (app.current.selection != selection || app.current.output != Output.DIRECT || !sameLink()) return Capability.TIMEOUT
        val client = target.connectGatt(settings, { it.run() }, this) ?: return Capability.TIMEOUT
        gatt = client
        if (!await(Step.CONNECTED, 950) || !sameLink() || app.current.sync.left() > 0 ||
            !client.discoverServices() || !await(Step.SERVICES, 1350) || !sameLink()) return Capability.TIMEOUT
        val service = client.services.singleOrNull { it.uuid == immediateAlert } ?: return Capability.MISSING
        val safe = service.characteristics.singleOrNull { it.uuid == alertLevel } ?: return Capability.MISSING
        if ((safe.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) == 0) return Capability.MISSING
        characteristic = safe
        return Capability.PRESENT
    }

    private fun level(start: Boolean): Boolean {
        if (app.checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        val client = gatt ?: return false
        val field = characteristic ?: return false
        if (!sameLink()) return false
        if (start && (deadline - SystemClock.elapsedRealtime() < 1100 || app.current.sync.left() > 0 ||
                app.current.selection != selection || app.current.output != Output.DIRECT)) return false
        val result = client.writeCharacteristic(field, byteArrayOf(if (start) 1 else 0),
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        return result == BluetoothStatusCodes.SUCCESS && await(Step.SENT, 400)
    }

    override fun signal(pattern: Pattern, authorised: () -> Boolean) =
        runRhythm(pattern, { authorised() && sameLink() }, ::level, Thread::sleep)

    override fun close() {
        val client = gatt ?: return
        gatt = null
        if (app.checkSelfPermission(CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Android may revoke access in flight. Try releasing only this registration.
            try { client.close() } catch (_: SecurityException) { error("Release unavailable") }
        } else client.close()
    }
}
