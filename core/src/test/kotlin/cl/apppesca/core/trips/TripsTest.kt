package cl.apppesca.core.trips

import cl.apppesca.core.TestUtil.ms
import cl.apppesca.core.model.Relation
import cl.apppesca.core.model.Shift
import cl.apppesca.core.model.Trip
import cl.apppesca.core.time.ChileTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripsTest {
    private val p = TripPlanner()
    private val t = ChileTime()

    @Test fun `aviso entre 24 y 36 h antes y fuera de horas de silencio`() {
        val dep = ms("2026-12-20T09:00:00Z")
        val at = assertNotNull(p.reminderTime(dep, ms("2026-12-14T12:00:00Z")))
        val hb = (dep - at) / 3_600_000.0
        assertTrue(hb in 24.0..36.0, "horas antes $hb")
        val h = t.localHour(at)
        assertTrue(h in 8 until 22, "hora local $h")
    }

    @Test fun `viaje pronto avisa ya y viaje pasado no avisa`() {
        val now = ms("2026-12-14T12:00:00Z")
        assertEquals(now + 60_000, p.reminderTime(ms("2026-12-14T20:00:00Z"), now))
        assertNull(p.reminderTime(ms("2026-12-14T10:00:00Z"), now))
    }

    @Test fun `turno, acompaniantes y gastos`() {
        assertEquals(Shift.DIA, p.suggestShift(ms("2026-12-20T09:00:00Z")))
        assertEquals("Tío", TripRules.companion("a", " Tío ", Relation.ADULTO).nickname)
        assertFails { TripRules.companion("b", " ", Relation.MENOR) }
        var trip = Trip("t", "s", 0, createdAt = 0)
        trip = TripRules.addExpense(trip, "e1", 12000.4, "bencina")
        trip = TripRules.addExpense(trip, "e2", 3500.0, "carnada")
        assertEquals(15500, TripRules.total(trip))
        assertFails { TripRules.addExpense(trip, "e3", -1.0, "x") }
    }
}
