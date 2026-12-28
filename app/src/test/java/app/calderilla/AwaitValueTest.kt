package app.calderilla

import app.calderilla.sync.awaitValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AwaitValueTest {
    @Test fun `sin espera encuentra lo que ya esta a la vista`() = runBlocking {
        assertEquals(1, MutableStateFlow(mapOf("b" to 1)).awaitValue(0) { it["b"] })
    }

    @Test fun `sin espera y sin nada a la vista devuelve null`() = runBlocking {
        assertNull(MutableStateFlow(emptyMap<String, Int>()).awaitValue(0) { it["b"] })
    }

    @Test fun `con espera encuentra al que aparece despues`() = runBlocking {
        val nearby = MutableStateFlow(emptyMap<String, Int>())
        launch { delay(50); nearby.value = mapOf("b" to 1) }
        assertEquals(1, nearby.awaitValue(5_000) { it["b"] })
    }
}
