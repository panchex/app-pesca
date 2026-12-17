package cl.apppesca.core.species

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LenientBooleanTest {
    @Serializable
    data class Box(@Serializable(with = LenientBoolean::class) val v: Boolean? = null)

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test fun `acepta booleanos y texto de la planilla`() {
        assertEquals(true, json.decodeFromString<Box>("""{"v":true}""").v)
        assertEquals(false, json.decodeFromString<Box>("""{"v":false}""").v)
        assertEquals(true, json.decodeFromString<Box>("""{"v":"Sí"}""").v)
        assertEquals(true, json.decodeFromString<Box>("""{"v":"si"}""").v)
        assertEquals(false, json.decodeFromString<Box>("""{"v":"No"}""").v)
        assertNull(json.decodeFromString<Box>("""{"v":""}""").v)
        assertNull(json.decodeFromString<Box>("""{"v":"quizás"}""").v)
        assertNull(json.decodeFromString<Box>("""{"v":null}""").v)
        assertNull(json.decodeFromString<Box>("""{}""").v)
    }

    @Test fun `ida y vuelta`() {
        assertEquals("""{"v":true}""", json.encodeToString(Box.serializer(), Box(true)))
        assertEquals(Box(false), json.decodeFromString<Box>(json.encodeToString(Box.serializer(), Box(false))))
    }
}
