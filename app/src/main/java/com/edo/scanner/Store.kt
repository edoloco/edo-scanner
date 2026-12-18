package com.edo.scanner

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Bandeja compartida entre el teléfono y el PC.
 * Cada elemento es un texto o un archivo, con su dirección (del teléfono al PC o del PC al teléfono).
 */
data class Item(
    val id: String,
    val kind: String,       // "text" | "file"
    val origin: String,     // "phone" | "pc"
    val name: String,
    val text: String = "",
    val mime: String = "text/plain",
    val size: Long = 0,
    val time: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("origin", origin).put("name", name)
        .put("text", text).put("mime", mime).put("size", size).put("time", time)

    companion object {
        fun fromJson(o: JSONObject) = Item(
            o.getString("id"), o.getString("kind"), o.getString("origin"), o.getString("name"),
            o.optString("text"), o.optString("mime", "application/octet-stream"),
            o.optLong("size"), o.optLong("time"),
        )
    }
}

object Store {
    private lateinit var ctx: Context
    private val items = CopyOnWriteArrayList<Item>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    /** Avisa a Cloud de cada elemento nuevo para subirlo si el PC está vinculado. */
    @Volatile var onAdded: ((Item) -> Unit)? = null
    private const val MAX_ITEMS = 200

    val dir: File get() = File(ctx.filesDir, "items").apply { mkdirs() }
    private val index: File get() = File(ctx.filesDir, "items.json")

    fun init(context: Context) {
        ctx = context.applicationContext
        runCatching {
            val arr = JSONArray(index.readText())
            for (i in 0 until arr.length()) items.add(Item.fromJson(arr.getJSONObject(i)))
        }
    }

    fun all(): List<Item> = items.sortedByDescending { it.time }
    fun get(id: String): Item? = items.firstOrNull { it.id == id }
    fun fileOf(item: Item): File = File(dir, item.id)

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun addText(text: String, origin: String = "phone", title: String = "Texto"): Item {
        val it = Item(newId(), "text", origin, title, text = text)
        add(it); return it
    }

    fun addFile(name: String, mime: String, origin: String, write: (File) -> Unit): Item {
        val id = newId()
        val f = File(dir, id)
        write(f)
        val it = Item(id, "file", origin, safeName(name), mime = mime, size = f.length())
        add(it)
        if (origin == "pc") publishToDownloads(it, f)
        return it
    }

    fun addFromUri(uri: Uri, origin: String = "phone"): Item? = runCatching {
        val cr = ctx.contentResolver
        var name = "archivo"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val mime = cr.getType(uri) ?: guessMime(name)
        addFile(name, mime, origin) { f -> cr.openInputStream(uri)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } } }
    }.getOrNull()

    fun addStream(name: String, mime: String, origin: String, input: InputStream, length: Long): Item =
        addFile(name, mime, origin) { f ->
            f.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var left = length
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n); left -= n
                }
            }
        }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        File(dir, id).delete()
        save(); notifyChanged()
    }

    fun clear() {
        items.clear(); dir.listFiles()?.forEach { it.delete() }
        save(); notifyChanged()
    }

    private fun add(item: Item) {
        items.add(item)
        while (items.size > MAX_ITEMS) {
            val oldest = items.minByOrNull { it.time } ?: break
            items.remove(oldest); File(dir, oldest.id).delete()
        }
        save(); notifyChanged()
        onAdded?.invoke(item)
    }

    private fun save() {
        val arr = JSONArray(); items.forEach { arr.put(it.toJson()) }
        runCatching { index.writeText(arr.toString()) }
    }

    fun notifyServerState() = notifyChanged()

    private fun notifyChanged() = main.post { listeners.forEach { it() } }

    private fun newId() = UUID.randomUUID().toString().replace("-", "").take(16)

    private fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").take(120).ifBlank { "archivo" }

    fun guessMime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"

    /** Lo que llega desde el PC también queda visible en Descargas/Edo-Scanner (Android 10+). */
    private fun publishToDownloads(item: Item, f: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, item.name)
                put(MediaStore.Downloads.MIME_TYPE, item.mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Edo-Scanner")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            ctx.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
        }
    }
}
