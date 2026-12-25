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

    private val _currency = MutableStateFlow(prefs.getString("currency", null) ?: Money.DEFAULT_CURRENCY)
    val currency = _currency.asStateFlow()

    fun setCurrency(code: String) {
        prefs.edit { putString("currency", code) }
        _currency.value = code
    }
}
