package cl.apppesca.core.model

import cl.apppesca.core.tides.TideOffset
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Modelo de datos local (sección 8 del documento). Todo vive en el teléfono.
 * Las fechas se guardan como instantes UTC (ms desde 1970) y se muestran en hora de Chile.
 * Estas clases son las del formato de respaldo (exportar/importar); la app las guarda en Room.
 */
@Serializable
enum class WaterType {
    @SerialName("mar") MAR,
    @SerialName("lago") LAGO,
    @SerialName("rio") RIO,
}

@Serializable
enum class SpotOrigin {
    @SerialName("propio") PROPIO,
    @SerialName("recibido") RECIBIDO,
    /** spot base del catálogo empaquetado (RF-12), validado por el dueño */
    @SerialName("base") BASE,
}

@Serializable
data class Spot(
    val id: String,
    val name: String,
    /** coordenada REAL: nunca sale del dispositivo */
    val lat: Double,
    val lon: Double,
    val waterType: WaterType,
    val waterBodyId: String? = null,
    val waterBodyName: String? = null,
    val regionCode: String? = null,
    /** provincia (nombre), sugerida desde el mapa y editable */
    val province: String? = null,
    val commune: String? = null,
    val notes: String? = null,
    val origin: SpotOrigin = SpotOrigin.PROPIO,
    val originId: String? = null,
    val tideManualOffset: TideOffset? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
enum class PhotoOwner {
    @SerialName("spot") SPOT,
    @SerialName("catch") CATCH,
}

/** Metadatos de una foto. El archivo vive en el almacenamiento privado de la app, sin GPS. */
@Serializable
data class PhotoMeta(
    val id: String,
    val ownerType: PhotoOwner,
    val ownerId: String,
    /** nombre de archivo dentro de la carpeta de fotos de la app */
    val fileName: String,
    val mime: String = "image/jpeg",
    val takenAt: Long? = null,
    val createdAt: Long,
    /** privada al nacer (RF-22.6) */
    val shared: Boolean = false,
)

@Serializable
data class DataStamp(
    val source: String,
    /** fecha del dato o de la consulta (ms UTC) */
    val at: Long,
    /** real | sintetico | ejemplo | pronostico | historico */
    val status: String? = null,
)

@Serializable
data class TideSnapshot(
    val heightM: Double,
    val trend: String,
    val rateCmPerHour: Double,
    val cycleRangeM: Double,
    val precision: String,
    val stamp: DataStamp,
)

@Serializable
data class WindSnapshot(val speedKmh: Double, val gustKmh: Double, val directionDeg: Double, val stamp: DataStamp)

@Serializable
data class WaveSnapshot(val heightM: Double, val periodS: Double? = null, val directionDeg: Double? = null, val stamp: DataStamp)

@Serializable
data class MoonSnapshot(val phase: Double, val phaseName: String, val illuminationPct: Double, val stamp: DataStamp)

@Serializable
data class SunSnapshot(val sunrise: Long? = null, val sunset: Long? = null)

/** Entorno de una captura, anotado sin que el usuario escriba nada (RF-4.1). */
@Serializable
data class Environment(
    val tide: TideSnapshot? = null,
    val wind: WindSnapshot? = null,
    val wave: WaveSnapshot? = null,
    val moon: MoonSnapshot? = null,
    val sun: SunSnapshot? = null,
    /** el clima quedó pendiente porque no había red al guardar */
    val weatherPending: Boolean = false,
)

@Serializable
enum class TimeSource {
    @SerialName("ahora") AHORA,
    @SerialName("exif") EXIF,
    @SerialName("manual") MANUAL,
}

@Serializable
data class Catch(
    val id: String,
    val spotId: String? = null,
    val time: Long,
    val timeSource: TimeSource,
    /** GPS de la captura (local) */
    val lat: Double? = null,
    val lon: Double? = null,
    val environment: Environment? = null,
    /** "otro" = otro o no identificado (RF-6.4) */
    val speciesId: String? = null,
    val speciesOtherText: String? = null,
    val lengthCm: Double? = null,
    val weightKg: Double? = null,
    val lureId: String? = null,
    /** nombre de la caña (texto, también en capturas antiguas) */
    val rod: String? = null,
    /** nombre del carrete (texto, también en capturas antiguas) */
    val reel: String? = null,
    val notes: String? = null,
    val photoId: String? = null,
    val createdAt: Long,
    /** conjunto de equipo usado (caña + carrete, y línea si el conjunto la tiene) */
    val setId: String? = null,
    val rodId: String? = null,
    val reelId: String? = null,
    val lineId: String? = null,
    /** nombre de la línea (texto) */
    val line: String? = null,
    /** Señales del teléfono al capturar (origen de la foto, ubicación simulada, root, satélites). Solo local. */
    val signals: CaptureSignals? = null,
)

@Serializable
enum class PhotoSource {
    /** Tomada con la cámara de la app. */
    @SerialName("camara_app") CAMARA_APP,
    /** Elegida desde la galería u otra app. */
    @SerialName("galeria") GALERIA,
}

/**
 * Registro anti-trampa de una captura. Todo es opcional: null = no se pudo saber.
 * [satellitesVisible]/[satellitesUsed]: satélites GNSS a la vista y usados en la posición.
 * [cn0AvgDbHz]/[cn0MaxDbHz]: calidad de señal (C/N0) de los satélites usados.
 */
@Serializable
data class CaptureSignals(
    val photoSource: PhotoSource? = null,
    val mockLocation: Boolean? = null,
    val rooted: Boolean? = null,
    val satellitesVisible: Int? = null,
    val satellitesUsed: Int? = null,
    val cn0AvgDbHz: Double? = null,
    val cn0MaxDbHz: Double? = null,
    val accuracyM: Double? = null,
    /** Hora de la lectura de satélites (ms). */
    val gnssAt: Long? = null,
    /** Celdas móviles visibles al sacar la foto. null = sin permiso o sin cobertura. */
    val cells: List<CellSample>? = null,
)

/** Una celda móvil vista por el teléfono. [registered] = la celda a la que está conectado. */
@Serializable
data class CellSample(
    /** gsm, wcdma, lte, nr, cdma o tdscdma */
    val type: String,
    val mcc: String? = null,
    val mnc: String? = null,
    /** Cell id (CID, CI o NCI según la red). */
    val cellId: Long? = null,
    /** LAC o TAC. */
    val areaCode: Int? = null,
    val dbm: Int? = null,
    val registered: Boolean = false,
)

/** Tipo de pieza de equipo. Los señuelos antiguos no tienen el campo y quedan como SENUELO. */
@Serializable
enum class GearKind {
    @SerialName("senuelo") SENUELO,
    @SerialName("cana") CANA,
    @SerialName("carrete") CARRETE,
    @SerialName("linea") LINEA,
    /** conjunto: una caña con su carrete (y su línea, si se indica) */
    @SerialName("conjunto") CONJUNTO,
}

/**
 * Una pieza de equipo. Se llama Lure por compatibilidad con la base y los respaldos de antes,
 * cuando el equipo eran solo señuelos.
 */
@Serializable
data class Lure(
    val id: String,
    val name: String,
    /** tipo de señuelo (cuchara, pez artificial, vinilo…) */
    val type: String? = null,
    val color: String? = null,
    val weightG: Double? = null,
    val quantity: Int? = null,
    val createdAt: Long,
    val kind: GearKind = GearKind.SENUELO,
    /** subtipo del señuelo (ondulante, giratoria…) */
    val subtype: String? = null,
    val brand: String? = null,
    /** detalle libre: largo y acción de la caña, tamaño del carrete, libras de la línea… */
    val spec: String? = null,
    /** solo en un conjunto */
    val rodId: String? = null,
    val reelId: String? = null,
    val lineId: String? = null,
)

@Serializable
enum class Relation {
    @SerialName("adulto") ADULTO,
    @SerialName("menor") MENOR,
}

/** Acompañante: solo un apodo local. Nunca se pide edad (RF-8.3). */
@Serializable
data class TripCompanion(val id: String, val nickname: String, val relation: Relation)

@Serializable
data class Expense(val id: String, val amountClp: Long, val note: String)

@Serializable
enum class Shift {
    @SerialName("dia") DIA,
    @SerialName("tarde") TARDE,
    @SerialName("noche") NOCHE,
}

@Serializable
data class Trip(
    val id: String,
    val spotId: String,
    /** hora de salida */
    val departure: Long,
    val shift: Shift? = null,
    val companions: List<TripCompanion> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val forecastFetchedAt: Long? = null,
    val createdAt: Long,
    /** especies que se buscan (ids del catálogo) */
    val targetSpeciesIds: List<String> = emptyList(),
    /** hora en que el organizador pasa a buscar o se juntan */
    val meetTime: Long? = null,
    /** dónde se juntan (texto libre) */
    val meetPlace: String? = null,
)

@Serializable
enum class TidePhaseFilter {
    @SerialName("subiendo") SUBIENDO,
    @SerialName("bajando") BAJANDO,
    @SerialName("cerca-pleamar") CERCA_PLEAMAR,
    @SerialName("cerca-bajamar") CERCA_BAJAMAR,
}

@Serializable
data class Alert(
    val id: String,
    val spotId: String,
    val enabled: Boolean = true,
    val maxWindKmh: Double? = null,
    val tidePhases: List<TidePhaseFilter> = emptyList(),
    /** hora local 0-23 */
    val hourFrom: Int = 0,
    /** hora local 1-24 */
    val hourTo: Int = 24,
    val createdAt: Long,
)

@Serializable
enum class LicenseType {
    @SerialName("continental") CONTINENTAL,
    @SerialName("maritima") MARITIMA,
    @SerialName("ambas") AMBAS,
}

@Serializable
enum class LicenseDuration {
    @SerialName("anual") ANUAL,
    @SerialName("mensual") MENSUAL,
    @SerialName("semanal") SEMANAL,
}

@Serializable
data class LastUsed(
    val lureId: String? = null,
    val rod: String? = null,
    val reel: String? = null,
    val speciesId: String? = null,
    val setId: String? = null,
    val rodId: String? = null,
    val reelId: String? = null,
    val lineId: String? = null,
)

/** Perfil local. Casilla "exento" sin pedir motivo, edad ni datos de discapacidad (RF-7.4). */
@Serializable
data class Profile(
    val licenseType: LicenseType? = null,
    val licenseDuration: LicenseDuration? = null,
    /** YYYY-MM-DD */
    val purchaseDate: String? = null,
    /** YYYY-MM-DD */
    val expiresOn: String? = null,
    val remindDaysBefore: Int = 7,
    val exempt: Boolean = false,
    val lastUsed: LastUsed? = null,
)
