package com.edo.scanner

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Collections

/**
 * Servidor web mínimo que corre en el teléfono.
 * El PC solo necesita un navegador: abre http://IP-del-teléfono:8080 y escribe el PIN.
 */
class TransferServer(private val ctx: Context, val pin: String) : NanoHTTPD(PORT) {

    private val sessions = Collections.synchronizedSet(mutableSetOf<String>())
    private val rnd = SecureRandom()

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: Exception) {
        json(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "error"))
    }

    private fun route(s: IHTTPSession): Response {
        val uri = s.uri
        when {
            uri == "/" || uri == "/index.html" -> return asset("web/index.html", "text/html; charset=utf-8")
            uri == "/logo.png" -> return asset("logo.png", "image/png")
            uri == "/api/login" && s.method == Method.POST -> {
                val body = readBody(s)
                val given = runCatching { JSONObject(body).optString("pin") }.getOrDefault("")
                if (given != pin) return json(Response.Status.FORBIDDEN, JSONObject().put("ok", false))
                val token = ByteArray(16).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
                sessions.add(token)
                return json(Response.Status.OK, JSONObject().put("ok", true)).apply {
                    addHeader("Set-Cookie", "edo=$token; Path=/; HttpOnly; SameSite=Strict")
                }
            }
        }

        if (!authed(s)) return json(Response.Status.UNAUTHORIZED, JSONObject().put("error", "pin"))

        return when {
            uri == "/api/items" -> {
                val arr = JSONArray(); Store.all().forEach { arr.put(it.toJson()) }
                json(Response.Status.OK, JSONObject().put("items", arr).put("device", android.os.Build.MODEL))
            }
            uri.startsWith("/api/file/") -> {
                val id = uri.removePrefix("/api/file/")
                val item = Store.get(id) ?: return notFound()
                val f = Store.fileOf(item)
                if (!f.exists()) return notFound()
                newFixedLengthResponse(Response.Status.OK, item.mime, FileInputStream(f), f.length()).apply {
                    val inline = s.parameters["dl"] == null
                    val enc = java.net.URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
                    addHeader("Content-Disposition", (if (inline) "inline" else "attachment") + "; filename*=UTF-8''$enc")
                }
            }
            uri == "/api/upload" && s.method == Method.POST -> {
                val name = URLDecoder.decode(s.parameters["name"]?.firstOrNull() ?: "archivo", "UTF-8")
                val len = s.headers["content-length"]?.toLongOrNull() ?: 0L
                val mime = s.headers["content-type"]?.takeIf { it != "application/octet-stream" } ?: Store.guessMime(name)
                val item = Store.addStream(name, mime, "pc", s.inputStream, len)
                Notifier.received(ctx, "Archivo recibido: ${item.name}")
                json(Response.Status.OK, item.toJson())
            }
            uri == "/api/text" && s.method == Method.POST -> {
                val text = JSONObject(readBody(s)).optString("text")
                if (text.isBlank()) return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "vacío"))
                val item = Store.addText(text, "pc", "Texto desde el PC")
                Notifier.received(ctx, "Texto recibido del PC")
                json(Response.Status.OK, item.toJson())
            }
            uri.startsWith("/api/delete/") && s.method == Method.POST -> {
                Store.remove(uri.removePrefix("/api/delete/"))
                json(Response.Status.OK, JSONObject().put("ok", true))
            }
            else -> notFound()
        }
    }

    private fun authed(s: IHTTPSession): Boolean {
        val c = s.headers["cookie"] ?: return false
        return c.split(';').map { it.trim() }.any { it.startsWith("edo=") && sessions.contains(it.removePrefix("edo=")) }
    }

    private fun readBody(s: IHTTPSession): String {
        val len = s.headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0 || len > 5_000_000) return ""
        val buf = ByteArray(len); var read = 0
        while (read < len) { val n = s.inputStream.read(buf, read, len - read); if (n < 0) break; read += n }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    private fun asset(path: String, mime: String): Response =
        newChunkedResponse(Response.Status.OK, mime, ctx.assets.open(path))

    private fun json(st: Response.Status, o: JSONObject): Response =
        newFixedLengthResponse(st, "application/json; charset=utf-8", o.toString())

    private fun notFound() = newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "No encontrado")

    companion object {
        const val PORT = 8080

        /** Direcciones IPv4 locales del teléfono (Wi‑Fi o punto de acceso). */
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
                .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress } }
                .map { it.hostAddress ?: "" }.filter { it.isNotEmpty() }.distinct()
        }.getOrDefault(emptyList())
    }
}
