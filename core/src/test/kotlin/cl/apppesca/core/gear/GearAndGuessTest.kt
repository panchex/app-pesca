package cl.apppesca.core.gear

import cl.apppesca.core.catches.CatchRules
import cl.apppesca.core.maps.Bbox
import cl.apppesca.core.maps.ZoneLocator
import cl.apppesca.core.maps.ZoneProvince
import cl.apppesca.core.maps.ZoneRegion
import cl.apppesca.core.maps.ZonesFile
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.GearKind
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.Trip
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.MapWater
import cl.apppesca.core.spots.SpotGuesser
import cl.apppesca.core.spots.SpotReason
import cl.apppesca.core.spots.ValidationException
import cl.apppesca.core.spots.WaterGuesser
import cl.apppesca.core.trips.TripRules
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Datos SINTÉTICOS de prueba (EJEMPLO, NO REAL). */
class GearAndGuessTest {
    private fun piece(id: String, kind: GearKind, name: String = id) = Lure(id, name, createdAt = 0, kind = kind)
    private val rod = piece("c1", GearKind.CANA, "Caña 2,1 m")
    private val reel = piece("r1", GearKind.CARRETE, "Carrete 3000")
    private val line = piece("l1", GearKind.LINEA, "Trenzado 20 lb")
    private val line2 = piece("l2", GearKind.LINEA, "Mono 12 lb")
    private val base = listOf(rod, reel, line, line2)

    @Test fun `conjunto sin nombre se llama cana mas carrete y exige ambas piezas`() {
        val set = GearRules.create(GearInput(GearKind.CONJUNTO, "", rodId = "c1", reelId = "r1", lineId = "l1"), "s1", 5, base)
        assertEquals("Caña 2,1 m + Carrete 3000", set.name)
        assertEquals(GearKind.CONJUNTO, set.kind)
        val e = assertFailsWith<ValidationException> { GearRules.create(GearInput(GearKind.CONJUNTO, "x", rodId = "c1", reelId = "c1"), "s2", 5, base) }
        assertEquals("gear_error_carrete", e.messageKey)
    }

    @Test fun `senuelo guarda tipo y subtipo, una cana no`() {
        val l = GearRules.create(GearInput(GearKind.SENUELO, " Rapala ", type = "Pez artificial", subtype = "Flotante", weightG = 7.0), "x", 1, base)
        assertEquals("Rapala", l.name); assertEquals("Flotante", l.subtype)
        val c = GearRules.create(GearInput(GearKind.CANA, "Caña", type = "Pez artificial", brand = " Marca "), "y", 1, base)
        assertNull(c.type); assertEquals("Marca", c.brand)
        assertTrue(LureTypes.subtypes("cuchara").isNotEmpty())
    }

    @Test fun `elegir conjunto toma cana y carrete y la linea suelta manda`() {
        val set = GearRules.create(GearInput(GearKind.CONJUNTO, "Lago", rodId = "c1", reelId = "r1", lineId = "l1"), "s1", 5, base)
        val all = base + set
        val g = GearRules.choose(all, "s1", null, null, null)
        assertEquals(listOf("c1", "r1", "l1"), listOf(g.rodId, g.reelId, g.lineId))
        assertEquals("Trenzado 20 lb", g.line)
        assertEquals("l2", GearRules.choose(all, "s1", null, null, "l2").lineId)
        val loose = GearRules.choose(all, null, "c1", null, null)
        assertNull(loose.setId); assertEquals("Caña 2,1 m", loose.rod); assertNull(loose.reel)
    }

    @Test fun `borrar pieza ajusta los conjuntos`() {
        val set = GearRules.create(GearInput(GearKind.CONJUNTO, "", rodId = "c1", reelId = "r1", lineId = "l1"), "s1", 5, base)
        val (upd, rem) = GearRules.afterDelete(base + set, "l1")
        assertNull(upd.single().lineId); assertTrue(rem.isEmpty())
        assertEquals(listOf("s1"), GearRules.afterDelete(base + set, "r1").second)
    }

    @Test fun `equipo viejo sin kind se lee como senuelo y la captura recuerda el equipo`() {
        val old = Json { ignoreUnknownKeys = true }.decodeFromString(Lure.serializer(), """{"id":"a","name":"Cuchara","createdAt":1}""")
        assertEquals(GearKind.SENUELO, old.kind)
        val k = Catch("k", time = 1, timeSource = TimeSource.AHORA, createdAt = 1, setId = "s1", rodId = "c1", reelId = "r1")
        val lu = CatchRules.lastUsedAfter(null, k)
        assertEquals("s1", lu.setId)
        val k2 = Catch("k2", time = 2, timeSource = TimeSource.AHORA, createdAt = 2)
        assertEquals("s1", CatchRules.lastUsedAfter(lu, k2).setId)
    }

