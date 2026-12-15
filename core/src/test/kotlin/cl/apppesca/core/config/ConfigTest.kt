package cl.apppesca.core.config

import cl.apppesca.core.attributions.Attributions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConfigTest {
    @Test fun `la configuracion del repo se empaqueta y se lee`() {
        val c = AppConfig.load()
        assertEquals(45, c.regulations.staleAfterDays)
        assertEquals("America/Santiago", c.timeZone)
        assertEquals("dark", c.ui.defaultTheme)
    }

    @Test fun `atribuciones obligatorias y avisos de la seccion 11`() {
        val ids = Attributions.sources.map { it.id }
        assertTrue(ids.containsAll(listOf("open-meteo", "uhslc", "osm", "sernapesca", "openfreemap")))
        assertTrue(Attributions.sources.first { it.id == "open-meteo" }.license == "CC BY 4.0")
        val n = Attributions.notices.joinToString(" ")
        assertTrue("rescate" in n && "predicción" in n && "norma vigente" in n)
    }
}
