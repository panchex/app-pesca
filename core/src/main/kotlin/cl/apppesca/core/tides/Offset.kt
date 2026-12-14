package cl.apppesca.core.tides

import kotlinx.serialization.Serializable

/**
 * Marea por coordenada: desfase de hora y de altura respecto a una estación calibrada.
 * h_spot(t) = media + factor·(h_ref(t − Δt) − media) + desplazamiento
 */
@Serializable
data class TideOffset(
    /** minutos: positivo = la marea del spot ocurre después que en la estación */
    val timeMinutes: Double = 0.0,
    /** factor sobre la amplitud (1 = igual) */
    val heightFactor: Double = 1.0,
    /** metros sumados a la altura */
    val heightOffsetM: Double = 0.0,
) {
    val isIdentity: Boolean get() = timeMinutes == 0.0 && heightFactor == 1.0 && heightOffsetM == 0.0

    /** Suma dos desfases (por ejemplo, el de un punto secundario y el ajuste manual del usuario). */
    operator fun plus(b: TideOffset) = TideOffset(
        timeMinutes = timeMinutes + b.timeMinutes,
        heightFactor = heightFactor * b.heightFactor,
        heightOffsetM = heightOffsetM * b.heightFactor + b.heightOffsetM,
    )

    companion object {
        val NONE = TideOffset()
    }
}

fun TideCurve.withOffset(o: TideOffset): TideCurve {
    if (o.isIdentity) return this
    require(o.heightFactor > 0) { "heightFactor debe ser positivo" }
    val base = this
    val dt = Math.round(o.timeMinutes * TideTime.MS_PER_MINUTE)
    val m = base.meanM
    return object : TideCurve {
        override val meanM = m + o.heightOffsetM
        override fun heightAt(ms: Long) = m + o.heightFactor * (base.heightAt(ms - dt) - m) + o.heightOffsetM
        override fun rateAt(ms: Long) = o.heightFactor * base.rateAt(ms - dt)
    }
}
