package cl.apppesca.core.species

import cl.apppesca.core.TestUtil
import cl.apppesca.core.datos.DataClient
import cl.apppesca.core.datos.DataFetch
import cl.apppesca.core.datos.DataIndex
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.update.Sha256
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeciesV2Test {
    private val text = TestUtil.resource("species/catalogo-v2-muestra.json")
    private val c = SpeciesCatalog.parseChecked(text)

    @Test fun `parsea el formato nuevo con campos extra`() {
        assertEquals(4, c.species.size)
        val f = c.get("con-foto")!!
        assertEquals("Ejemplidae", f.family)
        assertEquals(812, f.gbifRecords)
        assertEquals("verificada", f.nameCheck)
        assertEquals("LC", f.conservation?.iucn?.categoria)
        assertNull(f.ban)
    }

    @Test fun `foto relativa se resuelve contra la base y lleva credito`() {
        val p = c.get("con-foto")!!.photo!!
        assertEquals("https://datos.example.org/datos/especies/fotos/con-foto.jpg", p.resolve("https://datos.example.org"))
        assertNull(p.resolve(null))
        assertNull(p.resolve("http://inseguro.example.org"))
        assertEquals("Foto: Autor Ejemplo · CC BY-SA 4.0", p.credit)
        assertNull(p.copy(license = "CC BY-NC").resolve("https://datos.example.org"))
        assertNull(p.copy(url = "/otra/../x.jpg").resolve("https://datos.example.org"))
        assertNull(c.get("con-veda")!!.photo)
    }

    @Test fun `veda vigente con norma`() {
        val v = c.get("con-veda")!!.ban!!
        assertTrue(v.norma!!.contains("202600181"))
        assertTrue(v.activeOn("2026-12-16"))
        assertFalse(v.activeOn("2026-10-01"))
        assertFalse(v.copy(vigente = false).activeOn("2026-12-16"))
        assertEquals("EN", c.get("con-veda")!!.conservation?.rce?.categoria)
        assertTrue(c.get("con-veda")!!.estimated)
    }

    @Test fun `latitud nula, revision y ambientes desconocidos`() {
        val s = c.get("sin-rango")!!
        assertFalse(s.hasRange)
        assertTrue(s.underReview)
        assertEquals(listOf(SpeciesWater.rio, SpeciesWater.estuario), s.waters)
        val (prob, _) = c.forLatitude(-36.0, WaterType.RIO)
        assertTrue(prob.none { it.id == "sin-rango" })
        assertTrue(prob.any { it.id == "con-veda" })
    }

    @Test fun `estuario cuenta para mar y rio, no para lago`() {
        val f = c.get("con-foto")!!
        assertTrue(f.livesIn(WaterType.MAR)); assertTrue(f.livesIn(WaterType.RIO)); assertFalse(f.livesIn(WaterType.LAGO))
        assertEquals(listOf("con-foto"), c.forLatitude(-41.0, WaterType.RIO).first.map { it.id })
        assertTrue(c.forLatitude(-41.0, WaterType.LAGO).first.isEmpty())
    }

    @Test fun `conservacion como texto suelto sigue funcionando`() {
        assertEquals("Texto suelto del borrador antiguo.", c.get("formato-antiguo")!!.conservation?.texto)
    }

    @Test fun `el catalogo embebido y el borrador de investigacion parsean`() {
        val emb = SpeciesCatalog.parseChecked(TestUtil.repoFile("data/species/catalog.json"))
        assertTrue(emb.species.isNotEmpty())
        val inv = SpeciesCatalog.parseChecked(TestUtil.repoFile("data/species/investigacion/catalogo-borrador.json"))
        assertEquals(88, inv.species.size)
        assertTrue(inv.species.count { SpeciesWater.estuario in it.waters } > 0)
    }

    @Test fun `catalogo invalido se rechaza`() {
        assertFailsWith<IllegalArgumentException> { SpeciesCatalog.parseChecked("""{"status":"x","label":"x","species":[]}""") }
        assertFailsWith<IllegalArgumentException> { SpeciesCatalog.parseChecked("""{"species":[{"id":"a","latMin":"norte"}]}""") }
        assertFailsWith<Exception> { SpeciesCatalog.parseChecked("""[]""") }
    }

    @Test fun `una especie mal escrita no tumba el catalogo`() {
        val raw = """{"status":"real","species":[
            {"id":"a","scientificName":"Aa aa","commonName":"A"},
            {"id":"a","scientificName":"Bb bb","commonName":"B"},
            {"id":"c","scientificName":"Cc cc","commonName":"C","latMin":"sur"},
            {"id":"d","commonName":"D"},
            {"id":"e","scientificName":"Ee ee","commonName":"E","photo":{"url":"/datos/especies/fotos/e.jpg","license":"CC BY-NC","author":"x","sourceUrl":"https://x"}},
            {"id":"f","scientificName":"Ff ff","commonName":"F","photo":{"url":"/datos/especies/fotos/f.jpg","license":"CC BY","author":"y","sourceUrl":"https://y"},"campoNuevo":{"z":1}}
        ]}"""
        val r = SpeciesCatalog.parseLenient(raw)
        assertEquals(listOf("a", "e", "f"), r.catalog.species.map { it.id })
        assertEquals("real", r.catalog.status)
        assertEquals("", r.catalog.label)
        assertNull(r.catalog.get("e")!!.photo)
        assertNotNull(r.catalog.get("f")!!.photo)
        assertEquals(3, r.skipped.size)
        assertTrue(r.skipped.any { it.startsWith("a:") } && r.skipped.any { it.startsWith("c:") } && r.skipped.any { it.startsWith("d:") })
    }

    // ---- índice /datos/especies ----

    private fun index(vigente: String?, status: String, sha: String, file: String = "2026-12-16.2.json") =
        """{"schema":"app-pesca/data-index","tipo":"especies","vigente":${vigente?.let { "\"$it\"" } ?: "null"},
            "versiones":[{"version":"2026-12-16.2","file":"$file","sha256":"$sha","sizeBytes":1,"status":"$status"}]}"""

    private val sha = Sha256.hex(text.toByteArray().inputStream())
    private val base = "https://datos.example.org"

    private fun client(idx: String?, body: String = text, urls: MutableList<String> = mutableListOf()) = DataClient(HttpClient(MockEngine { r ->
        val u = r.url.toString(); urls += u
        when {
            u.endsWith("/datos/especies/index.json") -> if (idx == null) respond("", HttpStatusCode.NotFound) else respond(idx)
            u.endsWith("/datos/especies/2026-12-16.2.json") -> respond(body)
            else -> respond("", HttpStatusCode.NotFound)
        }
    }))

    @Test fun `solo borradores, no hay vigente`() = runTest {
        assertNull(DataIndex.parse(index(null, "borrador", sha)).current())
        assertIs<DataFetch.NoCurrent>(client(index(null, "borrador", sha)).fetchCurrent(base, "especies"))
        // vigente apuntando a un borrador tampoco cuenta
        assertIs<DataFetch.NoCurrent>(client(index("2026-12-16.2", "borrador", sha)).fetchCurrent(base, "especies"))
    }

    @Test fun `vigente real con sha256 correcto se baja`() = runTest {
        val urls = mutableListOf<String>()
        val r = client(index("2026-12-16.2", "real", sha), urls = urls).fetchCurrent(base, "especies") { SpeciesCatalog.parseChecked(it) }
        assertIs<DataFetch.Ok>(r)
        assertEquals("2026-12-16.2", r.version.version)
        assertEquals(listOf("$base/datos/especies/index.json", "$base/datos/especies/2026-12-16.2.json"), urls)
        // si ya la tengo, no se vuelve a bajar
        val urls2 = mutableListOf<String>()
        assertIs<DataFetch.Ok>(client(index("2026-12-16.2", "real", sha), urls = urls2).fetchCurrent(base, "especies", have = "2026-12-16.2"))
        assertEquals(1, urls2.size)
    }

    @Test fun `404, sha malo, archivo raro o sin base caen al embebido`() = runTest {
        assertIs<DataFetch.Unavailable>(client(null).fetchCurrent(base, "especies"))
        assertIs<DataFetch.Unavailable>(client(index("2026-12-16.2", "real", "00".repeat(32))).fetchCurrent(base, "especies"))
        assertIs<DataFetch.NoCurrent>(client(index("2026-12-16.2", "real", sha, file = "../x.json")).fetchCurrent(base, "especies"))
        assertIs<DataFetch.Unavailable>(client(index("2026-12-16.2", "real", sha)).fetchCurrent(null, "especies"))
        assertIs<DataFetch.Unavailable>(client(index("2026-12-16.2", "real", sha)).fetchCurrent("http://datos.example.org", "especies"))
        val bad = """{"status":"x","label":"x","species":[]}"""
        val badSha = Sha256.hex(bad.toByteArray().inputStream())
        assertIs<DataFetch.Unavailable>(client(index("2026-12-16.2", "real", badSha), body = bad).fetchCurrent(base, "especies") { SpeciesCatalog.parseChecked(it) })
        assertNotNull(DataIndex.parse("""{"vigente":null}"""))
    }

    @Test fun `endemica como texto de la planilla no bota el catalogo`() {
        val conTexto = text.replace("\"endemica\": true", "\"endemica\": \"Sí\"")
        check(conTexto != text)
        val c = SpeciesCatalog.parseChecked(conTexto)
        assertEquals(true, c.get("con-veda")!!.conservation?.rce?.endemica)
        val vacio = SpeciesCatalog.parseChecked(text.replace("\"endemica\": true", "\"endemica\": \"\""))
        assertEquals(null, vacio.get("con-veda")!!.conservation?.rce?.endemica)
    }
}
