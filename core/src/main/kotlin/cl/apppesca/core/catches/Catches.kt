package cl.apppesca.core.catches

import cl.apppesca.core.astro.SunMoon
import cl.apppesca.core.model.CaptureSignals
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.DataStamp
import cl.apppesca.core.model.Environment
import cl.apppesca.core.model.LastUsed
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.MoonSnapshot
import cl.apppesca.core.model.SunSnapshot
import cl.apppesca.core.model.TideSnapshot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.model.WaveSnapshot
import cl.apppesca.core.model.WindSnapshot
import cl.apppesca.core.species.SpeciesCatalog
import cl.apppesca.core.spots.ValidationException
import cl.apppesca.core.tides.SpotTideResolver
import cl.apppesca.core.tides.SpotTideResult
import cl.apppesca.core.tides.TideAnalysis
import cl.apppesca.core.tides.TideOffset
import cl.apppesca.core.time.ChileTime
import cl.apppesca.core.weather.WeatherMath
import cl.apppesca.core.weather.WeatherQuery
import cl.apppesca.core.weather.WeatherService
import kotlin.math.roundToInt

/** Capturas (RF-4) y equipo (RF-5). */
data class CatchInput(
    val spotId: String? = null,
    val time: Long,
    val timeSource: TimeSource,
    val lat: Double? = null,
    val lon: Double? = null,
    val environment: Environment? = null,
    val speciesId: String? = null,
    val speciesOtherText: String? = null,
    val lengthCm: Double? = null,
    val weightKg: Double? = null,
    val lureId: String? = null,
    val rod: String? = null,
    val reel: String? = null,
    val notes: String? = null,
    val photoId: String? = null,
    val setId: String? = null,
    val rodId: String? = null,
    val reelId: String? = null,
    val lineId: String? = null,
    val line: String? = null,
    val signals: CaptureSignals? = null,
)

data class LureInput(val name: String, val type: String? = null, val color: String? = null, val weightG: Double? = null, val quantity: Int? = null)

data class LureStats(val lure: Lure, val catches: List<Catch>, val spotIds: List<String>)

object CatchRules {
    private fun pos(n: Double?) = n?.takeIf { it.isFinite() && it > 0 }
    private fun clean(s: String?) = s?.trim()?.ifEmpty { null }

    fun create(input: CatchInput, id: String, now: Long) = Catch(
        id = id,
        spotId = input.spotId,
        time = input.time,
        timeSource = input.timeSource,
        lat = input.lat,
        lon = input.lon,
        environment = input.environment,
        speciesId = input.speciesId,
        speciesOtherText = if (input.speciesId == SpeciesCatalog.OTHER_ID) clean(input.speciesOtherText) else null,
        lengthCm = pos(input.lengthCm),
        weightKg = pos(input.weightKg),
        lureId = input.lureId,
        rod = clean(input.rod),
        reel = clean(input.reel),
        notes = clean(input.notes),
        photoId = input.photoId,
        createdAt = now,
        setId = input.setId,
        rodId = input.rodId,
        reelId = input.reelId,
        lineId = input.lineId,
        line = clean(input.line),
        signals = input.signals,
    )

    /** La app propone lo último usado (RF-4.3). */
    fun lastUsedAfter(prev: LastUsed?, c: Catch) = LastUsed(
        lureId = c.lureId ?: prev?.lureId,
        rod = c.rod ?: prev?.rod,
        reel = c.reel ?: prev?.reel,
        speciesId = c.speciesId ?: prev?.speciesId,
        // El equipo se recuerda como un todo: si la captura trae equipo, reemplaza al anterior.
        setId = if (c.hasGear()) c.setId else prev?.setId,
        rodId = if (c.hasGear()) c.rodId else prev?.rodId,
        reelId = if (c.hasGear()) c.reelId else prev?.reelId,
        lineId = if (c.hasGear()) c.lineId else prev?.lineId,
    )

    private fun Catch.hasGear() = setId != null || rodId != null || reelId != null || lineId != null

