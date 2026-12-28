package com.extrowerk.szerencsekerek

import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointOptions
import computer.iroh.EndpointTicket
import computer.iroh.BiStream
import computer.iroh.Incoming
import computer.iroh.IrohException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.security.SecureRandom

const val MAX_PLAYERS = 3
private val ALPN = "szerencsekerek/1".toByteArray()
private const val MAX_FRAME = 65536

/** Időzítések; a teszt rövidebbekkel fut. */
class Timing(val ping: Long = 4000, val dead: Long = 13000, val connect: Long = 15000, val retry: Long = 1500, val draw: Long = 10000)

typealias Bind = suspend (EndpointOptions) -> Endpoint

val irohBind: Bind = { withContext(Dispatchers.IO) { Endpoint.bind(it) } }

private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
private fun unhex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
private fun newKey() = hex(ByteArray(32).also { SecureRandom().nextBytes(it) })

private fun reason(e: Throwable) = (if (e is IrohException) e.message() else e.message) ?: e.javaClass.simpleName

/** Hossz + JSON üzenetek egy iroh-csatornán. */
private class Peer(val conn: Connection, private val bi: BiStream, private val time: Timing) {
    private val tx = bi.send()
    private val rx = bi.recv()
    private val out = Channel<JSONObject>(Channel.UNLIMITED)

    fun send(o: JSONObject) { out.trySend(o) }

    suspend fun write(o: JSONObject) {
        val body = o.toString().toByteArray()
        tx.writeAll(ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array())
    }

    suspend fun read(): JSONObject {
        val n = ByteBuffer.wrap(rx.readExact(4u)).int
        if (n !in 1..MAX_FRAME) throw IOException("hibás üzenet")
        return JSONObject(String(rx.readExact(n.toUInt())))
    }

    /** A kapcsolat végéig fut, akkor kivételt dob. */
    suspend fun run(onMessage: (JSONObject) -> Unit) {
        try {
            coroutineScope {
                var seen = System.nanoTime()
                launch { for (m in out) write(m) }
                launch {
                    while (true) {
                        delay(time.ping)
                        if (System.nanoTime() - seen > time.dead * 1_000_000) throw IOException("nem válaszol")
                        send(JSONObject().put("t", "ping"))
                    }
                }
                launch { throw IOException(conn.closed()) }
                while (true) {
                    val m = read()
                    seen = System.nanoTime()
                    if (m.optString("t") != "ping") onMessage(m)
                }
            }
        } finally { close() }
    }

    fun close() {
        runCatching { conn.close(0, ByteArray(0)) }
        listOf(tx, rx, bi, conn).forEach { runCatching { it.close() } }
    }
}

/** Közös játék: a végpontot életben tartja, hiba után újraindítja. */
abstract class NetTable(
    protected val scope: CoroutineScope,
    protected val time: Timing,
    private val bind: Bind,
    private val store: (JSONObject?) -> Unit,
) : Table() {
    protected var key = newKey()
    /** Újraindításkor ugyanezt a kaput próbálja, így a QR-kódban lévő címek is érvényesek maradnak. */
    protected var port = 0
    protected var endpoint: Endpoint? = null
    private var job: Job? = null

    protected abstract suspend fun work(ep: Endpoint)
    protected abstract fun state(): JSONObject
    protected fun save() { if (ended == null) store(state()) }

    fun start() {
        val old = job
        if (old != null) trouble("Újracsatlakozom…")
        job = scope.launch {
            old?.cancel()
            old?.join()
            while (ended == null) {
                var ep: Endpoint? = null
                try {
                    ep = withTimeout(20000) {
                        val addr = if (port > 0) "0.0.0.0:$port" else null
                        port = 0
                        bind(EndpointOptions(secretKey = unhex(key), alpns = listOf(ALPN), bindAddr = addr))
                    }
                    port = ep.boundSockets().firstOrNull { !it.startsWith("[") }?.substringAfterLast(':')?.toIntOrNull() ?: 0
                    save()
                    endpoint = ep
                    work(ep)
                } catch (e: TimeoutCancellationException) {
                    trouble("A hálózati rész nem indult el, újrapróbálom…")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    trouble("Hálózati hiba, újrapróbálom… (${reason(e)})")
                } finally {
                    endpoint = null
                    ep?.let { withContext(NonCancellable) { withTimeoutOrNull(3000) { runCatching { it.shutdown() } }; it.close() } }
                }
                if (ended == null) delay(time.retry)
            }
        }
    }

    private fun trouble(why: String) { status = why; onChange() }

    /** Hálózatváltáskor hívandó: Android nem szól a natív kódnak. */
    fun networkChanged() { scope.launch { runCatching { endpoint?.networkChange() } } }

    /** Végleges kilépés; a mentés is törlődik. */
    open fun leave() = finish("Kiléptél a játékból.")

    protected fun finish(why: String) {
        if (ended != null) return
        ended = why
        store(null)
        val j = job
        // Kis idő, hogy a búcsúüzenet még kimenjen.
        scope.launch { delay(500); j?.cancel() }
        onChange()
    }
}

