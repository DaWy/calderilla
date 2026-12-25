package app.calderilla.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val light = lightColorScheme(
    primary = Color(0xFF1F5A86),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE4F7),
    onPrimaryContainer = Color(0xFF062338),
    secondaryContainer = Color(0xFFDCE4EA),
    onSecondaryContainer = Color(0xFF18242C),
    background = Color(0xFFF6F8FA),
    surface = Color(0xFFF6F8FA),
)

private val dark = darkColorScheme(
    primary = Color(0xFF9CCBF0),
    onPrimary = Color(0xFF05324F),
    primaryContainer = Color(0xFF1B4A6D),
    onPrimaryContainer = Color(0xFFD3E8FA),
    secondaryContainer = Color(0xFF36434C),
    onSecondaryContainer = Color(0xFFDDE6EC),
    background = Color(0xFF10161A),
    surface = Color(0xFF10161A),
)

/** Tonos de los billetes de euro: cada categoría se reconoce por color igual que un billete. */
val categoryColors = listOf(
    Color(0xFF4F9A5B), // 100
    Color(0xFFD9822B), // 50
    Color(0xFF8A6244), // cobre
    Color(0xFF3E7FBF), // 20
    Color(0xFF8C5AA8), // 500
    Color(0xFFCB4B52), // 10
    Color(0xFFC79A1E), // 200
    Color(0xFF7D8A90), // 5
    Color(0xFF2F9C95),
    Color(0xFFC2578F),
)

fun categoryColor(index: Int): Color = categoryColors[Math.floorMod(index, categoryColors.size)]

@Composable
fun CalderillaTheme(content: @Composable () -> Unit) {
    val isDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        isDark -> dark
        else -> light
    }
    MaterialTheme(colorScheme = colors, content = content)
}
