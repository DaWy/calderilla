package app.calderilla.sync

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/** Contenido del QR: quién soy, dónde escucho y la clave que compartiremos. */
class PairingCode(
    val id: String,
    val name: String,
    val key: ByteArray,
    val hosts: List<String>,
    val port: Int,
) {
    fun encode(): String = PREFIX + listOf(
        id,
        URLEncoder.encode(name, "UTF-8"),
        Base64.getUrlEncoder().withoutPadding().encodeToString(key),
        hosts.joinToString(","),
        port.toString(),
    ).joinToString("|")

    companion object {
        private const val PREFIX = "CALDERILLA1|"

        fun decode(text: String): PairingCode? = runCatching {
            require(text.startsWith(PREFIX))
            val (id, name, key, hosts, port) = text.removePrefix(PREFIX).split("|")
            PairingCode(
                id = id.also { require(it.isNotBlank()) },
                name = URLDecoder.decode(name, "UTF-8"),
                key = Base64.getUrlDecoder().decode(key).also { require(it.size == 32) },
                hosts = hosts.split(",").filter { it.isNotBlank() },
                port = port.toInt().also { require(it in 1..65535) },
            )
        }.getOrNull()
    }
}
