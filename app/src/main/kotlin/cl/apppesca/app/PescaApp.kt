package cl.apppesca.app

import android.app.Application
import androidx.work.Configuration

class PescaApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.ensureChannel()
        container.notifier.schedulePeriodicChecks()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
