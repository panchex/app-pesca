package cl.apppesca.core.tides

import cl.apppesca.core.TestUtil
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Validación de punta a punta con datos SINTÉTICOS (no reales): serie con constantes conocidas ->
 * ajuste en Python (UTide) -> JSON -> motor Kotlin. Fixtures de tools/tides/make_crosscheck.py.
 */
class CrosscheckTest {
    @Serializable data class TC(val name: String, val A: Double, val g: Double)
    @Serializable data class P(val t: String, val utide: Double, val truth: Double)
    @Serializable data class E(val time: String, val height: Double, val type: String)
    @Serializable data class CC(val label: String, val trueMean: Double, val trueConstants: List<TC>, val points: List<P>, val truthExtremes: List<E>, val truthExtremesWindow: List<String>)

    private val cc = Json { ignoreUnknownKeys = true }.decodeFromString(CC.serializer(), TestUtil.resource("crosscheck.json"))
    private val station = TideStation.parse(TestUtil.resource("synthetic_station.json"))
    private val model = HarmonicModel(station)

    @Test fun `reproduce utide reconstruct en 400 instantes con error menor a 1 mm`() {
        val maxErr = cc.points.maxOf { abs(model.heightExact(TestUtil.ms(it.t)) - it.utide) }
        assertTrue(maxErr < 0.001, "error máximo $maxErr")
    }

    @Test fun `heightAt con cache nodal difiere menos de 2 mm de heightExact`() {
        val maxErr = cc.points.take(100).maxOf { val t = TestUtil.ms(it.t); abs(model.heightAt(t) - model.heightExact(t)) }
        assertTrue(maxErr < 0.002, "error máximo $maxErr")
    }

    @Test fun `contra la verdad sintetica RMS menor a 3 cm y maximo menor a 10 cm`() {
        val errs = cc.points.map { model.heightAt(TestUtil.ms(it.t)) - it.truth }
        val rms = sqrt(errs.sumOf { it * it } / errs.size)
        assertTrue(rms < 0.03, "rms $rms")
        assertTrue(errs.maxOf { abs(it) } < 0.1)
    }

    @Test fun `las constantes ajustadas recuperan las verdaderas`() {
        for (tc in cc.trueConstants) {
            val f = assertNotNull(station.constituents.firstOrNull { it.name == tc.name }, tc.name)
            assertTrue(abs(f.amplitude - tc.A) < 0.01, tc.name)
            if (tc.A >= 0.05) {
                val dg = ((((f.phaseDeg - tc.g) % 360) + 540) % 360) - 180
                assertTrue(abs(dg) < 3, "${tc.name} dg=$dg")
            }
        }
        assertTrue(abs(station.datum.meanM - cc.trueMean) < 0.01)
    }

    @Test fun `pleamares y bajamares con error de hora menor a 10 min y altura menor a 15 cm`() {
        val from = TestUtil.ms(cc.truthExtremesWindow[0]); val to = TestUtil.ms(cc.truthExtremesWindow[1])
        val ours = TideAnalysis.findExtremes(model, from, to)
        val truth = cc.truthExtremes.filter { val t = TestUtil.ms(it.time); t > from + 3_600_000 && t < to - 3_600_000 }
        assertTrue(truth.size >= 10)
        for (te in truth) {
            val tt = TestUtil.ms(te.time)
            val type = if (te.type == "high") ExtremeType.HIGH else ExtremeType.LOW
            val m = assertNotNull(ours.firstOrNull { it.type == type && abs(it.timeMs - tt) < 3 * 3_600_000 }, te.time)
            assertTrue(abs(m.timeMs - tt) / 60_000.0 < 10, "${te.time} hora")
            assertTrue(abs(m.heightM - te.height) < 0.15, "${te.time} altura")
        }
    }

    @Test fun `la estacion sintetica lleva su etiqueta NO REAL`() {
        assertTrue(station.status != DataStatus.REAL)
        assertTrue(station.label!!.contains("NO REAL"))
    }
}
