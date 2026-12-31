package com.extrowerk.szerencsekerek

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import kotlin.math.sin

private val FONT: Font by lazy {
    val names = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames
    Font(if ("Segoe UI" in names) "Segoe UI" else Font.SANS_SERIF, Font.BOLD, 1)
}
private val colors = HashMap<String, Color>()
fun color(hex: String): Color = colors.getOrPut(hex) { Color.decode(hex) }

/** Rajzoló a megadott vászon egységeiben; [sec] a mozgó részek ideje. */
class Pen(val g: Graphics2D, val sec: Float) {
    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    }

    private fun stroke(color: String, w: Float) {
        g.color = color(color)
        g.stroke = BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    }

    fun rect(l: Float, t: Float, r: Float, b: Float, color: String, round: Float = 1.5f) {
        g.color = color(color); g.fill(RoundRectangle2D.Float(l, t, r - l, b - t, round * 2, round * 2))
    }
    fun frame(l: Float, t: Float, r: Float, b: Float, color: String, w: Float, round: Float) {
        stroke(color, w); g.draw(RoundRectangle2D.Float(l, t, r - l, b - t, round * 2, round * 2))
    }
    fun oval(l: Float, t: Float, r: Float, b: Float, color: String) {
        g.color = color(color); g.fill(Ellipse2D.Float(l, t, r - l, b - t))
    }
    fun circle(x: Float, y: Float, r: Float, color: String) = oval(x - r, y - r, x + r, y + r, color)
    fun ring(x: Float, y: Float, r: Float, color: String, w: Float) {
        stroke(color, w); g.draw(Ellipse2D.Float(x - r, y - r, r * 2, r * 2))
    }
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: String, w: Float) {
        stroke(color, w); g.draw(Line2D.Float(x1, y1, x2, y2))
    }
    // A szögek az óramutató járása szerint nőnek, a Java2D-ben fordítva.
    fun arc(l: Float, t: Float, r: Float, b: Float, from: Float, sweep: Float, color: String, w: Float) {
        stroke(color, w); g.draw(Arc2D.Float(l, t, r - l, b - t, -from, -sweep, Arc2D.OPEN))
    }
    fun slice(x: Float, y: Float, r: Float, from: Float, sweep: Float, color: String) {
        g.color = color(color); g.fill(Arc2D.Float(x - r, y - r, r * 2, r * 2, -from, -sweep, Arc2D.PIE))
    }
    fun poly(color: String, vararg xy: Float) {
        val path = Path2D.Float()
        for (i in xy.indices step 2) if (i == 0) path.moveTo(xy[0], xy[1]) else path.lineTo(xy[i], xy[i + 1])
        path.closePath()
        g.color = color(color); g.fill(path)
    }
    /** [align]: -1 balra, 0 középre, 1 jobbra zárt; [max] szélesség felett kisebb betűvel ír. */
    fun text(s: String, x: Float, y: Float, size: Float, color: String = "#141233", align: Int = 0, max: Float = 0f) {
        g.color = color(color)
        g.font = FONT.deriveFont(size)
        var w = g.font.getStringBounds(s, g.fontRenderContext).width.toFloat()
        if (max > 0 && w > max) { g.font = FONT.deriveFont(size * max / w); w = max }
        g.drawString(s, x - w * (align + 1) / 2, y)
    }
    fun turned(deg: Float, x: Float, y: Float, block: Pen.() -> Unit) = kept {
        g.rotate(Math.toRadians(deg.toDouble()), x.toDouble(), y.toDouble()); block()
    }
    fun moved(x: Float, y: Float, scale: Float = 1f, block: Pen.() -> Unit) = kept {
        g.translate(x.toDouble(), y.toDouble()); g.scale(scale.toDouble(), scale.toDouble()); block()
    }
    private inline fun kept(block: () -> Unit) {
        val old: AffineTransform = g.transform
        block()
        g.transform = old
    }
    /** Hullámzó gőz. */
    fun steam(x: Float, y: Float) {
        stroke("#B8C4E8", 1.6f)
        val path = Path2D.Float()
        for (i in 0..12) {
            val px = x + 2.2f * sin(i * .8f - sec * 3)
            val py = y - i * 1.2f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        g.draw(path)
    }
}
