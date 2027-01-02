package com.extrowerk.szerencsekerek

import computer.iroh.Endpoint
import computer.iroh.EndpointTicket
import computer.iroh.presetMinimal
import computer.iroh.RelayMode
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Valódi iroh-végpontokkal, egy gépen, közvetítő nélkül. */
class NetTest {
    private val time = Timing(ping = 200, dead = 1500, connect = 3000, retry = 200, draw = 2500)
    private val bind: Bind = { Endpoint.bind(it.copy(preset = presetMinimal(), relayMode = RelayMode.disabled())) }
    private suspend fun until(what: String, ok: () -> Boolean) {
        withTimeoutOrNull(15000) { while (!ok()) delay(20) } ?: fail("Nem teljesült: $what")
    }
    private fun run(block: suspend CoroutineScope.(CoroutineScope) -> Unit) = runBlocking {
        val s = CoroutineScope(coroutineContext + SupervisorJob())
        try { block(s) } finally { s.cancel() }
    }
    private fun host(s: CoroutineScope, saved: JSONObject? = null, store: (JSONObject?) -> Unit = {}) =
        Host(s, "Dóra", saved, store, time, bind, 200).also { it.start() }
    private fun guest(s: CoroutineScope, t: String, n: String, saved: JSONObject? = null, store: (JSONObject?) -> Unit = {}) =
        Guest(s, n, t, saved, store, time, bind).also { it.start() }

    @Test fun playsWholeGameOverIroh() = run { s ->
        val h = host(s); until("jegy") { h.ticket != null }
        assertEquals(h.ticket, Guest.parse(" ${h.ticket!!.uppercase()}\n")); assertNull(Guest.parse("valami"))
        val a = guest(s, h.ticket!!, "Gergő"); until("első") { h.names.size == 2 }
        val b = guest(s, h.ticket!!, "Gergő"); until("második") { listOf(h, a, b).all { it.names.size == 3 } }
        assertEquals(listOf("Dóra", "Gergő", "Gergő 2"), b.names)
        val c = guest(s, h.ticket!!, "Késő"); until("megtelt") { c.ended != null }
        assertTrue(c.ended!!.contains("Megtelt"))
        val heard = List(3) { mutableListOf<Sound>() }
        listOf(h, a, b).forEachIndexed { i, t ->
            var old = t.snap
            t.onChange = { soundFor(old, t.snap)?.let { heard[i] += it }; old = t.snap }
        }
        h.deal(); until("indul") { a.snap != null && b.snap != null }
        println("LINK ${a.link}")
        assertFalse(a.snap!!.text.any { it.isLetter() })
        val tables = listOf(h, a, b)
        // Nem a soron lévő lépése nem számít.
        a.spin(); delay(200); assertNull(h.snap!!.spin)
        // Gépelés közben mindenki élőben látja a tippet, de csak a soron lévőét.
        val n = h.snap!!.text.length
        a.draft("Z".repeat(n)); h.draft("A" + "_".repeat(n - 1))
        until("tipp látszik") { a.snap!!.draft == "A" + "_".repeat(n - 1) && b.snap!!.draft == a.snap!!.draft }
        h.draft(null); until("tipp eltűnt") { a.snap!!.draft == null }
        var guard = 0
        while (h.game!!.phase != Phase.GAME_OVER) {
            assertTrue(guard++ < 200)
            val g = h.game!!; val rev = h.snap!!.rev
            until("szinkron") { tables.all { it.snap!!.rev == rev } }
            val t = tables[g.current]
            when {
                g.phase == Phase.ROUND_OVER -> b.next()
                g.phase == Phase.CONSONANT -> t.pick(CONSONANTS.first { it !in g.guessed && it in g.puzzle.text.uppercase() })
                g.player.round > 0 -> t.solve(g.puzzle.text)
                else -> { t.spin(); until("pörög") { a.snap!!.spin != null }; assertEquals(h.snap!!.spin!!.end, a.snap!!.spin!!.end) }
            }
            until("lépés") { h.snap!!.rev > rev && h.snap!!.spin == null }
        }
        until("vége") { b.snap!!.phase == Phase.GAME_OVER }
        assertEquals(h.snap!!.seats.map { it.total }, b.snap!!.seats.map { it.total })
        val w = h.snap!!.winner
        b.again(); delay(300); assertEquals(Phase.GAME_OVER, h.game!!.phase) // nyereményválasztás előtt nem lehet
        tables[(w + 1) % 3].choosePrize(Prize.TIKO); delay(300); assertNull(h.snap!!.prize)
        tables[w].choosePrize(Prize.EDUSCHO); until("nyeremény mindenkinél") { tables.all { it.snap!!.prize == Prize.EDUSCHO } }
        // Minden telefonon ugyanazok a hangok szóltak, a végén a győzelemé.
        assertEquals(Sound.NEW, heard[0].first()); assertEquals(3, heard[0].count { it == Sound.NEW })
        assertEquals(Sound.WIN, heard[0].last()); assertEquals(heard[0], heard[1]); assertEquals(heard[0], heard[2])
        a.again(); b.again(); until("visszavágó") { b.snap!!.phase == Phase.TURN }
        h.leave(); until("vége mindenkinek") { a.ended != null && b.ended != null }
    }

