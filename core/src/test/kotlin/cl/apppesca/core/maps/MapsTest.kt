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

    // Índice sintético del servidor (no son mapas reales).
    @Test fun `indice de mapas del servidor`() {
        val sha = "d".repeat(64)
        val text = """{"schema":"app-pesca/map-index-v1","packs":[
            {"id":"r1568630","file":"r1568630.pmtiles","sizeBytes":1000,"sha256":"$sha","builtAt":"2026-12-16","maxZoom":14},
            {"id":"llanquihue","file":"x.pmtiles","sizeBytes":1,"sha256":"$sha"},
            {"id":"r1","file":"../x.pmtiles","sizeBytes":1,"sha256":"$sha"},
            {"id":"r2","file":"r2.pmtiles","sizeBytes":0,"sha256":"$sha"},
            {"id":"r3","file":"r3.pmtiles","sizeBytes":5,"sha256":"xyz"}],"extra":1}"""
        val idx = MapIndex.parse(text)
        kotlin.test.assertEquals(setOf("r1568630"), idx.byId.keys)
        val p = idx.byId.getValue("r1568630")
        kotlin.test.assertEquals("https://mapas.example.org/mapas/index.json", MapIndex.indexUrl("https://mapas.example.org/"))
        kotlin.test.assertEquals("https://mapas.example.org/mapas/r1568630.pmtiles", MapIndex.fileUrl("https://mapas.example.org", p))
        kotlin.test.assertFailsWith<IllegalArgumentException> { MapIndex.parse("""{"schema":"otro","packs":[]}""") }
    }

    @Test fun `estilo con mapa base y provincias`() {
        val s = MapStyle.forLocalFiles(listOf("/d/base.pmtiles", "/d/r1.pmtiles"), "OSM", dark = false)
        val o = kotlinx.serialization.json.Json.parseToJsonElement(s).jsonObject
        val sources = o["sources"]!!.jsonObject
        kotlin.test.assertEquals(setOf("base", "zona1"), sources.keys)
        kotlin.test.assertEquals("pmtiles://file:///d/r1.pmtiles", sources["zona1"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        val ids = o["layers"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        kotlin.test.assertEquals(ids.size, ids.toSet().size)
        kotlin.test.assertTrue("agua-1" in ids && "agua" in ids)
        kotlin.test.assertTrue(MapStyle.forLocalFiles(emptyList(), "", true).contains("background"))
    }
}
