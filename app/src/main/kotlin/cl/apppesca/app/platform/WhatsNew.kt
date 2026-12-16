package cl.apppesca.app.platform

import android.content.Context
import cl.apppesca.app.BuildConfig
import cl.apppesca.core.update.ReleaseEntry
import cl.apppesca.core.update.ReleaseNotes

/**
 * Novedades que vienen dentro del APK (data/release/novedades.json, generado al compilar).
 * Al abrir una versión nueva se muestran una vez: todo lo cambiado desde la última versión que se vio.
 */
class WhatsNew(private val context: Context) {
    private val prefs = context.getSharedPreferences("novedades", Context.MODE_PRIVATE)
    private val current = BuildConfig.VERSION_CODE.toLong()

    val notes: ReleaseNotes? by lazy {
        runCatching { context.assets.open(ReleaseNotes.ASSET).bufferedReader().use { it.readText() } }
            .getOrNull()?.let { ReleaseNotes.parse(it) }
    }

    /** Lo que hay que mostrar al abrir esta versión (vacío si ya se vio o si es la primera instalación). */
    fun pendingOnOpen(): List<ReleaseEntry> {
        val seen = prefs.getLong(KEY, 0L)
        if (seen >= current) return emptyList()
        val n = notes ?: return emptyList()
        if (seen == 0L) {
            // Sin registro: si es instalación nueva no hay nada que contar; si es actualización, solo esta versión.
            val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            if (info == null || info.firstInstallTime == info.lastUpdateTime) { markSeen(); return emptyList() }
            return listOfNotNull(n.of(current)?.takeIf { it.changes.isNotEmpty() })
        }
        return n.since(seen).filter { it.versionCode <= current }
    }

    /** Todas las versiones con cambios que trae este APK, la más nueva primero. */
    fun all(): List<ReleaseEntry> = notes?.since(0L).orEmpty()

    fun markSeen() { prefs.edit().putLong(KEY, current).apply() }

    private companion object { const val KEY = "ultima_vista" }
}
