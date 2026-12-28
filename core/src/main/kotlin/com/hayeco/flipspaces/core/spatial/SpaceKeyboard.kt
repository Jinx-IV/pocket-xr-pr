package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.UiText
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.tan

/*
 * Unreleased (John Davis, 23 Dec 2026: "a virtual keyboard ( possibly resizable ) that would accept hand gestures and or
 * using the cursor for input ... accessible via a toggle ( traditional or AR keyboard )"): the spatial keyboard, a full
 * keyboard on glass that floats under the window being typed into. This file is its pure model: the keys and where they
 * are ([KeyboardLayout]), what a press types ([SpaceKeyboard]) and where the card floats ([KeyboardDock]). The painter
 * and the renderer are the app's.
 *
 * It takes any pointer the Space has (the trackpad's cursor, the Spatial Mouse, one hand or both) through the same
 * claimed presses as the launcher, each by its own source, so two hands can type at once.
 */

/** A modifier key. Tapped, it holds for the next key; held by one hand, for as long as the other types. */
enum class KeyMod { CTRL, ALT, SHIFT, WIN }

/** Where the letters are. The figures and signs keep their places in all three. */
enum class KeyArrangement(internal val rows: List<String>) {
    QWERTY(listOf("qwertyuiop", "asdfghjkl;'", "zxcvbnm,./")),
    QWERTZ(listOf("qwertzuiop", "asdfghjkl;'", "yxcvbnm,./")),
    AZERTY(listOf("azertyuiop", "qsdfghjklm'", "wxcvbn,;./")),
    ;

    fun next(): KeyArrangement = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(name: String?): KeyArrangement? = entries.firstOrNull { it.name == name }

        /** The arrangement someone who uses [language] in [country] most likely has on their own keyboard. */
        fun forLocale(language: String, country: String): KeyArrangement = when (language.lowercase()) {
            "fr" -> when (country.uppercase()) {
                "CA" -> QWERTY
                "CH" -> QWERTZ
                else -> AZERTY
            }
            "nl" -> if (country.uppercase() == "BE") AZERTY else QWERTY
            "de", "cs", "sk", "hu", "sl", "hr" -> QWERTZ
            else -> QWERTY
        }
    }
}

/** One key. */
sealed interface SpaceKey {
    /** A character key: what it types, and what it types with Shift. */
    data class Type(val lower: Char, val upper: Char) : SpaceKey {
        val letter: Boolean get() = lower.isLetter()
    }

    data class Mod(val mod: KeyMod, val right: Boolean = false) : SpaceKey
    data object CapsLock : SpaceKey

    /** Turns to the next [KeyArrangement]. */
    data object Arrangement : SpaceKey

    /** The keys that go to the app as they are. [repeats] while held. */
    enum class Plain(val repeats: Boolean) : SpaceKey {
        BACKSPACE(true), TAB(false), ENTER(false), SPACE(true), ESCAPE(false), DELETE(true), LEFT(true), UP(true), DOWN(true), RIGHT(true),
    }
}

/** What is under the pointer on the card. */
sealed interface KeyboardItem {
    data class Key(val key: SpaceKey) : KeyboardItem
    data object Pin : KeyboardItem

    /** Back to the phone's own keyboard. */
    data object Phone : KeyboardItem
    data object Close : KeyboardItem

    /** Beside the header's bar: a press brings it nearer or takes it further away, on and on while held. */
    data object Closer : KeyboardItem
    data object Further : KeyboardItem

    /** The rest of the header: held and moved, it carries the keyboard. */
    data object Move : KeyboardItem

    /** The bottom right corner: held and moved, it sizes the keyboard. */
    data object Resize : KeyboardItem
}

/** An item's place on the card, canvas pixels from its top left. */
data class KeyboardZone(val item: KeyboardItem, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val cx: Float get() = (left + right) / 2f
    val cy: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, grow: Float = 0f): Boolean = x >= left - grow && x < right + grow && y >= top - grow && y < bottom + grow
}

