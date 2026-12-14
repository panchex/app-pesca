package cl.apppesca.core.species

import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.TextNorm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Catálogo de especies (RF-6). Empaquetado en la app. Lista inicial POR VALIDAR por el dueño. */
@Serializable
data class SpeciesPhoto(val url: String, val license: String, val author: String, val sourceUrl: String)

@Serializable
data class Species(
    val id: String,
    val scientificName: String,
    val commonName: String,
    val aliases: List<String> = emptyList(),
    val englishName: String? = null,
    val waters: List<WaterType> = emptyList(),
    val latMin: Double? = null,
    val latMax: Double? = null,
    /** solo licencia libre con autor y enlace; vacío si no hay */
    val photo: SpeciesPhoto? = null,
    val status: String = "por-validar",
)

@Serializable
data class SpeciesCatalog(val status: String, val label: String, val note: String? = null, val species: List<Species>) {
    companion object {
        const val OTHER_ID = "otro"
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String) = json.decodeFromString(serializer(), text)
    }

    fun get(id: String?): Species? = species.firstOrNull { it.id == id }

    /** Especies probables primero según la latitud del GPS (RF-6.2). Sin rango no se puede filtrar. */
    fun forLatitude(lat: Double?, waterType: WaterType? = null): Pair<List<Species>, List<Species>> {
        val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es"))
        val byName = Comparator<Species> { a, b -> collator.compare(a.commonName, b.commonName) }
        val probable = species.filter { s ->
            (waterType == null || waterType in s.waters) && lat != null && s.latMin != null && s.latMax != null &&
                lat in minOf(s.latMin, s.latMax)..maxOf(s.latMin, s.latMax)
        }.sortedWith(byName)
        val others = species.filter { it !in probable }.sortedWith(byName)
        return probable to others
    }

    fun search(q: String): List<Species> {
        val n = TextNorm.norm(q)
        if (n.isEmpty()) return species
        return species.filter { s -> (listOf(s.commonName, s.scientificName, s.englishName.orEmpty()) + s.aliases).any { TextNorm.norm(it).contains(n) } }
    }
}
