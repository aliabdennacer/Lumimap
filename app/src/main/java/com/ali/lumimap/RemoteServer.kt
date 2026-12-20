package com.ali.lumimap

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * Tiny HTTP server so a phone on the same Wi-Fi can control the mapping:
 * drag corners, pick visuals, upload media. No libraries needed.
 */
class RemoteServer(private val act: MainActivity) {

    val port = 8080
    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null

    fun start() {
        running = true
        thread(name = "lumimap-http", isDaemon = true) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(port))
                serverSocket = ss
                while (running) {
                    val sock = try { ss.accept() } catch (e: Exception) { if (!running) break else continue }
                    thread(isDaemon = true) {
                        try { handle(sock) } catch (e: Exception) { Log.w("LumiMap", "http", e) }
                        finally { try { sock.close() } catch (_: Exception) {} }
                    }
                }
            } catch (e: Exception) {
                Log.e("LumiMap", "remote server failed", e)
            }
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 60000
        val inp = BufferedInputStream(sock.getInputStream())
        val out = BufferedOutputStream(sock.getOutputStream())
        val request = readLine(inp) ?: return
        val parts = request.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val target = parts[1]
        var length = 0L
        var range: String? = null
        while (true) {
            val h = readLine(inp) ?: break
            if (h.isEmpty()) break
            val c = h.indexOf(':')
            if (c <= 0) continue
            val key = h.substring(0, c).trim()
            if (key.equals("content-length", ignoreCase = true)) length = h.substring(c + 1).trim().toLongOrNull() ?: 0L
            if (key.equals("range", ignoreCase = true)) range = h.substring(c + 1).trim()
        }
        val qi = target.indexOf('?')
        val path = if (qi >= 0) target.substring(0, qi) else target
        val query = parseQuery(if (qi >= 0) target.substring(qi + 1) else "")

        try {
            when {
                path == "/" || path == "/index.html" -> {
                    val html = act.assets.open("remote.html").use { it.readBytes() }
                    send(out, 200, "text/html; charset=utf-8", html)
                }
                path == "/shader-text" -> send(out, 200, "text/plain; charset=utf-8", Shaders.TEXT_FS.trimStart().toByteArray())
                path == "/shader" -> send(out, 200, "text/plain; charset=utf-8", Shaders.EFFECT_FS.trimStart().toByteArray())
                path.startsWith("/media/") -> serveMedia(out, URLDecoder.decode(path.removePrefix("/media/"), "UTF-8"), range)
                path == "/api/upload" && method == "POST" -> {
                    val name = upload(inp, length, query["name"])
                    act.onMediaUploaded(query["s"]?.toIntOrNull(), name)
                    sendJson(out, state())
                }
                path.startsWith("/api/") -> {
                    if (length > 0) skip(inp, length)
                    api(path.removePrefix("/api/"), query)
                    sendJson(out, state())
                }
                else -> send(out, 404, "text/plain", "not found".toByteArray())
            }
        } catch (e: Exception) {
            send(out, 500, "text/plain", (e.message ?: "error").toByteArray())
        }
    }

    private fun api(cmd: String, q: Map<String, String>) {
        when (cmd) {
            "save" -> { q["slot"]?.toIntOrNull()?.let { act.saveSlot(it) }; return }
            "load" -> { q["slot"]?.toIntOrNull()?.let { act.loadSlot(it) }; return }
            "countdown" -> { act.startCountdown(q["n"]?.toIntOrNull() ?: 10); return }
        }
        synchronized(Scene.lock) {
            val s = q["s"]?.toIntOrNull()?.let { Scene.byId(it) } ?: Scene.selectedSurface()
            when (cmd) {
                "state" -> return
                "points" -> if (s != null) {
                    val v = q["p"]?.split(",")?.mapNotNull { it.toFloatOrNull() }
                    if (v != null && v.size == 8) for (i in 0 until 8) s.pts[i] = v[i].coerceIn(-0.5f, 1.5f)
                }
                "select" -> if (s != null) {
                    Scene.selected = Scene.surfaces.indexOf(s)
                    q["c"]?.toIntOrNull()?.let { Scene.corner = it.coerceIn(0, 4) }
                }
                "nudge" -> if (s != null) {
                    val dx = (q["dx"]?.toFloatOrNull() ?: 0f) / 1920f
                    val dy = (q["dy"]?.toFloatOrNull() ?: 0f) / 1080f
                    Scene.nudge(s, Scene.corner, dx, dy)
                }
                "add" -> { val n = q["n"]?.toIntOrNull() ?: 1; if (n > 1) Scene.addMany(n) else Scene.add() }
                "birthday" -> Scene.birthdayParty(q["name"], q["baby"] == "1", q["age"]?.toIntOrNull())
                "dup" -> s?.let { Scene.duplicate(it) }
                "delete" -> s?.let { Scene.remove(it) }
                "reset" -> s?.resetRect()
                "set" -> if (s != null) {
                    q["effect"]?.toIntOrNull()?.let { s.type = ContentType.EFFECT; s.effect = it.coerceIn(0, Effects.names.size - 1) }
                    q["color"]?.let { s.color = parseColor(it) }
                    q["speed"]?.toFloatOrNull()?.let { s.speed = it.coerceIn(0f, 10f) }
                    q["opacity"]?.toFloatOrNull()?.let { s.opacity = it.coerceIn(0f, 1f) }
                    q["visible"]?.let { s.visible = it == "1" || it == "true" }
                    q["name"]?.let { s.name = it.trim().take(30).ifEmpty { null } }
                    q["locked"]?.let { s.locked = it == "1" }
                    q["text"]?.let { tx -> if (tx.isNotBlank()) Scene.setText(s, tx, q["style"]?.toIntOrNull() ?: if (s.type == ContentType.TEXT) s.effect else 1) }
                    q["style"]?.toIntOrNull()?.let { if (s.type == ContentType.TEXT) s.effect = it.coerceIn(0, 3) }
                    q["media"]?.let { m -> if (File(Scene.mediaDir, Media.safeName(m)).exists()) Media.assign(s.id, Media.safeName(m)) }
                }
                "global" -> {
                    q["edit"]?.let { Scene.editing = it == "1" }
                    q["grid"]?.let { Scene.gridAll = it == "1" }
                    q["auto"]?.let { Scene.autoShow = it == "1" }
                    q["party"]?.let { Scene.party = it == "1" }
                    q["clean"]?.let { Scene.clean = it == "1" }
                    q["blackout"]?.let { Scene.blackout = it == "1" }
                    q["sound"]?.let { Scene.videoSound = it == "1" }
                    q["interval"]?.toFloatOrNull()?.let { Scene.autoInterval = it.coerceIn(2f, 120f) }
                }
                "deletemedia" -> q["media"]?.let { m ->
                    val name = Media.safeName(m)
                    Scene.surfaces.filter { it.media == name }.forEach { it.media = null; it.type = ContentType.EFFECT }
                    File(Scene.mediaDir, name).delete()
                }
            }
            Scene.changed()
        }
    }

    private fun state(): JSONObject = synchronized(Scene.lock) {
        Scene.toJson().apply {
            put("selected", Scene.selectedSurface()?.id ?: -1)
            put("corner", Scene.corner)
            put("editing", Scene.editing)
            put("blackout", Scene.blackout)
            put("grid", Scene.gridAll)
            put("effects", JSONArray(Effects.names))
            put("birthdayEffects", JSONArray(Effects.birthday.toList()))
            val cs = Scene.countdownStart
            put("countdown", if (cs == 0L) -1.0 else (android.os.SystemClock.elapsedRealtime() - cs) / 1000.0)
            put("countdownFrom", Scene.countdownFrom)
            put("media", JSONArray(Media.files()))
            put("slots", JSONArray(act.slotInfo()))
        }
    }

    /** Streams a media file to the phone preview, with Range support so phone browsers can play videos. */
    private fun serveMedia(out: OutputStream, rawName: String, range: String?) {
        val name = Media.safeName(rawName)
        val f = File(Scene.mediaDir, name)
        val type = Media.typeOf(name)
        if (type == null || !f.isFile) { send(out, 404, "text/plain", "not found".toByteArray()); return }
        val ext = name.substringAfterLast('.').lowercase()
        val mime = when (ext) {
            "mp4", "m4v" -> "video/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"; "ts" -> "video/mp2t"; "png" -> "image/png"; "webp" -> "image/webp"
            "gif" -> "image/gif"; "bmp" -> "image/bmp"; else -> "image/jpeg"
        }
        val total = f.length()
        var start = 0L
        var end = total - 1
        var partial = false
        val m = range?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) }
        if (m != null && total > 0) {
            val a = m.groupValues[1]; val b = m.groupValues[2]
            if (a.isNotEmpty()) { start = a.toLong(); if (b.isNotEmpty()) end = minOf(b.toLong(), total - 1) }
            else if (b.isNotEmpty()) start = maxOf(0L, total - b.toLong())
            if (start > end) { send(out, 416, "text/plain", ByteArray(0)); return }
            partial = true
        }
        val len = end - start + 1
        val head = StringBuilder()
        head.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        head.append("Content-Type: $mime\r\nContent-Length: $len\r\nAccept-Ranges: bytes\r\n")
        if (partial) head.append("Content-Range: bytes $start-$end/$total\r\n")
        head.append("Cache-Control: max-age=3600\r\nConnection: close\r\n\r\n")
        out.write(head.toString().toByteArray())
        java.io.RandomAccessFile(f, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(1 shl 16)
            var left = len
            while (left > 0) {
                val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                left -= n
            }
        }
        out.flush()
    }

    private fun upload(inp: InputStream, length: Long, rawName: String?): String {
        if (length <= 0) throw IllegalArgumentException("empty upload")
        val name = Media.safeName(rawName)
        if (Media.typeOf(name) == null) throw IllegalArgumentException("unsupported file type")
        val tmp = File(Scene.mediaDir, "$name.part")
        tmp.outputStream().buffered(1 shl 16).use { o ->
            val buf = ByteArray(1 shl 16)
            var left = length
            while (left > 0) {
                val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw IllegalStateException("upload interrupted")
                o.write(buf, 0, n)
                left -= n
            }
        }
        val dest = File(Scene.mediaDir, name)
        dest.delete()
        if (!tmp.renameTo(dest)) throw IllegalStateException("cannot save file")
        return name
    }

    private fun skip(inp: InputStream, length: Long) {
        var left = length
        val buf = ByteArray(8192)
        while (left > 0) {
            val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            left -= n
        }
    }

    private fun readLine(inp: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
        return sb.toString()
    }

    private fun parseQuery(s: String): Map<String, String> {
        val m = HashMap<String, String>()
        if (s.isEmpty()) return m
        for (pair in s.split("&")) {
            val i = pair.indexOf('=')
            try {
                if (i > 0) m[URLDecoder.decode(pair.substring(0, i), "UTF-8")] = URLDecoder.decode(pair.substring(i + 1), "UTF-8")
                else if (pair.isNotEmpty()) m[URLDecoder.decode(pair, "UTF-8")] = ""
            } catch (_: Exception) {}
        }
        return m
    }

    private fun sendJson(out: OutputStream, o: JSONObject) =
        send(out, 200, "application/json; charset=utf-8", o.toString().toByteArray())

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) { 200 -> "OK"; 404 -> "Not Found"; else -> "Error" }
        out.write(("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(body)
        out.flush()
    }
}
