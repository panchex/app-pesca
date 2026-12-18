package cl.apppesca.core.species

import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.TextNorm
import cl.apppesca.core.update.HttpsBase
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

/**
 * Catálogo de especies (RF-6). Viene embebido en la app y, cuando el servidor tenga una versión vigente,
 * se reemplaza por esa (ver [cl.apppesca.core.datos.DataClient]). Nada de esto es normativa.
 */
@Serializable
data class SpeciesPhoto(
    /** ruta relativa al servidor ("/datos/especies/fotos/<id>.jpg") o URL https completa */
    val url: String,
    /** exactamente CC0, CC BY o CC BY-SA */
    val license: String,
    val author: String,
    val sourceUrl: String,
    val licenseDetail: String? = null,
    val licenseUrl: String? = null,
    val title: String? = null,
    val origin: String? = null,
) {
    val licenseOk: Boolean get() = license in FREE_LICENSES
    /** Texto obligatorio junto a la foto: autor y licencia (con versión si viene). */
    val credit: String get() = "Foto: $author · ${licenseDetail?.takeIf { it.isNotBlank() } ?: license}"

    /** URL absoluta de la foto, solo si es del mismo servidor (o https propia) y con licencia libre. */
    fun resolve(base: String?): String? {
        if (!licenseOk) return null
        val u = url.trim()
        return if (u.startsWith("/")) {
            val b = HttpsBase.normalize(base) ?: return null
            if (!u.startsWith("/datos/") || u.contains("..") || u.contains("?") || u.contains("#")) null else b + u
        } else runCatching {
            val p = URI(u)
            if (p.scheme == "https" && p.host != null && p.userInfo == null) u else null
        }.getOrNull()
    }

    companion object { val FREE_LICENSES = setOf("CC0", "CC BY", "CC BY-SA") }
}

/**
 * Sí/no que tolera texto: el catálogo del servidor trae `endemica` como texto de la planilla del MMA
 * ("Sí", "No", ""). true/false, "sí"/"si"/"s"/"yes", "no"/"n"; cualquier otra cosa queda en null en vez de
 * botar el catálogo entero.
 */
object LenientBoolean : KSerializer<Boolean?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("cl.apppesca.LenientBoolean", PrimitiveKind.BOOLEAN).nullable

    fun of(raw: String?): Boolean? = when (raw?.let { TextNorm.norm(it) }) {
        "true", "si", "s", "yes", "1" -> true
        "false", "no", "n", "0" -> false
        else -> null
    }

    override fun deserialize(decoder: Decoder): Boolean? {
        val jd = decoder as? JsonDecoder ?: return decoder.decodeBoolean()
        val e = jd.decodeJsonElement()
        return (e as? JsonPrimitive)?.contentOrNull?.let(::of)
    }

    override fun serialize(encoder: Encoder, value: Boolean?) {
        if (value == null) encoder.encodeNull() else encoder.encodeBoolean(value)
    }
}

@Serializable
data class IucnStatus(val categoria: String? = null, val nombre: String? = null, val fuente: String? = null)

@Serializable
data class RceStatus(
    val categoria: String? = null,
    val nombre: String? = null,
    val proceso: String? = null,
    val decreto: String? = null,
    val criterio: String? = null,
    @Serializable(with = LenientBoolean::class) val endemica: Boolean? = null,
    val distribucion: String? = null,
    val fuente: String? = null,
    val fuenteUrl: String? = null,
)

/** Veda extractiva: captura y tenencia prohibidas. */
@Serializable
data class SpeciesBan(
    val norma: String? = null,
    val desde: String? = null,
    val hasta: String? = null,
    val vigente: Boolean? = null,
    val alcance: String? = null,
    val fuenteUrl: String? = null,
) {
    /** Vigente si el servidor lo dice y la fecha cae entre desde y hasta (cuando vienen). */
    fun activeOn(isoDate: String): Boolean {
        if (vigente == false) return false
        val d = isoDate.take(10)
        if (desde != null && d < desde.take(10)) return false
        if (hasta != null && d > hasta.take(10)) return false
        return true
    }
}

@Serializable
data class Conservation(
    val texto: String? = null,
    val iucn: IucnStatus? = null,
    val rce: RceStatus? = null,
    val veda: SpeciesBan? = null,
)

/** Acepta el formato nuevo (objeto) y el antiguo (texto suelto, que pasa a `texto`). */
object ConservationSerializer : JsonTransformingSerializer<Conservation>(Conservation.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonPrimitive) buildJsonObject { put("texto", element) } else element
}

/** Ambiente de una especie. "estuario" no es un tipo de spot: cuenta para mar y para río. */
@Serializable
enum class SpeciesWater { mar, lago, rio, estuario }

/** Ignora ambientes desconocidos en vez de romper todo el catálogo. */
object SpeciesWatersSerializer : KSerializer<List<SpeciesWater>> by ListSerializer(SpeciesWater.serializer()) {
    private val inner = ListSerializer(SpeciesWater.serializer())
    override fun deserialize(decoder: Decoder): List<SpeciesWater> {
        val jd = decoder as? JsonDecoder ?: return inner.deserialize(decoder)
        val arr = jd.decodeJsonElement() as? JsonArray ?: return emptyList()
        return arr.mapNotNull { e -> (e as? JsonPrimitive)?.contentOrNull?.let { s -> SpeciesWater.entries.firstOrNull { it.name == s } } }
    }
}

