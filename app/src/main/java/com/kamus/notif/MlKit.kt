package com.kamus.notif

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

/** Google ML Kit On-Device Translation + pengelolaan model unduhan. */
object MlKit {
    val EN: String = TranslateLanguage.ENGLISH
    val ID: String = TranslateLanguage.INDONESIAN

    private val cache = HashMap<String, Translator>()

    private fun translator(src: String, dst: String): Translator = synchronized(cache) {
        cache.getOrPut("$src>$dst") {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(dst)
                    .build()
            )
        }
    }

    /** Hanya boleh dipanggil dari thread latar (memblokir). Tidak mengunduh model sendiri. */
    fun translate(ctx: Context, q: String, from: String?): String {
        if (!Prefs.load(ctx).mlEnabled) throw Exception("ML Kit dimatikan")

        fun run(src: String, dst: String): String = try {
            Tasks.await(translator(src, dst).translate(q), 20, TimeUnit.SECONDS)
        } catch (e: Exception) {
            val why = e.cause?.message ?: e.message ?: "gagal"
            throw Exception("ML Kit gagal (model belum diunduh?): ${why.take(80)}")
        }

        return when (from) {
            "id" -> run(ID, EN)
            "en" -> run(EN, ID)
            else -> {
                val a = run(EN, ID)
                if (a.equals(q.trim(), ignoreCase = true)) run(ID, EN) else a
            }
        }
    }

    // ---------- pengelolaan model (callback jalan di main thread) ----------

    private fun model(lang: String) = TranslateRemoteModel.Builder(lang).build()

    fun isDownloaded(lang: String, cb: (Boolean) -> Unit) {
        RemoteModelManager.getInstance().isModelDownloaded(model(lang))
            .addOnSuccessListener { cb(it) }
            .addOnFailureListener { cb(false) }
    }

    /** cb(null) = sukses, selain itu pesan error. */
    fun download(lang: String, wifiOnly: Boolean, cb: (String?) -> Unit) {
        val cond = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
        RemoteModelManager.getInstance().download(model(lang), cond)
            .addOnSuccessListener { cb(null) }
            .addOnFailureListener { cb(it.message ?: "gagal") }
    }

    fun delete(lang: String, cb: (String?) -> Unit) {
        RemoteModelManager.getInstance().deleteDownloadedModel(model(lang))
            .addOnSuccessListener { cb(null) }
            .addOnFailureListener { cb(it.message ?: "gagal") }
    }
}
