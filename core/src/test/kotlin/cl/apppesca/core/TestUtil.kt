package cl.apppesca.core

import java.io.File
import java.time.Instant

object TestUtil {
    fun resource(name: String): String =
        TestUtil::class.java.getResource("/$name")?.readText() ?: error("falta recurso de prueba $name")

    fun repoFile(path: String): String {
        val root = System.getProperty("repoRoot") ?: "../"
        return File(root, path).readText()
    }

    fun ms(iso: String): Long = Instant.parse(iso).toEpochMilli()
}
