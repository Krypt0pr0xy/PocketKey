package app.pocketkey

import java.io.File
import java.util.jar.JarFile

/** PC-App: Version, Pfade, Neustart. */
object DesktopInfo {
    val os: String = System.getProperty("os.name").lowercase().let { if (it.contains("win")) "windows" else if (it.contains("mac")) "mac" else "linux" }
    val platform: String = when (os) { "windows" -> "Windows"; "mac" -> "macOS"; else -> "Linux" }

    val jar: File? = runCatching { File(DesktopInfo::class.java.protectionDomain.codeSource.location.toURI()) }.getOrNull()?.takeIf { it.isFile && it.name.endsWith(".jar") }

    private val manifest = runCatching { jar?.let { JarFile(it).use { j -> j.manifest?.mainAttributes } } }.getOrNull()
    val versionName: String = manifest?.getValue("PocketKey-Version") ?: "dev"
    val versionCode: Long = manifest?.getValue("PocketKey-Code")?.toLongOrNull() ?: 0
    val buildId: Long = manifest?.getValue("PocketKey-Build")?.toLongOrNull() ?: 0

    /** Datenordner: Windows %APPDATA%\PocketKey, Linux ~/.local/share/PocketKey. */
    val dataDir: File = (System.getProperty("pocketkey.data")?.let { File(it) } ?: when (os) {
        "windows" -> File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "PocketKey")
        "mac" -> File(System.getProperty("user.home"), "Library/Application Support/PocketKey")
        else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"), "PocketKey")
    }).apply {
        mkdirs()
        runCatching { java.nio.file.Files.setPosixFilePermissions(toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) }
    }

    val updateJar = File(dataDir, "app/PocketKey.jar")

    fun readJarVersion(f: File): Pair<Long, Long>? = runCatching {
        JarFile(f).use { j ->
            val m = j.manifest.mainAttributes
            m.getValue("PocketKey-Code").toLong() to (m.getValue("PocketKey-Build")?.toLongOrNull() ?: 0)
        }
    }.getOrNull()

    fun launch(f: File, args: Array<String> = emptyArray()) {
        val java = File(System.getProperty("java.home"), "bin/" + if (os == "windows") "javaw.exe" else "java").takeIf { it.exists() } ?: File(System.getProperty("java.home"), "bin/java")
        ProcessBuilder(listOf(java.absolutePath, "-jar", f.absolutePath) + args).inheritIO().start()
    }
}
