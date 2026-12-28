package app.calderilla

import app.calderilla.sync.Radio
import app.calderilla.sync.Search
import app.calderilla.sync.retryDelayMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioTest {
    @Test fun `con la app abierta va al maximo`() {
        assertEquals(Radio(true, Search.Fast), Radio.of(visible = true, background = false, pending = false, screenOn = true))
    }

    @Test fun `sin segundo plano se cierra al salir`() {
        assertNull(Radio.of(visible = false, background = false, pending = true, screenOn = true))
    }

    @Test fun `de fondo solo busca si hay algo que enviar`() {
        assertEquals(Search.None, Radio.of(visible = false, background = true, pending = false, screenOn = true)?.search)
        assertEquals(Search.Balanced, Radio.of(visible = false, background = true, pending = true, screenOn = true)?.search)
        assertEquals(Search.Slow, Radio.of(visible = false, background = true, pending = true, screenOn = false)?.search)
    }

    @Test fun `los reintentos se espacian con un tope`() {
        assertEquals(listOf(30_000L, 60_000L, 120_000L), (0..2).map(::retryDelayMillis))
        assertEquals(900_000L, retryDelayMillis(6))
        assertEquals(900_000L, retryDelayMillis(1_000))
    }
}
