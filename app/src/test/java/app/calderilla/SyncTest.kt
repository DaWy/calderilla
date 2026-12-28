package app.calderilla

import app.calderilla.data.Budget
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.Recurring
import app.calderilla.data.Syncable
import app.calderilla.sync.Hello
import app.calderilla.sync.PairingCode
import app.calderilla.sync.Protocol
import app.calderilla.sync.SCHEMA
import app.calderilla.sync.SyncException
import app.calderilla.sync.SyncResult
import app.calderilla.sync.SyncStore
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ejecuta el protocolo real por sockets TCP entre dos almacenes en memoria. */
class SyncTest {
    private class Phone(val id: String, val currency: String = "EUR", val schema: Int = SCHEMA) : SyncStore {
        val rows = linkedMapOf<String, Syncable>()
        val hello get() = Hello(id, "Móvil $id", currency, 1, schema)

        fun put(vararg items: Syncable) = items.forEach { rows[it.id] = it }
        override fun snapshot() = rows.values.toList()
        override fun merge(incoming: List<Syncable>) = incoming.count { item ->
            val current = rows[item.id]
            (current == null || item.version > current.version).also { if (it) rows[item.id] = item }
        }
    }

    private val pool = Executors.newCachedThreadPool()
    private val key = Protocol.newKey()

    @After fun close() { pool.shutdownNow() }

    private fun expense(id: String, stamp: Long, editor: String, note: String = "", deleted: Boolean = false) =
        Expense(id, 100, "cafe", note, 20_000, stamp, editor, deleted, stamp, editor)

