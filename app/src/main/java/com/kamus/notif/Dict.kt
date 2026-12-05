package com.kamus.notif

import android.content.Context
import java.util.TreeMap

data class Res(val title: String, val body: String, val plain: String = body, val found: Boolean = true)

class Dict private constructor(ctx: Context) {
    private val en = load(ctx, "en-id.tsv")
    private val id = load(ctx, "id-en.tsv")

    companion object {
        @Volatile
        private var inst: Dict? = null

        fun get(c: Context): Dict =
            inst ?: synchronized(this) {
                inst ?: Dict(c.applicationContext).also { inst = it }
            }
    }

    private fun load(ctx: Context, name: String): TreeMap<String, String> {
        val m = TreeMap<String, String>()
        try {
            ctx.assets.open(name).bufferedReader().useLines { lines ->
                for (l in lines) {
                    if (l.isBlank() || l.startsWith("#")) continue
                    val i = l.indexOf('\t')
                    if (i <= 0) continue
                    val k = l.substring(0, i).trim().lowercase()
                    val v = l.substring(i + 1).trim().replace("\\n", "\n")
                    if (k.isNotEmpty()) m.merge(k, v) { a, b -> "$a; $b" }
                }
            }
        } catch (ignored: Exception) {
        }
        return m
    }

    fun lookup(raw: String): Res {
        val q = raw.trim().lowercase().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return Res("Kamus", "Ketik kata lalu tekan Enter")

        single(q)?.let { return it }

        if (' ' in q) {
            val words = q.split(' ').filter { it.isNotEmpty() }
            val lines = words.map { w ->
                single(w)?.let { "${it.title}\n${it.body}" } ?: "$w: (tidak ditemukan)"
            }
            val plain = words.joinToString(" · ") { w -> single(w)?.plain ?: w }
            return Res(q, lines.joinToString("\n\n"), plain, words.all { single(it) != null })
        }

        val sug = (en.subMap(q, q + '￿').keys.take(4) +
                id.subMap(q, q + '￿').keys.take(4)).distinct()
        return Res(
            "\"$q\" tidak ditemukan",
            if (sug.isEmpty()) "Tidak ada saran." else "Mungkin maksud: " + sug.joinToString(", "),
            found = false
        )
    }

    /** Tebak bahasa input dari kamus offline: "en", "id", atau null (tidak yakin). */
    fun detect(raw: String): String? {
        val words = raw.trim().lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val e = words.count { en.containsKey(it) }
        val i = words.count { id.containsKey(it) }
        return when {
            e > i -> "en"
            i > e -> "id"
            else -> null
        }
    }

    private fun single(q: String): Res? {
        val e = find(en, q, true)
        val i = find(id, q, false)
        return when {
            e != null && i != null -> Res(
                q,
                "EN→ID  ${e.first}: ${e.second}\nID→EN  ${i.first}: ${i.second}",
                "${e.second} | ${i.second}"
            )
            e != null -> Res("${e.first}  (EN → ID)", e.second)
            i != null -> Res("${i.first}  (ID → EN)", i.second)
            else -> null
        }
    }

    private fun find(map: TreeMap<String, String>, q: String, isEn: Boolean): Pair<String, String>? {
        map[q]?.let { return q to it }
        for (c in stems(q, isEn)) {
            if (c.length < 2) continue
            map[c]?.let { return c to it }
        }
        return null
    }

    private fun stems(w: String, isEn: Boolean): List<String> {
        val out = LinkedHashSet<String>()
        if (isEn) {
            if (w.endsWith("ies")) out.add(w.dropLast(3) + "y")
            if (w.endsWith("es")) out.add(w.dropLast(2))
            if (w.endsWith("s")) out.add(w.dropLast(1))
            if (w.endsWith("ing")) {
                val b = w.dropLast(3)
                out.add(b); out.add(b + "e")
                if (b.length > 2 && b.last() == b[b.length - 2]) out.add(b.dropLast(1))
            }
            if (w.endsWith("ed")) {
                val b = w.dropLast(2)
                out.add(b); out.add(w.dropLast(1))
                if (b.length > 2 && b.last() == b[b.length - 2]) out.add(b.dropLast(1))
                if (w.endsWith("ied")) out.add(w.dropLast(3) + "y")
            }
            if (w.endsWith("ly")) out.add(w.dropLast(2))
            if (w.endsWith("er")) out.add(w.dropLast(2))
        } else {
            val suffixes = listOf("", "kan", "i", "an", "nya", "lah", "kah")
            val prefixes = listOf(
                "", "me", "mem", "men", "meng", "meny", "di", "ber", "ter",
                "pe", "pem", "pen", "peng", "per", "se", "ke"
            )
            for (s in suffixes) {
                if (s.isNotEmpty() && !w.endsWith(s)) continue
                val noSuf = w.dropLast(s.length)
                for (p in prefixes) {
                    if (p.isNotEmpty() && !noSuf.startsWith(p)) continue
                    val base = noSuf.drop(p.length)
                    if (base.isEmpty()) continue
                    out.add(base)
                    if (p == "meny" || p == "peny") out.add("s$base")
                    if (p == "meng" || p == "peng") out.add("k$base")
                    if (p == "men" || p == "pen") out.add("t$base")
                    if (p == "mem" || p == "pem") out.add("p$base")
                }
            }
            out.remove(w)
        }
        return out.toList()
    }
}
