package com.extrowerk.szerencsekerek

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

const val STEP = 360f / 24

fun wheelIndex(angle: Float) = Math.floorMod(floor(-angle / STEP + .5f).toInt(), WHEEL.size)

/** Egy pörgetés: minden telefon ugyanoda forgatja a kereket. */
class Spin(val id: Int, val end: Float, val ms: Long)

/** [velocity] fok/mp, az előjele adja az irányt. A végső hely véletlen, de sosem két mező határa. */
fun planSpin(angle: Float, velocity: Float): Spin {
    val v = if (velocity.isFinite()) velocity.coerceIn(-2000f, 2000f) else 700f
    val turns = 3 + abs(v) / 500f
    val raw = angle + (if (v < 0) -1 else 1) * (turns.toInt() * 360f + Random.nextFloat() * 360f)
    val end = Math.round(raw / STEP) * STEP + (Random.nextFloat() - .5f) * STEP * .8f
    return Spin(Random.nextInt(), end, (2000 + turns * 250).toLong())
}

class Seat(val name: String, val round: Int, val total: Int)

/** A játék képe, ahogy a képernyő látja. A fel nem fedett betűk helyén _ áll. */
class Snap(o: JSONObject) {
    val rev = o.getInt("rev")
    val category: String = o.getString("cat")
    val text: String = o.getString("text")
    val seats = o.getJSONArray("seats").objects().map { Seat(it.getString("n"), it.getInt("r"), it.getInt("t")) }
    val active = o.getJSONArray("active").let { a -> List(a.length()) { a.getInt(it) } }
    val current = o.getInt("cur")
    val phase = Phase.valueOf(o.getString("phase"))
    val round = o.getInt("round")
    val message: String = o.getString("msg")
    val last = o.optString("last").firstOrNull()
    val guessed: String = o.getString("guessed")
    val pickable: String = o.getString("pick")
    val canSpin = o.getBoolean("spinOk")
    val angle = o.getDouble("angle").toFloat()
    val spin = o.optJSONObject("spin")?.let { Spin(it.getInt("id"), it.getDouble("end").toFloat(), it.getLong("ms")) }
    val canSolve get() = phase == Phase.TURN && spin == null
    /** Még senki nem lépett. */
    val fresh get() = round == 1 && guessed.isEmpty() && spin == null && seats.all { it.round == 0 && it.total == 0 }
    val extraRound get() = round > ROUNDS
    val draft = o.optString("draft").takeIf { it.length == text.length }
    val prize = Prize.of(o.optString("prize"))
    val drawn = o.optBoolean("drawn")
    val winner = seats.indices.maxBy { seats[it].total }
}

/** A hangok a kozos/res/raw mappában vannak. */
enum class Sound(val file: String) { BANKRUPT("csod"), SKIP("kimaradsz"), MISS("nincs"), HIT("van"), NEW("uj"), WIN("gyozelem") }

/** Milyen hang jár két egymást követő kép között; így a vendégeknél is ugyanaz szól. */
fun soundFor(old: Snap?, new: Snap?): Sound? = when {
    new == null -> null
    // Új feladvány: most indult a játék, vagy új kör kezdődött.
    old == null -> if (new.rev == 1) Sound.NEW else null
    old.round != new.round -> Sound.NEW
    old.spin != null && new.spin == null && new.rev == old.rev + 1 -> when (WHEEL[wheelIndex(new.angle)]) {
        BANKRUPT -> Sound.BANKRUPT
        SKIP -> Sound.SKIP
        else -> null
    }
    new.guessed.length == old.guessed.length + 1 && new.rev == old.rev + 1 ->
        if (new.guessed.last() in new.text.uppercase()) Sound.HIT else Sound.MISS
    old.phase == Phase.GAME_OVER && old.prize == null && new.prize != null -> Sound.WIN
    else -> null
}

fun JSONArray.objects() = List(length()) { getJSONObject(it) }

/** A játékvezető: egyedül ő ismeri a megfejtést, és ő ellenőriz minden lépést. */
class Dealer(private val scope: CoroutineScope, var game: Game?, private val onChange: () -> Unit) {
    private var rev = 0
    private var angle = 0f
    private var spin: Spin? = null
    /** A táblára éppen beírt tipp: a kitöltetlen helyeken _ áll. */
    private var draft: String? = null

    fun start(names: List<String>) { game = Game(names); spin = null; changed() }

    private fun changed() { rev++; draft = null; onChange() }

    fun clearDraft() { if (draft != null) { draft = null; onChange() } }