/** The card in canvas pixels: a header over five rows of fifteen key widths. */
class KeyboardLayout private constructor(val arrangement: KeyArrangement) {
    val keys: List<KeyboardZone> = buildList {
        val rows = arrangement.rows
        fun chars(s: String): List<Pair<SpaceKey, Float>> = s.map { SpaceKey.Type(it, SHIFTED[it] ?: it.uppercaseChar()) to 1f }
        val lines = listOf(
            chars("`1234567890-=") + (SpaceKey.Plain.BACKSPACE to 2f),
            listOf(SpaceKey.Plain.TAB to 1.5f) + chars(rows[0] + "[]") + chars("\\").map { it.first to 1.5f },
            listOf(SpaceKey.CapsLock to 1.75f) + chars(rows[1]) + (SpaceKey.Plain.ENTER to 2.25f),
            listOf(SpaceKey.Mod(KeyMod.SHIFT) to 2.25f) + chars(rows[2]) + (SpaceKey.Mod(KeyMod.SHIFT, right = true) to 2.75f),
            listOf(
                SpaceKey.Mod(KeyMod.CTRL) to 1.5f, SpaceKey.Mod(KeyMod.WIN) to 1.25f, SpaceKey.Mod(KeyMod.ALT) to 1.25f,
                SpaceKey.Plain.SPACE to 4f, SpaceKey.Arrangement to 1f, SpaceKey.Plain.ESCAPE to 1f, SpaceKey.Plain.DELETE to 1f,
                SpaceKey.Plain.LEFT to 1f, SpaceKey.Plain.UP to 1f, SpaceKey.Plain.DOWN to 1f, SpaceKey.Plain.RIGHT to 1f,
            ),
        )
        lines.forEachIndexed { r, line ->
            var x = PAD
            val y = HEADER_H + r * ROW_H
            for ((key, units) in line) {
                add(KeyboardZone(KeyboardItem.Key(key), x, y, x + units * UNIT, y + ROW_H))
                x += units * UNIT
            }
        }
    }

    /** The header's buttons, and the rest of it, which moves the card. */
    val header: List<KeyboardZone> = buildList {
        val top = (HEADER_H - BUTTON) / 2f + 2f
        listOf(KeyboardItem.Close, KeyboardItem.Phone, KeyboardItem.Pin).forEachIndexed { i, item ->
            val r = WIDTH_PX - PAD - i * (BUTTON + BUTTON_GAP)
            add(KeyboardZone(item, r - BUTTON, top, r, top + BUTTON))
        }
        val beside = BAR_W / 2f + BAR_GAP
        add(KeyboardZone(KeyboardItem.Closer, WIDTH_PX / 2f - beside - BUTTON, top, WIDTH_PX / 2f - beside, top + BUTTON))
        add(KeyboardZone(KeyboardItem.Further, WIDTH_PX / 2f + beside, top, WIDTH_PX / 2f + beside + BUTTON, top + BUTTON))
        add(KeyboardZone(KeyboardItem.Move, 0f, 0f, WIDTH_PX, HEADER_H))
    }

    val resize = KeyboardZone(KeyboardItem.Resize, WIDTH_PX - RESIZE_REACH, HEIGHT_PX - RESIZE_REACH, WIDTH_PX + RESIZE_OUT, HEIGHT_PX + RESIZE_OUT)

    fun zone(item: KeyboardItem): KeyboardZone = (keys + header).firstOrNull { it.item == item } ?: resize

    /**
     * What is at ([x], [y]). The keys have no gaps between them for a pointer: the space drawn round a key, and the card's
     * own edge beside the rows, belong to the nearest key, so a press on the keys always types.
     */
    fun at(x: Float, y: Float): KeyboardZone? {
        if (inCorner(x, y)) return resize
        if (x < 0f || x > WIDTH_PX || y < 0f || y > HEIGHT_PX) return null
        if (y < HEADER_H) return header.first { it.contains(x, y, if (it.item == KeyboardItem.Move) 1f else BUTTON_GAP / 2f) }
        val row = ((y - HEADER_H) / ROW_H).toInt().coerceIn(0, ROWS - 1)
        val inX = x.coerceIn(PAD, WIDTH_PX - PAD - 0.5f)
        val inY = HEADER_H + (row + 0.5f) * ROW_H
        return keys.firstOrNull { it.contains(inX, inY) }
    }

    /** The resize handle: the card's bottom right edge and a little outside it, never the last key. */
    private fun inCorner(x: Float, y: Float): Boolean {
        if (!resize.contains(x, y)) return false
        return x > WIDTH_PX - PAD || y > HEIGHT_PX - BOTTOM_PAD
    }

