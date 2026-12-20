package com.ali.lumimap

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ContentType { EFFECT, IMAGE, VIDEO, TEXT, WISHES, QR, MASK, SLIDES }

class Wish(val id: Int, val name: String, val msg: String, val time: Long)

/** One step of the show timeline. */
class Step(val type: String, val arg: String, val secs: Float) {
    fun toJson(): JSONObject = JSONObject().put("type", type).put("arg", arg).put("secs", secs.toDouble())
    companion object {
        fun fromJson(o: JSONObject) = Step(o.optString("type", "auto"), o.optString("arg", ""), o.optDouble("secs", 10.0).toFloat().coerceIn(1f, 3600f))
    }
}

object Effects {
    val names = listOf(
        "Solid color", "Rainbow flow", "Plasma", "Pulse", "Scan line", "Neon edges",
        "Waves", "Fire", "Checker flip", "Alignment grid", "Strobe", "Sparkle",
        "Radial burst", "Fill up", "Digital rain", "Color cycle",
        "🎉 Confetti", "🎈 Balloons", "🎆 Fireworks", "🕯 Candles", "💡 Party lights", "🎁 Gift wrap",
        "⏱ Countdown pulse", "🎆 Grand finale",
        "🧸 Teddy bears", "🫧 Bubbles", "🌙 Moon & stars", "☁ Clouds & rainbow", "🧱 Toy blocks", "🦆 Rubber ducks",
        "🎀 Silk ribbons", "🎗 Curly streamers",
        "🏮 Lanterns", "🕌 Islamic pattern", "🇶🇦 Qatar flag", "💛 Golden hearts", "✨ Gold sparkle", "🎓 Cap toss",
        "📐 Edge trace", "🧩 Tile flip", "🕳 Depth tunnel"
    )
    const val GRID = 9
    /** Effects used by Auto show (no grid, strobe or plain color). */
    val auto = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 11, 12, 13, 14, 15, 38, 39, 40)
    /** Birthday pack, used by Auto show in party mode. */
    val birthday = intArrayOf(16, 30, 17, 18, 31, 19, 20, 21)
    /** Baby pack. */
    val baby = intArrayOf(24, 25, 26, 27, 28, 29)
    class Pack(val title: String, val visuals: IntArray, val palette: IntArray, val textStyle: Int, val textColor: Int)

    /** Occasion packs: visuals, colors and sign style. */
    val packs = mapOf(
        "birthday" to Pack("🎂 Birthday", birthday, intArrayOf(0x1E6BFF, 0x00B4FF, 0x6FA8FF, 0x0A3D9C, 0x8FD3FF, 0x2F5BFF), 1, 0xFFFFFF),
        "baby" to Pack("👶 Baby birthday", baby, intArrayOf(0x9EC9FF, 0xFFB3D1, 0xFFE38A, 0xB8F0D8, 0xD6C2FF, 0xFFCBA4), 2, 0xFFFFFF),
        "newbaby" to Pack("🍼 New baby", intArrayOf(26, 25, 24, 27), intArrayOf(0x9EC9FF, 0xFFB3D1, 0xFFE38A), 2, 0xFFFFFF),
        "eid" to Pack("🌙 Eid", intArrayOf(33, 32, 36, 26), intArrayOf(0xFFC85A, 0xFFD98A, 0x6FA8FF), 0, 0xFFD27A),
        "ramadan" to Pack("🏮 Ramadan", intArrayOf(32, 33, 26, 36), intArrayOf(0xFFC85A, 0x6FA8FF, 0xFFD98A), 0, 0xFFD27A),
        "qatar" to Pack("🇶🇦 National Day", intArrayOf(34, 11, 13, 5, 18), intArrayOf(0x8A1538, 0xFFFFFF, 0x8A1538, 0xFFFFFF), 0, 0xFFFFFF),
        "wedding" to Pack("💍 Wedding", intArrayOf(35, 36, 30, 25), intArrayOf(0xFFD27A, 0xFFE9C4, 0xF4B6C2), 0, 0xFFE2A8),
        "graduation" to Pack("🎓 Graduation", intArrayOf(37, 16, 18, 30), intArrayOf(0x1E6BFF, 0xFFD27A, 0xFFFFFF), 1, 0xFFFFFF)
    )

    val TEXT_STYLES = listOf("Your color (glow)", "3D blue chrome", "Pastel baby", "3D ribbon banner")
}

val CORNER_NAMES = listOf("Top-left", "Top-right", "Bottom-right", "Bottom-left", "Whole surface")

fun parseColor(s: String): Int = try {
    s.trim().removePrefix("#").toLong(16).toInt() and 0xFFFFFF
} catch (e: Exception) { 0x00E5FF }

