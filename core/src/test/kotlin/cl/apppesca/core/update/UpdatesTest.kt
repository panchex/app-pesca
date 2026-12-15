package cl.apppesca.core.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {
    private val repo = GithubRepo("dueno", "app-pesca")
    private val app = "cl.apppesca.app"

    // Datos de prueba sintéticos (no es una release real).
    private fun manifest(tag: String = "v0.2.0", code: Long = 2_000L, id: String = app, sha: String = "a".repeat(64), apk: String = "app-pesca-v0.2.0.apk") =
        UpdateManifest(UpdateManifest.SCHEMA, id, code, tag.removePrefix("v"), tag, apk, sha)

    @Test fun `codigo de version desde el tag`() {
        assertEquals(1_000L, VersionCode.fromTag("v0.1.0"))
        assertEquals(2_000L, VersionCode.fromTag("0.2.0"))
        assertEquals(1_002_003L, VersionCode.fromTag("v1.2.3"))
        assertTrue(VersionCode.fromTag("v1.10.0")!! > VersionCode.fromTag("v1.9.99")!!)
        assertNull(VersionCode.fromTag("v1.2"))
        assertNull(VersionCode.fromTag("v1.2.3-beta"))
        assertNull(VersionCode.fromTag("latest"))
    }

    @Test fun `repo owner y nombre`() {
        assertEquals(repo, GithubRepo.parse("dueno/app-pesca"))
        assertEquals(repo, GithubRepo.parse("https://github.com/dueno/app-pesca.git"))
        assertNull(GithubRepo.parse(""))
        assertNull(GithubRepo.parse(null))
        assertNull(GithubRepo.parse("dueno"))
        assertNull(GithubRepo.parse("dueno/app/otra"))
        assertNull(GithubRepo.parse("../app"))
        assertNull(GithubRepo.parse("due no/app"))
        assertEquals("https://github.com/dueno/app-pesca/releases/latest/download/update.json", repo.manifestUrl)
    }

    @Test fun `version mayor ofrece actualizar`() {
        val d = UpdatePolicy.decide(repo, app, 1_000, manifest())
        assertIs<UpdateDecision.Available>(d)
        assertEquals("https://github.com/dueno/app-pesca/releases/download/v0.2.0/app-pesca-v0.2.0.apk", d.apkUrl)
        assertTrue(UpdatePolicy.isAllowedApkUrl(repo, d.apkUrl))
    }

    @Test fun `misma version o anterior no ofrece nada`() {
        assertIs<UpdateDecision.UpToDate>(UpdatePolicy.decide(repo, app, 2_000, manifest()))
        assertIs<UpdateDecision.UpToDate>(UpdatePolicy.decide(repo, app, 3_000, manifest()))
    }

    @Test fun `sin repo configurado esta apagado`() {
        assertIs<UpdateDecision.UpToDate>(UpdatePolicy.decide(null, app, 1, manifest()))
    }

    @Test fun `manifiestos sospechosos se rechazan`() {
        assertIs<UpdateDecision.Rejected>(UpdatePolicy.decide(repo, app, 1, manifest(id = "otra.app")))
        assertIs<UpdateDecision.Rejected>(UpdatePolicy.decide(repo, app, 1, manifest(sha = "xyz")))
        assertIs<UpdateDecision.Rejected>(UpdatePolicy.decide(repo, app, 1, manifest(apk = "../evil.apk")))
        assertIs<UpdateDecision.Rejected>(UpdatePolicy.decide(repo, app, 1, manifest(code = 9_999_999)))
        assertIs<UpdateDecision.Rejected>(UpdatePolicy.decide(repo, app, 1, manifest(tag = "nightly")))
        assertIs<UpdateDecision.Rejected>(UpdatePolicy.decide(repo, app, 1, manifest().copy(schema = "otro")))
    }

    @Test fun `solo se descarga desde releases del mismo repo`() {
        assertFalse(UpdatePolicy.isAllowedApkUrl(repo, "http://github.com/dueno/app-pesca/releases/download/v1.0.0/a.apk"))
        assertFalse(UpdatePolicy.isAllowedApkUrl(repo, "https://github.com/otro/app-pesca/releases/download/v1.0.0/a.apk"))
        assertFalse(UpdatePolicy.isAllowedApkUrl(repo, "https://evil.com/dueno/app-pesca/releases/download/v1.0.0/a.apk"))
        assertFalse(UpdatePolicy.isAllowedApkUrl(repo, "https://github.com/dueno/app-pesca/releases/download/../../x.apk"))
        assertFalse(UpdatePolicy.isAllowedApkUrl(repo, "https://github.com/dueno/app-pesca/releases/download/v1/a.apk?x=1"))
    }

    @Test fun `revision como maximo cada N horas`() {
        val h = 3_600_000L
        assertTrue(UpdatePolicy.isCheckDue(null, 10 * h, 6))
        assertFalse(UpdatePolicy.isCheckDue(5 * h, 10 * h, 6))
        assertTrue(UpdatePolicy.isCheckDue(4 * h, 10 * h, 6))
        assertTrue(UpdatePolicy.isCheckDue(20 * h, 10 * h, 6)) // reloj hacia atrás
    }

    @Test fun `sha256 del archivo descargado`() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(abc, Sha256.hex("abc".byteInputStream()))
        assertTrue(Sha256.matches("abc".byteInputStream(), abc.uppercase()))
        assertFalse(Sha256.matches("abd".byteInputStream(), abc))
    }

    @Test fun `fuente GitHub lee update json y tolera fallas`() = runTest {
        val body = """{"schema":"app-pesca/update-v1","applicationId":"cl.apppesca.app","versionCode":2000,
            "versionName":"0.2.0","tag":"v0.2.0","apk":"app-pesca-v0.2.0.apk","sha256":"${"b".repeat(64)}","extra":1}"""
        var url = ""
        val ok = HttpClient(MockEngine { r -> url = r.url.toString(); respond(body) })
        val m = GithubReleaseSource(ok, repo).latest()
        assertEquals(repo.manifestUrl, url)
        assertEquals(2_000L, m?.versionCode)

        val notFound = HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) })
        assertNull(GithubReleaseSource(notFound, repo).latest())
        val garbage = HttpClient(MockEngine { respond("<html>") })
        assertNull(GithubReleaseSource(garbage, repo).latest())
    }

    @Test fun `canal debug lee la pre-release debug-latest`() = runTest {
        assertEquals("https://github.com/dueno/app-pesca/releases/download/debug-latest/update.json", repo.manifestUrl(UpdateChannel.DEBUG))
        assertEquals(repo.manifestUrl, repo.manifestUrl(UpdateChannel.STABLE))
        var url = ""
        val c = HttpClient(MockEngine { r -> url = r.url.toString(); respond("", HttpStatusCode.NotFound) })
        GithubReleaseSource(c, repo, UpdateChannel.DEBUG).latest()
        assertEquals(repo.manifestUrl(UpdateChannel.DEBUG), url)
        // El APK de la pre-release pasa la misma regla de URL.
        assertTrue(UpdatePolicy.isAllowedApkUrl(repo, repo.assetUrl(UpdateChannel.DEBUG_TAG, "app-pesca-debug.apk")))
    }

    @Test fun `config trae la seccion de actualizaciones`() {
        val c = cl.apppesca.core.config.AppConfig.load()
        assertTrue(c.updates.enabled)
        assertEquals(6, c.updates.checkIntervalHours)
    }
}
