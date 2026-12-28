package com.extrowerk.szerencsekerek

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random

const val CONSONANTS = "BCDFGHJKLMNPQRSTVWXYZ"
const val VOWELS = "AÁEÉIÍOÓÖŐUÚÜŰ"
const val ALPHABET = "AÁBCDEÉFGHIÍJKLMNOÓÖŐPQRSTUÚÜŰVWXYZ"
const val VOWEL_PRICE = 250
const val ROUNDS = 3
const val BANKRUPT = -1
const val SKIP = -2

/** A kerék mezői sorban; a negatív számok a különleges mezők. */
val WHEEL = intArrayOf(
    500, 200, 800, 300, BANKRUPT, 400, 600, 100, 1000, 250, SKIP, 700,
    300, 900, 200, 500, 450, 350, 600, 150, 1500, 400, SKIP, 750,
)

private val HU = Locale("hu", "HU")

fun ft(n: Int) = String.format(HU, "%,d Ft", n).replace(' ', '\u00a0')

class Player(val name: String, var round: Int = 0, var total: Int = 0)

enum class Phase { TURN, CONSONANT, ROUND_OVER, GAME_OVER }

/** A teljes játékszabály, felület nélkül. */
class Game(names: List<String>, private val rnd: Random = Random.Default) {
    /** A győztes választja a játék végén. */
    var prize: Prize? = null; private set
    /** Igaz, ha a győztes kiesett, és a gép sorsolt helyette. */
    var drawn = false; private set
    var players = names.map { Player(it) }; private set
    var phase = Phase.TURN; private set
    var round = 0; private set
    var current = 0; private set
    var spinValue = 0; private set
    var message = ""; private set
    var lastLetter: Char? = null; private set
    val guessed = linkedSetOf<Char>()
    private val used = mutableListOf<Int>()
    /** Ráadáskörben csak a holtversenyben állók játszanak. */
    var active = players.indices.toList(); private set

    val puzzle get() = PUZZLES[used.last()]
    val player get() = players[current]
    val extraRound get() = round > ROUNDS
    val winner get() = players.indices.maxBy { players[it].total }

    init { startRound() }

    private fun startRound() {
        round++
        used += PUZZLES.indices.filter { it !in used }.ifEmpty { PUZZLES.indices.toList() }.random(rnd)
        guessed.clear()
        lastLetter = null
        players.forEach { it.round = 0 }
        current = active[(round - 1) % active.size]
        phase = Phase.TURN
        message = "${player.name} kezd. Pörgess!"
    }

    private fun leaders(): List<Int> {
        val max = players.maxOf { it.total }
        return players.indices.filter { players[it].total == max }
    }

    fun nextRound() {
        if (phase == Phase.ROUND_OVER) startRound()
    }

    fun remaining() = (CONSONANTS + VOWELS).filter { canPick(it) }
    private fun count(c: Char) = puzzle.text.uppercase(HU).count { it == c }
    fun visible(c: Char) = !c.isLetter() || phase >= Phase.ROUND_OVER || c.uppercaseChar() in guessed
    private fun solved() = puzzle.text.uppercase(HU).all { !it.isLetter() || it in guessed }
    private fun consonantsLeft() = puzzle.text.uppercase(HU).any { it in CONSONANTS && it !in guessed }

    fun canSpin() = phase == Phase.TURN && consonantsLeft()
    fun canSolve() = phase == Phase.TURN
    fun canPick(c: Char) = c !in guessed && when (phase) {
        Phase.CONSONANT -> c in CONSONANTS
        Phase.TURN -> c in VOWELS && player.round >= VOWEL_PRICE
        else -> false
    }

    private fun pass(why: String) {
        current = active[(active.indexOf(current) + 1) % active.size]
        phase = Phase.TURN
        message = "$why ${player.name} következik."
    }

    private fun stay(why: String) {
        phase = Phase.TURN
        message = "$why " + when {
            solved() -> ""
            !consonantsLeft() -> "Elfogytak a mássalhangzók: fejtsd meg!"
            else -> "${player.name}, te jössz újra!"
        }
    }

