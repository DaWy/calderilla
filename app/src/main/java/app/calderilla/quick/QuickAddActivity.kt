package app.calderilla.quick

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calderilla.data.Money
import app.calderilla.ui.AppViewModel
import app.calderilla.ui.CalderillaTheme
import app.calderilla.ui.CaptureScreen
import kotlinx.coroutines.flow.MutableStateFlow

/** Panel sobre lo que hubiera en pantalla: anota un gasto y desaparece. */
class QuickAddActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    /** Categoría tocada en el widget. */
    private val chosen = MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        chosen.value = intent.categoryId()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chosen.value = intent.categoryId()
        enableEdgeToEdge()
        setContent {
            CalderillaTheme {
                val categories by viewModel.categories.collectAsStateWithLifecycle()
                val currency by viewModel.currency.collectAsStateWithLifecycle()
                val today by viewModel.today.collectAsStateWithLifecycle()
                val chosenId by chosen.collectAsStateWithLifecycle()
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Cerrar",
                        onClick = ::finish,
                    ),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        // Absorbe los toques para que no cierren el panel.
                        onClick = {},
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(0.82f),
                    ) {
                        CaptureScreen(
                            categories = categories.filterNot { it.deleted },
                            currency = currency,
                            today = today,
                            onSave = { amount, category, note, day ->
                                viewModel.add(amount, category.id, note, day)
                                val text = "${Money.format(amount, currency)} en ${category.name}"
                                Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
                                finish()
                            },
                            modifier = Modifier.navigationBarsPadding(),
                            preselected = categories.find { it.id == chosenId && !it.deleted },
                            onChangeCategory = { chosen.value = null },
                        ) {
                            Text("Nuevo gasto", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshToday()
    }

    companion object {
        fun inCategory(context: Context, categoryId: String) =
            Intent(context, QuickAddActivity::class.java).setData(categoryUri(categoryId))
    }
}
