package cl.apppesca.app.platform

import android.content.Context
import cl.apppesca.core.maps.MapPack
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import java.io.File

/** Descarga y guarda los mapas offline por provincia (RF-9.3) en el almacenamiento privado. */
class MapPackStore(private val context: Context, private val http: HttpClient) {
    private val dir get() = File(context.filesDir, "mapas").apply { mkdirs() }

    fun file(pack: MapPack) = File(dir, pack.file)
    fun isDownloaded(pack: MapPack) = file(pack).let { it.exists() && it.length() > 0 }
    fun delete(pack: MapPack) { file(pack).delete() }

    /** Descarga a un archivo temporal y lo renombra al terminar, para no dejar mapas a medias. */
    suspend fun download(pack: MapPack, url: String, onProgress: (Float?) -> Unit) {
        val tmp = File(dir, pack.file + ".part")
        http.prepareGet(url).execute { resp ->
            if (!resp.status.isSuccess()) throw IllegalStateException("HTTP ${resp.status.value}")
            val total = resp.contentLength()
            val ch = resp.bodyAsChannel()
            val buf = ByteArray(64 * 1024)
            var done = 0L
            tmp.outputStream().use { out ->
                while (true) {
                    val n = ch.readAvailable(buf, 0, buf.size)
                    if (n == -1) break
                    if (n > 0) {
                        out.write(buf, 0, n); done += n
                        onProgress(total?.let { done.toFloat() / it })
                    }
                    if (ch.isClosedForRead && n <= 0) break
                }
            }
        }
        if (!tmp.renameTo(file(pack))) throw IllegalStateException("No se pudo guardar el mapa")
    }
}
