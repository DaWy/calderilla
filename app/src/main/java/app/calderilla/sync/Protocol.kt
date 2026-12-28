package app.calderilla.sync

import app.calderilla.data.Budget
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.Recurring
import app.calderilla.data.Syncable
import app.calderilla.data.Version
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Lo que el protocolo necesita del almacén de datos. */
interface SyncStore {
    fun snapshot(): List<Syncable>

    /** Aplica las filas más nuevas que las propias y devuelve cuántas cambiaron. */
    fun merge(incoming: List<Syncable>): Int
}

/** Tipos de fila que entiende esta versión: 2 añade presupuestos y gastos fijos. */
const val SCHEMA = 2

data class Hello(val id: String, val name: String, val currency: String, val port: Int, val schema: Int = SCHEMA)

data class SyncResult(val peer: Hello, val received: Int, val sent: Int)

sealed class SyncException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class NotPaired : SyncException("El otro móvil no reconoce este vínculo. Vuelve a vincularlos.")
    class Untrusted(cause: Throwable? = null) : SyncException("No se pudo verificar el otro móvil.", cause)
    class CurrencyMismatch(mine: String, theirs: String) :
        SyncException("Este móvil usa $mine y el otro $theirs. Elige la misma moneda en los dos.")
    class Malformed(cause: Throwable? = null) :
        SyncException("Respuesta no válida. Comprueba que los dos móviles tienen la misma versión.", cause)
}

/**
 * Sincronización directa entre dos móviles por un socket TCP.
 *
 * Tras un saludo en claro (identificador y números aleatorios), todo viaja cifrado con AES-256-GCM
 * con claves derivadas del secreto del QR. Quien no lo tenga no puede leer ni escribir nada.
 *
 * Cada lado envía las versiones que tiene, y el otro responde solo con las filas que faltan. No se
 * guarda estado entre sesiones, así que una sincronización cortada se completa en la siguiente.
 */
object Protocol {
    private val MAGIC = byteArrayOf('C'.code.toByte(), 'L'.code.toByte(), 'D'.code.toByte(), 1)
    private const val NONCE_SIZE = 16
    private const val STATUS_OK = 0
    private val random = SecureRandom()

    fun newKey(): ByteArray = randomBytes(32)

    fun runClient(
        input: InputStream,
        output: OutputStream,
        me: Hello,
        peerId: String,
        key: ByteArray,
        pairing: Boolean,
        store: SyncStore,
    ): SyncResult = guarded {
        val dataIn = DataInputStream(input.buffered())
        val dataOut = DataOutputStream(output.buffered())
        val clientNonce = randomBytes(NONCE_SIZE)
        dataOut.write(MAGIC)
        dataOut.writeBoolean(pairing)
        dataOut.writeUTF(me.id)
        dataOut.write(clientNonce)
        dataOut.flush()

        if (dataIn.readUnsignedByte() != STATUS_OK) throw SyncException.NotPaired()
        val serverNonce = dataIn.readExactly(NONCE_SIZE)
        val keys = SessionKeys.derive(key, clientNonce, serverNonce, me.id, peerId)
        val channel = SecureChannel(dataIn, dataOut, send = keys.clientToServer, receive = keys.serverToClient)

        val mine = store.snapshot()
        channel.send(JSONObject().put("hello", me.toJson()).put("versions", versionsOf(mine)))

        val answer = channel.receive()
        val peer = answer.getJSONObject("hello").toHello()
        if (peer.id != peerId) throw SyncException.Untrusted()
        if (peer.currency != me.currency) throw SyncException.CurrencyMismatch(me.currency, peer.currency)

        val missing = missingFrom(mine, answer.getJSONObject("versions"), peer)
        val received = store.merge(answer.getJSONArray("rows").toRows())
        channel.send(JSONObject().put("rows", missing.toJson()))
        channel.receive() // El otro lado confirma que ya lo ha guardado.
        SyncResult(peer, received, missing.size)
    }

