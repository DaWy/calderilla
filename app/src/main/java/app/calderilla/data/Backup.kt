package app.calderilla.data

import app.calderilla.sync.toJson
import app.calderilla.sync.toRows
import java.io.IOException
import java.util.Currency
import org.json.JSONException
import org.json.JSONObject

/**
 * Todo lo anotado, en un archivo. No lleva el identificador del móvil ni sus vínculos: dos móviles
 * con el mismo identificador romperían la sincronización.
 */
class Backup(
    val currency: String,
    val personName: String,
    /** Nombre de quien anotó desde cada móvil. */
    val authors: Map<String, String>,
    val rows: List<Syncable>,
) {
    fun encode(): String = JSONObject()
        .put("format", FORMAT).put("version", VERSION).put("currency", currency).put("personName", personName)
        .put("authors", JSONObject(authors)).put("rows", rows.toJson()).toString()

    companion object {
        private const val FORMAT = "calderilla"
        private const val VERSION = 1

        /** @throws IOException con un mensaje para el usuario si el archivo no sirve. */
        fun decode(text: String): Backup {
            try {
                val json = JSONObject(text)
                if (json.getString("format") != FORMAT) throw IOException(NOT_A_BACKUP)
                if (json.getInt("version") > VERSION) {
                    throw IOException("La copia es de una versión más nueva. Actualiza Calderilla y vuelve a intentarlo.")
                }
                val names = json.getJSONObject("authors")
                return Backup(
                    currency = Currency.getInstance(json.getString("currency")).currencyCode,
                    personName = json.getString("personName"),
                    authors = names.keys().asSequence().associateWith(names::getString),
                    rows = json.getJSONArray("rows").toRows(),
                )
            } catch (e: JSONException) {
                throw IOException(NOT_A_BACKUP, e)
            } catch (e: IllegalArgumentException) {
                throw IOException(NOT_A_BACKUP, e)
            }
        }

        private const val NOT_A_BACKUP = "Ese archivo no es una copia de Calderilla o está dañado."
    }
}
