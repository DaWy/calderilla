package app.calderilla.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class Preferences(context: Context) {
    private val prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    val deviceId: String = prefs.getString("deviceId", null)
        ?: UUID.randomUUID().toString().also { prefs.edit { putString("deviceId", it) } }

    val deviceName: String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: Build.MODEL

    private val _personName = MutableStateFlow(prefs.getString("personName", null).orEmpty())

    /** Quién anota en este móvil. Vacío si no se ha definido. */
    val personName = _personName.asStateFlow()

    fun setPersonName(name: String) {
        prefs.edit { putString("personName", name) }
        _personName.value = name
    }

    /** Con el que nos ven los otros móviles. */
    val publicName: String get() = personName.value.ifEmpty { deviceName }

    private val _currency = MutableStateFlow(prefs.getString("currency", null) ?: Money.DEFAULT_CURRENCY)
    val currency = _currency.asStateFlow()

    fun setCurrency(code: String) {
        prefs.edit { putString("currency", code) }
        _currency.value = code
    }

    private val _background = MutableStateFlow(prefs.getBoolean("background", true))

    /** Sincronizar por Bluetooth con la app cerrada. */
    val background = _background.asStateFlow()

    fun setBackground(on: Boolean) {
        prefs.edit { putBoolean("background", on) }
        _background.value = on
    }

    private val _hideAmounts = MutableStateFlow(prefs.getBoolean("hideAmounts", false))

    /** No mostrar importes en el widget. */
    val hideAmounts = _hideAmounts.asStateFlow()

    fun setHideAmounts(on: Boolean) {
        prefs.edit { putBoolean("hideAmounts", on) }
        _hideAmounts.value = on
    }

    /** El permiso de notificaciones se pide solo una vez sin que el usuario lo busque. */
    var askedNotifications: Boolean
        get() = prefs.getBoolean("askedNotifications", false)
        set(value) = prefs.edit { putBoolean("askedNotifications", value) }

    /** Nombres de quienes anotaron gastos recuperados de una copia; sus móviles pueden no estar vinculados. */
    fun knownAuthors(): Map<String, String> =
        prefs.all.filterKeys { it.startsWith(AUTHOR) }.entries.associate { it.key.removePrefix(AUTHOR) to it.value.toString() }

    fun author(id: String): String? = prefs.getString(AUTHOR + id, null)

    fun rememberAuthors(names: Map<String, String>) =
        prefs.edit { names.forEach { (id, name) -> if (id != deviceId) putString(AUTHOR + id, name) } }

    /** Última edición propia que ese móvil ya tiene. */
    fun sentTo(peerId: String): Long = prefs.getLong("sent-$peerId", 0)

    fun setSentTo(peerId: String, stamp: Long) = prefs.edit { putLong("sent-$peerId", stamp) }

    fun forget(peerId: String) = prefs.edit { remove("sent-$peerId") }

    private companion object {
        const val AUTHOR = "author-"
    }
}
