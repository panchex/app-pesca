package cl.apppesca.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.apppesca.app.data.UiSettings
import cl.apppesca.app.ui.AppNav
import cl.apppesca.app.ui.LocalContainer
import cl.apppesca.app.ui.PescaTheme
import cl.apppesca.app.ui.ThemeMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PescaApp).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = UiSettings())
            CompositionLocalProvider(LocalContainer provides container) {
                PescaTheme(ThemeMode.of(settings.themeMode)) {
                    AppNav(settings)
                }
            }
        }
    }
}
