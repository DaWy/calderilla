package app.calderilla.ui

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.calderilla.R
import app.calderilla.data.AmountEntry
import app.calderilla.data.Category
import app.calderilla.data.Money
import app.calderilla.data.Peer
import app.calderilla.data.Recurring
import app.calderilla.data.nextAfter
import app.calderilla.quick.QuickAddTile
import app.calderilla.quick.TodayWidget
import app.calderilla.sync.BluetoothLink
import app.calderilla.sync.BluetoothState
import app.calderilla.sync.PairingCode
import app.calderilla.sync.PeerStatus
import app.calderilla.sync.SyncManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.time.LocalDate
import java.util.Currency
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(viewModel: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tileLabel = stringResource(R.string.add_expense)
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val status by viewModel.sync.status.collectAsStateWithLifecycle()
    val allCategories by viewModel.categories.collectAsStateWithLifecycle()
    val categories = allCategories.filterNot { it.deleted }
    val currency by viewModel.currency.collectAsStateWithLifecycle()

    val personName by viewModel.personName.collectAsStateWithLifecycle()
    val hideAmounts by viewModel.hideAmounts.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    val budgets by viewModel.budgets.collectAsStateWithLifecycle()
    val recurring by viewModel.recurring.collectAsStateWithLifecycle()
    var editingRecurring by remember { mutableStateOf<Recurring?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }

    var showingCode by rememberSaveable { mutableStateOf(false) }
    var pairingWith by remember { mutableStateOf<String?>(null) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var unpairing by remember { mutableStateOf<Peer?>(null) }
    var editing by remember { mutableStateOf<Category?>(null) }
    var choosingCurrency by rememberSaveable { mutableStateOf(false) }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@rememberLauncherForActivityResult
        val code = PairingCode.decode(text)
        if (code == null) {
            message = "Ese código no es de Calderilla. En el otro móvil, entra en Ajustes y toca Mostrar código."
        } else {
            scope.launch {
                pairingWith = code.name
                val paired = viewModel.sync.pairWith(code)
                pairingWith = null
                message = paired.fold({ "Vinculado con $it. Ya comparten los gastos." }, { it.message })
            }
        }
    }
    val background by viewModel.background.collectAsStateWithLifecycle()
    val bluetooth by viewModel.sync.bluetoothState.collectAsStateWithLifecycle()
    // Lo que el usuario quería hacer; sigue adelante aunque rechace Bluetooth, porque queda la Wi-Fi.
    var afterBluetooth by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun bluetoothDone() {
        viewModel.sync.refreshBluetooth()
        afterBluetooth?.invoke()
        afterBluetooth = null
    }
    val bluetoothSwitch = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { bluetoothDone() }
    fun turnOnBluetooth() = bluetoothSwitch.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.sync.refreshBluetooth()
        if (viewModel.sync.bluetoothState.value == BluetoothState.Off) turnOnBluetooth() else bluetoothDone()
    }
    fun withBluetooth(action: () -> Unit) {
        afterBluetooth = action
        viewModel.sync.refreshBluetooth()
        when (viewModel.sync.bluetoothState.value) {
            BluetoothState.NeedsPermission -> bluetoothPermission.launch(BluetoothLink.permissions)
            BluetoothState.Off -> turnOnBluetooth()
            BluetoothState.On, BluetoothState.Unsupported -> bluetoothDone()
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val text = if (viewModel.export(uri)) "Gastos exportados" else "No se pudo escribir el archivo"
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    val backUp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = if (viewModel.backUp(uri)) "Copia guardada. Consérvala fuera de este móvil: el archivo no va cifrado."
            else "No se pudo escribir el archivo."
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { message = viewModel.restore(uri) }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SectionTitle("Quién anota")
        ListItem(
            headlineContent = { Text("Tu nombre") },
            supportingContent = {
                Text(personName.ifEmpty { "Sin definir. En los otros móviles tus gastos salen como ${viewModel.deviceName}." })
            },
            modifier = Modifier.clickable(onClickLabel = "Cambiar") { naming = true },
        )

        SectionTitle("Sincronizar con otro móvil")
        if (peers.isEmpty()) {
            Text(
                "Los dos móviles se pasan los gastos directamente por Bluetooth o por la Wi-Fi, cifrados y sin Internet. " +
                    "En uno toca Mostrar código y en el otro, Escanear código.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        peers.forEach { peer ->
            ListItem(
                headlineContent = { Text(peer.name) },
                supportingContent = { Text(describe(status[peer.id], peer.lastSync, background)) },
                leadingContent = { M3Icon(painterResource(R.drawable.ic_phone), contentDescription = null) },
                trailingContent = { TextButton(onClick = { unpairing = peer }) { Text("Desvincular") } },
            )
        }
        if (peers.isNotEmpty() && (bluetooth == BluetoothState.NeedsPermission || bluetooth == BluetoothState.Off)) {
            ListItem(
                headlineContent = { Text("Bluetooth no está activo") },
                supportingContent = { Text("Sin él, solo se sincronizan en la misma Wi-Fi y sin una VPN que la bloquee.") },
                trailingContent = {
                    TextButton(onClick = {
                        withBluetooth {
                            if (viewModel.sync.bluetoothState.value == BluetoothState.NeedsPermission) {
                                message = "Falta el permiso. Dáselo en los ajustes de Android: Aplicaciones, Calderilla, Permisos."
                            }
                        }
                    }) { Text("Activar") }
                },
            )
        }
        if (peers.isNotEmpty() && bluetooth != BluetoothState.Unsupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ListItem(
                headlineContent = { Text("Sincronizar con la app cerrada") },
                supportingContent = { Text("Al estar cerca, por Bluetooth. Mantiene una notificación con el total de hoy.") },
                trailingContent = { Switch(checked = background, onCheckedChange = null) },
                modifier = Modifier.toggleable(background, role = Role.Switch, onValueChange = viewModel::setBackground),
            )
        }
        FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (peers.isNotEmpty()) {
                Button(onClick = { viewModel.sync.syncAll() }) { Text("Sincronizar ahora") }
            }
            OutlinedButton(onClick = { withBluetooth { showingCode = true } }) { Text("Mostrar código") }
            OutlinedButton(onClick = {
                withBluetooth {
                    scanner.launch(
                        ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
                            .setOrientationLocked(false).setPrompt("Apunta al código del otro móvil"),
                    )
                }
            }) { Text("Escanear código") }
        }

        SectionTitle("Categorías")
        categories.forEachIndexed { index, category ->
            ListItem(
                headlineContent = { Text(category.name) },
                supportingContent = budgets.find { it.id == category.id }?.let { budget ->
                    { Text("${Money.format(budget.amount, currency)} al mes") }
                },
                leadingContent = { Coin(category, 40.dp) },
                trailingContent = {
                    if (index > 0) {
                        IconButton(onClick = { viewModel.moveUp(category) }) {
                            M3Icon(painterResource(R.drawable.ic_up), contentDescription = "Subir ${category.name}")
                        }
                    }
                },
                modifier = Modifier.clickable(onClickLabel = "Editar") { editing = category },
            )
        }
        TextButton(onClick = { editing = viewModel.newCategory() }, Modifier.padding(horizontal = 8.dp)) {
            Text("Añadir categoría")
        }

        SectionTitle("Gastos fijos")
        if (recurring.isEmpty()) {
            Text(
                "Alquiler, suscripciones, seguros: se anotan solos el día que toca.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        recurring.forEach { item ->
            val category = allCategories.find { it.id == item.categoryId }
            ListItem(
                headlineContent = { Text(item.note.ifEmpty { category?.name ?: "Sin categoría" }) },
                supportingContent = { Text("${intervalLabel(item.everyMonths)}. Próximo: ${dayLabel(item.nextAfter(today), today)}") },
                leadingContent = { Coin(category, 40.dp) },
                trailingContent = { Text(Money.format(item.amount, currency), style = MaterialTheme.typography.bodyLarge.tabular) },
                modifier = Modifier.clickable(onClickLabel = "Editar") { editingRecurring = item },
            )
        }
        TextButton(onClick = { editingRecurring = viewModel.newRecurring() }, Modifier.padding(horizontal = 8.dp)) {
            Text("Añadir gasto fijo")
        }

        SectionTitle("Anotar sin abrir la app")
        ListItem(
            headlineContent = { Text("Poner el widget en el inicio") },
            supportingContent = { Text("Agrándalo para ver el mes, tus categorías y los presupuestos") },
            modifier = Modifier.clickable {
                val manager = AppWidgetManager.getInstance(context)
                if (manager?.isRequestPinAppWidgetSupported == true) {
                    manager.requestPinAppWidget(ComponentName(context, TodayWidget::class.java), null, null)
                } else {
                    message = "Mantén pulsada la pantalla de inicio, toca Widgets y busca Calderilla."
                }
            },
        )
        ListItem(
            headlineContent = { Text("Ocultar importes en el widget") },
            supportingContent = { Text("Para que no se vean en la pantalla de inicio") },
            trailingContent = { Switch(checked = hideAmounts, onCheckedChange = null) },
            modifier = Modifier.toggleable(hideAmounts, role = Role.Switch, onValueChange = viewModel::setHideAmounts),
        )
        ListItem(
            headlineContent = { Text("Añadir botón a los ajustes rápidos") },
            supportingContent = { Text("Para anotar deslizando desde arriba en cualquier pantalla") },
            modifier = Modifier.clickable {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                        ComponentName(context, QuickAddTile::class.java),
                        tileLabel,
                        Icon.createWithResource(context, R.drawable.ic_add),
                        context.mainExecutor,
                    ) {}
                } else {
                    message = "Desliza dos veces desde arriba, toca el lápiz y arrastra Añadir gasto a tus botones."
                }
            },
        )

        SectionTitle("Datos")
        ListItem(
            headlineContent = { Text("Moneda") },
            supportingContent = { Text(currencyName(currency)) },
            modifier = Modifier.clickable { choosingCurrency = true },
        )
        ListItem(
            headlineContent = { Text("Exportar gastos") },
            supportingContent = { Text("Guarda una hoja de cálculo (CSV) en este móvil") },
            modifier = Modifier.clickable { exporter.launch("gastos-${LocalDate.now()}.csv") },
        )
        ListItem(
            headlineContent = { Text("Guardar copia de seguridad") },
            supportingContent = { Text("Un archivo con todo lo anotado, para no perderlo con el móvil") },
            modifier = Modifier.clickable { backUp.launch("calderilla-${LocalDate.now()}.json") },
        )
        ListItem(
            headlineContent = { Text("Restaurar una copia") },
            supportingContent = { Text("Añade lo que falte sin pisar cambios más recientes. En un móvil nuevo hay que volver a vincular.") },
            modifier = Modifier.clickable { restore.launch(arrayOf("*/*")) },
        )
    }

    if (showingCode) {
        PairingCodeDialog(viewModel.sync, onPaired = { showingCode = false; message = "Vinculado con $it. Ya comparten los gastos." }) {
            showingCode = false
        }
    }
    pairingWith?.let { name ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Vinculando con $name") },
            text = { CircularProgressIndicator() },
        )
    }
    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            confirmButton = { TextButton(onClick = { message = null }) { Text("Entendido") } },
            text = { Text(text) },
        )
    }
    unpairing?.let { peer ->
        AlertDialog(
            onDismissRequest = { unpairing = null },
            title = { Text("¿Desvincular ${peer.name}?") },
            text = { Text("Cada móvil conserva los gastos que ya tiene, pero dejarán de sincronizarse.") },
            confirmButton = {
                TextButton(onClick = { scope.launch { viewModel.sync.unpair(peer.id) }; unpairing = null }) { Text("Desvincular") }
            },
            dismissButton = { TextButton(onClick = { unpairing = null }) { Text("Cancelar") } },
        )
    }
    editing?.let { category ->
        CategoryDialog(
            category,
            isNew = allCategories.none { it.id == category.id },
            budget = budgets.find { it.id == category.id }?.amount,
            currency = currency,
            onSave = { edited, budget ->
                if (edited != category) viewModel.saveCategory(edited)
                viewModel.setBudget(edited.id, budget)
            },
        ) { editing = null }
    }
    editingRecurring?.let { item ->
        RecurringSheet(
            recurring = item,
            isNew = recurring.none { it.id == item.id },
            categories = allCategories,
            currency = currency,
            today = today,
            onSave = { viewModel.saveRecurring(it); editingRecurring = null },
            onDismiss = { editingRecurring = null },
        )
    }
    if (naming) {
        TextDialog(
            title = "Tu nombre",
            initial = personName,
            maxLength = 30,
            capitalization = KeyboardCapitalization.Words,
            supporting = "Vacío, se usa el nombre del móvil",
            onDone = viewModel::setPersonName,
            onDismiss = { naming = false },
        )
    }
    if (choosingCurrency) CurrencyDialog(currency, viewModel::setCurrency) { choosingCurrency = false }
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
)

