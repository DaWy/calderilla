package app.calderilla.sync

enum class Search { None, Slow, Balanced, Fast }

/** Cuánto trabaja Bluetooth. Anunciarse apenas gasta; buscar sí, y por eso se dosifica. */
data class Radio(val announceFast: Boolean, val search: Search) {
    companion object {
        /**
         * Con la app cerrada solo busca el móvil que tiene algo que enviar: al otro le basta con
         * anunciarse, porque cada sincronización lleva los cambios en ambos sentidos.
         *
         * @return null si Bluetooth debe quedar cerrado.
         */
        fun of(visible: Boolean, background: Boolean, pending: Boolean, screenOn: Boolean): Radio? = when {
            visible -> Radio(announceFast = true, Search.Fast)
            !background -> null
            !pending -> Radio(announceFast = false, Search.None)
            screenOn -> Radio(announceFast = false, Search.Balanced)
            else -> Radio(announceFast = false, Search.Slow)
        }
    }
}

/** Espera entre intentos fallidos con un móvil que está cerca: de 30 s a 15 min. */
fun retryDelayMillis(failures: Int): Long =
    (30_000L shl failures.coerceIn(0, 10)).coerceAtMost(15 * 60_000L)
