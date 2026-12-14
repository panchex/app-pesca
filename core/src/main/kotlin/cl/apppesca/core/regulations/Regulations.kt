package cl.apppesca.core.regulations

import cl.apppesca.core.model.WaterType
import cl.apppesca.core.spots.TextNorm
import cl.apppesca.core.time.ChileTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Normativa (RF-7, sección 5). La app muestra la regla con su fuente y su fecha y NUNCA decide si
 * se puede pescar. Una regla depende del tipo de agua, el nombre del cuerpo de agua, la especie y la fecha.
 */
@Serializable
enum class RuleKind {
    @SerialName("temporada") TEMPORADA,
    @SerialName("veda") VEDA,
    @SerialName("talla") TALLA,
    @SerialName("cuota") CUOTA,
    @SerialName("devolucion") DEVOLUCION,
    @SerialName("otra") OTRA,
}

@Serializable
data class Rule(
    val id: String,
    val waterType: WaterType,
    /** null = regla general del tipo de agua en la región */
    val bodyName: String? = null,
    val regionCode: String? = null,
    /** tramo, por ejemplo "desembocadura" */
    val section: String? = null,
    val speciesId: String? = null,
    val kind: RuleKind,
    /** "MM-DD" (cada año) o "YYYY-MM-DD" (fecha fija). Sin fechas = rige todo el año. */
    val from: String? = null,
    val to: String? = null,
    val minSizeCm: Double? = null,
    val dailyQuota: Int? = null,
    val text: String,
    val citation: String,
)

@Serializable
data class RegulationsSource(val name: String, val url: String, val sourceDate: String)

@Serializable
data class RegulationsMirror(
    val schema: String,
    val schemaVersion: Int,
    /** real | ejemplo */
    val status: String,
    val label: String? = null,
    val source: RegulationsSource,
    val rules: List<Rule>,
) {
    companion object {
        const val SCHEMA = "app-pesca/regulations"
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): RegulationsMirror {
            val m = json.decodeFromString(serializer(), text)
            require(m.schema == SCHEMA) { "schema inválido: ${m.schema}" }
            require(m.status == "real" || (m.label?.contains("NO REAL", true) ?: false)) {
                "una tabla no real debe llevar label \"EJEMPLO, NO REAL\""
            }
            LocalDate.parse(m.source.sourceDate)
            return m
        }
    }
}

data class RuleQuery(
    val waterType: WaterType,
    val bodyName: String? = null,
    val regionCode: String? = null,
    val speciesId: String? = null,
    val dateMs: Long,
)

data class RuleAnswer(
    val rules: List<Rule>,
    /** el cuerpo de agua no tiene filas propias: rige la regla general, y el aviso lo dice */
    val usedGeneral: Boolean,
    /** hay reglas por tramo (desembocadura): pedir al usuario confirmar el tipo de agua */
    val needsSectionConfirmation: Boolean,
    val sourceDate: String,
    val daysSinceSource: Long,
    /** datos viejos: se muestran en gris */
    val stale: Boolean,
    val isExample: Boolean,
)

class Regulations(private val time: ChileTime = ChileTime(), private val staleAfterDays: Int = 45) {

    /** ¿La fecha (en hora de Chile) cae dentro del rango? Maneja rangos que cruzan el año. */
    fun activeOn(from: String?, to: String?, dateMs: Long): Boolean {
        if (from.isNullOrEmpty() && to.isNullOrEmpty()) return true
        val ymd = time.ymd(dateMs)
        val md = ymd.substring(5)
        val f = from.orEmpty()
        val t = to.orEmpty()
        if (f.length == 10 || t.length == 10) return (f.isEmpty() || ymd >= f) && (t.isEmpty() || ymd <= t)
        if (f.isEmpty()) return md <= t
        if (t.isEmpty()) return md >= f
        return if (f <= t) md in f..t else md >= f || md <= t // cruza el año (noviembre a mayo)
    }

    fun query(q: RuleQuery, mirror: RegulationsMirror, nowMs: Long): RuleAnswer {
        val region = q.regionCode
        val candidates = mirror.rules.filter {
            it.waterType == q.waterType &&
                (it.regionCode == null || region == null || it.regionCode == region) &&
                (q.speciesId == null || it.speciesId == null || it.speciesId == q.speciesId)
        }
        val body = q.bodyName?.let(TextNorm::norm)
        val own = if (body != null) candidates.filter { it.bodyName != null && TextNorm.norm(it.bodyName) == body } else emptyList()
        val general = candidates.filter { it.bodyName == null }
        // en mar la regla es por especie y región: no hay cuerpo de agua
        val sea = q.waterType == WaterType.MAR
        val pool = when {
            sea -> general
            own.isNotEmpty() -> own + general.filter { g -> own.none { o -> o.kind == g.kind && o.speciesId == g.speciesId } }
            else -> general
        }
        val src = LocalDate.parse(mirror.source.sourceDate)
        val days = ChronoUnit.DAYS.between(src, time.localDate(nowMs))
        return RuleAnswer(
            rules = pool.filter { activeOn(it.from, it.to, q.dateMs) },
            usedGeneral = !sea && own.isEmpty(),
            needsSectionConfirmation = own.any { it.section != null },
            sourceDate = mirror.source.sourceDate,
            daysSinceSource = days,
            stale = days > staleAfterDays,
            isExample = mirror.status != "real",
        )
    }
}
