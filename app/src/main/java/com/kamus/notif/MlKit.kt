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
import java.io.File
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

    /** Hanya dari thread latar (memblokir). Tidak mengunduh model sendiri. */
    fun translate(q: String, from: String?): String {
        fun run(src: String, dst: String): String = try {
            Tasks.await(translator(src, dst).translate(q), 20, TimeUnit.SECONDS)
        } catch (e: Exception) {
            throw Exception("ML Kit: model belum diunduh?")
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

    // ---------- pemanasan ----------

    private val warmed = HashSet<String>()

    /** Muat model ke memori dengan terjemahan kosong-kosongan. Memblokir: panggil dari thread latar. */
    fun warmUp() {
        for ((a, b) in listOf(EN to ID, ID to EN)) {
            val key = "$a>$b"
            val done = synchronized(warmed) { key in warmed }
            if (done) continue
            try {
                Tasks.await(translator(a, b).translate("hi"), 40, TimeUnit.SECONDS)
                synchronized(warmed) { warmed.add(key) }
            } catch (ignored: Exception) {
                // model belum diunduh: dicoba lagi di pemanasan berikutnya
            }
        }
    }

    // ---------- pengelolaan model (callback di main thread) ----------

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

    // ---------- ukuran di penyimpanan ----------

    private fun modelFiles(ctx: Context): List<File> {
        val out = ArrayList<File>()
        for (root in listOf(ctx.noBackupFilesDir, ctx.filesDir, ctx.cacheDir)) {
            root.walkTopDown().filter { it.isFile }.forEach { f ->
                val p = f.path.lowercase()
                if ("translate" in p || "mlkit" in p) out.add(f)
            }
        }
        return out
    }

    /** Ukuran model satu bahasa (byte); 0 kalau tidak bisa dipastikan. */
    fun sizeOf(ctx: Context, lang: String): Long {
        val l = lang.lowercase()
        return modelFiles(ctx).filter { f ->
            f.path.lowercase().split('/').any { it == l || it.startsWith("$l-") || it.startsWith("${l}_") || it.endsWith("_$l") }
        }.sumOf { it.length() }
    }

    /** Total semua berkas model ML Kit (byte). */
    fun totalSize(ctx: Context): Long = modelFiles(ctx).sumOf { it.length() }

    // ---------- cache ----------

    private fun isModel(f: File): Boolean {
        val p = f.path.lowercase()
        return "translate" in p || "mlkit" in p
    }

    private fun cacheRoots(ctx: Context) = listOfNotNull(ctx.cacheDir, ctx.externalCacheDir)

    /** Ukuran cache (byte), tidak termasuk berkas model. */
    fun cacheSize(ctx: Context): Long =
        cacheRoots(ctx).sumOf { r -> r.walkTopDown().filter { it.isFile && !isModel(it) }.sumOf { it.length() } }

    /** Hapus isi cache, berkas model tidak disentuh. */
    fun clearCache(ctx: Context) {
        for (r in cacheRoots(ctx)) r.walkTopDown().filter { it.isFile && !isModel(it) }.forEach { it.delete() }
    }
}
