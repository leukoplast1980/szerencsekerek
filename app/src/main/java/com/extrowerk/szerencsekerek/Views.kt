package com.extrowerk.szerencsekerek

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

val BG = Color.parseColor("#141233")
/** Megfejtés beírásakor ilyen a háttér. */
val SOLVE_BG = Color.parseColor("#176B3C")
val GOLD = Color.parseColor("#FFC93C")
val PLAYER_COLORS = intArrayOf(
    Color.parseColor("#1F6FEB"), Color.parseColor("#D32F3A"), Color.parseColor("#1E8E4E"),
)

private fun paint(color: Int = Color.WHITE) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
private fun textPaint(color: Int, face: Typeface = Typeface.DEFAULT_BOLD) =
    paint(color).apply { textAlign = Paint.Align.CENTER; typeface = face }

private fun Paint.centerY(y: Float) = y - (ascent() + descent()) / 2

/** A betűtábla. */
class BoardView(context: Context) : View(context) {
    var snap: Snap? = null
        set(s) { field = s; refresh() }
    private val empty = paint(Color.parseColor("#2A2766"))
    private val tile = paint(Color.parseColor("#F4F1E6"))
    private val fresh = paint(GOLD)
    private val guess = paint(Color.parseColor("#8FE3A6"))
    private val emptyGreen = paint(Color.parseColor("#0E4A2A"))
    private val letter = textPaint(Color.parseColor("#141233"))

    /** Beírt, még be nem küldött betűk (_ ahol nincs), és a kurzor helye. */
    private var draft: String? = null
    private var cursor: Int? = null
    var onCell: (Int) -> Unit = {}

    fun show(snap: Snap, draft: String?, cursor: Int?) {
        this.draft = draft
        this.cursor = cursor
        this.snap = snap
    }

    private fun charAt(s: Snap, i: Int) = if (s.text[i] == '_') draft?.getOrNull(i) ?: '_' else s.text[i]

    fun refresh() {
        val s = snap ?: return
        contentDescription = s.category + ": " + s.text.indices.joinToString(" ") { charAt(s, it).toString() }
        invalidate()
    }

    /** A szöveg betűjének indexe a tábla adott mezőjén, vagy null. */
    private fun indexAt(s: Snap, row: Int, col: Int): Int? {
        val lines = wrapAt(s.text)
        val (start, line) = lines.getOrNull(row - (BOARD_ROWS - lines.size) / 2) ?: return null
        val i = col - (BOARD_COLS - line.length) / 2
        return if (i in line.indices && line[i] != ' ') start + i else null
    }

    @SuppressLint("ClickableViewAccessibility") // a kurzor bökés nélkül is végigjár minden mezőt
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = snap ?: return false
        if (cursor == null && draft == null) return false
        if (e.actionMasked == MotionEvent.ACTION_UP)
            indexAt(s, (e.y * BOARD_ROWS / height).toInt(), (e.x * BOARD_COLS / width).toInt())?.let(onCell)
        return true
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width / BOARD_COLS * 1.25f * BOARD_ROWS).toInt())
    }

    override fun onDraw(c: Canvas) {
        val s = snap ?: return
        val cw = width / BOARD_COLS.toFloat()
        val ch = height / BOARD_ROWS.toFloat()
        val gap = cw * .05f
        letter.textSize = ch * .68f
        val background = if (draft != null) emptyGreen else empty
        for (row in 0 until BOARD_ROWS) for (col in 0 until BOARD_COLS) {
            val i = indexAt(s, row, col)
            val char = i?.let { charAt(s, it) } ?: ' '
            val up = char.uppercaseChar()
            val typed = i != null && s.text[i] == '_' && char != '_'
            val p = when {
                i == null -> background
                i == cursor -> fresh
                typed -> guess
                draft == null && up == s.last -> fresh
                else -> tile
            }
            val x = col * cw
            val y = row * ch
            c.drawRoundRect(x + gap, y + gap, x + cw - gap, y + ch - gap, gap * 2, gap * 2, p)
            if (i != null && char != '_') c.drawText(up.toString(), x + cw / 2, letter.centerY(y + ch / 2), letter)
        }
    }
}

/** A kerék: ujjal meglökhető; hogy hol áll meg, azt a játékvezető dönti el. */
class WheelView(context: Context) : View(context) {
    var enabledToSpin = false
    var onFlick: (Float) -> Unit = {}
    private var angle = 0f
    private var running: Spin? = null
    private var from = 0f
    private var startedAt = 0L

    private val colors = listOf("#D32F3A", "#1F6FEB", "#E8901A", "#1E8E4E", "#7A3FC4", "#0E8C9B")
        .map { Color.parseColor(it) }
    private val fill = paint()
    private val line = paint(Color.parseColor("#F4F1E6")).apply { style = Paint.Style.STROKE }
    private val label = textPaint(Color.WHITE).apply { textAlign = Paint.Align.RIGHT }
    private var tick = 0

