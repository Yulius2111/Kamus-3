package com.hapal.v1
import android.content.Context

// Pencocokan bentuk kata: make = made = making, see = seen, jump = jumps, you = your.
// Data: daftar lemma bahasa Inggris dari michmech/lemmatization-lists (lisensi ODbL 1.0),
// diunduh saat build ke assets/lemmatization-en.txt. Kalau file itu tidak ada, dipakai aturan akhiran sederhana.
object Lemma {
    @Volatile private var forms: HashMap<String, MutableList<String>>? = null   // bentuk -> daftar kata dasar

    // kelompok tambahan yang tidak ada di daftar lemma (kata ganti dan beberapa kata tak beraturan)
    private val groups = listOf(
        "you your yours", "i me my mine", "he him his", "she her hers", "we us our ours", "they them their theirs",
        "it its", "be am is are was were been being", "do does did done doing", "have has had having",
        "go goes went gone going", "make makes made making", "see sees saw seen seeing", "take takes took taken taking",
        "give gives gave given giving", "come comes came coming", "get gets got gotten getting", "know knows knew known knowing",
        "seek seeks sought seeking", "jump jumps jumped jumping"
    )
    private val extra: Map<String, String> = HashMap<String, String>().also { m ->
        for (g in groups) { val w = g.split(' '); for (x in w) m[x] = w[0] }
    }

    fun init(c: Context) {
        if (forms != null) return
        synchronized(this) {
            if (forms != null) return
            val m = HashMap<String, MutableList<String>>(100_000)
            try {
                c.applicationContext.assets.open("lemmatization-en.txt").bufferedReader().useLines { lines ->
                    for (raw in lines) {
                        val line = raw.removePrefix("\uFEFF")
                        val t = line.indexOf('\t')
                        if (t <= 0) continue
                        val lemma = line.substring(0, t).trim().lowercase()
                        val form = line.substring(t + 1).substringBefore('\t').trim().lowercase()
                        if (lemma.isEmpty() || form.isEmpty()) continue
                        val l = m.getOrPut(form) { ArrayList(1) }
                        if (lemma !in l) l.add(lemma)
                    }
                }
            } catch (_: Exception) {}
            forms = m
        }
    }

    // aturan akhiran, hanya dipakai untuk kata yang tidak ada di daftar
    private fun stems(x: String): List<String> {
        val out = ArrayList<String>()
        fun undouble(b: String) { if (b.length > 2 && b[b.length - 1] == b[b.length - 2]) out.add(b.dropLast(1)) }
        if (x.length > 4 && x.endsWith("ies")) out.add(x.dropLast(3) + "y")
        if (x.length > 3 && x.endsWith("es")) { out.add(x.dropLast(2)); out.add(x.dropLast(1)) }
        if (x.length > 3 && x.endsWith("s") && !x.endsWith("ss")) out.add(x.dropLast(1))
        if (x.length > 5 && x.endsWith("ing")) { val b = x.dropLast(3); out.add(b); out.add(b + "e"); undouble(b) }
        if (x.length > 4 && x.endsWith("ed")) { val b = x.dropLast(2); out.add(b); out.add(b + "e"); out.add(x.dropLast(1)); undouble(b) }
        return out
    }

    private fun keys(w: String): Set<String> {
        val x = w.lowercase()
        val s = HashSet<String>()
        s.add(x)
        forms?.get(x)?.let { s.addAll(it) }
        extra[x]?.let { s.add(it) }
        if (s.size == 1) s.addAll(stems(x))
        return s
    }

    private fun tokens(t: String) = Regex("[\\p{L}\\p{N}']+").findAll(t.lowercase().replace('’', '\'')).map { it.value }.toList()

    // true bila a dan b kata yang sama atau hanya beda bentuk (frasa: jumlah kata sama, tiap kata sebentuk)
    fun same(a: String, b: String): Boolean {
        val x = tokens(a); val y = tokens(b)
        if (x.isEmpty() || x.size != y.size) return false
        return x.indices.all { i -> x[i] == y[i] || keys(x[i]).any { it in keys(y[i]) } }
    }
}
