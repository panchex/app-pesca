package cl.apppesca.core.tides

/** Conversión de fechas. Todo se trabaja en UTC (milisegundos desde 1970). */
object TideTime {
    /** Ordinal proléptico gregoriano de 1970-01-01 (datetime.date(1970,1,1).toordinal() en Python). */
    const val UNIX_EPOCH_ORDINAL = 719163.0
    const val MS_PER_DAY = 86_400_000L
    const val MS_PER_HOUR = 3_600_000L
    const val MS_PER_MINUTE = 60_000L

    /** Instante a "días ordinales" como los usa UTide (1 = 0001-01-01 00:00 UTC). */
    fun toUtideDays(ms: Long): Double = UNIX_EPOCH_ORDINAL + ms.toDouble() / MS_PER_DAY
    fun toUtideDays(ms: Double): Double = UNIX_EPOCH_ORDINAL + ms / MS_PER_DAY
    fun fromUtideDays(d: Double): Long = Math.round((d - UNIX_EPOCH_ORDINAL) * MS_PER_DAY)
}
