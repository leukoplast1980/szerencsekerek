package com.extrowerk.szerencsekerek

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import kotlinx.coroutines.withContext
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Dispatchers
import computer.iroh.IrohAndroid
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.CaptureActivity
import com.google.zxing.EncodeHintType
import com.google.zxing.BarcodeFormat
import android.widget.Toast
import android.widget.ImageView
import android.os.SystemClock
import android.net.Network
import android.net.LinkProperties
import android.media.AudioManager
import android.net.ConnectivityManager
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.Bitmap

/** Túléli a képernyő újraépítését; a mentésből a folyamat leállását is. */
object Session {
    val scope = MainScope()
    var net: NetTable? = null
    var bind: Bind? = null

    /** GrapheneOS-en a hálózat apponként tiltható; a rendszer ilyenkor már a socket nyitását elutasítja. */
    var networkAllowed: () -> Boolean = {
        try {
            Os.close(Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, 0))
            true
        } catch (e: ErrnoException) { false }
    }
}

class MainActivity : Activity() {
    private enum class Screen { HOME, LOCAL, JOIN, LOBBY, GAME, PRIZE }

    var table: Table? = null; private set
    private var screen = Screen.HOME
    private var refresh: () -> Unit = {}
    private var dialog: AlertDialog? = null
    private var hiddenAt = 0L
    private val sounds by lazy { Sounds(this) }
    private var heard: Snap? = null
    /** Megfejtés beírása a táblára; a játékképernyő állítja be. */
    private var startTyping: () -> Unit = {}
    private var stopTyping: () -> Boolean = { false }
    private val prefs by lazy { getSharedPreferences("game", MODE_PRIVATE) }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { Session.net?.networkChanged() }
        override fun onLinkPropertiesChanged(network: Network, p: LinkProperties) { Session.net?.networkChanged() }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        volumeControlStream = AudioManager.STREAM_MUSIC
        sounds // előre betölti a hangokat
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        // Megszakadt közös játék: rögtön folytatja.
        var restored = false
        if (Session.net == null) savedNet()?.let { saved ->
            Session.net = runCatching {
                if (saved.getString("role") == "host") Host(Session.scope, "", saved, ::storeNet, bind = bind())
                else Guest(Session.scope, saved.getString("name"), saved.getString("ticket"), saved, ::storeNet, bind = bind())
            }.getOrNull()
            restored = Session.net != null
        }
        val net = Session.net
        if (net != null) { enter(net); if (restored) { net.start(); needNetwork {} } }
        else if (state?.getBoolean("inGame") == true) resumeLocal() else showHome()
    }

    override fun onStart() {
        super.onStart()
        // Hosszabb háttérben töltött idő után a régi kapcsolat már halott lehet.
        if (hiddenAt != 0L && SystemClock.elapsedRealtime() - hiddenAt > 20_000) Session.net?.start()
        else Session.net?.networkChanged()
        hiddenAt = 0
    }

    override fun onStop() { hiddenAt = SystemClock.elapsedRealtime(); super.onStop() }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("inGame", screen == Screen.GAME)
    }

    override fun onDestroy() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
        table?.onChange = {}
        dialog?.dismiss()
        sounds.release()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen == Screen.GAME && stopTyping()) return
        if (screen != Screen.HOME) showHome() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun savedNet() = prefs.getString("net", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    private fun storeNet(o: JSONObject?) = prefs.edit().putString("net", o?.toString()).apply()
    private fun savedLocal() = prefs.getString("save", null)?.let { Game.load(it) }

    private fun bind(): Bind = Session.bind ?: { options ->
        withContext(Dispatchers.IO) {
            IrohAndroid.installAndroidContext(applicationContext)
            irohBind(options)
        }
    }

    // ---- Asztal ----

    private fun enter(t: Table) {
        table?.onChange = {}
        table = t
        heard = t.snap
        t.onChange = ::changed
        if (t is LocalTable && t.snap?.fresh == true) sounds.play(Sound.NEW)
        if (t.snap != null) showGame() else showLobby()
    }

    private fun changed() {
        val t = table ?: return
        // Háttérben vagy a menüben nem szól.
        if (hiddenAt == 0L && screen in listOf(Screen.LOBBY, Screen.GAME, Screen.PRIZE)) soundFor(heard, t.snap)?.let { sounds.play(it) }
        heard = t.snap
        val why = t.ended
        when {
            why != null -> {
                t.onChange = {}
                table = null
                if (Session.net === t) Session.net = null
                showHome()
                if (!leaving) ask { setTitle("Vége a közös játéknak"); setMessage(why); setPositiveButton("Rendben", null) }
            }
            screen == Screen.LOBBY && t.snap != null -> showGame()
            screen == Screen.PRIZE && t.snap?.phase != Phase.GAME_OVER -> showGame()
            else -> refresh()
        }
    }

    private var leaving = false
    private fun leaveNet() {
        leaving = true
        Session.net?.let { it.onChange = ::changed; table = it; it.leave() }
        leaving = false
    }

    private fun startLocal(game: Game) = enter(LocalTable(Session.scope, game) { prefs.edit().putString("save", it.save()).apply() })
    private fun resumeLocal() { savedLocal()?.let { startLocal(it) } ?: showHome() }

    private fun startNet(t: NetTable) {
        Session.net = t
        t.start()
        enter(t)
    }

    // ---- Segédek ----

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun box(color: Int, radius: Int = 8, border: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (border != 0) setStroke(dp(3), border)
    }

    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun button(s: String, color: Int, textColor: Int, onClick: () -> Unit) =
        text(s, 18f, textColor, true).apply {
            background = box(color); minHeight = dp(50); setPadding(dp(16), 0, dp(16), 0)
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(BG)
    }

    private fun row(h: Int, w: Float = 1f) = LinearLayout.LayoutParams(0, h, w)

    private fun margins(w: Int, h: Int, m: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(0, dp(m), 0, dp(m)) }

    private fun show(s: Screen, content: View) {
        screen = s
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (table is NetTable) window.addFlags(keepOn) else window.clearFlags(keepOn)
        // A külső keret veszi fel a rendszersávok helyét.
        setContentView(FrameLayout(this).apply {
            setBackgroundColor((content.background as? ColorDrawable)?.color ?: BG)
            fitsSystemWindows = true
            addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
    }

    /** Görgethető menüképernyő. */
    private fun menu(s: Screen, title: String, size: Float = 40f, fill: LinearLayout.() -> Unit) {
        refresh = {}
        val col = column().apply { setPadding(dp(24), dp(24), dp(24), dp(24)) }
        col.addView(text(title, size, GOLD, true), margins(MATCH_PARENT, WRAP_CONTENT, 12))
        col.fill()
        show(s, ScrollView(this).apply { isFillViewport = true; addView(col) })
    }

    private fun LinearLayout.add(v: View, m: Int = 6) = addView(v, margins(MATCH_PARENT, WRAP_CONTENT, m))

    private fun field(hint: String, color: Int, pref: String?, max: Int) = EditText(this).apply {
        this.hint = hint
        setHintTextColor(Color.parseColor("#C8FFFFFF"))
        setTextColor(Color.WHITE)
        if (pref != null) setText(prefs.getString(pref, ""))
        filters = arrayOf(InputFilter.LengthFilter(max))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        background = box(color)
        setPadding(dp(14), 0, dp(14), 0)
        minHeight = dp(52)
    }

    private fun value(f: EditText, pref: String) =
        f.text.toString().trim().also { prefs.edit().putString(pref, it).apply() }

    private val violet = Color.parseColor("#4A45A8")

    // ---- Kezdőképernyő ----

    private fun showHome() = menu(Screen.HOME, "SZERENCSE\nKERÉK") {
        val net = Session.net
        if (net != null) {
            add(button("VISSZA A KÖZÖS JÁTÉKBA", PLAYER_COLORS[2], Color.WHITE) { enter(net) })
            add(button("KILÉPÉS A KÖZÖS JÁTÉKBÓL", violet, Color.WHITE) { confirmLeave() })
            return@menu
        }
        if (savedLocal()?.let { it.phase != Phase.GAME_OVER || it.prize == null } == true)
            add(button("FOLYTATÁS", PLAYER_COLORS[2], Color.WHITE) { resumeLocal() })
        add(button("EGY TELEFONON", GOLD, BG) { showLocal() })
        add(text("Közös játék több telefonnal", 16f), 14)
        val name = field("A neved", violet, "myname", 12)
        add(name)
        add(button("JÁTÉK INDÍTÁSA", GOLD, BG) {
            needNetwork { startNet(Host(Session.scope, value(name, "myname").ifEmpty { "Házigazda" }, null, ::storeNet, bind = bind())) }
        })
        add(button("CSATLAKOZÁS", GOLD, BG) { value(name, "myname"); needNetwork { showJoin() } })
    }

    private fun confirmLeave() {
        ask {
            setTitle("Kilépsz a közös játékból?")
            setMessage(if (table is Host || Session.net is Host) "Házigazdaként mindenkinek véget ér a játék."
                else "A játék közben elhagyott helyedre nem tudsz visszaülni.")
            setPositiveButton("Kilépek") { _, _ -> leaveNet() }
            setNegativeButton("Mégse", null)
        }
    }

    private fun showLocal() = menu(Screen.LOCAL, "Játékosok (2–3)", 28f) {
        val fields = listOf("Kék játékos", "Piros játékos", "Zöld játékos (elhagyható)")
            .mapIndexed { i, hint -> field(hint, PLAYER_COLORS[i], "name$i", 12).also { add(it) } }
        add(button("ÚJ JÁTÉK", GOLD, BG) {
            val names = fields.mapIndexed { i, f -> value(f, "name$i") }
            startLocal(Game(listOf(names[0].ifEmpty { "Kék" }, names[1].ifEmpty { "Piros" }) +
                listOf(names[2]).filter { it.isNotEmpty() }))
        }, 14)
    }

    // ---- Csatlakozás és váró ----

    private fun showJoin() = menu(Screen.JOIN, "Csatlakozás", 28f) {
        add(button("QR-KÓD BEOLVASÁSA", GOLD, BG) {
            need(Manifest.permission.CAMERA, "Nincs kameraengedély", "A QR-kód beolvasásához kell a kamera. Nélküle az azonosítót illesztheted be.") { scan() }
        })
        add(text("vagy illeszd be a kapott azonosítót", 16f), 14)
        val code = field("Azonosító", violet, null, 2000)
        add(code)
        add(button("CSATLAKOZOM", GOLD, BG) { join(code.text.toString()) })
    }

    private fun scan() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, CaptureActivity::class.java).setAction(Intents.Scan.ACTION)
            .putExtra(Intents.Scan.FORMATS, "QR_CODE")
            .putExtra(Intents.Scan.PROMPT_MESSAGE, "Olvasd be a házigazda telefonján látható kódot")
            .putExtra(Intents.Scan.BEEP_ENABLED, false), SCAN)
    }

    private fun join(code: String) {
        val ticket = Guest.parse(code)
        if (ticket == null) ask {
            setTitle("Érvénytelen azonosító")
            setMessage("Ez nem egy Szerencsekerék-játék azonosítója. Kérd el újra a házigazdától.")
            setPositiveButton("Rendben", null)
        } else startNet(Guest(Session.scope, prefs.getString("myname", "")!!.ifEmpty { "Vendég" }, ticket, null, ::storeNet, bind = bind()))
    }

    private fun qr(ticket: String): BitmapDrawable {
        // Nagybetűvel a QR tömörebb kódolást használ, így ritkább és jobban olvasható.
        val m = QRCodeWriter().encode(ticket.uppercase(), BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3))
        val pixels = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) Color.BLACK else Color.WHITE }
        val bitmap = Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
        return BitmapDrawable(resources, bitmap).apply { isFilterBitmap = false }
    }

    private fun showLobby() {
        val t = table as? NetTable ?: return showHome()
        menu(Screen.LOBBY, "Közös játék", 28f) {
            val image = ImageView(context).apply { contentDescription = "QR-kód a csatlakozáshoz"; visibility = View.GONE }
            val status = text("", 16f)
            val list = column()
            if (t is Host) {
                addView(image, margins(MATCH_PARENT, dp(300), 6))
                add(status)
                add(button("AZONOSÍTÓ KÜLDÉSE", violet, Color.WHITE) {
                    t.ticket?.let {
                        startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it), "Azonosító küldése"))
                    }
                })
            } else add(status)
            add(list)
            val start = button("INDÍTÁS", GOLD, BG) { (t as? Host)?.deal() }
            if (t is Host) add(start, 10)
            add(button("KILÉPÉS", violet, Color.WHITE) { confirmLeave() })
            var shown: String? = null
            refresh = {
                val ticket = (t as? Host)?.ticket
                if (ticket != null && ticket != shown) {
                    shown = ticket
                    image.setImageDrawable(qr(ticket)); image.visibility = View.VISIBLE
                }
                status.text = t.status ?: when {
                    t is Guest -> "Várjuk, hogy a házigazda elindítsa a játékot…"
                    ticket == null -> "Kapcsolódás a hálózathoz…"
                    t is Host && !t.relay -> "Nincs internet: csak azonos Wi-Fi-n lehet csatlakozni."
                    else -> "Olvassátok be a kódot a Csatlakozás menüben."
                }
                list.removeAllViews()
                t.names.forEachIndexed { i, n ->
                    val on = t.online.getOrElse(i) { false }
                    list.add(text(n + (if (i == t.me) " (te)" else "") + (if (on) "" else " – nincs kapcsolat"), 18f, Color.WHITE, true).apply {
                        background = box(PLAYER_COLORS[i]); setPadding(0, dp(8), 0, dp(8)); alpha = if (on) 1f else .5f
                    }, 3)
                }
                start.isEnabled = t.names.size > 1
                start.alpha = if (start.isEnabled) 1f else .4f
            }
        }
        refresh()
    }

    // ---- Játék ----

    private fun showGame() {
        val t = table ?: return
        val first = t.snap ?: return
        val col = column().apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }

        val category = text("", 17f, GOLD, true).apply { gravity = Gravity.START }
        val round = text("", 14f)
        col.addView(LinearLayout(this).apply {
            addView(category, row(WRAP_CONTENT)); addView(round)
        }, margins(MATCH_PARENT, WRAP_CONTENT, 4))

        val board = BoardView(this)
        col.addView(board, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val wheel = WheelView(this)
        val hub = HubButton(this).apply { setOnClickListener { dictate() } }
        col.addView(FrameLayout(this).apply {
            addView(wheel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(hub, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
            addOnLayoutChangeListener { _, l, top, r, b, _, _, _, _ ->
                val d = (minOf(r - l, b - top) * .36f).toInt()
                if (hub.layoutParams.width != d) hub.post {
                    hub.layoutParams = FrameLayout.LayoutParams(d, d, Gravity.CENTER)
                }
            }
        }, margins(MATCH_PARENT, 0, 4, 1f))

        val pods = first.seats.map {
            text("", 15f, Color.WHITE, true).apply { setPadding(dp(4), dp(5), dp(4), dp(5)) }
        }
        col.addView(LinearLayout(this).apply {
            pods.forEach { addView(it, row(WRAP_CONTENT).apply { setMargins(dp(3), 0, dp(3), 0) }) }
        })

        val message = text("", 16f).apply {
            minLines = 2; maxLines = 3; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        col.addView(message, margins(MATCH_PARENT, WRAP_CONTENT, 3))

        // Megfejtés beírása: a beírt betűk (_ ahol még nincs) és a kurzor.
        var typing: CharArray? = null
        var cursor: Int? = null
        fun hidden() = t.snap?.text?.indices?.filter { t.snap!!.text[it] == '_' } ?: emptyList()
        fun typed() { t.draft(typing?.let { String(it) }); refresh() }
        fun type(c: Char) {
            val d = typing ?: return
            val at = cursor ?: return
            d[at] = c
            val free = hidden().filter { d[it] == '_' }
            cursor = free.firstOrNull { it > at } ?: free.firstOrNull()
            typed()
        }
        fun erase() {
            val d = typing ?: return
            val at = cursor
            // A kurzor alatti betűt törli, ha nincs ott, akkor az előzőt.
            val i = if (at != null && d[at] != '_') at else hidden().lastOrNull { d[it] != '_' && (at == null || it < at) }
                ?: hidden().lastOrNull { d[it] != '_' } ?: return
            d[i] = '_'
            cursor = i
            typed()
        }
        startTyping = {
            if (canSolve()) {
                typing = CharArray(t.snap!!.text.length) { '_' }
                cursor = hidden().firstOrNull()
                typed()
            }
        }
        stopTyping = {
            (typing != null).also { if (it) { typing = null; cursor = null; typed() } }
        }
        board.onCell = { i -> if (typing != null && i in hidden()) { cursor = i; refresh() } }

        val keyHeight = (resources.configuration.screenHeightDp * .05f).toInt().coerceIn(32, 46)
        // A gombok helye állandó, a rajtuk lévő betű változik: beíráskor ábécésorrend.
        val keys = mutableListOf<TextView>()
        var order = ""
        fun arrange(letters: String) {
            if (letters == order) return
            order = letters
            keys.forEachIndexed { i, key ->
                val vowel = letters[i] in VOWELS
                key.text = letters[i].toString()
                key.setTextColor(if (vowel) BG else Color.WHITE)
                key.background = box(if (vowel) GOLD else violet, 5)
            }
        }
        for (line in ALPHABET.indices.chunked(7)) {
            col.addView(LinearLayout(this).apply {
                for (i in line) {
                    val key = text("", 18f, Color.WHITE, true).apply {
                        isFocusable = true
                        setOnClickListener { if (typing != null) type(order[i]) else t.pick(order[i]) }
                    }
                    keys += key
                    addView(key, row(dp(keyHeight)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
                }
            })
        }

        /** A házigazda kihagyhatja, akinek megszakadt a kapcsolata. */
        fun absent() = t is NetTable && t.snap?.let { it.phase < Phase.ROUND_OVER && !t.online.getOrElse(it.current) { true } } == true

        val action = button("", GOLD, BG) {
            val s = t.snap
            when {
                s?.phase == Phase.ROUND_OVER -> t.next()
                s?.phase == Phase.GAME_OVER -> showPrize()
                absent() -> t.skip()
                else -> t.spin()
            }
        }
        val write = button("BEÍROM", violet, Color.WHITE) { startTyping() }
        val playRow = LinearLayout(this).apply {
            addView(action, row(WRAP_CONTENT, 2f))
            addView(write, row(WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
        }
        val send = button("BEKÜLDÖM", GOLD, BG) {
            val d = typing
            val s = t.snap
            if (d != null && s != null) {
                if (canSolve()) {
                    typing = null; cursor = null
                    t.solve(String(CharArray(d.size) { if (s.text[it] == '_') d[it] else s.text[it] }).uppercase())
                    refresh()
                } else Toast.makeText(this, "Nincs kapcsolat, próbáld újra", Toast.LENGTH_LONG).show()
            }
        }
        val typeRow = LinearLayout(this).apply {
            addView(button("MÉGSE", violet, Color.WHITE) { stopTyping() }, row(WRAP_CONTENT, 3f))
            addView(button("⌫", violet, Color.WHITE) { erase() }.apply { contentDescription = "Törlés" },
                row(WRAP_CONTENT, 2f).apply { setMargins(dp(6), 0, dp(6), 0) })
            addView(send, row(WRAP_CONTENT, 4f))
        }
        col.addView(playRow, margins(MATCH_PARENT, WRAP_CONTENT, 5))
        col.addView(typeRow, margins(MATCH_PARENT, WRAP_CONTENT, 5))
        wheel.onFlick = { t.spin(it) }

        var prizeComing = false
        refresh = refresh@{
            val s = t.snap ?: return@refresh
            // Mindenkinél magától jön a díjátadó; előtte marad idő elolvasni a megfejtést.
            if (s.phase == Phase.GAME_OVER && !prizeComing) {
                prizeComing = true
                action.postDelayed({
                    if (screen == Screen.GAME && table === t && t.snap?.phase == Phase.GAME_OVER) { dialog?.dismiss(); showPrize() }
                }, PRIZE_DELAY)
            }
            // Visszavágónál változhat a játékosok száma.
            if (s.seats.size != pods.size) return@refresh showGame()
            val spinning = s.spin != null
            val mine = t.myTurn && !spinning
            val name = s.seats[s.current].name
            // Ha közben már nem ő következik, a gépelésnek vége.
            if (typing != null && (s.phase != Phase.TURN || t.me != null && t.me != s.current || s.text.length != typing!!.size)) {
                typing = null; cursor = null
            }
            val draft = typing?.let { String(it) } ?: s.draft
            val back = if (draft != null) SOLVE_BG else BG
            col.setBackgroundColor(back)
            (col.parent as? View)?.setBackgroundColor(back)
            playRow.visibility = if (typing == null) View.VISIBLE else View.GONE
            typeRow.visibility = if (typing == null) View.GONE else View.VISIBLE
            category.text = s.category.uppercase()
            round.text = (if (s.extraRound) "ráadáskör" else "${s.round}/$ROUNDS kör") +
                ((t as? Guest)?.link?.let { " · $it" } ?: "")
            board.show(s, draft, cursor)
            wheel.enabledToSpin = mine && s.canSpin && typing == null
            wheel.show(s)
            hub.isEnabled = mine && s.canSolve && typing == null
            write.visibility = if (hub.isEnabled) View.VISIBLE else View.GONE
            send.isEnabled = typing?.let { d -> hidden().all { d[it] != '_' } } == true
            send.alpha = if (send.isEnabled) 1f else .4f
            pods.forEachIndexed { i, pod ->
                val p = s.seats[i]
                val on = i == s.current
                pod.text = "${if (t.online.getOrElse(i) { true }) "" else "⚠ "}${p.name}${if (i == t.me) " (te)" else ""}\n${ft(p.round)}\nÖssz: ${ft(p.total)}"
                pod.background = box(PLAYER_COLORS[i], 8, if (on) GOLD else back)
                pod.alpha = if (i in s.active) (if (on) 1f else .75f) else .35f
            }
            message.text = t.status ?: when {
                spinning -> "Pörög a kerék…"
                typing != null -> "Írd be a hiányzó betűket!"
                draft != null && t.me != s.current -> "$name írja a megfejtést…"
                absent() -> "$name kapcsolata megszakadt.\nVárjuk, hogy visszatérjen."
                mine && s.phase == Phase.TURN && s.seats[s.current].round >= VOWEL_PRICE ->
                    s.message + "\nMagánhangzó: ${ft(VOWEL_PRICE)}"
                else -> s.message
            }
            arrange(if (typing != null) ALPHABET else CONSONANTS + VOWELS)
            keys.forEachIndexed { i, key ->
                val c = order[i]
                key.isEnabled = typing != null || mine && c in s.pickable
                key.alpha = if (key.isEnabled) 1f else if (c in s.guessed) .12f else .4f
            }
            action.text = when {
                s.phase == Phase.ROUND_OVER -> "KÖVETKEZŐ KÖR"
                s.phase == Phase.GAME_OVER -> "DÍJÁTADÓ"
                absent() && t is Host -> "KIHAGYOM"
                t.me == null || t.me == s.current -> "PÖRGET"
                else -> "$name JÖN"
            }
            action.isEnabled = when {
                s.phase == Phase.GAME_OVER -> true
                s.phase == Phase.ROUND_OVER -> t.status == null
                absent() && t is Host -> !spinning
                else -> mine && s.canSpin
            }
            action.alpha = if (action.isEnabled) 1f else .4f
        }
        refresh()
        show(Screen.GAME, col)
    }

    // ---- Engedélyek ----

    private class Request(val permission: String, val title: String, val why: String,
        val instead: Pair<String, () -> Unit>?, val action: () -> Unit)
    private var request: Request? = null

    private fun has(permission: String) =
        if (permission == Manifest.permission.INTERNET) Session.networkAllowed()
        else checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Elvégzi az [action]-t; ha kell, előbb engedélyt kér hozzá. [instead]: mi legyen, ha nem kapja meg. */
    private fun need(permission: String, title: String, why: String, instead: Pair<String, () -> Unit>? = null, action: () -> Unit) {
        if (has(permission)) return action()
        request = Request(permission, title, why, instead, action)
        requestPermissions(arrayOf(permission), PERMISSION)
    }

    private fun needNetwork(action: () -> Unit) = need(Manifest.permission.INTERNET, "Nincs hálózati engedély",
        "A közös játékhoz a telefonok hálózaton kapcsolódnak egymáshoz.", action = action)

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        // Üres eredmény: a kérés megszakadt, például dupla koppintásnál.
        if (code != PERMISSION || results.isEmpty()) return
        val r = request ?: return
        request = null
        if (has(r.permission)) return r.action()
        ask {
            setTitle(r.title)
            setMessage("${r.why}\n\nA Beállítások gomb után az Engedélyek menüben adhatod meg.")
            setPositiveButton("Beállítások") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            setNegativeButton("Mégse", null)
            r.instead?.let { (label, run) -> setNeutralButton(label) { _, _ -> run() } }
        }
    }

    // ---- Megfejtés ----

    /** Egyszerre csak egy ablak lehet nyitva. */
    private fun ask(build: AlertDialog.Builder.() -> Unit): AlertDialog {
        dialog?.dismiss()
        return AlertDialog.Builder(this).apply(build).create().also { dialog = it; it.show() }
    }

    private fun dictate() {
        if (dialog?.isShowing == true) return
        need(Manifest.permission.RECORD_AUDIO, "Nincs mikrofonengedély", "A diktáláshoz kell a mikrofon. Nélküle a megfejtést begépelheted.",
            "Begépelem" to { if (canSolve()) startTyping() }) { if (canSolve()) listen() }
    }

    private class Recognizer(val name: String, val create: () -> SpeechRecognizer)

    /** Előbb a rendszer alapértelmezettje, utána minden telepített: alapértelmezett nem mindig van kiválasztva. */
    private fun recognizers(): List<Recognizer> {
        val list = mutableListOf<Recognizer>()
        val installed = packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        if (installed.isNotEmpty()) list += Recognizer("Alapértelmezett") { SpeechRecognizer.createSpeechRecognizer(this) }
        for (i in installed) list += Recognizer(i.loadLabel(packageManager).toString()) {
            SpeechRecognizer.createSpeechRecognizer(this, ComponentName(i.serviceInfo.packageName, i.serviceInfo.name))
        }
        if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
            list += Recognizer("Beépített") { SpeechRecognizer.createOnDeviceSpeechRecognizer(this) }
        return list
    }

    private fun listen(left: List<Recognizer> = recognizers(), tried: List<String> = emptyList()) {
        val current = left.firstOrNull() ?: return failed(
            if (tried.isEmpty()) "Ezen a telefonon nincs beszédfelismerő alkalmazás."
            else "Egyik beszédfelismerő sem indult el:\n" + tried.joinToString("\n"), retry = tried.isNotEmpty())
        val recognizer = current.create()
        fun nextOne(why: String) = listen(left.drop(1), tried + "• ${current.name}: $why")
        var done = false
        val window = ask {
            setTitle("Mondd a megfejtést!")
            setMessage(if (tried.isEmpty()) "Indul a mikrofon…" else "Másik felismerő indul (${current.name})…")
            setPositiveButton("Begépelem") { _, _ -> startTyping() }
            setNegativeButton("Mégse", null)
            setOnDismissListener { done = true; recognizer.destroy() }
        }
        fun finish(next: () -> Unit) {
            if (done) return
            done = true
            next()
        }
        val silent = Runnable { finish { nextOne("nem válaszol") } }
        val view = this.window.decorView
        view.postDelayed(silent, 8000)

        recognizer.setRecognitionListener(object : RecognitionListener {
            private fun text(b: Bundle?) =
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

            override fun onReadyForSpeech(params: Bundle?) {
                view.removeCallbacks(silent)
                if (!done) window.setMessage("Hallgatlak…")
            }
            override fun onPartialResults(partial: Bundle?) { if (!done) text(partial)?.let { window.setMessage(it) } }
            override fun onResults(results: Bundle?) {
                view.removeCallbacks(silent)
                finish { text(results)?.let { heard(it) } ?: failed("Nem értettem semmit.") }
            }
            override fun onError(error: Int) {
                view.removeCallbacks(silent)
                finish {
                    // Ha a felismerő működik, csak nem hallott semmit, nem kell másik.
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        failed("Nem értettem semmit.")
                    else nextOne(errorText(error))
                }
            }
            override fun onBeginningOfSpeech() {}
            override fun onEndOfSpeech() {}
            override fun onRmsChanged(rms: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEvent(type: Int, params: Bundle?) {}
        })
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hu-HU")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName))
    }

    private fun errorText(e: Int) = when (e) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "internet kell hozzá"
        SpeechRecognizer.ERROR_AUDIO -> "nem éri el a mikrofont"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "nincs mikrofonengedélye"
        SpeechRecognizer.ERROR_CLIENT -> "nem indítható"
        12, 13 -> "nincs meg benne a magyar nyelv" // ERROR_LANGUAGE_NOT_SUPPORTED, _UNAVAILABLE
        else -> "hiba"
    } + " ($e)"

    private fun failed(why: String, retry: Boolean = true) {
        ask {
            setTitle("Nem sikerült a diktálás")
            setMessage("$why\nÍrd be a megfejtést" + if (retry) ", vagy próbáld újra." else ".")
            setPositiveButton("Begépelem") { _, _ -> startTyping() }
            setNegativeButton("Mégse", null)
            if (retry) setNeutralButton("Újra") { _, _ -> listen() }
        }
    }

    private fun heard(answer: String) {
        ask {
            setTitle("Ezt értettem:")
            setMessage(answer)
            setPositiveButton("Beküldöm") { _, _ -> submit(answer) }
            setNegativeButton("Javítom") { _, _ -> typeAnswer(answer) }
            setNeutralButton("Újra") { _, _ -> listen() }
        }
    }

    private fun typeAnswer(start: String) {
        val field = EditText(this).apply {
            setText(start); setSelection(start.length)
            hint = "A teljes megfejtés"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val frame = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) }
        ask {
            setTitle("Megfejtés")
            setView(frame)
            setPositiveButton("Beküldöm") { _, _ -> field.text.toString().let { if (it.isNotBlank()) submit(it) } }
            setNegativeButton("Mégse", null)
        }.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        field.requestFocus()
    }

    private fun canSolve() = screen == Screen.GAME && table?.let { it.myTurn && it.snap?.canSolve == true } == true

    private fun submit(answer: String) {
        val t = table ?: return
        if (canSolve()) return t.solve(answer)
        val myTurn = t.snap?.let { it.canSolve && it.current == t.me } == true
        Toast.makeText(this, if (myTurn) "Nincs kapcsolat, próbáld újra" else "Már nem te jössz", Toast.LENGTH_LONG).show()
        if (myTurn) typeAnswer(answer)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == SCAN && result == RESULT_OK) data?.getStringExtra(Intents.Scan.RESULT)?.let { join(it) }
    }

    // ---- Díjátadó ----

    private fun showPrize() {
        val t = table ?: return
        val s = t.snap ?: return
        val prize = s.prize
        val choosing = t.canChoosePrize
        val name = s.seats[s.winner].name
        val col = column().apply { setPadding(dp(16), dp(16), dp(16), dp(12)); gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(text("$name nyert!", 34f, GOLD, true))
        val line = text("", 18f)
        col.add(line)
        val again = button("VISSZAVÁGÓ", GOLD, BG) { t.again() }
        if (prize == null) {
            col.addView(prizeGrid(choosing), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        } else {
            col.addView(PrizeView(this, prize), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            for ((i, p) in s.seats.withIndex().sortedByDescending { it.value.total })
                col.add(text("${p.name}: ${ft(p.total)}", 18f, Color.WHITE, true).apply {
                    background = box(PLAYER_COLORS[i]); setPadding(0, dp(8), 0, dp(8))
                }, 3)
            when (t) {
                is NetTable -> col.add(again)
                else -> col.add(button("ÚJ JÁTÉK", GOLD, BG) { showLocal() })
            }
        }
        if (t is NetTable) col.add(button("KILÉPÉS", violet, Color.WHITE) { confirmLeave() }, 2)
        refresh = {
            if (t.snap?.prize != prize || t.canChoosePrize != choosing) { dialog?.dismiss(); showPrize() }
            else line.text = t.status ?: when {
                prize != null -> (if (t.snap?.drawn == true) "Sorsolt" else "A választott") + " főnyeremény:\n${prize.title}"
                choosing -> "$name, válassz főnyereményt!"
                !t.online.getOrElse(s.winner) { true } -> "$name kapcsolata megszakadt.\nHa nem tér vissza, a gép sorsol neki."
                else -> "$name nyereményt választ…"
            }
            again.isEnabled = t.status == null
            again.alpha = if (again.isEnabled) 1f else .4f
        }
        show(Screen.PRIZE, col)
        refresh()
    }

    /** Mind a nyolc nyeremény rajzzal; csak a választó bökhet rájuk. */
    private fun prizeGrid(choosing: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (pair in Prize.entries.chunked(2)) addView(LinearLayout(context).apply {
            for (p in pair) addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = box(Color.parseColor("#2A2766"))
                setPadding(dp(4), dp(4), dp(4), dp(4))
                addView(PrizeView(context, p, false), row(0).apply { width = MATCH_PARENT })
                addView(text(p.title, 13f, Color.WHITE, true).apply { minLines = 2 }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                if (choosing) {
                    isFocusable = true
                    setOnClickListener { table?.choosePrize(p) }
                } else alpha = .6f
            }, row(MATCH_PARENT).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    private companion object { const val PERMISSION = 1; const val SCAN = 2; const val PRIZE_DELAY = 3000L }
}
