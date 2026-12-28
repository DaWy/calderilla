package app.calderilla.quick

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import app.calderilla.CalderillaApp
import app.calderilla.MainActivity
import app.calderilla.R
import app.calderilla.data.Category
import app.calderilla.data.Money
import app.calderilla.data.WidgetContent
import app.calderilla.data.WidgetRow
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Total de hoy y botón para anotar. Al agrandarlo añade el mes, las categorías más usadas y los presupuestos. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = inBackground(context) { app ->
        app.repository.addDue()
        update(app)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        // Desde Android 12 el lanzador elige solo entre los tamaños que ya tiene.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) inBackground(context, ::update)
    }

    private fun inBackground(context: Context, work: (CalderillaApp) -> Unit) {
        val pending = goAsync()
        val app = context.applicationContext as CalderillaApp
        app.scope.launch(Dispatchers.IO) {
            try {
                work(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val MIN_WIDTH = 180f
        private const val SMALL = 50f
        private const val MEDIUM = 124f
        private const val ROW = 36f
        private const val MAX_ROWS = 5

        fun refresh(app: CalderillaApp) {
            app.scope.launch(Dispatchers.IO) { update(app) }
        }

        private fun update(app: CalderillaApp) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, TodayWidget::class.java))
            if (ids.isEmpty()) return
            val today = LocalDate.now()
            val db = app.database
            val content = WidgetContent.of(
                today,
                db.expenses().betweenNow(
                    today.minusDays(WidgetContent.USAGE_DAYS).toEpochDay(), YearMonth.from(today).atEndOfMonth().toEpochDay(),
                ),
                db.categories().all(),
                db.budgets().live().associate { it.id to it.amount },
            )
            val views = WidgetViews(app, content, today)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val heights = listOf(SMALL, MEDIUM) + (1..MAX_ROWS).map { MEDIUM + ROW * it }
                manager.updateAppWidget(ids, RemoteViews(heights.associate { SizeF(MIN_WIDTH, it) to views.forHeight(it) }))
            } else {
                ids.forEach { id ->
                    val options = manager.getAppWidgetOptions(id)
                    fun views(key: String) = views.forHeight(options.getInt(key).toFloat())
                    // El alto mínimo es el que tiene en horizontal, y el máximo, en vertical.
                    manager.updateAppWidget(
                        id,
                        RemoteViews(
                            views(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
                            views(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
                        ),
                    )
                }
            }
        }
    }

    private class WidgetViews(private val app: CalderillaApp, private val content: WidgetContent, private val today: LocalDate) {
        private val currency = app.prefs.currency.value
        private val hidden = app.prefs.hideAmounts.value

        private fun money(amount: Long) = if (hidden) "•••" else Money.format(amount, currency)

        fun forHeight(height: Float): RemoteViews {
            val medium = height >= MEDIUM
            val rows = ((height - MEDIUM) / ROW).toInt().coerceIn(0, MAX_ROWS)
            return RemoteViews(app.packageName, R.layout.widget_today).apply {
                setTextViewText(R.id.total, money(content.today))
                setOnClickPendingIntent(R.id.root, open(Intent(app, MainActivity::class.java)))
                setOnClickPendingIntent(R.id.add, open(Intent(app, QuickAddActivity::class.java)))
                show(R.id.month, medium)
                show(R.id.categories, medium && content.favourites.isNotEmpty())
                show(R.id.rows, rows > 0 && content.rows.isNotEmpty())
                if (medium) {
                    val name = today.format(DateTimeFormatter.ofPattern("LLLL", Locale.forLanguageTag("es")))
                    setTextViewText(R.id.month, "En $name ${money(content.month)}")
                    setOnClickPendingIntent(R.id.month, open(MainActivity.showExpenses(app, categoryId = null)))
                    removeAllViews(R.id.categories)
                    content.favourites.forEach { addView(R.id.categories, button(it)) }
                }
                removeAllViews(R.id.rows)
                val longest = content.rows.maxOfOrNull { it.spent }?.coerceAtLeast(1) ?: 1
                content.rows.take(rows).forEach { addView(R.id.rows, line(it, longest)) }
            }
        }

        private fun button(category: Category) = RemoteViews(app.packageName, R.layout.widget_category).apply {
            setTextViewText(R.id.category, category.emoji)
            setContentDescription(R.id.category, "Anotar en ${category.name}")
            setOnClickPendingIntent(R.id.category, open(QuickAddActivity.inCategory(app, category.id)))
        }

        private fun line(row: WidgetRow, longest: Long) = RemoteViews(app.packageName, R.layout.widget_row).apply {
            val budget = row.budget
            val exceeded = budget != null && row.spent > budget
            setTextViewText(R.id.name, "${row.category.emoji} ${row.category.name}")
            setTextViewText(
                R.id.amount,
                when {
                    budget == null -> money(row.spent)
                    hidden -> if (exceeded) "Superado" else ""
                    exceeded -> "${money(row.spent - budget)} de más"
                    else -> "Quedan ${money(budget - row.spent)}"
                },
            )
            val bar = if (exceeded) R.id.bar_exceeded else R.id.bar
            show(R.id.bar, !exceeded)
            show(R.id.bar_exceeded, exceeded)
            setProgressBar(bar, 1000, (row.spent * 1000 / (budget ?: longest)).coerceIn(0, 1000).toInt(), false)
            setOnClickPendingIntent(R.id.row, open(MainActivity.showExpenses(app, row.category.id)))
        }

        private fun RemoteViews.show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

        /** Android distingue los accesos por acción y datos, no por los extras: por eso la categoría va en los datos. */
        private fun open(intent: Intent) = PendingIntent.getActivity(
            app, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

private const val SCHEME = "calderilla"

/** Identificador de categoría que viaja como datos de un acceso del widget. */
fun categoryUri(id: String): Uri = Uri.fromParts(SCHEME, id, null)

fun Intent.categoryId(): String? = data?.takeIf { it.scheme == SCHEME }?.schemeSpecificPart
