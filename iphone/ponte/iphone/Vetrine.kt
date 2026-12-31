// Due pezzi che su iPhone disegna Apple: il pulsante di Wallet e l'immagine della fotocamera.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalComposeUiApi::class)
package ponte

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import it.viaggio.giappone.net.Barcodes
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.AVFoundation.*
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.PassKit.PKAddPassButton
import platform.PassKit.PKAddPassButtonStyleBlack
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create

private class Dito(var tap: () -> Unit) : NSObject() { @ObjCAction fun tocca() = tap() }
/** Apple chiede che questo pulsante sia proprio il suo. */
@Composable internal fun PulsanteWallet(m: Modifier, tap: () -> Unit) {
    val d = remember { Dito(tap) }; d.tap = tap
    UIKitView({ PKAddPassButton(PKAddPassButtonStyleBlack).apply { addTarget(d, NSSelectorFromString("tocca"), UIControlEventTouchUpInside) } }, m.size(232.dp, 48.dp), properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true))
}

/** La fotocamera legge i codici da sola: nessuna immagine viene tenuta. */
@Composable internal fun Fotocamera(m: Modifier, found: (Barcodes.Code) -> Unit) {
    val now = rememberUpdatedState(found)
    UIKitView({ Occhio { now.value(it) }.apply { start() } }, m, onRelease = { it.stop() }, properties = UIKitInteropProperties(UIKitInteropInteractionMode.NonCooperative))
}
private class Occhio(private val found: (Barcodes.Code) -> Unit) : UIView(CGRectMake(0.0, 0.0, 0.0, 0.0)), AVCaptureMetadataOutputObjectsDelegateProtocol {
    private val kinds = mapOf(AVMetadataObjectTypeQRCode to "QR_CODE", AVMetadataObjectTypeAztecCode to "AZTEC", AVMetadataObjectTypePDF417Code to "PDF_417", AVMetadataObjectTypeDataMatrixCode to "DATA_MATRIX", AVMetadataObjectTypeCode128Code to "CODE_128", AVMetadataObjectTypeCode39Code to "CODE_39", AVMetadataObjectTypeEAN13Code to "EAN_13", AVMetadataObjectTypeITF14Code to "ITF", AVMetadataObjectTypeInterleaved2of5Code to "ITF")
    private val session = AVCaptureSession(); private val film = AVCaptureVideoPreviewLayer(session = session); private val line = dispatch_queue_create("fotocamera", null)
    init {
        // Finché l'immagine non arriva si vede il nero: senza un fondo spunterebbe la mappa della pagina sotto.
        backgroundColor = UIColor.blackColor
        film.videoGravity = AVLayerVideoGravityResizeAspectFill; layer.addSublayer(film)
        val eye = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)?.let { AVCaptureDeviceInput.deviceInputWithDevice(it, null) }
        if (eye != null && session.canAddInput(eye)) {
            session.addInput(eye); val out = AVCaptureMetadataOutput()
            if (session.canAddOutput(out)) { session.addOutput(out); out.setMetadataObjectsDelegate(this, dispatch_get_main_queue()); out.setMetadataObjectTypes(kinds.keys.filter { it in out.availableMetadataObjectTypes }) }
        }
    }
    // Accendere la fotocamera blocca chi lo chiede per un attimo: si fa su un altro filo.
    fun start() = dispatch_async(line) { if (!session.isRunning()) session.startRunning() }
    fun stop() = dispatch_async(line) { if (session.isRunning()) session.stopRunning() }
    override fun layoutSubviews() {
        super.layoutSubviews(); CATransaction.begin(); CATransaction.setDisableActions(true); film.setFrame(bounds); CATransaction.commit()
        // Girando il telefono l'immagine resta dritta: i quattro versi hanno gli stessi numeri per la pagina e per la fotocamera.
        val side = window?.windowScene?.interfaceOrientation ?: 1L; film.connection?.let { if (side in 1L..4L && it.isVideoOrientationSupported()) it.videoOrientation = side }
    }
    override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
        for (o in didOutputMetadataObjects) { val c = o as? AVMetadataMachineReadableCodeObject ?: continue; val t = c.stringValue; val f = kinds[c.type]; if (!t.isNullOrEmpty() && f != null) return found(Barcodes.Code(t, f)) }
    }
}
