package com.edo.scanner

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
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
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/**
 * Modo pistola: escaneo continuo. Cada código se escribe en el PC (conectado por Bluetooth como teclado)
 * seguido de Enter o Tab, en el campo donde esté el cursor.
 */
@SuppressLint("MissingPermission")
class GunActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient()
    private var camera: Camera? = null
    private var lastCode = ""
    private var lastTime = 0L
    private val history = ArrayDeque<String>()
    private lateinit var status: TextView
    private lateinit var flash: TextView
    private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) }.getOrNull() }
    private val onHid: () -> Unit = { renderStatus() }

    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.CAMERA] == true || hasCamera()) startCamera()
        if (btGranted()) HidKeyboard.start(this) else renderStatus()
    }
    private val enableBt = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { HidKeyboard.start(this) }
    private val discoverable = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_CANCELED) pairHelp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gun)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status = findViewById(R.id.status)
        flash = findViewById(R.id.flash)
        findViewById<View>(R.id.btnConnect).setOnClickListener { connectMenu() }
        findViewById<View>(R.id.btnOptions).setOnClickListener { options() }
        findViewById<View>(R.id.btnTorch).setOnClickListener {
            camera?.let { c -> c.cameraControl.enableTorch(c.cameraInfo.torchState.value != 1) }
        }

        val need = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 31) need += listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        perms.launch(need.toTypedArray())
    }

    override fun onStart() { super.onStart(); HidKeyboard.addListener(onHid); renderStatus() }
    override fun onStop() { HidKeyboard.removeListener(onHid); super.onStop() }

    private fun hasCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    private fun btGranted() = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun renderStatus() {
        val bar = findViewById<View>(R.id.statusBar)
        val (text, color) = when (HidKeyboard.state) {
            HidKeyboard.State.CONNECTED -> "✅ Conectado a ${HidKeyboard.deviceName()}" to 0xFF2E7D32.toInt()
            HidKeyboard.State.CONNECTING -> "Conectando…" to 0xFF8D6E00.toInt()
            HidKeyboard.State.READY -> "Sin PC conectado" to 0xFF333333.toInt()
            HidKeyboard.State.UNSUPPORTED -> "⚠ ${HidKeyboard.lastError}" to 0xFF7A1020.toInt()
            HidKeyboard.State.OFF -> (if (!btGranted()) "Falta permiso de Bluetooth" else HidKeyboard.lastError ?: "Bluetooth apagado") to 0xFF333333.toInt()
        }
        status.text = text
        bar.setBackgroundColor(color)
    }

    private fun connectMenu() {
        if (!btGranted()) { perms.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)); return }
        val ad = HidKeyboard.adapter(this)
        if (ad == null || HidKeyboard.state == HidKeyboard.State.UNSUPPORTED) {
            AlertDialog.Builder(this).setTitle("No disponible")
                .setMessage("${HidKeyboard.lastError ?: "Este teléfono no permite funcionar como teclado Bluetooth."}\n\nPuedes seguir usando la bandeja: los códigos aparecen en la página del PC.")
                .setPositiveButton("Entendido", null).show()
            return
        }
        if (!ad.isEnabled) { enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); return }
        HidKeyboard.start(this)
        val bonded = ad.bondedDevices.toList().sortedBy { it.name ?: "" }
        val names = bonded.map { it.name ?: it.address } + "➕ Emparejar un PC nuevo"
        AlertDialog.Builder(this).setTitle("¿A qué PC escribir?")
            .setItems(names.toTypedArray()) { _, i ->
                if (i == bonded.size) discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180))
                else HidKeyboard.connect(bonded[i])
            }
            .apply { if (HidKeyboard.state == HidKeyboard.State.CONNECTED) setNeutralButton("Desconectar") { _, _ -> HidKeyboard.disconnect() } }
            .show()
    }

    private fun pairHelp() {
        AlertDialog.Builder(this).setTitle("Emparejar con el PC")
            .setMessage("Tienes 3 minutos:\n\n1. En el PC abre Configuración → Bluetooth y dispositivos → Agregar dispositivo → Bluetooth.\n" +
                "2. Elige \"${runCatching { HidKeyboard.adapter(this)?.name }.getOrNull() ?: "este teléfono"}\".\n" +
                "3. Acepta el código en ambos equipos.\n\nCuando diga \"Conectado\" arriba, pon el cursor en un campo del PC y escanea.")
            .setPositiveButton("Entendido", null).show()
    }

    private fun options() {
        val dp = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0) }
        col.addView(TextView(this).apply { text = "Teclado del PC (debe coincidir con el idioma de teclado de Windows):"; setPadding(0, (8 * dp).toInt(), 0, 0) })
        val layouts = RadioGroup(this)
        Keymap.LAYOUTS.entries.forEachIndexed { i, (k, v) ->
            layouts.addView(RadioButton(this).apply { id = 100 + i; text = v; tag = k; isChecked = Prefs.gunLayout(this@GunActivity) == k })
        }
        col.addView(layouts)
        col.addView(TextView(this).apply { text = "Después de cada código:"; setPadding(0, (12 * dp).toInt(), 0, 0) })
        val suffixes = RadioGroup(this)
        listOf("enter" to "Enter (salta a la siguiente fila)", "tab" to "Tab (pasa al siguiente campo)", "none" to "Nada")
            .forEachIndexed { i, (k, v) -> suffixes.addView(RadioButton(this).apply { id = 200 + i; text = v; tag = k; isChecked = Prefs.gunSuffix(this@GunActivity) == k }) }
        col.addView(suffixes)
        val tray = CheckBox(this).apply { text = "Guardar también en la bandeja"; isChecked = Prefs.gunToTray(this@GunActivity) }
        col.addView(tray)
        AlertDialog.Builder(this).setTitle("Opciones del modo pistola").setView(col)
            .setPositiveButton("Guardar") { _, _ ->
                Prefs.setGun(this,
                    layouts.findViewById<RadioButton>(layouts.checkedRadioButtonId)?.tag as? String ?: "latam",
                    suffixes.findViewById<RadioButton>(suffixes.checkedRadioButtonId)?.tag as? String ?: "enter",
                    tray.isChecked)
            }.setNegativeButton("Cancelar", null).show()
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = findViewById<PreviewView>(R.id.preview).surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image ?: run { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes -> codes.firstOrNull { !it.rawValue.isNullOrEmpty() }?.rawValue?.let { found(it) } }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun found(code: String) {
        val now = SystemClock.elapsedRealtime()
        // El mismo código frente a la cámara no se repite hasta pasados 2,5 s
        if (code == lastCode && now - lastTime < 2500) { lastTime = now; return }
        lastCode = code; lastTime = now

        val suffix = when (Prefs.gunSuffix(this)) { "enter" -> Keymap.ENTER; "tab" -> Keymap.TAB; else -> null }
        val typed = HidKeyboard.type(code, Prefs.gunLayout(this), suffix)
        if (Prefs.gunToTray(this) || !typed) Store.addText(code, "phone", "Código escaneado")

        tone?.startTone(if (typed) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_NACK, 120)
        vibrate()
        flash.text = if (typed) "✔ $code" else "$code\n(sin PC conectado: quedó en la bandeja)"
        flash.setBackgroundColor(if (typed) 0xCC2E7D32.toInt() else 0xCC7A1020.toInt())
        flash.postDelayed({ flash.setBackgroundColor(0xCC1A1A1A.toInt()) }, 600)
        history.addFirst(code); while (history.size > 30) history.removeLast()
        findViewById<TextView>(R.id.history).text = history.joinToString("\n")
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = getSystemService(VIBRATOR_SERVICE) as Vibrator? ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(60)
    }

    override fun onDestroy() { executor.shutdown(); scanner.close(); tone?.release(); super.onDestroy() }
}
