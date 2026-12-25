package app.calderilla.sync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

enum class BluetoothState { Unsupported, NeedsPermission, Off, On }

/**
 * Encuentra y conecta móviles cercanos por Bluetooth de bajo consumo, sin emparejarlos en Android.
 *
 * Cada móvil anuncia una huella de su identificador y el canal L2CAP donde escucha. El canal en sí
 * no se protege aquí: de verificar al otro y de cifrar se encarga [Protocol], igual que por Wi-Fi.
 */
@SuppressLint("MissingPermission") // Solo se usa con state == On, que exige los permisos.
class BluetoothLink(
    private val context: Context,
    private val onAppeared: (tag: String) -> Unit,
    private val onClient: (BluetoothSocket) -> Unit,
) {
    private class Nearby(val device: BluetoothDevice, val channel: Int, val seenAt: Long)

    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val nearby = MutableStateFlow<Map<String, Nearby>>(emptyMap())
    private val _state = MutableStateFlow(currentState())
    val state = _state.asStateFlow()

    private var ownId: String? = null
    private var server: BluetoothServerSocket? = null
    private var advertising: AdvertiseCallback? = null
    private var scanning: ScanCallback? = null

    private val switched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    @Synchronized
    fun start(deviceId: String) {
        if (ownId == null) {
            ContextCompat.registerReceiver(
                context, switched, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
            )
        }
        ownId = deviceId
        refresh()
    }

    @Synchronized
    fun stop() {
        if (ownId != null) context.unregisterReceiver(switched)
        ownId = null
        close()
    }

    /** Vuelve a mirar permisos y encendido, y abre o cierra según corresponda. */
    @Synchronized
    fun refresh() {
        _state.value = currentState()
        val id = ownId
        if (_state.value != BluetoothState.On || id == null) {
            close()
        } else if (server == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                open(id)
            } catch (e: IOException) {
                Log.w(TAG, "No se pudo abrir Bluetooth", e)
                close()
            }
        }
    }

    private fun currentState(): BluetoothState = when {
        adapter == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) -> BluetoothState.Unsupported
        permissions.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED } ->
            BluetoothState.NeedsPermission
        !adapter.isEnabled -> BluetoothState.Off
        else -> BluetoothState.On
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun open(deviceId: String) {
        val adapter = adapter ?: return
        val socket = adapter.listenUsingInsecureL2capChannel()
        server = socket
        thread(name = "bluetooth", isDaemon = true) {
            while (true) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                onClient(client)
            }
        }

        // Con anuncio y respuesta de 31 bytes, el identificador entero no cabe: va una huella.
        val announcement = ByteBuffer.allocate(TAG_SIZE + 2).put(tagBytes(deviceId)).putShort(socket.psm.toShort()).array()
        advertising = Advertiser().also {
            adapter.bluetoothLeAdvertiser?.startAdvertising(
                AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                    .setConnectable(true)
                    .build(),
                AdvertiseData.Builder().addServiceUuid(SERVICE).build(),
                AdvertiseData.Builder().addServiceData(SERVICE, announcement).build(),
                it,
            )
        }
        scanning = Scanner().also {
            adapter.bluetoothLeScanner?.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(SERVICE).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                it,
            )
        }
    }

    private fun close() {
        // Si Bluetooth se ha apagado o se ha retirado el permiso, Android ya lo ha detenido por su cuenta.
        advertising?.let { runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) } }
        scanning?.let { runCatching { adapter?.bluetoothLeScanner?.stopScan(it) } }
        runCatching { server?.close() }
        advertising = null
        scanning = null
        server = null
        nearby.value = emptyMap()
    }

    fun isNearby(deviceId: String): Boolean = nearby.value[tagOf(deviceId)]?.isFresh() == true

    /** Espera hasta [waitMillis] a que el móvil aparezca. Devuelve un canal aún sin conectar, o null. */
    suspend fun find(deviceId: String, waitMillis: Long): BluetoothSocket? {
        if (_state.value != BluetoothState.On || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val tag = tagOf(deviceId)
        val found = withTimeoutOrNull(waitMillis) { nearby.first { it[tag]?.isFresh() == true }[tag] } ?: return null
        return try {
            found.device.createInsecureL2capChannel(found.channel)
        } catch (e: IOException) {
            Log.i(TAG, "No se pudo crear el canal: ${e.message}")
            null
        }
    }

    private fun Nearby.isFresh() = SystemClock.elapsedRealtime() - seenAt < FRESH_FOR

    private inner class Scanner : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val data = result.scanRecord?.getServiceData(SERVICE)?.takeIf { it.size == TAG_SIZE + 2 } ?: return
            val tag = data.copyOf(TAG_SIZE).toHex()
            val channel = ByteBuffer.wrap(data, TAG_SIZE, 2).short.toInt() and 0xFFFF
            val before = nearby.value[tag]
            nearby.update { it + (tag to Nearby(result.device, channel, SystemClock.elapsedRealtime())) }
            // Cada vez que se abre la app cambia el canal o la dirección: es una aparición nueva.
            if (before == null || !before.isFresh() || before.channel != channel || before.device != result.device) onAppeared(tag)
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "No se pudo buscar por Bluetooth: $errorCode")
        }
    }

    private class Advertiser : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            Log.w(TAG, "No se pudo anunciar por Bluetooth: $errorCode")
        }
    }

    companion object {
        private const val TAG = "BluetoothLink"
        private const val TAG_SIZE = 8
        private const val FRESH_FOR = 20_000L
        private val SERVICE = ParcelUuid(UUID.fromString("c41de711-1a5e-4b0d-9a57-05ca1de12111"))

        /** Android 12 separó Bluetooth de la ubicación; antes, buscar aparatos cercanos la exigía. */
        val permissions: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        fun tagOf(deviceId: String): String = tagBytes(deviceId).toHex()

        private fun tagBytes(deviceId: String) =
            MessageDigest.getInstance("SHA-256").digest(deviceId.toByteArray()).copyOf(TAG_SIZE)

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    }
}
