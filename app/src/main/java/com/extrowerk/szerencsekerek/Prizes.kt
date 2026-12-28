package com.extrowerk.szerencsekerek

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** A választható főnyeremények; mindegyiknek saját rajza van, logó nélkül. */
enum class Prize(val title: String, val draw: Pen.() -> Unit) {
    HELIA("Helia-D ajándékcsomag", { helia() }),
    TIKO("Tiko Time óracsomag", { watches() }),
    SKALA("Skála Metró utalvány", { shopping() }),
    KERAVILL("Keravill edények", { pots() }),
    ARANYPOK("Aranypók ajándékcsomag", { yarn() }),
    VASEDENY("Vasedény ajándékcsomag", { hardware() }),
    IBUSZ("IBUSZ utazási iroda utalványa", { travel() }),
    EDUSCHO("Eduscho kávé ajándékcsomag", { coffee() });

    companion object {
        fun of(name: String?) = entries.find { it.name == name }
    }
}

private const val CREAM = "#F4F1E6"
private const val YELLOW = "#FFC93C"
private const val DARK = "#141233"

/** Rajzoló egy -50..50 egységes vásznon; [sec] a mozgó részek ideje. */
class Pen(private val c: Canvas, private val u: Float, val sec: Float) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private fun fill(color: String) { p.style = Paint.Style.FILL; p.color = Color.parseColor(color) }
    private fun stroke(color: String, w: Float) {
        p.style = Paint.Style.STROKE; p.color = Color.parseColor(color); p.strokeWidth = w * u
    }

    fun rect(l: Float, t: Float, r: Float, b: Float, color: String, round: Float = 1.5f) {
        fill(color); c.drawRoundRect(l * u, t * u, r * u, b * u, round * u, round * u, p)
    }
    fun oval(l: Float, t: Float, r: Float, b: Float, color: String) { fill(color); c.drawOval(l * u, t * u, r * u, b * u, p) }
    fun circle(x: Float, y: Float, r: Float, color: String) { fill(color); c.drawCircle(x * u, y * u, r * u, p) }
    fun ring(x: Float, y: Float, r: Float, color: String, w: Float) { stroke(color, w); c.drawCircle(x * u, y * u, r * u, p) }
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: String, w: Float) {
        stroke(color, w); c.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, p)
    }
    fun arc(l: Float, t: Float, r: Float, b: Float, from: Float, sweep: Float, color: String, w: Float) {
        stroke(color, w); c.drawArc(l * u, t * u, r * u, b * u, from, sweep, false, p)
    }
    fun poly(color: String, vararg xy: Float) {
        fill(color)
        val path = Path()
        for (i in xy.indices step 2) if (i == 0) path.moveTo(xy[0] * u, xy[1] * u) else path.lineTo(xy[i] * u, xy[i + 1] * u)
        path.close()
        c.drawPath(path, p)
    }
    fun text(s: String, x: Float, y: Float, size: Float, color: String = DARK) {
        fill(color); p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = size * u
        c.drawText(s, x * u, y * u, p)
    }
    fun turned(deg: Float, x: Float, y: Float, block: Pen.() -> Unit) {
        c.save(); c.rotate(deg, x * u, y * u); block(); c.restore()
    }
    /** Hullámzó gőz. */
    fun steam(x: Float, y: Float) {
        stroke("#B8C4E8", 1.6f)
        val path = Path()
        for (i in 0..12) {
            val px = (x + 2.2f * sin(i * .8f - sec * 3)) * u
            val py = (y - i * 1.2f) * u
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        c.drawPath(path, p)
    }
}