    companion object {
        const val ROWS = 5
        const val UNITS = 15
        const val UNIT = 104f
        const val ROW_H = 104f
        const val PAD = 40f
        const val HEADER_H = 100f
        const val BOTTOM_PAD = 36f
        const val WIDTH_PX = UNITS * UNIT + 2 * PAD
        const val HEIGHT_PX = HEADER_H + ROWS * ROW_H + BOTTOM_PAD

        /** How far a key's drawn glass stays inside its place, and its corners. */
        const val KEY_INSET = 5f
        const val KEY_RADIUS = 20f
        const val CARD_RADIUS = 52f
        const val BUTTON = 68f
        const val BUTTON_GAP = 12f

        /** The bar in the header's middle that carries it, and the room between it and the buttons at its ends. */
        const val BAR_W = 190f
        const val BAR_GAP = 24f

        /** The resize handle's reach along the card's edges, and outside them. */
        const val RESIZE_REACH = 110f
        const val RESIZE_OUT = 48f

        /** The accents over a held letter: one's width, their height and the gap to the key. */
        const val ACCENT_W = 100f
        const val ACCENT_H = 108f
        const val ACCENT_GAP = 8f

        private val SHIFTED: Map<Char, Char> = "`1234567890-=[]\\;',./".zip("~!@#$%^&*()_+{}|:\"<>?").toMap()

        private val made = HashMap<KeyArrangement, KeyboardLayout>()

        fun of(a: KeyArrangement): KeyboardLayout = synchronized(made) { made.getOrPut(a) { KeyboardLayout(a) } }
    }
}

/** The letters a held key offers over it. */
object KeyAccents {
    private val ALL = mapOf(
        'a' to "àáâäãå", 'c' to "ç", 'e' to "èéêë", 'i' to "ìíîï", 'n' to "ñ", 'o' to "òóôöõ", 's' to "ß", 'u' to "ùúûü", 'y' to "ýÿ",
    )

    /** For [key] on a card showing capitals or not, those [typeable] says the phone can type. */
    fun of(key: SpaceKey.Type, upper: Boolean, typeable: (Char) -> Boolean): List<Char> =
        ALL[key.lower].orEmpty().filter { !upper || it.uppercase().length == 1 }.map { if (upper) it.uppercaseChar() else it }.filter(typeable)
}

/** The accents open over a held letter, for the pointer that holds it. */
data class AccentStrip(val source: Int, val key: KeyboardZone, val chars: List<Char>, val picked: Int?) {
    val left: Float = (key.cx - chars.size * KeyboardLayout.ACCENT_W / 2f)
        .coerceIn(KeyboardLayout.PAD, KeyboardLayout.WIDTH_PX - KeyboardLayout.PAD - chars.size * KeyboardLayout.ACCENT_W)
    val right: Float get() = left + chars.size * KeyboardLayout.ACCENT_W
    val bottom: Float get() = key.top - KeyboardLayout.ACCENT_GAP
    val top: Float get() = bottom - KeyboardLayout.ACCENT_H

    /** The accent at ([x], [y]), a little outside the strip included; null back on the key, which keeps the plain letter. */
    fun at(x: Float, y: Float): Int? {
        val slack = KeyboardLayout.ACCENT_W / 2f
        if (y > bottom || y < top - slack || x < left - slack || x > right + slack) return null
        return ((x - left) / KeyboardLayout.ACCENT_W).toInt().coerceIn(0, chars.size - 1)
    }
}

/** What the keyboard asks the Space to do. */
sealed interface KeyboardAction {
    /** A press landed: a tick to feel and hear. */
    data object Tick : KeyboardAction

    /** [text] typed as it is. */
    data class Type(val text: Char) : KeyboardAction

    /** The letter just typed gives way to [text], picked from its accents. */
    data class Replace(val text: Char) : KeyboardAction

    /** [key] with [mods] held. A [SpaceKey.Type] comes this way only with Ctrl, Alt or Win. */
    data class Press(val key: SpaceKey, val mods: Set<KeyMod>) : KeyboardAction

    /** The Win key pressed on its own (a PC's Start menu). */
    data object WinAlone : KeyboardAction
    data object UsePhone : KeyboardAction
    data object Closed : KeyboardAction
    data class Pinned(val on: Boolean) : KeyboardAction
    data class Arranged(val arrangement: KeyArrangement) : KeyboardAction
    data class Resized(val widthDeg: Float) : KeyboardAction

    /** Brought nearer or taken further away, now [distanceM] away: [nearness] of where it floats by itself. */
    data class Distanced(val nearness: Float, val distanceM: Float) : KeyboardAction
}

/** Where the keyboard floats. */
data class KeyboardPlace(val yawDeg: Float, val pitchDeg: Float, val distanceM: Float)

