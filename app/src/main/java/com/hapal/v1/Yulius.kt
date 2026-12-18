package com.hapal.v1
import android.content.ContentValues
import android.content.Context
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.*
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// Format Yulius (.yulius) = file ZIP (ganti nama jadi .zip untuk membukanya) berisi dua kelompok:
//   text/cards.json    : format, version, app, exportedAt, cards[] (deck, word, sentence, hint, box, next, later, trend, alias, image)
//   text/settings.json : semua pengaturan (mode, deck aktif, API key & model Gemini, dll) dengan tipe tiap nilai
//   images/NNNNN.webp  : gambar kartu, dirujuk dari field "image" di cards.json
// File .yulius versi lama (satu file JSON, gambar base64) masih bisa diimport.
object Yulius {
    const val EXT = "yulius"
    private const val VERSION = 2

    class Result(val added: Int, val updated: Int, val settings: Int)

    fun export(c: Context, out: OutputStream): Int {
        val cards = Db(c).query()
        val trend = c.getSharedPreferences("trend", 0)
        val alias = c.getSharedPreferences("alias", 0)
        val zip = ZipOutputStream(BufferedOutputStream(out, 1 shl 16))
        zip.setLevel(Deflater.DEFAULT_COMPRESSION)

        fun json(name: String, body: (JsonWriter) -> Unit) {
            zip.putNextEntry(ZipEntry(name))
            val w = JsonWriter(OutputStreamWriter(zip, Charsets.UTF_8))
            w.setIndent(" ")
            body(w)
            w.flush()                       // tutup entri saja; JsonWriter tidak ditutup supaya zip tetap terbuka
            zip.closeEntry()
        }

        json("text/settings.json") { w ->
            w.beginObject().name("settings").beginObject()
            for ((k, v) in c.getSharedPreferences("settings", 0).all) {
                w.name(k).beginObject()
                when (v) {
                    is Boolean -> w.name("t").value("b").name("v").value(v)
                    is Int -> w.name("t").value("i").name("v").value(v.toLong())
                    is Long -> w.name("t").value("l").name("v").value(v)
                    is Float -> w.name("t").value("f").name("v").value(v.toDouble())
                    is Set<*> -> { w.name("t").value("ss").name("v").beginArray(); v.forEach { w.value(it.toString()) }; w.endArray() }
                    else -> w.name("t").value("s").name("v").value(v?.toString() ?: "")
                }
                w.endObject()
            }
            w.endObject().endObject()
        }

        val images = ArrayList<Pair<String, File>>()
        json("text/cards.json") { w ->
            w.beginObject()
            w.name("format").value("yulius").name("version").value(VERSION.toLong())
            w.name("app").value("Hapal v1").name("exportedAt").value(System.currentTimeMillis())
            w.name("cards").beginArray()
            for (k in cards) {
                w.beginObject()
                w.name("deck").value(k.deck).name("word").value(k.word).name("sentence").value(k.sentence).name("hint").value(k.hint)
                w.name("box").value(k.box.toLong()).name("next").value(k.next).name("later").value(k.later)
                if (k.box != 0) w.name("trend").value(trend.getInt("${k.id}", 0).toLong())
                val al = alias.getStringSet("${k.id}", null)
                if (!al.isNullOrEmpty()) { w.name("alias").beginArray(); al.forEach { w.value(it) }; w.endArray() }
                val img = k.image?.let { File(it) }
                if (img != null && img.exists()) {
                    val n = "images/%05d.webp".format(k.id)
                    images.add(n to img)
                    w.name("image").value(n)
                }
                w.endObject()
            }
            w.endArray().endObject()
        }

        zip.setLevel(Deflater.NO_COMPRESSION)     // gambar sudah terkompres
        for ((n, f) in images) { zip.putNextEntry(ZipEntry(n)); zip.write(Images.toWebp(f.readBytes())); zip.closeEntry() }
        zip.finish(); zip.flush()
        return cards.size
    }