private fun Pen.helia() {
    // Tégelyek és flakonok a dobozban
    rect(-27f, -28f, -11f, 0f, CREAM, 3f)
    rect(-23f, -35f, -15f, -27f, YELLOW)
    rect(-8f, -36f, 6f, 0f, "#9ED8B4", 3f)
    rect(-4f, -42f, 2f, -35f, "#FFFFFF")
    rect(9f, -21f, 29f, 0f, "#F2B6C6", 3f)
    rect(8f, -27f, 30f, -20f, "#FFFFFF")
    // Doboz szalaggal
    rect(-36f, -10f, 36f, 36f, "#C62D5B")
    rect(-39f, -13f, 39f, -3f, "#E04676")
    rect(-32f, -13f, -25f, 36f, YELLOW, 0f)
    oval(-42f, -23f, -28f, -12f, YELLOW)
    oval(-29f, -23f, -15f, -12f, YELLOW)
    rect(-20f, 3f, 32f, 29f, CREAM, 3f)
    text("Helia-D", 6f, 15f, 10.5f)
    text("AJÁNDÉKCSOMAG", 6f, 24f, 5.6f)
}

private fun Pen.dial(x: Float, y: Float, r: Float, case: String, face: String, hour: Float) {
    circle(x, y, r, case)
    circle(x, y, r * .82f, face)
    val ink = if (face == DARK) CREAM else DARK
    fun hand(turn: Float, len: Float, color: String, w: Float) {
        val a = turn * 2 * PI.toFloat()
        line(x, y, x + r * len * sin(a), y - r * len * cos(a), color, w)
    }
    for (i in 0 until 12) {
        val a = i * PI.toFloat() / 6
        line(x + r * .66f * sin(a), y - r * .66f * cos(a), x + r * .74f * sin(a), y - r * .74f * cos(a), ink, r * .05f)
    }
    hand((hour + sec / 60) / 12, .4f, ink, r * .1f)
    hand(sec / 60 + .15f, .6f, ink, r * .07f)
    hand(sec.toInt() / 60f, .64f, "#D32F3A", r * .035f)
}

private fun Pen.watches() {
    // Két karóra
    rect(-37f, -40f, -21f, 26f, "#8A4B2A", 3f)
    for (i in 0..3) circle(-29f, 12f + i * 3.5f, .8f, "#4A2614")
    dial(-29f, -8f, 14f, YELLOW, CREAM, 10f)
    rect(22f, -40f, 36f, 26f, "#1F6FEB", 3f)
    for (i in 0..3) circle(29f, 12f + i * 3.5f, .8f, "#123F8A")
    dial(29f, -8f, 13f, "#C9CEDA", DARK, 4f)
    // Csörgőóra
    circle(-9f, -30f, 6f, "#E04676"); circle(9f, -30f, 6f, "#E04676")
    line(0f, -29f, 0f, -34f, "#C9CEDA", 2f)
    line(-9f, 7f, -13f, 13f, "#C9CEDA", 3f); line(9f, 7f, 13f, 13f, "#C9CEDA", 3f)
    dial(0f, -9f, 18f, "#E04676", "#FFFFFF", 7f)
    rect(-26f, 20f, 26f, 36f, CREAM, 3f)
    text("Tiko Time", 0f, 31.5f, 9.5f)
}

private fun Pen.shopping() {
    // Szatyor, benne vásárolt holmi
    rect(-30f, -34f, -19f, 0f, "#9ED8B4", 2f)
    poly("#F2A81D", -15f, 0f, -12f, -30f, -2f, -28f, -3f, 0f)
    circle(2f, -14f, 7f, "#D32F3A")
    rect(-36f, -14f, 10f, 34f, "#1E8E4E", 2f)
    rect(-36f, -14f, 10f, -9f, "#28AC60", 2f)
    arc(-24f, -28f, -2f, 0f, 180f, 180f, CREAM, 2.4f)
    // Utalvány perforált széllel
    turned(-8f, 14f, 14f) {
        rect(-20f, 0f, 44f, 30f, YELLOW, 2f)
        for (i in 0..5) { circle(-20f, 3f + i * 4.8f, 1.5f, DARK); circle(44f, 3f + i * 4.8f, 1.5f, DARK) }
        rect(-15f, 4f, 39f, 26f, CREAM, 1f)
        text("Skála Metró", 12f, 14f, 8.6f)
        text("UTALVÁNY", 12f, 22.5f, 6.5f, "#D32F3A")
    }
}

