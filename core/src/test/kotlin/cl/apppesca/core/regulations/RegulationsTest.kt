package cl.apppesca.core.regulations

import cl.apppesca.core.TestUtil
import cl.apppesca.core.TestUtil.ms
import cl.apppesca.core.model.WaterType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RegulationsTest {
    private val m = RegulationsMirror.parse(TestUtil.repoFile("data/regulations/ejemplo.json"))
    private val r = Regulations()

    @Test fun `rango que cruza el anio`() {
        assertTrue(r.activeOn("11-14", "05-03", ms("2026-12-20T15:00:00Z")))
        assertTrue(r.activeOn("11-14", "05-03", ms("2027-03-01T15:00:00Z")))
        assertFalse(r.activeOn("11-14", "05-03", ms("2026-07-01T15:00:00Z")))
    }

    @Test fun `usa la fecha en hora de Chile, no UTC`() {
        assertFalse(r.activeOn("11-14", "05-03", ms("2026-11-14T01:00:00Z")))
    }

    @Test fun `lago con filas propias suma la general`() {
        val a = r.query(RuleQuery(WaterType.LAGO, "lago ejemplo", "CL-LL", dateMs = ms("2026-12-10T15:00:00Z")), m, ms("2026-12-14T12:00:00Z"))
        assertFalse(a.usedGeneral)
        assertEquals(listOf("ej-1", "ej-2", "ej-3"), a.rules.map { it.id }.sorted())
        assertTrue(a.isExample); assertFalse(a.stale)
    }

    @Test fun `lago sin filas propias cae a la general y lo avisa`() {
        val a = r.query(RuleQuery(WaterType.LAGO, "Lago Sin Datos", "CL-LL", dateMs = ms("2026-12-10T15:00:00Z")), m, ms("2026-12-14T12:00:00Z"))
        assertTrue(a.usedGeneral)
        assertEquals(listOf("ej-1"), a.rules.map { it.id })
    }

    @Test fun `rio con tramo pide confirmar desembocadura`() {
        val a = r.query(RuleQuery(WaterType.RIO, "Río Ejemplo", "CL-LL", dateMs = ms("2026-12-10T15:00:00Z")), m, ms("2026-12-14T12:00:00Z"))
        assertTrue(a.needsSectionConfirmation)
    }

    @Test fun `mar por especie y region`() {
        val a = r.query(RuleQuery(WaterType.MAR, regionCode = "CL-LL", speciesId = "robalo", dateMs = ms("2026-12-10T15:00:00Z")), m, ms("2026-12-14T12:00:00Z"))
        assertEquals(listOf("ej-5"), a.rules.map { it.id }); assertFalse(a.usedGeneral)
    }

    @Test fun `gris tras 45 dias configurable`() {
        val q = RuleQuery(WaterType.LAGO, dateMs = ms("2026-12-10T15:00:00Z"))
        assertFalse(r.query(q, m, ms("2026-12-16T12:00:00Z")).stale)
        assertTrue(r.query(q, m, ms("2026-12-17T12:00:00Z")).stale)
        assertFalse(Regulations(staleAfterDays = 60).query(q, m, ms("2026-12-17T12:00:00Z")).stale)
    }

    @Test fun `el espejo de ejemplo exige la etiqueta NO REAL`() {
        val txt = TestUtil.repoFile("data/regulations/ejemplo.json")
        kotlin.test.assertFails { RegulationsMirror.parse(txt.replace("NO REAL", "")) }
    }
}
