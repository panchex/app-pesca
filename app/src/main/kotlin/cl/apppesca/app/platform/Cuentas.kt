package cl.apppesca.app.platform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import cl.apppesca.app.BuildConfig
import cl.apppesca.core.cuenta.ApiResult
import cl.apppesca.core.cuenta.CapturaSubida
import cl.apppesca.core.cuenta.Cuenta
import cl.apppesca.core.cuenta.CuentaApi
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Sesión con el servidor propio: inicio de sesión con Google (Credential Manager), token guardado cifrado
 * con una llave del Android Keystore, y las llamadas de cuenta, fichas y capturas subidas.
 */
class Cuentas(context: Context, http: HttpClient) {
    private val app = context.applicationContext
    val api = CuentaApi(http, BuildConfig.UPDATE_BASE_URL, "app-pesca/${BuildConfig.VERSION_NAME}")
    private val vault = TokenVault(app)
    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = app.getSharedPreferences("cuenta", Context.MODE_PRIVATE)

    private val _cuenta = MutableStateFlow(prefs.getString(KEY_CUENTA, null)?.let { runCatching { json.decodeFromString(Cuenta.serializer(), it) }.getOrNull() }
        ?.takeIf { vault.leer() != null })
    /** La cuenta con sesión abierta (la última conocida, aunque no haya red). null = sin sesión. */
    val cuenta: StateFlow<Cuenta?> = _cuenta.asStateFlow()

    val servidorConfigurado get() = api.configurada

    fun token(): String? = vault.leer()

    /** Abre el selector de cuentas de Google y crea la sesión en el servidor. Devuelve el error para mostrar, o null. */
    suspend fun entrar(context: Context): String? {
        if (!api.configurada) return "Esta versión no tiene servidor configurado"
        val activity = context.findActivity() ?: return "No se pudo abrir el inicio de sesión"
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.ifBlank {
            when (val r = api.googleClientId()) {
                is ApiResult.Ok -> r.value ?: return "El inicio de sesión con Google aún no está configurado en el servidor"
                is ApiResult.Error -> return r.mensaje
            }
        }
        val idToken = try {
            val opt = GetSignInWithGoogleOption.Builder(clientId).build()
            val req = GetCredentialRequest.Builder().addCredentialOption(opt).build()
            val res = CredentialManager.create(activity).getCredential(activity, req)
            val c = res.credential
            if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleIdTokenCredential.createFrom(c.data).idToken
            } else return "Google devolvió una credencial que no se esperaba"
        } catch (e: GetCredentialCancellationException) {
            return null
        } catch (e: NoCredentialException) {
            return "No hay una cuenta de Google en el teléfono"
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Credential Manager: ${e.type} ${e.message}")
            return "Google no dejó iniciar sesión (${e.message ?: e.type})"
        }
        return when (val r = api.entrarConGoogle(idToken, "${Build.MANUFACTURER} ${Build.MODEL}".take(80))) {
            is ApiResult.Ok -> { guardar(r.value.token, r.value.cuenta); null }
            is ApiResult.Error -> r.mensaje
        }
    }

    /** Relee la cuenta (por si cambió el rol). Si el servidor dice que la sesión ya no vale, la cierra aquí. */
    suspend fun refrescar() {
        val t = token() ?: return
        when (val r = api.cuenta(t)) {
            is ApiResult.Ok -> guardar(t, r.value)
            is ApiResult.Error -> if (r.sinSesion) olvidar()
        }
    }

    suspend fun salir() {
        token()?.let { api.salir(it) }
        olvidar()
    }

    /** Ejecuta una llamada con la sesión; si el servidor responde 401, cierra la sesión local. */
    suspend fun <T> conSesion(f: suspend CuentaApi.(String) -> ApiResult<T>): ApiResult<T> {
        val t = token() ?: return ApiResult.Error(401, "sin_sesion", "Entra con tu cuenta en Más › Cuenta")
        val r = api.f(t)
        if (r is ApiResult.Error && r.sinSesion) olvidar()
        return r
    }

    /** Sube una captura sin coordenadas, sin spot y sin notas, con su foto (ya guardada sin EXIF). */
    suspend fun subirCaptura(id: String, especie: String?, largoCm: Double?, pesoKg: Double?, fechaMs: Long, foto: File?): ApiResult<Unit> {
        val bytes = foto?.takeIf { it.isFile }?.let { withContext(Dispatchers.IO) { it.readBytes() } }
        val c = CapturaSubida(
            id = id,
            especie = especie,
            largoCm = largoCm,
            pesoG = pesoKg?.let { (it * 1000).toInt() }?.takeIf { it > 0 },
            fecha = Instant.ofEpochMilli(fechaMs).toString(),
        )
        return conSesion { subirCaptura(it, c, bytes) }
    }

    private fun guardar(token: String, c: Cuenta) {
        vault.guardar(token)
        prefs.edit().putString(KEY_CUENTA, json.encodeToString(Cuenta.serializer(), c)).apply()
        _cuenta.value = c
    }

    private fun olvidar() {
        vault.borrar()
        prefs.edit().remove(KEY_CUENTA).apply()
        _cuenta.value = null
    }

    private companion object {
        const val TAG = "AppPescaCuenta"
        const val KEY_CUENTA = "cuenta"
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Token de sesión cifrado con AES-GCM; la llave vive en el Android Keystore y no sale del teléfono. */
private class TokenVault(context: Context) {
    private val prefs = context.getSharedPreferences("cuenta_token", Context.MODE_PRIVATE)

    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey()
    }

    fun guardar(token: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave()) }
        val dato = c.doFinal(token.toByteArray())
        prefs.edit()
            .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
            .putString("dato", Base64.encodeToString(dato, Base64.NO_WRAP))
            .apply()
    }

    fun leer(): String? = runCatching {
        val iv = Base64.decode(prefs.getString("iv", null) ?: return null, Base64.NO_WRAP)
        val dato = Base64.decode(prefs.getString("dato", null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(dato))
    }.getOrNull()

    fun borrar() { prefs.edit().clear().apply() }

    private companion object { const val ALIAS = "app-pesca-sesion" }
}