private fun Pen.pot(l: Float, t: Float, r: Float, b: Float, color: String, light: String) {
    line(l - 4, t + 6, l, t + 6, DARK, 6f); line(r, t + 6, r + 4, t + 6, DARK, 6f)
    line(l - 4, t + 6, l, t + 6, "#C9CEDA", 3.4f); line(r, t + 6, r + 4, t + 6, "#C9CEDA", 3.4f)
    rect(l, t, r, b, color, 4f)
    rect(l + 3, t + 4, l + 6, b - 5, light, 1.5f)
}

private fun Pen.pots() {
    steam(-20f, -26f); steam(-10f, -28f)
    // Kis lábas a nagyon, fedővel
    pot(-32f, -14f, 2f, 8f, "#E8901A", "#F8C46C")
    oval(-34f, -20f, 4f, -9f, "#C9CEDA"); circle(-15f, -21.5f, 2.6f, "#D32F3A")
    pot(-36f, 8f, 8f, 36f, "#D32F3A", "#F07A82")
    // Serpenyő felakasztva
    line(30f, -44f, 30f, -20f, "#8A4B2A", 4.5f)
    circle(30f, -6f, 16f, "#4B5068"); circle(30f, -6f, 12.5f, "#2B2F45")
    circle(29f, -5f, 7f, "#FFFFFF"); circle(30f, -6f, 3.2f, YELLOW)
    rect(12f, 16f, 46f, 34f, CREAM, 3f)
    text("Keravill", 29f, 25f, 7.6f)
    text("EDÉNYEK", 29f, 31.5f, 4.8f)
}

private fun Pen.ball(x: Float, y: Float, r: Float, color: String, dark: String) {
    circle(x, y, r, color)
    for (i in 0..2) arc(x - r * .8f, y - r * .75f + i * r * .3f, x + r * .8f, y + r * .85f + i * r * .3f, 215f, 90f, dark, r * .07f)
    arc(x - r * .5f, y - r * .85f, x + r * .9f, y + r * .85f, 100f, 130f, dark, r * .07f)
}

private fun Pen.yarn() {
    // Háló a sarokban, fonálon ereszkedő aranypókkal
    for (i in 0..4) {
        val a = i * PI.toFloat() / 8
        line(-44f, -44f, -44f + 34 * cos(a), -44f + 34 * sin(a), "#8E8BC8", .7f)
    }
    for (r in listOf(10f, 18f, 26f, 33f)) arc(-44 - r, -44 - r, -44 + r, -44 + r, 0f, 90f, "#8E8BC8", .7f)
    val y = -20f + 3 * sin(sec * 1.5f)
    line(8f, -48f, 8f, y, CREAM, .7f)
    for (s in listOf(-1, 1)) for (i in 0..3) {
        val dy = -4f + i * 3
        line(8f, y + dy * .5f, 8f + s * 10, y + dy - 3, YELLOW, 1.2f)
        line(8f + s * 10, y + dy - 3, 8f + s * 13, y + dy + 4, YELLOW, 1.2f)
    }
    circle(8f, y + 2, 6.5f, YELLOW); circle(8f, y - 5, 4f, "#FFDD80")
    circle(6.5f, y - 5.5f, .9f, DARK); circle(9.5f, y - 5.5f, .9f, DARK)
    // Zokni
    rect(26f, -26f, 38f, 8f, "#1F6FEB", 2f); rect(14f, -2f, 38f, 9f, "#1F6FEB", 5f)
    rect(25f, -27f, 39f, -20f, CREAM, 2f); rect(26f, -15f, 38f, -12f, YELLOW, 0f); rect(26f, -9f, 38f, -6f, YELLOW, 0f)
    // Gombolyagok kötőtűvel
    line(-40f, -12f, -14f, 24f, "#C9CEDA", 1.6f); circle(-40f, -12f, 2f, "#D32F3A")
    line(-8f, -12f, -28f, 24f, "#C9CEDA", 1.6f); circle(-8f, -12f, 2f, "#D32F3A")
    ball(-24f, 12f, 14f, "#E04676", "#A32650")
    ball(1f, 14f, 11f, "#2FA85A", "#1B6E3A")
    rect(-36f, 20f, 36f, 38f, CREAM, 3f)
    text("Aranypók", 0f, 29f, 8.5f)
    text("AJÁNDÉKCSOMAG", 0f, 35.5f, 5f)
}

