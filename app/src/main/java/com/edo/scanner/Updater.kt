package com.edo.scanner

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Autoactualización: consulta la última versión publicada en GitHub Releases
 * (repositorio BuildConfig.UPDATE_REPO), descarga la APK y abre el instalador de Android.
 */
object Updater {
    data class Release(val version: String, val notes: String, val apkUrl: String)

    fun checkOnLaunch(a: Activity) {
        if (System.currentTimeMillis() - Prefs.lastUpdateCheck(a) < 24 * 3600 * 1000L) return
        check(a, silent = true)
    }

    fun check(a: Activity, silent: Boolean) {
        thread {
            val r = runCatching { latest() }
            Prefs.setLastUpdateCheck(a)
            a.runOnUiThread {
                if (a.isFinishing) return@runOnUiThread
                val rel = r.getOrNull()
                when {
                    rel == null -> if (!silent) Toast.makeText(a, "No se pudo consultar: ${r.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                    newer(rel.version, BuildConfig.VERSION_NAME) -> AlertDialog.Builder(a)
                        .setTitle("Nueva versión ${rel.version}")
                        .setMessage(rel.notes.ifBlank { "Hay una actualización de Edo-Scanner disponible." })
                        .setPositiveButton("Actualizar") { _, _ -> download(a, rel) }
                        .setNegativeButton("Más tarde", null).show()
                    else -> if (!silent) Toast.makeText(a, "Ya tienes la última versión (${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun latest(): Release {
        val c = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Edo-Scanner")
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        if (c.responseCode == 404) throw IllegalStateException("aún no hay versiones publicadas")
        if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
        val o = JSONObject(c.inputStream.bufferedReader().readText())
        val assets = o.getJSONArray("assets")
        var apk = ""
        for (i in 0 until assets.length()) {
            val as_ = assets.getJSONObject(i)
            if (as_.getString("name").endsWith(".apk")) { apk = as_.getString("browser_download_url"); break }
        }
        if (apk.isEmpty()) throw IllegalStateException("la versión publicada no trae APK")
        return Release(o.getString("tag_name").removePrefix("v"), o.optString("body"), apk)
    }

    fun newer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun download(a: Activity, rel: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a).setTitle("Permitir actualizaciones")
                .setMessage("Android pide que autorices a Edo-Scanner a instalar su propia actualización. Activa el permiso y vuelve a tocar Actualizar.")
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
                }.setNegativeButton("Cancelar", null).show()
            return
        }
        val dlg = AlertDialog.Builder(a).setTitle("Descargando ${rel.version}…").setMessage("0 %").setCancelable(false).show()
        thread {
            val out = File(a.cacheDir, "update.apk")
            val res = runCatching {
                var url = URL(rel.apkUrl)
                var c: HttpURLConnection
                var hops = 0
                while (true) { // seguir redirecciones (GitHub → servidor de descargas)
                    c = url.openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "Edo-Scanner")
                    val code = c.responseCode
                    if (code in 300..399 && hops++ < 5) { url = URL(url, c.getHeaderField("Location")); continue }
                    if (code != 200) throw IllegalStateException("HTTP $code")
                    break
                }
                val total = c.contentLengthLong
                c.inputStream.use { inp -> out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var done = 0L; var n: Int; var last = -1
                    while (inp.read(buf).also { n = it } >= 0) {
                        o.write(buf, 0, n); done += n
                        if (total > 0) { val p = (done * 100 / total).toInt(); if (p != last) { last = p; a.runOnUiThread { dlg.setMessage("$p %") } } }
                    }
                } }
            }
            a.runOnUiThread {
                dlg.dismiss()
                res.onSuccess {
                    val uri = FileProvider.getUriForFile(a, "${a.packageName}.files", out)
                    a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Toast.makeText(a, "Falló la descarga: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }
}
