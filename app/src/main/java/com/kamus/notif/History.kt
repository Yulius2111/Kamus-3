package com.kamus.notif

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Entry(
    val word: String,
    val meaning: String,
    val source: String,
    val ts: Long,
    val count: Int
)

/** Daftar kata yang pernah diterjemahkan, disimpan di file JSON dalam app. */
object History {
    private const val FILE = "history.json"
    private const val MAX = 5000

    @Synchronized
    fun load(c: Context): MutableList<Entry> {
        val f = File(c.filesDir, FILE)
        if (!f.exists()) return ArrayList()
        return try {
            val a = JSONArray(f.readText())
            val out = ArrayList<Entry>(a.length())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(
                    Entry(
                        o.getString("w"), o.optString("t"), o.optString("s"),
                        o.optLong("ts"), o.optInt("n", 1)
                    )
                )
            }
            out
        } catch (ignored: Exception) {
            ArrayList()
        }
    }

    private fun write(c: Context, list: List<Entry>) {
        val a = JSONArray()
        for (e in list) {
            a.put(
                JSONObject().put("w", e.word).put("t", e.meaning).put("s", e.source)
                    .put("ts", e.ts).put("n", e.count)
            )
        }
        File(c.filesDir, FILE).writeText(a.toString())
    }

    @Synchronized
    fun add(c: Context, word: String, meaning: String, source: String) {
        val w = word.trim()
        if (w.isEmpty()) return
        val list = load(c)
        val i = list.indexOfFirst { it.word.equals(w, ignoreCase = true) }
        val old = if (i >= 0) list.removeAt(i) else null
        list.add(0, Entry(w, meaning.take(300), source, System.currentTimeMillis(), (old?.count ?: 0) + 1))
        while (list.size > MAX) list.removeAt(list.size - 1)
        write(c, list)
    }

    @Synchronized
    fun remove(c: Context, word: String) {
        val list = load(c)
        list.removeAll { it.word.equals(word, ignoreCase = true) }
        write(c, list)
    }

    @Synchronized
    fun clear(c: Context) {
        File(c.filesDir, FILE).delete()
    }
}
