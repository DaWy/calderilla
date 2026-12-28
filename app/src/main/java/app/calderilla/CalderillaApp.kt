package app.calderilla

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.calderilla.data.AppDatabase
import app.calderilla.data.Preferences
import app.calderilla.data.Repository
import app.calderilla.quick.NearbySyncService
import app.calderilla.quick.TodayWidget
import app.calderilla.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class CalderillaApp : Application() {
    /** Vive tanto como el proceso: guardar un gasto no se cancela al cerrar la pantalla. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Preferences(this) }
    val database by lazy { AppDatabase.open(this) }
    val sync: SyncManager by lazy { SyncManager(this, scope, database.peers(), database.stamps(), prefs) { repository } }
    val repository: Repository by lazy {
        Repository(
            db = database,
            deviceId = prefs.deviceId,
            onLocalChange = { sync.onLocalChange() },
            onAnyChange = { TodayWidget.refresh(this) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        scope.launch { repository.seed() }
        // Cubre los cambios con la app abierta: vincular un móvil, dar el permiso o activar el ajuste.
        scope.launch { sync.backgroundWanted.collect { if (it) NearbySyncService.startIfWanted(this@CalderillaApp) } }
        scope.launch {
            combine(prefs.currency, prefs.hideAmounts) { currency, hidden -> currency to hidden }.drop(1)
                .collect { TodayWidget.refresh(this@CalderillaApp) }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                scope.launch(Dispatchers.IO) { repository.addDue() }
                sync.start()
                scope.launch { NearbySyncService.startIfWanted(this@CalderillaApp) }
            }

            override fun onStop(owner: LifecycleOwner) = sync.stopSoon()
        })
    }
}
