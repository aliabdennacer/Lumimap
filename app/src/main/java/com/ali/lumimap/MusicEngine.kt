package com.ali.lumimap

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Plays a song on the projector and makes the show react to it.
 * The song is decoded once in the background into a loudness + bass-beat map,
 * so no microphone or recording permission is needed.
 */
object MusicEngine {
    private const val TAG = "LumiMap"
    private const val HOP_MS = 20

    @Volatile var current: String? = null
        private set
    @Volatile var playing = false
        private set
    @Volatile var analyzed = false
        private set
    @Volatile var reactive = true
    @Volatile var loop = true
    @Volatile private var posMs = 0

    private var player: MediaPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var level = FloatArray(0)
    @Volatile private var beats = BooleanArray(0)
    @Volatile private var job = 0

    // render-side state (GL thread only)
    private var lastIdx = -1
    private var pulse = 0f
    private var smooth = 0f
    var beatCount = 0
        private set

    private val poll = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && playing) {
                try { posMs = p.currentPosition } catch (_: Exception) {}
            }
            main.postDelayed(this, 25)
        }
    }

    init { main.post(poll) }

    fun play(name: String) = main.post {
        stopInternal()
        val f = File(Scene.mediaDir, name)
        if (!f.isFile) return@post
        current = name
        analyzed = false
        level = FloatArray(0); beats = BooleanArray(0)
        beatCount = 0
        val myJob = ++job
        thread(name = "lumimap-analyze") { analyze(f, myJob) }
        try {
            player = MediaPlayer().apply {
                setDataSource(f.absolutePath)
                isLooping = loop
                setOnPreparedListener { it.start(); playing = true }
                setOnCompletionListener { if (!loop) { playing = false } }
                setOnErrorListener { _, w, e -> Log.e(TAG, "music error $w/$e"); playing = false; true }
                prepareAsync()
            }
        } catch (e: Exception) {
            Log.e(TAG, "cannot play $name", e)
        }
    }

    fun togglePause() = main.post {
        val p = player ?: return@post
        try {
            if (playing) { p.pause(); playing = false } else { p.start(); playing = true }
        } catch (_: Exception) {}
    }

    fun stop() = main.post { stopInternal() }

    fun setLoop(on: Boolean) = main.post { loop = on; try { player?.isLooping = on } catch (_: Exception) {} }

    private fun stopInternal() {
        job++
        try { player?.release() } catch (_: Exception) {}
        player = null
        playing = false
        current = null
        posMs = 0
    }

    /** Called every frame on the GL thread. Returns (level 0..1, beat pulse 0..1). */
    fun sample(dt: Float, out: FloatArray) {
        val lv = level
        val bt = beats
        if (!playing || !reactive || lv.isEmpty()) {
            pulse *= exp(-dt * 6f); smooth += (0f - smooth) * minOf(1f, dt * 4f)
            out[0] = smooth; out[1] = pulse
            out[2] = 0f
            return
        }
        val idx = (posMs / HOP_MS).coerceIn(0, lv.size - 1)
        if (idx != lastIdx) {
            val from = if (lastIdx in 0 until idx && idx - lastIdx < 25) lastIdx + 1 else idx
            for (i in from..idx) if (bt[i]) { pulse = 1f; beatCount++ }
            lastIdx = idx
        }
        pulse *= exp(-dt * 6f)
        smooth += (lv[idx] - smooth) * minOf(1f, dt * 12f)
        out[0] = smooth
        out[1] = pulse
        out[2] = 1f
    }

    private fun analyze(f: File, myJob: Int) {
        val rms = ArrayList<Float>(16000)
        val bass = ArrayList<Float>(16000)
        var ex: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            ex = MediaExtractor()
            ex.setDataSource(f.absolutePath)
            var track = -1
            for (i in 0 until ex.trackCount) {
                if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
            }
            if (track < 0) return
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val hop = sr * HOP_MS / 1000
            val alpha = (2.0 * Math.PI * 150.0 / sr).toFloat()
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var lp = 0f
            var sumSq = 0f
            var bassSq = 0f
            var n = 0
            while (!outDone && myJob == job) {
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(10000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10000)
                if (oi >= 0) {
                    val ob = codec.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (sb.remaining() >= ch) {
                            var sum = 0f
                            for (c in 0 until ch) sum += sb.get()
                            val m = sum / ch / 32768f
                            lp += (m - lp) * alpha
                            sumSq += m * m
                            bassSq += lp * lp
                            if (++n >= hop) {
                                rms.add(sqrt(sumSq / n)); bass.add(sqrt(bassSq / n))
                                sumSq = 0f; bassSq = 0f; n = 0
                            }
                        }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    ch = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                }
            }
            if (myJob != job || rms.isEmpty()) return
            // loudness, normalized to the song's own loud parts
            val lv = rms.toFloatArray()
            val ref = percentile(lv, 0.95f).coerceAtLeast(1e-4f)
            for (i in lv.indices) lv[i] = (lv[i] / ref).coerceIn(0f, 1f)
            // beats = bass onsets well above the local average
            val b = bass.toFloatArray()
            val prefix = FloatArray(b.size + 1)
            for (i in b.indices) prefix[i + 1] = prefix[i] + b[i]
            val onset = FloatArray(b.size)
            val w = 25
            for (i in b.indices) {
                val lo = maxOf(0, i - w); val hi = minOf(b.size, i + w)
                val avg = (prefix[hi] - prefix[lo]) / (hi - lo)
                onset[i] = maxOf(0f, b[i] - avg * 1.25f)
            }
            val oref = percentile(onset, 0.97f).coerceAtLeast(1e-5f)
            val bt = BooleanArray(b.size)
            var last = -100
            for (i in onset.indices) {
                val v = onset[i] / oref
                if (v < 0.45f || i - last < 12) continue
                var peak = true
                for (j in maxOf(0, i - 3)..minOf(onset.size - 1, i + 3)) if (onset[j] > onset[i]) { peak = false; break }
                if (peak) { bt[i] = true; last = i }
            }
            level = lv
            beats = bt
            analyzed = true
            Log.i(TAG, "music analyzed: ${lv.size} frames, ${bt.count { it }} beats")
        } catch (e: Exception) {
            Log.e(TAG, "analysis failed", e)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { ex?.release() } catch (_: Exception) {}
        }
    }

    private fun percentile(a: FloatArray, p: Float): Float {
        if (a.isEmpty()) return 0f
        val c = a.copyOf(); c.sort()
        return c[((c.size - 1) * p).toInt()]
    }
}
