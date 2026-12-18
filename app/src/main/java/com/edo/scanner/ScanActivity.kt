package com.edo.scanner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ScanActivity : AppCompatActivity() {

    private val busy = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient()
    private var camera: Camera? = null

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else { Toast.makeText(this, "Se necesita la cámara para escanear", Toast.LENGTH_LONG).show(); finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scan)
        if (intent.getBooleanExtra(EXTRA_LINK, false)) {
            title = "Vincular PC"
            findViewById<android.widget.TextView>(R.id.hint).text =
                "En el PC abre ${Cloud.PAGE.removePrefix("https://")} y apunta la cámara al código que aparece en la pantalla."
        }
        findViewById<android.view.View>(R.id.btnTorch).setOnClickListener {
            camera?.let { c -> c.cameraControl.enableTorch(c.cameraInfo.torchState.value != 1) }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = findViewById<PreviewView>(R.id.preview).surfaceProvider
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null || busy.get()) { proxy.close(); return@setAnalyzer }
                val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                scanner.process(img)
                    .addOnSuccessListener { codes -> codes.firstOrNull { !it.rawValue.isNullOrEmpty() }?.let { found(it) } }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun found(code: Barcode) {
        if (!busy.compareAndSet(false, true)) return
        val value = code.rawValue ?: return
        Cloud.channelFromQr(value)?.let { ch -> linkPc(ch); return }
        if (intent.getBooleanExtra(EXTRA_LINK, false)) {
            runOnUiThread { Toast.makeText(this, "Ese no es el código de la página de Edo-Scanner", Toast.LENGTH_SHORT).show() }
            busy.set(false); return
        }
        val kind = typeName(code)
        Store.addText(value, "phone", kind)
        val isUrl = code.valueType == Barcode.TYPE_URL || value.startsWith("http://") || value.startsWith("https://")
        val b = AlertDialog.Builder(this).setTitle(kind).setMessage(value)
            .setPositiveButton("Seguir escaneando") { _, _ -> busy.set(false) }
            .setNeutralButton("Copiar") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Edo", value))
                Toast.makeText(this, "Copiado. También quedó en la bandeja.", Toast.LENGTH_SHORT).show()
                busy.set(false)
            }
            .setOnCancelListener { busy.set(false) }
        if (isUrl) b.setNegativeButton("Abrir enlace") { _, _ ->
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))) }; busy.set(false)
        }
        b.show()
    }

    private fun linkPc(ch: String) {
        if (!Cloud.configured) { Toast.makeText(this, "Servidor no configurado", Toast.LENGTH_LONG).show(); busy.set(false); return }
        Toast.makeText(this, "Vinculando…", Toast.LENGTH_SHORT).show()
        Cloud.link(ch) { ok, err ->
            runOnUiThread {
                if (ok) { Toast.makeText(this, "PC vinculado ✅", Toast.LENGTH_LONG).show(); finish() }
                else AlertDialog.Builder(this).setTitle("No se pudo vincular")
                    .setMessage("Revisa que el teléfono tenga internet.\n\n${err ?: ""}")
                    .setPositiveButton("Reintentar") { _, _ -> busy.set(false) }.show()
            }
        }
    }

    private fun typeName(c: Barcode): String {
        val qr = c.format == Barcode.FORMAT_QR_CODE
        val fmt = when (c.format) {
            Barcode.FORMAT_QR_CODE -> "QR"
            Barcode.FORMAT_EAN_13 -> "EAN-13"
            Barcode.FORMAT_EAN_8 -> "EAN-8"
            Barcode.FORMAT_UPC_A -> "UPC-A"
            Barcode.FORMAT_UPC_E -> "UPC-E"
            Barcode.FORMAT_CODE_128 -> "Code 128"
            Barcode.FORMAT_CODE_39 -> "Code 39"
            Barcode.FORMAT_CODE_93 -> "Code 93"
            Barcode.FORMAT_ITF -> "ITF"
            Barcode.FORMAT_CODABAR -> "Codabar"
            Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
            Barcode.FORMAT_PDF417 -> "PDF417"
            Barcode.FORMAT_AZTEC -> "Aztec"
            else -> "Código"
        }
        return if (qr) "Código QR" else "Código de barras ($fmt)"
    }

    companion object { const val EXTRA_LINK = "link" }

    override fun onDestroy() { executor.shutdown(); scanner.close(); super.onDestroy() }
}
