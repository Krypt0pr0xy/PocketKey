package app.pocketkey

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.pocketkey.crypto.wipe
import app.pocketkey.platform.PlatformServices
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * Android-Plattformdienste.
 * Biometrie: Der Tresorschlüssel wird mit einem AES-256-GCM-Schlüssel im Android Keystore (TEE/StrongBox) verschlüsselt,
 * der nur nach starker biometrischer Prüfung nutzbar ist und bei neu eingerichteten Fingerabdrücken ungültig wird.
 */
class AndroidServices(private val ctx: Context) : PlatformServices {
    private var act = WeakReference<FragmentActivity>(null)
    private var secure = true
    private val seq = AtomicInteger()
    private val bioFile = File(ctx.noBackupFilesDir, "bio.bin")

    fun attach(a: FragmentActivity) { act = WeakReference(a); applySecure(a) }
    fun detach(a: FragmentActivity) { if (act.get() === a) act = WeakReference(null) }

    override val platform = "Android"
    override val versionName: String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

    // ---------- Zwischenablage ----------
    private val cm get() = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    override fun copy(text: String, sensitive: Boolean) {
        val clip = ClipData.newPlainText(if (sensitive) "PocketKey" else "Text", text)
        if (sensitive) clip.description.extras = PersistableBundle().apply {
            // Android 13+: keine Vorschau im Kopier-Hinweis, nicht in Tastatur-Vorschlägen
            putBoolean(if (Build.VERSION.SDK_INT >= 33) android.content.ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
    }

    override fun clearClipboardIf(text: String) {
        runCatching {
            // Im Hintergrund darf Android 10+ die Ablage nicht lesen (null) -> dann sicherheitshalber leeren
            val cur = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
            if (cur == null || cur == text) {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    override fun openUrl(url: String) {
        val u = Uri.parse(url)
        if (u.scheme != "https" && u.scheme != "http") return
        runCatching { (act.get() ?: ctx).startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ---------- Bildschirmschutz ----------
    override fun setSecureScreen(on: Boolean) { secure = on; act.get()?.let { a -> a.runOnUiThread { applySecure(a) } } }
    private fun applySecure(a: FragmentActivity) {
        if (secure) a.window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    // ---------- Biometrie ----------
    private val alias = "pocketkey.biometric.v1"

    override val canBiometric: Boolean
        get() = BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    override fun biometricEnrolled() = bioFile.exists() && runCatching { ks().containsAlias(alias) }.getOrDefault(false)

    override fun biometricClear() {
        runCatching { ks().deleteEntry(alias) }
        if (bioFile.exists()) { runCatching { bioFile.writeBytes(ByteArray(bioFile.length().toInt())) }; bioFile.delete() }
    }

    private fun ks() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun newKey(): SecretKey {
        val b = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        else @Suppress("DEPRECATION") b.setUserAuthenticationValidityDurationSeconds(-1)
        if (Build.VERSION.SDK_INT >= 28 && ctx.packageManager.hasSystemFeature("android.hardware.strongbox_keystore")) {
            runCatching {
                val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                g.init(b.setIsStrongBoxBacked(true).build()); return g.generateKey()
            }
            b.setIsStrongBoxBacked(false)
        }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(b.build())
        return g.generateKey()
    }

    private suspend fun prompt(cipher: Cipher, title: String): Cipher? = withContext(Dispatchers.Main) {
        val a = act.get() ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(r.cryptoObject?.cipher) }
                override fun onAuthenticationError(code: Int, msg: CharSequence) { if (cont.isActive) cont.resume(null) }
            })
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("PocketKey")
                .setNegativeButtonText("Master-Passwort").setAllowedAuthenticators(BIOMETRIC_STRONG).setConfirmationRequired(false).build()
            p.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            cont.invokeOnCancellation { runCatching { p.cancelAuthentication() } }
        }
    }

    override suspend fun biometricEnroll(masterKey: ByteArray): Boolean {
        biometricClear()
        val c = runCatching { Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, newKey()) } }.getOrElse { return false }
        val ok = prompt(c, "Fingerabdruck einrichten") ?: run { biometricClear(); return false }
        return runCatching {
            val ct = ok.doFinal(masterKey)
            val iv = ok.iv
            bioFile.writeBytes(byteArrayOf(iv.size.toByte()) + iv + ct)
            true
        }.getOrElse { biometricClear(); false }
    }

    override suspend fun biometricUnlock(): ByteArray? {
        if (!bioFile.exists()) return null
        val data = bioFile.readBytes()
        val n = data[0].toInt()
        if (n !in 12..16 || data.size < 1 + n + 16) { biometricClear(); return null }
        val iv = data.copyOfRange(1, 1 + n)
        val c = try {
            val key = ks().getKey(alias, null) as? SecretKey ?: run { biometricClear(); return null }
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        } catch (_: KeyPermanentlyInvalidatedException) {
            biometricClear(); return null   // neuer Fingerabdruck eingerichtet -> Master-Passwort nötig
        } catch (_: Exception) { return null }
        val ok = prompt(c, "Tresor entsperren") ?: return null
        return runCatching { ok.doFinal(data, 1 + n, data.size - 1 - n) }.getOrNull().also { data.wipe() }
    }

    // ---------- Activity-Ergebnisse (Dateien, QR) ----------
    private suspend fun <I, O> launch(contract: ActivityResultContract<I, O>, input: I): O? = withContext(Dispatchers.Main) {
        val a = act.get() ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            var l: androidx.activity.result.ActivityResultLauncher<I>? = null
            l = a.activityResultRegistry.register("pk-${seq.incrementAndGet()}", contract) { r ->
                l?.unregister(); if (cont.isActive) cont.resume(r)
            }
            cont.invokeOnCancellation { l.unregister() }
            runCatching { l.launch(input) }.onFailure { l.unregister(); if (cont.isActive) cont.resume(null) }
        }
    }

    override suspend fun openTextFile(): String? {
        val uri = launch(ActivityResultContracts.OpenDocument(), arrayOf("text/*", "application/octet-stream", "application/json", "*/*")) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { s ->
                    val b = s.readBytes(); if (b.size > 50 shl 20) null else b.decodeToString()
                }
            }.getOrNull()
        }
    }

    override suspend fun saveFile(suggestedName: String, bytes: ByteArray): Boolean {
        val uri = launch(ActivityResultContracts.CreateDocument("application/octet-stream"), suggestedName) ?: return false
        return withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null }.getOrDefault(false)
        }
    }

    override val canScanQr = true
    override suspend fun scanQr(): String? {
        val o = ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("QR-Code vom anderen Gerät scannen")
            .setBeepEnabled(false).setOrientationLocked(false)
        return launch(ScanContract(), o)?.contents
    }

    override fun qrMatrix(text: String) = qrMatrixJvm(text)
}
