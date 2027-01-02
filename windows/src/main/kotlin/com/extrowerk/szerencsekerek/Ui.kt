package com.extrowerk.szerencsekerek

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Graphics2D
import java.awt.event.KeyEvent
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

private const val BG = "#141233"
private const val SOLVE_BG = "#176B3C"
private const val GOLD = "#FFC93C"
private const val CREAM = "#F4F1E6"
private const val WHITE = "#FFFFFF"
private const val VIOLET = "#4A45A8"
private const val PANEL = "#2A2766"
private val PLAYERS = listOf("#1F6FEB", "#D32F3A", "#1E8E4E")
private val WHEEL_COLORS = listOf("#D32F3A", "#1F6FEB", "#E8901A", "#1E8E4E", "#7A3FC4", "#0E8C9B")

const val VIEW_W = 1280f
const val VIEW_H = 720f
private const val PRIZE_DELAY = 3000L
private const val WX = 1045f
private const val WY = 232f
private const val WR = 205f

/** Mentés: a játékosnevek és a félbehagyott játék. */
class Saved(var names: List<String> = listOf("", "", ""), var game: String? = null)

/** A teljes képernyő: minden rajzolás újra megadja, hol mire lehet kattintani. */
class Ui(
    private val scope: CoroutineScope, private val saved: Saved, private val now: () -> Long,
    private val store: () -> Unit = {}, private val repaint: () -> Unit = {}, private val play: (Sound) -> Unit = {},
) {
    enum class Screen { HOME, GAME, PRIZE }
    class Hit(val label: String, val l: Float, val t: Float, val r: Float, val b: Float, val action: () -> Unit) {
        operator fun contains(p: Pair<Float, Float>) = p.first in l..r && p.second in t..b
    }

    var screen = Screen.HOME; private set
    var table: LocalTable? = null; private set
    var hits = listOf<Hit>(); private set
    private val drawing = mutableListOf<Hit>()
    private var mouse = -1f to -1f

    // Nevek
    private val names = saved.names.map { StringBuilder(it) }
    private var focus = 0

    // Megfejtés beírása
    var typing: CharArray? = null; private set
    var cursor: Int? = null; private set

    private var heard: Snap? = null

    // Kerék
    private var angle = 0f
    private var running: Spin? = null
    private var from = 0f
    private var spunAt = 0L

    // Díjátadó
    private var prizeAt = 0L
    private class Bit(val x: Float, val delay: Float, val speed: Float, val size: Float, val color: String)
    private val bits = List(110) {
        Bit(Random.nextFloat(), Random.nextFloat(), .6f + Random.nextFloat() * .7f, 5 + Random.nextFloat() * 7,
            (PLAYERS + GOLD + WHITE).random())
    }

    /** Kell-e folyamatosan újrarajzolni. */
    val animating get() = running != null || screen == Screen.PRIZE && table?.snap?.prize != null

    private fun savedGame() = saved.game?.let { Game.load(it) }?.takeIf { it.phase != Phase.GAME_OVER || it.prize == null }

    private fun play(game: Game) {
        val t = LocalTable(scope, game) { saved.game = it.save(); store() }
        table = t
        saved.game = game.save()
        typing = null; cursor = null; running = null; angle = 0f
        screen = Screen.GAME
        heard = t.snap
        t.onChange = { if (table === t) changed() }
        if (t.snap?.fresh == true) play(Sound.NEW)
        changed()
        store()
    }

    private fun newGame() {
        saved.names = names.map { it.toString().trim() }
        val n = saved.names
        play(Game(listOf(n[0].ifEmpty { "Kék" }, n[1].ifEmpty { "Piros" }) + listOf(n[2]).filter { it.isNotEmpty() }))
    }

    private fun changed() {
        val t = table ?: return
        val s = t.snap ?: return
        if (screen != Screen.HOME) soundFor(heard, s)?.let(play)
        heard = s
        val spin = s.spin
        if (spin == null) { running = null; angle = s.angle }
        else if (spin.id != running?.id) { running = spin; from = angle; spunAt = now() }
        // Előbb marad idő elolvasni a megfejtést.
        if (s.phase == Phase.GAME_OVER && screen == Screen.GAME) scope.launch {
            delay(PRIZE_DELAY)
            if (table === t && screen == Screen.GAME && t.snap?.phase == Phase.GAME_OVER) showPrize()
        }
        repaint()
    }

    private fun showPrize() { screen = Screen.PRIZE; prizeAt = now(); repaint() }
    private fun showHome() { stopTyping(); screen = Screen.HOME; repaint() }

    // ---- Megfejtés beírása ----

    private fun hidden() = table?.snap?.text?.let { s -> s.indices.filter { s[it] == '_' } } ?: emptyList()

    private fun startTyping() {
        val s = table?.snap ?: return
        if (!s.canSolve || typing != null) return
        typing = CharArray(s.text.length) { '_' }
        cursor = hidden().firstOrNull()
        repaint()
    }

    private fun stopTyping() { typing = null; cursor = null; repaint() }

    private fun type(c: Char) {
        val d = typing ?: return
        val at = cursor ?: return
        d[at] = c
        val free = hidden().filter { d[it] == '_' }
        cursor = free.firstOrNull { it > at } ?: free.firstOrNull()
        repaint()
    }

    private fun erase() {
        val d = typing ?: return
        val at = cursor
        // A kurzor alatti betűt törli, ha nincs ott, akkor az előzőt.
        val i = if (at != null && d[at] != '_') at else hidden().lastOrNull { d[it] != '_' && (at == null || it < at) }
            ?: hidden().lastOrNull { d[it] != '_' } ?: return
        d[i] = '_'
        cursor = i
        repaint()
    }

    private fun step(by: Int) {
        val cells = hidden()
        if (typing == null || cells.isEmpty()) return
        val i = cursor?.let { cells.indexOf(it) } ?: if (by > 0) -1 else cells.size
        cursor = cells[Math.floorMod(i + by, cells.size)]
        repaint()
    }

    private fun full() = typing?.let { d -> hidden().all { d[it] != '_' } } == true

    private fun send() {
        val d = typing ?: return
        val t = table ?: return
        if (!full()) return
        val s = t.snap!!.text
        typing = null; cursor = null
        t.solve(String(CharArray(d.size) { if (s[it] == '_') d[it] else s[it] }).uppercase(HU))
    }

    // ---- Egér és billentyűzet, a rajz egységeiben ----

    private var grab: Float? = null
    private var grabTime = 0L
    private var speed = 0f

    private fun canSpin() = screen == Screen.GAME && typing == null && table?.snap?.let { it.canSpin && it.spin == null } == true
    private fun around(x: Float, y: Float) = Math.toDegrees(atan2((y - WY).toDouble(), (x - WX).toDouble())).toFloat()
    /** Mutassa-e a kezet az egérkurzor. */
    fun clickable(x: Float, y: Float) = hits.any { (x to y) in it } || canSpin() && hypot(x - WX, y - WY) < WR

    fun move(x: Float, y: Float) { mouse = x to y; repaint() }

    fun press(x: Float, y: Float) {
        val hit = hits.lastOrNull { (x to y) in it }
        if (hit != null) hit.action()
        else if (canSpin() && hypot(x - WX, y - WY) < WR) { grab = around(x, y); grabTime = now(); speed = 0f }
        repaint()
    }

    fun drag(x: Float, y: Float) {
        mouse = x to y
        val last = grab ?: return
        val a = around(x, y)
        val d = Math.IEEEremainder((a - last).toDouble(), 360.0).toFloat()
        val dt = (now() - grabTime).coerceAtLeast(1)
        speed = speed * .5f + d * 1000f / dt * .5f
        angle += d; grab = a; grabTime = now()
        repaint()
    }

    fun release() {
        if (grab != null && now() - grabTime < 100 && abs(speed) > 120f && canSpin()) table?.spin(speed)
        grab = null
    }

    fun typed(char: Char) {
        val c = char.toString().uppercase(HU).singleOrNull() ?: return
        when (screen) {
            Screen.HOME -> if (!char.isISOControl() && names[focus].length < 12) names[focus].append(char)
            Screen.GAME -> if (c in ALPHABET) { if (typing != null) type(c) else table?.pick(c) }
            Screen.PRIZE -> {}
        }
        repaint()
    }

    /** Igaz, ha a billentyűt felhasználta. */
    fun key(code: Int): Boolean {
        val t = table
        val s = t?.snap
        when (screen) {
            Screen.HOME -> when (code) {
                KeyEvent.VK_BACK_SPACE -> names[focus].let { if (it.isNotEmpty()) it.setLength(it.length - 1) }
                KeyEvent.VK_TAB, KeyEvent.VK_DOWN -> focus = (focus + 1) % 3
                KeyEvent.VK_UP -> focus = (focus + 2) % 3
                KeyEvent.VK_ENTER -> if (focus < 2) focus++ else newGame()
                else -> return false
            }
            Screen.GAME -> when {
                typing != null -> when (code) {
                    KeyEvent.VK_BACK_SPACE -> erase()
                    KeyEvent.VK_ENTER -> send()
                    KeyEvent.VK_ESCAPE -> stopTyping()
                    KeyEvent.VK_LEFT -> step(-1)
                    KeyEvent.VK_RIGHT -> step(1)
                    else -> return false
                }
                code == KeyEvent.VK_ESCAPE -> showHome()
                code == KeyEvent.VK_SPACE -> if (canSpin()) t?.spin()
                code == KeyEvent.VK_ENTER -> when (s?.phase) {
                    Phase.ROUND_OVER -> t.next()
                    Phase.GAME_OVER -> showPrize()
                    else -> startTyping()
                }
                else -> return false
            }
            Screen.PRIZE -> if (code == KeyEvent.VK_ESCAPE) showHome() else return false
        }
        repaint()
        return true
    }

    // ---- Rajz ----

    /** Az ablak pontjából a rajz egysége. */
    fun toView(x: Int, y: Int, w: Int, h: Int): Pair<Float, Float> {
        val k = min(w / VIEW_W, h / VIEW_H)
        return (x - (w - VIEW_W * k) / 2) / k to (y - (h - VIEW_H * k) / 2) / k
    }

    fun paint(g: Graphics2D, w: Int, h: Int) {
        g.color = color(if (screen == Screen.GAME && typing != null) SOLVE_BG else BG)
        g.fillRect(0, 0, w, h)
        drawing.clear()
        val k = min(w / VIEW_W, h / VIEW_H)
        Pen(g, if (screen == Screen.PRIZE) (now() - prizeAt) / 1000f else 0f).moved((w - VIEW_W * k) / 2, (h - VIEW_H * k) / 2, k) {
            when (screen) {
                Screen.HOME -> home()
                Screen.GAME -> game()
                Screen.PRIZE -> prize()
            }
        }
        hits = drawing.toList()
    }

    private fun Pen.button(label: String, l: Float, t: Float, r: Float, b: Float, back: String, ink: String,
        enabled: Boolean = true, size: Float = 24f, dim: Float = .35f, action: () -> Unit) {
        val old = g.composite
        if (!enabled) g.composite = java.awt.AlphaComposite.SrcOver.derive(dim)
        rect(l, t, r, b, back, 9f)
        if (enabled && mouse.first in l..r && mouse.second in t..b) frame(l, t, r, b, WHITE, 2.5f, 9f)
        text(label, (l + r) / 2, (t + b) / 2 + size * .36f, size, ink, max = r - l - 12)
        g.composite = old
        if (enabled) drawing += Hit(label, l, t, r, b, action)
    }

    private fun Pen.home() {
        text("SZERENCSEKERÉK", VIEW_W / 2, 125f, 76f, GOLD)
        var y = 190f
        if (savedGame() != null) button("FOLYTATÁS", 440f, y, 840f, y + 62, PLAYERS[2], WHITE) { savedGame()?.let { play(it) } }
        y += 105
        text("Játékosok (2–3)", VIEW_W / 2, y, 22f, WHITE)
        val hints = listOf("Kék játékos", "Piros játékos", "Zöld játékos (elhagyható)")
        for (i in 0..2) {
            val t = y + 20 + i * 70
            rect(440f, t, 840f, t + 58, PLAYERS[i], 9f)
            if (focus == i) frame(440f, t, 840f, t + 58, GOLD, 4f, 9f)
            val name = names[i].toString()
            if (name.isEmpty() && focus != i) text(hints[i], 460f, t + 37, 22f, "#C9D3F0", -1)
            else text(name + if (focus == i) "|" else "", 460f, t + 37, 24f, WHITE, -1)
            drawing += Hit(hints[i], 440f, t, 840f, t + 58) { focus = i }
        }
        button("ÚJ JÁTÉK", 440f, y + 250, 840f, y + 314, GOLD, BG) { newGame() }
        text("F11: teljes képernyő", VIEW_W / 2, 690f, 16f, "#8E8BC8")
    }

    private fun Pen.game() {
        val t = table ?: return
        val s = t.snap ?: return
        val spinning = s.spin != null
        text(s.category.uppercase(HU), 30f, 45f, 28f, GOLD, -1)
        text(if (s.extraRound) "ráadáskör" else "${s.round}/$ROUNDS kör", 805f, 45f, 20f, WHITE, 1)
        board(s)
        val message = when {
            spinning -> "Pörög a kerék…"
            typing != null -> "Írd be a hiányzó betűket!"
            else -> s.message
        }
        text(message, 417f, 366f, 25f, WHITE, max = 770f)
        if (!spinning && typing == null && s.phase == Phase.TURN && s.seats[s.current].round >= VOWEL_PRICE)
            text("Magánhangzó: ${ft(VOWEL_PRICE)}", 417f, 393f, 17f, GOLD)

        // Betűk: beíráskor ábécésorrend
        val rows = if (typing != null) ALPHABET.chunked(12) else CONSONANTS.chunked(11) + VOWELS
        for ((row, letters) in rows.withIndex()) {
            val w = if (letters.length > 12) 55.3f else 64f
            val left = 417.5f - letters.length * w / 2
            for ((i, c) in letters.withIndex()) {
                val on = typing != null || !spinning && c in s.pickable
                val l = left + i * w
                val top = 410f + row * 62
                button(c.toString(), l + 2.5f, top, l + w - 2.5f, top + 56, if (c in VOWELS) GOLD else VIOLET,
                    if (c in VOWELS) BG else WHITE, on, 26f, if (c in s.guessed) .1f else .35f) {
                    if (typing != null) type(c) else t.pick(c)
                }
            }
        }

        if (typing != null) {
            button("MÉGSE", 30f, 608f, 250f, 670f, VIOLET, WHITE) { stopTyping() }
            button("TÖRLÉS", 260f, 608f, 460f, 670f, VIOLET, WHITE) { erase() }
            button("BEKÜLDÖM", 470f, 608f, 805f, 670f, GOLD, BG, full()) { send() }
        } else when (s.phase) {
            Phase.ROUND_OVER -> button("KÖVETKEZŐ KÖR", 30f, 608f, 805f, 670f, GOLD, BG) { t.next() }
            Phase.GAME_OVER -> button("DÍJÁTADÓ", 30f, 608f, 805f, 670f, GOLD, BG) { showPrize() }
            else -> {
                button("PÖRGET", 30f, 608f, 530f, 670f, GOLD, BG, canSpin()) { t.spin() }
                button("BEÍROM", 540f, 608f, 805f, 670f, VIOLET, WHITE, s.canSolve) { startTyping() }
            }
        }
        text(if (typing != null) "Enter: beküldés  ·  nyilak: mozgás  ·  Esc: mégse"
            else "szóköz: pörgetés  ·  betűk a billentyűzeten  ·  Enter: megfejtés  ·  Esc: menü",
            417f, 700f, 15f, if (typing != null) "#BFE8CD" else "#8E8BC8")

        wheel(s)
        // Játékosok
        val h = if (s.seats.size > 2) 68f else 92f
        for ((i, p) in s.seats.withIndex()) {
            val top = 470f + i * (h + 10)
            val on = i == s.current
            val old = g.composite
            g.composite = java.awt.AlphaComposite.SrcOver.derive(if (i !in s.active) .35f else if (on) 1f else .75f)
            rect(840f, top, 1250f, top + h, PLAYERS[i], 10f)
            if (on) frame(840f, top, 1250f, top + h, GOLD, 5f, 10f)
            text(p.name, 860f, top + h / 2 + 9, 26f, WHITE, -1, 190f)
            text(ft(p.round), 1232f, top + h / 2 - 2, 26f, WHITE, 1)
            text("Össz: ${ft(p.total)}", 1232f, top + h / 2 + 22, 17f, WHITE, 1)
            g.composite = old
        }
    }

    private fun Pen.board(s: Snap) {
        val lines = wrapAt(s.text)
        val cw = 775f / BOARD_COLS
        val ch = 66f
        val draft = typing
        for (row in 0 until BOARD_ROWS) for (col in 0 until BOARD_COLS) {
            val l = 30 + col * cw
            val t = 62 + row * ch
            val line = lines.getOrNull(row - (BOARD_ROWS - lines.size) / 2)
            val i = line?.let { (start, text) ->
                val at = col - (BOARD_COLS - text.length) / 2
                if (at in text.indices && text[at] != ' ') start + at else null
            }
            val open = i != null && s.text[i] == '_'
            val c = if (i == null) ' ' else if (open) draft?.get(i) ?: '_' else s.text[i]
            val up = c.uppercaseChar()
            rect(l + 2.5f, t + 2.5f, l + cw - 2.5f, t + ch - 2.5f, when {
                i == null -> if (draft != null) "#0E4A2A" else PANEL
                i == cursor -> GOLD
                open && c != '_' -> "#8FE3A6"
                draft == null && up == s.last -> GOLD
                else -> CREAM
            }, 5f)
            if (i != null && c != '_') text(up.toString(), l + cw / 2, t + ch / 2 + 16, 45f)
            if (open && draft != null) drawing += Hit("mező $i", l, t, l + cw, t + ch) { cursor = i }
        }
    }

    private fun Pen.wheel(s: Snap) {
        running?.let {
            val left = 1 - ((now() - spunAt).toFloat() / it.ms).coerceIn(0f, 1f)
            angle = from + (it.end - from) * (1 - left * left)
        }
        turned(angle, WX, WY) {
            for ((i, v) in WHEEL.withIndex()) {
                // A 0. mező közepe felül van.
                slice(WX, WY, WR, -90f - STEP / 2 + i * STEP, STEP, when (v) {
                    BANKRUPT -> "#000000"
                    SKIP -> CREAM
                    else -> WHEEL_COLORS[i % WHEEL_COLORS.size]
                })
                turned(-90f - STEP / 2 + i * STEP, WX, WY) { line(WX, WY, WX + WR, WY, CREAM, 2f) }
                val size = if (v == SKIP) WR * .083f else WR * (if (v < 0) .11f else .145f)
                turned(-90f + i * STEP, WX, WY) {
                    text(when (v) { BANKRUPT -> "CSŐD"; SKIP -> "KIMARADSZ"; else -> v.toString() },
                        WX + WR * .92f, WY + size * .36f, size, if (v == SKIP) "#000000" else WHITE, 1)
                }
            }
            ring(WX, WY, WR, CREAM, 6f)
        }
        poly(GOLD, WX - 18, WY - WR - 13, WX + 18, WY - WR - 13, WX, WY - WR + 14)
        val r = WR * .36f
        val on = s.canSolve && typing == null
        circle(WX, WY, r, BG)
        circle(WX, WY, r * .93f, if (on) GOLD else "#8A88A8")
        text("MEGFEJTEM", WX, WY + 7, 20f, max = r * 1.65f)
        if (on) drawing += Hit("MEGFEJTEM", WX - r, WY - r, WX + r, WY + r) { startTyping() }
    }

    private fun Pen.prize() {
        val t = table ?: return
        val s = t.snap ?: return
        val name = s.seats[s.winner].name
        val prize = s.prize
        text("$name nyert!", VIEW_W / 2, 65f, 50f, GOLD, max = 1200f)
        if (prize == null) {
            text("$name, válassz főnyereményt!", VIEW_W / 2, 105f, 24f, WHITE, max = 1200f)
            for ((i, p) in Prize.entries.withIndex()) {
                val l = 30f + i % 4 * 307
                val top = 130f + i / 4 * 290
                rect(l, top, l + 299, top + 280, PANEL, 10f)
                if (mouse.first in l..l + 299 && mouse.second in top..top + 280) frame(l, top, l + 299, top + 280, GOLD, 4f, 10f)
                moved(l + 149.5f, top + 126, 2.35f) { p.draw(this) }
                text(p.title, l + 149.5f, top + 262, 18f, WHITE, max = 285f)
                drawing += Hit(p.title, l, top, l + 299, top + 280) { t.choosePrize(p); prizeAt = now() }
            }
            return
        }
        text("A választott főnyeremény: ${prize.title}", VIEW_W / 2, 108f, 25f, WHITE, max = 1200f)
        moved(400f, 420f, 5.4f) { prize.draw(this) }
        for ((row, seat) in s.seats.withIndex().sortedByDescending { it.value.total }.withIndex()) {
            val top = 210f + row * 88
            rect(780f, top, 1230f, top + 76, PLAYERS[seat.index], 10f)
            text(seat.value.name, 802f, top + 47, 27f, WHITE, -1, 220f)
            text(ft(seat.value.total), 1208f, top + 47, 27f, WHITE, 1)
        }
        for (b in bits) {
            val f = (sec / 4 * b.speed + b.delay) % 1f
            val x = b.x * VIEW_W
            val y = f * VIEW_H * 1.1f - VIEW_H * .05f
            turned((sec / 4 * b.speed + b.delay) * 720, x, y) { rect(x - b.size, y - b.size * .6f, x + b.size, y + b.size * .6f, b.color, 0f) }
        }
        button("VISSZAVÁGÓ", 780f, 520f, 1230f, 584f, GOLD, BG) { play(Game(s.seats.map { it.name })) }
        button("MENÜ", 780f, 596f, 1230f, 656f, VIOLET, WHITE) { showHome() }
    }

    private companion object { val HU = Locale("hu", "HU") }
}
