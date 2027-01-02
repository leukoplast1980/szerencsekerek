package com.extrowerk.szerencsekerek

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.io.File
import computer.iroh.Endpoint
import computer.iroh.RelayMode
import computer.iroh.presetMinimal
import java.time.Duration

/** Végigjátszik egy játékot a valódi felületen; a képek a build/screens mappába kerülnek. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreenTest {
    private lateinit var a: MainActivity

    private fun views(v: View = a.window.decorView): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun label(s: String) = views().first { it is TextView && it.text.toString() == s }
    private inline fun <reified T> one() = views().first { it is T } as T
    /** Mint a kamera: több, kicsit eltérő méretű képet próbál, mert egyetlen álló képből néha nem sikerül. */
    private fun scan(picture: Bitmap): String? = (20 downTo 10).firstNotNullOfOrNull { k ->
        val b = Bitmap.createScaledBitmap(picture, picture.width * k / 20, picture.height * k / 20, true)
        val data = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        runCatching {
            com.google.zxing.MultiFormatReader().decode(com.google.zxing.BinaryBitmap(
                com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(b.width, b.height, data)))).text
        }.getOrNull()
    }

    /** Egy elbukott teszt közös játéka ne zavarja a többit. */
    @org.junit.After fun cleanUp() {
        Session.net?.leave()
        Session.net = null
        Session.bind = null
    }

    private fun idle(s: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(s * 1000 + 100))

    private fun shot(name: String) {
        idle()
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val mic = android.Manifest.permission.RECORD_AUDIO

    private fun game() = (a.table as LocalTable).dealer.game!!
    private fun newGame() { label("EGY TELEFONON").performClick(); label("ÚJ JÁTÉK").performClick(); idle() }

    private var network = true

    private fun start() {
        Session.networkAllowed = { network }
        // Különben a folyamatos animáció sosem hagyja kiürülni a várakozási sort.
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(a.application).grantPermissions(mic)
        val c = android.content.ComponentName("rec", "rec.Service")
        shadowOf(a.packageManager).addServiceIfNotPresent(c)
        shadowOf(a.packageManager).addIntentFilterForService(c, android.content.IntentFilter("android.speech.RecognitionService"))
    }

    /** null: a felismerő hibát ad. */
    private fun speak(s: String?) {
        one<HubButton>().performClick(); one<HubButton>().performClick(); idle()
        assertEquals(1, open())
        val r = listener(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        if (s == null) r.onError(SpeechRecognizer.ERROR_NO_MATCH)
        else r.onResults(Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(s)) })
        idle()
        assertEquals(1, open())
    }
    /** Az app figyelője a szimulált felismerőből. */
    private fun listener(r: SpeechRecognizer): android.speech.RecognitionListener {
        val state = ShadowSpeechRecognizer::class.java.getDeclaredMethod("getState").run { isAccessible = true; invoke(shadowOf(r)) }
        val field = state.javaClass.getDeclaredField("recognitionListener").apply { isAccessible = true }
        for (i in 0..20) { (field.get(state) as android.speech.RecognitionListener?)?.let { return it }; idle() }
        error("nincs figyelő, ablakok: ${ShadowAlertDialog.getShownDialogs().count { it.isShowing }}, ${message()}")
    }
    /** Beírja a még hiányzó betűket, a kurzor magától lép. */
    private fun writeRest() {
        val s = a.table!!.snap!!; val text = game().puzzle.text.uppercase()
        for (i in s.text.indices) if (s.text[i] == '_') { label(text[i].toString()).performClick(); idle() }
    }
    private fun open() = ShadowAlertDialog.getShownDialogs().count { it.isShowing }
    private fun message() = shadowOf(ShadowAlertDialog.getLatestAlertDialog()).message.toString()
    private fun press(which: Int) { ShadowAlertDialog.getLatestAlertDialog().getButton(which).performClick(); idle() }

    private fun play(tag: String) {
        start(); shot("$tag-1-home"); label("EGY TELEFONON").performClick()
        views().filterIsInstance<android.widget.EditText>().zip(listOf("Anna", "Béla", "Cili")) { f, n -> f.setText(n) }
        label("ÚJ JÁTÉK").performClick(); idle()
        val g = game()
        var shotDone = false
        while (g.phase != Phase.GAME_OVER) {
            idle()
            when (g.phase) {
                Phase.CONSONANT -> {
                    label(CONSONANTS.first { it !in g.guessed && it in g.puzzle.text.uppercase() }.toString()).performClick()
                    if (!shotDone) { shot("$tag-2-game"); shotDone = true }
                }
                Phase.ROUND_OVER -> { shot("$tag-3-roundover"); label("KÖVETKEZŐ KÖR").performClick() }
                else -> if (g.player.round > 0) {
                    val p = g.phase
                    speak(null); press(android.app.AlertDialog.BUTTON_NEGATIVE)
                    assertEquals(p, g.phase)
                    speak(g.puzzle.text.lowercase()); press(android.app.AlertDialog.BUTTON_POSITIVE)
                    assertTrue(g.phase >= Phase.ROUND_OVER)
                } else {
                    label("PÖRGET").performClick()
                    assertNotNull(a.table!!.snap!!.spin); assertFalse(one<HubButton>().isEnabled)
                    idle(10)
                    assertNull(a.table!!.snap!!.spin)
                }
            }
        }
        idle()
        idle(4); shot("$tag-3b-choose"); assertNull(a.table!!.snap!!.prize)
        fun tile(p: Prize) = views().filter { it is PrizeView }[p.ordinal].parent as View
        val pool = shadowOf(MainActivity::class.java.getDeclaredMethod("getSounds").run { isAccessible = true; invoke(a) as Sounds }.pool)
        assertFalse(pool.wasResourcePlayed(R.raw.gyozelem))
        tile(Prize.IBUSZ).performClick(); idle(2); assertTrue(pool.wasResourcePlayed(R.raw.gyozelem)); assertEquals(0, open())
        assertEquals(Prize.IBUSZ, Game.load(game().save())!!.prize)
        label("A választott főnyeremény:\n" + Prize.IBUSZ.title)
        shot("$tag-4-prize")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun bigPhone() = play("big")
    @Test @Config(qualifiers = "w360dp-h640dp-320dpi") fun smallPhone() = play("small")

    @Test @Config(qualifiers = "w360dp-h640dp-320dpi") fun flickSpinsButSlowDragDoesNot() {
        start(); newGame()
        val w = one<WheelView>()
        fun drag(ms: Long) {
            val r = minOf(w.width, w.height) * .4
            for (i in 0..6) {
                val t = i * .15
                val e = android.view.MotionEvent.obtain(0, i * ms, if (i == 0) 0 else if (i == 6) 1 else 2,
                    (w.width / 2 + r * Math.cos(t)).toFloat(), (w.height / 2 + r * Math.sin(t)).toFloat(), 0)
                w.dispatchTouchEvent(e)
            }
        }
        drag(500); assertNull(a.table!!.snap!!.spin)
        drag(16); assertNotNull(a.table!!.snap!!.spin)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun typedAnswerClosesEveryDialog() {
        start(); newGame()
        speak(null); press(android.app.AlertDialog.BUTTON_POSITIVE)
        // A Begépelem a táblára visz; csak a hiányzó betűket kell beírni.
        assertEquals(0, open()); writeRest(); label("BEKÜLDÖM").performClick(); idle()
        assertEquals(Phase.ROUND_OVER, game().phase)
        assertEquals(0, open())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun explainsWhySpeechFails() {
        start(); newGame()
        one<HubButton>().performClick(); idle(9); idle(9); idle(9)
        assertTrue(message().contains("nem válaszol"))
        press(android.app.AlertDialog.BUTTON_NEGATIVE); assertEquals(0, open())
        shadowOf(a.application).denyPermissions(mic)
        one<HubButton>().performClick(); idle()
        assertEquals(mic, shadowOf(a).lastRequestedPermission.requestedPermissions.single())
        a.onRequestPermissionsResult(1, arrayOf(), intArrayOf()); assertEquals(0, open())
        a.onRequestPermissionsResult(1, arrayOf(mic), intArrayOf(-1)); idle()
        assertTrue(message().contains("kell a mikrofon"))
    }

    /** A képernyő házigazda, a vendég egy másik valódi iroh-végpont. */
    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun hostsSharedGame() {
        Session.bind = { Endpoint.bind(it.copy(preset = presetMinimal(), relayMode = RelayMode.disabled())) }
        start()
        (views().first { it is android.widget.EditText } as TextView).text = "Dóra"
        label("JÁTÉK INDÍTÁSA").performClick()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main + kotlinx.coroutines.SupervisorJob())
        fun until(what: String, ok: () -> Boolean) {
            for (i in 0 until 400) { if (ok()) return; shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(30) }
            fail("Nem teljesült: $what")
        }
        val h = a.table as Host
        until("jegy") { h.ticket != null }
        val g = Guest(scope, "Gergő", h.ticket!!, null, {}, Timing(), Session.bind!!).also { it.start() }
        until("belépett") { g.names.size == 2 }
        idle(); shot("net-1-lobby")
        // A QR-kód tényleg visszaolvasható.
        val px = android.graphics.BitmapFactory.decodeFile("build/screens/net-1-lobby.png")
        val read = scan(px)
        assertEquals(h.ticket, Guest.parse(read!!))
        label("INDÍTÁS").performClick(); until("indul") { g.snap != null }
        label("PÖRGET").performClick(); until("megállt") { h.snap!!.spin == null && h.snap!!.message.isNotEmpty() && h.snap!!.rev > 2 }
        shot("net-2-game")
        while (h.snap!!.current == 0) {
            if (h.snap!!.phase == Phase.CONSONANT) h.pick(h.snap!!.pickable.first { c -> !h.game!!.puzzle.text.uppercase().contains(c) }) else h.spin()
            until("lépés") { h.snap!!.spin == null }
        }
        idle(); shot("net-3-waiting"); label("Gergő JÖN")
        g.leave(); until("kiesett") { !h.online[1] }
        idle(); shot("net-4-absent"); label("KIHAGYOM").performClick(); idle()
        assertEquals(0, h.snap!!.current)
        a.onBackPressed(); label("KILÉPÉS A KÖZÖS JÁTÉKBÓL").performClick(); press(android.app.AlertDialog.BUTTON_POSITIVE)
        assertNull(Session.net); label("JÁTÉK INDÍTÁSA")
        Session.bind = null
    }

    /** A kerék megállása és a betűk feloldása közt nem lehet érezhető várakozás, gyorsított rendszeranimációnál sem. */
    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun lettersUnlockWhenWheelStops() {
        val scale = android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType)
        for (f in listOf(1f, .5f, 0f)) try {
            ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            scale.invoke(null, f)
            start(); newGame()
            val angle = WheelView::class.java.getDeclaredField("angle").apply { isAccessible = true }
            label("PÖRGET").performClick()
            val from = SystemClock.uptimeMillis(); var moved = 0L; var last = -1f; var t = 0L
            while (a.table!!.snap!!.spin != null) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                t = SystemClock.uptimeMillis() - from
                val now = angle.getFloat(one<WheelView>())
                if (Math.abs(Math.IEEEremainder((now - last).toDouble(), 360.0)) > .3) moved = t
                last = now
            }
            println("WAIT skala=$f pörgés=$t ms, várakozás=${t - moved} ms")
            assertTrue("pörgés $t ms", t in 2000..4500)
            assertTrue("várakozás ${t - moved} ms", t - moved <= 250)
        } finally { scale.invoke(null, 1f); ShadowChoreographer.setPaused(false) }
    }

    /** A QR-olvasó képernyője minden hozzá szükséges könyvtárral elindul. */
    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun scannerOpens() {
        start(); shadowOf(a.application).grantPermissions(android.Manifest.permission.CAMERA)
        Robolectric.buildActivity(com.journeyapps.barcodescanner.CaptureActivity::class.java).setup().pause().stop().destroy()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun asksForEveryPermission() {
        network = false; start()
        fun asked() = shadowOf(a).lastRequestedPermission.requestedPermissions.single()
        fun answer(p: String, ok: Boolean) { a.onRequestPermissionsResult(1, arrayOf(p), intArrayOf(if (ok) 0 else -1)); idle() }
        val net = android.Manifest.permission.INTERNET; val cam = android.Manifest.permission.CAMERA
        label("JÁTÉK INDÍTÁSA").performClick(); idle()
        assertEquals(net, asked()); assertNull(Session.net)
        answer(net, false); assertTrue(message().contains("hálózaton")); assertNull(Session.net)
        press(android.app.AlertDialog.BUTTON_POSITIVE)
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(a).nextStartedActivity.action)
        label("CSATLAKOZÁS").performClick(); idle(); network = true; answer(net, true)
        label("QR-KÓD BEOLVASÁSA").performClick(); idle()
        assertEquals(cam, asked()); answer(cam, false); assertTrue(message().contains("kamera"))
        press(android.app.AlertDialog.BUTTON_NEGATIVE)
        shadowOf(a.application).grantPermissions(cam)
        label("QR-KÓD BEOLVASÁSA").performClick(); idle()
        val scan = shadowOf(a).nextStartedActivityForResult.intent
        assertEquals("com.journeyapps.barcodescanner.CaptureActivity", scan.component!!.className)
        // Idegen kódra érthető hibát ad.
        shadowOf(a).receiveResult(scan, android.app.Activity.RESULT_OK, android.content.Intent().putExtra("SCAN_RESULT", "https://example.com"))
        idle(); assertTrue(message().contains("nem egy Szerencsekerék"))
    }

    /** GrapheneOS: van telepített felismerő, de nincs alapértelmezett (5-ös hiba). */
    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun triesInstalledRecognizerWhenDefaultFails() {
        start(); newGame()
        fun latest() = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
        one<HubButton>().performClick(); idle()
        val first = latest()
        listener(first).onError(SpeechRecognizer.ERROR_CLIENT); idle()
        assertNotSame(first, latest()); assertEquals(1, open()); assertTrue(message().contains("Másik felismerő"))
        listener(latest()).onResults(Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(game().puzzle.text)) }); idle()
        press(android.app.AlertDialog.BUTTON_POSITIVE)
        assertEquals(Phase.ROUND_OVER, game().phase); assertEquals(0, open())
        label("KÖVETKEZŐ KÖR").performClick(); idle()
        one<HubButton>().performClick(); idle()
        repeat(3) { listener(latest()).onError(SpeechRecognizer.ERROR_CLIENT); idle() }
        assertTrue(message(), message().contains("Egyik beszédfelismerő sem") && message().contains("nem indítható (5)"))
        assertEquals(1, open())
    }

    /** A képernyő vendég, és a házigazda nyer: a vesztesnél is magától jön a díjátadó, mozgó konfettivel. */
    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun prizeOpensByItselfForLoserToo() {
        val scale = android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType)
        scale.invoke(null, 0f)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main + kotlinx.coroutines.SupervisorJob())
        fun until(what: String, ok: () -> Boolean) {
            for (i in 0 until 600) { if (ok()) return; shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(20) }
            fail("Nem teljesült: $what")
        }
        try {
            ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            val bind: Bind = { Endpoint.bind(it.copy(preset = presetMinimal(), relayMode = RelayMode.disabled())) }
            Session.bind = bind
            val h = Host(scope, "Dóra", null, {}, Timing(), bind, 200).also { it.start() }
            until("jegy") { h.ticket != null }
            start(); label("CSATLAKOZÁS").performClick(); idle()
            (views().first { it is android.widget.EditText } as TextView).text = h.ticket
            label("CSATLAKOZOM").performClick()
            until("belépett") { h.names.size == 2 }
            h.deal(); until("indul") { a.table!!.snap != null }
            while (h.game!!.phase != Phase.GAME_OVER) {
                val g = h.game!!; val rev = h.snap!!.rev
                when {
                    g.phase == Phase.ROUND_OVER -> h.next()
                    g.current == 1 -> { until("szinkron") { a.table!!.snap!!.rev == rev }; a.table!!.let { if (g.phase == Phase.CONSONANT)
                        it.pick(CONSONANTS.first { c -> c !in g.guessed && c !in g.puzzle.text.uppercase() }) else it.solve("rossz") } }
                    g.phase == Phase.CONSONANT -> h.pick(CONSONANTS.first { it !in g.guessed && it in g.puzzle.text.uppercase() })
                    g.player.round > 0 -> h.solve(g.puzzle.text)
                    else -> h.spin()
                }
                until("lépés") { h.snap!!.rev > rev && h.snap!!.spin == null }
            }
            until("vége") { a.table!!.snap!!.phase == Phase.GAME_OVER }
            assertFalse(views().any { it is PrizeView })
            until("választás látszik") { views().any { it is PrizeView } }
            label("Dóra nyereményt választ…"); idle(); shot("net-5-waiting")
            // A vesztes nem választhat, sem a felületen, sem csalással.
            assertFalse((views().first { it is PrizeView }.parent as View).hasOnClickListeners())
            a.table!!.choosePrize(Prize.TIKO); idle(1); Thread.sleep(200); idle(1); assertNull(h.snap!!.prize)
            h.choosePrize(Prize.KERAVILL)
            until("díjátadó magától") { a.table!!.snap!!.prize == Prize.KERAVILL }
            idle(); shot("net-6-loser"); label("A választott főnyeremény:\nKeravill edények")
            label("Dóra nyert!")
            val t = PrizeView::class.java.getDeclaredField("t").apply { isAccessible = true }
            idle(1); val before = t.getFloat(one<PrizeView>()); idle(1)
            assertTrue("mozog a konfetti", t.getFloat(one<PrizeView>()) > before)
            // A visszavágó mindenkit visszavisz a játékba.
            label("VISSZAVÁGÓ").performClick(); until("visszavágó") { views().none { it is PrizeView } }
            h.leave(); until("vége") { Session.net == null }
        } finally { scale.invoke(null, 1f); ShadowChoreographer.setPaused(false); Session.bind = null; Session.net = null }
    }

    @Test fun drawsPrizes() {
        val s = 480; val b = Bitmap.createBitmap(s * 4, s * 2, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawColor(BG)
        Prize.entries.forEachIndexed { i, p ->
            c.save(); c.translate(i % 4 * s + s / 2f, i / 4 * s + s / 2f + 19); p.draw(Pen(c, s / 100f, 8f)); c.restore()
        }
        File("build/screens").mkdirs()
        File("build/screens/prizes.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-420dpi") fun solvesOnTheBoard() {
        start(); newGame()
        val g = game(); val text = g.puzzle.text.uppercase()
        g.spun(500); g.pick(CONSONANTS.first { it in text }); a.table!!.draft(null); idle()
        fun draft() = a.table!!.snap!!.draft
        val hidden = a.table!!.snap!!.text.indices.filter { a.table!!.snap!!.text[it] == '_' }
        fun bg() = (label("BEKÜLDÖM").parent.parent as View).background.let { (it as android.graphics.drawable.ColorDrawable).color }
        fun order() = views().filterIsInstance<TextView>().map { it.text.toString() }.filter { it.length == 1 && it[0] in ALPHABET }.joinToString("")
        assertEquals(ALPHABET.toSet(), (CONSONANTS + VOWELS).toSet()); assertEquals(35, ALPHABET.length)
        assertEquals(BG, bg()); assertEquals(CONSONANTS + VOWELS, order())
        label("BEÍROM").performClick(); idle(); assertEquals(ALPHABET, order())
        assertEquals(SOLVE_BG, bg()); assertTrue((CONSONANTS + VOWELS).all { label(it.toString()).isEnabled })
        assertFalse(label("BEKÜLDÖM").isEnabled); assertFalse(one<HubButton>().isEnabled)
        label("X").performClick(); label("Y").performClick(); idle()
        assertEquals('X', draft()!![hidden[0]]); assertEquals('Y', draft()!![hidden[1]])
        shot("type-1")
        label("⌫").performClick(); idle(); assertEquals('_', draft()!![hidden[1]])
        // Bökéssel vissza az első mezőre, és felülírás.
        val b = one<BoardView>(); val lines = wrapAt(g.puzzle.text)
        val row = lines.indexOfLast { it.first <= hidden[0] }
        val col = hidden[0] - lines[row].first + (BOARD_COLS - lines[row].second.length) / 2
        for (act in 0..1) b.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, act,
            (col + .5f) * b.width / BOARD_COLS, (row + (BOARD_ROWS - lines.size) / 2 + .5f) * b.height / BOARD_ROWS, 0))
        label("W").performClick(); idle(); assertEquals('W', draft()!![hidden[0]])
        // Mégse: büntetlenül vissza; a vissza gomb is ezt teszi.
        label("MÉGSE").performClick(); idle(); assertEquals(CONSONANTS + VOWELS, order()); assertNull(draft()); assertEquals(BG, bg()); assertEquals(0, g.current)
        label("BEÍROM").performClick(); a.onBackPressed(); idle(); assertNull(draft()); label("BEÍROM")
        // Rossz megfejtés: továbbadja a kört, és látszik, mi volt a tipp.
        label("BEÍROM").performClick(); hidden.forEach { _ -> label("X").performClick() }; idle()
        assertTrue(label("BEKÜLDÖM").isEnabled); label("BEKÜLDÖM").performClick(); idle()
        assertEquals(1, g.current); assertTrue(g.message.contains("Nem jó megfejtés: „")); assertEquals(BG, bg())
        // Jó megfejtés
        label("BEÍROM").performClick(); idle(); writeRest(); shot("type-2"); label("BEKÜLDÖM").performClick(); idle()
        assertEquals(Phase.ROUND_OVER, g.phase); assertEquals(BG, bg())
    }
}
