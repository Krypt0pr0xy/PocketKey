@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package app.pocketkey

import app.pocketkey.platform.PlatformServices
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSBundle
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataWithBytes
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.stringWithContentsOfURL
import platform.Foundation.writeToURL
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthenticationWithBiometrics
import platform.Security.SecAccessControlCreateWithFlags
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAccessControlBiometryCurrentSet
import platform.Security.kSecAttrAccessControl
import platform.Security.kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecUseOperationPrompt
import platform.Security.kSecValueData
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIPasteboardOptionExpirationDate
import platform.UIKit.UIPasteboardOptionLocalOnly
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject
import kotlin.coroutines.resume

/**
 * iOS-Plattformdienste.
 * Face ID / Touch ID: Tresorschlüssel als Keychain-Eintrag mit Zugriffskontrolle „biometryCurrentSet“
 * (Secure Enclave, nur dieses Gerät, nur mit gesetztem Code, ungültig bei neuem Fingerabdruck/Gesicht).
 */
class IosServices : PlatformServices {
    var controller: UIViewController? = null
    override val platform = "iOS"
    override val versionName: String =
        (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String) ?: ""

    // ---------- Zwischenablage: nur lokal (kein Universal Clipboard), läuft nach 2 Minuten ab ----------
    override fun copy(text: String, sensitive: Boolean) {
        val pb = UIPasteboard.generalPasteboard
        val opts: Map<Any?, Any?> = if (sensitive) mapOf(UIPasteboardOptionLocalOnly to true, UIPasteboardOptionExpirationDate to NSDate.dateWithTimeIntervalSinceNow(120.0)) else emptyMap()
        pb.setItems(listOf(mapOf("public.utf8-plain-text" to text)), opts)
    }

    override fun clearClipboardIf(text: String) {
        val pb = UIPasteboard.generalPasteboard
        if (pb.string == null || pb.string == text) pb.setItems(emptyList<Any>(), emptyMap<Any?, Any?>())
    }

    override fun openUrl(url: String) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        val u = NSURL.URLWithString(url) ?: return
        UIApplication.sharedApplication.openURL(u, emptyMap<Any?, Any>(), null)
    }

    // ---------- Biometrie ----------
    private val service = "app.pocketkey.biometric"
    private val account = "vault-key"

    override val canBiometric: Boolean get() = LAContext().canEvaluatePolicy(LAPolicyDeviceOwnerAuthenticationWithBiometrics, null)

    private fun dict(vararg kv: Pair<CFStringRef?, CFTypeRef?>): CFMutableDictionaryRef? {
        val d = CFDictionaryCreateMutable(null, kv.size.convert(), kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        for ((k, v) in kv) CFDictionaryAddValue(d, k, v)
        return d
    }

    private inline fun <T> withCf(vararg objs: Any?, block: (List<CFTypeRef?>) -> T): T {
        val refs = objs.map { CFBridgingRetain(it) }
        try { return block(refs) } finally { refs.forEach { if (it != null) CFRelease(it) } }
    }

    override fun biometricClear() {
        withCf(service, account) { (s, a) ->
            val q = dict(kSecClass to kSecClassGenericPassword, kSecAttrService to s, kSecAttrAccount to a)
            SecItemDelete(q); CFRelease(q)
        }
    }

    override fun biometricEnrolled(): Boolean = enrolledFlag

    private var enrolledFlag = NSUserDefaults.standardUserDefaults.boolForKey("pk.bio")
        set(v) { field = v; NSUserDefaults.standardUserDefaults.setBool(v, "pk.bio") }

    override suspend fun biometricEnroll(masterKey: ByteArray): Boolean = withContext(Dispatchers.IO) {
        biometricClear()
        val acl = SecAccessControlCreateWithFlags(null, kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly, kSecAccessControlBiometryCurrentSet, null)
            ?: return@withContext false
        val data = masterKey.usePinned { NSData.dataWithBytes(it.addressOf(0), masterKey.size.convert()) }
        val ok = withCf(service, account, data) { (s, a, d) ->
            val q = dict(kSecClass to kSecClassGenericPassword, kSecAttrService to s, kSecAttrAccount to a, kSecValueData to d, kSecAttrAccessControl to acl)
            val r = SecItemAdd(q, null); CFRelease(q); r == errSecSuccess
        }
        CFRelease(acl)
        enrolledFlag = ok
        ok
    }

    override suspend fun biometricUnlock(): ByteArray? = withContext(Dispatchers.IO) {
        withCf(service, account, "Tresor entsperren") { (s, a, prompt) ->
            val q = dict(
                kSecClass to kSecClassGenericPassword, kSecAttrService to s, kSecAttrAccount to a,
                kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne, kSecUseOperationPrompt to prompt,
            )
            memScoped {
                val out = alloc<CFTypeRefVar>()
                val r = SecItemCopyMatching(q, out.ptr); CFRelease(q)
                if (r != errSecSuccess) {
                    // -25300 = Eintrag weg (z. B. neues Gesicht/Fingerabdruck) -> Master-Passwort nötig
                    if (r == -25300) enrolledFlag = false
                    return@memScoped null
                }
                val d = CFBridgingRelease(out.value) as? NSData ?: return@memScoped null
                d.bytes?.readBytes(d.length.toInt())
            }
        }
    }

    // ---------- Dateien ----------
    private var picker: Any? = null   // starke Referenz, solange der Dialog offen ist

    private class Delegate(val done: (List<NSURL>?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) = done(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done(null)
    }

    private suspend fun present(make: () -> UIDocumentPickerViewController): List<NSURL>? = withContext(Dispatchers.Main) {
        val vc = controller ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            val p = make()
            val del = Delegate { urls -> picker = null; if (cont.isActive) cont.resume(urls) }
            picker = del
            p.delegate = del
            vc.presentViewController(p, true, null)
        }
    }

    override suspend fun openTextFile(): String? {
        val urls = present { UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = true) } ?: return null
        val u = urls.firstOrNull() ?: return null
        return withContext(Dispatchers.IO) {
            val s = NSString.stringWithContentsOfURL(u, NSUTF8StringEncoding, null)
            NSFileManager.defaultManager.removeItemAtURL(u, null)
            s
        }
    }

    override suspend fun saveFile(suggestedName: String, bytes: ByteArray): Boolean {
        val safe = suggestedName.filter { it.isLetterOrDigit() || it in "-_." }.ifEmpty { "PocketKey" }
        val tmp = NSURL.fileURLWithPath(NSTemporaryDirectory() + safe)
        val written = withContext(Dispatchers.IO) {
            val d = bytes.usePinned { NSData.dataWithBytes(it.addressOf(0), bytes.size.convert()) }
            d.writeToURL(tmp, true)
        }
        if (!written) return false
        val r = present { UIDocumentPickerViewController(forExportingURLs = listOf(tmp), asCopy = true) }
        withContext(Dispatchers.IO) { NSFileManager.defaultManager.removeItemAtURL(tmp, null) }
        return r != null
    }

    override fun qrMatrix(text: String): Array<BooleanArray>? = iosQrMatrix(text)

    override val canScanQr = true
    override suspend fun scanQr(): String? = withContext(Dispatchers.Main) { controller?.let { iosScanQr(it) } }

    @Suppress("unused") private val keep = UIDevice.currentDevice
}
