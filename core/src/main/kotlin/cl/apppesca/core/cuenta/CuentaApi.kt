package cl.apppesca.core.cuenta

import cl.apppesca.core.update.HttpsBase
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Rol de la cuenta en el servidor. Lo decide el servidor; la app solo muestra u oculta pantallas. */
@Serializable
enum class Rol {
    @SerialName("user") USER,
    @SerialName("mod") MOD,
    @SerialName("admin") ADMIN;

    val puedeModerar get() = this != USER
    val puedeAdministrar get() = this == ADMIN
    val clave get() = name.lowercase()
}

@Serializable
data class Cuenta(val id: String, val email: String? = null, val nombre: String? = null, val rol: Rol = Rol.USER)

@Serializable
data class Sesion(val token: String, val expiraEn: String, val cuenta: Cuenta)

@Serializable
data class SolicitudFicha(
    val id: String,
    val especie: String,
    val nota: String? = null,
    val estado: String,
    val creadaEn: String,
    val resueltaEn: String? = null,
    val autor: String? = null,
)

/** Lo que sale del teléfono al subir una captura: sin coordenadas, sin spot y sin notas. */
@Serializable
data class CapturaSubida(
    val id: String,
    val especie: String? = null,
    val largoCm: Double? = null,
    val pesoG: Int? = null,
    val fecha: String,
)

@Serializable
data class CapturaEnServidor(
    val id: String,
    val especie: String? = null,
    val largoCm: Double? = null,
    val pesoG: Int? = null,
    val fecha: String,
    val conFoto: Boolean = false,
    val autor: String? = null,
)

@Serializable
data class CuentaAdmin(val id: String, val email: String? = null, val nombre: String? = null, val rol: Rol = Rol.USER, val ultimoIngreso: String? = null)

@Serializable
private data class AuthConfig(val googleClientId: String? = null)

@Serializable
private data class Lista<T>(val items: List<T>)

/** Resultado de una llamada: el valor, o el error del servidor (o de red) listo para mostrar. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    /** http = 0 cuando no hubo respuesta (sin red, servidor caído, sin configurar). */
    data class Error(val http: Int, val codigo: String, val mensaje: String) : ApiResult<Nothing> {
        val sinSesion get() = http == 401
    }
}

/**
 * Cliente de /api/v1 del servidor propio (contrato en docs/server-cuentas.md). Adaptador único: si cambia
 * el backend, cambia solo esta clase. La sesión es un token opaco; la app lo guarda cifrado.
 */
class CuentaApi(private val http: HttpClient, baseUrl: String?, private val userAgent: String = "app-pesca") {
    private val base = HttpsBase.normalize(baseUrl)?.let { "$it/api/v1" }
    val configurada get() = base != null

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    suspend fun entrarConGoogle(idToken: String, dispositivo: String?): ApiResult<Sesion> =
        llamar(HttpMethod.Post, "/auth/google", null, Sesion.serializer()) {
            jsonBody(buildJsonObject { put("idToken", idToken); dispositivo?.let { put("dispositivo", it) } })
        }

    /** ID de cliente web de Google que publica el servidor (null = el servidor aún no lo tiene). */
    suspend fun googleClientId(): ApiResult<String?> =
        when (val r = llamar(HttpMethod.Get, "/auth/config", null, AuthConfig.serializer())) {
            is ApiResult.Ok -> ApiResult.Ok(r.value.googleClientId?.takeIf { it.isNotBlank() })
            is ApiResult.Error -> r
        }

    suspend fun salir(token: String): ApiResult<Unit> = llamar<Unit>(HttpMethod.Post, "/auth/salir", token, null)

    suspend fun cuenta(token: String): ApiResult<Cuenta> = llamar(HttpMethod.Get, "/cuenta", token, Cuenta.serializer())

    suspend fun solicitarFicha(token: String, especie: String, nota: String?): ApiResult<SolicitudFicha> =
        llamar(HttpMethod.Post, "/fichas/solicitudes", token, SolicitudFicha.serializer()) {
            jsonBody(buildJsonObject { put("especie", especie); nota?.takeIf { it.isNotBlank() }?.let { put("nota", it) } })
        }

    suspend fun solicitudes(token: String, todas: Boolean): ApiResult<List<SolicitudFicha>> =
        lista("/fichas/solicitudes${if (todas) "?todas=1" else ""}", token, SolicitudFicha.serializer())

    suspend fun resolverSolicitud(token: String, id: String, estado: String): ApiResult<SolicitudFicha> =
        llamar(HttpMethod.Patch, "/fichas/solicitudes/${seg(id)}", token, SolicitudFicha.serializer()) {
            jsonBody(buildJsonObject { put("estado", estado) })
        }

