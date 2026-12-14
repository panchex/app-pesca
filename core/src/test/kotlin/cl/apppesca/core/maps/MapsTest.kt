package cl.apppesca.core.maps

import cl.apppesca.core.TestUtil
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapsTest {
    private val f = MapPacksFile.parse(TestUtil.repoFile("data/maps/packs.json"))

    @Test fun `sin servidor configurado no hay URL de descarga`() {
        assertTrue(f.label!!.contains("EJEMPLO"))
        assertNull(f.downloadUrl(f.packs[0], null))
        assertNull(f.downloadUrl(f.packs[0], "http://inseguro"))
        assertEquals("https://mapas.ejemplo.invalid/llanquihue.pmtiles", f.downloadUrl(f.packs[0], "https://mapas.ejemplo.invalid/"))
    }

    @Test fun `estilo MapLibre apunta al archivo local con atribucion OSM`() {
        val s = Json.parseToJsonElement(MapStyle.forLocalFile("/data/maps/llanquihue.pmtiles", f.attribution, dark = true)).jsonObject
        val src = s["sources"]!!.jsonObject["base"]!!.jsonObject
        assertEquals("pmtiles://file:///data/maps/llanquihue.pmtiles", src["url"]!!.jsonPrimitive.content)
        assertTrue("OpenStreetMap" in src["attribution"]!!.jsonPrimitive.content)
        assertEquals(4, s["layers"]!!.jsonArray.size)
        assertTrue(MapStyle.forLocalFile("/x/a.mbtiles", "a", false).contains("mbtiles://file:///x/a.mbtiles"))
    }

    @Test fun `ir al spot con Google Maps y Waze`() {
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=-41.470000%2C-72.940000", Navigation.googleMaps(-41.47, -72.94))
        assertEquals("https://waze.com/ul?ll=-41.470000%2C-72.940000&navigate=yes", Navigation.waze(-41.47, -72.94))
    }
}