    // Menggabungkan: kartu yang sama (deck + kata + kalimat) hanya diperbarui progresnya, selain itu ditambahkan.
    // Aman dipakai berulang; pengaturan dan token di file menimpa yang ada di HP.
    fun import(c: Context, input: InputStream): Result {
        val src = BufferedInputStream(input, 1 shl 16)
        src.mark(4)
        val zipped = src.read() == 'P'.code && src.read() == 'K'.code
        src.reset()
        val tmp = File(c.cacheDir, "yulius_import_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            if (!zipped) {
                // format lama: satu JSON dengan gambar base64
                File(tmp, "text").mkdirs()
                File(tmp, "text/cards.json").outputStream().use { src.copyTo(it) }
            } else {
                File(tmp, "text").mkdirs(); File(tmp, "images").mkdirs()
                ZipInputStream(src).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (e.isDirectory) continue
                        val folder = when { e.name.startsWith("text/") -> "text"; e.name.startsWith("images/") -> "images"; else -> continue }
                        File(tmp, "$folder/${File(e.name).name}").outputStream().use { z.copyTo(it) }   // hanya nama berkas: aman dari path berbahaya
                    }
                }
            }
            val cardsFile = File(tmp, "text/cards.json")
            if (!cardsFile.exists()) error("Bukan file Yulius (text/cards.json tidak ada)")
            return merge(c, tmp, cardsFile)
        } finally { tmp.deleteRecursively() }
    }

    private fun merge(c: Context, tmp: File, cardsFile: File): Result {
        val db = Db(c)
        val known = HashMap<String, Card>()
        db.query().forEach { known["${it.deck}\u0000${it.word}\u0000${it.sentence}"] = it }
        val trend = c.getSharedPreferences("trend", 0).edit()
        val alias = c.getSharedPreferences("alias", 0)
        val aliasEd = alias.edit()
        val st = c.getSharedPreferences("settings", 0).edit()
        var added = 0; var updated = 0; var nSettings = 0
        var formatOk = false

        fun image(ref: String): ByteArray? =
            if (ref.startsWith("images/")) File(tmp, "images/${File(ref).name}").takeIf { it.exists() }?.readBytes()
            else if (ref.isEmpty()) null else Base64.decode(ref, Base64.DEFAULT)      // format lama: base64

        // satu dokumen JSON; kunci level atas: format, version, settings, voiceLog, cards (boleh sebagian)
        fun doc(f: File) {
            val r = JsonReader(BufferedReader(InputStreamReader(f.inputStream(), Charsets.UTF_8), 1 shl 16))
            r.use {
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "format" -> { if (r.nextString() != "yulius") error("Bukan file Yulius"); formatOk = true }
                    "version" -> if (r.nextInt() > VERSION) error("Versi file lebih baru, perbarui aplikasi dulu")
                    "settings" -> {
                        r.beginObject()
                        while (r.hasNext()) {
                            val key = r.nextName()
                            var t = "s"; var bool = false; var num = 0.0; var long = 0L; var str = ""; var set: Set<String> = emptySet()
                            r.beginObject()
                            while (r.hasNext()) when (r.nextName()) {
                                "t" -> t = r.nextString()
                                "v" -> when (r.peek()) {
                                    JsonToken.BEGIN_ARRAY -> { val l = ArrayList<String>(); r.beginArray(); while (r.hasNext()) l.add(r.nextString()); r.endArray(); set = l.toSet() }
                                    JsonToken.BOOLEAN -> bool = r.nextBoolean()
                                    JsonToken.NUMBER -> { val s = r.nextString(); num = s.toDoubleOrNull() ?: 0.0; long = s.toLongOrNull() ?: s.toDoubleOrNull()?.toLong() ?: 0L }
                                    else -> str = r.nextString()
                                }
                                else -> r.skipValue()
                            }
                            r.endObject()
                            when (t) {
                                "b" -> st.putBoolean(key, bool)
                                "i" -> st.putInt(key, long.toInt())
                                "l" -> st.putLong(key, long)
                                "f" -> st.putFloat(key, num.toFloat())
                                "ss" -> st.putStringSet(key, HashSet(set))
                                else -> st.putString(key, str)
                            }
                            nSettings++
                        }
                        r.endObject()
                    }
                    "voiceLog" -> r.skipValue()   // file lama: log suara sudah tidak dipakai
                    "cards" -> {
                        r.beginArray()
                        while (r.hasNext()) {
                            var deck = ""; var word = ""; var sentence = ""; var hint = ""
                            var box = 0; var next = 0L; var later = 0L; var tr = 0; var img: ByteArray? = null
                            val al = ArrayList<String>()
                            r.beginObject()
                            while (r.hasNext()) when (r.nextName()) {
                                "deck" -> deck = r.nextString()
                                "word" -> word = r.nextString()
                                "sentence" -> sentence = r.nextString()
                                "hint" -> hint = r.nextString()
                                "box" -> box = r.nextInt()
                                "next" -> next = r.nextLong()
                                "later" -> later = r.nextLong()
                                "trend" -> tr = r.nextInt()
                                "alias" -> { r.beginArray(); while (r.hasNext()) al.add(r.nextString()); r.endArray() }
                                "image" -> img = image(r.nextString())
                                else -> r.skipValue()
                            }
                            r.endObject()
                            if (word.isBlank()) continue
                            val key = "$deck\u0000$word\u0000$sentence"
                            val old = known[key]
                            val v = ContentValues().apply { put("box", box); put("nextReviewTimestamp", next); put("later", later) }
                            fun file() = File(c.filesDir, "${UUID.randomUUID()}.${Images.ext(img!!)}").apply { writeBytes(img!!) }.path
                            val id: Long
                            if (old != null) {
                                if (img != null && (old.image == null || !File(old.image).exists())) v.put("imagePath", file())
                                id = db.save(old.id, v); updated++
                            } else {
                                v.put("deck", deck); v.put("word", word); v.put("sentence", sentence)
                                v.put("hint", hint.ifBlank { "......" + word.trim().last() })
                                if (img != null) v.put("imagePath", file())
                                id = db.save(null, v); added++
                                known[key] = Card(id, deck, word, sentence, hint, null, box, next, later)
                            }
                            if (box != 0) trend.putInt("$id", tr) else trend.remove("$id")
                            if (al.isNotEmpty()) aliasEd.putStringSet("$id", ((alias.getStringSet("$id", null) ?: emptySet()) + al).toHashSet())
                        }
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
                r.endObject()
            }
        }

        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            File(tmp, "text/settings.json").takeIf { it.exists() }?.let { doc(it) }
            doc(cardsFile)
            if (!formatOk) error("Bukan file Yulius")
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
        trend.commit(); aliasEd.commit(); st.commit()
        return Result(added, updated, nSettings)
    }
}
