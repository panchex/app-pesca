package cl.apppesca.core.share

import cl.apppesca.core.model.Catch
import cl.apppesca.core.species.SpeciesCatalog
import cl.apppesca.core.time.ChileTime
import java.util.Locale

/**
 * Tarjeta para compartir una captura (RF-9). Nunca lleva coordenadas, nombre del spot ni masa de agua:
 * solo especie, medidas, fecha (día, sin hora exacta) y la marca. La imagen se arma en la app
 * sin EXIF (ver PhotoSanitizer en el módulo app).
 */
data class ShareCard(val title: String, val lines: List<String>, val watermark: String, val fileName: String)

object ShareCards {
    fun build(c: Catch, catalog: SpeciesCatalog?, time: ChileTime, watermark: String): ShareCard {
        val species = when {
            c.speciesId == SpeciesCatalog.OTHER_ID -> c.speciesOtherText ?: "Otra especie"
            c.speciesId != null -> catalog?.get(c.speciesId)?.commonName ?: "Captura"
            else -> "Captura"
        }
        val lines = buildList {
            c.lengthCm?.let { add(String.format(Locale.ROOT, "%.0f cm", it)) }
            c.weightKg?.let { add(String.format(Locale.ROOT, "%.2f kg", it).replace('.', ',')) }
            add(time.localDate(c.time).let { "%02d-%02d-%04d".format(it.dayOfMonth, it.monthValue, it.year) })
        }
        return ShareCard(species, lines, watermark, fileName(c, time))
    }

    /** Nombre de archivo neutro: sin lugar ni hora. */
    fun fileName(c: Catch, time: ChileTime) = "captura-${time.ymd(c.time)}.jpg"

    /** Revisión defensiva: ningún texto de la tarjeta puede contener algo que parezca una coordenada. */
    private val coordRegex = Regex("""-?\d{1,3}[.,]\d{3,}""")
    fun containsCoordinates(card: ShareCard) = (card.lines + card.title + card.fileName).any { coordRegex.containsMatchIn(it) }
}
