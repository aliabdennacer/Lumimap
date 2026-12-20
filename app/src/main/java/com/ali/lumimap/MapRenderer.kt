package com.ali.lumimap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.SystemClock
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import android.util.Log
import android.view.Surface as AndroidSurface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

private const val TAG = "LumiMap"

class MapRenderer : GLSurfaceView.Renderer {

    private class Prog(val id: Int) {
        val aPos = GLES20.glGetAttribLocation(id, "aPos")
        val aTex = GLES20.glGetAttribLocation(id, "aTex")
        val uTime = GLES20.glGetUniformLocation(id, "uTime")
        val uColor = GLES20.glGetUniformLocation(id, "uColor")
        val uOpacity = GLES20.glGetUniformLocation(id, "uOpacity")
        val uEffect = GLES20.glGetUniformLocation(id, "uEffect")
        val uTex = GLES20.glGetUniformLocation(id, "uTex")
        val uSt = GLES20.glGetUniformLocation(id, "uSt")
        val uCol = GLES20.glGetUniformLocation(id, "uCol")
        val uCount = GLES20.glGetUniformLocation(id, "uCount")
        val uSeed = GLES20.glGetUniformLocation(id, "uSeed")
        val uZoom = GLES20.glGetUniformLocation(id, "uZoom")
        val uFade = GLES20.glGetUniformLocation(id, "uFade")
        val uShape = GLES20.glGetUniformLocation(id, "uShape")
        val uKB = GLES20.glGetUniformLocation(id, "uKB")
        val uAspect = GLES20.glGetUniformLocation(id, "uAspect")
        val uFeather = GLES20.glGetUniformLocation(id, "uFeather")
    }

    private class ImageSlot(val name: String, val tex: Int)
    private class TextSlot(val key: String, val tex: Int)

    private class VideoSlot(val name: String, file: File, sound: Boolean) {
        val tex: Int
        val st: SurfaceTexture
        val matrix = FloatArray(16)
        private val surface: AndroidSurface
        private val player = MediaPlayer()
        @Volatile private var frameReady = false
        private var soundOn = sound

        init {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            tex = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            st = SurfaceTexture(tex)
            st.setOnFrameAvailableListener { frameReady = true }
            surface = AndroidSurface(st)
            Matrix.setIdentityM(matrix, 0)
            try {
                player.setDataSource(file.absolutePath)
                player.setSurface(surface)
                player.isLooping = true
                val v = if (sound) 1f else 0f
                player.setVolume(v, v)
                player.setOnPreparedListener { it.start() }
                player.setOnErrorListener { _, what, extra -> Log.e(TAG, "video error $what/$extra"); true }
                player.prepareAsync()
            } catch (e: Exception) {
                Log.e(TAG, "cannot open video $name", e)
            }
        }

        fun update() {
            if (frameReady) {
                frameReady = false
                try { st.updateTexImage(); st.getTransformMatrix(matrix) } catch (e: Exception) { Log.w(TAG, "updateTexImage", e) }
            }
        }

        fun setSound(on: Boolean) {
            if (on == soundOn) return
            soundOn = on
            val v = if (on) 1f else 0f
            try { player.setVolume(v, v) } catch (_: Exception) {}
        }

        fun release(deleteTex: Boolean) {
            try { player.release() } catch (_: Exception) {}
            try { surface.release() } catch (_: Exception) {}
            try { st.release() } catch (_: Exception) {}
            if (deleteTex) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        }
    }

    private lateinit var effectProg: Prog
    private lateinit var imageProg: Prog
    private lateinit var videoProg: Prog
    private lateinit var textProg: Prog
    private lateinit var lineProg: Prog

    private var width = 1920
    private var height = 1080
    private val quadBuf = floatBuffer(4 * 5)
    private val lineBuf = floatBuffer(16)
    private val q = FloatArray(4)
    private val uvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
    private var lastNanos = 0L
    private var clock = 0f

