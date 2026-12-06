package app.pocketkey

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/** Selbst-Update der PC-App aus dem Branch "apk" (signierte version.json, gleiche wie Android). */
object DesktopUpdater {
    data class Release(val versionCode: Long, val buildId: Long, val versionName: String, val commit: String, val sha256: String, val url: String)

    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val j = Json.parseToJsonElement(UpdateSig.fetchVerified()).jsonObject
        val d = j["desktop"]?.jsonObject?.get(DesktopInfo.os)?.jsonObject ?: error("Keine PC-Version für ${DesktopInfo.platform}")
        val r = Release(
            j["versionCode"]!!.jsonPrimitive.longOrNull ?: 0, j["buildId"]?.jsonPrimitive?.longOrNull ?: 0,
            j["versionName"]!!.jsonPrimitive.content, j["commit"]?.jsonPrimitive?.content ?: "",
            d["sha256"]?.jsonPrimitive?.content ?: "", d["url"]!!.jsonPrimitive.content,
        )
        if (!r.url.startsWith("https://") || r.sha256.length != 64) error("Ungültige Update-Angaben")
        if (r.versionCode > DesktopInfo.versionCode || (r.versionCode == DesktopInfo.versionCode && r.buildId > DesktopInfo.buildId)) r else null
    }

    suspend fun download(r: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val out = DesktopInfo.updateJar.apply { parentFile.mkdirs() }
        UpdateSig.download(r.url, r.sha256, out, progress)
        out
    }
}
