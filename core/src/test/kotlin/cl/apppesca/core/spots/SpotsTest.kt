package cl.apppesca.core.spots

import cl.apppesca.core.TestUtil
import cl.apppesca.core.geo.Geo
import cl.apppesca.core.geo.LatLon
import cl.apppesca.core.model.WaterType
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpotsTest {
    @Test fun `valida nombre y coordenadas y limpia el cuerpo de agua en mar`() {
        assertFailsWith<ValidationException> { SpotRules.validate(SpotInput(" ", -41.0, -73.0, WaterType.MAR)) }
        assertFailsWith<ValidationException> { SpotRules.validate(SpotInput("x", -95.0, -73.0, WaterType.MAR)) }
        val s = SpotRules.create(SpotInput(" Muelle ", -41.0, -73.0, WaterType.MAR, waterBodyName = "Lago X"), "id1", 5)
        assertEquals("Muelle", s.name); assertNull(s.waterBodyName); assertEquals(5, s.createdAt)
        val lago = SpotRules.update(s, SpotInput("Muelle", -41.0, -73.0, WaterType.LAGO, waterBodyName = " Lago X "), 9)
        assertEquals("Lago X", lago.waterBodyName); assertEquals(5, lago.createdAt); assertEquals(9, lago.updatedAt)
    }

    @Test fun `punto desplazado dentro de 200 m`() {
        val real = LatLon(-41.47, -72.94)
        val rnd = Random(42)
        repeat(50) {
            val p = DisplacedPoint.suggest(real, rnd)
            val d = Geo.distanceKm(real, p) * 1000
            assertTrue(d in 59.0..201.0, "d=$d")
            assertTrue(DisplacedPoint.isValid(real, p))
        }
        assertFalse(DisplacedPoint.isValid(real, Geo.destination(real, 250.0, 90.0)))
    }

    @Test fun `autocompletar cuerpos de agua por region con comuna si se repite`() {
        val f = Json { ignoreUnknownKeys = true }.decodeFromString(WaterBodyFile.serializer(), TestUtil.repoFile("data/waterbodies/ejemplo.json"))
        assertEquals("ejemplo", f.status)
        val s = WaterBodies.suggest("ejem", WaterType.LAGO, "CL-LL", f.items)
        assertTrue(s.isNotEmpty())
        assertTrue(s.all { it.body.type == WaterType.LAGO && it.body.regionCode == "CL-LL" })
        val dup = s.filter { it.body.name == "Lago Ejemplo" }
        if (dup.size > 1) assertTrue(dup.all { it.label.contains("(") })
        assertEquals(TextNorm.norm("RÍO Ñuble"), "rio nuble")
    }

    @Test fun `el catalogo de spots base viene vacio y no se publica nada sin validar`() {
        val f = BaseSpotsFile.parse(TestUtil.repoFile("data/spots-base/validated.json"))
        assertEquals("vacio", f.status); assertTrue(f.items.isEmpty())
        assertTrue(BaseSpotSheet.ACCESS_WARNING.contains("Verifica el acceso"))
    }
}