object KeyboardDock {
    /** The gap between a window's bottom edge and the keyboard's top. */
    const val GAP_DEG = 0.6f

    /** The furthest below a window's middle it goes, so it never needs a look at the floor; a taller window is overlapped. */
    const val MAX_DROP_DEG = 22f
    const val MIN_PITCH_DEG = -55f

    /** In front of the window, by this share of its distance, so it reads as nearer in 3D. */
    const val NEARER = 0.92f
    const val NEAREST_M = 0.45f
    const val FARTHEST_M = 2.5f

    /** How near and how far it can be put by hand, and how far that is from where it floats by itself. */
    const val HAND_NEAREST_M = 0.3f
    const val HAND_FARTHEST_M = 6f
    const val MIN_NEARNESS = 0.2f
    const val MAX_NEARNESS = 6f

    /** With no window: this far below where the wearer looks, and this far away. */
    const val BELOW_GAZE_DEG = 10f
    const val ALONE_M = 1.25f

    /** What the wearer can see when the view does not follow the head: all of the keyboard must be inside it. */
    data class View(val yawDeg: Float, val pitchDeg: Float, val widthDeg: Float, val heightDeg: Float)

    private const val EDGE_DEG = 0.8f

    private fun away(autoM: Float, nearness: Float): Float = (autoM * nearness).coerceIn(HAND_NEAREST_M, HAND_FARTHEST_M)

    /**
     * Under [window], or in front of a gaze at ([gazeYaw], [gazePitch]) with none; kept inside [fixed] when given. [nearness]
     * is the wearer's own choice of distance, a share of the one it has by itself.
     */
    fun place(window: SpacePanel?, gazeYaw: Float, gazePitch: Float, widthDeg: Float, heightDeg: Float, fixed: View?, nearness: Float = 1f): KeyboardPlace {
        val free = if (window == null) {
            KeyboardPlace(wrapDegrees(gazeYaw), (gazePitch - BELOW_GAZE_DEG).coerceAtLeast(MIN_PITCH_DEG), away(ALONE_M, nearness))
        } else {
            val drop = (window.heightDeg / 2f + GAP_DEG + heightDeg / 2f).coerceAtMost(MAX_DROP_DEG)
            KeyboardPlace(window.yawDeg, (window.pitchDeg - drop).coerceAtLeast(MIN_PITCH_DEG), away((window.distanceM * NEARER).coerceIn(NEAREST_M, FARTHEST_M), nearness))
        }
        return if (fixed == null) free else inside(free, widthDeg, heightDeg, fixed)
    }

    /** Along the bottom of the launcher, for its search; never behind it. */
    fun overLauncher(launcher: LauncherPlacement, heightDeg: Float, fixed: View?, nearness: Float = 1f): KeyboardPlace {
        val (_, h) = LauncherGrid.angularDeg(launcher.distanceM)
        val at = KeyboardPlace(launcher.yawDeg, launcher.pitchDeg - h / 2f + heightDeg / 2f, launcher.distanceM * NEARER * nearness.coerceIn(MIN_NEARNESS, 1f))
        return if (fixed == null) at else inside(at, 0f, heightDeg, fixed)
    }

    private fun inside(p: KeyboardPlace, w: Float, h: Float, v: View): KeyboardPlace {
        val across = ((v.widthDeg - w) / 2f - EDGE_DEG).coerceAtLeast(0f)
        val down = ((v.heightDeg - h) / 2f - EDGE_DEG).coerceAtLeast(0f)
        return p.copy(
            yawDeg = wrapDegrees(v.yawDeg + wrapDegrees(p.yawDeg - v.yawDeg).coerceIn(-across, across)),
            pitchDeg = v.pitchDeg + (p.pitchDeg - v.pitchDeg).coerceIn(-down, down),
        )
    }
}

/**
 * The keyboard itself. One thread (the renderer's). A pointer is a source: 0 the trackpad's, 1 the left hand, 2 the right.
 *
 * A key types as the press goes down, not as it lets go: the hand's aim moves as a pinch opens, and typing feels quicker.
 */
class SpaceKeyboard {
    var isOpen = false
        private set

    /** Opened from the launcher's search: it types there, and goes with the launcher. */
    var forLauncher = false
        private set

    /** Pinned, it stays where it is; otherwise it follows the window being typed into. */
    var pinned = false
        private set
    var openedAtMs = 0L
        private set
    var arrangement = KeyArrangement.QWERTY
    var widthDeg = DEFAULT_WIDTH_DEG
        set(v) { field = if (v.isFinite()) v.coerceIn(MIN_WIDTH_DEG, MAX_WIDTH_DEG) else DEFAULT_WIDTH_DEG }

