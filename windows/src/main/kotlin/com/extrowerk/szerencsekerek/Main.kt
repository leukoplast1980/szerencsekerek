package com.extrowerk.szerencsekerek

import kotlinx.coroutines.MainScope
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.Timer

private val file = File(System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/.config"), "Szerencsekerek/mentes.json")

private fun load(): Saved = runCatching {
    val o = JSONObject(file.readText())
    val n = o.getJSONArray("nevek")
    Saved(List(3) { n.optString(it) }, o.optString("jatek").ifEmpty { null })
}.getOrElse { Saved() }

private fun store(s: Saved) {
    // Ha nem írható a mappa, a játék attól még menjen.
    runCatching {
        file.parentFile.mkdirs()
        file.writeText(JSONObject().put("nevek", JSONArray(s.names)).put("jatek", s.game ?: "").toString())
    }
}

fun main() = SwingUtilities.invokeLater {
    val saved = load()
    val sounds = Sounds()
    lateinit var ui: Ui
    val panel = object : JPanel() {
        override fun paintComponent(g: Graphics) = ui.paint(g as Graphics2D, width, height)
    }
    ui = Ui(MainScope(), saved, { System.nanoTime() / 1_000_000 }, { store(saved) }, { panel.repaint() }, sounds::play)
    panel.preferredSize = Dimension(1280, 720)
    panel.isFocusable = true
    panel.focusTraversalKeysEnabled = false

    val frame = JFrame("Szerencsekerék")
    var full = false
    fun toggleFull() {
        full = !full
        frame.dispose()
        frame.isUndecorated = full
        frame.extendedState = if (full) JFrame.MAXIMIZED_BOTH else JFrame.NORMAL
        frame.isVisible = true
        panel.requestFocusInWindow()
    }

    val mouse = object : MouseAdapter() {
        private fun at(e: MouseEvent) = ui.toView(e.x, e.y, panel.width, panel.height)
        override fun mousePressed(e: MouseEvent) { if (SwingUtilities.isLeftMouseButton(e)) at(e).let { (x, y) -> ui.press(x, y) } }
        override fun mouseReleased(e: MouseEvent) = ui.release()
        override fun mouseDragged(e: MouseEvent) { at(e).let { (x, y) -> ui.drag(x, y) } }
        override fun mouseMoved(e: MouseEvent) {
            val (x, y) = at(e)
            ui.move(x, y)
            panel.cursor = Cursor.getPredefinedCursor(if (ui.clickable(x, y)) Cursor.HAND_CURSOR else Cursor.DEFAULT_CURSOR)
        }
    }
    panel.addMouseListener(mouse)
    panel.addMouseMotionListener(mouse)
    panel.addKeyListener(object : KeyAdapter() {
        // A nyomva tartott Enter ne ugorjon át rögtön a következő körre.
        private val down = mutableSetOf<Int>()
        override fun keyPressed(e: KeyEvent) {
            val again = !down.add(e.keyCode)
            if (again && e.keyCode != KeyEvent.VK_BACK_SPACE) return
            if (e.keyCode == KeyEvent.VK_F11) toggleFull() else ui.key(e.keyCode)
        }
        override fun keyReleased(e: KeyEvent) { down -= e.keyCode }
        override fun keyTyped(e: KeyEvent) { if (!e.isControlDown || e.isAltDown) ui.typed(e.keyChar) }
    })
    Timer(16) { if (ui.animating) panel.repaint() }.start()

    Ui::class.java.getResource("/ikon.png")?.let { frame.iconImage = ImageIO.read(it) }
    frame.defaultCloseOperation = JFrame.EXIT_ON_CLOSE
    frame.contentPane = panel
    frame.pack()
    frame.minimumSize = Dimension(720, 440)
    frame.setLocationRelativeTo(null)
    frame.isVisible = true
    panel.requestFocusInWindow()
}
