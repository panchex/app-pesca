package cl.apppesca.core.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Novedades de cada versión. Las genera tools/release/changelog.py al compilar (a partir de los commits
 * que tocan la app) y viajan en dos lugares: dentro del APK (data/release/novedades.json, para mostrarlas
 * al abrir la versión nueva) y en update.json (campo `history`, para mostrarlas antes de instalar).
 */
@Serializable
data class ReleaseEntry(
    val versionCode: Long,
    val versionName: String,
    val date: String = "",
    val changes: List<String> = emptyList(),
)

@Serializable
data class ReleaseNotes(
    val schema: String = SCHEMA,
    val entries: List<ReleaseEntry> = emptyList(),
) {
    /** Versiones posteriores a [installedCode], la más nueva primero y solo las que traen cambios. */
    fun since(installedCode: Long): List<ReleaseEntry> = since(entries, installedCode)

    fun of(code: Long): ReleaseEntry? = entries.firstOrNull { it.versionCode == code }

    companion object {
        const val SCHEMA = "app-pesca/novedades-v1"
        const val ASSET = "data/release/novedades.json"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun parse(text: String): ReleaseNotes? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()

        fun since(entries: List<ReleaseEntry>, installedCode: Long): List<ReleaseEntry> =
            entries.filter { it.versionCode > installedCode && it.changes.isNotEmpty() }
                .distinctBy { it.versionCode }
                .sortedByDescending { it.versionCode }
    }
}
