package app.calderilla.quick

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.calderilla.CalderillaApp
import app.calderilla.MainActivity
import app.calderilla.R
import app.calderilla.data.Money
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * Mantiene Bluetooth disponible con la app cerrada. Android obliga a mostrar una notificación
 * mientras tanto, y se aprovecha para enseñar el total de hoy y anotar desde ella.
 */
class NearbySyncService : Service() {
    private val app get() = application as CalderillaApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val today = MutableStateFlow(LocalDate.now())
    private var running = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tick()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY
        createChannel()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION, notification(getString(R.string.app_name), ""),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: IllegalStateException) {
            return giveUp(e)
        } catch (e: SecurityException) {
            return giveUp(e)
        }
        running = true
        begin()
        return START_STICKY
    }

    /** Android no siempre deja arrancar en segundo plano. Se reintenta al abrir la app. */
    private fun giveUp(cause: Exception): Int {
        Log.w(TAG, "No se pudo iniciar la sincronización de fondo", cause)
        stopSelf()
        return START_NOT_STICKY
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun begin() {
        app.sync.setBackground(true)
        ContextCompat.registerReceiver(
            this, screen,
            IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch { app.sync.backgroundWanted.collect { wanted -> if (!wanted) stopSelf() } }
        scope.launch {
            // Android rebaja las búsquedas muy largas; renovarlas las mantiene activas.
            while (true) {
                delay(RENEW_EVERY)
                tick()
            }
        }
        scope.launch {
            val total = today.flatMapLatest { app.repository.totalOn(it) }
            combine(total, app.prefs.currency, app.sync.pending, app.database.peers().observeAll()) { sum, currency, pending, peers ->
                val waiting = peers.filter { it.id in pending }.joinToString(" y ") { it.name }
                val text = when {
                    waiting.isNotEmpty() -> "Pendiente de enviar a $waiting. Se hará al estar cerca."
                    else -> "Sincronizado con " + peers.joinToString(" y ") { it.name }
                }
                "Hoy ${Money.format(sum, currency)}" to text
            }.distinctUntilChanged().collect { (title, text) ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(title, text))
            }
        }
    }

    private fun tick() {
        today.value = LocalDate.now()
        app.sync.updateRadio()
    }

    override fun onDestroy() {
        if (running) {
            unregisterReceiver(screen)
            app.sync.setBackground(false)
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(title: String, text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_coin)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open(MainActivity::class.java))
            .addAction(R.drawable.ic_add, getString(R.string.add_expense), open(QuickAddActivity::class.java))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    private fun open(activity: Class<*>) = PendingIntent.getActivity(
        this, 0, Intent(this, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "NearbySyncService"
        private const val CHANNEL = "segundo-plano"
        private const val NOTIFICATION = 1
        private const val RENEW_EVERY = 5 * 60_000L

        suspend fun startIfWanted(app: CalderillaApp) {
            if (!app.sync.backgroundWanted.first()) return
            try {
                ContextCompat.startForegroundService(app, Intent(app, NearbySyncService::class.java))
            } catch (e: IllegalStateException) {
                Log.i(TAG, "Android no permite arrancar ahora: ${e.message}")
            }
        }
    }
}

/** Reanuda la sincronización de fondo al encender el móvil o actualizar la app. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as CalderillaApp
        val pending = goAsync()
        app.scope.launch {
            try {
                NearbySyncService.startIfWanted(app)
            } finally {
                pending.finish()
            }
        }
    }
}