    private val images = HashMap<Int, ImageSlot>()
    private val videos = HashMap<Int, VideoSlot>()
    private val texts = HashMap<Int, TextSlot>()
    private val countTex = HashMap<String, Int>()   // countdown digits and message
    private val music = FloatArray(3)               // level, beat pulse, active
    private var qrTex = 0
    private var qrFor = ""
    private val wishStart = HashMap<Int, Long>()
    // crossfade between visuals
    private val shownEffect = HashMap<Int, Int>()
    private val prevEffect = HashMap<Int, Int>()
    private val fadeStart = HashMap<Int, Float>()
    private val FADE = 0.9f
    // photo slideshow
    private val slideTex = LinkedHashMap<String, Int>(8, 0.75f, true)
    private var slideList: List<String> = emptyList()
    private var slideListAt = -10f
    private val overlaySurface = Surface(-1).apply {
        floatArrayOf(0.12f, 0.25f, 0.88f, 0.25f, 0.88f, 0.75f, 0.12f, 0.75f).copyInto(pts)
        type = ContentType.TEXT
        effect = 1
    }
    private class Countdown(val t: Float, val n: Int)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A fresh GL context: old textures are gone.
        videos.values.forEach { it.release(false) }
        videos.clear()
        images.clear()
        texts.clear()
        countTex.clear()
        qrTex = 0; qrFor = ""
        slideTex.clear()
        effectProg = Prog(buildProgram(Shaders.QUAD_VS, Shaders.EFFECT_FS))
        imageProg = Prog(buildProgram(Shaders.QUAD_VS, Shaders.IMAGE_FS))
        videoProg = Prog(buildProgram(Shaders.QUAD_VS, Shaders.VIDEO_FS))
        textProg = Prog(buildProgram(Shaders.QUAD_VS, Shaders.TEXT_FS))
        lineProg = Prog(buildProgram(Shaders.LINE_VS, Shaders.LINE_FS))
        GLES20.glClearColor(0f, 0f, 0f, 1f)
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w; height = h
        GLES20.glViewport(0, 0, w, h)
    }

    /** Called from the GL thread when the activity pauses. */
    fun releaseMedia() {
        videos.values.forEach { it.release(true) }
        videos.clear()
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastNanos = now
        clock += dt

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        synchronized(Scene.lock) {
            syncMedia()
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            val cd = countdownState()
            MusicEngine.sample(dt, music)
            val boost = if (music[2] > 0f) 1f + 1.6f * music[1] + 0.6f * music[0] else 1f
            val nowRt = SystemClock.elapsedRealtime()
            val burstT = if (Scene.burstStart != 0L) (nowRt - Scene.burstStart) / 1000f else -1f
            if (burstT > Scene.burstSeconds) Scene.burstStart = 0L
            val flashT = if (Scene.flashStart != 0L) (nowRt - Scene.flashStart) / 1000f else -1f
            if (flashT > 1.5f) Scene.flashStart = 0L
            for ((idx, s) in Scene.surfaces.withIndex()) {
                s.phase += dt * s.speed * boost
                if (s.phase > 36000f) s.phase -= 36000f
                if (Scene.blackout || !s.visible || s.type == ContentType.MASK) continue
                val visual = s.type != ContentType.TEXT && s.type != ContentType.WISHES && s.type != ContentType.QR
                when {
                    cd != null && drawCountdown(s, cd) -> {}
                    s.type == ContentType.SLIDES && !Scene.gridAll && burstT < 0f && drawSlides(s) -> {}
                    burstT in 0f..Scene.burstSeconds && visual -> drawBurst(s, burstT)
                    else -> drawSurface(s, idx)
                }
                if (music[2] > 0f && s.type != ContentType.QR) musicOverlay()
                if (flashT >= 0f) flashOverlay(exp(-flashT * 3.2f) * 0.85f)
            }
            // masks go on top: they black out areas that must not be lit
            if (!Scene.blackout) for (s in Scene.surfaces) if (s.visible && s.type == ContentType.MASK) drawMask(s)
            if (cd != null && !Scene.blackout && Scene.surfaces.none { it.visible && it.type == ContentType.TEXT }) {
                overlaySurface.text = Scene.partyMessage
                overlaySurface.phase += dt
                drawCountdown(overlaySurface, cd)
            }
            if (Scene.editing) drawOverlay()
            if (Scene.calibrate) drawCalibration()
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    // ---------- media ----------

    private fun syncMedia() {
        val live = HashSet<Int>()
        for (s in Scene.surfaces) {
            live.add(s.id)
            val name = s.media
            if (s.type == ContentType.IMAGE && name != null) {
                val cur = images[s.id]
                if (cur == null || cur.name != name) {
                    cur?.let { deleteTex(it.tex) }
                    images[s.id] = ImageSlot(name, loadImage(File(Scene.mediaDir, name)))
                }
            } else {
                images.remove(s.id)?.let { deleteTex(it.tex) }
            }
            val shown: String? = when (s.type) {
                ContentType.TEXT -> s.text
                ContentType.WISHES -> Scene.wishDisplay(System.currentTimeMillis()).let { (t, start) -> wishStart[s.id] = start; t }
                else -> null
            }
            if (shown != null) {
                val ribbon = s.effect == 3
                val key = shown + "|" + aspectBucket(s) + "|" + ribbon
                val cur = texts[s.id]
                if (cur == null || cur.key != key) {
                    cur?.let { deleteTex(it.tex) }
                    // the ribbon band is 0.8 wide x 0.6 tall of the surface
                    texts[s.id] = TextSlot(key, makeTextTexture(if (ribbon) shown.replace("\n", " ") else shown, aspectBucket(s) / 4f * if (ribbon) 1.33f else 1f))
                }
            } else {
                texts.remove(s.id)?.let { deleteTex(it.tex) }
            }
            if (s.type == ContentType.VIDEO && name != null) {
                var cur = videos[s.id]
                if (cur == null || cur.name != name) {
                    cur?.release(true)
                    cur = VideoSlot(name, File(Scene.mediaDir, name), Scene.videoSound)
                    videos[s.id] = cur
                }
                cur.setSound(Scene.videoSound)
                cur.update()
            } else {
                videos.remove(s.id)?.release(true)
            }
        }
        val itI = images.entries.iterator()
        while (itI.hasNext()) { val e = itI.next(); if (e.key !in live) { deleteTex(e.value.tex); itI.remove() } }
        val itT = texts.entries.iterator()
        while (itT.hasNext()) { val e = itT.next(); if (e.key !in live) { deleteTex(e.value.tex); itT.remove() } }
        val itV = videos.entries.iterator()
        while (itV.hasNext()) { val e = itV.next(); if (e.key !in live) { e.value.release(true); itV.remove() } }
    }

    private fun loadImage(f: File): Int {
        if (!f.exists()) return 0
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
            val bmp: Bitmap = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return 0
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            bmp.recycle()
            ids[0]
        } catch (e: Throwable) {
            Log.e(TAG, "cannot load image ${f.name}", e); 0
        }
    }

    /** Surface width/height on screen, in quarter steps, so text isn't squashed. */
    private fun aspectBucket(s: Surface): Int {
        val p = s.pts
        val w = (hypot(p[2] - p[0], p[3] - p[1]) + hypot(p[4] - p[6], p[5] - p[7])) / 2f * width
        val h = (hypot(p[6] - p[0], p[7] - p[1]) + hypot(p[4] - p[2], p[5] - p[3])) / 2f * height
        val a = if (h < 1f) 4f else (w / h)
        return (a * 4f).toInt().coerceIn(1, 40)
    }

    private fun makeTextTexture(text: String, aspect: Float): Int = try {
        val h = 512
        val w = (h * aspect).toInt().coerceIn(256, 2048)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val lines = text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(" ") }
        paint.textSize = 100f
        val widest = lines.maxOf { paint.measureText(it) }.coerceAtLeast(1f)
        val byWidth = 100f * (w * 0.9f) / widest
        val byHeight = (h * 0.86f) / (lines.size * 1.18f)
        paint.textSize = minOf(byWidth, byHeight)
        val lineH = paint.textSize * 1.18f
        val fm = paint.fontMetrics
        var y = h / 2f - lineH * (lines.size - 1) / 2f - (fm.ascent + fm.descent) / 2f
        for (l in lines) { c.drawText(l, w / 2f, y, paint); y += lineH }
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        ids[0]
    } catch (e: Throwable) {
        Log.e(TAG, "text texture", e); 0
    }

    private fun deleteTex(t: Int) { if (t != 0) GLES20.glDeleteTextures(1, intArrayOf(t), 0) }

    // ---------- drawing ----------

    // ---------- countdown show ----------

    private fun countdownState(): Countdown? {
        val start = Scene.countdownStart
        if (start == 0L) {
            if (countTex.isNotEmpty()) { countTex.values.forEach { deleteTex(it) }; countTex.clear() }
            return null
        }
        val t = (SystemClock.elapsedRealtime() - start) / 1000f
        if (t > Scene.countdownFrom + Scene.FINALE_SECONDS) {
            Scene.countdownStart = 0L
            Scene.changed()
            return null
        }
        return Countdown(t.coerceAtLeast(0f), Scene.countdownFrom)
    }

    private fun cachedText(text: String, s: Surface): Int {
        val bucket = aspectBucket(s)
        val key = "$text|$bucket"
        return countTex.getOrPut(key) { makeTextTexture(text, bucket / 4f) }
    }

    private fun easeOut(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c) * (1f - c) * (1f - c) }

    /** Draws a surface during the countdown/finale. Returns false to fall back to normal drawing. */
    private fun drawCountdown(s: Surface, cd: Countdown): Boolean {
        fillQuad(s)
        if (s.type == ContentType.TEXT) {
            val tex: Int
            val zoom: Float
            var fade = 1f
            if (cd.t < cd.n) {
                val sec = cd.t.toInt()
                val f = cd.t - sec
                tex = cachedText((cd.n - sec).toString(), s)
                zoom = 0.4f + 0.6f * easeOut(f / 0.35f)
                if (f > 0.85f) fade = (1f - f) / 0.15f
            } else {
                val msg = s.text ?: Scene.partyMessage
                tex = cachedText(msg, s)
                zoom = 0.35f + 0.65f * easeOut((cd.t - cd.n) / 0.7f)
            }
            if (tex == 0) return false
            val p = textProg
            GLES20.glUseProgram(p.id)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glUniform1i(p.uTex, 0)
            GLES20.glUniform1i(p.uEffect, Scene.partyTextStyle())
            GLES20.glUniform1f(p.uTime, s.phase)
            GLES20.glUniform1f(p.uZoom, zoom)
            GLES20.glUniform1f(p.uFade, fade)
            val tc = Scene.partyTextColor()
            GLES20.glUniform3f(p.uColor, ((tc shr 16) and 0xFF) / 255f, ((tc shr 8) and 0xFF) / 255f, (tc and 0xFF) / 255f)
            GLES20.glUniform1f(p.uOpacity, s.opacity)
            shapeUniforms(p, s)
            drawQuad(p)
        } else {
            val p = effectProg
            GLES20.glUseProgram(p.id)
            val counting = cd.t < cd.n
            GLES20.glUniform1i(p.uEffect, if (counting) 22 else 23)
            GLES20.glUniform1f(p.uTime, if (counting) cd.t else cd.t - cd.n)
            GLES20.glUniform1f(p.uCount, cd.n.toFloat())
            GLES20.glUniform1f(p.uSeed, (s.id % 50).toFloat())
            GLES20.glUniform3f(p.uColor, 0.3f, 0.6f, 1f)
            GLES20.glUniform1f(p.uOpacity, s.opacity)
            shapeUniforms(p, s)
            drawQuad(p)
        }
        return true
    }

    private fun shapeUniforms(p: Prog, s: Surface) {
        if (p.uAspect >= 0) GLES20.glUniform1f(p.uAspect, aspectBucket(s) / 4f)
        GLES20.glUniform1f(p.uShape, s.shape.toFloat())
        GLES20.glUniform1f(p.uFeather, s.feather)
    }

    /** Your uploaded photos, one after another, with slow zoom/pan and crossfades. */
    private fun drawSlides(s: Surface): Boolean {
        if (clock - slideListAt > 3f) {
            slideList = Media.files().filter { Media.typeOf(it) == ContentType.IMAGE }.sorted()
            slideListAt = clock
        }
        val list = slideList
        if (list.isEmpty()) return false
        val dur = 6f; val trans = 1.2f
        val tt = clock + s.id * 1.7f
        val i = (tt / dur).toInt()
        val lt = tt - i * dur
        fillQuad(s)
        drawSlide(s, list[i % list.size], i, lt / dur, s.opacity)
        if (lt > dur - trans && list.size > 1) drawSlide(s, list[(i + 1) % list.size], i + 1, 0f, s.opacity * (lt - (dur - trans)) / trans)
        return true
    }

    private fun drawSlide(s: Surface, name: String, n: Int, prog: Float, alpha: Float) {
        val tex = slideTex[name] ?: loadImage(File(Scene.mediaDir, name)).also { t ->
            slideTex[name] = t
            while (slideTex.size > 4) {
                val eldest = slideTex.keys.first()
                deleteTex(slideTex.remove(eldest) ?: 0)
            }
        }
        if (tex == 0) return
        val p = imageProg
        GLES20.glUseProgram(p.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(p.uTex, 0)
        val dir = if (n % 2 == 0) 1f else -1f
        GLES20.glUniform3f(p.uKB, 0.04f + 0.12f * prog, dir * 0.04f * prog, -0.02f * prog)
        GLES20.glUniform1f(p.uOpacity, alpha)
        shapeUniforms(p, s)
        drawQuad(p)
    }

    private fun drawMask(s: Surface) {
        fillQuad(s)
        val p = effectProg
        GLES20.glUseProgram(p.id)
        GLES20.glUniform1i(p.uEffect, 0)
        GLES20.glUniform3f(p.uColor, 0f, 0f, 0f)
        GLES20.glUniform1f(p.uOpacity, 1f)
        shapeUniforms(p, s)
        drawQuad(p)
    }

    private fun drawBurst(s: Surface, t: Float) {
        fillQuad(s)
        val p = effectProg
        GLES20.glUseProgram(p.id)
        GLES20.glUniform1i(p.uEffect, Scene.burstEffect)
        GLES20.glUniform1f(p.uTime, t)
        GLES20.glUniform1f(p.uSeed, (s.id % 50).toFloat())
        GLES20.glUniform3f(p.uColor, ((s.color shr 16) and 0xFF) / 255f, ((s.color shr 8) and 0xFF) / 255f, (s.color and 0xFF) / 255f)
        val fadeOut = ((Scene.burstSeconds - t) / 0.8f).coerceIn(0f, 1f)
        GLES20.glUniform1f(p.uOpacity, s.opacity * fadeOut)
        shapeUniforms(p, s)
        drawQuad(p)
    }

    private fun flashOverlay(a: Float) {
        if (a < 0.01f) return
        val p = lineProg
        GLES20.glUseProgram(p.id)
        quadBuf.position(0)
        GLES20.glEnableVertexAttribArray(p.aPos)
        GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 20, quadBuf)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glUniform4f(p.uCol, 0.85f, 0.93f, 1f, a)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDisableVertexAttribArray(p.aPos)
    }

    /** Dims the surface between beats and flashes it on each beat. Uses the quad already in quadBuf. */
    private fun musicOverlay() {
        val p = lineProg
        GLES20.glUseProgram(p.id)
        quadBuf.position(0)
        GLES20.glEnableVertexAttribArray(p.aPos)
        GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 20, quadBuf)
        val dim = (1f - (0.4f + 0.6f * music[0])) * 0.6f
        if (dim > 0.01f) {
            GLES20.glUniform4f(p.uCol, 0f, 0f, 0f, dim)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
        }
        if (music[1] > 0.02f) {
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            GLES20.glUniform4f(p.uCol, 0.55f, 0.75f, 1f, music[1] * 0.32f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
        GLES20.glDisableVertexAttribArray(p.aPos)
    }

    /** QR code for guests (links to the wishes page). */
    private fun ensureQr(): Boolean {
        val url = Scene.wishUrl
        if (url.isEmpty()) return false
        if (url != qrFor || qrTex == 0) {
            deleteTex(qrTex)
            qrFor = url
            qrTex = try {
                val size = 512
                val m = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
                val px = IntArray(size * size)
                for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) 0xFF000000.toInt() else -1
                val bmp = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                bmp.recycle()
                ids[0]
            } catch (e: Exception) { Log.e(TAG, "qr", e); 0 }
        }
        return qrTex != 0
    }

    /** Bright frame with corner targets, so a phone photo can find the projector's edges. */
    private fun drawCalibration() {
        val p = lineProg
        GLES20.glUseProgram(p.id)
        GLES20.glEnableVertexAttribArray(p.aPos)
        GLES20.glUniform4f(p.uCol, 1f, 1f, 1f, 1f)
        val tx = 6f / width * 2f; val ty = 6f / height * 2f
        fun rect(x0: Float, y0: Float, x1: Float, y1: Float) {
            lineBuf.clear(); lineBuf.put(x0).put(y0).put(x1).put(y0).put(x1).put(y1).put(x0).put(y1); lineBuf.position(0)
            GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 8, lineBuf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
        }
        rect(-1f, 1f - ty, 1f, 1f); rect(-1f, -1f, 1f, -1f + ty)
        rect(-1f, -1f, -1f + tx, 1f); rect(1f - tx, -1f, 1f, 1f)
        val cx = 40f / width * 2f; val cy = 40f / height * 2f
        GLES20.glUniform4f(p.uCol, 0f, 0.9f, 1f, 1f)
        rect(-1f, 1f - cy, -1f + cx, 1f); rect(1f - cx, 1f - cy, 1f, 1f)
        rect(1f - cx, -1f, 1f, -1f + cy); rect(-1f, -1f, -1f + cx, -1f + cy)
        GLES20.glUniform4f(p.uCol, 1f, 1f, 1f, 0.5f)
        rect(-tx / 3f, -0.06f, tx / 3f, 0.06f); rect(-0.035f, -ty / 3f, 0.035f, ty / 3f)
        GLES20.glDisableVertexAttribArray(p.aPos)
    }

    private fun fillQuad(s: Surface) {
        computeQ(s.pts)
        quadBuf.clear()
        for (i in 0 until 4) {
            quadBuf.put(s.pts[i * 2] * 2f - 1f).put(1f - s.pts[i * 2 + 1] * 2f)
            quadBuf.put(uvs[i * 2] * q[i]).put(uvs[i * 2 + 1] * q[i]).put(q[i])
        }
        quadBuf.position(0)
    }

    private fun drawQuad(p: Prog) {
        quadBuf.position(0)
        GLES20.glEnableVertexAttribArray(p.aPos)
        GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 20, quadBuf)
        quadBuf.position(2)
        GLES20.glEnableVertexAttribArray(p.aTex)
        GLES20.glVertexAttribPointer(p.aTex, 3, GLES20.GL_FLOAT, false, 20, quadBuf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
        GLES20.glDisableVertexAttribArray(p.aPos)
        GLES20.glDisableVertexAttribArray(p.aTex)
    }

    private fun drawSurface(s: Surface, index: Int) {
        fillQuad(s)

        val img = images[s.id]
        val txt = texts[s.id]
        val vid = videos[s.id]
        var opMul = 1f
        val p: Prog
        when {
            !Scene.gridAll && s.type == ContentType.IMAGE && img != null && img.tex != 0 -> {
                p = imageProg
                GLES20.glUseProgram(p.id)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, img.tex)
                GLES20.glUniform1i(p.uTex, 0)
                GLES20.glUniform3f(p.uKB, 0f, 0f, 0f)
            }
            !Scene.gridAll && s.type == ContentType.QR && ensureQr() -> {
                p = imageProg
                GLES20.glUseProgram(p.id)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, qrTex)
                GLES20.glUniform1i(p.uTex, 0)
                GLES20.glUniform3f(p.uKB, 0f, 0f, 0f)
            }
            !Scene.gridAll && (s.type == ContentType.TEXT || s.type == ContentType.WISHES) && txt != null && txt.tex != 0 -> {
                p = textProg
                GLES20.glUseProgram(p.id)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, txt.tex)
                GLES20.glUniform1i(p.uTex, 0)
                GLES20.glUniform1i(p.uEffect, s.effect.coerceIn(0, 3))
                GLES20.glUniform1f(p.uTime, s.phase)
                var zoom = 1f
                var fade = 1f
                if (s.type == ContentType.WISHES) {
                    val start = wishStart[s.id] ?: 0L
                    if (start > 0L) {
                        val age = (System.currentTimeMillis() - start) / 1000f
                        zoom = 0.55f + 0.45f * easeOut(age / 0.7f)
                        fade = (age / 0.3f).coerceIn(0f, 1f)
                    }
                }
                GLES20.glUniform1f(p.uZoom, zoom)
                GLES20.glUniform1f(p.uFade, fade)
                GLES20.glUniform3f(
                    p.uColor,
                    ((s.color shr 16) and 0xFF) / 255f,
                    ((s.color shr 8) and 0xFF) / 255f,
                    (s.color and 0xFF) / 255f
                )
            }
            !Scene.gridAll && s.type == ContentType.VIDEO && vid != null -> {
                p = videoProg
                GLES20.glUseProgram(p.id)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, vid.tex)
                GLES20.glUniform1i(p.uTex, 0)
                GLES20.glUniformMatrix4fv(p.uSt, 1, false, vid.matrix, 0)
            }
            else -> {
                p = effectProg
                GLES20.glUseProgram(p.id)
                val effect = when {
                    Scene.gridAll -> Effects.GRID
                    s.type != ContentType.EFFECT -> Effects.GRID // media missing / still loading
                    Scene.autoShow -> {
                        val list = Scene.autoList()
                        val base = list.indexOf(s.effect).coerceAtLeast(0)
                        val step = if (music[2] > 0f) MusicEngine.beatCount / 16 else (clock / Scene.autoInterval).toInt()
                        list[(base + step + index) % list.size]
                    }
                    else -> s.effect
                }
                GLES20.glUniform1f(p.uTime, s.phase)
                GLES20.glUniform3f(
                    p.uColor,
                    ((s.color shr 16) and 0xFF) / 255f,
                    ((s.color shr 8) and 0xFF) / 255f,
                    (s.color and 0xFF) / 255f
                )
                // smooth crossfade when the visual changes
                val last = shownEffect[s.id]
                if (last == null) shownEffect[s.id] = effect
                else if (last != effect) { prevEffect[s.id] = last; shownEffect[s.id] = effect; fadeStart[s.id] = clock }
                val fs = fadeStart[s.id]
                if (fs != null && clock - fs < FADE) {
                    GLES20.glUniform1i(p.uEffect, prevEffect[s.id] ?: effect)
                    GLES20.glUniform1f(p.uOpacity, s.opacity)
                    shapeUniforms(p, s)
                    drawQuad(p)
                    opMul = (clock - fs) / FADE
                }
                GLES20.glUniform1i(p.uEffect, effect)
            }
        }
        GLES20.glUniform1f(p.uOpacity, s.opacity * opMul)
        shapeUniforms(p, s)

        quadBuf.position(0)
        GLES20.glEnableVertexAttribArray(p.aPos)
        GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 20, quadBuf)
        quadBuf.position(2)
        GLES20.glEnableVertexAttribArray(p.aTex)
        GLES20.glVertexAttribPointer(p.aTex, 3, GLES20.GL_FLOAT, false, 20, quadBuf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
        GLES20.glDisableVertexAttribArray(p.aPos)
        GLES20.glDisableVertexAttribArray(p.aTex)
    }

    /**
     * Projective texture weights for a quad (TL, TR, BR, BL), from the
     * intersection of its diagonals. Gives a true perspective warp, not the
     * "bent" look of two affine triangles.
     */
    private fun computeQ(p: FloatArray) {
        val x0 = p[0]; val y0 = p[1]; val x1 = p[2]; val y1 = p[3]
        val x2 = p[4]; val y2 = p[5]; val x3 = p[6]; val y3 = p[7]
        val ax = x2 - x0; val ay = y2 - y0
        val bx = x3 - x1; val by = y3 - y1
        val den = ax * by - ay * bx
        q.fill(1f)
        if (abs(den) < 1e-9f) return
        val t = ((x1 - x0) * by - (y1 - y0) * bx) / den
        val u = ((x1 - x0) * ay - (y1 - y0) * ax) / den
        if (t <= 0f || t >= 1f || u <= 0f || u >= 1f) return // not convex: fall back to affine
        val l02 = hypot(ax, ay); val l13 = hypot(bx, by)
        val d0 = t * l02; val d2 = (1f - t) * l02
        val d1 = u * l13; val d3 = (1f - u) * l13
        q[0] = (d0 + d2) / d2
        q[1] = (d1 + d3) / d3
        q[2] = (d2 + d0) / d0
        q[3] = (d3 + d1) / d1
    }

    private fun drawOverlay() {
        val p = lineProg
        GLES20.glUseProgram(p.id)
        GLES20.glEnableVertexAttribArray(p.aPos)
        for ((idx, s) in Scene.surfaces.withIndex()) {
            val sel = idx == Scene.selected
            lineBuf.clear()
            for (i in 0 until 4) lineBuf.put(s.pts[i * 2] * 2f - 1f).put(1f - s.pts[i * 2 + 1] * 2f)
            lineBuf.position(0)
            GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 8, lineBuf)
            if (sel) GLES20.glUniform4f(p.uCol, 0f, 1f, 1f, 1f) else GLES20.glUniform4f(p.uCol, 1f, 1f, 1f, 0.45f)
            GLES20.glLineWidth(if (sel) 4f else 2f)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, 4)
            if (!sel) continue

            if (Scene.corner in 0..3) {
                // crosshair through the active corner, helps line up with real edges
                val cx = s.pts[Scene.corner * 2] * 2f - 1f
                val cy = 1f - s.pts[Scene.corner * 2 + 1] * 2f
                lineBuf.clear(); lineBuf.put(-1f).put(cy).put(1f).put(cy).put(cx).put(-1f).put(cx).put(1f); lineBuf.position(0)
                GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 8, lineBuf)
                GLES20.glUniform4f(p.uCol, 1f, 1f, 0f, 0.35f)
                GLES20.glLineWidth(1f)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, 4)
            }
            for (i in 0 until 4) {
                val active = i == Scene.corner
                square(s.pts[i * 2], s.pts[i * 2 + 1], if (active) 14f else 8f)
                if (active) GLES20.glUniform4f(p.uCol, 1f, 0.9f, 0f, 1f) else GLES20.glUniform4f(p.uCol, 0f, 1f, 1f, 1f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
            }
            if (Scene.corner == 4) {
                val cx = (s.pts[0] + s.pts[2] + s.pts[4] + s.pts[6]) / 4f
                val cy = (s.pts[1] + s.pts[3] + s.pts[5] + s.pts[7]) / 4f
                square(cx, cy, 18f)
                GLES20.glUniform4f(p.uCol, 1f, 0.2f, 0.9f, 1f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 4)
            }
        }
        GLES20.glDisableVertexAttribArray(p.aPos)
    }

    private fun square(nx: Float, ny: Float, px: Float) {
        val x = nx * 2f - 1f; val y = 1f - ny * 2f
        val hx = px / width * 2f; val hy = px / height * 2f
        lineBuf.clear()
        lineBuf.put(x - hx).put(y - hy).put(x + hx).put(y - hy).put(x + hx).put(y + hy).put(x - hx).put(y + hy)
        lineBuf.position(0)
        GLES20.glVertexAttribPointer(lineProg.aPos, 2, GLES20.GL_FLOAT, false, 8, lineBuf)
    }

    // ---------- GL helpers ----------

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, v)
        GLES20.glAttachShader(prog, f)
        GLES20.glLinkProgram(prog)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "link error: " + GLES20.glGetProgramInfoLog(prog))
        return prog
    }

    private fun compile(type: Int, src: String): Int {
        val sh = GLES20.glCreateShader(type)
        GLES20.glShaderSource(sh, src.trimStart())
        GLES20.glCompileShader(sh)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "shader error: " + GLES20.glGetShaderInfoLog(sh))
        return sh
    }

    private fun floatBuffer(n: Int): FloatBuffer =
        ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
}