    fun lure(input: LureInput, id: String, now: Long, existing: Lure? = null): Lure {
        val name = input.name.trim()
        if (name.isEmpty()) throw ValidationException("name", "gear_error_nombre")
        return Lure(
            id = id,
            name = name,
            type = clean(input.type),
            color = clean(input.color),
            weightG = pos(input.weightG),
            quantity = input.quantity?.takeIf { it >= 0 },
            createdAt = existing?.createdAt ?: now,
        )
    }

    /** Al elegir un señuelo: sus capturas, en qué spots y con qué condiciones (RF-5.2). */
    fun lureStats(lure: Lure, all: List<Catch>): LureStats {
        val cs = all.filter { it.lureId == lure.id }.sortedByDescending { it.time }
        return LureStats(lure, cs, cs.mapNotNull { it.spotId }.distinct())
    }

    fun pendingWeather(all: List<Catch>) = all.filter { it.environment?.weatherPending == true }
}

/**
 * Entorno automático de una captura (RF-4.1, RF-4.2): marea y luna con el motor local, viento y
 * oleaje con el servicio de clima (histórico si la fecha es pasada). Sin red, el clima queda pendiente.
 */
class EnvironmentBuilder(
    private val tides: SpotTideResolver,
    private val weather: WeatherService?,
    private val time: ChileTime = ChileTime(),
) {
    private fun round2(x: Double) = Math.round(x * 100) / 100.0

    fun tideAndAstro(lat: Double, lon: Double, at: Long, waterType: WaterType, manualOffset: TideOffset? = null): Environment {
        val il = SunMoon.moonIllumination(at)
        val sun = SunMoon.sunTimes(time.localDate(at), time.zone, lat, lon)
        var tide: TideSnapshot? = null
        val tr = tides.resolve(lat, lon, waterType, manualOffset)
        if (tr is SpotTideResult.Ok) {
            val s = TideAnalysis.state(tr.curve, at)
            tide = TideSnapshot(
                heightM = round2(tr.station.displayHeight(s.heightM)),
                trend = s.trend.name.lowercase(),
                rateCmPerHour = s.rateCmPerHour.roundToInt().toDouble(),
                cycleRangeM = round2(s.cycleRangeM),
                precision = tr.precision.level.name.lowercase(),
                stamp = DataStamp(tr.station.name, at, tr.station.status.name.lowercase()),
            )
        }
        return Environment(
            tide = tide,
            moon = MoonSnapshot(il.phase, il.phaseName.name.lowercase(), il.illuminationPct, DataStamp("cálculo local (SunCalc)", at)),
            sun = SunSnapshot(sun.sunrise, sun.sunset),
            weatherPending = true,
        )
    }

    suspend fun build(lat: Double, lon: Double, at: Long, waterType: WaterType, manualOffset: TideOffset? = null): Environment {
        val base = tideAndAstro(lat, lon, at, waterType, manualOffset)
        return withWeather(base, lat, lon, at, waterType)
    }

    /** Completa viento y oleaje; si no hay red deja weatherPending = true para reintentar después. */
    suspend fun withWeather(env: Environment, lat: Double, lon: Double, at: Long, waterType: WaterType): Environment {
        val svc = weather ?: return env.copy(weatherPending = true)
        return try {
            val w = svc.get(WeatherQuery(lat, lon, at - 2 * 3_600_000, at + 2 * 3_600_000, waterType == WaterType.MAR))
            val h = WeatherMath.nearestHour(w.hourly, at)
            val status = w.kind.name.lowercase()
            val wind = if (h?.windKmh != null) WindSnapshot(h.windKmh, h.gustKmh ?: h.windKmh, h.windDirDeg ?: 0.0, DataStamp(w.attribution, h.timeMs, status)) else null
            val wave = if (h?.waveM != null) WaveSnapshot(h.waveM, h.wavePeriodS, h.waveDirDeg, DataStamp(w.attribution, h.timeMs, status)) else null
            env.copy(wind = wind, wave = wave, weatherPending = wind == null)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            env.copy(weatherPending = true)
        }
    }
}
