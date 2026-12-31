package com.extrowerk.szerencsekerek

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Végigjátszik egy-egy játékot egérrel és billentyűzettel; a képek a build/kepek mappába kerülnek. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class UiTest {
    private val saved = Saved()
    private lateinit var ui: Ui

    private fun TestScope.open() { ui = Ui(this, saved, { testScheduler.currentTime }); draw() }
    private fun draw(name: String? = null, w: Int = 1280, h: Int = 720) {
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        b.createGraphics().let { ui.paint(it, w, h); it.dispose() }
        if (name != null) { File("build/kepek").mkdirs(); ImageIO.write(b, "png", File("build/kepek/$name.png")) }
    }
    private fun has(label: String): Boolean { draw(); return ui.hits.any { it.label == label } }
    private fun click(label: String) {
        draw()
        val h = ui.hits.firstOrNull { it.label == label } ?: error("Nincs gomb: $label, van: ${ui.hits.map { it.label }}")
        ui.press((h.l + h.r) / 2, (h.t + h.b) / 2); ui.release(); draw()
    }
    private fun write(s: String) = s.forEach { ui.typed(it) }
    private val snap get() = ui.table!!.snap!!
    private val game get() = ui.table!!.dealer.game!!
    private val text get() = game.puzzle.text.uppercase()

    @Test fun wholeGameWithMouse() = runTest {
        open(); write("Anna"); ui.key(KeyEvent.VK_TAB); write("Béla"); ui.key(KeyEvent.VK_TAB); write("Cilix"); ui.key(KeyEvent.VK_BACK_SPACE)
        draw("1-menu"); click("ÚJ JÁTÉK")
        assertEquals(listOf("Anna", "Béla", "Cili"), snap.seats.map { it.name })
        var shot = false
        while (game.phase != Phase.GAME_OVER) when {
            game.phase == Phase.ROUND_OVER -> { draw("4-korvege"); click("KÖVETKEZŐ KÖR") }
            game.phase == Phase.CONSONANT -> {
                click(CONSONANTS.first { it !in game.guessed && it in text }.toString())
                if (!shot) { draw("2-jatek"); shot = true }
            }
            game.player.round > 0 -> {
                click("MEGFEJTEM"); assertFalse(has("BEKÜLDÖM"))
                for (i in snap.text.indices) if (snap.text[i] == '_') click(text[i].toString())
                draw("3-megfejtes"); click("BEKÜLDÖM"); assertTrue(game.phase >= Phase.ROUND_OVER)
            }
            else -> { click("PÖRGET"); assertFalse(has("PÖRGET")); advanceTimeBy(1000); draw(); advanceTimeBy(4000); assertNull(snap.spin) }
        }
        assertEquals(Ui.Screen.GAME, ui.screen); advanceTimeBy(3100); assertEquals(Ui.Screen.PRIZE, ui.screen)
        draw("5-valasztas"); click(Prize.KERAVILL.title); assertEquals(Prize.KERAVILL, snap.prize)
        assertTrue(ui.animating); advanceTimeBy(2500); draw("6-dijatado")
        click("VISSZAVÁGÓ"); assertEquals(Ui.Screen.GAME, ui.screen); assertEquals(1, snap.round); assertNull(snap.prize)
    }

    @Test fun keyboard() = runTest {
        open(); ui.key(KeyEvent.VK_ENTER); ui.key(KeyEvent.VK_ENTER); ui.key(KeyEvent.VK_ENTER)
        assertEquals(listOf("Kék", "Piros"), snap.seats.map { it.name })
        while (game.phase != Phase.CONSONANT) { ui.key(KeyEvent.VK_SPACE); advanceTimeBy(5000) }
        val c = CONSONANTS.first { it in text }
        ui.typed('á'); assertEquals(Phase.CONSONANT, game.phase)
        ui.typed(c.lowercaseChar()); assertTrue(c in game.guessed)
        // Megfejtés: a kurzor átugorja a felfedett betűket, a nyíl visszalép, az Esc kilép.
        val hidden = snap.text.indices.filter { snap.text[it] == '_' }
        ui.key(KeyEvent.VK_ENTER); assertEquals(hidden[0], ui.cursor)
        ui.typed('ő'); assertEquals(hidden[1], ui.cursor); assertEquals('Ő', ui.typing!![hidden[0]])
        ui.key(KeyEvent.VK_LEFT); assertEquals(hidden[0], ui.cursor)
        ui.key(KeyEvent.VK_BACK_SPACE); assertEquals('_', ui.typing!![hidden[0]])
        ui.key(KeyEvent.VK_ENTER); assertNotNull(ui.typing) // hiányosan nem küldhető be
        ui.key(KeyEvent.VK_ESCAPE); assertNull(ui.typing); assertEquals(Ui.Screen.GAME, ui.screen)
        // Rossz megfejtés továbbadja a kört, a jó megnyeri.
        val who = game.current
        ui.key(KeyEvent.VK_ENTER); hidden.forEach { _ -> ui.typed('x') }; ui.key(KeyEvent.VK_ENTER)
        assertEquals(1 - who, game.current)
        ui.key(KeyEvent.VK_ENTER); hidden.forEach { ui.typed(text[it].lowercaseChar()) }; ui.key(KeyEvent.VK_ENTER)
        assertEquals(Phase.ROUND_OVER, game.phase)
        ui.key(KeyEvent.VK_ENTER); assertEquals(2, game.round)
    }

    @Test fun flickSpinsAndGameResumes() = runTest {
        open(); click("ÚJ JÁTÉK")
        fun drag(ms: Long) {
            ui.press(1045f + 150, 232f)
            for (i in 1..6) { advanceTimeBy(ms); ui.drag(1045f + 150 * Math.cos(i * .15).toFloat(), 232f + 150 * Math.sin(i * .15).toFloat()) }
            ui.release()
        }
        drag(500); assertNull(snap.spin)
        drag(16); assertNotNull(snap.spin); advanceTimeBy(5000)
        val before = game.save()
        ui.key(KeyEvent.VK_ESCAPE); assertEquals(Ui.Screen.HOME, ui.screen)
        // Újraindítás után folytatható.
        open(); click("FOLYTATÁS"); assertEquals(before, game.save())
    }

    @Test fun scalesToAnyWindow() = runTest {
        open(); click("ÚJ JÁTÉK"); draw("7-kicsi", 720, 440); draw("8-keskeny", 900, 900)
        val (x, y) = ui.toView(450, 450, 900, 900); assertEquals(VIEW_W / 2, x, .01f); assertEquals(VIEW_H / 2, y, .01f)
    }
}