    /**
     * @param keyFor clave para ese identificador, o null si no se le conoce. El segundo parámetro
     * indica si pide vincularse por primera vez.
     * @param onVerified se llama cuando el otro ha demostrado tener la clave, antes de tocar datos.
     */
    fun runServer(
        input: InputStream,
        output: OutputStream,
        me: Hello,
        keyFor: (id: String, pairing: Boolean) -> ByteArray?,
        onVerified: (peer: Hello, pairing: Boolean) -> Unit,
        store: SyncStore,
    ): SyncResult = guarded {
        val dataIn = DataInputStream(input.buffered())
        val dataOut = DataOutputStream(output.buffered())
        if (!dataIn.readExactly(MAGIC.size).contentEquals(MAGIC)) throw SyncException.Malformed()
        val pairing = dataIn.readBoolean()
        val clientId = dataIn.readUTF()
        val clientNonce = dataIn.readExactly(NONCE_SIZE)
        val key = keyFor(clientId, pairing)
        if (key == null) {
            dataOut.writeByte(1)
            dataOut.flush()
            throw SyncException.NotPaired()
        }
        val serverNonce = randomBytes(NONCE_SIZE)
        dataOut.writeByte(STATUS_OK)
        dataOut.write(serverNonce)
        dataOut.flush()
        val keys = SessionKeys.derive(key, clientNonce, serverNonce, clientId, me.id)
        val channel = SecureChannel(dataIn, dataOut, send = keys.serverToClient, receive = keys.clientToServer)

        val request = channel.receive()
        val peer = request.getJSONObject("hello").toHello()
        if (peer.id != clientId) throw SyncException.Untrusted()

        val mine = store.snapshot()
        val sameCurrency = peer.currency == me.currency
        val missing = if (sameCurrency) missingFrom(mine, request.getJSONObject("versions"), peer) else emptyList()
        channel.send(
            JSONObject().put("hello", me.toJson()).put("versions", versionsOf(mine)).put("rows", missing.toJson()),
        )
        if (!sameCurrency) throw SyncException.CurrencyMismatch(me.currency, peer.currency)
        onVerified(peer, pairing)

        val received = store.merge(channel.receive().getJSONArray("rows").toRows())
        channel.send(JSONObject().put("ok", true))
        SyncResult(peer, received, missing.size)
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: GeneralSecurityException) {
        throw SyncException.Untrusted(e)
    } catch (e: JSONException) {
        throw SyncException.Malformed(e)
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    private fun missingFrom(mine: List<Syncable>, theirs: JSONObject, peer: Hello): List<Syncable> = mine.filter { row ->
        // La 1.3 y anteriores cortan la sincronización si reciben un tipo que no conocen.
        if (peer.schema < 2 && row !is Expense && row !is Category) return@filter false
        val known = theirs.optJSONArray(row.syncKey)
        known == null || row.version > Version(known.getLong(0), known.getString(1))
    }

    private fun versionsOf(rows: List<Syncable>) = JSONObject().apply {
        rows.forEach { put(it.syncKey, JSONArray().put(it.stamp).put(it.editor)) }
    }
}

private fun DataInputStream.readExactly(size: Int) = ByteArray(size).also(::readFully)

private class SessionKeys(val clientToServer: ByteArray, val serverToClient: ByteArray) {
    companion object {
        fun derive(secret: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray, clientId: String, serverId: String): SessionKeys {
            fun key(label: String) = Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(secret, algorithm))
                listOf(label, clientId, serverId).forEach { text ->
                    val bytes = text.toByteArray()
                    update(ByteBuffer.allocate(4).putInt(bytes.size).array())
                    update(bytes)
                }
                update(clientNonce)
                update(serverNonce)
                doFinal()
            }
            return SessionKeys(key("cliente"), key("servidor"))
        }
    }
}

