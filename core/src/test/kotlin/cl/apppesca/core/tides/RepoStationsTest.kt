package cl.apppesca.core.tides

import cl.apppesca.core.model.WaterType
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Las estaciones del repo (data/tides/stations) se leen todas y la app nunca elige la sintética si hay reales. */
class RepoStationsTest {
    private val dir = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "data/tides/stations") }.first { it.isDirectory }

    private val stations = dir.listFiles { f -> f.name.endsWith(".json") }!!.sorted().map { TideStation.parse(it.readText()) }

    @Test fun `todas las estaciones del repo son validas`() {
        assertTrue(stations.isNotEmpty())
        stations.forEach { s -> HarmonicModel(s).heightAt(1_766_000_000_000) }
    }

    @Test fun `con estaciones reales no se usa la sintetica`() {
        val reales = stations.filter { it.status == DataStatus.REAL }
        if (reales.isEmpty()) return
        // Punto encima de la estación sintética de prueba (-41.5, -72.9).
        val r = SpotTideResolver(stations).resolve(-41.5, -72.9, WaterType.MAR)
        assertIs<SpotTideResult.Ok>(r)
        assertEquals(DataStatus.REAL, r.station.status)
    }
}