    suspend fun subirCaptura(token: String, c: CapturaSubida, fotoJpeg: ByteArray?): ApiResult<Unit> {
        val r = llamar<Unit>(HttpMethod.Post, "/capturas", token, null) {
            setBody(TextContent(json.encodeToString(CapturaSubida.serializer(), c), ContentType.Application.Json))
        }
        if (r !is ApiResult.Ok || fotoJpeg == null) return r
        return llamar(HttpMethod.Put, "/capturas/${seg(c.id)}/foto", token, null) {
            setBody(ByteArrayContent(fotoJpeg, ContentType.Image.JPEG))
        }
    }

    suspend fun capturas(token: String, todas: Boolean): ApiResult<List<CapturaEnServidor>> =
        lista("/capturas${if (todas) "?todas=1" else ""}", token, CapturaEnServidor.serializer())

    suspend fun fotoDeCaptura(token: String, id: String): ApiResult<ByteArray> {
        val b = base ?: return sinServidor
        return runCatching {
            val r = http.request("$b/capturas/${seg(id)}/foto") { method = HttpMethod.Get; comun(token) }
            if (r.status.isSuccess()) ApiResult.Ok(r.bodyAsBytes()) else error(r.status.value, r.bodyAsText())
        }.getOrElse { red(it) }
    }

    suspend fun borrarCaptura(token: String, id: String): ApiResult<Unit> = llamar(HttpMethod.Delete, "/capturas/${seg(id)}", token, null)

    suspend fun cuentasAdmin(token: String): ApiResult<List<CuentaAdmin>> = lista("/admin/cuentas", token, CuentaAdmin.serializer())

    suspend fun cambiarRol(token: String, id: String, rol: Rol): ApiResult<Unit> =
        llamar(HttpMethod.Put, "/admin/cuentas/${seg(id)}/rol", token, null) {
            jsonBody(buildJsonObject { put("rol", rol.clave) })
        }

    // ---

    private val sinServidor = ApiResult.Error(0, "sin_servidor", "Esta versión no tiene servidor configurado")

    private fun seg(id: String): String {
        require(Regex("^[A-Za-z0-9-]{1,64}$").matches(id)) { "id inválido" }
        return id
    }

    private fun HttpRequestBuilder.comun(token: String?) {
        header("User-Agent", userAgent)
        token?.let { header("Authorization", "Bearer $it") }
    }

    private fun HttpRequestBuilder.jsonBody(o: JsonObject) = setBody(TextContent(o.toString(), ContentType.Application.Json))

    private suspend fun <T> lista(path: String, token: String, item: KSerializer<T>): ApiResult<List<T>> =
        when (val r = llamar(HttpMethod.Get, path, token, Lista.serializer(item))) {
            is ApiResult.Ok -> ApiResult.Ok(r.value.items)
            is ApiResult.Error -> r
        }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> llamar(
        metodo: HttpMethod,
        path: String,
        token: String?,
        des: KSerializer<T>?,
        cuerpo: HttpRequestBuilder.() -> Unit = {},
    ): ApiResult<T> {
        val b = base ?: return sinServidor
        return runCatching {
            val r = http.request("$b$path") { method = metodo; comun(token); cuerpo() }
            val texto = r.bodyAsText()
            if (!r.status.isSuccess()) return error(r.status.value, texto)
            if (des == null) ApiResult.Ok(Unit as T) else ApiResult.Ok(json.decodeFromString(des, texto))
        }.getOrElse { red(it) }
    }

    private fun error(http: Int, texto: String): ApiResult.Error {
        val e = runCatching { json.parseToJsonElement(texto).jsonObject["error"]?.jsonObject }.getOrNull()
        val codigo = e?.get("codigo")?.jsonPrimitive?.content ?: "http_$http"
        val mensaje = e?.get("mensaje")?.jsonPrimitive?.content ?: when (http) {
            401 -> "Inicia sesión de nuevo"
            403 -> "No tienes permiso para esto"
            413 -> "La foto es muy grande"
            429 -> "Demasiados intentos, espera un minuto"
            in 500..599 -> "El servidor tuvo un problema (HTTP $http)"
            else -> "Error HTTP $http"
        }
        return ApiResult.Error(http, codigo, mensaje)
    }

    private fun red(t: Throwable): ApiResult.Error =
        if (t is kotlinx.coroutines.CancellationException) throw t
        else ApiResult.Error(0, "sin_red", "Sin conexión con el servidor (${t.javaClass.simpleName})")
}