private fun Pen.hardware() {
    // Szerszámok a vödörben
    turned(-14f, -12f, 0f) {
        rect(-14f, -34f, -10f, 6f, "#B9793F")
        rect(-22f, -42f, -3f, -33f, "#8D93A8", 1.5f)
    }
    turned(10f, 6f, 0f) {
        rect(3.5f, -26f, 6.5f, 6f, "#C9CEDA", .5f)
        rect(1.5f, -44f, 8.5f, -26f, "#D32F3A", 2.5f)
    }
    // Zománcos vödör
    arc(-31f, -34f, 19f, 18f, 180f, 180f, "#C9CEDA", 1.6f)
    poly("#2F6FE0", -31f, -8f, 19f, -8f, 13f, 36f, -25f, 36f)
    rect(-33f, -11f, 21f, -6f, "#1B4796", 2f)
    for ((x, y) in listOf(-23f to 0f, -11f to 0f, 1f to 0f, 12f to 0f)) circle(x, y, 1.6f, CREAM)
    rect(-23f, 7f, 11f, 28f, CREAM, 3f)
    text("Vasedény", -6f, 17f, 6.8f)
    text("AJÁNDÉKCSOMAG", -6f, 23.5f, 3.8f)
    // Pöttyös bögre
    arc(34f, 12f, 47f, 28f, -90f, 180f, "#D32F3A", 3f)
    rect(20f, 8f, 41f, 36f, "#D32F3A", 3f)
    rect(19f, 6f, 42f, 10f, CREAM, 2f)
    for ((x, y) in listOf(26f to 16f, 35f to 16f, 30.5f to 22f, 26f to 28f, 35f to 28f)) circle(x, y, 1.8f, CREAM)
}

private fun Pen.travel() {
    // Nap és elhúzó repülő
    circle(-26f, -26f, 9f, YELLOW)
    for (i in 0 until 8) {
        val a = i * PI.toFloat() / 4 + sec * .3f
        line(-26 + 11.5f * cos(a), -26 + 11.5f * sin(a), -26 + 15 * cos(a), -26 + 15 * sin(a), YELLOW, 1.4f)
    }
    val dy = 1.5f * sin(sec * 2)
    line(-12f, -20f + dy, 4f, -24f + dy, "#8E8BC8", 1f)
    turned(-14f, 22f, -28f + dy) {
        poly("#9FB4E8", 18f, -28f + dy, 26f, -28f + dy, 16f, -13f + dy, 11f, -13f + dy)
        poly("#9FB4E8", 19f, -30f + dy, 25f, -30f + dy, 17f, -41f + dy, 13f, -41f + dy)
        poly("#D32F3A", 5f, -29f + dy, 11f, -29f + dy, 5f, -39f + dy, 1f, -39f + dy)
        rect(3f, -33f + dy, 42f, -25f + dy, CREAM, 4f)
        for (i in 0..4) circle(14f + i * 4.5f, -29.5f + dy, 1f, "#1F6FEB")
    }
    // Bőrönd matricákkal
    arc(-20f, -14f, 0f, 6f, 180f, 180f, "#5E3218", 3f)
    rect(-36f, -4f, 16f, 34f, "#A8642F", 4f)
    rect(-28f, -4f, -24f, 34f, "#5E3218", 0f); rect(4f, -4f, 8f, 34f, "#5E3218", 0f)
    circle(-14f, 6f, 5.5f, "#1E8E4E"); poly("#F2A81D", -8f, 9f, 0f, 9f, -4f, 1f)
    turned(6f, 14f, 24f) {
        rect(-16f, 13f, 45f, 36f, CREAM, 2f)
        rect(-16f, 13f, 45f, 17f, "#1F6FEB", 1f)
        text("IBUSZ", 14.5f, 26f, 9f)
        text("UTAZÁSI UTALVÁNY", 14.5f, 32.5f, 5f, "#D32F3A")
    }
}