    var place = KeyboardPlace(0f, 0f, KeyboardDock.ALONE_M)
        private set

    /** How near the wearer keeps it, as a share of the distance it takes by itself ([KeyboardDock]); it moves with its window. */
    var nearness = 1f
        set(v) { field = if (v.isFinite()) v.coerceIn(KeyboardDock.MIN_NEARNESS, KeyboardDock.MAX_NEARNESS) else 1f }

    /** Over the launcher it is never behind it. */
    private val applied: Float get() = if (forLauncher) nearness.coerceAtMost(1f) else nearness

    /** The size and distance last told ([settle]), and its size in the room when a push or pull began. */
    private var toldWidthDeg = DEFAULT_WIDTH_DEG
    private var toldNearness = 1f
    private var roomSize: Float? = null
    private var roomMaxDeg = MAX_WIDTH_DEG

    /** Which accents the phone can type; none for a PC screen, where Alt would reach the PC. */
    var typeable: (Char) -> Boolean = { false }

    private val held = HashSet<KeyMod>()
    var caps = false
        private set

    /** The accents open over a held letter. */
    var accents: AccentStrip? = null
        private set

    val layout: KeyboardLayout get() = KeyboardLayout.of(arrangement)
    val mods: Set<KeyMod> get() = held
    val shift: Boolean get() = KeyMod.SHIFT in held

    /** The letters show as capitals (Caps Lock turns Shift round, as on any keyboard; it leaves the signs alone). */
    val capitals: Boolean get() = caps != shift

    val heightDeg: Float get() = heightDeg(widthDeg)

    private class Hold(val zone: KeyboardZone, val atMs: Long) {
        var nextMs = 0L
        var action: KeyboardAction? = null

        /** What this press put down first: the letter its accents replace. */
        var letter: SpaceKey.Type? = null
        var letterUpper = false

        /** A modifier under one hand while the other typed: let go with the hand. */
        var used = false

        // Where the card was taken hold of, for moving and sizing it.
        var dYaw = 0f
        var dPitch = 0f
        var dWidth = 0f
        var moved = false

        /** The pointer's last ray, to take hold again after a push or pull. */
        var ray: Ray? = null

        /** Closer (-1) or Further (1) under the press. */
        var away = 0
    }

    private val holds = HashMap<Int, Hold>()
    private val hovers = HashMap<Int, KeyboardZone>()
    private var lastFrameMs = Long.MIN_VALUE

    val moving: Boolean get() = holds.values.any { it.zone.item == KeyboardItem.Move || it.zone.item == KeyboardItem.Resize }

    fun open(at: KeyboardPlace, nowMs: Long, forLauncher: Boolean = false) {
        isOpen = true
        this.forLauncher = forLauncher
        pinned = false
        place = at
        openedAtMs = nowMs
        lastFrameMs = Long.MIN_VALUE
        toldWidthDeg = widthDeg
        toldNearness = nearness
        letGo()
    }

    /** Back to following the window typed into, as when it opened. */
    fun unpin() {
        pinned = false
    }

    fun close() {
        isOpen = false
        forLauncher = false
        letGo()
    }

    private fun letGo() {
        holds.clear()
        hovers.clear()
        held.clear()
        caps = false
        accents = null
        roomSize = null
    }

    fun panel(): SpacePanel = SpacePanel(PANEL_ID, "", "", "", place.yawDeg, place.pitchDeg, place.distanceM, widthDeg, heightDeg)

    /** Where [ray] meets the card's plane, canvas pixels; outside the card too. Null when it points away. */
    fun point(ray: Ray): Pair<Float, Float>? {
        val hit = PanelCurve.intersect(ray, panel()) ?: return null
        return (hit.x + 0.5f) * KeyboardLayout.WIDTH_PX to (0.5f - hit.y) * KeyboardLayout.HEIGHT_PX
    }

    /** True when the keyboard takes a press along [ray]. */
    fun covers(ray: Ray): Boolean {
        if (!isOpen) return false
        val (x, y) = point(ray) ?: return false
        return layout.at(x, y) != null
    }

