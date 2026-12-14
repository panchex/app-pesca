package cl.apppesca.core.tides

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Tablas de constituyentes exportadas desde UTide 0.4.0 (MIT) con tools/tides/export_constants.py. */
object Constituents {
    @Serializable
    data class ConstRow(
        val name: String,
        /** ciclos por hora */
        val freq: Double,
        val doodson: List<Double?>,
        val semi: Double? = null,
        val ishallow: Int? = null,
        val nshallow: Int? = null,
    )

    @Serializable
    data class Sat(
        val iconst: List<Int>,
        val deldood: List<List<Double>>,
        val phcorr: List<Double>,
        val amprat: List<Double>,
        val ilatfac: List<Int>,
    )

    @Serializable
    data class Shallow(val iconst: List<Int>, val iname: List<Int>, val coef: List<Double>)

    @Serializable
    data class Tables(val source: String, val const: List<ConstRow>, val sat: Sat, val shallow: Shallow)

    val tables: Tables by lazy {
        val text = Constituents::class.java.getResourceAsStream("/ut_constants.json")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("Falta el recurso ut_constants.json")
        Json { ignoreUnknownKeys = true }.decodeFromString(Tables.serializer(), text)
    }

    val rows: List<ConstRow> get() = tables.const
    val count: Int get() = tables.const.size

    private val index: Map<String, Int> by lazy {
        tables.const.withIndex().associate { (i, c) -> c.name.uppercase() to i }
    }

    fun indexOf(name: String): Int =
        index[name.uppercase()] ?: throw IllegalArgumentException("Constituyente desconocido: $name")

    fun has(name: String): Boolean = index.containsKey(name.uppercase())

    /** Índices (base 0) de los constituyentes de aguas someras, en el orden de UTide. */
    val shallowIndices: IntArray by lazy {
        tables.const.withIndex().filter { it.value.ishallow != null }.map { it.index }.toIntArray()
    }
}