private fun describe(status: PeerStatus?, lastSync: Long?, background: Boolean): String {
    val last = lastSync?.let { "Última vez: " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), 0) }
        ?: "Aún sin sincronizar"
    return when (status) {
        PeerStatus.Syncing -> "Sincronizando…"
        PeerStatus.Synced -> "Al día"
        PeerStatus.NotFound if background -> "$last. Se sincronizarán solos al estar cerca."
        PeerStatus.NotFound -> "$last. Para sincronizar, abre la app en los dos móviles, cerca o en la misma Wi-Fi."
        is PeerStatus.Failed -> status.reason
        null -> last
    }
}

@Composable
private fun PairingCodeDialog(sync: SyncManager, onPaired: (String) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf<PairingCode?>(null) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        // Al volver a la app el código anterior ya no vale: se genera otro.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            code = null
            while (code == null) {
                code = sync.createPairingCode()
                if (code == null) delay(1_000)
            }
        }
    }
    LaunchedEffect(Unit) { sync.paired.collect(onPaired) }
    fun close() {
        sync.cancelPairing()
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = ::close,
        confirmButton = { TextButton(onClick = ::close) { Text("Cerrar") } },
        title = { Text("Escanéalo con el otro móvil") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val current = code
                if (current == null) {
                    Text("Activa Bluetooth o conecta este móvil a la Wi-Fi para mostrar el código.")
                } else {
                    val image = remember(current) { qr(current.encode()).asImageBitmap() }
                    Image(
                        image,
                        contentDescription = "Código QR para vincular",
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                    Text("En el otro móvil: Ajustes, Escanear código. Deja los móviles cerca hasta que termine. Sirve una sola vez.")
                }
            }
        },
    )
}