    /** What the pointer [source] is on along [ray]: the item it was on until it is clearly off it, so a trembling hand stays put. */
    private fun aim(source: Int, ray: Ray): KeyboardZone? {
        val (x, y) = point(ray) ?: return null
        val at = layout.at(x, y) ?: return null
        val last = hovers[source]?.takeIf { it.item is KeyboardItem.Key && at.item is KeyboardItem.Key } ?: return at
        return if (last.contains(x, y, STICK * KeyboardLayout.UNIT) && layout.keys.contains(last)) last else at
    }

    /** The pointers on the card this frame; one that holds something keeps it lit. */
    fun hover(rays: List<Pair<Int, Ray>>) {
        val on = rays.associate { (source, ray) -> source to (holds[source]?.zone ?: aim(source, ray)) }
        hovers.clear()
        for ((source, zone) in on) if (zone != null) hovers[source] = zone
        accents?.let { strip ->
            val ray = rays.firstOrNull { it.first == strip.source }?.second ?: return@let
            pick(strip, ray)
        }
    }

    private fun pick(strip: AccentStrip, ray: Ray) {
        val picked = point(ray)?.let { (x, y) -> strip.at(x, y) }
        if (picked != strip.picked) accents = strip.copy(picked = picked)
    }

    val hovered: Collection<KeyboardZone> get() = hovers.values

    /** The items under a press now. */
    fun pressed(item: KeyboardItem): Boolean = holds.values.any { it.zone.item == item }

    fun holds(source: Int): Boolean = source in holds

    fun down(source: Int, ray: Ray, nowMs: Long): List<KeyboardAction> {
        if (!isOpen) return emptyList()
        val zone = aim(source, ray) ?: return emptyList()
        val hold = Hold(zone, nowMs)
        hovers[source] = zone
        holds[source] = hold
        return when (val item = zone.item) {
            is KeyboardItem.Key -> key(item.key, hold, nowMs)
            KeyboardItem.Pin -> {
                pinned = !pinned
                listOf(KeyboardAction.Tick, KeyboardAction.Pinned(pinned))
            }
            KeyboardItem.Phone -> listOf(KeyboardAction.Tick, KeyboardAction.UsePhone)
            KeyboardItem.Close -> {
                close()
                listOf(KeyboardAction.Tick, KeyboardAction.Closed)
            }
            KeyboardItem.Closer, KeyboardItem.Further -> {
                hold.away = if (item == KeyboardItem.Further) 1 else -1
                hold.nextMs = nowMs + STEP_HOLD_MS
                away(place.distanceM * if (hold.away > 0) STEP else 1f / STEP)
                listOf(KeyboardAction.Tick)
            }
            KeyboardItem.Move, KeyboardItem.Resize -> {
                grip(hold, ray)
                listOf(KeyboardAction.Tick)
            }
        }
    }

    /** Takes hold of the card along [ray], where it is and as large as it is now. */
    private fun grip(hold: Hold, ray: Ray) {
        hold.ray = ray
        val (yaw, pitch) = aimOf(ray) ?: return
        hold.dYaw = wrapDegrees(place.yawDeg - yaw)
        hold.dPitch = place.pitchDeg - pitch
        hold.dWidth = widthDeg - 2f * wrapDegrees(yaw - place.yawDeg)
    }

    private fun gripAgain() = holds.values.forEach { h -> h.ray?.let { grip(h, it) } }

    /** Whether a trackpad click along [ray] picks the card up: its header's bar and all round it, or its corner. */
    fun handle(ray: Ray): Boolean {
        val (x, y) = point(ray) ?: return false
        val item = layout.at(x, y)?.item
        return isOpen && (item == KeyboardItem.Move || item == KeyboardItem.Resize)
    }

    /** Pushed by [dy] pad units, up is further: the same feel as a window ([PadWindowMath.pushPull]). */
    fun push(dy: Float) = away(PadWindowMath.pushPull(panel(), dy).distanceM)

    /** One step of the trackpad's Further or Closer button. */
    fun step(further: Boolean, step: Float) = away(com.hayeco.flipspaces.core.pointer.CoverWindowStep.distance(place.distanceM, further, step))

    /**
     * To [distanceM]. It keeps its size in the room, as a window does, so it looks larger as it comes nearer, but only up to
     * [NEAR_WIDTH_DEG] unless it was wider: past that the outer keys would leave the glasses' view.
     */
    private fun away(distanceM: Float) {
        if (!isOpen || !distanceM.isFinite()) return
        val from = place.distanceM
        val was = applied
        nearness = was * distanceM.coerceIn(KeyboardDock.HAND_NEAREST_M, KeyboardDock.HAND_FARTHEST_M) / from
        val to = from * applied / was
        val size = roomSize ?: (tan(widthDeg * DEG / 2f) * from).also {
            roomSize = it
            roomMaxDeg = maxOf(widthDeg, NEAR_WIDTH_DEG)
        }
        widthDeg = (2f * atan(size / to) / DEG).coerceAtMost(roomMaxDeg)
        place = place.copy(distanceM = to)
        gripAgain()
    }

