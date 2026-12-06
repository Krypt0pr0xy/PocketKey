@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package app.pocketkey

import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceGray
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreImage.CIContext
import platform.CoreImage.CIFilter
import platform.CoreImage.createCGImage
import platform.CoreImage.filterWithName
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.setValue
import platform.Foundation.dataUsingEncoding
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIScreen
import platform.UIKit.UIViewController
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume

/** QR-Code über CoreImage erzeugen und als Modulmatrix auslesen. */
internal fun iosQrMatrix(text: String): Array<BooleanArray>? = runCatching {
    val data = NSString.create(string = text).dataUsingEncoding(NSUTF8StringEncoding) ?: return null
    val f = CIFilter.filterWithName("CIQRCodeGenerator") ?: return null
    f.setValue(data, forKey = "inputMessage"); f.setValue("M", forKey = "inputCorrectionLevel")
    val img = f.outputImage ?: return null
    val cg = CIContext.contextWithOptions(null).createCGImage(img, fromRect = img.extent) ?: return null
    val w = CGImageGetWidth(cg).toInt(); val h = CGImageGetHeight(cg).toInt()
    val buf = ByteArray(w * h)
    buf.usePinned { p ->
        val cs = CGColorSpaceCreateDeviceGray()
        val ctx = CGBitmapContextCreate(p.addressOf(0), w.convert(), h.convert(), 8u, w.convert(), cs, CGImageAlphaInfo.kCGImageAlphaNone.value)
        CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), cg)
        CGContextRelease(ctx); CGColorSpaceRelease(cs)
    }
    CGImageRelease(cg)
    Array(h) { y -> BooleanArray(w) { x -> (buf[y * w + x].toInt() and 0xff) < 128 } }
}.getOrNull()

private class ScanHandler(val done: (String?) -> Unit) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
    private var fired = false
    private fun finish(v: String?) { if (!fired) { fired = true; done(v) } }
    override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
        val s = didOutputMetadataObjects.filterIsInstance<AVMetadataMachineReadableCodeObject>().firstNotNullOfOrNull { it.stringValue }
        if (s != null) finish(s)
    }
    @ObjCAction fun cancel() = finish(null)
}

private var activeScan: ScanHandler? = null

/** Kamera-Scanner (AVFoundation) als Vollbild; liefert den Text des ersten QR-Codes. Muss auf dem Main-Thread laufen. */
internal suspend fun iosScanQr(host: UIViewController): String? {
    val ok = if (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized) true
    else suspendCancellableCoroutine { c -> AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { g -> dispatch_async(dispatch_get_main_queue()) { if (c.isActive) c.resume(g) } } }
    if (!ok) return null
    val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) ?: return null
    val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null) ?: return null
    val session = AVCaptureSession()
    if (!session.canAddInput(input)) return null
    session.addInput(input)
    val out = AVCaptureMetadataOutput()
    if (!session.canAddOutput(out)) return null
    session.addOutput(out)
    return suspendCancellableCoroutine { cont ->
        val vc = UIViewController(nibName = null, bundle = null)
        vc.modalPresentationStyle = UIModalPresentationFullScreen
        val handler = ScanHandler { r ->
            activeScan = null
            dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.convert(), 0u)) { session.stopRunning() }
            vc.dismissViewControllerAnimated(true, null)
            if (cont.isActive) cont.resume(r)
        }
        activeScan = handler
        out.setMetadataObjectsDelegate(handler, dispatch_get_main_queue())
        out.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
        val bounds = UIScreen.mainScreen.bounds
        vc.view.backgroundColor = UIColor.blackColor
        val layer = AVCaptureVideoPreviewLayer(session = session)
        layer.videoGravity = AVLayerVideoGravityResizeAspectFill
        layer.frame = bounds
        vc.view.layer.addSublayer(layer)
        val btn = UIButton.buttonWithType(UIButtonTypeSystem)
        btn.setTitle("Abbrechen", forState = UIControlStateNormal)
        btn.setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
        val (bw, bh) = bounds.useContents { size.width to size.height }
        btn.setFrame(CGRectMake(bw / 2 - 80, bh - 110, 160.0, 50.0))
        btn.addTarget(handler, NSSelectorFromString("cancel"), UIControlEventTouchUpInside)
        vc.view.addSubview(btn)
        host.presentViewController(vc, true, null)
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.convert(), 0u)) { session.startRunning() }
        cont.invokeOnCancellation { dispatch_async(dispatch_get_main_queue()) { handler.cancel() } }
    }
}
