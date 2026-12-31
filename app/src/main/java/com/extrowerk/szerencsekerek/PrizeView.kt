package com.extrowerk.szerencsekerek

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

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
    fun text(s: String, x: Float, y: Float, size: Float, color: String = "#141233") {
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
