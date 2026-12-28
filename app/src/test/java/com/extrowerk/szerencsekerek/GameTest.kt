package com.extrowerk.szerencsekerek

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GameTest {
    private fun game(n: Int = 3) = Game(listOf("A", "B", "C").take(n), Random(1))
    private fun Game.has(c: Char) = puzzle.text.uppercase().contains(c)
    private fun Game.good() = CONSONANTS.first { has(it) && it !in guessed }
    private fun Game.bad() = CONSONANTS.first { !has(it) && it !in guessed }

    @Test fun puzzlesFitAndAreUnique() {
        assertEquals(PUZZLES.size, PUZZLES.map { it.text }.toSet().size)
        for (p in PUZZLES) {
            val w = wrap(p.text)
            assertTrue(p.text, w.size <= BOARD_ROWS && w.all { it.length <= BOARD_COLS })
            assertTrue(p.text, p.text.uppercase().all { it in CONSONANTS || it in VOWELS || it in " ,-" })
        }
        println("PUZZLES ${PUZZLES.size}")
    }

    @Test fun wheelHasOneBankrupt() {
        assertEquals(24, WHEEL.size); assertEquals(1, WHEEL.count { it == BANKRUPT }); assertEquals(2, WHEEL.count { it == SKIP })
    }

    @Test fun consonantPaysPerOccurrence() {
        val g = game(); g.spun(500)
        val c = g.good(); g.pick(c)
        assertEquals(500 * g.puzzle.text.uppercase().count { it == c }, g.players[0].round)
        assertEquals(0, g.current)
    }

    @Test fun missBankruptAndSkipPassTurn() {
        val g = game()
        g.spun(500); g.pick(g.good()); g.spun(BANKRUPT)
        assertEquals(0, g.players[0].round); assertEquals(1, g.current)
        g.spun(SKIP); assertEquals(2, g.current)
        g.spun(300); g.pick(g.bad()); assertEquals(0, g.current)
    }

    @Test fun vowelCostsAndNeedsMoney() {
        val g = game()
        assertFalse(g.canPick('A'))
        g.spun(1000); assertFalse(g.canPick('A')); assertFalse(g.canSolve())
        g.pick(g.good()); val before = g.player.round
        g.pick(VOWELS.first { g.has(it) })
        assertEquals(before - VOWEL_PRICE, g.players[0].round)
    }

    @Test fun solveIsLenientAndBanksOnlyWinner() {
        val g = game()
        g.spun(500); g.pick(g.good()); g.spun(SKIP)
        g.spun(700); g.pick(g.good())
        val won = g.player.round
        assertTrue(g.solve(Game.normalize(g.puzzle.text)))
        assertEquals(listOf(0, won, 0), g.players.map { it.total })
        assertEquals(Game.normalize("Hét törpe"), Game.normalize("7 TORPE!"))
        g.nextRound(); assertEquals(2, g.round); assertEquals(1, g.current)
        assertFalse(g.solve("nem ez")); assertEquals(2, g.current)
    }

    @Test fun tieGivesExtraRoundForLeadersOnly() {
        val g = game()
        repeat(3) { r ->
            if (r < 2) { g.spun(100); while (g.phase == Phase.CONSONANT) g.pick(CONSONANTS.first { c -> g.puzzle.text.uppercase().count { it == c } == 1 }) }
            g.solve(g.puzzle.text)
            if (g.phase == Phase.ROUND_OVER) g.nextRound()
        }
        assertEquals(listOf(100, 100, 0), g.players.map { it.total })
        assertTrue(g.extraRound); assertEquals(listOf(0, 1), g.active)
        g.solve("rossz"); g.solve("rossz")
        assertTrue(g.current in g.active)
    }

    @Test fun saveLoadRoundTrip() {
        val g = game(); g.spun(500); g.pick(g.good()); g.spun(300)
        assertEquals(g.save(), Game.load(g.save())!!.save())
        assertNull(Game.load("{}"))
    }

    @Test fun randomGamesAlwaysFinish() {
        repeat(500) { seed ->
            val r = Random(seed); val g = Game(listOf("A", "B", "C").take(2 + seed % 2), r)
            var steps = 0
            while (g.phase != Phase.GAME_OVER) {
                assertTrue(++steps < 5000)
                val v = VOWELS.filter { g.canPick(it) }
                when {
                    g.phase == Phase.ROUND_OVER -> g.nextRound()
                    g.phase == Phase.CONSONANT -> g.pick(CONSONANTS.filter { g.canPick(it) }.random(r))
                    r.nextInt(10) == 0 -> g.solve(if (r.nextBoolean()) g.puzzle.text else "x")
                    v.isNotEmpty() && r.nextInt(3) == 0 -> g.pick(v.random(r))
                    g.canSpin() -> g.spun(WHEEL.random(r))
                    else -> g.solve("x".takeIf { r.nextBoolean() } ?: g.puzzle.text)
                }
                assertTrue(g.players.all { it.round >= 0 })
            }
        }
    }
}
