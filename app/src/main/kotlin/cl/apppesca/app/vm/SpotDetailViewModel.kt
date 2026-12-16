package cl.apppesca.app.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.apppesca.app.AppContainer
import cl.apppesca.core.astro.MoonIllumination
import cl.apppesca.core.astro.SunMoon
import cl.apppesca.core.astro.SunTimes
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.regulations.RuleAnswer
import cl.apppesca.core.regulations.RuleQuery
import cl.apppesca.core.tides.DataStatus
import cl.apppesca.core.tides.PrecisionLabel
import cl.apppesca.core.tides.SeriesPoint
import cl.apppesca.core.tides.SpotTideResult
import cl.apppesca.core.tides.TideAnalysis
import cl.apppesca.core.tides.TideExtreme
import cl.apppesca.core.tides.TideState
import cl.apppesca.core.weather.WeatherQuery
import cl.apppesca.core.weather.WeatherResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TideView(
    val state: TideState,
    val displayHeightM: Double,
    val next: List<Pair<TideExtreme, Double>>,
    val series: List<SeriesPoint>,
    val precision: PrecisionLabel,
    val stationName: String,
    val status: DataStatus,
    val label: String?,
    val datumLabel: String,
    /** Inicio de cada día local mostrado (hoy, mañana, pasado) y el fin del último: 4 valores. */
    val dayBounds: List<Long> = emptyList(),
    /** Pleamares y bajamares de esos días, con la altura que se muestra. */
    val extremes: List<Pair<TideExtreme, Double>> = emptyList(),
) {
    /** Altura mostrada en [t], interpolada en la serie (ya en alturas mostradas). */
    fun heightAt(t: Long): Double? {
        if (series.size < 2 || t < series.first().timeMs || t > series.last().timeMs) return null
        val i = series.indexOfFirst { it.timeMs >= t }.coerceAtLeast(1)
        val a = series[i - 1]; val b = series[i]
        val f = ((t - a.timeMs).toDouble() / (b.timeMs - a.timeMs).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        return a.heightM + (b.heightM - a.heightM) * f
    }

    /** Velocidad de cambio en [t] (cm/h, con signo), por diferencia en la serie. */
    fun rateAt(t: Long): Double? {
        val a = heightAt(t - 15 * 60_000L) ?: heightAt(t) ?: return null
        val b = heightAt(t + 15 * 60_000L) ?: heightAt(t) ?: return null
        return (b - a) * 100 / 0.5
    }

    /** Extremo anterior y siguiente alrededor de [t]. */
    fun around(t: Long): Pair<Pair<TideExtreme, Double>?, Pair<TideExtreme, Double>?> =
        extremes.lastOrNull { it.first.timeMs <= t } to extremes.firstOrNull { it.first.timeMs > t }
}

sealed interface TideUi {
    data object Loading : TideUi
    data object NoTide : TideUi
    data object NoStation : TideUi
    data class Ready(val view: TideView) : TideUi
    data class Failed(val message: String) : TideUi
}

sealed interface WeatherUi {
    data object Loading : WeatherUi
    data class Ready(val result: WeatherResult) : WeatherUi
    data class Failed(val message: String) : WeatherUi
}

class SpotDetailViewModel(private val c: AppContainer, private val spotId: String) : ViewModel() {
    val spot: StateFlow<Spot?> = c.repo.spot(spotId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val catches: StateFlow<List<Catch>> = c.repo.catchesBySpot(spotId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tide = MutableStateFlow<TideUi>(TideUi.Loading)
    val weather = MutableStateFlow<WeatherUi>(WeatherUi.Loading)
    val sun = MutableStateFlow<SunTimes?>(null)
    val moon = MutableStateFlow<MoonIllumination?>(null)
    val rules = MutableStateFlow<RuleAnswer?>(null)
    val time = c.time

    init {
        viewModelScope.launch {
            spot.filterNotNull().collect { s -> refresh(s) }
        }
    }

    private suspend fun refresh(s: Spot) {
        val now = c.now()
        sun.value = SunMoon.sunTimes(c.time.localDate(now), c.time.zone, s.lat, s.lon)
        moon.value = SunMoon.moonIllumination(now)
        rules.value = c.bundled.regulations?.let { m ->
            c.regulations.query(RuleQuery(s.waterType, s.waterBodyName, s.regionCode, dateMs = now), m, now)
        }
        tide.value = withContext(Dispatchers.Default) { computeTide(s, now) }
        loadWeather(s)
    }

    private fun computeTide(s: Spot, now: Long): TideUi = try {
        when (val r = c.tides.resolve(s.lat, s.lon, s.waterType, s.tideManualOffset)) {
            is SpotTideResult.NoTide -> TideUi.NoTide
            SpotTideResult.NoStation -> TideUi.NoStation
            is SpotTideResult.Ok -> {
                val st = TideAnalysis.state(r.curve, now)
                val next = TideAnalysis.nextExtremes(r.curve, now, 4).map { it to r.station.displayHeight(it.heightM) }
                // Tres días locales completos (hoy, mañana y pasado), en alturas mostradas.
                val today = c.time.localDate(now)
                val bounds = (0L..3L).map { c.time.startOfDay(today.plusDays(it)) }
                val series = TideAnalysis.series(r.curve, bounds.first(), bounds.last(), 15)
                    .map { SeriesPoint(it.timeMs, r.station.displayHeight(it.heightM)) }
                val extremes = TideAnalysis.findExtremes(r.curve, bounds.first() - 8 * 3_600_000L, bounds.last() + 8 * 3_600_000L)
                    .map { it to r.station.displayHeight(it.heightM) }
                TideUi.Ready(
                    TideView(
                        st, r.station.displayHeight(st.heightM), next, series, r.precision, r.station.name, r.station.status,
                        r.station.label, r.station.datumLabel, bounds, extremes,
                    ),
                )
            }
        }
    } catch (e: Exception) {
        TideUi.Failed(e.message ?: "error")
    }

    fun reloadWeather() { spot.value?.let { s -> viewModelScope.launch { loadWeather(s) } } }

    private suspend fun loadWeather(s: Spot) {
        weather.value = WeatherUi.Loading
        val now = c.now()
        weather.value = try {
            WeatherUi.Ready(c.weather.get(WeatherQuery(s.lat, s.lon, now - 3_600_000L, now + 48 * 3_600_000L, s.waterType == WaterType.MAR)))
        } catch (e: Exception) {
            WeatherUi.Failed(e.message ?: "sin red")
        }
    }
}
