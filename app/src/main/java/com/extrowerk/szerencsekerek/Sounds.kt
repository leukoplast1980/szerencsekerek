package com.extrowerk.szerencsekerek

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** Rövid játékhangok, a médiahangerővel. */
class Sounds(context: Context) {
    val pool: SoundPool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = mapOf(
        Sound.BANKRUPT to pool.load(context, R.raw.csod, 1),
        Sound.SKIP to pool.load(context, R.raw.kimaradsz, 1),
        Sound.MISS to pool.load(context, R.raw.nincs, 1),
        Sound.HIT to pool.load(context, R.raw.van, 1),
        Sound.NEW to pool.load(context, R.raw.uj, 1),
        Sound.WIN to pool.load(context, R.raw.gyozelem, 1),
    )

    fun play(s: Sound) { pool.play(ids.getValue(s), 1f, 1f, 1, 0, 1f) }
    fun release() = pool.release()
}