class Host(
    scope: CoroutineScope, name: String, saved: JSONObject? = null, store: (JSONObject?) -> Unit,
    time: Timing = Timing(), bind: Bind = irohBind, private val waitOnline: Long = 10000,
) : NetTable(scope, time, bind, store) {
    private class Member(val id: String, val name: String, var peer: Peer? = null)

    private val members = mutableListOf(Member("", name))
    private val dealer: Dealer
    private var draw: Job? = null
    /** A QR-kód tartalma. */
    var ticket: String? = null; private set
    var relay = false; private set
    val game get() = dealer.game

    init {
        var game: Game? = null
        if (saved != null) {
            key = saved.getString("key")
            port = saved.optInt("port")
            members.clear()
            saved.getJSONArray("members").objects().forEach { members += Member(it.getString("id"), it.getString("name")) }
            game = saved.optString("game").takeIf { it.isNotEmpty() }?.let { Game.load(it) }
        }
        dealer = Dealer(scope, game) { update() }
        me = 0
        update()
    }

    override fun state(): JSONObject = JSONObject().put("role", "host").put("key", key).put("port", port)
        .put("members", JSONArray(members.map { JSONObject().put("id", it.id).put("name", it.name) }))
        .put("game", dealer.game?.save() ?: "")

    private fun update() {
        snap = dealer.snap()?.let { Snap(it) }
        names = members.map { it.name }
        online = members.mapIndexed { i, m -> i == 0 || m.peer != null }
        save()
        val json = dealer.snap()
        members.forEachIndexed { i, m ->
            m.peer?.send(JSONObject().put("t", "state").put("me", i).put("names", JSONArray(names))
                .put("online", JSONArray(online)).put("snap", json))
        }
        drawIfWinnerGone()
        onChange()
    }

    private fun winnerGone() = snap?.let { it.phase == Phase.GAME_OVER && it.prize == null && !online[it.winner] } == true

    /** Ha a győztes nem tér vissza, a gép sorsol neki nyereményt. */
    private fun drawIfWinnerGone() {
        if (!winnerGone()) { draw?.cancel(); draw = null }
        else if (draw == null) draw = scope.launch {
            delay(time.draw)
            draw = null
            if (ended == null && winnerGone()) dealer.drawPrize()
        }
    }

    /** Elindítja az első játékot. */
    fun deal() { if (members.size > 1 && game == null) dealer.start(names) }

    override fun send(a: JSONObject) = dealer.act(0, a)
    override fun skip() { if (game?.let { !online[it.current] } == true) dealer.skip() }

    override fun leave() {
        members.forEach { it.peer?.send(JSONObject().put("t", "no").put("why", "A házigazda befejezte a játékot.")) }
        draw?.cancel()
        super.leave()
    }

    override suspend fun work(ep: Endpoint) = coroutineScope {
        ticket = null
        status = null
        launch {
            relay = withTimeoutOrNull(waitOnline) { ep.online(); true } == true
            ticket = EndpointTicket.fromAddr(ep.addr()).toString()
            onChange()
        }
        while (true) {
            val incoming = ep.acceptNext() ?: throw IOException("a végpont leállt")
            launch { serve(incoming) }
        }
    }

    private suspend fun serve(incoming: Incoming) {
        var member: Member? = null
        var peer: Peer? = null
        try {
            withTimeout(time.connect) {
                val conn = incoming.use { i -> i.accept().use { it.connect() } }
                val p = Peer(conn, conn.acceptBi(), time)
                peer = p
                val hello = p.read()
                // Az iroh a kulcs alapján azonosít, más nem ülhet a vendég helyére.
                val id = conn.remoteId().toString()
                val known = members.find { it.id == id }
                val why = when {
                    known != null -> null
                    game != null -> "A játék már elkezdődött."
                    members.size >= MAX_PLAYERS -> "Megtelt a játék."
                    else -> null
                }
                if (why != null) {
                    p.write(JSONObject().put("t", "no").put("why", why))
                    withTimeoutOrNull(3000) { conn.closed() }
                    p.close()
                } else {
                    val m = known ?: Member(id, freeName(hello.optString("name"))).also { members += it }
                    m.peer?.close()
                    m.peer = p
                    member = m
                }
            }
            val m = member ?: return
            val p = peer ?: return
            update()
            p.run { msg ->
                when (msg.optString("t")) {
                    "act" -> dealer.act(members.indexOf(m), msg)
                    "bye" -> { if (game == null) members.remove(m); p.close() }
                }
            }
        } catch (e: TimeoutCancellationException) {
            peer?.close()
        } catch (e: CancellationException) {
            peer?.close()
            throw e
        } catch (e: Throwable) {
            peer?.close()
        } finally {
            // Ha közben már visszacsatlakozott, az új kapcsolat marad.
            member?.let { if (it.peer === peer) { it.peer = null; if (members.indexOf(it) == game?.current) dealer.clearDraft(); update() } }
        }
    }

    private fun freeName(wanted: String): String {
        val base = wanted.trim().take(12).ifEmpty { "Vendég" }
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }
            .first { n -> members.none { it.name == n } }
    }
}

