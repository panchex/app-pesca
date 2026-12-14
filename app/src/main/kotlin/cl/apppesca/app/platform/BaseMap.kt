package cl.apppesca.app.platform

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Mapa base liviano de Chile que viene dentro del APK (RF-10). MapLibre lee PMTiles desde un archivo,
 * así que la primera vez se copia de los assets al almacenamiento privado.
 * Si el APK se compiló sin mapa base, `file()` devuelve null y el mapa muestra solo el fondo.
 */
class BaseMap(private val context: Context) {
    @Serializable
    data class Info(val file: String, val builtAt: String, val maxZoom: Int, val sizeMB: Double, val attribution: String)

    private val json = Json { ignoreUnknownKeys = true }

    val info: Info? by lazy {
        runCatching {
            context.assets.open("$ASSET_DIR/chile-base.json").bufferedReader().use { json.decodeFromString(Info.serializer(), it.readText()) }
        }.getOrNull()
    }

    /** Copia (una vez por versión del mapa) y devuelve el archivo, o null si el APK no trae mapa base. */
    @Synchronized
    fun file(): File? {
        val i = info ?: return null
        val dest = File(File(context.filesDir, "mapas").apply { mkdirs() }, "base-${i.builtAt}-${i.file}")
        if (dest.exists() && dest.length() > 0) return dest
        val tmp = File(dest.path + ".part")
        val ok = runCatching {
            context.assets.open("$ASSET_DIR/${i.file}").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(dest)
        }.getOrDefault(false)
        if (!ok) { tmp.delete(); return null }
        dest.parentFile?.listFiles()?.filter { it.name.startsWith("base-") && it != dest }?.forEach { it.delete() }
        return dest
    }

    companion object { const val ASSET_DIR = "data/maps/base" }
}
