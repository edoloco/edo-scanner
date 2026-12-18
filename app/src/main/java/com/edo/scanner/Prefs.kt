package com.edo.scanner

import android.content.Context

object Prefs {
    const val DEFAULT_MODEL = "gemini-flash-latest"
    const val DEFAULT_PROMPT = "Transcribe con exactitud todo el texto que aparece en esta imagen, en su idioma original. " +
        "Conserva los párrafos, los saltos de línea y las listas. Si hay tablas, escríbelas con columnas separadas por tabulaciones. " +
        "Si hay escritura a mano, transcríbela también. Responde solo con el texto, sin comentarios."

    private fun p(c: Context) = c.getSharedPreferences("edo", Context.MODE_PRIVATE)

    fun geminiKey(c: Context) = p(c).getString("gemini_key", "") ?: ""
    fun geminiModel(c: Context) = (p(c).getString("gemini_model", "") ?: "").ifBlank { DEFAULT_MODEL }
    fun geminiPrompt(c: Context) = (p(c).getString("gemini_prompt", "") ?: "").ifBlank { DEFAULT_PROMPT }
    fun save(c: Context, key: String, model: String, prompt: String) =
        p(c).edit().putString("gemini_key", key.trim()).putString("gemini_model", model.trim())
            .putString("gemini_prompt", prompt.trim()).apply()

    fun gunLayout(c: Context) = p(c).getString("gun_layout", "latam") ?: "latam"
    fun gunSuffix(c: Context) = p(c).getString("gun_suffix", "enter") ?: "enter"
    fun gunToTray(c: Context) = p(c).getBoolean("gun_tray", false)
    fun setGun(c: Context, layout: String, suffix: String, tray: Boolean) =
        p(c).edit().putString("gun_layout", layout).putString("gun_suffix", suffix).putBoolean("gun_tray", tray).apply()

    fun lastUpdateCheck(c: Context) = p(c).getLong("last_update_check", 0)
    fun setLastUpdateCheck(c: Context) = p(c).edit().putLong("last_update_check", System.currentTimeMillis()).apply()
}
