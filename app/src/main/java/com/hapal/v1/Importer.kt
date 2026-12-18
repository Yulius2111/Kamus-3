package com.hapal.v1
import android.content.*
import org.json.JSONArray
import java.io.File
import java.util.UUID

object Importer {
    // LXF = protobuf: root.1 = deck, deck.15 = card, card.4.2 = word, card.5.2 = sentence, card.5.4 = hint, card.8.2 = JPEG/WebP
    private fun parse(b: ByteArray): List<Pair<Int, ByteArray>> {
        var i = 0
        fun varint(): Long { var r = 0L; var s = 0; while (true) { val x = b[i++].toInt(); r = r or ((x and 127).toLong() shl s); if (x >= 0) return r; s += 7 } }
        val out = mutableListOf<Pair<Int, ByteArray>>()
        while (i < b.size) {
            val key = varint().toInt()
            when (key and 7) {
                0 -> varint()
                1 -> i += 8
                5 -> i += 4
                2 -> { val n = varint().toInt(); out.add((key ushr 3) to b.copyOfRange(i, i + n)); i += n }
                else -> error("File LXF tidak valid")
            }
        }
        return out
    }
    private fun ByteArray.sub(f: Int) = parse(this).firstOrNull { it.first == f }?.second
    private fun ByteArray.text(f: Int) = sub(f)?.toString(Charsets.UTF_8) ?: ""

    fun import(c: Context, data: ByteArray, name: String): Int {
        val db = Db(c)
        val sql = db.writableDatabase
        var n = 0
        fun add(word: String, sentence: String, hint: String, jpg: ByteArray? = null, folder: String = name.substringBeforeLast('.')) {
            if (word.isBlank()) return
            val img = jpg?.let { File(c.filesDir, "${UUID.randomUUID()}.${Images.ext(it)}").apply { writeBytes(it) }.path }
            db.save(null, ContentValues().apply {
                put("deck", folder); put("word", word.trim()); put("sentence", sentence.trim())
                put("hint", hint.ifBlank { "......" + word.trim().last() }); put("imagePath", img)
            })
            n++
        }
        sql.beginTransaction()
        try {
            when (name.substringAfterLast('.').lowercase()) {
                "json" -> JSONArray(data.toString(Charsets.UTF_8)).let { a ->
                    for (i in 0 until a.length()) a.getJSONObject(i).let { add(it.optString("word"), it.optString("sentence"), it.optString("hint")) }
                }
                "csv" -> csv(data.toString(Charsets.UTF_8).removePrefix("\uFEFF")).forEach {
                    if (!it[0].equals("word", true)) add(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "" })
                }
                else -> {
                    // folder bertingkat: field 3 = nama, 15 = kartu, 19 = subfolder
                    fun walk(folder: ByteArray, parent: String) {
                        val fields = parse(folder)
                        val own = (fields.firstOrNull { it.first == 3 }?.second?.toString(Charsets.UTF_8) ?: "")
                            .trim().trimStart('@').replace('/', '-').ifBlank { "Tanpa nama" }
                        val path = if (parent.isEmpty()) own else "$parent/$own"
                        for ((f, value) in fields) when (f) {
                            19 -> walk(value, path)
                            15 -> {
                                val q = value.sub(5)
                                val raw = value.sub(8)?.sub(2)
                                val start = raw?.let { r -> r.indices.firstOrNull { Images.isJpeg(r, it) || Images.isWebp(r, it) } }
                                add(value.sub(4)?.text(2) ?: "", q?.text(2) ?: "", q?.text(4) ?: "", start?.let { raw.copyOfRange(it, raw.size) }, path)
                            }
                        }
                    }
                    parse(data).filter { it.first == 1 }.forEach { walk(it.second, "") }
                }
            }
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
        return n
    }

    private fun csv(s: String): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>()
        val cell = StringBuilder(); var quoted = false; var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (quoted) {
                if (ch != '"') cell.append(ch) else if (s.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false
            } else when (ch) {
                '"' -> quoted = true
                ',' -> { row.add(cell.toString()); cell.clear() }
                '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf() }
                '\r' -> {}
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows
    }
}