class Guest(
    scope: CoroutineScope, private val name: String, private val ticket: String, saved: JSONObject? = null,
    store: (JSONObject?) -> Unit, time: Timing = Timing(), bind: Bind = irohBind,
) : NetTable(scope, time, bind, store) {
    private var peer: Peer? = null
    /** Közvetlen vagy közvetített a kapcsolat, és mennyi a késleltetés. */
    val link: String? get() = peer?.let { p ->
        runCatching {
            p.conn.paths().firstOrNull { it.isSelected }?.let { (if (it.isRelay) "közvetítőn át" else "közvetlen") + ", ${it.rttMs} ms" }
        }.getOrNull()
    }

    init {
        saved?.let { key = it.getString("key") }
        status = "Csatlakozás…"
        save()
    }

    override fun state(): JSONObject =
        JSONObject().put("role", "guest").put("key", key).put("ticket", ticket).put("name", name)

    override fun send(a: JSONObject) { peer?.send(a.put("t", "act")) }

    override fun leave() {
        peer?.send(JSONObject().put("t", "bye"))
        super.leave()
    }

    override suspend fun work(ep: Endpoint) {
        val full = EndpointTicket.fromString(ticket).endpointAddr()
        var attempt = 0
        while (ended == null) {
            var p: Peer? = null
            try {
                p = withTimeout(time.connect) {
                    // Felváltva: a kódban lévő címekkel, illetve csak azonosítóval, ha a házigazda címe megváltozott.
                    val addr = if (attempt++ % 2 == 0) full else EndpointAddr(full.id(), null, emptyList())
                    val conn = ep.connect(addr, ALPN)
                    Peer(conn, conn.openBi(), time).also { it.write(JSONObject().put("t", "hello").put("name", name)) }
                }
                peer = p
                p.run { m -> if (peer === p) receive(m) }
            } catch (e: TimeoutCancellationException) {
                p?.close()
            } catch (e: CancellationException) {
                p?.close()
                throw e
            } catch (e: Throwable) {
                p?.close()
            } finally { peer = null }
            if (ended != null) return
            status = if (names.isEmpty()) "Nem érem el a házigazdát, újrapróbálom…"
                else "Megszakadt a kapcsolat, újracsatlakozom…"
            onChange()
            delay(time.retry)
        }
    }

    private fun receive(m: JSONObject) {
        when (m.optString("t")) {
            "state" -> {
                me = m.getInt("me")
                names = m.getJSONArray("names").let { a -> List(a.length()) { a.getString(it) } }
                online = m.getJSONArray("online").let { a -> List(a.length()) { a.getBoolean(it) } }
                snap = m.optJSONObject("snap")?.let { Snap(it) }
                status = null
                onChange()
            }
            "no" -> finish(m.optString("why"))
        }
    }

    companion object {
        /** A beolvasott vagy beillesztett kód, vagy null, ha nem érvényes. */
        fun parse(code: String): String? =
            code.trim().lowercase().takeIf { runCatching { EndpointTicket.fromString(it) }.isSuccess }
    }
}
