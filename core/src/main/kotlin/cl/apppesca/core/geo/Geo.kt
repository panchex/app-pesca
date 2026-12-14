package cl.apppesca.core.geo

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
data class LatLon(val lat: Double, val lon: Double) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "Coordenada fuera de rango: $lat, $lon" }
    }
}

/** Rectángulo lat/lon (sin cruzar el antimeridiano, suficiente para Chile continental e insular cercano). */
@Serializable
data class BBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun contains(p: LatLon) = p.lat in south..north && p.lon in west..east
}

object Geo {
    private const val R_KM = 6371.0088

    /** Distancia de gran círculo en km (haversine). */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = PI / 180
        val dLat = (lat2 - lat1) * r
        val dLon = (lon2 - lon1) * r
        val a = sin(dLat / 2).let { it * it } + cos(lat1 * r) * cos(lat2 * r) * sin(dLon / 2).let { it * it }
        return 2 * R_KM * asin(min(1.0, sqrt(a)))
    }

    fun distanceKm(a: LatLon, b: LatLon) = distanceKm(a.lat, a.lon, b.lat, b.lon)

    /** Punto a una distancia (m) y rumbo (grados desde el norte) de otro. */
    fun destination(from: LatLon, distanceM: Double, bearingDeg: Double): LatLon {
        val r = PI / 180
        val d = distanceM / 1000.0 / R_KM
        val b = bearingDeg * r
        val lat1 = from.lat * r
        val lon1 = from.lon * r
        val lat2 = asin(sin(lat1) * cos(d) + cos(lat1) * sin(d) * cos(b))
        val lon2 = lon1 + atan2(sin(b) * sin(d) * cos(lat1), cos(d) - sin(lat1) * sin(lat2))
        return LatLon(lat2 / r, ((lon2 / r + 540) % 360) - 180)
    }

    /** Punto dentro de un anillo (lista de lon/lat), por cruce de rayos. */
    fun pointInRing(p: LatLon, ring: List<LatLon>): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[j]
            if ((a.lat > p.lat) != (b.lat > p.lat) &&
                p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon
            ) inside = !inside
            j = i
        }
        return inside
    }
}
