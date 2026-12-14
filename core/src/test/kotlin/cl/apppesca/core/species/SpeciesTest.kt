package cl.apppesca.core.species

import cl.apppesca.core.TestUtil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeciesTest {
    private val c = SpeciesCatalog.parse(TestUtil.repoFile("data/species/catalog.json"))

    @Test fun `catalogo marcado por validar, sin fotos y sin rangos inventados`() {
        assertEquals("por-validar", c.status)
        assertTrue(c.label.contains("POR VALIDAR"))
        assertTrue(c.species.all { it.photo == null })
        assertTrue(c.species.all { it.latMin == null && it.latMax == null })
        assertEquals(c.species.size, c.species.map { it.id }.toSet().size)
    }

    @Test fun `busqueda sin tildes y por nombre cientifico`() {
        assertTrue(c.search("salmon").any { it.id == "salmon-coho" })
        assertTrue(c.search("Eleginops").any { it.id == "robalo" })
    }

    @Test fun `sin rango de latitud todas quedan en otras`() {
        val (prob, others) = c.forLatitude(-41.5)
        assertTrue(prob.isEmpty()); assertEquals(c.species.size, others.size)
    }
}