    /** Sized to [ratio] of what it is, by two fingers. */
    fun scale(ratio: Float) {
        if (!isOpen || !ratio.isFinite()) return
        widthDeg *= ratio
        roomSize = null
        gripAgain()
    }

    /** After a gesture: the size and the distance to keep, when they changed. */
    fun settle(): List<KeyboardAction> = buildList {
        roomSize = null
        if (widthDeg != toldWidthDeg) add(KeyboardAction.Resized(widthDeg))
        if (nearness != toldNearness) add(KeyboardAction.Distanced(nearness, place.distanceM))
        toldWidthDeg = widthDeg
        toldNearness = nearness
    }

    /** The direction from the eyes to where [ray] meets the keyboard's distance. */
    private fun aimOf(ray: Ray): Pair<Float, Float>? {
        val t = CursorDepth.sphere(ray, place.distanceM) ?: return null
        val a = Angles.of(ray.at(t).normalized())
        return a.yawDeg to a.pitchDeg
    }

    private fun key(key: SpaceKey, hold: Hold, nowMs: Long): List<KeyboardAction> {
        val out = mutableListOf<KeyboardAction>(KeyboardAction.Tick)
        when (key) {
            is SpaceKey.Mod -> if (key.mod in held) {
                held -= key.mod
                // Win twice is Win on its own; the others are only let go.
                if (key.mod == KeyMod.WIN) out += KeyboardAction.WinAlone
            } else {
                held += key.mod
            }
            SpaceKey.CapsLock -> caps = !caps
            SpaceKey.Arrangement -> {
                arrangement = arrangement.next()
                out += KeyboardAction.Arranged(arrangement)
            }
            is SpaceKey.Type -> {
                val upper = if (key.letter) capitals else shift
                out += if (held.any { it != KeyMod.SHIFT }) {
                    KeyboardAction.Press(key, held.toSet())
                } else {
                    hold.letter = key.takeIf { it.letter && !forLauncher }
                    hold.letterUpper = upper
                    hold.nextMs = nowMs + HOLD_MS
                    KeyboardAction.Type(if (upper) key.upper else key.lower)
                }
                typed()
            }
            is SpaceKey.Plain -> {
                val action = KeyboardAction.Press(key, held.toSet())
                out += action
                if (key.repeats) {
                    hold.action = action
                    hold.nextMs = nowMs + HOLD_MS
                }
                typed()
            }
        }
        return out
    }

    /** After a key: the tapped modifiers are spent; one a hand still holds down stays, and goes when that hand lets go. */
    private fun typed() {
        val down = holds.values.filter { it.zone.item.let { i -> i is KeyboardItem.Key && i.key is SpaceKey.Mod } }
        down.forEach { it.used = true }
        held.retainAll(down.map { ((it.zone.item as KeyboardItem.Key).key as SpaceKey.Mod).mod }.toSet())
    }

    fun move(source: Int, ray: Ray): List<KeyboardAction> {
        val hold = holds[source] ?: return emptyList()
        accents?.takeIf { it.source == source }?.let { pick(it, ray) }
        val item = hold.zone.item
        if (item != KeyboardItem.Move && item != KeyboardItem.Resize) return emptyList()
        hold.ray = ray
        val (yaw, pitch) = aimOf(ray) ?: return emptyList()
        if (item == KeyboardItem.Resize) {
            roomSize = null
            widthDeg = 2f * wrapDegrees(yaw - place.yawDeg) + hold.dWidth
            return emptyList()
        }
        val to = place.copy(yawDeg = wrapDegrees(yaw + hold.dYaw), pitchDeg = (pitch + hold.dPitch).coerceIn(-PanelLimits.MAX_PITCH, PanelLimits.MAX_PITCH))
        // A press on the header with a small tremble is not a move, so it does not come off its window.
        if (!hold.moved && abs(wrapDegrees(to.yawDeg - place.yawDeg)) < MOVE_DEG && abs(to.pitchDeg - place.pitchDeg) < MOVE_DEG) return emptyList()
        hold.moved = true
        place = to
        if (pinned) return emptyList()
        // Put somewhere by hand, it stays there.
        pinned = true
        return listOf(KeyboardAction.Pinned(true))
    }

