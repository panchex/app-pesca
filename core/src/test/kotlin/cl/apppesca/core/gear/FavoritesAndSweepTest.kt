package cl.apppesca.core.gear

import cl.apppesca.core.catches.CatchInput
import cl.apppesca.core.catches.CatchRules
import cl.apppesca.core.catches.DiskFile
import cl.apppesca.core.catches.PhotoSweep
import cl.apppesca.core.model.FishingType
import cl.apppesca.core.model.GearKind
import cl.apppesca.core.model.Lure
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.BaseSpotsFile
import cl.apppesca.core.spots.SpotInput
import cl.apppesca.core.spots.SpotRules
import cl.apppesca.core.spots.ValidationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Datos SINTÉTICOS de prueba (EJEMPLO, NO REAL). */
class FavoritesAndSweepTest {
    private fun piece(id: String, kind: GearKind, name: String = id) = Lure(id, name, createdAt = 0, kind = kind)
    private val rod = piece("c1", GearKind.CANA)
    private val reel = piece("r1", GearKind.CARRETE)
    private val line = piece("l1", GearKind.LINEA)
    private val lure = piece("s1", GearKind.SENUELO)
    private val base = listOf(rod, reel, line, lure)

    private fun set(id: String, name: String, types: List<FishingType>, fav: Boolean = true) =
        GearRules.create(GearInput(GearKind.CONJUNTO, name, rodId = "c1", reelId = "r1", lureId = "s1", favorite = fav, fishingTypes = types), id, 1, base)

    @Test fun `conjunto guarda senuelo favorito y tipos de pesca`() {
        val s = set("e1", "Equipo corvinero", listOf(FishingType.MAR_PLAYA, FishingType.MAR_PLAYA, FishingType.MAR_ROCA))
        assertEquals("s1", s.lureId)
        assertTrue(s.favorite)
        assertEquals(listOf(FishingType.MAR_PLAYA, FishingType.MAR_ROCA), s.fishingTypes)
        assertFailsWith<ValidationException> {
            GearRules.create(GearInput(GearKind.CONJUNTO, "x", rodId = "c1", reelId = "r1", lureId = "l1"), "e2", 1, base)
        }
        // Una pieza suelta no guarda nada de conjunto.
        val p = GearRules.create(GearInput(GearKind.SENUELO, "Cuchara", lureId = "s1", favorite = true, fishingTypes = listOf(FishingType.RIO)), "s2", 1, base)
        assertNull(p.lureId); assertFalse(p.favorite); assertTrue(p.fishingTypes.isEmpty())
    }

    @Test fun `favorito se elige por tipo exacto, luego por agua, luego el general`() {
        val corvinero = set("e1", "Corvinero", listOf(FishingType.MAR_PLAYA))
        val bote = set("e2", "Bote", listOf(FishingType.MAR_BOTE))
        val general = set("e3", "Todo uso", emptyList())
        val noFav = set("e4", "Viejo", listOf(FishingType.RIO), fav = false)
        val all = base + listOf(corvinero, bote, general, noFav)
        assertEquals("e2", GearRules.favoriteFor(all, FishingType.MAR_BOTE, WaterType.MAR)?.id)
        // Mar roca: no hay uno exacto, sirve uno de mar (orden por nombre: "Bote" antes que "Corvinero").
        assertEquals("e2", GearRules.favoriteFor(all, FishingType.MAR_ROCA, WaterType.MAR)?.id)
        assertEquals("e3", GearRules.favoriteFor(all, FishingType.RIO, WaterType.RIO)?.id)
        assertEquals("e3", GearRules.favoriteFor(all, null, null)?.id)
        assertNull(GearRules.favoriteFor(base + noFav, FishingType.RIO, WaterType.RIO))
    }

    @Test fun `borrar el senuelo de un conjunto lo deja sin senuelo`() {
        val s = set("e1", "Corvinero", emptyList())
        val (update, remove) = GearRules.afterDelete(base + s, "s1")
        assertEquals(listOf("e1"), update.map { it.id })
        assertNull(update.single().lureId)
        assertTrue(remove.isEmpty())
    }

    @Test fun `tipo de pesca segun el agua`() {
        assertEquals(listOf(FishingType.MAR_PLAYA, FishingType.MAR_ROCA, FishingType.MAR_BOTE), FishingTypes.forWater(WaterType.MAR))
        assertEquals(FishingType.RIO, FishingTypes.suggest(WaterType.RIO))
        assertNull(FishingTypes.suggest(WaterType.LAGO))
        assertNull(FishingTypes.fit(FishingType.MAR_ROCA, WaterType.LAGO))
        assertEquals(FishingType.RIO, FishingTypes.fit(FishingType.MAR_ROCA, WaterType.RIO))
        assertEquals(FishingType.LAGO_ROCA, FishingTypes.fit(FishingType.LAGO_ROCA, WaterType.LAGO))
        val s = SpotRules.create(SpotInput("Lago X", -41.0, -72.0, WaterType.LAGO, fishingType = FishingType.MAR_BOTE), "p1", 1)
        assertNull(s.fishingType)
        val ok = SpotRules.create(SpotInput("Roca", -41.0, -73.0, WaterType.MAR, fishingType = FishingType.MAR_ROCA), "p2", 1)
        assertEquals(FishingType.MAR_ROCA, ok.fishingType)
    }

    @Test fun `valores del servidor se leen y uno desconocido queda sin indicar`() {
        val codec = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val spot = codec.decodeFromString(Spot.serializer(),
            """{"id":"a","name":"n","lat":-41.0,"lon":-73.0,"waterType":"mar","createdAt":1,"updatedAt":1,"fishingType":"mar_bote"}""")
        assertEquals(FishingType.MAR_BOTE, spot.fishingType)
        val odd = codec.decodeFromString(Spot.serializer(),
            """{"id":"a","name":"n","lat":-41.0,"lon":-73.0,"waterType":"mar","createdAt":1,"updatedAt":1,"fishingType":"kayak"}""")
        assertNull(odd.fishingType)
        val f = BaseSpotsFile.parse(
            """{"schema":"app-pesca/spots-base","schemaVersion":1,"status":"borrador","items":[
              {"id":"b1","name":"EJEMPLO, NO REAL","lat":-41.0,"lon":-73.0,"waterType":"mar","source":"x","validatedOn":"","fishingType":"mar_roca"},
              {"id":"b2","name":"EJEMPLO, NO REAL","lat":-41.0,"lon":-72.0,"waterType":"lago","source":"x","validatedOn":"","fishingType":null}]}""")
        assertEquals(listOf(FishingType.MAR_ROCA, null), f.items.map { it.fishingType })
    }

    @Test fun `la captura guarda el nombre del senuelo`() {
        val k = CatchRules.create(CatchInput(spotId = null, time = 1, timeSource = TimeSource.AHORA, speciesId = "x", lure = "  Cuchara 10 g "), "k1", 1)
        assertEquals("Cuchara 10 g", k.lure)
    }

    @Test fun `limpieza borra solo fotos sin fila y antiguas`() {
        val day = PhotoSweep.DAY_MS
        val now = 10 * day
        val files = listOf(DiskFile("a.jpg", 0), DiskFile("b.jpg", 0), DiskFile("c.jpg", now - 1000))
        assertEquals(listOf("b.jpg"), PhotoSweep.orphans(files, known = setOf("a.jpg"), now = now))
        assertEquals(listOf("a.jpg", "b.jpg"), PhotoSweep.stale(files, now))
        assertTrue(PhotoSweep.orphans(files, setOf("a.jpg", "b.jpg", "c.jpg"), now).isEmpty())
    }
}
