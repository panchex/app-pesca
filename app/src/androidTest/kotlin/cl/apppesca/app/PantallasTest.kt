package cl.apppesca.app

import android.graphics.Bitmap
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.FishingType
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Pantallas de muestra de la app real, para diseñar material (por ejemplo una animación) coherente con la APK.
 * No es una prueba de aceptación: cada paso que falla queda anotado en errores.txt y el recorrido sigue.
 *
 * Recorrido: el pescador abre el mapa, marca el spot donde está, toma la foto, guarda la captura,
 * la ve en el detalle y la comparte. Todos los datos son de EJEMPLO, NO REALES (spots y capturas inventados).
 * Se corre con tools/pantallas/correr.sh dentro de un emulador (workflow "pantallas").
 */
@RunWith(AndroidJUnit4::class)
class PantallasTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val app = ApplicationProvider.getApplicationContext<PescaApp>()
    private val out = File(app.getExternalFilesDir(null), "pantallas")

    @Before
    fun preparar() = runBlocking {
        out.deleteRecursively(); out.mkdirs()
        val c = app.container
        c.settings.acceptNotices()
        c.settings.setTheme("claro")
        c.settings.setOnlineMap(true)
        c.whatsNew.markSeen()
        val ahora = System.currentTimeMillis()
        val dia = 24L * 3600_000
        // EJEMPLO, NO REAL: spots y capturas inventados para que las pantallas no salgan vacías.
        val spots = listOf(
            Spot("ej-faro", "Roquerío del faro", -41.4895, -72.8870, WaterType.MAR, createdAt = ahora - 30 * dia, updatedAt = ahora - 30 * dia, fishingType = FishingType.MAR_ROCA),
            Spot("ej-playa", "Playa larga", -41.4840, -72.9010, WaterType.MAR, createdAt = ahora - 20 * dia, updatedAt = ahora - 20 * dia, fishingType = FishingType.MAR_PLAYA),
            Spot("ej-muelle", "Muelle viejo", -41.4935, -72.8790, WaterType.MAR, createdAt = ahora - 10 * dia, updatedAt = ahora - 10 * dia, fishingType = FishingType.MAR_ROCA),
            Spot("ej-rio", "Desembocadura", -41.4790, -72.8930, WaterType.RIO, createdAt = ahora - 5 * dia, updatedAt = ahora - 5 * dia, fishingType = FishingType.RIO),
        )
        spots.forEach { c.repo.saveSpot(it) }
        listOf(
            Catch("ej-c1", "ej-faro", ahora - 3 * dia, TimeSource.AHORA, speciesId = "robalo", lengthCm = 41.0, weightKg = 0.9, createdAt = ahora - 3 * dia),
            Catch("ej-c2", "ej-playa", ahora - 8 * dia, TimeSource.AHORA, speciesId = "corvina", lengthCm = 55.0, createdAt = ahora - 8 * dia),
            Catch("ej-c3", "ej-muelle", ahora - 12 * dia, TimeSource.AHORA, speciesId = "pejerrey-de-mar", lengthCm = 28.0, createdAt = ahora - 12 * dia),
        ).forEach { c.repo.saveCatch(it) }
    }

    @Test
    fun recorrido() {
        ActivityScenario.launch(MainActivity::class.java).use {
            esperar(By.text("Hoy"), 30_000)
            pausa(4000)
            foto("00-hoy")

            paso("01-mapa") {
                click(By.text("Mapa"))
                pausa(6000)
                // Centra el mapa en la ubicación del emulador (adb emu geo fix), junto a los spots de ejemplo.
                click(By.desc("Mi ubicación"))
                pausa(8000)
                foto("01-mapa")
            }
            paso("02-marcar-spot") {
                // Mantener presionado en el mapa abre "Nuevo spot" en ese punto.
                val x = device.displayWidth / 2
                val y = device.displayHeight * 2 / 5
                device.swipe(x, y, x, y, 300)
                esperar(By.text("Guardar spot"), 15_000)
                pausa(2000)
                device.findObjects(By.clazz("android.widget.EditText")).firstOrNull()?.text = "Mi roquerío"
                pausa(1500)
                foto("02-marcar-spot")
                click(By.text("Guardar spot"))
                pausa(5000)
                foto("03-mapa-spot-nuevo")
            }
            paso("04-nueva-captura") {
                if (device.findObject(By.text("Nueva captura")) == null) click(By.text("Mapa"))
                click(By.text("Nueva captura"))
                esperar(By.text("Guardar captura"), 15_000)
                pausa(2000)
                foto("04-nueva-captura")
            }
            paso("05-camara") {
                click(By.text("Tomar foto"))
                pausa(6000)
                foto("05-camara")
                click(By.desc("Tomar foto"))
                esperar(By.text("Guardar captura"), 20_000)
                pausa(3000)
            }
            paso("06-captura-con-foto") {
                click(By.text("Róbalo"))
                repeat(5) { device.findObject(By.desc("Sumar 1 cm"))?.click(); pausa(200) }
                pausa(1500)
                foto("06-captura-con-foto")
                val x = device.displayWidth / 2
                device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 4, 30)
                pausa(1500)
                foto("07-captura-mas-abajo")
                click(By.text("Guardar captura"))
                pausa(4000)
            }
            paso("08-capturas") {
                click(By.text("Capturas"))
                pausa(3000)
                foto("08-capturas")
                // La recién guardada queda primera en la lista.
                (device.wait(Until.findObjects(By.text("Róbalo")), 10_000) ?: emptyList()).firstOrNull()?.click() ?: error("sin capturas")
                esperar(By.desc("Compartir"), 10_000)
                pausa(3000)
                foto("09-detalle-captura")
            }
            paso("10-compartir") {
                click(By.desc("Compartir"))
                pausa(6000)
                foto("10-compartir")
                // La tarjeta que se manda al contacto, tal como la genera la app.
                File(app.cacheDir, "share").listFiles()?.maxByOrNull { it.lastModified() }?.copyTo(File(out, "11-tarjeta-compartida.jpg"), overwrite = true)
                device.pressBack()
                pausa(2000)
            }
            paso("12-spots") {
                device.pressBack()
                pausa(1500)
                click(By.text("Spots"))
                pausa(3000)
                foto("12-spots")
                click(By.text("Roquerío del faro"))
                pausa(5000)
                foto("13-spot-detalle")
            }
        }
    }

    private fun paso(nombre: String, f: () -> Unit) {
        runCatching(f).onFailure {
            Log.e(TAG, "falló $nombre", it)
            File(out, "errores.txt").appendText("$nombre: $it\n")
            foto("$nombre-ERROR")
        }
    }

    private fun esperar(sel: BySelector, ms: Long): UiObject2 = device.wait(Until.findObject(sel), ms) ?: error("no apareció $sel")

    private fun click(sel: BySelector, ms: Long = 10_000) = esperar(sel, ms).click()

    private fun pausa(ms: Long) = Thread.sleep(ms)

    private fun foto(nombre: String) {
        val bmp: Bitmap = inst.uiAutomation.takeScreenshot() ?: return
        File(out, "$nombre.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i(TAG, "pantalla $nombre")
    }

    private companion object { const val TAG = "AppPescaPantallas" }
}
