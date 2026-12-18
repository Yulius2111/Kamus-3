package com.hapal.v1
import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// Menyuarakan kata (bahasa Inggris) lewat mesin suara bawaan Android; jalan offline bila data suaranya sudah ada.
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, () -> Unit>? = null
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()

    // siapkan mesin suara lebih awal; inisialisasi pertama lambat (1-2 detik) dan dulu baru dimulai saat 🔊 diketuk
    fun warm(c: Context) {
        val app = c.applicationContext
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            synchronized(this) { if (tts == null) tts = TextToSpeech(app) { status -> onInit(status) } }
        }
    }

    // done dipanggil setelah selesai bicara (atau gagal); panggil say dari thread utama
    @Synchronized fun say(c: Context, text: String?, done: () -> Unit = {}) {
        val word = text?.trim().orEmpty()
        if (word.isEmpty()) { done(); return }
        if (tts == null) {
            pending = word to done
            tts = TextToSpeech(c.applicationContext) { status -> onInit(status) }
        } else if (ready) start(word, done) else pending = word to done
    }

    @Synchronized private fun onInit(status: Int) {
        val e = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            tts = null; ready = false
            pending?.second?.invoke(); pending = null
            return
        }
        if (e.setLanguage(Locale.US) < TextToSpeech.LANG_AVAILABLE) e.setLanguage(Locale.ENGLISH)
        e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { id?.let { callbacks.remove(it)?.invoke() } }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { id?.let { callbacks.remove(it)?.invoke() } }
        })
        ready = true
        pending?.let { start(it.first, it.second) }
        pending = null
    }

    private fun start(word: String, done: () -> Unit) {
        val id = "w${System.nanoTime()}"
        callbacks[id] = done
        if (tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) callbacks.remove(id)?.invoke()
    }
}
