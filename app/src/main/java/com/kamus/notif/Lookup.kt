package com.kamus.notif

import android.content.Context

/** Terjemahkan satu masukan memakai sumber terpilih (ML Kit atau Google), tampilkan sebagai toast. */
object Lookup {
    /** from = "en" (ke Indonesia) atau "id" (ke Inggris), sesuai tombol Eng/Ind. */
    fun run(app: Context, q: String, from: String) {
        val st = Prefs.load(app)
        val online = st.source == 1
        val name = if (online) "Google" else "ML Kit"

        if (online) Toaster.show(app, "…")
        try {
            val t = (if (online) Google.translate(q, from) else MlKit.translate(q, from)).trim()
            if (t.isEmpty()) throw Exception("$name: kosong")

            var msg = if (st.showTitle) q + "\n" + t else t
            if (st.showSource) msg += "\nvia $name"
            Toaster.show(app, msg.take(500), underline = st.underline && online)

            // setiap berhasil diterjemahkan -> masuk "Kata saya" beserta sumbernya
            if (!t.equals(q, ignoreCase = true)) History.add(app, q, t, name)
        } catch (e: Exception) {
            Toaster.show(app, (e.message ?: "Gagal").take(200))
        }
    }
}