    fun up(source: Int, cancel: Boolean): List<KeyboardAction> {
        val hold = holds.remove(source) ?: return emptyList()
        val strip = accents?.takeIf { it.source == source }
        if (strip != null) accents = null
        val item = hold.zone.item
        if (item is KeyboardItem.Key && item.key is SpaceKey.Mod && hold.used) held -= item.key.mod
        if (item !is KeyboardItem.Key) return settle()
        val picked = strip?.picked
        return if (picked != null && !cancel) listOf(KeyboardAction.Tick, KeyboardAction.Replace(strip.chars[picked])) else emptyList()
    }

    /** One frame: held keys repeat, a held letter opens its accents, and the card glides to [dock] unless pinned or in hand. */
    fun frame(nowMs: Long, dock: KeyboardPlace?): List<KeyboardAction> {
        if (!isOpen) return emptyList()
        val dt = if (lastFrameMs == Long.MIN_VALUE) 0L else (nowMs - lastFrameMs).coerceIn(0L, 100L)
        lastFrameMs = nowMs
        if (dock != null && !pinned && !moving) glide(dock, dt)
        var out: MutableList<KeyboardAction>? = null
        for (h in holds.values) if (h.away != 0 && nowMs >= h.nextMs) away(place.distanceM * exp(h.away * STEP_RATE * dt / 1000f))
        for ((source, h) in holds) {
            if (h.away != 0) continue
            if (h.nextMs == 0L || nowMs < h.nextMs) continue
            val action = h.action
            val letter = h.letter
            if (action != null) {
                h.nextMs = nowMs + REPEAT_MS
                out = (out ?: mutableListOf()).apply { add(action) }
            } else {
                h.nextMs = 0L
                if (letter != null && accents == null) {
                    val chars = KeyAccents.of(letter, h.letterUpper, typeable)
                    if (chars.isNotEmpty()) accents = AccentStrip(source, h.zone, chars, null)
                }
            }
        }
        return out ?: emptyList()
    }

    private fun glide(to: KeyboardPlace, dtMs: Long) {
        val dYaw = wrapDegrees(to.yawDeg - place.yawDeg)
        val dPitch = to.pitchDeg - place.pitchDeg
        if (abs(dYaw) < 0.02f && abs(dPitch) < 0.02f && abs(to.distanceM - place.distanceM) < 0.002f) {
            place = to
            return
        }
        val k = 1f - exp(-dtMs / GLIDE_MS)
        place = KeyboardPlace(wrapDegrees(place.yawDeg + dYaw * k), place.pitchDeg + dPitch * k, place.distanceM + (to.distanceM - place.distanceM) * k)
    }

    companion object {
        /** The card's id as a panel, apart from every window's and the Control Center's. */
        const val PANEL_ID = -4
        const val DEFAULT_WIDTH_DEG = 36f

        /** 1.9.1 (John Davis: "a few levels smaller on keyboard size"): 24 before; a key is still 0.8 degrees wide here. */
        const val MIN_WIDTH_DEG = 12f
        const val MAX_WIDTH_DEG = 60f

        /** How far into the next key, in key widths, the pointer goes before that key has it. */
        const val STICK = 0.12f

        /** A key held this long repeats or opens its accents; then it repeats this often. */
        const val HOLD_MS = 450L
        const val REPEAT_MS = 55L
        const val MOVE_DEG = 0.5f

        /** Closer and Further: a press's step, then, held this long, on by this much a second (e to the power of it). */
        const val STEP = 1.08f
        const val STEP_HOLD_MS = 300L
        const val STEP_RATE = 0.8f

        /** Brought nearer it grows to this width, unless it was wider. */
        const val NEAR_WIDTH_DEG = 46f
        private const val DEG = (Math.PI / 180.0).toFloat()
        private const val GLIDE_MS = 90f

        fun heightDeg(widthDeg: Float): Float = widthDeg * KeyboardLayout.HEIGHT_PX / KeyboardLayout.WIDTH_PX

        /** The setting's name in the Menu, and what it says under it. */
        val LABEL: String get() = UiText.get("spatial_keyboard_label", "Spatial keyboard")
        val SUBTITLE: String get() = UiText.get("spatial_keyboard_subtitle", "Type in the glasses with the cursor or your hands, instead of on the phone")
    }
}
