package com.kamus.notif

import android.content.Context

/** Terjemahkan satu masukan memakai sumber terpilih (ML Kit atau Google), tampilkan sebagai toast. */
object Lookup {
    // 60 hasil terakhir diingat (LRU): Done, hapus-ketik ulang, atau pindah Eng/Ind bolak-balik tampil seketika
    private val memo = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 60
    }

    private fun memoGet(k: String): String? = synchronized(memo) { memo[k] }
    private fun memoPut(k: String, v: String) = synchronized(memo) { memo[k] = v }

    /**
     * from = "en" (ke Indonesia) atau "id" (ke Inggris), sesuai tombol Eng/Ind.
     * live = true: dipanggil saat mengetik. Tidak masuk "Kata saya", galat diabaikan.
     * stillValid: dicek sebelum menampilkan, supaya hasil usang (ketikan sudah berubah) dibuang.
     */
    fun run(app: Context, q: String, from: String, live: Boolean = false, stillValid: () -> Boolean = { true }) {
        val st = Prefs.load(app)
        val online = st.source == 1
        val name = if (online) "Google" else "ML Kit"
        val key = "${st.source}|$from|${q.lowercase()}"

        try {
            val t = (memoGet(key) ?: (if (online) Google.translate(q, from) else MlKit.translate(q, from)).trim()
                .also { if (it.isNotEmpty()) memoPut(key, it) })
            if (t.isEmpty()) throw Exception("$name: kosong")
            if (!stillValid()) return

            var msg = if (st.showTitle) q + "\n" + t else t
            if (st.showSource) msg += "\nvia $name"
            Toaster.show(app, msg.take(500), underline = st.underline && online)

            // hanya hasil akhir (Done) yang masuk "Kata saya" beserta sumbernya
            if (!live && !t.equals(q, ignoreCase = true)) History.add(app, q, t, name)
        } catch (e: Exception) {
            if (!live) Toaster.show(app, (e.message ?: "Gagal").take(200))
        }
    }
}