fun colorHex(c: Int): String = String.format("#%06x", c and 0xFFFFFF)

/** One mapped surface: 4 corner pins in normalized screen space (0..1, y down) TL, TR, BR, BL. */
class Surface(var id: Int) {
    val pts = floatArrayOf(0.25f, 0.25f, 0.75f, 0.25f, 0.75f, 0.75f, 0.25f, 0.75f)
    var type = ContentType.EFFECT
    var effect = 1
    var media: String? = null
    var text: String? = null
    var color = 0x00E5FF
    var speed = 1f
    var opacity = 1f
    var visible = true
    var name: String? = null    // e.g. "Cake", "Left wall"
    var locked = false          // can't be dragged from the phone
    var shape = 0               // 0 rect, 1 ellipse, 2 rounded, 3 triangle, 4 hexagon
    var feather = 0f            // soft edge, 0..0.3
    var phase = 0f // animation clock, not saved

    fun resetRect() {
        val r = floatArrayOf(0.25f, 0.25f, 0.75f, 0.25f, 0.75f, 0.75f, 0.25f, 0.75f)
        r.copyInto(pts)
    }

    fun copyFrom(o: Surface) {
        o.pts.copyInto(pts)
        type = o.type; effect = o.effect; media = o.media; text = o.text; color = o.color
        speed = o.speed; opacity = o.opacity; visible = o.visible; locked = o.locked
        shape = o.shape; feather = o.feather
        name = o.name?.let { "$it copy" }
    }

    fun label(): String = when (type) {
        ContentType.EFFECT -> Effects.names.getOrElse(effect) { "Visual" }
        ContentType.IMAGE -> "Image: ${media ?: "-"}"
        ContentType.VIDEO -> "Video: ${media ?: "-"}"
        ContentType.TEXT -> "Text: ${(text ?: "").replace("\n", " ")}"
        ContentType.WISHES -> "💌 Guest wishes"
        ContentType.QR -> "🔳 Guest QR code"
        ContentType.MASK -> "⬛ Mask (no light)"
        ContentType.SLIDES -> "🖼 Photo slideshow"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("pts", JSONArray().apply { pts.forEach { put(it.toDouble()) } })
        put("type", type.name)
        put("effect", effect)
        put("media", media ?: JSONObject.NULL)
        put("text", text ?: JSONObject.NULL)
        put("color", colorHex(color))
        put("speed", speed.toDouble())
        put("opacity", opacity.toDouble())
        put("visible", visible)
        put("name", name ?: JSONObject.NULL)
        put("locked", locked)
        put("shape", shape)
        put("feather", feather.toDouble())
        put("label", label())
    }

    companion object {
        fun fromJson(o: JSONObject): Surface {
            val s = Surface(o.getInt("id"))
            val a = o.optJSONArray("pts")
            if (a != null && a.length() == 8) for (i in 0 until 8) s.pts[i] = a.getDouble(i).toFloat()
            s.type = try { ContentType.valueOf(o.optString("type", "EFFECT")) } catch (e: Exception) { ContentType.EFFECT }
            s.effect = o.optInt("effect", 1).coerceIn(0, Effects.names.size - 1)
            s.media = if (o.isNull("media")) null else o.optString("media", "").ifEmpty { null }
            s.color = parseColor(o.optString("color", "#00e5ff"))
            s.speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0f, 10f)
            s.opacity = o.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f)
            s.visible = o.optBoolean("visible", true)
            s.name = if (o.isNull("name")) null else o.optString("name", "").ifEmpty { null }
            s.locked = o.optBoolean("locked", false)
            s.shape = o.optInt("shape", 0).coerceIn(0, 4)
            s.feather = o.optDouble("feather", 0.0).toFloat().coerceIn(0f, 0.3f)
            s.text = if (o.isNull("text")) null else o.optString("text", "").ifEmpty { null }
            if ((s.type == ContentType.IMAGE || s.type == ContentType.VIDEO) && s.media == null) s.type = ContentType.EFFECT
            if (s.type == ContentType.TEXT && s.text == null) s.type = ContentType.EFFECT
            return s
        }
    }
}

/** The whole show. Always touch it inside synchronized(Scene.lock). */
object Scene {
    val lock = Any()
    val surfaces = ArrayList<Surface>()
    var selected = 0
    var corner = 0          // 0..3 = corner, 4 = whole surface
    var editing = false
    var blackout = false
    var gridAll = false
    var autoShow = false
    var autoInterval = 8f
    var videoSound = false
    var clean = true        // projector shows only the visuals (no hints, QR, pop-ups)
    var calibrate = false   // white frame for photo calibration (not saved)
    /** Party button burst: effect shown on every visual surface for a few seconds. */
    var burstEffect = -1
    var burstStart = 0L
    var burstSeconds = 0f
    var flashStart = 0L

