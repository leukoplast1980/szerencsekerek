package com.extrowerk.szerencsekerek

import java.util.concurrent.Executors
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

/** Rövid játékhangok; ha a gépen nincs hangkimenet, csendben marad. */
class Sounds {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "hang").apply { isDaemon = true } }
    private val clips = HashMap<Sound, Clip>()

    init { Sound.entries.forEach { s -> run { load(s) } } }

    private fun run(block: () -> Unit) { thread.execute { runCatching(block) } }
    private fun load(s: Sound): Clip = clips.getOrPut(s) {
        AudioSystem.getClip().apply { open(AudioSystem.getAudioInputStream(Sounds::class.java.getResource("/${s.file}.wav"))) }
    }

    fun play(s: Sound) = run { load(s).apply { stop(); framePosition = 0; start() } }
}
