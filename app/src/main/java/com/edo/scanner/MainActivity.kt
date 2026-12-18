package com.edo.scanner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var sw: MaterialSwitch
    private lateinit var txtServer: TextView
    private lateinit var txtUrl: TextView
    private lateinit var txtCloud: TextView
    private lateinit var btnLink: com.google.android.material.button.MaterialButton
    private val syncTick = object : Runnable { override fun run() { Cloud.sync(); list.postDelayed(this, 4000) } }
    private val refresh: () -> Unit = { render() }

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { uris.count { Store.addFromUri(it) != null } }
            Toast.makeText(this@MainActivity, "$n archivo(s) listos para el PC", Toast.LENGTH_SHORT).show()
            if (!TransferService.running) startServer()
        }
    }

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { startServerNow() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list)
        sw = findViewById(R.id.swServer)
        txtServer = findViewById(R.id.txtServer)
        txtUrl = findViewById(R.id.txtUrl)
        txtCloud = findViewById(R.id.txtCloud)
        btnLink = findViewById(R.id.btnLink)
        btnLink.setOnClickListener {
            if (Cloud.linked) AlertDialog.Builder(this).setMessage("¿Desvincular el PC? Para volver a conectarlo tendrás que escanear su código otra vez.")
                .setPositiveButton("Desvincular") { _, _ -> Cloud.unlink() }.setNegativeButton("Cancelar", null).show()
            else startActivity(Intent(this, ScanActivity::class.java).putExtra(ScanActivity.EXTRA_LINK, true))
        }

        findViewById<View>(R.id.btnGun).setOnClickListener { startActivity(Intent(this, GunActivity::class.java)) }
        findViewById<View>(R.id.btnScan).setOnClickListener { startActivity(Intent(this, ScanActivity::class.java)) }
        findViewById<View>(R.id.btnOcr).setOnClickListener { startActivity(Intent(this, OcrActivity::class.java)) }
        findViewById<View>(R.id.btnFiles).setOnClickListener { pickFiles.launch(arrayOf("*/*")) }
        findViewById<View>(R.id.btnSettings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<View>(R.id.btnClear).setOnClickListener {
            AlertDialog.Builder(this).setMessage("¿Vaciar la bandeja? Se borran los elementos guardados en la app.")
                .setPositiveButton("Vaciar") { _, _ -> Store.clear() }.setNegativeButton("Cancelar", null).show()
        }
        sw.setOnClickListener { if (sw.isChecked) startServer() else TransferService.stop(this) }

        Updater.checkOnLaunch(this)
    }

    override fun onStart() { super.onStart(); Store.addListener(refresh); render(); list.post(syncTick) }
    override fun onStop() { list.removeCallbacks(syncTick); Store.removeListener(refresh); super.onStop() }

    private fun startServer() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS) else startServerNow()
    }

    private fun startServerNow() {
        if (TransferServer.localAddresses().isEmpty()) {
            sw.isChecked = false
            AlertDialog.Builder(this).setTitle("Sin red local")
                .setMessage("Conecta el teléfono a la misma red Wi‑Fi que el PC (o activa el punto de acceso del teléfono y conecta el PC a él).")
                .setPositiveButton("Entendido", null).show()
            return
        }
        TransferService.start(this)
        list.postDelayed({ render() }, 500)
    }

    private fun render() {
        when {
            !Cloud.configured -> { txtCloud.text = "Aún no está configurado el servidor."; btnLink.isEnabled = false }
            Cloud.linked -> {
                txtCloud.text = "✅ Vinculado. Todo lo que escanees aparece en tu PC, en cualquier red. Para ver la bandeja en el PC abre ${Cloud.PAGE.removePrefix("https://")}"
                btnLink.text = "Desvincular"
            }
            else -> {
                txtCloud.text = "En el PC abre ${Cloud.PAGE.removePrefix("https://")} y toca \"Vincular PC\" para escanear el código que aparece. Funciona desde cualquier red."
                btnLink.text = "Vincular PC"
            }
        }
        val srv = TransferService.server
        sw.isChecked = srv != null
        if (srv != null) {
            txtUrl.visibility = View.VISIBLE
            txtUrl.text = "${TransferService.url()}\nPIN: ${srv.pin}"
            txtServer.text = "En el PC abre el navegador y escribe esta dirección. Luego ingresa el PIN. Todo lo que escanees aparecerá allí, y lo que envíes desde el PC llegará aquí."
        } else {
            txtUrl.visibility = View.GONE
            txtServer.text = "Alternativa sin internet: si el PC y el teléfono están en la misma red Wi‑Fi, activa esto y abre en el PC la dirección que aparecerá."
        }

        list.removeAllViews()
        val items = Store.all()
        if (items.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Aún no hay nada. Escanea un código, digitaliza un texto o recibe archivos desde el PC."
                setPadding(0, 24, 0, 24); setTextColor(0xFF6B6360.toInt())
            })
            return
        }
        items.take(60).forEach { list.addView(row(it)) }
    }

    private fun row(item: Item): View {
        val dp = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding((12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * dp).toInt() }
            setOnClickListener { actions(item) }
        }
        if (item.kind == "file" && item.mime.startsWith("image/")) {
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams((56 * dp).toInt(), (56 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() }
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        BitmapFactory.decodeFile(Store.fileOf(item).path, BitmapFactory.Options().apply { inSampleSize = 8 })
                    }.getOrNull()
                }
                bmp?.let { iv.setImageBitmap(it) }
            }
            row.addView(iv)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        val origin = if (item.origin == "pc") "⬇ Desde el PC" else "⬆ Del teléfono"
        col.addView(TextView(this).apply {
            text = "$origin · ${DateUtils.getRelativeTimeSpanString(item.time)}"
            textSize = 12f; setTextColor(0xFF6B6360.toInt())
        })
        col.addView(TextView(this).apply {
            text = if (item.kind == "text") item.text else item.name
            textSize = 15f; maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFF1A1A1A.toInt())
        })
        row.addView(col)
        return row
    }

    private fun actions(item: Item) {
        val opts = if (item.kind == "text") arrayOf("Copiar", "Compartir", "Quitar") else arrayOf("Abrir", "Compartir", "Quitar")
        AlertDialog.Builder(this).setTitle(if (item.kind == "text") "Texto" else item.name)
            .setItems(opts) { _, w ->
                when (opts[w]) {
                    "Copiar" -> {
                        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Edo", item.text))
                        Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show()
                    }
                    "Abrir" -> runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(item), item.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }.onFailure { Toast.makeText(this, "No hay una app para abrir este archivo", Toast.LENGTH_SHORT).show() }
                    "Compartir" -> {
                        val send = Intent(Intent.ACTION_SEND)
                        if (item.kind == "text") send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, item.text)
                        else send.setType(item.mime).putExtra(Intent.EXTRA_STREAM, uriOf(item)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(send, "Compartir"))
                    }
                    "Quitar" -> Store.remove(item.id)
                }
            }.show()
    }

    private fun uriOf(item: Item) = FileProvider.getUriForFile(this, "$packageName.files", Store.fileOf(item), item.name)
}