    fun burst(kind: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        when (kind) {
            "fireworks" -> { burstEffect = 23; burstSeconds = 9f; burstStart = now }
            "confetti" -> { burstEffect = 16; burstSeconds = 8f; burstStart = now }
            "ribbons" -> { burstEffect = 30; burstSeconds = 8f; burstStart = now }
            "streamers" -> { burstEffect = 31; burstSeconds = 8f; burstStart = now }
            "flash" -> flashStart = now
            "stop" -> { burstStart = 0L; flashStart = 0L }
        }
        changed()
    }
    @Volatile var wishUrl = ""
    // show timeline, schedule and sleep timer
    val timeline = ArrayList<Step>()
    var timelineLoop = false
    var timelineRunning = false
    var timelineIndex = -1
    var timelineStepStart = 0L
    var scheduleAt = ""          // "HH:MM", empty = off
    var sleepAt = 0L             // wall-clock millis, 0 = off
    val wishes = ArrayList<Wish>()
    var wishSeq = 1

    fun addWish(name: String, msg: String) {
        wishes.add(Wish(wishSeq++, name.trim().take(30), msg.trim().take(120), System.currentTimeMillis()))
        while (wishes.size > 60) wishes.removeAt(0)
        changed()
    }

    /** What a wishes surface shows right now: text + when it started (for the entrance animation). */
    fun wishDisplay(now: Long): Pair<String, Long> {
        if (wishes.isEmpty()) return "💌 Scan the code\nand send your wish!" to 0L
        val newest = wishes.last()
        if (now - newest.time < 9000) return wishText(newest) to newest.time
        val slot = now / 7000
        val w = wishes[(slot % wishes.size).toInt()]
        return wishText(w) to slot * 7000
    }

    private fun wishText(w: Wish) = "“${wrap(w.msg, 26)}”\n— ${w.name.ifEmpty { "a guest" }}"

