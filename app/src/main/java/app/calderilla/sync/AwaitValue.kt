package app.calderilla.sync

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lo que [pick] encuentre ya en el valor actual o, si no, en los próximos [waitMillis].
 *
 * El valor actual se mira aparte porque withTimeoutOrNull con plazo cero devuelve null sin ejecutar nada.
 */
suspend fun <T, R : Any> StateFlow<T>.awaitValue(waitMillis: Long, pick: (T) -> R?): R? =
    pick(value) ?: withTimeoutOrNull(waitMillis) { map(pick).first { it != null } }
