package cl.apppesca.core.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseNotesTest {
    private val text = """
        {"schema":"app-pesca/novedades-v1","entries":[
          {"versionCode":100020,"versionName":"0.1.20-prueba","date":"2026-12-17","changes":["Ficha de especie","Aviso de veda"]},
          {"versionCode":100019,"versionName":"0.1.19-prueba","changes":[]},
          {"versionCode":100018,"versionName":"0.1.18-prueba","changes":["Marea por día"],"extra":1}
        ]}
    """.trimIndent()

    @Test fun `parsea y filtra desde la versión instalada`() {
        val n = assertNotNull(ReleaseNotes.parse(text))
        assertEquals(listOf(100020L, 100018L), n.since(100016).map { it.versionCode })
        assertEquals(listOf(100020L), n.since(100018).map { it.versionCode })
        assertTrue(n.since(100020).isEmpty())
        assertEquals("Aviso de veda", n.of(100020)?.changes?.last())
    }

    @Test fun `texto inválido da null`() {
        assertNull(ReleaseNotes.parse("no es json"))
    }

    @Test fun `manifiesto con historial y sin historial`() {
        val m = UpdateManifest.parse(
            """{"applicationId":"a","versionCode":100020,"versionName":"0.1.20","tag":"t","apk":"a.apk","sha256":"x",
               "notes":"- Ficha de especie\n- Aviso de veda","history":[
               {"versionCode":100020,"versionName":"0.1.20","changes":["Ficha de especie"]},
               {"versionCode":100018,"versionName":"0.1.18","changes":["Marea por día"]}]}""",
        )
        assertEquals(2, m.changesSince(100016).size)
        val sinHistoria = m.copy(history = emptyList())
        assertEquals(listOf("Ficha de especie", "Aviso de veda"), sinHistoria.changesSince(100016).single().changes)
        assertTrue(m.copy(history = emptyList(), notes = "").changesSince(1).isEmpty())
    }
}
