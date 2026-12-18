package com.edo.scanner

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val dp = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((20 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt()) }
        fun title(t: String) = col.addView(TextView(this).apply { text = t; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, (16 * dp).toInt(), 0, (4 * dp).toInt()) })
        fun note(t: String) = col.addView(TextView(this).apply { text = t; textSize = 14f; setTextColor(0xFF6B6360.toInt()) })
        fun field(hint: String, value: String, secret: Boolean = false, lines: Int = 1) = EditText(this).apply {
            this.hint = hint; setText(value); minLines = lines
            inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else if (lines > 1) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_CLASS_TEXT
        }.also { col.addView(it) }

        title("Gemini (lectura con IA)")
        note("Opcional. Sirve para escritura a mano, fotos difíciles o tablas. Crea una clave gratuita en Google AI Studio y pégala aquí. La clave queda solo en este teléfono.")
        col.addView(Button(this).apply {
            text = "Obtener clave en AI Studio"
            setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) }
        })
        val key = field("Clave de API de Gemini", Prefs.geminiKey(this), secret = true)
        note("Modelo (déjalo así si no sabes cuál usar):")
        val model = field(Prefs.DEFAULT_MODEL, Prefs.geminiModel(this))
        note("Instrucción que recibe Gemini:")
        val prompt = field("", Prefs.geminiPrompt(this), lines = 4)
        col.addView(Button(this).apply {
            text = "Guardar"
            setOnClickListener {
                Prefs.save(this@SettingsActivity, key.text.toString(), model.text.toString(), prompt.text.toString())
                Toast.makeText(this@SettingsActivity, "Guardado", Toast.LENGTH_SHORT).show(); finish()
            }
        })

        title("Actualizaciones")
        note("Versión instalada: ${BuildConfig.VERSION_NAME}. La app revisa una vez al día si hay una versión nueva y te ofrece instalarla.")
        col.addView(Button(this).apply { text = "Buscar actualización ahora"; setOnClickListener { Updater.check(this@SettingsActivity, silent = false) } })

        title("Cómo conectar con el PC")
        note("1. Teléfono y PC en la misma red Wi‑Fi (o el PC conectado al punto de acceso del teléfono).\n" +
            "2. En la pantalla principal activa \"Conexión con el PC\".\n" +
            "3. En el PC abre el navegador y escribe la dirección que aparece (por ejemplo http://192.168.1.20:8080).\n" +
            "4. Escribe el PIN de 4 dígitos. Listo: no hay que instalar nada en el PC.")

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}
