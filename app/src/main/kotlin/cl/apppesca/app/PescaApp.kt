package cl.apppesca.app

import android.app.Application
import androidx.work.Configuration
import kotlinx.coroutines.launch

class PescaApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.ensureChannel()
        container.notifier.schedulePeriodicChecks()
        // Limpieza de fotos sueltas al abrir (solo archivos sin fila y con más de un día).
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { cl.apppesca.app.platform.Background.sweepPhotos(container) }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
