package cl.apppesca.app.platform

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.content.FileProvider
import cl.apppesca.core.share.ShareCard
import java.io.File

/**
 * Dibuja la tarjeta de captura (RF-9.1): foto (sin EXIF, re-codificada), especie, medidas y fecha.
 * Nunca escribe coordenadas, spot ni hora.
 */
object ShareRenderer {
    fun render(context: Context, card: ShareCard, photo: File?): File {
        val w = 1080; val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.rgb(16, 22, 29))
        photo?.takeIf { it.exists() }?.let { f ->
            BitmapFactory.decodeFile(f.absolutePath)?.let { src ->
                val scale = maxOf(w.toFloat() / src.width, 1000f / src.height)
                val sw = (w / scale).toInt(); val sh = (1000 / scale).toInt()
                val sx = (src.width - sw) / 2; val sy = (src.height - sh) / 2
                cv.drawBitmap(src, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, 1000), null)
            }
        }
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 72f; typeface = Typeface.DEFAULT_BOLD }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 215, 225); textSize = 48f }
        val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(79, 195, 247); textSize = 36f }
        cv.drawText(card.title, 48f, 1100f, title)
        cv.drawText(card.lines.joinToString("  ·  "), 48f, 1180f, text)
        cv.drawText(card.watermark, 48f, 1300f, mark)
        val out = File(context.cacheDir, "share").apply { mkdirs() }.let { File(it, card.fileName) }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return out
    }

    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
