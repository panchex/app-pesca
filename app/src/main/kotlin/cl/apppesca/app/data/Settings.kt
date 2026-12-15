package cl.apppesca.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "ajustes")

data class UiSettings(
    /** "sistema", "claro", "oscuro" o "sol". */
    val themeMode: String = "sistema",
    val noticesAccepted: Boolean = false,
    val mapsBaseUrl: String = "",
    val activeMapPack: String? = null,
    /** Mapa detallado en línea (OpenFreeMap). Apagado: solo el mapa base liviano del APK y lo descargado. */
    val onlineMap: Boolean = true,
)

/** Ajustes simples (DataStore). El tema sigue al sistema por defecto. */
class SettingsStore(private val context: Context, defaultMapsBaseUrl: String) {
    private val dark = booleanPreferencesKey("tema_oscuro") // antiguo: solo para migrar
    private val theme = stringPreferencesKey("tema")
    private val notices = booleanPreferencesKey("avisos_aceptados")
    private val maps = stringPreferencesKey("mapas_url_base")
    private val pack = stringPreferencesKey("mapa_activo")
    private val defaultMaps = defaultMapsBaseUrl
    private val online = booleanPreferencesKey("mapa_en_linea")
    private val updateCheck = longPreferencesKey("ultima_revision_actualizacion")

    val settings: Flow<UiSettings> = context.dataStore.data.map { p ->
        UiSettings(
            themeMode = p[theme] ?: p[dark]?.let { if (it) "oscuro" else "claro" } ?: "sistema",
            noticesAccepted = p[notices] ?: false,
            mapsBaseUrl = p[maps] ?: defaultMaps,
            activeMapPack = p[pack],
            onlineMap = p[online] ?: true,
        )
    }

    suspend fun setTheme(v: String) { context.dataStore.edit { it[theme] = v } }
    suspend fun acceptNotices() { context.dataStore.edit { it[notices] = true } }
    suspend fun setOnlineMap(v: Boolean) { context.dataStore.edit { it[online] = v } }
    suspend fun setMapsBaseUrl(v: String) { context.dataStore.edit { it[maps] = v.trim() } }
    /** Última vez que se revisó GitHub por una versión nueva (ms). */
    val lastUpdateCheck: Flow<Long?> = context.dataStore.data.map { it[updateCheck] }
    suspend fun setLastUpdateCheck(v: Long) { context.dataStore.edit { it[updateCheck] = v } }

    suspend fun setActivePack(id: String?) { context.dataStore.edit { if (id == null) it.remove(pack) else it[pack] = id } }
}
