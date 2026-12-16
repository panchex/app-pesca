package cl.apppesca.core.catches

import cl.apppesca.core.model.CaptureSignals
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.PhotoSource
import cl.apppesca.core.model.TimeSource
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lecturas SINTÉTICAS (EJEMPLO, NO REAL). */
class SignalsTest {
    @Test fun `resume satelites y calidad de los usados`() {
        val r = GnssReading(listOf(SatSample(true, 30.0), SatSample(true, 41.0), SatSample(false, 12.0), SatSample(true, 0.0)), 77)
        val s = CaptureSignalRules.gnss(r, 4.56)
        assertEquals(4, s.satellitesVisible); assertEquals(3, s.satellitesUsed)
        assertEquals(35.5, s.cn0AvgDbHz); assertEquals(41.0, s.cn0MaxDbHz)
        assertEquals(4.6, s.accuracyM); assertEquals(77L, s.gnssAt)
    }

    @Test fun `sin datos gnss queda null`() {
        val s = CaptureSignalRules.gnss(null, null)
        assertNull(s.satellitesVisible); assertNull(s.cn0AvgDbHz); assertNull(s.accuracyM)
        val none = CaptureSignalRules.gnss(GnssReading(listOf(SatSample(false, 20.0)), 1), Double.NaN)
        assertEquals(0, none.satellitesUsed); assertNull(none.cn0AvgDbHz); assertNull(none.accuracyM)
    }

    @Test fun `camara de la app guarda todo y la simulada marca la captura`() {
        val cam = CaptureSignals(satellitesUsed = 9, mockLocation = false)
        val s = CaptureSignalRules.combine(PhotoSource.CAMARA_APP, cam, null, mock = true, rooted = true)
        assertEquals(9, s.satellitesUsed); assertEquals(true, s.mockLocation); assertEquals(true, s.rooted)
        assertFalse(CaptureSignalRules.contestEligible(s))
        val rooted = CaptureSignalRules.combine(PhotoSource.CAMARA_APP, cam, null, mock = false, rooted = true)
        assertFalse(CaptureSignalRules.contestEligible(rooted)) // con root: solo sorteos de azar
        val ok = CaptureSignalRules.combine(PhotoSource.CAMARA_APP, cam, null, mock = false, rooted = false)
        assertTrue(CaptureSignalRules.contestEligible(ok))
        assertNull(CaptureSignalRules.combine(null, null, null, null, null).mockLocation)
    }

    @Test fun `foto de galeria solo guarda el origen y no participa`() {
        val s = CaptureSignalRules.combine(PhotoSource.GALERIA, null, CaptureSignals(satellitesUsed = 5), mock = false, rooted = false)
        assertEquals(CaptureSignals(photoSource = PhotoSource.GALERIA), s)
        assertFalse(CaptureSignalRules.contestEligible(s))
        assertFalse(CaptureSignalRules.contestEligible(null))
    }

    @Test fun `captura antigua sin senales se sigue leyendo y create las copia`() {
        val old = Json { ignoreUnknownKeys = true }.decodeFromString(Catch.serializer(), """{"id":"a","time":1,"timeSource":"ahora","createdAt":1}""")
        assertNull(old.signals)
        val k = CatchRules.create(CatchInput(time = 1, timeSource = TimeSource.AHORA, signals = CaptureSignals(rooted = true)), "k", 1)
        assertEquals(true, k.signals?.rooted)
        val json = Json.encodeToString(Catch.serializer(), k)
        assertTrue("\"rooted\":true" in json)
    }
}

class CellSignalsTest {
    @Test fun `celdas desconocidas quedan null y la registrada va primero`() {
        val a = CaptureSignalRules.cell("lte", "730", "01", 12345L, 300, -95, registered = false)
        val b = CaptureSignalRules.cell("gsm", "730", "02", Int.MAX_VALUE.toLong(), Int.MAX_VALUE, Int.MAX_VALUE, registered = true)
        val c = CaptureSignalRules.cell("nr", " ", "", Long.MAX_VALUE, 10, -80, registered = true)
        assertNull(b)
        assertEquals(null, c?.cellId); assertEquals(null, c?.mcc); assertEquals(-80, c?.dbm)
        val list = CaptureSignalRules.cells(listOf(a, b, c, a))
        assertEquals(listOf("nr", "lte"), list?.map { it.type })
        assertNull(CaptureSignalRules.cells(listOf(null)))
    }
}
