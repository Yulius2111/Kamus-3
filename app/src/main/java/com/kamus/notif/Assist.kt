package com.kamus.notif

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService

/** Daftar sebagai "Aplikasi asisten digital": geser dari pojok bawah membuka kolom ketik (ganti Gemini). */
class DictVoiceService : VoiceInteractionService()

class DictSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = DictSession(this)
}

class DictSession(ctx: Context) : VoiceInteractionSession(ctx) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        startAssistantActivity(Intent(context, InputActivity::class.java))
        finish()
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
