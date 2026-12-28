package app.calderilla.sync

import android.annotation.SuppressLint
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import app.calderilla.data.Peer
import app.calderilla.data.PeerDao
import app.calderilla.data.Preferences
import app.calderilla.data.StampDao
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface PeerStatus {
    data object Syncing : PeerStatus
    data object Synced : PeerStatus
    data object NotFound : PeerStatus
    data class Failed(val reason: String) : PeerStatus
}

/** Sincroniza con los móviles vinculados: por Wi-Fi o Bluetooth con la app abierta, y solo por Bluetooth de fondo. */
class SyncManager(
    context: Context,
    private val scope: CoroutineScope,
    private val peers: PeerDao,
    private val stamps: StampDao,
    private val prefs: Preferences,
    private val store: () -> SyncStore,
) {
    private val network = LocalNetwork(context, onChange = ::onNetworkChange)
    private val discovery = Discovery(context, onFound = ::onFound)
    private val bluetooth = BluetoothLink(context, onSeen = ::onSeen, onClient = ::acceptBluetooth)
    val bluetoothState = bluetooth.state
    private val power = context.getSystemService(PowerManager::class.java)

    @Volatile private var visible = false
    @Volatile private var background = false

    /** Móviles vinculados que aún no tienen todo lo anotado aquí. */
    private val _pending = MutableStateFlow<Set<String>>(emptySet())
    val pending = _pending.asStateFlow()

    private class Attempts(val failures: Int, val at: Long)
    private val attempts = ConcurrentHashMap<String, Attempts>()

    /** Si debe funcionar con la app cerrada. Antes de Android 12, buscar así exigiría ubicación permanente. */
    val backgroundWanted: Flow<Boolean> =
        combine(prefs.background, peers.observeAll(), bluetooth.state) { on, paired, state ->
            on && paired.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (state == BluetoothState.On || state == BluetoothState.Off)
        }.distinctUntilChanged()

    /** Móviles a los que la última vez no se llegó por la red local. */
    private val withoutWifi: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val clients = Semaphore(MAX_CLIENTS)

    private val _status = MutableStateFlow<Map<String, PeerStatus>>(emptyMap())
    val status = _status.asStateFlow()

    /** Nombre del móvil que acaba de vincularse leyendo nuestro código. */
    private val _paired = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val paired = _paired.asSharedFlow()

    @Volatile private var pendingKey: ByteArray? = null
    @Volatile private var server: ServerSocket? = null
    private var stopping: Job? = null
    private var changed: Job? = null

    private val me get() = Hello(prefs.deviceId, prefs.publicName, prefs.currency.value, server?.localPort ?: DEFAULT_PORT)

    @Synchronized
    fun start() {
        stopping?.cancel()
        stopping = null
        visible = true
        updateRadio()
        if (server != null) {
            syncAll()
            return
        }
        scope.launch(Dispatchers.IO) {
            val socket = openServer() ?: return@launch
            network.start()
            discovery.start(prefs.deviceId, socket.localPort)
            syncAll()
            acceptLoop(socket)
        }
    }

    /** Espera un poco antes de cerrar, para que lo último anotado llegue al otro móvil. */
    @Synchronized
    fun stopSoon() {
        stopping?.cancel()
        stopping = scope.launch(Dispatchers.IO) {
            delay(STOP_DELAY)
            shutDown()
        }
    }

    @Synchronized
    private fun shutDown() {
        visible = false
        updateRadio()
        discovery.stop()
        network.stop()
        server?.close()
        server = null
        pendingKey = null
    }

    fun setBackground(on: Boolean) {
        background = on
        updateRadio()
    }

    /** Recalcula qué falta por enviar y ajusta Bluetooth a ello. */
    fun updateRadio() {
        scope.launch(Dispatchers.IO) { applyRadio() }
    }

    private fun applyRadio() = synchronized(bluetooth) {
        val latest = latestOwn()
        _pending.value = peers.all().filter { latest > prefs.sentTo(it.id) }.map { it.id }.toSet()
        bluetooth.set(prefs.deviceId, Radio.of(visible, background, _pending.value.isNotEmpty(), power.isInteractive))
    }

    private fun latestOwn() = stamps.latestBy(prefs.deviceId)

    @Synchronized
    private fun openServer(): ServerSocket? {
        if (server != null) return null
        // Puerto fijo si está libre: permite reencontrarse aunque la red bloquee mDNS.
        val socket = try {
            ServerSocket(DEFAULT_PORT)
        } catch (_: IOException) {
            ServerSocket(0)
        }
        server = socket
        return socket
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            serveInBackground(client) {
                if (!with(LocalNetwork) { client.inetAddress.isLocal() }) return@serveInBackground
                client.soTimeout = LocalNetwork.READ_TIMEOUT
                serve(client.getInputStream(), client.getOutputStream(), client.inetAddress.hostAddress)
            }
        }
    }

    private fun acceptBluetooth(client: BluetoothSocket) = serveInBackground(client) {
        awake {
            client.withDeadline(BLUETOOTH_DEADLINE) {
                serve(client.inputStream, client.outputStream, host = null)
            }
        }
        // Cerrar justo tras escribir puede perder lo último enviado: se deja que cierre el otro.
        client.withDeadline(BLUETOOTH_LINGER) { client.inputStream.read() }
    }

    /** Con la pantalla apagada, evita que el móvil se duerma a mitad de un intercambio. */
    @OptIn(ExperimentalContracts::class)
    private inline fun <T> awake(block: () -> T): T {
        contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calderilla:sync")
        lock.acquire(BLUETOOTH_CONNECT + BLUETOOTH_DEADLINE)
        try {
            return block()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private fun serveInBackground(client: Closeable, talk: () -> Unit) {
        if (!clients.tryAcquire()) {
            client.close()
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                client.use { talk() }
            } catch (e: IOException) {
                Log.i(TAG, "Conexión entrante cerrada: ${e.message}")
            } finally {
                clients.release()
            }
        }
    }

    private fun serve(input: InputStream, output: OutputStream, host: String?) {
        var peerId: String? = null
        val sentUpTo = latestOwn()
        try {
            val result = Protocol.runServer(
                input = input,
                output = output,
                me = me,
                keyFor = { id, pairing ->
                    if (pairing) pendingKey else peers.find(id)?.let { Base64.getDecoder().decode(it.key) }
                },
                onVerified = { peer, pairing ->
                    peerId = peer.id
                    if (pairing) {
                        val key = pendingKey ?: throw SyncException.NotPaired()
                        pendingKey = null // Cada código vale para un solo móvil.
                        remember(peer, key, host, peer.port)
                        _paired.tryEmit(peer.name)
                    }
                    setStatus(peer.id, PeerStatus.Syncing)
                },
                store = store(),
            )
            finished(result, host, sentUpTo)
        } catch (e: IOException) {
            Log.i(TAG, "Conexión entrante sin completar: ${e.message}")
            peerId?.let { setStatus(it, PeerStatus.Failed(describe(e))) }
        }
    }

    /** Los canales Bluetooth no tienen tiempo de espera propio: pasado el plazo se cierran. */
    private inline fun <T> BluetoothSocket.withDeadline(millis: Long, block: () -> T): T {
        val timer = scope.launch(Dispatchers.IO) {
            delay(millis)
            runCatching { close() }
        }
        try {
            return block()
        } finally {
            timer.cancel()
        }
    }

    /** Agrupa cambios seguidos en una sola sincronización. */
    fun onLocalChange() {
        changed?.cancel()
        changed = scope.launch {
            delay(CHANGE_DELAY)
            attempts.clear()
            updateRadio()
            syncAll()
        }
    }

    /** Marca todo como pendiente. Sirve también para el nombre, que viaja en el saludo aunque no haya gastos nuevos. */
    fun resendAll() {
        scope.launch(Dispatchers.IO) {
            peers.all().forEach { prefs.forget(it.id) }
            onLocalChange()
        }
    }

    /** Tras conceder permisos o encender Bluetooth. */
    fun refreshBluetooth() = bluetooth.refresh()

    private fun onNetworkChange() {
        withoutWifi.clear()
        val port = server?.localPort ?: return
        discovery.start(prefs.deviceId, port)
        syncAll()
    }

    private fun onFound(id: String, host: String, port: Int) {
        scope.launch(Dispatchers.IO) {
            if (peers.find(id) == null) return@launch
            peers.setAddress(id, host, port)
            withoutWifi -= id
            sync(id)
        }
    }

    fun syncAll(except: String? = null) {
        scope.launch(Dispatchers.IO) {
            peers.all().filter { it.id != except }.forEach { launch { sync(it.id) } }
        }
    }

    /** Al aparecer un móvil se sincroniza; si sigue cerca con algo pendiente, se reintenta cada vez más despacio. */
    private fun onSeen(tag: String, isNew: Boolean) {
        val last = attempts[tag]
        val now = SystemClock.elapsedRealtime()
        if (last != null && now - last.at < (if (isNew) MIN_RETRY else retryDelayMillis(last.failures))) return
        if (!isNew && _pending.value.none { BluetoothLink.tagOf(it) == tag }) return
        attempts[tag] = Attempts((last?.failures ?: -1) + 1, now)
        scope.launch(Dispatchers.IO) {
            peers.all().find { BluetoothLink.tagOf(it.id) == tag }?.let { sync(it.id) }
        }
    }

    private suspend fun sync(id: String) = locks.getOrPut(id, ::Mutex).withLock {
        val peer = peers.find(id) ?: return@withLock
        val key = Base64.getDecoder().decode(peer.key)
        setStatus(id, PeerStatus.Syncing)
        val sentUpTo = latestOwn()
        var failure: IOException? = null
        // La Wi-Fi es más rápida, salvo que ya haya fallado (por ejemplo, porque una VPN la bloquea).
        val routes = listOf(::overWifi, ::overBluetooth)
            .let { if (id in withoutWifi && bluetooth.isNearby(id)) it.reversed() else it }
        for (route in routes) {
            try {
                val (result, host) = route(peer, key) ?: continue
                finished(result, host, sentUpTo)
                return@withLock
            } catch (e: IOException) {
                failure = e
            }
        }
        setStatus(id, failure?.let { PeerStatus.Failed(describe(it)) } ?: PeerStatus.NotFound)
    }

    /** Resultado y dirección usada, o null si no se llega al otro móvil por esta vía. */
    private suspend fun overWifi(peer: Peer, key: ByteArray): Pair<SyncResult, String?>? {
        // Con la app cerrada solo se usa Bluetooth: Android corta la red a menudo.
        if (server == null) return null
        val host = peer.host ?: return null
        val socket = try {
            network.connect(host, peer.port)
        } catch (_: IOException) {
            withoutWifi += peer.id
            return null
        }
        return socket.use { talk(it.getInputStream(), it.getOutputStream(), peer.id, key, pairing = false) } to host
    }

    private suspend fun overBluetooth(peer: Peer, key: ByteArray): Pair<SyncResult, String?>? =
        talkOverBluetooth(peer.id, key, pairing = false, waitMillis = 0)?.let { it to null }

    @SuppressLint("MissingPermission") // find() solo devuelve un canal si hay permiso.
    private suspend fun talkOverBluetooth(peerId: String, key: ByteArray, pairing: Boolean, waitMillis: Long): SyncResult? {
        val socket = bluetooth.find(peerId, waitMillis) ?: return null
        return socket.use { awake {
            try {
                socket.withDeadline(BLUETOOTH_CONNECT) { socket.connect() }
            } catch (e: IOException) {
                Log.i(TAG, "Bluetooth no conecta: ${e.message}")
                return null
            }
            socket.withDeadline(BLUETOOTH_DEADLINE) {
                talk(socket.inputStream, socket.outputStream, peerId, key, pairing)
            }
        } }
    }

    private fun talk(input: InputStream, output: OutputStream, peerId: String, key: ByteArray, pairing: Boolean) =
        Protocol.runClient(input, output, me, peerId, key, pairing, store())

    /** @param sentUpTo última edición propia antes de empezar: lo anotado durante el intercambio sigue pendiente. */
    private fun finished(result: SyncResult, host: String?, sentUpTo: Long) {
        val peer = result.peer
        prefs.setSentTo(peer.id, sentUpTo)
        attempts -= BluetoothLink.tagOf(peer.id)
        updateRadio()
        peers.markSynced(peer.id, peer.name, host, peer.port, System.currentTimeMillis())
        setStatus(peer.id, PeerStatus.Synced)
        if (result.received > 0) syncAll(except = peer.id)
    }

    /** Genera un código nuevo; el anterior deja de valer. Null si no hay ni Bluetooth ni red local. */
    suspend fun createPairingCode(): PairingCode? = withContext(Dispatchers.IO) {
        val port = server?.localPort ?: return@withContext null
        val hosts = LocalNetwork.ownAddresses()
        if (hosts.isEmpty() && bluetooth.state.value != BluetoothState.On) return@withContext null
        val key = Protocol.newKey().also { pendingKey = it }
        PairingCode(prefs.deviceId, prefs.publicName, key, hosts, port)
    }

    fun cancelPairing() {
        pendingKey = null
    }

    /** Se conecta al móvil que muestra el código. Devuelve su nombre. */
    suspend fun pairWith(code: PairingCode): Result<String> = withContext(Dispatchers.IO) {
        if (code.id == prefs.deviceId) {
            return@withContext Result.failure(IOException("Ese es el código de este mismo móvil. Escanéalo con el otro."))
        }
        // El código trae todas las direcciones del otro móvil. En alguna puede responder otro aparato
        // (o este mismo), así que solo se da por buena la que complete el intercambio.
        val sentUpTo = latestOwn()
        var failure: IOException? = null
        for (host in code.hosts - LocalNetwork.ownAddresses().toSet()) {
            val socket = try {
                network.connect(host, code.port)
            } catch (_: IOException) {
                continue
            }
            try {
                val result = socket.use { talk(it.getInputStream(), it.getOutputStream(), code.id, code.key, pairing = true) }
                remember(result.peer, code.key, host, code.port)
                finished(result, host, sentUpTo)
                return@withContext Result.success(result.peer.name)
            } catch (e: IOException) {
                failure = e
            }
        }
        try {
            val result = talkOverBluetooth(code.id, code.key, pairing = true, waitMillis = BLUETOOTH_SEARCH)
            if (result != null) {
                remember(result.peer, code.key, host = null, result.peer.port)
                finished(result, host = null, sentUpTo)
                return@withContext Result.success(result.peer.name)
            }
        } catch (e: IOException) {
            failure = e
        }
        val reason = when (failure) {
            null -> "No se encuentra a ${code.name}. Acerca los móviles, activa Bluetooth en los dos y deja el código en pantalla."
            is SyncException.NotPaired -> "Ese código ya no vale. Genera otro en ${code.name}."
            else -> describe(failure)
        }
        Result.failure(IOException(reason, failure))
    }

    suspend fun unpair(id: String) = withContext(Dispatchers.IO) {
        peers.remove(id)
        prefs.forget(id)
        applyRadio()
        _status.update { it - id }
    }

    private fun remember(peer: Hello, key: ByteArray, host: String?, port: Int) =
        peers.put(Peer(peer.id, peer.name, Base64.getEncoder().encodeToString(key), host, port, lastSync = null))

    private fun setStatus(id: String, status: PeerStatus) = _status.update { it + (id to status) }

    private fun describe(e: IOException): String =
        if (e is SyncException) e.message.orEmpty() else "Se cortó la conexión. Inténtalo de nuevo."

    private companion object {
        const val TAG = "SyncManager"
        const val DEFAULT_PORT = 47653
        const val MAX_CLIENTS = 4
        const val BLUETOOTH_SEARCH = 15_000L
        const val BLUETOOTH_CONNECT = 12_000L
        const val BLUETOOTH_DEADLINE = 90_000L
        const val BLUETOOTH_LINGER = 3_000L
        const val STOP_DELAY = 10_000L
        const val CHANGE_DELAY = 800L
        const val MIN_RETRY = 5_000L
    }
}
