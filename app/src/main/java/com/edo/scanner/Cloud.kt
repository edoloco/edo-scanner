package com.edo.scanner

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Puente por internet (Supabase). El PC abre la página web, que muestra un QR con un código
 * secreto ("canal"). El teléfono lo escanea y desde ese momento ambos comparten la bandeja.
 */
object Cloud {
    const val PAGE = "https://edoloco.github.io/edo-scanner/"
    private const val HELLO = "Teléfono vinculado"
    private lateinit var ctx: Context
    private val worker = Executors.newSingleThreadExecutor()

    private val url get() = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key get() = BuildConfig.SUPABASE_KEY
    val configured get() = url.startsWith("https://") && key.isNotBlank()

    private fun p() = ctx.getSharedPreferences("edo_cloud", Context.MODE_PRIVATE)
    val channel: String? get() = p().getString("channel", null)
    val linked get() = configured && channel != null

    fun init(c: Context) {
        ctx = c.applicationContext
        Store.onAdded = { item -> if (item.origin == "phone" && linked) { markPending(item.id); flush() } }
    }

    /** Extrae el canal de un QR de la página: .../edo-scanner/#v=<canal> */
    fun channelFromQr(value: String): String? {
        val i = value.indexOf("#v=")
        if (i < 0 || !value.contains("edo-scanner")) return null
        return value.substring(i + 3).trim().takeIf { it.length >= 32 && it.all { c -> c.isLetterOrDigit() } }
    }

    fun link(ch: String, done: (Boolean, String?) -> Unit) {
        worker.execute {
            val r = runCatching {
                rpc("edo_add", JSONObject().put("p_channel", ch).put("p_origin", "phone").put("p_kind", "text")
                    .put("p_name", HELLO).put("p_body", "${Build.MANUFACTURER} ${Build.MODEL}")
                    .put("p_mime", "text/plain").put("p_size", 0).put("p_path", ""))
            }
            if (r.isSuccess) {
                // Lo que ya existía en el servidor no se descarga de nuevo; lo de la bandeja local tampoco se sube.
                p().edit().putString("channel", ch).putStringSet("seen", emptySet()).putStringSet("pending", emptySet()).apply()
                runCatching { poll() }
            }
            Store.notifyServerState()
            done(r.isSuccess, r.exceptionOrNull()?.message)
        }
    }

    fun unlink() { p().edit().remove("channel").apply(); Store.notifyServerState() }

    private fun markPending(id: String) = synchronized(this) {
        p().edit().putStringSet("pending", (p().getStringSet("pending", emptySet())!! + id)).apply()
    }

    /** Sube lo pendiente y trae lo nuevo del PC. Se llama mientras la app está abierta. */
    fun sync() { if (linked) worker.execute { runCatching { upload() }; runCatching { poll() } } }

    private fun flush() = worker.execute { runCatching { upload() } }

    private fun upload() {
        val ch = channel ?: return
        val pending = p().getStringSet("pending", emptySet())!!.toList()
        for (id in pending) {
            val item = Store.get(id)
            if (item != null) {
                var path = ""
                if (item.kind == "file") {
                    val f = Store.fileOf(item)
                    if (f.length() > 50L * 1024 * 1024) { done(id); continue }
                    val safe = item.name.replace(Regex("[^\\w.\\-]+"), "_").takeLast(100).ifBlank { "archivo" }
                    path = "$ch/${UUID.randomUUID()}/$safe"
                    val c = open("$url/storage/v1/object/edo/$path", "POST")
                    c.setRequestProperty("Content-Type", item.mime)
                    c.setFixedLengthStreamingMode(f.length())
                    c.outputStream.use { o -> f.inputStream().use { it.copyTo(o) } }
                    check(c.responseCode in 200..299) { "subida HTTP ${c.responseCode}" }
                }
                val res = rpc("edo_add", JSONObject().put("p_channel", ch).put("p_origin", "phone").put("p_kind", item.kind)
                    .put("p_name", item.name).put("p_body", item.text).put("p_mime", item.mime)
                    .put("p_size", if (item.kind == "file") item.size else item.text.length.toLong()).put("p_path", path))
                JSONObject(res).optString("id").takeIf { it.isNotEmpty() }?.let { seen(it) }
            }
            done(id)
        }
    }

    private fun poll() {
        val ch = channel ?: return
        val arr = JSONArray(rpc("edo_list", JSONObject().put("p_channel", ch)))
        val seen = p().getStringSet("seen", emptySet())!!
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.getJSONObject(i)
            val id = o.getString("id")
            if (id in seen || o.getString("origin") != "pc") { if (id !in seen) seen(id); continue }
            if (o.getString("kind") == "text") {
                Store.addText(o.getString("body"), "pc", "Texto desde el PC")
            } else {
                val path = o.getString("path")
                val c = URL("$url/storage/v1/object/public/edo/" + path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") })
                    .openConnection() as HttpURLConnection
                c.connectTimeout = 20_000; c.readTimeout = 60_000
                check(c.responseCode == 200) { "descarga HTTP ${c.responseCode}" }
                c.inputStream.use { Store.addStream(o.getString("name"), o.getString("mime"), "pc", it, c.contentLengthLong.takeIf { l -> l > 0 } ?: o.getLong("size")) }
            }
            seen(id)
            Notifier.received(ctx, if (o.getString("kind") == "text") "Texto recibido del PC" else "Archivo recibido: ${o.getString("name")}")
        }
    }

    private fun seen(id: String) = synchronized(this) {
        val s = p().getStringSet("seen", emptySet())!!
        p().edit().putStringSet("seen", (s + id).toList().takeLast(500).toSet()).apply()
    }

    private fun done(id: String) = synchronized(this) {
        p().edit().putStringSet("pending", p().getStringSet("pending", emptySet())!! - id).apply()
    }

    private fun open(u: String, method: String): HttpURLConnection =
        (URL(u).openConnection() as HttpURLConnection).apply {
            requestMethod = method; doOutput = method == "POST"
            connectTimeout = 20_000; readTimeout = 120_000
            setRequestProperty("apikey", key)
            setRequestProperty("Authorization", "Bearer $key")
        }

    private fun rpc(fn: String, args: JSONObject): String {
        val c = open("$url/rest/v1/rpc/$fn", "POST")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(args.toString().toByteArray()) }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        check(code in 200..299) { "servidor HTTP $code: ${body.take(200)}" }
        return body
    }
}
