package com.ali.lumimap

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var glView: GLSurfaceView
    private lateinit var hud: TextView
    private lateinit var qrBox: LinearLayout
    private lateinit var qrView: ImageView
    private var qrUrl = ""
    private val renderer = MapRenderer()
    private lateinit var server: RemoteServer
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("lumimap", Context.MODE_PRIVATE) }
    private var savedRevision = -1L
    private var hintUntil = 0L
    private var okLongPressed = false
    private var tvEditing = false   // editing started with the projector remote
    private var tone: ToneGenerator? = null
    private var tlIndex = -1
    private val tlRunnable = Runnable { tlNext() }
    private var scheduleFiredDay = -1
    private val beepToken = Any()

    companion object {
        private const val REQ_IMAGE = 11
        private const val REQ_VIDEO = 12
        private const val SLOTS = 4
        private val SHAPES = listOf("Rectangle", "Circle / ellipse", "Rounded", "Triangle", "Hexagon")
        private val COLORS = listOf(
            "Cyan" to 0x00E5FF, "White" to 0xFFFFFF, "Warm white" to 0xFFD9A0, "Red" to 0xFF2030,
            "Orange" to 0xFF7A00, "Yellow" to 0xFFE600, "Green" to 0x20FF50, "Teal" to 0x00C9A7,
            "Blue" to 0x2060FF, "Purple" to 0x9B30FF, "Pink" to 0xFF3CAC, "Qatar maroon" to 0x8A1538
        )
    }

    // ---------------- lifecycle ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Scene.mediaDir = File(getExternalFilesDir(null) ?: filesDir, "media").apply { mkdirs() }
        loadAutosave()

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        hud = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setBackgroundColor(0xC0000000.toInt())
            setPadding(28, 18, 28, 18)
            visibility = View.GONE
        }
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.addView(glView)
        root.addView(hud, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(40, 40, 40, 40) })
        // QR code so a phone can open the live editor in one scan
        qrView = ImageView(this)
        val qrLabel = TextView(this).apply {
            text = "Scan to edit\nfrom your phone"
            setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER
            setPadding(0, 10, 0, 0)
        }
        qrBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(0xC0000000.toInt())
            setPadding(18, 18, 18, 14)
            visibility = View.GONE
            addView(qrView, LinearLayout.LayoutParams(220, 220))
            addView(qrLabel)
        }
        root.addView(qrBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply { setMargins(40, 40, 40, 40) })
        setContentView(root)

        server = RemoteServer(this)
        server.start()
        hintUntil = System.currentTimeMillis() + 30000
        handler.post(tick)
    }

    override fun onResume() { super.onResume(); glView.onResume(); hideSystemUi() }

    override fun onPause() {
        saveAutosave()
        glView.queueEvent { renderer.releaseMedia() }
        glView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { tone?.release() } catch (_: Exception) {}
        server.stop()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }

    private val tick = object : Runnable {
        override fun run() {
            updateHud()
            if (Scene.revision != savedRevision) saveAutosave()
            localIp()?.let { Scene.wishUrl = "http://$it:${server.port}/wish" }
            checkSchedule()
            handler.postDelayed(this, 300)
        }
    }

    // ---------------- HUD ----------------

    private fun updateHud() {
        val text: String? = synchronized(Scene.lock) {
            val s = Scene.selectedSurface()
            when {
                Scene.editing && s != null && (tvEditing || !Scene.clean) ->
                    "EDIT  •  Surface ${Scene.selected + 1}/${Scene.surfaces.size}  •  ${CORNER_NAMES[Scene.corner]}\n" +
                    "◀ ▲ ▼ ▶ move (hold = faster)   OK: next corner   Hold OK: menu   BACK: done"
                Scene.editing && (tvEditing || !Scene.clean) && s == null -> "No surfaces yet. Hold OK → Add surface"
                !Scene.clean && System.currentTimeMillis() < hintUntil ->
                    "LumiMap  •  OK: menu   ◀ ▶: change visual   ▲ ▼: pick surface\n" +
                    "Edit live from your phone: scan the code or open ${remoteUrl()}"
                else -> null
            }
        }
        if (text == null) hud.visibility = View.GONE
        else { hud.text = text; hud.visibility = View.VISIBLE }

        val showQr = !synchronized(Scene.lock) { Scene.clean } && System.currentTimeMillis() < hintUntil && localIp() != null
        if (showQr) {
            val url = remoteUrl()
            if (url != qrUrl) { qrUrl = url; qrView.setImageBitmap(qrBitmap(url, 440)) }
        }
        qrBox.visibility = if (showQr) View.VISIBLE else View.GONE
    }

    private fun qrBitmap(text: String, size: Int): Bitmap? = try {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    } catch (e: Exception) { null }

    /** Pop-up message on the wall; skipped in clean projection mode. */
    private fun toast(msg: String) = runOnUiThread {
        if (!synchronized(Scene.lock) { Scene.clean }) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    fun remoteUrl(): String = "http://${localIp() ?: "<projector-ip>"}:${server.port}"

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (e: Exception) { null }

    // ---------------- remote control keys ----------------

    private fun isOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER ||
            k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A

    private fun stepPx(repeat: Int): Float = when {
        repeat == 0 -> 1f
        repeat < 8 -> 2f
        repeat < 25 -> 6f
        else -> 16f
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode) || keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.repeatCount == 0) { event.startTracking(); if (isOk(keyCode)) okLongPressed = false }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) { showMainMenu(); return true }

        val editing = synchronized(Scene.lock) { Scene.editing }
        if (editing) {
            val st = stepPx(event.repeatCount)
            val dx = st / glView.width.coerceAtLeast(1)
            val dy = st / glView.height.coerceAtLeast(1)
            val moved = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> nudge(-dx, 0f)
                KeyEvent.KEYCODE_DPAD_RIGHT -> nudge(dx, 0f)
                KeyEvent.KEYCODE_DPAD_UP -> nudge(0f, -dy)
                KeyEvent.KEYCODE_DPAD_DOWN -> nudge(0f, dy)
                else -> false
            }
            if (moved) return true
        } else if (event.repeatCount == 0) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { stepVisual(-1); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { stepVisual(1); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { stepSurface(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { stepSurface(1); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { toggleBlackout(); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode)) { okLongPressed = true; showMainMenu(); return true }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode)) {
            if (event.isTracking && !event.isCanceled && !okLongPressed) {
                val editing = synchronized(Scene.lock) { Scene.editing }
                if (editing) nextCorner() else showMainMenu()
            }
            okLongPressed = false
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.isTracking && !event.isCanceled) {
                val editing = synchronized(Scene.lock) { Scene.editing }
                if (editing) setEditing(false) else confirmExit()
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun nudge(dx: Float, dy: Float): Boolean = synchronized(Scene.lock) {
        val s = Scene.selectedSurface() ?: return@synchronized false
        Scene.nudge(s, Scene.corner, dx, dy)
        true
    }

    private fun nextCorner() = synchronized(Scene.lock) {
        Scene.corner = (Scene.corner + 1) % 5
        Scene.changed()
    }

    private fun stepVisual(dir: Int) {
        val name = synchronized(Scene.lock) {
            val s = Scene.selectedSurface() ?: return
            val n = Effects.names.size
            s.type = ContentType.EFFECT
            s.effect = ((s.effect + dir) % n + n) % n
            Scene.changed()
            Effects.names[s.effect]
        }
        toast(name)
    }

    private fun stepSurface(dir: Int) {
        val msg = synchronized(Scene.lock) {
            val n = Scene.surfaces.size
            if (n == 0) return
            Scene.selected = ((Scene.selected + dir) % n + n) % n
            Scene.changed()
            "Surface ${Scene.selected + 1}/$n: ${Scene.surfaces[Scene.selected].label()}"
        }
        toast(msg)
    }

    private fun setEditing(on: Boolean) = synchronized(Scene.lock) {
        tvEditing = on
        Scene.editing = on
        if (on) Scene.corner = 0
        Scene.changed()
    }

    private fun toggleBlackout() {
        val on = synchronized(Scene.lock) { Scene.blackout = !Scene.blackout; Scene.changed(); Scene.blackout }
        toast(if (on) "Blackout" else "Lights on")
    }

    // ---------------- menus ----------------

    private fun menu(title: String, items: List<Pair<String, () -> Unit>>) {
        val labels = items.map { it.first }.toTypedArray()
        val d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setItems(labels) { _, which -> items[which].second() }
            .create()
        d.setOnDismissListener { hideSystemUi() }
        d.show()
    }

    private fun onOff(b: Boolean) = if (b) "ON" else "OFF"

    fun showMainMenu() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        synchronized(Scene.lock) {
            val s = Scene.selectedSurface()
            if (Scene.editing) items.add("✔  Done editing" to { setEditing(false) })
            else if (s != null) items.add("✏  Edit corners of surface ${Scene.selected + 1}" to { setEditing(true) })
            if (s != null) items.add("▣  Surface ${Scene.selected + 1}/${Scene.surfaces.size}: ${s.label()}  ›" to { showSurfaceMenu() })
            items.add("▦  Add several objects at once  ›" to {
                menu("How many objects?", (2..8).map { n ->
                    "$n objects" to { synchronized(Scene.lock) { Scene.addMany(n) }; Unit }
                })
            })
            items.add("＋  Add surface" to { synchronized(Scene.lock) { Scene.add() }; setEditing(true); Unit })
            if (Scene.surfaces.size > 1) items.add("⇄  Select next surface" to { stepSurface(1) })
            items.add("🎂  Birthday party  ›" to { showBirthdayMenu() })
            items.add("🎊  Occasions (Eid, Ramadan, National Day, wedding…)  ›" to { showOccasionMenu() })
            items.add("⏱  Countdown + fireworks (10 s)" to { startCountdown(10) })
            items.add("✦  Auto show: ${onOff(Scene.autoShow)}${if (Scene.party) " (birthday)" else ""}" to {
                synchronized(Scene.lock) { Scene.autoShow = !Scene.autoShow; Scene.changed() }
            })
            items.add("▦  Alignment grid on all: ${onOff(Scene.gridAll)}" to {
                synchronized(Scene.lock) { Scene.gridAll = !Scene.gridAll; Scene.changed() }
            })
            items.add("■  Blackout: ${onOff(Scene.blackout)}" to { toggleBlackout() })
            items.add("🧼  Clean projection (visuals only): ${onOff(Scene.clean)}" to {
                synchronized(Scene.lock) { Scene.clean = !Scene.clean; Scene.changed() }
            })
            items.add("♪  Video sound: ${onOff(Scene.videoSound)}" to {
                synchronized(Scene.lock) { Scene.videoSound = !Scene.videoSound; Scene.changed() }
            })
            items.add("🎉  Party buttons  ›" to {
                menu("Party buttons", listOf(
                    "🎆  Fireworks now" to { synchronized(Scene.lock) { Scene.burst("fireworks") } },
                    "🎉  Confetti burst" to { synchronized(Scene.lock) { Scene.burst("confetti") } },
                    "🎀  Ribbons" to { synchronized(Scene.lock) { Scene.burst("ribbons") } },
                    "🎗  Streamers" to { synchronized(Scene.lock) { Scene.burst("streamers") } },
                    "⚡  Flash" to { synchronized(Scene.lock) { Scene.burst("flash") } }
                ))
            })
            items.add("⬛  Add a mask (blocks light on a TV, window…)" to {
                synchronized(Scene.lock) {
                    val m = Scene.add()
                    floatArrayOf(0.4f, 0.35f, 0.6f, 0.35f, 0.6f, 0.65f, 0.4f, 0.65f).copyInto(m.pts)
                    m.type = ContentType.MASK; m.name = "Mask"
                    Scene.changed()
                }
                setEditing(true)
            })
            items.add("🎬  Show timeline & sleep timer  ›" to { showShowMenu() })
            items.add("🎵  Music  ›" to { showMusicMenu() })
            items.add("💌  Guest wishes wall  ›" to { showWishesMenu() })
            items.add("💾  Scenes (save / load)  ›" to { showScenesMenu() })
            items.add("📱  Phone remote: ${remoteUrl()}" to { showRemoteInfo() })
            items.add("⏻  Exit" to { confirmExit() })
        }
        menu("LumiMap", items)
    }

    private fun showSurfaceMenu() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        synchronized(Scene.lock) {
            val s = Scene.selectedSurface() ?: return
            items.add("✦  Visual: ${s.label()}  ›" to { showEffectMenu() })
            items.add("🎨  Color  ›" to { showColorMenu() })
            items.add("⏩  Speed: ${"%.2f".format(s.speed)}x  ›" to { showSpeedMenu() })
            items.add("☀  Brightness: ${(s.opacity * 100).toInt()}%  ›" to { showOpacityMenu() })
            items.add("🔤  Show text…" to { askText("Text on this surface", s.text ?: "Happy Birthday!") { t ->
                synchronized(Scene.lock) { Scene.selectedSurface()?.let { Scene.setText(it, t, if (it.type == ContentType.TEXT) it.effect else 1) } }
            } })
            if (s.type == ContentType.TEXT) items.add("🌈  Text style: ${Effects.TEXT_STYLES[s.effect.coerceIn(0, 3)]}" to {
                synchronized(Scene.lock) { Scene.selectedSurface()?.let { it.effect = (it.effect.coerceIn(0, 3) + 1) % 4 }; Scene.changed() }
            })
            items.add("🖼  Use an image  ›" to { showMediaMenu(ContentType.IMAGE) })
            items.add("🎞  Photo slideshow (all your images)" to { synchronized(Scene.lock) { Scene.selectedSurface()?.type = ContentType.SLIDES; Scene.changed() } })
            items.add("🎬  Use a video  ›" to { showMediaMenu(ContentType.VIDEO) })
            items.add("⬭  Shape: ${SHAPES[s.shape.coerceIn(0, 4)]}  ›" to {
                menu("Shape", SHAPES.mapIndexed { i, n -> n to { synchronized(Scene.lock) { Scene.selectedSurface()?.shape = i; Scene.changed() } } })
            })
            items.add("◌  Soft edge: ${(s.feather * 100 / 0.3f).toInt()}%  ›" to {
                menu("Soft edge", listOf(0, 10, 25, 50, 75, 100).map { v ->
                    "$v%" to { synchronized(Scene.lock) { Scene.selectedSurface()?.feather = v / 100f * 0.3f; Scene.changed() } }
                })
            })
            items.add("✏  Edit corners" to { setEditing(true) })
            items.add("⧉  Duplicate surface" to { synchronized(Scene.lock) { Scene.selectedSurface()?.let { Scene.duplicate(it) } }; Unit })
            items.add("⟲  Reset shape to rectangle" to { synchronized(Scene.lock) { Scene.selectedSurface()?.resetRect(); Scene.changed() } })
            items.add((if (s.visible) "◌  Hide surface" else "●  Show surface") to {
                synchronized(Scene.lock) { Scene.selectedSurface()?.let { it.visible = !it.visible }; Scene.changed() }
            })
            items.add("✖  Delete surface" to {
                menu("Delete this surface?", listOf(
                    "Delete" to { synchronized(Scene.lock) { Scene.selectedSurface()?.let { Scene.remove(it) } }; Unit },
                    "Cancel" to {}
                ))
            })
        }
        menu("Surface ${Scene.selected + 1}", items)
    }

    private fun showEffectMenu() {
        menu("Visual", Effects.names.mapIndexed { i, n ->
            n to {
                synchronized(Scene.lock) {
                    Scene.selectedSurface()?.let { it.type = ContentType.EFFECT; it.effect = i }
                    Scene.changed()
                }
            }
        })
    }

    private fun showBirthdayMenu() {
        val party = synchronized(Scene.lock) { Scene.party }
        menu("🎂 Birthday", listOf(
            "🎉  Start birthday party…" to {
                askText("Whose birthday? (you can leave it empty)", "") { name ->
                    synchronized(Scene.lock) { Scene.birthdayParty(name) }
                    toast("Happy birthday${if (name.isBlank()) "" else ", $name"}! 🎂")
                }
            },
            "👶  Start baby birthday party…" to {
                askText("Baby's name (you can leave it empty)", "") { name ->
                    askText("Age in years (e.g. 1), or leave empty", "1") { age ->
                        synchronized(Scene.lock) { Scene.birthdayParty(name, true, age.trim().toIntOrNull()) }
                        toast("Happy birthday${if (name.isBlank()) "" else ", $name"}! 🧸")
                    }
                }
            },
            "🧸  Baby visual on this surface  ›" to {
                menu("Baby visual", Effects.baby.map { i ->
                    Effects.names[i] to {
                        synchronized(Scene.lock) {
                            Scene.selectedSurface()?.let { it.type = ContentType.EFFECT; it.effect = i }
                            Scene.changed()
                        }
                    }
                })
            },
            "🎀  Sign as 3D ribbon banner" to {
                synchronized(Scene.lock) {
                    val signs = Scene.surfaces.filter { it.type == ContentType.TEXT }
                    if (signs.isEmpty()) {
                        val t = Scene.add()
                        floatArrayOf(0.12f, 0.3f, 0.88f, 0.3f, 0.88f, 0.7f, 0.12f, 0.7f).copyInto(t.pts)
                        Scene.setText(t, Scene.partyMessage, 3)
                    } else signs.forEach { it.effect = 3 }
                    Scene.changed()
                }
            },
            "⏱  Countdown + fireworks: 10 seconds" to { startCountdown(10) },
            "⏱  Countdown + fireworks: 5 seconds" to { startCountdown(5) },
            "⏱  Countdown + fireworks: 30 seconds" to { startCountdown(30) },
            "✦  Birthday-only auto show: ${onOff(party)}" to {
                synchronized(Scene.lock) { Scene.party = !Scene.party; if (Scene.party) Scene.autoShow = true; Scene.changed() }
            },
            "🎈  Birthday visual on this surface  ›" to {
                menu("Birthday visual", Effects.birthday.map { i ->
                    Effects.names[i] to {
                        synchronized(Scene.lock) {
                            Scene.selectedSurface()?.let { it.type = ContentType.EFFECT; it.effect = i }
                            Scene.changed()
                        }
                    }
                })
            }
        ))
    }

    /**
     * Big 3D numbers count down on the birthday sign (or full screen), every surface pulses,
     * then a 15-second fireworks finale. Beeps each second.
     */
    fun startCountdown(seconds: Int) {
        val n = seconds.coerceIn(3, 60)
        synchronized(Scene.lock) {
            Scene.countdownFrom = n
            Scene.countdownStart = SystemClock.elapsedRealtime()
            Scene.blackout = false
            Scene.gridAll = false
            Scene.editing = false
            Scene.changed()
        }
        runOnUiThread { scheduleBeeps(n) }
    }

    private fun scheduleBeeps(n: Int) {
        handler.removeCallbacksAndMessages(beepToken)
        val tg = tone ?: try { ToneGenerator(AudioManager.STREAM_MUSIC, 85).also { tone = it } } catch (e: Exception) { null }
        if (tg == null) return
        val t0 = SystemClock.uptimeMillis()
        for (i in 0 until n) {
            val last3 = n - i <= 3
            handler.postAtTime({
                try { tg.startTone(if (last3) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, if (last3) 250 else 120) } catch (_: Exception) {}
            }, beepToken, t0 + i * 1000L)
        }
        handler.postAtTime({
            try { tg.startTone(ToneGenerator.TONE_CDMA_ALERT_INCALL_LITE, 900) } catch (_: Exception) {}
        }, beepToken, t0 + n * 1000L)
    }

    // ---------------- show timeline, schedule, sleep ----------------

    fun playTimeline() = runOnUiThread {
        handler.removeCallbacks(tlRunnable)
        tlIndex = -1
        synchronized(Scene.lock) { Scene.timelineRunning = true }
        tlNext()
    }

    fun stopTimeline() = runOnUiThread {
        handler.removeCallbacks(tlRunnable)
        tlIndex = -1
        synchronized(Scene.lock) { Scene.timelineRunning = false; Scene.timelineIndex = -1; Scene.changed() }
    }

    private fun tlNext() {
        val (steps, loop) = synchronized(Scene.lock) { Scene.timeline.toList() to Scene.timelineLoop }
        if (steps.isEmpty()) { stopTimeline(); return }
        tlIndex++
        if (tlIndex >= steps.size) {
            if (loop) tlIndex = 0 else { stopTimeline(); return }
        }
        val st = steps[tlIndex]
        synchronized(Scene.lock) {
            Scene.timelineIndex = tlIndex
            Scene.timelineStepStart = System.currentTimeMillis()
            Scene.changed()
        }
        try { applyStep(st) } catch (e: Exception) { android.util.Log.w("LumiMap", "step failed", e) }
        handler.postDelayed(tlRunnable, (st.secs * 1000).toLong())
    }

    private fun applyStep(st: Step) {
        if (st.type == "scene") { st.arg.toIntOrNull()?.let { loadSlot(it) }; return }
        if (st.type == "countdown") { startCountdown(st.arg.toIntOrNull() ?: 10); return }
        if (st.type == "music") { if (st.arg.isNotBlank()) MusicEngine.play(st.arg); return }
        if (st.type == "musicstop") { MusicEngine.stop(); return }
        synchronized(Scene.lock) {
            Scene.blackout = false
            when (st.type) {
                "occasion" -> {
                    val k = st.arg.substringBefore('|').ifEmpty { "birthday" }
                    val n = st.arg.substringAfter('|', "")
                    if (Effects.packs.containsKey(k)) Scene.occasion(k, Scene.occasionMessage(k, n))
                }
                "burst" -> Scene.burst(st.arg.ifEmpty { "fireworks" })
                "visual" -> {
                    val e = st.arg.toIntOrNull()?.coerceIn(0, Effects.names.size - 1) ?: 1
                    Scene.autoShow = false
                    Scene.surfaces.filter { it.type == ContentType.EFFECT || it.type == ContentType.IMAGE || it.type == ContentType.VIDEO }
                        .forEach { it.type = ContentType.EFFECT; it.effect = e }
                }
                "auto" -> Scene.autoShow = true
                "text" -> Scene.surfaces.firstOrNull { it.type == ContentType.TEXT }?.let { Scene.setText(it, st.arg, it.effect) }
                "blackout" -> Scene.blackout = true
            }
            Scene.changed()
        }
    }

    private fun checkSchedule() {
        val (at, sleep) = synchronized(Scene.lock) { Scene.scheduleAt to Scene.sleepAt }
        val now = java.util.Calendar.getInstance()
        if (at.isNotEmpty()) {
            val hm = String.format("%02d:%02d", now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE))
            val day = now.get(java.util.Calendar.DAY_OF_YEAR)
            if (hm == at && scheduleFiredDay != day) {
                scheduleFiredDay = day
                val hasSteps = synchronized(Scene.lock) { Scene.timeline.isNotEmpty() }
                if (hasSteps) playTimeline() else startCountdown(10)
            }
        }
        if (sleep > 0L && System.currentTimeMillis() >= sleep) {
            stopTimeline()
            MusicEngine.stop()
            synchronized(Scene.lock) { Scene.sleepAt = 0L; Scene.blackout = true; Scene.changed() }
        }
    }

    fun setSleep(minutes: Int) = synchronized(Scene.lock) {
        Scene.sleepAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        Scene.changed()
    }

    private fun showShowMenu() {
        val (running, n, sleep) = synchronized(Scene.lock) { Triple(Scene.timelineRunning, Scene.timeline.size, Scene.sleepAt) }
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (running) items.add("■  Stop the show timeline" to { stopTimeline(); Unit })
        else items.add(if (n > 0) "▶  Play the show timeline ($n steps)" to { playTimeline(); Unit }
                       else "📱  Build a timeline on your phone…" to { showRemoteInfo() })
        val left = if (sleep > 0) " (${((sleep - System.currentTimeMillis()) / 60000).coerceAtLeast(0)} min left)" else ""
        items.add("⏰  Sleep timer$left  ›" to {
            menu("Sleep timer", listOf(15, 30, 60, 90, 120).map { m -> "In $m minutes" to { setSleep(m); Unit } } +
                listOf("Off" to { setSleep(0); Unit }))
        })
        menu("Show", items)
    }

    /** Text input that works with the TV on-screen keyboard. */
    private fun askText(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            setSelection(text.length)
            setTextColor(Color.WHITE)
            setSingleLine(false)
            maxLines = 3
        }
        val box = FrameLayout(this).apply { setPadding(48, 16, 48, 0); addView(input) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("OK") { _, _ -> onOk(input.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
            .setOnDismissListener { hideSystemUi() }
        input.requestFocus()
    }

    private fun showOccasionMenu() {
        val needsName = setOf("wedding", "graduation", "newbaby", "eid")
        menu("Occasions", Effects.packs.filterKeys { it != "birthday" && it != "baby" }.map { (k, p) ->
            p.title to {
                if (k in needsName) askText(if (k == "wedding") "Couple's names (optional)" else "Name (optional)", "") { n ->
                    synchronized(Scene.lock) { Scene.occasion(k, Scene.occasionMessage(k, n)) }
                } else synchronized(Scene.lock) { Scene.occasion(k, Scene.occasionMessage(k, null)) }
            }
        })
    }

    private fun showMusicMenu() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        MusicEngine.current?.let { cur ->
            items.add((if (MusicEngine.playing) "⏸  Pause $cur" else "▶  Resume $cur") to { MusicEngine.togglePause(); Unit })
            items.add("⏹  Stop music" to { MusicEngine.stop(); Unit })
        }
        items.add("✦  Visuals react to the beat: ${onOff(MusicEngine.reactive)}" to { MusicEngine.reactive = !MusicEngine.reactive })
        items.add("🔁  Loop song: ${onOff(MusicEngine.loop)}" to { MusicEngine.setLoop(!MusicEngine.loop); Unit })
        val songs = Media.audioFiles()
        if (songs.isEmpty()) items.add("📱  Upload songs from your phone…" to { showRemoteInfo() })
        songs.forEach { f -> items.add("♫  $f" to { MusicEngine.play(f); Unit }) }
        menu("Music", items)
    }

    private fun showWishesMenu() {
        val n = synchronized(Scene.lock) { Scene.wishes.size }
        menu("Guest wishes ($n)", listOf(
            "＋  Add a wishes wall object" to {
                synchronized(Scene.lock) {
                    val s = Scene.add()
                    floatArrayOf(0.15f, 0.3f, 0.85f, 0.3f, 0.85f, 0.7f, 0.15f, 0.7f).copyInto(s.pts)
                    s.type = ContentType.WISHES; s.effect = 1
                    Scene.changed()
                }
            },
            "＋  Add a guest QR code object" to {
                synchronized(Scene.lock) {
                    val s = Scene.add()
                    floatArrayOf(0.8f, 0.62f, 0.95f, 0.62f, 0.95f, 0.9f, 0.8f, 0.9f).copyInto(s.pts)
                    s.type = ContentType.QR
                    Scene.changed()
                }
            },
            "🗑  Clear all wishes" to { synchronized(Scene.lock) { Scene.wishes.clear(); Scene.changed() } }
        ))
    }

    private fun showColorMenu() {
        menu("Color", COLORS.map { (n, c) ->
            n to { synchronized(Scene.lock) { Scene.selectedSurface()?.color = c; Scene.changed() } }
        })
    }

    private fun showSpeedMenu() {
        menu("Speed", listOf(0.1f, 0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 5f).map { v ->
            "${v}x" to { synchronized(Scene.lock) { Scene.selectedSurface()?.speed = v; Scene.changed() } }
        })
    }

    private fun showOpacityMenu() {
        menu("Brightness", listOf(100, 85, 70, 50, 35, 20).map { v ->
            "$v%" to { synchronized(Scene.lock) { Scene.selectedSurface()?.opacity = v / 100f; Scene.changed() } }
        })
    }

    private fun showMediaMenu(kind: ContentType) {
        val files = Media.files().filter { Media.typeOf(it) == kind }
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("📂  Browse this projector / USB…" to { browseDevice(kind) })
        items.add("📱  Upload from phone…" to { showRemoteInfo() })
        files.forEach { f -> items.add(f to { synchronized(Scene.lock) { Media.assign(null, f) }; Unit }) }
        menu(if (kind == ContentType.VIDEO) "Video" else "Image", items)
    }

    private fun showScenesMenu() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (i in 1..SLOTS) {
            val has = prefs.contains("slot$i")
            items.add("Save to scene $i${if (has) "  (replace)" else ""}" to { saveSlot(i); toast("Saved scene $i") })
            if (has) items.add("Load scene $i" to { if (loadSlot(i)) toast("Loaded scene $i") })
        }
        menu("Scenes", items)
    }

    private fun showRemoteInfo() {
        val url = remoteUrl()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 20, 40, 10)
            qrBitmap(url, 480)?.let { bmp ->
                addView(ImageView(context).apply { setImageBitmap(bmp) }, LinearLayout.LayoutParams(320, 320))
            }
            addView(TextView(context).apply {
                text = "Scan with a phone on the same Wi-Fi, or open\n$url\n\n" +
                        "Edit the mapping live while it projects: drag corners, pick visuals, upload videos and images."
                setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
                setPadding(0, 24, 0, 0)
            })
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Edit from your phone")
            .setView(box)
            .setPositiveButton("OK", null)
            .show()
            .setOnDismissListener { hideSystemUi() }
    }

    private fun confirmExit() {
        menu("Exit LumiMap?", listOf("Exit" to { finish() }, "Cancel" to {}))
    }

    // ---------------- media import from the projector ----------------

    private fun browseDevice(kind: ContentType) {
        val type = if (kind == ContentType.VIDEO) "video/*" else "image/*"
        val req = if (kind == ContentType.VIDEO) REQ_VIDEO else REQ_IMAGE
        val open = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); this.type = type }
        val get = Intent(Intent.ACTION_GET_CONTENT).apply { addCategory(Intent.CATEGORY_OPENABLE); this.type = type }
        try { startActivityForResult(open, req); return } catch (_: ActivityNotFoundException) {}
        try { startActivityForResult(get, req); return } catch (_: ActivityNotFoundException) {}
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("No file browser")
            .setMessage("This projector has no file picker. Upload from your phone instead:\n\n${remoteUrl()}")
            .setPositiveButton("OK", null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK || (requestCode != REQ_IMAGE && requestCode != REQ_VIDEO)) return
        toast("Importing…")
        thread {
            try {
                val name = Media.safeName(displayName(uri)).let { n ->
                    if (Media.typeOf(n) != null) n else n + if (requestCode == REQ_VIDEO) ".mp4" else ".jpg"
                }
                contentResolver.openInputStream(uri)?.use { inp ->
                    File(Scene.mediaDir, name).outputStream().use { inp.copyTo(it, 1 shl 16) }
                }
                synchronized(Scene.lock) { Media.assign(null, name) }
                toast("Added $name")
            } catch (e: Exception) {
                toast("Import failed: ${e.message}")
            }
        }
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) { null }

    /** Called by the phone remote after an upload. */
    fun onMediaUploaded(surfaceId: Int?, name: String) {
        if (Media.isAudio(name)) { toast("Song received: $name"); return }
        synchronized(Scene.lock) { Media.assign(surfaceId, name) }
        toast("Received $name")
    }

    // ---------------- saving ----------------

    private fun loadAutosave() {
        val raw = prefs.getString("autosave", null)
        synchronized(Scene.lock) {
            if (raw != null) try { Scene.loadJson(JSONObject(raw)) } catch (_: Exception) {}
            if (Scene.surfaces.isEmpty()) {
                val s = Scene.add()
                s.effect = Effects.GRID
                s.pts[0] = 0.15f; s.pts[1] = 0.15f; s.pts[2] = 0.85f; s.pts[3] = 0.15f
                s.pts[4] = 0.85f; s.pts[5] = 0.85f; s.pts[6] = 0.15f; s.pts[7] = 0.85f
            }
            Scene.editing = false
            savedRevision = Scene.revision
        }
    }

    private fun saveAutosave() {
        val (json, rev) = synchronized(Scene.lock) { Scene.toJson().toString() to Scene.revision }
        prefs.edit().putString("autosave", json).apply()
        savedRevision = rev
    }

    fun saveSlot(i: Int) {
        val json = synchronized(Scene.lock) { Scene.toJson().toString() }
        prefs.edit().putString("slot$i", json).apply()
    }

    fun loadSlot(i: Int): Boolean {
        val raw = prefs.getString("slot$i", null) ?: return false
        return try {
            synchronized(Scene.lock) {
                val ed = Scene.editing; val cl = Scene.clean
                val keep = ArrayList(Scene.wishes); val seq = Scene.wishSeq
                val tl = ArrayList(Scene.timeline); val loop = Scene.timelineLoop; val sch = Scene.scheduleAt
                Scene.loadJson(JSONObject(raw))
                Scene.editing = ed; Scene.clean = cl
                Scene.wishes.clear(); Scene.wishes.addAll(keep); Scene.wishSeq = seq
                Scene.timeline.clear(); Scene.timeline.addAll(tl); Scene.timelineLoop = loop; Scene.scheduleAt = sch
            }
            true
        } catch (e: Exception) { false }
    }

    fun exportJson(): JSONObject {
        val o = JSONObject()
        o.put("app", "LumiMap"); o.put("version", 1)
        o.put("scene", synchronized(Scene.lock) { Scene.toJson() })
        val slots = JSONObject()
        for (i in 1..SLOTS) prefs.getString("slot$i", null)?.let { slots.put(i.toString(), JSONObject(it)) }
        o.put("slots", slots)
        return o
    }

    fun importJson(o: JSONObject) {
        val scene = o.optJSONObject("scene") ?: if (o.has("surfaces")) o else null
        val ed = prefs.edit()
        o.optJSONObject("slots")?.let { sl -> for (i in 1..SLOTS) sl.optJSONObject(i.toString())?.let { ed.putString("slot$i", it.toString()) } }
        ed.apply()
        if (scene != null) synchronized(Scene.lock) {
            val keep = ArrayList(Scene.wishes); val seq = Scene.wishSeq; val cl = Scene.clean
            Scene.loadJson(scene)
            Scene.wishes.clear(); Scene.wishes.addAll(keep); Scene.wishSeq = seq; Scene.clean = cl
            Scene.editing = false
        }
        toast("Scenes imported")
    }

    fun slotInfo(): List<Boolean> = (1..SLOTS).map { prefs.contains("slot$it") }
}