    private val r get() = min(width, height) * .47f

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = r
        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        line.strokeWidth = r * .012f
        c.save()
        c.rotate(angle, cx, cy)
        for ((i, v) in WHEEL.withIndex()) {
            // A 0. mező közepe felül van.
            val start = -90f - STEP / 2 + i * STEP
            fill.color = when (v) {
                BANKRUPT -> Color.BLACK
                SKIP -> Color.parseColor("#F4F1E6")
                else -> colors[i % colors.size]
            }
            c.drawArc(box, start, STEP, true, fill)
            c.drawArc(box, start, STEP, true, line)
            label.color = if (v == SKIP) Color.BLACK else Color.WHITE
            label.textSize = if (v == SKIP) r * .083f else r * (if (v < 0) .11f else .145f)
            c.save()
            c.rotate(-90f + i * STEP, cx, cy)
            c.drawText(
                when (v) { BANKRUPT -> "CSŐD"; SKIP -> "KIMARADSZ"; else -> v.toString() },
                cx + r * .91f, label.centerY(cy), label,
            )
            c.restore()
        }
        line.strokeWidth = r * .03f
        c.drawCircle(cx, cy, r, line)
        c.restore()
        // Mutató
        val s = r * .09f
        fill.color = GOLD
        c.drawPath(Path().apply {
            moveTo(cx - s, cy - r * 1.06f); lineTo(cx + s, cy - r * 1.06f); lineTo(cx, cy - r * .93f); close()
        }, fill)
    }

    fun show(snap: Snap) {
        val spin = snap.spin
        if (spin == null) {
            removeCallbacks(frame)
            running = null
            angle = snap.angle
            invalidate()
        } else if (spin.id != running?.id) {
            running = spin
            from = angle
            startedAt = SystemClock.uptimeMillis()
            tick = wheelIndex(angle)
            removeCallbacks(frame)
            postOnAnimation(frame)
        }
    }

    /** Saját órával forog: a rendszer animációs sebessége nem választhatja el a játék menetétől. */
    private val frame = object : Runnable {
        override fun run() {
            val spin = running ?: return
            val left = 1 - ((SystemClock.uptimeMillis() - startedAt).toFloat() / spin.ms).coerceIn(0f, 1f)
            angle = from + (spin.end - from) * (1 - left * left)
            val i = wheelIndex(angle)
            if (i != tick) { tick = i; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
            invalidate()
            if (left > 0) postOnAnimation(this)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frame)
        super.onDetachedFromWindow()
    }

    private var lastAngle = 0f
    private var lastTime = 0L
    private var speed = 0f

    private fun touchAngle(e: MotionEvent) =
        Math.toDegrees(atan2(e.y - height / 2.0, e.x - width / 2.0)).toFloat()

    @SuppressLint("ClickableViewAccessibility") // a PÖRGET gomb a hozzáférhető megfelelője
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!enabledToSpin) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hypot(e.x - width / 2f, e.y - height / 2f) > r * 1.1f) return false
                lastAngle = touchAngle(e); lastTime = e.eventTime; speed = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                val a = touchAngle(e)
                val d = Math.IEEEremainder((a - lastAngle).toDouble(), 360.0).toFloat()
                val dt = (e.eventTime - lastTime).coerceAtLeast(1)
                speed = speed * .5f + d * 1000f / dt * .5f
                angle += d; lastAngle = a; lastTime = e.eventTime
                invalidate()
            }
            MotionEvent.ACTION_UP ->
                if (e.eventTime - lastTime < 100 && abs(speed) > 120f) onFlick(speed)
        }
        return true
    }
}

/** A kerék közepe: MEGFEJTEM gomb mikrofonnal. */
class HubButton(context: Context) : View(context) {
    private val p = paint()
    private val stroke = paint(BG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = textPaint(BG)

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Megfejtem, bediktálom"
    }

    override fun getAccessibilityClassName() = "android.widget.Button"
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }

    override fun onDraw(c: Canvas) {
        val r = width / 2f
        p.color = BG
        c.drawCircle(r, r, r, p)
        p.color = if (!isEnabled) Color.parseColor("#8A88A8") else if (isPressed) Color.WHITE else GOLD
        c.drawCircle(r, r, r * .93f, p)
        // Mikrofon
        p.color = BG
        c.drawRoundRect(r - r * .15f, r * .28f, r + r * .15f, r * .86f, r * .15f, r * .15f, p)
        stroke.strokeWidth = r * .07f
        c.drawArc(r - r * .27f, r * .45f, r + r * .27f, r * 1.0f, 0f, 180f, false, stroke)
        c.drawLine(r, r * 1.0f, r, r * 1.12f, stroke)
        text.textSize = r * .265f
        c.drawText("MEGFEJTEM", r, r * 1.42f, text)
    }
}
