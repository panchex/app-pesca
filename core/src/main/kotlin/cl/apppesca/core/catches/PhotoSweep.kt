package cl.apppesca.core.catches

/** Un archivo en disco: nombre y fecha de última modificación (ms). */
data class DiskFile(val name: String, val modifiedAt: Long)

/**
 * Limpieza de fotos sueltas: archivos en la carpeta de fotos que ninguna fila de la base usa.
 * Solo se borran los que llevan más de [minAgeMs] sin tocarse, para no pisar una foto que se
 * está guardando en este momento.
 */
object PhotoSweep {
    const val DAY_MS = 86_400_000L
    const val HOUR_MS = 3_600_000L

    fun orphans(files: List<DiskFile>, known: Set<String>, now: Long, minAgeMs: Long = DAY_MS): List<String> =
        files.filter { it.name !in known && now - it.modifiedAt >= minAgeMs }.map { it.name }

    /** Restos de la cámara (archivos temporales) con más de [minAgeMs]. */
    fun stale(files: List<DiskFile>, now: Long, minAgeMs: Long = HOUR_MS): List<String> =
        files.filter { now - it.modifiedAt >= minAgeMs }.map { it.name }
}