    /** Breaks long messages into lines so the text stays big on the wall. */
    fun wrap(t: String, max: Int): String {
        val out = StringBuilder()
        var line = StringBuilder()
        for (word in t.split(' ')) {
            if (line.isNotEmpty() && line.length + 1 + word.length > max) { out.append(line).append('\n'); line = StringBuilder() }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        return out.append(line).toString()
    }
    var party = false       // Auto show uses the birthday pack
    var partyMessage = "Happy Birthday!"
    var babyTheme = false   // party uses the baby pack
    var pack = "birthday"   // which occasion pack the party uses
    /** Countdown show: elapsedRealtime at start (0 = off), length in seconds. */
    var countdownStart = 0L
    var countdownFrom = 10
    const val FINALE_SECONDS = 15f
    var nextId = 1
    @Volatile var revision = 0L
    var mediaDir: File = File(".")

    fun changed() { revision++ }

    fun selectedSurface(): Surface? = surfaces.getOrNull(selected)

    fun byId(id: Int): Surface? = surfaces.firstOrNull { it.id == id }

    fun add(): Surface {
        val s = Surface(nextId++)
        val off = (surfaces.size % 5) * 0.04f
        for (i in 0 until 4) { s.pts[i * 2] += off; s.pts[i * 2 + 1] += off }
        s.effect = Effects.auto[surfaces.size % Effects.auto.size]
        surfaces.add(s)
        selected = surfaces.size - 1
        corner = 0
        changed()
        return s
    }

    /** Adds several objects at once, laid out in a neat grid. */
    fun addMany(n: Int): List<Surface> {
        val count = n.coerceIn(1, 12)
        val cols = Math.ceil(Math.sqrt(count.toDouble())).toInt()
        val rows = (count + cols - 1) / cols
        val made = ArrayList<Surface>()
        for (i in 0 until count) {
            val c = i % cols; val r = i / cols
            val x0 = 0.06f + 0.88f * c / cols; val x1 = 0.06f + 0.88f * (c + 1) / cols
            val y0 = 0.08f + 0.84f * r / rows; val y1 = 0.08f + 0.84f * (r + 1) / rows
            val gx = (x1 - x0) * 0.08f; val gy = (y1 - y0) * 0.08f
            val s = Surface(nextId++)
            floatArrayOf(x0 + gx, y0 + gy, x1 - gx, y0 + gy, x1 - gx, y1 - gy, x0 + gx, y1 - gy).copyInto(s.pts)
            s.effect = Effects.auto[(surfaces.size) % Effects.auto.size]
            surfaces.add(s)
            made.add(s)
        }
        selected = surfaces.size - count
        corner = 0
        changed()
        return made
    }

    fun duplicate(src: Surface): Surface {
        val s = Surface(nextId++)
        s.copyFrom(src)
        for (i in 0 until 4) { s.pts[i * 2] += 0.03f; s.pts[i * 2 + 1] += 0.03f }
        surfaces.add(s)
        selected = surfaces.size - 1
        changed()
        return s
    }

    fun remove(s: Surface) {
        surfaces.remove(s)
        if (selected >= surfaces.size) selected = surfaces.size - 1
        if (selected < 0) selected = 0
        changed()
    }

    fun nudge(s: Surface, c: Int, dx: Float, dy: Float) {
        if (c in 0..3) {
            s.pts[c * 2] = (s.pts[c * 2] + dx).coerceIn(-0.5f, 1.5f)
            s.pts[c * 2 + 1] = (s.pts[c * 2 + 1] + dy).coerceIn(-0.5f, 1.5f)
        } else {
            for (i in 0 until 4) {
                s.pts[i * 2] = (s.pts[i * 2] + dx).coerceIn(-0.5f, 1.5f)
                s.pts[i * 2 + 1] = (s.pts[i * 2 + 1] + dy).coerceIn(-0.5f, 1.5f)
            }
        }
        changed()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", 1)
        put("surfaces", JSONArray().apply { surfaces.forEach { put(it.toJson()) } })
        put("autoShow", autoShow)
        put("interval", autoInterval.toDouble())
        put("sound", videoSound)
        put("party", party)
        put("clean", clean)
        put("timeline", JSONArray().apply { timeline.forEach { put(it.toJson()) } })
        put("timelineLoop", timelineLoop)
        put("scheduleAt", scheduleAt)
        put("wishes", JSONArray().apply {
            wishes.forEach { w -> put(JSONObject().put("id", w.id).put("name", w.name).put("msg", w.msg).put("time", w.time)) }
        })
        put("partyMessage", partyMessage)
        put("babyTheme", babyTheme)
        put("pack", pack)
    }

    fun autoList(): IntArray = if (!party) Effects.auto else (Effects.packs[pack]?.visuals ?: Effects.birthday)

    /** Text style used by the countdown numbers and party sign. */
    fun partyTextStyle(): Int = Effects.packs[pack]?.textStyle ?: 1
    fun partyTextColor(): Int = Effects.packs[pack]?.textColor ?: 0xFFFFFF

    private fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$suffix"
    }

    /** Puts text on a surface (style 0 = color, 1 = rainbow). */
    fun setText(s: Surface, text: String, style: Int = 1) {
        if (text.isBlank()) return
        s.text = text.take(120)
        s.type = ContentType.TEXT
        s.effect = style.coerceIn(0, 3)
        changed()
    }

    /**
     * One-click birthday show. Keeps every existing surface and its corners, gives them
     * birthday visuals, and adds a "Happy Birthday" text surface in the middle.
     */
    fun birthdayParty(name: String?, baby: Boolean = false, age: Int? = null) {
        val who = name?.trim()?.take(40).orEmpty()
        val happy = if (age != null && age in 1..120) "Happy ${ordinal(age)} Birthday" else "Happy Birthday"
        occasion(if (baby) "baby" else "birthday", if (who.isEmpty()) "$happy!" else "$happy\n$who!")
    }

    /** Message for an occasion preset, with the name when one is given. */
    fun occasionMessage(kind: String, name: String?): String {
        val who = name?.trim()?.take(40).orEmpty()
        return when (kind) {
            "eid" -> if (who.isEmpty()) "Eid Mubarak\nعيد مبارك" else "Eid Mubarak $who\nعيد مبارك"
            "ramadan" -> "Ramadan Kareem\nرمضان كريم"
            "qatar" -> "Happy National Day\nاليوم الوطني"
            "wedding" -> if (who.isEmpty()) "Happy Wedding Day" else "Congratulations\n$who"
            "graduation" -> "Congratulations\n${who.ifEmpty { "Graduate" }}! 🎓"
            "newbaby" -> if (who.isEmpty()) "Welcome, little one!" else "Welcome\n$who!"
            "baby" -> if (who.isEmpty()) "Happy Birthday!" else "Happy Birthday\n$who!"
            else -> if (who.isEmpty()) "Happy Birthday!" else "Happy Birthday\n$who!"
        }
    }

