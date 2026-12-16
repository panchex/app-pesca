package cl.apppesca.core.gear

import cl.apppesca.core.model.GearKind
import cl.apppesca.core.model.Lure
import cl.apppesca.core.spots.ValidationException

/**
 * Tipos de señuelo con sus subtipos, para la lista desplegable. Son categorías de uso común en la
 * pesca deportiva, no un catálogo de productos; siempre se puede escribir otro tipo a mano.
 */
object LureTypes {
    val all: List<Pair<String, List<String>>> = listOf(
        "Cuchara" to listOf("Ondulante", "Giratoria (spinner)", "Jig metálico"),
        "Pez artificial" to listOf("Flotante", "Hundimiento", "Suspendido", "Crankbait", "Jerkbait", "Paseante"),
        "Vinilo" to listOf("Shad", "Gusano", "Grub", "Camarón", "Calamar"),
        "Jig" to listOf("Cabeza plomada", "Metálico", "Pulpito"),
        "Superficie" to listOf("Popper", "Stickbait", "Rana"),
        "Mosca" to listOf("Seca", "Ninfa", "Streamer", "Ahogada"),
        "Spinnerbait" to emptyList(),
        "Cola de pato" to emptyList(),
    )

    fun subtypes(type: String?): List<String> = all.firstOrNull { it.first.equals(type?.trim(), ignoreCase = true) }?.second.orEmpty()
}

data class GearInput(
    val kind: GearKind,
    val name: String,
    val type: String? = null,
    val subtype: String? = null,
    val color: String? = null,
    val weightG: Double? = null,
    val quantity: Int? = null,
    val brand: String? = null,
    val spec: String? = null,
    val rodId: String? = null,
    val reelId: String? = null,
    val lineId: String? = null,
)

/** Lo que una captura guarda del equipo elegido. */
data class GearChoice(
    val setId: String? = null,
    val rodId: String? = null,
    val reelId: String? = null,
    val lineId: String? = null,
    val rod: String? = null,
    val reel: String? = null,
    val line: String? = null,
)

object GearRules {
    private fun clean(s: String?) = s?.trim()?.ifEmpty { null }
    private fun pos(n: Double?) = n?.takeIf { it.isFinite() && it > 0 }

    /**
     * Crea o edita una pieza. Un conjunto necesita una caña y un carrete que existan; si no tiene
     * nombre, se llama "caña + carrete".
     */
    fun create(input: GearInput, id: String, now: Long, all: List<Lure>, existing: Lure? = null): Lure {
        val byId = all.associateBy { it.id }
        var name = input.name.trim()
        if (input.kind == GearKind.CONJUNTO) {
            val rod = input.rodId?.let { byId[it] }?.takeIf { it.kind == GearKind.CANA }
                ?: throw ValidationException("rodId", "gear_error_cana")
            val reel = input.reelId?.let { byId[it] }?.takeIf { it.kind == GearKind.CARRETE }
                ?: throw ValidationException("reelId", "gear_error_carrete")
            if (input.lineId != null && byId[input.lineId]?.kind != GearKind.LINEA) throw ValidationException("lineId", "gear_error_linea")
            if (name.isEmpty()) name = "${rod.name} + ${reel.name}"
        }
        if (name.isEmpty()) throw ValidationException("name", "gear_error_nombre")
        val lure = input.kind == GearKind.SENUELO
        return Lure(
            id = id,
            name = name.take(80),
            type = if (lure) clean(input.type) else null,
            subtype = if (lure) clean(input.subtype) else null,
            color = if (lure) clean(input.color) else null,
            weightG = if (lure) pos(input.weightG) else null,
            quantity = input.quantity?.takeIf { lure && it >= 0 },
            brand = clean(input.brand),
            spec = clean(input.spec),
            kind = input.kind,
            rodId = if (input.kind == GearKind.CONJUNTO) input.rodId else null,
            reelId = if (input.kind == GearKind.CONJUNTO) input.reelId else null,
            lineId = if (input.kind == GearKind.CONJUNTO) input.lineId else null,
            createdAt = existing?.createdAt ?: now,
        )
    }

    fun ofKind(all: List<Lure>, kind: GearKind) = all.filter { it.kind == kind }.sortedBy { it.name.lowercase() }

    /**
     * Resuelve lo que se eligió en la captura. Con un conjunto, la caña y el carrete salen de él; la
     * línea elegida aparte manda sobre la del conjunto. Guarda los nombres para leer la captura aunque
     * después se borre la pieza.
     */
    fun choose(all: List<Lure>, setId: String?, rodId: String?, reelId: String?, lineId: String?): GearChoice {
        val byId = all.associateBy { it.id }
        val set = setId?.let { byId[it] }?.takeIf { it.kind == GearKind.CONJUNTO }
        val rod = (set?.rodId ?: rodId)?.let { byId[it] }?.takeIf { it.kind == GearKind.CANA }
        val reel = (set?.reelId ?: reelId)?.let { byId[it] }?.takeIf { it.kind == GearKind.CARRETE }
        val line = (lineId ?: set?.lineId)?.let { byId[it] }?.takeIf { it.kind == GearKind.LINEA }
        return GearChoice(set?.id, rod?.id, reel?.id, line?.id, rod?.name, reel?.name, line?.name)
    }

    /** Al borrar una pieza, los conjuntos que la usan quedan sin ella (o se borran si era caña o carrete). */
    fun afterDelete(all: List<Lure>, deletedId: String): Pair<List<Lure>, List<String>> {
        val update = mutableListOf<Lure>()
        val remove = mutableListOf<String>()
        all.filter { it.kind == GearKind.CONJUNTO }.forEach { s ->
            when (deletedId) {
                s.rodId, s.reelId -> remove += s.id
                s.lineId -> update += s.copy(lineId = null)
            }
        }
        return update to remove
    }
}

/** Capturas hechas con una pieza (o un conjunto) y en cuántos spots. */
data class GearStats(val item: Lure, val catches: List<cl.apppesca.core.model.Catch>, val spotIds: List<String>)

object GearStatsCalc {
    fun of(item: Lure, all: List<cl.apppesca.core.model.Catch>): GearStats {
        val id = item.id
        val cs = all.filter { k ->
            when (item.kind) {
                GearKind.SENUELO -> k.lureId == id
                GearKind.CANA -> k.rodId == id
                GearKind.CARRETE -> k.reelId == id
                GearKind.LINEA -> k.lineId == id
                GearKind.CONJUNTO -> k.setId == id
            }
        }.sortedByDescending { it.time }
        return GearStats(item, cs, cs.mapNotNull { it.spotId }.distinct())
    }
}
