package cl.apppesca.core.cuenta

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CuentaApiTest {
    private val jsonH = headersOf(HttpHeaders.ContentType, "application/json")
    private val vistas = mutableListOf<Pair<HttpRequestData, String>>()

    private fun api(base: String? = "https://pesca.example.cl", h: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        CuentaApi(HttpClient(MockEngine { req ->
            vistas += req to String(req.body.toByteArray())
            h(req)
        }) { expectSuccess = false }, base)

    @Test fun `entrar con Google manda el idToken y devuelve la sesion con rol`() = runTest {
        val a = api { respond("""{"token":"t0k","expiraEn":"2027-01-17T00:00:00Z","cuenta":{"id":"c1","email":"a@b.cl","nombre":"Ana","rol":"mod","extra":1}}""", HttpStatusCode.OK, jsonH) }
        val r = a.entrarConGoogle("id.tok.en", "Pixel")
        assertIs<ApiResult.Ok<Sesion>>(r)
        assertEquals(Rol.MOD, r.value.cuenta.rol)
        assertTrue(r.value.cuenta.rol.puedeModerar)
        assertFalse(r.value.cuenta.rol.puedeAdministrar)
        val (req, cuerpo) = vistas.single()
        assertEquals("https://pesca.example.cl/api/v1/auth/google", req.url.toString())
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("""{"idToken":"id.tok.en","dispositivo":"Pixel"}""", cuerpo)
    }

    @Test fun `el ID de cliente web sale del servidor`() = runTest {
        val a = api { respond("""{"googleClientId":"123-abc.apps.googleusercontent.com"}""", HttpStatusCode.OK, jsonH) }
        assertEquals(ApiResult.Ok("123-abc.apps.googleusercontent.com"), a.googleClientId())
        val b = api { respond("""{"googleClientId":null}""", HttpStatusCode.OK, jsonH) }
        assertEquals(ApiResult.Ok(null), b.googleClientId())
    }

    @Test fun `el error del servidor llega con su codigo y mensaje`() = runTest {
        val a = api { respond("""{"error":{"codigo":"sin_configurar","mensaje":"Falta configurar"}}""", HttpStatusCode.ServiceUnavailable, jsonH) }
        val r = a.entrarConGoogle("x", null)
        assertEquals(ApiResult.Error(503, "sin_configurar", "Falta configurar"), r)
    }

    @Test fun `sin sesion es 401 y lleva el token Bearer`() = runTest {
        val a = api { respond("nada", HttpStatusCode.Unauthorized) }
        val r = a.cuenta("abc")
        assertIs<ApiResult.Error>(r)
        assertTrue(r.sinSesion)
        assertEquals("Bearer abc", vistas.single().first.headers["Authorization"])
    }

    @Test fun `subir captura manda datos sin coordenadas y luego la foto`() = runTest {
        val a = api { respond("{}", HttpStatusCode.OK, jsonH) }
        val foto = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2)
        val r = a.subirCaptura("t", CapturaSubida("123e4567-e89b-12d3-a456-426614174000", "Rollizo", 32.5, 410, "2026-12-18T12:00:00Z"), foto)
        assertIs<ApiResult.Ok<Unit>>(r)
        assertEquals(2, vistas.size)
        val (meta, cuerpo) = vistas[0]
        assertEquals("/api/v1/capturas", meta.url.encodedPath)
        assertFalse(cuerpo.contains("lat") || cuerpo.contains("lon") || cuerpo.contains("spot"))
        val (f, _) = vistas[1]
        assertEquals(HttpMethod.Put, f.method)
        assertEquals("/api/v1/capturas/123e4567-e89b-12d3-a456-426614174000/foto", f.url.encodedPath)
        assertEquals("image/jpeg", f.body.contentType.toString())
    }

    @Test fun `si falla la captura no se sube la foto`() = runTest {
        val a = api { respond("""{"error":{"codigo":"validacion","mensaje":"Fecha inválida"}}""", HttpStatusCode.BadRequest, jsonH) }
        val r = a.subirCaptura("t", CapturaSubida("id-1", fecha = "x"), byteArrayOf(1))
        assertEquals("validacion", (r as ApiResult.Error).codigo)
        assertEquals(1, vistas.size)
    }

    @Test fun `listas de solicitudes y cambio de rol`() = runTest {
        val a = api { req ->
            if (req.url.encodedPath.endsWith("/rol")) respond("""{"id":"c2","rol":"mod"}""", HttpStatusCode.OK, jsonH)
            else respond("""{"items":[{"id":"s1","especie":"Rollizo","estado":"pendiente","creadaEn":"2026-12-18T00:00:00Z","autor":"Ana"}]}""", HttpStatusCode.OK, jsonH)
        }
        val l = a.solicitudes("t", todas = true)
        assertEquals("Rollizo", (l as ApiResult.Ok).value.single().especie)
        assertEquals("todas=1", vistas[0].first.url.encodedQuery)
        assertIs<ApiResult.Ok<Unit>>(a.cambiarRol("t", "c2", Rol.MOD))
        assertEquals("""{"rol":"mod"}""", vistas[1].second)
    }

    @Test fun `sin servidor configurado no intenta la red`() = runTest {
        val a = api(base = "") { error("no debería llamar") }
        assertFalse(a.configurada)
        assertEquals("sin_servidor", (a.cuenta("t") as ApiResult.Error).codigo)
        val b = api(base = "http://inseguro.cl") { error("no debería llamar") }
        assertFalse(b.configurada)
    }

    @Test fun `sin red da un error legible`() = runTest {
        val a = api { throw java.io.IOException("caído") }
        val r = a.cuenta("t") as ApiResult.Error
        assertEquals(0, r.http)
        assertEquals("sin_red", r.codigo)
    }

    @Test fun `un id raro no arma una ruta`() = runTest {
        val a = api { respond("{}", HttpStatusCode.OK, jsonH) }
        kotlin.test.assertFailsWith<IllegalArgumentException> { a.borrarCaptura("t", "../admin") }
    }
}