    private fun sync(
        client: Phone,
        server: Phone,
        clientKey: ByteArray = key,
        serverKey: ByteArray? = key,
        verified: () -> Unit = {},
    ): SyncResult = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { listener ->
        val served = pool.submit(Callable {
            listener.accept().use {
                it.soTimeout = 5_000
                Protocol.runServer(it.getInputStream(), it.getOutputStream(), server.hello,
                    { _, _ -> serverKey }, { _, _ -> verified() }, server)
            }
        })
        val result = Socket(listener.inetAddress, listener.localPort).use {
            it.soTimeout = 5_000
            Protocol.runClient(it.getInputStream(), it.getOutputStream(), client.hello, server.id, clientKey, false, client)
        }
        try {
            served.get(5, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
        result
    }

    @Test fun `cada movil recibe lo que le falta`() {
        val a = Phone("a").apply { put(expense("1", 10, "a", "café ☕ ñ"), Category("x", "Perro", "🐶", 1, 9, stamp = 5, editor = "a")) }
        val b = Phone("b").apply { put(expense("2", 11, "b")) }
        val result = sync(a, b)
        assertEquals(1, result.received)
        assertEquals(2, result.sent)
        assertEquals(a.rows.toSortedMap(), b.rows.toSortedMap())
        assertEquals(3, a.rows.size)
    }

    @Test fun `una segunda sincronizacion no envia nada`() {
        val a = Phone("a").apply { put(expense("1", 10, "a")) }
        val b = Phone("b")
        sync(a, b)
        val again = sync(b, a)
        assertEquals(0, again.received + again.sent)
    }

    @Test fun `gana la edicion mas reciente en ambos sentidos`() {
        val a = Phone("a").apply { put(expense("1", 20, "a", "nueva"), expense("2", 5, "a", "vieja")) }
        val b = Phone("b").apply { put(expense("1", 10, "b", "vieja"), expense("2", 9, "b", "nueva")) }
        sync(a, b)
        listOf(a, b).forEach { phone ->
            assertTrue(phone.rows.values.all { (it as Expense).note == "nueva" })
        }
    }

    @Test fun `empate exacto converge al mismo valor`() {
        val a = Phone("a").apply { put(expense("1", 10, "a", "de a")) }
        val b = Phone("b").apply { put(expense("1", 10, "b", "de b")) }
        sync(a, b)
        assertEquals(a.rows, b.rows)
        assertEquals("de b", (a.rows["1"] as Expense).note)
    }

    @Test fun `un borrado se propaga y no resucita`() {
        val a = Phone("a").apply { put(expense("1", 20, "a", deleted = true)) }
        val b = Phone("b").apply { put(expense("1", 10, "b")) }
        sync(b, a)
        assertTrue(b.rows.getValue("1").deleted)
        sync(a, b)
        assertTrue(a.rows.getValue("1").deleted)
    }

    @Test fun `archivar se propaga sin borrar`() {
        val a = Phone("a").apply { put(expense("1", 20, "a").copy(archived = true)) }
        val b = Phone("b").apply { put(expense("1", 10, "b")) }
        sync(a, b)
        val received = b.rows.getValue("1") as Expense
        assertTrue(received.archived)
        assertFalse(received.deleted)
    }

    @Test fun `presupuestos y gastos fijos viajan entre versiones nuevas`() {
        val a = Phone("a").apply {
            put(Budget("cafe", 5_000, stamp = 3, editor = "a"), Recurring("r", 900, "casa", "Luz", 20_000, 2, "a", stamp = 4, editor = "a"))
        }
        val b = Phone("b")
        sync(a, b)
        assertEquals(a.rows.toSortedMap(), b.rows.toSortedMap())
    }

    @Test fun `una version antigua solo recibe lo que entiende`() {
        fun phone() = Phone("a").apply { put(expense("1", 10, "a"), Budget("cafe", 5_000, stamp = 3, editor = "a")) }
        val asServer = Phone("b", schema = 1).also { sync(phone(), it) }
        val asClient = Phone("b", schema = 1).also { sync(it, phone()) }
        listOf(asServer, asClient).forEach { assertEquals(setOf("1"), it.rows.keys) }
    }

    @Test fun `clave distinta no intercambia nada`() {
        val a = Phone("a").apply { put(expense("1", 10, "a")) }
        val b = Phone("b").apply { put(expense("2", 10, "b")) }
        var verified = false
        assertThrows(Exception::class.java) { sync(a, b, clientKey = Protocol.newKey(), verified = { verified = true }) }
        assertFalse(verified)
        assertEquals(setOf("1"), a.rows.keys)
        assertEquals(setOf("2"), b.rows.keys)
    }

    @Test fun `movil desconocido es rechazado`() {
        assertThrows(SyncException.NotPaired::class.java) { sync(Phone("a"), Phone("b"), serverKey = null) }
    }

    @Test fun `monedas distintas no se mezclan`() {
        val a = Phone("a", "EUR").apply { put(expense("1", 10, "a")) }
        val b = Phone("b", "USD").apply { put(expense("2", 10, "b")) }
        assertThrows(SyncException.CurrencyMismatch::class.java) { sync(a, b) }
        assertEquals(1, a.rows.size)
        assertEquals(1, b.rows.size)
    }

    @Test fun `volumen de varios anos`() {
        val a = Phone("a").apply { repeat(20_000) { put(expense("a$it", 10L + it, "a", "nota $it")) } }
        val b = Phone("b").apply { repeat(20_000) { put(expense("b$it", 10L + it, "b", "nota $it")) } }
        sync(a, b)
        assertEquals(40_000, a.rows.size)
        assertEquals(40_000, b.rows.size)
    }

    @Test fun `codigo qr ida y vuelta`() {
        val code = PairingCode("abc", "Móvil | de Ana", key, listOf("192.168.1.5", "10.0.0.2"), 47653)
        val decoded = PairingCode.decode(code.encode())!!
        assertEquals(code.name, decoded.name)
        assertEquals(code.hosts, decoded.hosts)
        assertEquals(code.port, decoded.port)
        assertArrayEquals(key, decoded.key)
        assertNull(PairingCode.decode("https://ejemplo.com"))
        assertNull(PairingCode.decode("CALDERILLA1|a|b|c|d|99"))
    }
}