    private fun spot(id: String, lat: Double, lon: Double) = Spot(id, id, lat, lon, WaterType.MAR, createdAt = 0, updatedAt = 0)
    private val spots = listOf(spot("a", -41.50, -72.90), spot("b", -41.30, -72.80))

    @Test fun `spot propuesto por foto, luego gps, luego viaje en curso`() {
        val now = 1_000_000_000L
        val trip = Trip("t", "b", departure = now - 3_600_000, createdAt = 0)
        val photo = SpotGuesser.suggest(spots, listOf(trip), now, here = -41.30 to -72.80, photo = -41.501 to -72.901)
        assertEquals("a", photo?.spotId); assertEquals(SpotReason.FOTO, photo?.reason)
        assertEquals(SpotReason.GPS, SpotGuesser.suggest(spots, listOf(trip), now, here = -41.301 to -72.80)?.reason)
        val byTrip = SpotGuesser.suggest(spots, listOf(trip), now, here = -30.0 to -71.0)
        assertEquals("b", byTrip?.spotId); assertEquals(SpotReason.VIAJE, byTrip?.reason)
        assertNull(SpotGuesser.suggest(spots, listOf(trip.copy(departure = now + 10 * 3_600_000)), now))
    }

    @Test fun `tipo de agua desde el mapa`() {
        assertEquals(WaterType.MAR, WaterGuesser.suggest(listOf(listOf(MapWater("ocean"))))?.type)
        // Punto exacto en tierra: gana el primer anillo con agua; la etiqueta solo da el nombre.
        val lake = WaterGuesser.suggest(listOf(listOf(MapWater("grass")), listOf(MapWater("lake"), MapWater("lake", "Lago Ejemplo", label = true))))
        assertEquals(WaterType.LAGO, lake?.type); assertEquals("Lago Ejemplo", lake?.name)
        assertEquals(WaterType.RIO, WaterGuesser.suggest(listOf(emptyList(), listOf(MapWater("river", "Río Ejemplo"))))?.type)
        assertEquals(WaterType.MAR, WaterGuesser.suggest(listOf(listOf(MapWater("river"), MapWater("ocean"))))?.type)
        assertNull(WaterGuesser.suggest(listOf(listOf(MapWater("lake", label = true)))))
    }

    @Test fun `region y provincia por contorno y por rectangulo`() {
        val sq = { s: Double, w: Double, n: Double, e: Double -> listOf(listOf(w, s), listOf(e, s), listOf(e, n), listOf(w, n), listOf(w, s)) }
        val sur = ZoneRegion(
            "r1", "Región Sur", "CL-ZZ", Bbox(-44.0, -75.0, -40.0, -71.0),
            listOf(ZoneProvince("p1", "Provincia A", Bbox(-42.0, -75.0, -40.0, -71.0), listOf(sq(-42.0, -75.0, -40.0, -71.0))),
                ZoneProvince("p2", "Provincia B", Bbox(-44.0, -75.0, -42.0, -71.0))),
            listOf(sq(-44.0, -75.0, -40.0, -71.0)),
        )
        // La región Norte tiene un rectángulo que se cruza con el de Sur, pero sin contorno.
        val norte = ZoneRegion("r2", "Región Norte", "CL-YY", Bbox(-41.0, -74.0, -36.0, -70.0))
        val f = ZonesFile(regions = listOf(norte, sur))
        val g = assertNotNull(ZoneLocator.locate(f, -40.5, -72.0))
        assertEquals("CL-ZZ", g.region.ref); assertEquals("Provincia A", g.province?.name); assertTrue(g.exact)
        val b = assertNotNull(ZoneLocator.locate(f, -43.0, -72.0))
        assertEquals("Provincia B", b.province?.name); assertFalse(b.exact)
        assertEquals("CL-YY", ZoneLocator.locate(f, -37.0, -72.0)?.region?.ref)
        assertNull(ZoneLocator.locate(f, -10.0, -72.0))
    }

    @Test fun `encuentro antes de la salida`() {
        val dep = 100 * 3_600_000L
        assertEquals((dep - 3_600_000L) to "Plaza", TripRules.meeting(dep, dep - 3_600_000L, " Plaza "))
        assertEquals(null to null, TripRules.meeting(dep, null, " "))
        assertFailsWith<ValidationException> { TripRules.meeting(dep, dep + 1, null) }
        assertFailsWith<ValidationException> { TripRules.meeting(dep, dep - 13 * 3_600_000L, null) }
    }
}
