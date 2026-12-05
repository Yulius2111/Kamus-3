package com.kamus.notif

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService

/**
 * Mendaftarkan app sebagai "Aplikasi asisten digital".
 * Setelah dipilih di Pengaturan, gestur geser dari pojok kiri/kanan bawah
 * (atau tahan tombol Home/power) membuka kamus, menggantikan Gemini.
 */
class DictVoiceService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        instance = this
    }

    override fun onShutdown() {
        if (instance === this) instance = null
        super.onShutdown()
    }

    companion object {
        @Volatile
        var instance: DictVoiceService? = null

        /** Minta sesi asisten (dengan data layar) supaya teks yang disorot bisa dibaca. */
        fun requestAssist(): Boolean {
            val s = instance ?: return false
            return try {
                s.showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST)
                true
            } catch (ignored: Exception) {
                false
            }
        }
    }
}

class DictSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = DictSession(this)
}

class DictSession(ctx: Context) : VoiceInteractionSession(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private var launched = false
    private val fallback = Runnable { launch(null) }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        launched = false
        val st = Prefs.load(context)
        if (st.clipEnabled && (showFlags and SHOW_WITH_ASSIST) != 0) {
            // tunggu sebentar data layar (untuk membaca teks yang disorot); kalau tidak datang, lanjut
            handler.postDelayed(fallback, 350)
        } else {
            launch(null)
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        if (launched) return
        handler.removeCallbacks(fallback)
        var sel: String? = null
        try {
            if (structure != null) {
                for (i in 0 until structure.windowNodeCount) {
                    sel = findSelection(structure.getWindowNodeAt(i).rootViewNode)
                    if (sel != null) break
                }
            }
        } catch (ignored: Exception) {
        }
        launch(sel?.takeIf { it.isNotBlank() })
    }

    private fun findSelection(n: AssistStructure.ViewNode): String? {
        val t = n.text
        val s = n.textSelectionStart
        val e = n.textSelectionEnd
        if (t != null && s >= 0 && e > s && e <= t.length) return t.subSequence(s, e).toString()
        for (i in 0 until n.childCount) {
            findSelection(n.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun launch(sel: String?) {
        if (launched) return
        launched = true
        val i = Intent(context, InputActivity::class.java)
        if (sel != null) i.putExtra("sel", sel.take(300))
        startAssistantActivity(i)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

/** Dibutuhkan sistem agar app muncul di daftar asisten; tidak dipakai. */
class StubRecognizer : RecognitionService() {
    override fun onStartListening(intent: Intent?, callback: Callback?) {
        callback?.error(android.speech.SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(callback: Callback?) {}
    override fun onStopListening(callback: Callback?) {}
}