    fun spun(value: Int) {
        if (!canSpin()) return
        lastLetter = null
        when (value) {
            BANKRUPT -> { player.round = 0; pass("Csőd!") }
            SKIP -> pass("${player.name} kimarad.")
            else -> {
                spinValue = value
                phase = Phase.CONSONANT
                message = "${ft(value)}! ${player.name}, mondj egy mássalhangzót!"
            }
        }
    }

    fun choosePrize(p: Prize) {
        if (phase == Phase.GAME_OVER && prize == null) prize = p
    }

    fun drawPrize() {
        if (phase != Phase.GAME_OVER || prize != null) return
        prize = Prize.entries.random(rnd)
        drawn = true
    }

    /** A házigazda kihagyja azt, akinek megszakadt a kapcsolata. */
    fun skip() {
        if (phase < Phase.ROUND_OVER) pass("${player.name} kimarad.")
    }

    fun pick(c: Char) {
        if (!canPick(c)) return
        val vowel = c in VOWELS
        if (vowel) player.round -= VOWEL_PRICE
        guessed += c
        lastLetter = c
        val n = count(c)
        if (n == 0) return pass("Nincs $c betű.")
        if (!vowel) player.round += n * spinValue
        stay("$n db $c betű.")
        if (solved()) win()
    }

    /** Igaz, ha jó volt a megfejtés. */
    fun solve(answer: String): Boolean {
        if (!canSolve()) return false
        lastLetter = null
        if (normalize(answer) == normalize(puzzle.text)) { win(); return true }
        pass("Nem jó megfejtés: „${answer.trim().take(60)}”.")
        return false
    }

    private fun win() {
        val won = player.round
        player.total += won
        message = "${player.name} megfejtette: +${ft(won)}"
        phase = Phase.ROUND_OVER
        if (round >= ROUNDS) {
            val lead = leaders()
            if (lead.size == 1) phase = Phase.GAME_OVER
            else { active = lead; message += ". Holtverseny, jön a ráadáskör!" }
        }
    }

    fun save(): String = JSONObject().put("prize", prize?.name ?: "").put("drawn", drawn)
        .put("players", JSONArray(players.map {
            JSONObject().put("name", it.name).put("round", it.round).put("total", it.total)
        }))
        .put("phase", phase.name).put("round", round).put("current", current)
        .put("spin", spinValue).put("message", message)
        .put("guessed", guessed.joinToString(""))
        .put("used", JSONArray(used.map { PUZZLES[it].text })).put("active", JSONArray(active))
        .toString()

    companion object {
        /** null, ha a mentés sérült vagy a feladvány már nincs a listában. */
        fun load(s: String): Game? = runCatching {
            val o = JSONObject(s)
            val ps = o.getJSONArray("players")
            val list = List(ps.length()) { i ->
                ps.getJSONObject(i).let { Player(it.getString("name"), it.getInt("round"), it.getInt("total")) }
            }
            Game(list.map { it.name }).apply {
                players = list
                prize = Prize.of(o.optString("prize"))
                drawn = o.optBoolean("drawn")
                phase = Phase.valueOf(o.getString("phase"))
                round = o.getInt("round")
                current = o.getInt("current")
                spinValue = o.getInt("spin")
                message = o.getString("message")
                guessed += o.getString("guessed").toList()
                used.clear()
                val u = o.getJSONArray("used")
                for (i in 0 until u.length())
                    PUZZLES.indexOfFirst { it.text == u.getString(i) }.let { if (it >= 0) used += it }
                check(PUZZLES[used.last()].text == u.getString(u.length() - 1))
                active = o.getJSONArray("active").let { a -> List(a.length()) { a.getInt(it) } }
            }
        }.getOrNull()

        private val NUMBERS = mapOf("1" to "egy", "2" to "két", "3" to "három", "4" to "négy", "5" to "öt",
            "6" to "hat", "7" to "hét", "8" to "nyolc", "9" to "kilenc", "10" to "tíz", "100" to "száz")

        /** Kisbetű, ékezet, írásjel és szóköz nem számít; a felismerő számjegyeit szóvá írja. */
        fun normalize(s: String): String {
            val words = Regex("\\d+").replace(s) { NUMBERS[it.value] ?: it.value }
            return Normalizer.normalize(words.lowercase(HU), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
        }
    }
}
