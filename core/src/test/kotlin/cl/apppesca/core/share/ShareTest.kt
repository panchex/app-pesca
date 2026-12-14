package cl.apppesca.core.share

import cl.apppesca.core.TestUtil
import cl.apppesca.core.TestUtil.ms
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.species.SpeciesCatalog
import cl.apppesca.core.time.ChileTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ShareTest {
    @Test fun `la tarjeta no lleva ubicacion ni hora`() {
        val cat = SpeciesCatalog.parse(TestUtil.repoFile("data/species/catalog.json"))
        val c = Catch("c", "spot-secreto", ms("2026-12-14T02:30:00Z"), TimeSource.AHORA, lat = -41.471234, lon = -72.936789,
            speciesId = "robalo", lengthCm = 42.0, weightKg = 1.25, notes = "detrás de la roca", createdAt = 0)
        val card = ShareCards.build(c, cat, ChileTime(), "App de pesca")
        assertEquals("Róbalo", card.title)
        assertEquals(listOf("42 cm", "1,25 kg", "13-12-2026"), card.lines)
        assertEquals("captura-2026-12-13.jpg", card.fileName)
        assertFalse(ShareCards.containsCoordinates(card))
        val all = (card.lines + card.title + card.fileName).joinToString(" ")
        assertFalse("spot-secreto" in all || "roca" in all || ":" in all)
    }
}