private fun Pen.coffee() {
    // Kávéscsomag
    rect(-36f, -36f, 6f, 34f, "#C98A1B", 2f)
    rect(-36f, -36f, 6f, -27f, "#8A5A0C", 1f)
    line(-32f, -31.5f, 2f, -31.5f, "#C98A1B", 1f)
    rect(-31f, -18f, 1f, 8f, CREAM, 3f)
    text("Eduscho", -15f, -6f, 7.4f)
    text("KÁVÉ", -15f, 2.5f, 5.6f, "#8A4B2A")
    fun bean(x: Float, y: Float, deg: Float) = turned(deg, x, y) {
        oval(x - 5, y - 3.4f, x + 5, y + 3.4f, "#5E3218")
        line(x - 3.6f, y, x + 3.6f, y, "#2E170A", .9f)
    }
    bean(-24f, 18f, 25f); bean(-11f, 21f, -35f); bean(-20f, 27f, -10f)
    // Csésze
    steam(18f, -6f); steam(27f, -4f)
    arc(31f, 8f, 46f, 24f, -90f, 180f, CREAM, 3f)
    rect(6f, 4f, 38f, 18f, CREAM, 2f); oval(6f, 2f, 38f, 32f, CREAM)
    oval(6f, -1f, 38f, 9f, "#FFFFFF"); oval(9f, 1f, 35f, 8f, "#4A2614")
    oval(-1f, 29f, 45f, 38f, "#D8D3C0"); oval(6f, 30f, 38f, 35f, CREAM)
    bean(-34f, 36f, 15f); bean(-9f, 37f, -20f)
}

/** Egy nyeremény rajza; a díjátadón konfettivel és mozgással. */
class PrizeView(context: Context, private val prize: Prize, private val party: Boolean = true) : View(context) {
    private class Bit(val x: Float, val delay: Float, val speed: Float, val size: Float, val color: Int)

    private val bits = List(if (party) 90 else 0) {
        Bit(Random.nextFloat(), Random.nextFloat(), .6f + Random.nextFloat() * .7f, .5f + Random.nextFloat(),
            intArrayOf(GOLD, PLAYER_COLORS[0], PLAYER_COLORS[1], PLAYER_COLORS[2], Color.WHITE).random())
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val startedAt = SystemClock.uptimeMillis()

    /** Saját órával, mint a kerék: kikapcsolt rendszeranimációnál is hull a konfetti. */
    private val frame = object : Runnable {
        override fun run() {
            t = (SystemClock.uptimeMillis() - startedAt) / 4000f
            invalidate()
            postOnAnimation(this)
        }
    }

    init { if (party) contentDescription = prize.title }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (party) postOnAnimation(frame) }
    override fun onDetachedFromWindow() { removeCallbacks(frame); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val u = min(width, height) / 100f
        c.save()
        c.translate(width / 2f, height / 2f + 4 * u)
        prize.draw(Pen(c, u, t * 4))
        c.restore()
        for (b in bits) {
            val f = (t * b.speed + b.delay) % 1f
            c.save()
            c.translate(b.x * width, f * height * 1.1f - height * .05f)
            c.rotate((t * b.speed + b.delay) * 720)
            p.color = b.color
            c.drawRect(-b.size * u, -b.size * u * .6f, b.size * u, b.size * u * .6f, p)
            c.restore()
        }
    }
}