    /** [who]: a lépő játékos sorszáma; null, ha mindenki egy telefonon játszik. */
    fun act(who: Int?, a: JSONObject) {
        val g = game ?: return
        // Gépelés közben: nem lépés, ezért a rev sem számít és nem is változik.
        if (a.optString("a") == "draft") {
            if (spin != null || !g.canSolve() || who != null && who != g.current) return
            val text = a.optString("text")
            draft = text.takeIf { it.length == g.puzzle.text.length && it.all { c -> c == '_' || c in CONSONANTS || c in VOWELS } }
            return onChange()
        }
        // A rev miatt egy megismételt vagy elkésett lépés nem számít kétszer.
        if (spin != null || a.optInt("rev") != rev) return
        val type = a.optString("a")
        if (type == "next") {
            if (g.phase != Phase.ROUND_OVER) return
            g.nextRound()
        } else if (type == "again") {
            // Visszavágót bárki indíthat, de csak miután a győztes megkapta a nyereményét.
            if (g.phase != Phase.GAME_OVER || g.prize == null) return
            return start(g.players.map { it.name })
        } else if (type == "prize") {
            if (g.phase != Phase.GAME_OVER || g.prize != null || who != null && who != g.winner) return
            g.choosePrize(Prize.of(a.optString("prize")) ?: return)
        } else {
            if (who != null && who != g.current) return
            when (type) {
                "pick" -> a.optString("c").firstOrNull()?.takeIf { g.canPick(it) }?.let { g.pick(it) } ?: return
                "solve" -> if (g.canSolve()) g.solve(a.optString("text").take(200)) else return
                "spin" -> if (g.canSpin()) return turn(g, a.optDouble("v", 700.0).toFloat()) else return
                else -> return
            }
        }
        changed()
    }

    private fun turn(g: Game, velocity: Float) {
        val s = planSpin(angle, velocity)
        spin = s
        changed()
        scope.launch {
            delay(s.ms + 30)
            if (spin !== s) return@launch
            spin = null
            angle = s.end % 360f
            g.spun(WHEEL[wheelIndex(angle)])
            changed()
        }
    }

    fun skip() {
        if (spin == null) { game?.skip(); changed() }
    }

    fun drawPrize() { game?.drawPrize(); changed() }

    fun snap(): JSONObject? {
        val g = game ?: return null
        return JSONObject()
            .put("rev", rev).put("cat", g.puzzle.category)
            .put("text", g.puzzle.text.map { if (g.visible(it)) it else '_' }.joinToString(""))
            .put("seats", JSONArray(g.players.map { JSONObject().put("n", it.name).put("r", it.round).put("t", it.total) }))
            .put("active", JSONArray(g.active)).put("cur", g.current).put("phase", g.phase.name)
            .put("round", g.round).put("msg", g.message).put("last", g.lastLetter?.toString() ?: "")
            .put("guessed", g.guessed.joinToString("")).put("pick", g.remaining())
            .put("draft", draft ?: "").put("prize", g.prize?.name ?: "").put("drawn", g.drawn).put("spinOk", g.canSpin()).put("angle", angle.toDouble())
            .put("spin", spin?.let { JSONObject().put("id", it.id).put("end", it.end.toDouble()).put("ms", it.ms) })
    }
}

/** Amit a képernyő lát: helyi játék, házigazda vagy vendég. */
abstract class Table {
    var onChange: () -> Unit = {}
    var snap: Snap? = null; protected set
    /** A saját sorszámunk; null, ha mindenki ezen a telefonon játszik. */
    var me: Int? = null; protected set
    var names = listOf<String>(); protected set
    var online = listOf<Boolean>(); protected set
    /** Kapcsolati gond, amit ki kell írni. */
    var status: String? = null; protected set
    /** Ha nem null, a közös játéknak vége, ez az oka. */
    var ended: String? = null; protected set

    val myTurn get() = snap?.let { me == null || me == it.current } == true && status == null

    protected abstract fun send(a: JSONObject)
    private fun act(type: String) = JSONObject().put("a", type).put("rev", snap?.rev ?: -1)
    fun spin(velocity: Float = 700f) = send(act("spin").put("v", velocity.toDouble()))
    fun pick(c: Char) = send(act("pick").put("c", c.toString()))
    fun solve(text: String) = send(act("solve").put("text", text))
    /** A táblára írt tipp élőben; null, ha abbahagyta. */
    fun draft(text: String?) = send(act("draft").put("text", text ?: ""))
    fun again() = send(act("again"))
    fun next() = send(act("next"))
    open fun skip() {}
    fun choosePrize(p: Prize) = send(act("prize").put("prize", p.name))
    val canChoosePrize get() = snap?.let { it.phase == Phase.GAME_OVER && it.prize == null && (me == null || me == it.winner) } == true
}

class LocalTable(scope: CoroutineScope, game: Game, private val save: (Game) -> Unit) : Table() {
    val dealer: Dealer = Dealer(scope, game) { update() }
    init { snap = Snap(dealer.snap()!!) }

    private fun update() {
        snap = Snap(dealer.snap()!!)
        save(dealer.game!!)
        onChange()
    }
    override fun send(a: JSONObject) = dealer.act(null, a)
}