private fun qr(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix[i % matrix.width, i / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    // Se amplía con píxeles enteros para que los módulos queden nítidos.
    val small = Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    return Bitmap.createScaledBitmap(small, matrix.width * 12, matrix.height * 12, false)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    category: Category,
    isNew: Boolean,
    budget: Long?,
    currency: String,
    onSave: (Category, budget: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    var limit by rememberSaveable { mutableStateOf(budget?.let { AmountEntry.of(it).localized(currency) }.orEmpty()) }
    val parsedLimit = AmountEntry.parse(limit)?.hundredths?.takeIf { it > 0 }
    val badLimit = limit.isNotBlank() && parsedLimit == null
    var name by rememberSaveable { mutableStateOf(category.name) }
    var emoji by rememberSaveable { mutableStateOf(category.emoji) }
    var color by rememberSaveable { mutableIntStateOf(Math.floorMod(category.color, categoryColors.size)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nueva categoría" else "Editar categoría") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name, { name = it.take(24) },
                    label = { Text("Nombre") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(emoji, { emoji = it.take(16) }, label = { Text("Emoji") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    categoryColors.forEachIndexed { index, value ->
                        Box(
                            Modifier.size(44.dp).clip(CircleShape)
                                .clickable(role = Role.RadioButton) { color = index }
                                .semantics { contentDescription = "Color ${index + 1}" }
                                .border(2.dp, if (index == color) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .padding(6.dp)
                                .background(value, CircleShape),
                        )
                    }
                }
                OutlinedTextField(
                    limit, { limit = it },
                    label = { Text("Presupuesto mensual") },
                    supportingText = { Text(if (badLimit) amountHint(currency) else "Opcional") },
                    isError = badLimit,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (!isNew) {
                    TextButton(onClick = { onSave(category.copy(deleted = true), null); onDismiss() }) {
                        Text("Quitar categoría", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !badLimit,
                onClick = {
                    onSave(category.copy(name = name.trim(), emoji = emoji.trim().ifEmpty { "🏷️" }, color = color), parsedLimit)
                    onDismiss()
                },
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private val currencies = listOf(
    "CNY", "EUR", "USD", "MXN", "COP", "ARS", "CLP", "PEN", "UYU", "BOB", "PYG", "VES", "GTQ", "HNL", "NIO", "CRC", "DOP", "GBP", "CHF", "BRL",
)

private fun currencyName(code: String) = "${Currency.getInstance(code).getDisplayName(Locale.forLanguageTag("es")).capitalized()} ($code)"

@Composable
private fun CurrencyDialog(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Moneda") },
        text = {
            Column {
                Text("Cambia el símbolo, no convierte los importes ya anotados.", Modifier.padding(bottom = 8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items((listOf(selected) + currencies).distinct()) { code ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (code == selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .clickable { onPick(code); onDismiss() }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Text(currencyName(code)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
