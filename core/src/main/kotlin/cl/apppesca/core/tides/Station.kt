package cl.apppesca.core.tides

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Estado de un dato: real (fuente abierta), sintetico (generado para pruebas) o ejemplo (marcador). */
@Serializable
enum class DataStatus {
    @SerialName("real") REAL,
    @SerialName("sintetico") SINTETICO,
    @SerialName("ejemplo") EJEMPLO,
}

@Serializable
data class StationConstituent(
    val name: String,
    /** amplitud en metros */
    @SerialName("A") val amplitude: Double,
    /** fase de Greenwich en grados */
    @SerialName("g") val phaseDeg: Double,
    @SerialName("A_ci") val amplitudeCi: Double? = null,
    @SerialName("g_ci") val phaseCi: Double? = null,
    val snr: Double? = null,
)

@Serializable
data class StationSource(
    val name: String,
    val citation: String? = null,
    val url: String? = null,
    val seriesStart: String? = null,
    val seriesEnd: String? = null,
    val nObs: Int? = null,
)

@Serializable
data class StationFit(
    val tool: String,
    val method: String? = null,
    val nodal: Boolean,
    val trend: Boolean,
    val fittedAt: String,
    val constitSelection: String? = null,
)

@Serializable
data class StationDatum(
    /** nivel medio del periodo ajustado, en metros sobre el cero de la serie */
    val meanM: Double,
    /** desplazamiento para mostrar alturas sobre NRS; null hasta calibrar contra la tabla SHOA */
    val chartDatumOffsetM: Double? = null,
    /** de dónde sale chartDatumOffsetM: "lat-calculada" (marea más baja calculada, aprox. del NRS) o null (tabla SHOA) */
    val chartDatumSource: String? = null,
    val description: String? = null,
)

@Serializable
data class StationValidation(
    val method: String,
    val holdoutStart: String? = null,
    val holdoutEnd: String? = null,
    val rmseM: Double? = null,
    val nObs: Int? = null,
    val varianceExplainedPct: Double? = null,
)

/** Formato versionado de constantes armónicas por estación (lo genera tools/tides/fit_harmonics.py). */
@Serializable
data class TideStation(
    val schema: String,
    val schemaVersion: Int,
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val status: DataStatus,
    /** Obligatorio si status no es real: "EJEMPLO, NO REAL" o "SINTÉTICO, NO REAL". */
    val label: String? = null,
    val source: StationSource,
    val fit: StationFit,
    val datum: StationDatum,
    val validation: StationValidation? = null,
    val constituents: List<StationConstituent>,
) {
    companion object {
        const val SCHEMA = "app-pesca/tide-station"
        const val SCHEMA_VERSION = 1
        private val json = Json { ignoreUnknownKeys = true }

        /** Lee y valida una estación. Lanza [StationFormatException] si algo no cuadra. */
        fun parse(text: String): TideStation {
            val s = try {
                json.decodeFromString(serializer(), text)
            } catch (e: Exception) {
                throw StationFormatException("JSON inválido: ${e.message}")
            }
            return s.validated()
        }
    }

    fun validated(): TideStation {
        if (schema != SCHEMA) throw StationFormatException("schema inválido: $schema")
        if (schemaVersion != SCHEMA_VERSION) throw StationFormatException("versión no soportada: $schemaVersion")
        if (!lat.isFinite() || !lon.isFinite()) throw StationFormatException("lat/lon inválidos")
        if (constituents.isEmpty()) throw StationFormatException("sin constituyentes")
        for (c in constituents) {
            if (!Constituents.has(c.name)) throw StationFormatException("constituyente desconocido: ${c.name}")
            if (!c.amplitude.isFinite() || !c.phaseDeg.isFinite()) throw StationFormatException("A/g inválidos en ${c.name}")
        }
        if (status != DataStatus.REAL && !(label?.contains("NO REAL", ignoreCase = true) ?: false)) {
            throw StationFormatException("una estación no real debe llevar label \"EJEMPLO, NO REAL\" o \"SINTÉTICO, NO REAL\"")
        }
        return this
    }

    /** Descripción del cero de alturas que se muestra. */
    val datumLabel: String
        get() = when {
            datum.chartDatumOffsetM == null -> "sobre el nivel medio (sin calibrar a NRS)"
            datum.chartDatumSource == "lat-calculada" -> "sobre la marea más baja calculada (aprox. del NRS)"
            else -> "sobre NRS (calibrado)"
        }

    /** Altura de la curva (sobre el cero de la serie) a la altura que se muestra. */
    fun displayHeight(heightM: Double): Double =
        heightM - datum.meanM + (datum.chartDatumOffsetM ?: 0.0)
}

class StationFormatException(message: String) : IllegalArgumentException(message)
