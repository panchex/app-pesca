package cl.apppesca.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Las fechas se guardan en UTC y se muestran en hora de Chile. El cambio de horario lo fija el
 * gobierno: se usa la base de zonas horarias del sistema (tzdata), nunca reglas escritas a mano.
 */
class ChileTime(zoneId: String = "America/Santiago") {
    val zone: ZoneId = ZoneId.of(zoneId)
    private val locale = Locale.forLanguageTag("es-CL")
    private val dateTimeFmt = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", locale)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", locale)

    fun zoned(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(zone)
    fun localHour(ms: Long): Int = zoned(ms).hour
    fun localDate(ms: Long): LocalDate = zoned(ms).toLocalDate()
    fun ymd(ms: Long): String = localDate(ms).toString()
    fun formatDateTime(ms: Long): String = dateTimeFmt.format(zoned(ms))
    fun formatTime(ms: Long): String = timeFmt.format(zoned(ms))

    /** Inicio del día local como instante UTC. */
    fun startOfDay(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()
}
