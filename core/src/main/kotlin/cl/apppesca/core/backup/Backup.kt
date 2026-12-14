package cl.apppesca.core.backup

import cl.apppesca.core.model.Alert
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.PhotoMeta
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.Trip
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Exportar e importar todo en un archivo (RF-11.1). Siempre gratis. Lo exportable se puede importar.
 * Formato: un .zip con data.json (este modelo) y la carpeta photos/ con los archivos tal cual
 * (ya comprimidos y sin GPS).
 */
@Serializable
data class BackupData(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val exportedAt: Long,
    val spots: List<Spot> = emptyList(),
    val catches: List<Catch> = emptyList(),
    val photos: List<PhotoMeta> = emptyList(),
    val lures: List<Lure> = emptyList(),
    val trips: List<Trip> = emptyList(),
    val alerts: List<Alert> = emptyList(),
    val profile: Profile? = null,
) {
    companion object {
        const val FORMAT = "app-pesca/backup"
        const val VERSION = 1
    }
}

class BackupFormatException(message: String) : Exception(message)

enum class ImportMode { MERGE, REPLACE }

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private const val DATA = "data.json"
    private const val PHOTOS = "photos/"

    fun encode(d: BackupData): String = json.encodeToString(BackupData.serializer(), d)

    fun decode(text: String): BackupData {
        val d = try {
            json.decodeFromString(BackupData.serializer(), text)
        } catch (e: SerializationException) {
            throw BackupFormatException("El archivo no es un respaldo válido de la app")
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException("El archivo no es un respaldo válido de la app")
        }
        if (d.format != BackupData.FORMAT) throw BackupFormatException("El archivo no es un respaldo de la app")
        if (d.version > BackupData.VERSION) throw BackupFormatException("El respaldo es de una versión más nueva de la app")
        val photoIds = d.photos.map { it.fileName }
        if (photoIds.any { it.contains('/') || it.contains("..") }) throw BackupFormatException("Nombre de foto inválido")
        return d
    }

    /** Escribe el zip. [openPhoto] entrega el contenido de cada foto por nombre de archivo (null si falta). */
    fun writeZip(d: BackupData, out: OutputStream, openPhoto: (String) -> InputStream?) {
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(DATA))
            zip.write(encode(d).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (p in d.photos) {
                val input = openPhoto(p.fileName) ?: continue
                zip.putNextEntry(ZipEntry(PHOTOS + p.fileName))
                input.use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Lee el zip. Cada foto se entrega a [savePhoto] con su nombre (sin rutas: se rechazan "../").
     * Devuelve los datos para que la app los guarde según [ImportMode].
     */
    fun readZip(input: InputStream, savePhoto: (String, InputStream) -> Unit): BackupData {
        var data: BackupData? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == DATA -> data = decode(zip.readBytes().toString(Charsets.UTF_8))
                    e.name.startsWith(PHOTOS) && !e.isDirectory -> {
                        val name = e.name.removePrefix(PHOTOS)
                        if (name.isEmpty() || name.contains('/') || name.contains("..")) throw BackupFormatException("Ruta inválida en el respaldo: ${e.name}")
                        savePhoto(name, zip)
                    }
                }
                zip.closeEntry()
            }
        }
        return data ?: throw BackupFormatException("El respaldo no tiene data.json")
    }

    /** Une un respaldo con los datos locales: en MERGE el respaldo reemplaza por id; en REPLACE manda el respaldo. */
    fun merge(local: BackupData, incoming: BackupData, mode: ImportMode): BackupData {
        if (mode == ImportMode.REPLACE) return incoming
        fun <T> m(a: List<T>, b: List<T>, id: (T) -> String): List<T> {
            val map = LinkedHashMap<String, T>()
            a.forEach { map[id(it)] = it }
            b.forEach { map[id(it)] = it }
            return map.values.toList()
        }
        return local.copy(
            spots = m(local.spots, incoming.spots) { it.id },
            catches = m(local.catches, incoming.catches) { it.id },
            photos = m(local.photos, incoming.photos) { it.id },
            lures = m(local.lures, incoming.lures) { it.id },
            trips = m(local.trips, incoming.trips) { it.id },
            alerts = m(local.alerts, incoming.alerts) { it.id },
            profile = incoming.profile ?: local.profile,
        )
    }
}
