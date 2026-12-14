package cl.apppesca.core.tides

/** Información de una fuente de marea para la interfaz y la pantalla de atribuciones. */
data class TideSourceInfo(
    val id: String,
    val name: String,
    /** texto de atribución a mostrar */
    val attribution: String,
    /** real, sintético, ejemplo o externo (servicio de terceros con clave del usuario) */
    val status: String,
    /** descripción del cero de alturas */
    val datumLabel: String,
)

/**
 * Interfaz común de toda fuente de marea (armónicas propias, Stormglass, WorldTides...).
 * La interfaz de usuario solo conoce esta interfaz; cada fuente nueva es un archivo nuevo.
 */
interface TideSource {
    val info: TideSourceInfo
    suspend fun heightAt(timeMs: Long): Double
    suspend fun extremes(fromMs: Long, toMs: Long): List<TideExtreme>
}

/** Adaptador por defecto: armónicas propias calculadas en el teléfono, sin red. */
class HarmonicTideSource(private val curve: TideCurve, station: TideStation) : TideSource {
    override val info = TideSourceInfo(
        id = "armonicas",
        name = "Armónicas propias (${station.name})",
        attribution = station.source.citation ?: station.source.name,
        status = station.status.name.lowercase(),
        datumLabel = station.datumLabel,
    )

    override suspend fun heightAt(timeMs: Long) = curve.heightAt(timeMs)
    override suspend fun extremes(fromMs: Long, toMs: Long) = TideAnalysis.findExtremes(curve, fromMs, toMs)
}