@Serializable
data class Species(
    val id: String,
    val scientificName: String,
    val commonName: String,
    val aliases: List<String> = emptyList(),
    val englishName: String? = null,
    val family: String? = null,
    @Serializable(with = SpeciesWatersSerializer::class)
    val waters: List<SpeciesWater> = emptyList(),
    /** puede ser null: sin rango la especie no se filtra por GPS */
    val latMin: Double? = null,
    val latMax: Double? = null,
    /** true = pocos registros: mostrar como "rango aproximado" */
    val estimated: Boolean = false,
    val distributionSource: String? = null,
    /** solo licencia libre con autor y enlace; null si no hay */
    val photo: SpeciesPhoto? = null,
    @Serializable(with = ConservationSerializer::class)
    val conservation: Conservation? = null,
    /** buscada por pescadores (no dice si es legal) */
    val recreational: Boolean? = null,
    val confidence: String? = null,
    val gbifRecords: Int? = null,
    val gbifRecordsCL: Int? = null,
    val verification: JsonObject? = null,
    val notes: String? = null,
    /** "por-validar" o "revision" */
    val status: String = "por-validar",
) {
    val hasRange: Boolean get() = latMin != null && latMax != null
    /** "revision": hay dudas en el nombre; nunca se muestra como verificada. */
    val underReview: Boolean get() = status == STATUS_REVISION
    val ban: SpeciesBan? get() = conservation?.veda
    /** Resultado de la verificación automática del nombre ("verificada", "revision"...), si viene. */
    val nameCheck: String? get() = (verification?.get("name") as? JsonPrimitive)?.contentOrNull

    fun livesIn(t: WaterType): Boolean = when (t) {
        WaterType.MAR -> SpeciesWater.mar in waters || SpeciesWater.estuario in waters
        WaterType.RIO -> SpeciesWater.rio in waters || SpeciesWater.estuario in waters
        WaterType.LAGO -> SpeciesWater.lago in waters
    }

    companion object { const val STATUS_REVISION = "revision" }
}

@Serializable
data class SpeciesCatalog(
    val status: String = "por-validar",
    val label: String = "",
    val note: String? = null,
    val generatedAt: String? = null,
    val sources: List<String> = emptyList(),
    val species: List<Species>,
) {
    companion object {
        const val OTHER_ID = "otro"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        fun parse(text: String) = json.decodeFromString(serializer(), text)

        /**
         * Lee un catálogo bajado del servidor sin perderlo entero por una especie mal escrita: cada especie se
         * lee por separado y la que no calza con el formato se omite ([Lenient.skipped] dice cuántas y por qué).
         * Una foto sin licencia libre se descarta (la especie queda, sin foto). Falla solo si no queda ninguna.
         */
        fun parseLenient(text: String): Lenient {
            val root = json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("el catálogo no es un objeto JSON")
            val arr = root["species"] as? JsonArray ?: throw IllegalArgumentException("falta species[]")
            val skipped = mutableListOf<String>()
            val seen = HashSet<String>()
            val list = arr.mapIndexedNotNull { i, el ->
                val id = ((el as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: "#$i"
                val sp = runCatching { json.decodeFromJsonElement(Species.serializer(), el) }
                    .getOrElse { e -> skipped += "$id: ${e.message?.lineSequence()?.firstOrNull()?.take(120)}"; return@mapIndexedNotNull null }
                when {
                    sp.id.isBlank() || sp.scientificName.isBlank() || sp.commonName.isBlank() -> { skipped += "$id: sin id o nombre"; null }
                    !seen.add(sp.id) -> { skipped += "$id: id repetido"; null }
                    sp.photo != null && !sp.photo.licenseOk -> sp.copy(photo = null)
                    else -> sp
                }
            }
            require(list.isNotEmpty()) { "catálogo vacío" + if (skipped.isEmpty()) "" else " (${skipped.first()})" }
            val header = buildJsonObject { root.forEach { (k, v) -> if (k != "species") put(k, v) }; put("species", JsonArray(emptyList())) }
            val c = runCatching { json.decodeFromJsonElement(serializer(), header) }.getOrElse { SpeciesCatalog(species = emptyList()) }
            return Lenient(c.copy(species = list), skipped)
        }

        /** Valida un catálogo bajado: al menos una especie válida. Ver [parseLenient]. */
        fun parseChecked(text: String): SpeciesCatalog = parseLenient(text).catalog
    }

    /** Catálogo leído con [parseLenient] y las especies que se omitieron (id: motivo). */
    data class Lenient(val catalog: SpeciesCatalog, val skipped: List<String>)

    fun get(id: String?): Species? = species.firstOrNull { it.id == id }

    /** Especies probables primero según la latitud del GPS (RF-6.2). Sin rango no se puede filtrar. */
    fun forLatitude(lat: Double?, waterType: WaterType? = null): Pair<List<Species>, List<Species>> {
        val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es"))
        val byName = Comparator<Species> { a, b -> collator.compare(a.commonName, b.commonName) }
        val probable = species.filter { s ->
            (waterType == null || s.livesIn(waterType)) && lat != null && s.latMin != null && s.latMax != null &&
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