/** Mensajes JSON comprimidos y cifrados. El contador usado como IV impide repetirlos o reordenarlos. */
private class SecureChannel(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    send: ByteArray,
    receive: ByteArray,
) {
    private val sendKey = SecretKeySpec(send, "AES")
    private val receiveKey = SecretKeySpec(receive, "AES")
    private var sent = 0L
    private var received = 0L

    fun send(message: JSONObject) {
        val zipped = ByteArrayOutputStream()
        GZIPOutputStream(zipped).use { it.write(message.toString().toByteArray()) }
        val encrypted = cipher(Cipher.ENCRYPT_MODE, sendKey, sent++).doFinal(zipped.toByteArray())
        output.writeInt(encrypted.size)
        output.write(encrypted)
        output.flush()
    }

    fun receive(): JSONObject {
        val size = input.readInt()
        if (size !in 1..MAX_MESSAGE) throw SyncException.Malformed()
        // Se lee por partes: el tamaño aún no está autenticado y no debe reservar memoria por sí solo.
        val encrypted = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (encrypted.size() < size) {
            val count = input.read(buffer, 0, minOf(buffer.size, size - encrypted.size()))
            if (count < 0) throw EOFException()
            encrypted.write(buffer, 0, count)
        }
        val zipped = cipher(Cipher.DECRYPT_MODE, receiveKey, received++).doFinal(encrypted.toByteArray())
        return JSONObject(GZIPInputStream(ByteArrayInputStream(zipped)).use { String(it.readBytes()) })
    }

    private fun cipher(mode: Int, key: SecretKeySpec, counter: Long): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(counter).array()))
        }

    private companion object {
        const val MAX_MESSAGE = 32 * 1024 * 1024
    }
}

private val Syncable.syncKey: String
    get() = when (this) {
        is Expense -> "e:$id"
        is Category -> "c:$id"
        is Budget -> "b:$id"
        is Recurring -> "r:$id"
    }

private fun Hello.toJson() =
    JSONObject().put("id", id).put("name", name).put("currency", currency).put("port", port).put("schema", schema)

private fun JSONObject.toHello() =
    Hello(getString("id"), getString("name").take(60), getString("currency"), getInt("port"), optInt("schema", 1))

internal fun List<Syncable>.toJson() = JSONArray().also { array ->
    forEach { row ->
        val json = JSONObject()
            .put("id", row.id).put("deleted", row.deleted).put("stamp", row.stamp).put("editor", row.editor)
        when (row) {
            is Expense -> json.put("type", "expense").put("amount", row.amount).put("category", row.categoryId)
                .put("note", row.note).put("day", row.day).put("createdAt", row.createdAt).put("createdBy", row.createdBy)
                .put("archived", row.archived)
            is Category -> json.put("type", "category").put("name", row.name).put("emoji", row.emoji)
                .put("color", row.color).put("position", row.position)
            is Budget -> json.put("type", "budget").put("amount", row.amount)
            is Recurring -> json.put("type", "recurring").put("amount", row.amount).put("category", row.categoryId)
                .put("note", row.note).put("start", row.start).put("everyMonths", row.everyMonths)
                .put("createdBy", row.createdBy)
        }
        array.put(json)
    }
}

/** Los tipos desconocidos, de versiones futuras, se pasan por alto. */
internal fun JSONArray.toRows(): List<Syncable> = (0 until length()).mapNotNull { index ->
    with(getJSONObject(index)) {
        when (getString("type")) {
            "expense" -> Expense(
                id = getString("id"), amount = getLong("amount"), categoryId = getString("category"),
                note = getString("note"), day = getLong("day"), createdAt = getLong("createdAt"),
                createdBy = getString("createdBy"), deleted = getBoolean("deleted"),
                stamp = getLong("stamp"), editor = getString("editor"),
                archived = optBoolean("archived"), // Las versiones anteriores a la 1.3 no lo envían.
            )
            "category" -> Category(
                id = getString("id"), name = getString("name"), emoji = getString("emoji"),
                color = getInt("color"), position = getInt("position"), deleted = getBoolean("deleted"),
                stamp = getLong("stamp"), editor = getString("editor"),
            )
            "budget" -> Budget(
                id = getString("id"), amount = getLong("amount"), deleted = getBoolean("deleted"),
                stamp = getLong("stamp"), editor = getString("editor"),
            )
            "recurring" -> Recurring(
                id = getString("id"), amount = getLong("amount"), categoryId = getString("category"),
                note = getString("note"), start = getLong("start"), everyMonths = getInt("everyMonths"),
                createdBy = getString("createdBy"), deleted = getBoolean("deleted"),
                stamp = getLong("stamp"), editor = getString("editor"),
            )
            else -> null
        }
    }
}
