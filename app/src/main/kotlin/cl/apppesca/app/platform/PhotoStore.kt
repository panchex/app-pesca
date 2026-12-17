package cl.apppesca.app.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import cl.apppesca.core.catches.DiskFile
import cl.apppesca.core.catches.PhotoSweep
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** [lat]/[lon]: GPS de la foto original, solo en memoria para proponer el spot; el archivo guardado no lo lleva. */
data class StoredPhoto(val fileName: String, val takenAt: Long?, val lat: Double? = null, val lon: Double? = null)

/**
 * Fotos en el almacenamiento privado de la app. Al guardar: se lee la hora EXIF (RF-4.1), se corrige
 * la orientación, se reduce y se vuelve a codificar en JPEG. Al re-codificar se pierde TODO el EXIF,
 * incluido el GPS: ninguna foto guardada o compartida lleva coordenadas (RF-22.6).
 */
class PhotoStore(private val context: Context, private val maxPx: Int, private val quality: Double) {
    val dir: File get() = File(context.filesDir, "fotos").apply { mkdirs() }

    fun file(fileName: String) = File(dir, fileName)

    fun newCaptureFile(): File = File(context.cacheDir, "camara").apply { mkdirs() }.let { File(it, "${UUID.randomUUID()}.jpg") }

    fun importUri(uri: Uri): StoredPhoto {
        val takenAt = context.contentResolver.openInputStream(uri)?.use { readExifTime(it) }
        val loc = runCatching { context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).latLong } }.getOrNull()
        val orientation = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: ExifInterface.ORIENTATION_NORMAL
        val bmp = context.contentResolver.openInputStream(uri)?.use { decodeScaled(it, uri) } ?: error("No se pudo leer la foto")
        return StoredPhoto(save(rotate(bmp, orientation)), takenAt, loc?.getOrNull(0), loc?.getOrNull(1))
    }

    /** Importa la foto de la cámara y borra el archivo temporal, salga bien o mal. */
    fun importFile(f: File): StoredPhoto = try { importUri(Uri.fromFile(f)) } finally { f.delete() }

    /**
     * Borra fotos que ninguna fila usa (más de un día) y restos de la cámara (más de una hora).
     * [known]: nombres de archivo que sí están en la base. Devuelve cuántos archivos borró.
     */
    fun sweep(known: Set<String>, now: Long): Int {
        fun list(d: File) = d.listFiles()?.filter { it.isFile }?.map { DiskFile(it.name, it.lastModified()) }.orEmpty()
        val camera = File(context.cacheDir, "camara")
        val gone = PhotoSweep.orphans(list(dir), known, now).count { file(it).delete() } +
            PhotoSweep.stale(list(camera), now).count { File(camera, it).delete() }
        return gone
    }

    private fun decodeScaled(input: InputStream, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val raw = BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = maxPx.toDouble() / max(raw.width, raw.height)
        return if (scale < 1) Bitmap.createScaledBitmap(raw, (raw.width * scale).roundToInt(), (raw.height * scale).roundToInt(), true) else raw
    }

    private fun rotate(b: Bitmap, orientation: Int): Bitmap {
        val deg = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return b
        }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
    }

    private fun save(b: Bitmap): String {
        val name = "${UUID.randomUUID()}.jpg"
        file(name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, (quality * 100).roundToInt(), it) }
        return name
    }

    /** Hora EXIF con zona si viene (OffsetTimeOriginal); si no, se asume hora de Chile. */
    private fun readExifTime(input: InputStream): Long? {
        val exif = ExifInterface(input)
        val dt = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return null
        val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
        return runCatching {
            if (offset != null) SimpleDateFormat("yyyy:MM:dd HH:mm:ssXXX", Locale.ROOT).parse(dt + offset)?.time
            else SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("America/Santiago") }.parse(dt)?.time
        }.getOrNull()
    }

    fun delete(fileName: String) { file(fileName).delete() }
}
