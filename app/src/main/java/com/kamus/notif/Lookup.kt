package com.kamus.notif

import android.content.Context

enum class Origin { TYPED, COPIED }

/**
 * Mode: 0 Gidic saja, 1 online saja (Google → MyMemory), 2 gabungan (Gidic → online → ML Kit),
 * 3 ML Kit saja. Di mode 1, kalau online gagal dan "cadangan" aktif -> ML Kit lalu Gidic.
 */
object Lookup {
    fun run(app: Context, q: String, origin: Origin = Origin.TYPED) {
        val st = Prefs.load(app)
        val dict = Dict.get(app)
        val keep = (origin == Origin.COPIED && st.saveCopied) ||
                (origin == Origin.TYPED && st.saveTyped)

        fun save(meaning: String, source: String) {
            if (keep) History.add(app, q, meaning, source)
        }

        fun fmtOffline(r: Res) = if (st.showTitle) r.title + "\n" + r.body else r.plain
        fun online(withMl: Boolean): OnlineResult = Online.layered(
            app, q, dict.detect(q),
            Online.orders[st.order.coerceIn(0, Online.orders.size - 1)], withMl
        )

        fun showResult(r: OnlineResult) {
            var msg = if (st.showTitle) q + "\n" + r.text else r.text
            if (st.showSource) msg += "\nvia ${r.source}"
            Toaster.show(app, msg.take(500), underline = st.underline)
            save(r.text, r.source)
        }

        fun showOffline(r: Res) {
            Toaster.show(app, fmtOffline(r).take(500))
            if (r.found) save(r.plain, "Gidic")
        }

        when (st.mode) {
            1 -> {
                Toaster.show(app, "Mencari online…")
                try {
                    showResult(online(false))
                } catch (e: Exception) {
                    if (!st.fallback) {
                        Toaster.show(app, "Gagal online: ${e.message}".take(300))
                        return
                    }
                    try {
                        val t = MlKit.translate(app, q, dict.detect(q))
                        showResult(OnlineResult(t, "ML Kit", 0))
                    } catch (e2: Exception) {
                        val r = dict.lookup(q)
                        if (r.found) {
                            showOffline(r)
                        } else {
                            Toaster.show(
                                app,
                                "Gagal. Online: ${e.message?.take(60)}. ML Kit: ${e2.message?.take(60)}".take(300)
                            )
                        }
                    }
                }
            }
            2 -> {
                val r = dict.lookup(q)
                if (r.found) {
                    showOffline(r)
                } else {
                    Toaster.show(app, "Tidak ada di offline, mencari online…")
                    try {
                        showResult(online(true))
                    } catch (e: Exception) {
                        Toaster.show(app, (fmtOffline(r) + "\n(online gagal: ${e.message})").take(500))
                    }
                }
            }
            3 -> {
                try {
                    val t = MlKit.translate(app, q, dict.detect(q))
                    showResult(OnlineResult(t, "ML Kit", 0))
                } catch (e: Exception) {
                    Toaster.show(app, "Gagal: ${e.message}".take(300))
                }
            }
            else -> showOffline(dict.lookup(q))
        }
    }
}
