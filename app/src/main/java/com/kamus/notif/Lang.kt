package com.kamus.notif

/** Tebakan bahasa ringan tanpa kamus: "en", "id", atau null (tidak yakin). */
object Lang {
    private val id = setOf(
        "yang", "dan", "di", "ke", "dari", "ini", "itu", "dengan", "untuk", "pada", "adalah",
        "saya", "aku", "kamu", "kami", "kita", "mereka", "dia", "tidak", "bukan", "akan", "sudah",
        "belum", "bisa", "ada", "atau", "juga", "karena", "jika", "kalau", "apa", "siapa", "mana",
        "bagaimana", "kenapa", "sangat", "lebih", "oleh", "dalam", "anak", "rumah", "makan",
        "minum", "tidur", "pergi", "datang", "baik", "besar", "kecil", "baru", "lama", "hari",
        "orang", "waktu", "air", "api", "tanah", "uang", "kerja", "jalan", "buku", "cinta",
        "selamat", "terima", "kasih", "pagi", "malam", "siang", "sore", "mencari", "melihat",
        "membuat", "berjalan", "belajar", "bermain", "teman", "ibu", "bapak", "kucing", "anjing"
    )
    private val en = setOf(
        "the", "and", "of", "to", "in", "is", "you", "that", "it", "was", "for", "on", "are",
        "with", "as", "his", "they", "be", "at", "one", "have", "this", "from", "or", "had", "by",
        "not", "but", "what", "all", "were", "we", "when", "your", "can", "there", "use", "an",
        "which", "she", "do", "how", "their", "if", "will", "up", "other", "about", "out", "many",
        "then", "them", "these", "so", "some", "her", "would", "make", "like", "him", "into",
        "time", "has", "look", "more", "write", "go", "see", "no", "way", "could", "people", "my",
        "than", "first", "water", "been", "call", "who", "now", "find", "long", "day", "get",
        "come", "made", "house", "eat", "drink", "sleep", "search", "child", "book", "love"
    )
    private val idEnd = listOf("kan", "nya", "lah", "kah")
    private val enEnd = listOf("tion", "ness", "ment", "ous", "ful", "able", "ity", "ally", "ing")

    fun detect(raw: String): String? {
        val words = raw.trim().lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        var e = words.count { it in en }
        var i = words.count { it in id }
        if (e == i) {
            for (w in words) {
                if (w.length < 5) continue
                if (idEnd.any { w.endsWith(it) }) i++
                else if (enEnd.any { w.endsWith(it) }) e++
            }
        }
        return when {
            e > i -> "en"
            i > e -> "id"
            else -> null
        }
    }
}