    /**
     * One-click occasion show. Keeps every object and its corners; visual objects get the
     * occasion's visuals, a sign gets the message, and Auto show cycles the pack.
     * Masks, QR codes, wishes walls and slideshows are left alone.
     */
    fun occasion(kind: String, message: String) {
        val p = Effects.packs[kind] ?: Effects.packs.getValue("birthday")
        pack = kind
        babyTheme = kind == "baby" || kind == "newbaby"
        partyMessage = message
        val isVisual = { s: Surface -> s.type == ContentType.EFFECT || s.type == ContentType.IMAGE || s.type == ContentType.VIDEO }
        if (surfaces.none(isVisual)) {
            val bg = add()
            floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f).copyInto(bg.pts)
            surfaces.remove(bg); surfaces.add(0, bg)   // background goes underneath
        }
        surfaces.filter(isVisual).forEachIndexed { i, s ->
            s.type = ContentType.EFFECT
            s.effect = p.visuals[i % p.visuals.size]
            s.color = p.palette[i % p.palette.size]
            s.visible = true
        }
        val t = surfaces.firstOrNull { it.type == ContentType.TEXT } ?: Surface(nextId++).also {
            floatArrayOf(0.18f, 0.32f, 0.82f, 0.32f, 0.82f, 0.68f, 0.18f, 0.68f).copyInto(it.pts)
            surfaces.add(it)
        }
        setText(t, message, p.textStyle)
        t.color = p.textColor
        t.visible = true
        selected = surfaces.indexOf(t)
        party = true
        autoShow = true
        autoInterval = 10f
        blackout = false
        gridAll = false
        changed()
    }

    fun loadJson(o: JSONObject) {
        surfaces.clear()
        val arr = o.optJSONArray("surfaces") ?: JSONArray()
        for (i in 0 until arr.length()) {
            try { surfaces.add(Surface.fromJson(arr.getJSONObject(i))) } catch (_: Exception) {}
        }
        nextId = (surfaces.maxOfOrNull { it.id } ?: 0) + 1
        selected = 0; corner = 0
        autoShow = o.optBoolean("autoShow", false)
        autoInterval = o.optDouble("interval", 8.0).toFloat().coerceIn(2f, 120f)
        videoSound = o.optBoolean("sound", false)
        party = o.optBoolean("party", false)
        clean = o.optBoolean("clean", true)
        timeline.clear()
        o.optJSONArray("timeline")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { timeline.add(Step.fromJson(it)) } }
        timelineLoop = o.optBoolean("timelineLoop", false)
        scheduleAt = o.optString("scheduleAt", "")
        wishes.clear()
        o.optJSONArray("wishes")?.let { a ->
            for (i in 0 until a.length()) {
                val w = a.optJSONObject(i) ?: continue
                wishes.add(Wish(w.optInt("id"), w.optString("name"), w.optString("msg"), w.optLong("time")))
            }
        }
        wishSeq = (wishes.maxOfOrNull { it.id } ?: 0) + 1
        partyMessage = o.optString("partyMessage", "Happy Birthday!")
        babyTheme = o.optBoolean("babyTheme", false)
        pack = o.optString("pack", if (babyTheme) "baby" else "birthday")
        changed()
    }
}

object Media {
    private val videoExt = setOf("mp4", "m4v", "mkv", "webm", "mov", "3gp", "ts")
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
    private val audioExt = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")

    fun isAudio(name: String) = name.substringAfterLast('.', "").lowercase() in audioExt

    fun audioFiles(): List<String> = Scene.mediaDir.listFiles()
        ?.filter { it.isFile && isAudio(it.name) }
        ?.sortedByDescending { it.lastModified() }
        ?.map { it.name } ?: emptyList()

    fun typeOf(name: String): ContentType? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) { in videoExt -> ContentType.VIDEO; in imageExt -> ContentType.IMAGE; else -> null }
    }

    fun files(): List<String> = Scene.mediaDir.listFiles()
        ?.filter { it.isFile && typeOf(it.name) != null }
        ?.sortedByDescending { it.lastModified() }
        ?.map { it.name } ?: emptyList()

    fun safeName(raw: String?): String {
        val n = (raw ?: "").substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_', '.')
        return n.ifEmpty { "media_${System.currentTimeMillis()}" }
    }

    /** Puts a media file on a surface (selected one when id is null). Call inside Scene.lock. */
    fun assign(surfaceId: Int?, name: String): Boolean {
        val s = (surfaceId?.let { Scene.byId(it) } ?: Scene.selectedSurface()) ?: Scene.add()
        val t = typeOf(name) ?: return false
        s.media = name
        s.type = t
        Scene.changed()
        return true
    }
}
