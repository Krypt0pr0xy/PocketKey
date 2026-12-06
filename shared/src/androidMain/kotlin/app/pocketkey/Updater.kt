package app.pocketkey

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/** Selbst-Update aus dem Branch "apk": version.json ist Ed25519-signiert, die APK per SHA-256 geprüft. */
object Updater {
    data class Release(val versionCode: Long, val buildId: Long, val versionName: String, val commit: String, val sha256: String, val url: String)

    private fun installedCode(ctx: Context): Long = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode }.getOrDefault(0L)

    private fun installedBuildId(ctx: Context): Long = runCatching {
        @Suppress("DEPRECATION")
        val ai = ctx.packageManager.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA)
        ai.metaData?.get("pocketkey.buildId")?.toString()?.toLong() ?: 0L
    }.getOrDefault(0L)

    suspend fun check(ctx: Context): Release? = withContext(Dispatchers.IO) {
        val j = Json.parseToJsonElement(UpdateSig.fetchVerified()).jsonObject
        fun s(k: String) = j[k]?.jsonPrimitive?.content ?: ""
        val r = Release(j["versionCode"]?.jsonPrimitive?.longOrNull ?: 0, j["buildId"]?.jsonPrimitive?.longOrNull ?: 0, s("versionName"), s("commit"), s("sha256"), s("url"))
        if (!r.url.startsWith("https://") || r.sha256.length != 64) error("Ungültige Update-Angaben")
        val code = installedCode(ctx)
        if (r.versionCode > code || (r.versionCode == code && r.buildId > installedBuildId(ctx))) r else null
    }

    suspend fun download(ctx: Context, r: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "PocketKey.apk")
        UpdateSig.download(r.url, r.sha256, out, progress)
        out
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        @Suppress("DEPRECATION")
        ctx.startActivity(Intent(Intent.ACTION_INSTALL_PACKAGE).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
