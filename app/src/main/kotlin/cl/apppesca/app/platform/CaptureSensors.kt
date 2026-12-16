package cl.apppesca.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoTdscdma
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyManager
import cl.apppesca.core.model.CellSample
import androidx.core.content.ContextCompat
import cl.apppesca.core.catches.CaptureSignalRules
import cl.apppesca.core.catches.GnssReading
import cl.apppesca.core.catches.SatSample
import cl.apppesca.core.model.CaptureSignals
import com.scottyab.rootbeer.RootBeer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Ubicación simulada (apps de "GPS falso"). El modo desarrollador por sí solo no cuenta. */
fun Location.isSimulated(): Boolean =
    if (Build.VERSION.SDK_INT >= 31) isMock else @Suppress("DEPRECATION") isFromMockProvider

/**
 * Lee satélites GNSS y la ubicación del GPS solo mientras la captura o la cámara están abiertas.
 * Nada sale del teléfono: queda en la captura, en el dispositivo.
 */
class CaptureSensors(private val context: Context) {
    private val lm = context.getSystemService(LocationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var users = 0
    private var running = false
    @Volatile private var reading: GnssReading? = null
    @Volatile private var location: Location? = null
    private val captures = mutableMapOf<String, CaptureSignals>()
    private val _mock = MutableStateFlow(false)
    /** La última ubicación del GPS vino simulada. */
    val mockNow: StateFlow<Boolean> = _mock

    private val gnss = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val sats = (0 until status.satelliteCount).map { i -> SatSample(status.usedInFix(i), status.getCn0DbHz(i).toDouble()) }
            reading = GnssReading(sats, System.currentTimeMillis())
        }
    }
    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) { location = l; _mock.value = l.isSimulated() }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Solo para Android 9 o anterior")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }
    private val stopLater = Runnable { if (users == 0) stop() }

    private fun fine() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Empieza a leer (o sigue leyendo). Llamar en el hilo principal. */
    fun acquire() {
        users++
        main.removeCallbacks(stopLater)
        start()
    }

    /** Deja de leer unos segundos después, para no cortar entre la captura y la cámara. */
    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) main.postDelayed(stopLater, 15_000)
    }

    @SuppressLint("MissingPermission")
    private fun start() {
        if (running || lm == null || !fine()) return
        running = runCatching {
            lm.registerGnssStatusCallback(gnss, main)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000L, 0f, listener, Looper.getMainLooper())
            true
        }.getOrDefault(false)
    }

    private fun stop() {
        if (!running || lm == null) return
        runCatching { lm.unregisterGnssStatusCallback(gnss) }
        runCatching { lm.removeUpdates(listener) }
        running = false
    }

    /** Satélites, señal, precisión y si la ubicación vino simulada, ahora. Lecturas de más de 30 s no cuentan. */
    fun snapshot(now: Long = System.currentTimeMillis()): CaptureSignals {
        val r = reading?.takeIf { now - it.at <= 30_000 }
        val l = location?.takeIf { now - it.time <= 30_000 }
        val acc = l?.takeIf { it.hasAccuracy() }?.accuracy?.toDouble()
        return CaptureSignalRules.gnss(r, acc).copy(mockLocation = l?.isSimulated(), cells = cells())
    }

    /** Celdas móviles visibles (tipo, operador, id, área, señal). null sin permiso o sin cobertura. */
    @SuppressLint("MissingPermission")
    fun cells(): List<CellSample>? {
        if (!fine()) return null
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
        val all = runCatching { tm.allCellInfo }.getOrNull() ?: return null
        return CaptureSignalRules.cells(all.map { runCatching { cellOf(it) }.getOrNull() })
    }

    private fun legacy(x: Int) = x.takeIf { it != Int.MAX_VALUE }?.toString()

    @Suppress("DEPRECATION")
    private fun cellOf(ci: CellInfo): CellSample? {
        val reg = ci.isRegistered
        val new = Build.VERSION.SDK_INT >= 28
        return when {
            ci is CellInfoLte -> ci.cellIdentity.let { id ->
                CaptureSignalRules.cell("lte", if (new) id.mccString else legacy(id.mcc), if (new) id.mncString else legacy(id.mnc), id.ci.toLong(), id.tac, ci.cellSignalStrength.dbm, reg)
            }
            ci is CellInfoGsm -> ci.cellIdentity.let { id ->
                CaptureSignalRules.cell("gsm", if (new) id.mccString else legacy(id.mcc), if (new) id.mncString else legacy(id.mnc), id.cid.toLong(), id.lac, ci.cellSignalStrength.dbm, reg)
            }
            ci is CellInfoWcdma -> ci.cellIdentity.let { id ->
                CaptureSignalRules.cell("wcdma", if (new) id.mccString else legacy(id.mcc), if (new) id.mncString else legacy(id.mnc), id.cid.toLong(), id.lac, ci.cellSignalStrength.dbm, reg)
            }
            ci is CellInfoCdma -> ci.cellIdentity.let { id ->
                CaptureSignalRules.cell("cdma", null, null, id.basestationId.toLong(), id.networkId, ci.cellSignalStrength.dbm, reg)
            }
            Build.VERSION.SDK_INT >= 29 && ci is CellInfoNr -> (ci.cellIdentity as CellIdentityNr).let { id ->
                CaptureSignalRules.cell("nr", id.mccString, id.mncString, id.nci, id.tac, ci.cellSignalStrength.dbm, reg)
            }
            Build.VERSION.SDK_INT >= 29 && ci is CellInfoTdscdma -> ci.cellIdentity.let { id ->
                CaptureSignalRules.cell("tdscdma", id.mccString, id.mncString, id.cid.toLong(), id.lac, ci.cellSignalStrength.dbm, reg)
            }
            else -> null
        }
    }

    /** Guarda la lectura en el instante del disparo de la cámara de la app. */
    fun markCapture(path: String) { captures[path] = snapshot() }

    fun takeCapture(path: String): CaptureSignals? = captures.remove(path)

    private var rootCache: Boolean? = null

    /** Root detectado con RootBeer. [fresh] lo revisa de nuevo (al abrir la app). */
    suspend fun rooted(fresh: Boolean = false): Boolean? = (if (fresh) null else rootCache) ?: withContext(Dispatchers.IO) {
        runCatching { RootBeer(context).isRooted }.getOrNull()
    }.also { rootCache = it }
}
