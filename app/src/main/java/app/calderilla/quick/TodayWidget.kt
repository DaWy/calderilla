package app.calderilla.quick

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.calderilla.CalderillaApp
import app.calderilla.MainActivity
import app.calderilla.R
import app.calderilla.data.Money
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Total de hoy y un botón para anotar, en la pantalla de inicio. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext as CalderillaApp
        app.scope.launch(Dispatchers.IO) {
            try {
                app.repository.addDue()
                update(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun refresh(app: CalderillaApp) {
            app.scope.launch(Dispatchers.IO) { update(app) }
        }

        private fun update(app: CalderillaApp) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val widget = ComponentName(app, TodayWidget::class.java)
            if (manager.getAppWidgetIds(widget).isEmpty()) return
            val total = app.database.expenses().totalOnNow(LocalDate.now().toEpochDay())
            val views = RemoteViews(app.packageName, R.layout.widget_today).apply {
                setTextViewText(R.id.total, Money.format(total, app.prefs.currency.value))
                setOnClickPendingIntent(R.id.root, open(app, MainActivity::class.java))
                setOnClickPendingIntent(R.id.add, open(app, QuickAddActivity::class.java))
            }
            manager.updateAppWidget(widget, views)
        }

        private fun open(context: Context, activity: Class<*>) = PendingIntent.getActivity(
            context, 0,
            Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