    @Test fun guestReconnectsAfterHostRestart() = run { s ->
        var saved: JSONObject? = null
        val s1 = CoroutineScope(coroutineContext + SupervisorJob())
        val h1 = host(s1, null) { saved = it }; until("jegy") { h1.ticket != null }
        val g = guest(s, h1.ticket!!, "Gergő"); until("belépett") { h1.names.size == 2 }
        h1.deal(); until("indul") { g.snap != null }
        h1.game!!.let { it.spun(500); }; val text = h1.game!!.puzzle.text
        // A házigazda appja meghal, majd a mentésből újraindul.
        s1.cancel(); s1.coroutineContext[Job]!!.join()
        until("vendég észleli") { g.status != null }; assertFalse(g.myTurn)
        val h2 = host(s, JSONObject(saved.toString()))
        until("visszajött") { g.status == null && h2.online == listOf(true, true) }
        assertEquals(text, h2.game!!.puzzle.text); assertEquals("Gergő", h2.names[1])
    }

    @Test fun guestKeepsSeatAfterItsOwnRestart() = run { s ->
        val h = host(s); until("jegy") { h.ticket != null }
        var saved: JSONObject? = null
        val s1 = CoroutineScope(coroutineContext + SupervisorJob())
        guest(s1, h.ticket!!, "Gergő") { saved = it }; until("belépett") { h.names.size == 2 }
        h.deal(); s1.cancel()
        until("házigazda észleli") { !h.online[1] }
        // Kihagyni csak a soron lévő, kiesett játékost lehet.
        h.skip(); assertEquals(0, h.snap!!.current)
        h.game!!.skip(); h.skip(); assertEquals(0, h.snap!!.current)
        val x = guest(s, h.ticket!!, "Idegen"); until("idegen nem léphet be") { x.ended != null }
        val g = guest(s, h.ticket!!, "Gergő", saved); until("visszaült") { g.snap != null && h.online[1] }
        assertEquals(1, g.me); assertEquals(2, h.names.size)
        // Újraindított végpont (háttérből visszatérés) is visszatalál.
        g.start(); until("ismét bent") { !h.online[1] || g.status != null }
        until("ismét kapcsolódott") { h.online[1] && g.status == null }
    }

    @Test fun prizeIsDrawnWhenWinnerIsGone() = run { s ->
        val h = host(s); until("jegy") { h.ticket != null }
        var saved: JSONObject? = null; val s1 = CoroutineScope(coroutineContext + SupervisorJob())
        val g = guest(s1, h.ticket!!, "Gergő") { saved = it }; until("belépett") { h.names.size == 2 }
        val b = guest(s, h.ticket!!, "Béla"); until("harmadik") { b.names.size == 3 }
        h.deal()
        // A vendég nyer: minden körét pénzzel fejti meg.
        while (h.game!!.phase != Phase.GAME_OVER) {
            val x = h.game!!; val rev = h.snap!!.rev
            until("szinkron") { g.snap?.rev == rev }
            when {
                x.phase == Phase.ROUND_OVER -> h.next()
                x.current == 0 -> h.solve("rossz")
                x.current == 2 -> { until("Béla") { b.snap?.rev == rev }; b.solve("rossz") }
                x.phase == Phase.CONSONANT -> g.pick(CONSONANTS.first { it !in x.guessed && it in x.puzzle.text.uppercase() })
                x.player.round > 0 -> g.solve(x.puzzle.text)
                else -> g.spin()
            }
            until("lépés") { h.snap!!.rev > rev && h.snap!!.spin == null }
        }
        until("vége") { g.canChoosePrize }; assertFalse(h.canChoosePrize)
        // Rövid kiesés után még ő választhat.
        val before = JSONObject(saved.toString())
        s1.cancel(); until("kiesett") { !h.online[1] }; assertNull(h.snap!!.prize)
        val g2 = guest(s, h.ticket!!, "Gergő", before); until("visszajött") { g2.canChoosePrize && h.online[1] }
        delay(3000); assertNull(h.snap!!.prize)
        // Ha végleg eltűnik, a gép sorsol, és mindenki látja.
        g2.leave(); until("sorsolt") { b.snap!!.prize != null }
        assertTrue(b.snap!!.drawn); assertEquals(h.snap!!.prize, b.snap!!.prize)
        assertTrue(Game.load(h.game!!.save())!!.drawn)
    }
}
