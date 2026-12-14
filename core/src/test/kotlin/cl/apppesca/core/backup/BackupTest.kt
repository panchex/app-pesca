package cl.apppesca.core.backup

import cl.apppesca.core.model.Catch
import cl.apppesca.core.model.PhotoMeta
import cl.apppesca.core.model.PhotoOwner
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.Spot
import cl.apppesca.core.model.TimeSource
import cl.apppesca.core.model.WaterType
import cl.apppesca.core.tides.TideOffset
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BackupTest {
    private val spot = Spot("s1", "Muelle", -41.47, -72.94, WaterType.MAR, tideManualOffset = TideOffset(10.0), createdAt = 1, updatedAt = 2)
    private val catch = Catch("c1", "s1", 100, TimeSource.EXIF, speciesId = "robalo", lengthCm = 40.0, photoId = "p1", createdAt = 100)
    private val photo = PhotoMeta("p1", PhotoOwner.CATCH, "c1", "p1.jpg", createdAt = 100)
    private val data = BackupData(exportedAt = 999, spots = listOf(spot), catches = listOf(catch), photos = listOf(photo), profile = Profile(exempt = true))

    @Test fun `ida y vuelta en zip con fotos`() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val out = ByteArrayOutputStream()
        BackupCodec.writeZip(data, out) { if (it == "p1.jpg") ByteArrayInputStream(bytes) else null }
        val saved = HashMap<String, ByteArray>()
        val back = BackupCodec.readZip(ByteArrayInputStream(out.toByteArray())) { n, s -> saved[n] = s.readBytes() }
        assertEquals(data, back)
        assertContentEquals(bytes, saved["p1.jpg"])
    }

    @Test fun `rechaza archivos ajenos, versiones nuevas y rutas peligrosas`() {
        assertFailsWith<BackupFormatException> { BackupCodec.decode("""{"hola":1}""") }
        assertFailsWith<BackupFormatException> { BackupCodec.decode(BackupCodec.encode(data).replace("app-pesca/backup", "otro")) }
        assertFailsWith<BackupFormatException> { BackupCodec.decode(BackupCodec.encode(data).replace("\"version\":1", "\"version\":99")) }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("data.json")); z.write(BackupCodec.encode(data).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("photos/../../evil.jpg")); z.write(1); z.closeEntry()
        }
        assertFailsWith<BackupFormatException> { BackupCodec.readZip(ByteArrayInputStream(out.toByteArray())) { _, _ -> } }
    }

    @Test fun `unir conserva lo local y reemplaza por id`() {
        val local = BackupData(exportedAt = 1, spots = listOf(spot, spot.copy(id = "s2")))
        val incoming = BackupData(exportedAt = 2, spots = listOf(spot.copy(name = "Nuevo")))
        val m = BackupCodec.merge(local, incoming, ImportMode.MERGE)
        assertEquals(listOf("Nuevo", "Muelle"), m.spots.map { it.name })
        assertEquals(1, BackupCodec.merge(local, incoming, ImportMode.REPLACE).spots.size)
    }
}
