package com.edo.scanner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class OcrActivity : AppCompatActivity() {

    private var capture: ImageCapture? = null
    private var photo: File? = null
    private var bitmap: Bitmap? = null
    private lateinit var text: EditText
    private lateinit var progress: ProgressBar

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else Toast.makeText(this, "Sin cámara: usa Galería", Toast.LENGTH_LONG).show()
    }
    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { fromGallery(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr)
        text = findViewById(R.id.text)
        progress = findViewById(R.id.progress)

        findViewById<View>(R.id.btnShot).setOnClickListener { takePhoto() }
        findViewById<View>(R.id.btnGallery).setOnClickListener {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        findViewById<View>(R.id.btnLocal).setOnClickListener { readLocal() }
        findViewById<View>(R.id.btnGemini).setOnClickListener { readGemini() }
        findViewById<View>(R.id.btnSendText).setOnClickListener {
            val t = text.text.toString()
            if (t.isBlank()) toast("No hay texto todavía") else { Store.addText(t, "phone", "Texto digitalizado"); toast(sentMsg()) }
        }
        findViewById<View>(R.id.btnSendPhoto).setOnClickListener {
            val f = photo ?: return@setOnClickListener
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    Store.addFile("foto_${System.currentTimeMillis()}.jpg", "image/jpeg", "phone") { out -> f.copyTo(out, true) }
                }
                toast(sentMsg())
            }
        }
        findViewById<View>(R.id.btnCopy).setOnClickListener {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Edo", text.text))
            toast("Copiado")
        }
        findViewById<View>(R.id.btnShare).setOnClickListener {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text.text.toString()), "Compartir"))
        }
        findViewById<View>(R.id.btnAgain).setOnClickListener { showCamera() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    private fun sentMsg() = if (TransferService.running) "Enviado: ya aparece en el PC" else "Guardado en la bandeja. Activa la conexión con el PC para verlo allí."

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = findViewById<PreviewView>(R.id.preview).surfaceProvider }
            capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val cap = capture ?: return
        val f = File(cacheDir, "ocr_${System.currentTimeMillis()}.jpg")
        cap.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) = loaded(f)
                override fun onError(e: ImageCaptureException) = toast("No se pudo tomar la foto: ${e.message}")
            })
    }

    private fun fromGallery(uri: Uri) {
        lifecycleScope.launch {
            val f = File(cacheDir, "ocr_${System.currentTimeMillis()}.jpg")
            withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } }
            loaded(f)
        }
    }

    private fun loaded(f: File) {
        photo = f
        lifecycleScope.launch {
            bitmap = withContext(Dispatchers.IO) { decodeUpright(f, 2048) }
            findViewById<ImageView>(R.id.photo).setImageBitmap(bitmap)
            findViewById<View>(R.id.camBox).visibility = View.GONE
            findViewById<View>(R.id.resultBox).visibility = View.VISIBLE
            text.setText("")
            readLocal()
        }
    }

    private fun showCamera() {
        findViewById<View>(R.id.resultBox).visibility = View.GONE
        findViewById<View>(R.id.camBox).visibility = View.VISIBLE
    }

    private fun readLocal() {
        val bmp = bitmap ?: return
        progress.visibility = View.VISIBLE
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { r ->
                text.setText(r.text)
                if (r.text.isBlank()) toast("No se encontró texto. Prueba con Gemini o con mejor luz.")
            }
            .addOnFailureListener { toast("Error al leer: ${it.message}") }
            .addOnCompleteListener { progress.visibility = View.GONE }
    }

    private fun readGemini() {
        val bmp = bitmap ?: return
        if (Prefs.geminiKey(this).isBlank()) {
            AlertDialog.Builder(this).setTitle("Falta la clave de Gemini")
                .setMessage("Para usar Gemini necesitas una clave gratuita de Google AI Studio (aistudio.google.com/apikey). Pégala en Ajustes.")
                .setPositiveButton("Ir a Ajustes") { _, _ -> startActivity(Intent(this, SettingsActivity::class.java)) }
                .setNegativeButton("Cancelar", null).show()
            return
        }
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Gemini.transcribe(this@OcrActivity, bmp) } }
            progress.visibility = View.GONE
            result.onSuccess { text.setText(it) }.onFailure { toast("Gemini: ${it.message}") }
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    companion object {
        /** Abre la foto reducida y girada según su orientación EXIF. */
        fun decodeUpright(f: File, maxSide: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val deg = runCatching { ExifInterface(f.path).rotationDegrees }.getOrDefault(0)
            val scaled = maxOf(bmp.width, bmp.height).let { s ->
                if (s > maxSide) Bitmap.createScaledBitmap(bmp, bmp.width * maxSide / s, bmp.height * maxSide / s, true) else bmp
            }
            return if (deg == 0) scaled else Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
        }
    }
}
