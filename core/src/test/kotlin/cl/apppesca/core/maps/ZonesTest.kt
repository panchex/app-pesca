package cl.apppesca.core.maps

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZonesTest {
    // Rectángulos de prueba hechos a mano (no son límites reales de provincias).
    private val chico = Bbox(-41.6, -73.2, -41.2, -72.6)
    private val grande = Bbox(-44.0, -75.0, -40.0, -71.0)

    @Test fun `teselas conocidas`() {
        assertEquals(1, TileMath.count(Bbox(-10.0, -10.0, 10.0, 10.0), 0).toInt())
        assertEquals(4, TileMath.count(Bbox(-10.0, -10.0, 10.0, 10.0), 1).toInt())
        // Puerto Montt a zoom 10: x = floor((180-72.94)/360*1024) = 304
        assertEquals(304, TileMath.tileX(-72.94, 10))
        assertEquals(TileMath.count(chico, 5) + TileMath.count(chico, 6), TileMath.count(chico, 5, 6))
    }

    @Test fun `el plan nunca pasa el limite de OpenFreeMap`() {
        for (b in listOf(chico, grande, Bbox(-56.0, -76.0, -17.5, -66.0))) {
            val p = assertNotNull(OfflineLimits.plan(b))
            assertTrue(p.tiles <= OfflineLimits.MAX_TILES, "$b -> ${p.tiles}")
            assertTrue(p.maxZoom in OfflineLimits.MIN_ZOOM..OfflineLimits.MAX_ZOOM)
            // Un zoom más ya no cabría (salvo que esté en el tope)
            if (p.maxZoom < OfflineLimits.MAX_ZOOM) assertTrue(TileMath.count(p.bbox, p.minZoom, p.maxZoom + 1) > OfflineLimits.MAX_TILES)
        }
        assertTrue(OfflineLimits.plan(chico)!!.maxZoom > OfflineLimits.plan(grande)!!.maxZoom)
    }

    @Test fun `recorte deja fuera Antartica e islas lejanas`() {
        val c = Bbox(-90.0, -81.0, -33.0, -70.0).clampForDownload()
        assertEquals(Bbox.MIN_LAT, c.south)
        assertEquals(Bbox.MAINLAND_WEST, c.west)
        val pascua = Bbox(-27.3, -109.5, -27.0, -109.2)
        assertEquals(pascua, pascua.clampForDownload())
        assertNull(OfflineLimits.plan(Bbox(1.0, 1.0, 0.0, 0.0)))
    }

    @Test fun `lee el archivo de zonas`() {
        val f = ZonesFile.parse(
            """{"schema":"app-pesca/zones-v1","source":"x","regions":[{"id":"r1","name":"Región de prueba","ref":"CL-XX",
            "bbox":{"south":-42,"west":-74,"north":-40,"east":-71},
            "provinces":[{"id":"p1","name":"Provincia de prueba","bbox":{"south":-41.6,"west":-73.2,"north":-41.2,"east":-72.6}}]}],"otro":1}""",
        )
        assertEquals("Provincia de prueba", f.regions.single().provinces.single().name)
    }
}
