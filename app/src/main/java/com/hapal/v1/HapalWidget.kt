package com.hapal.v1
import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import kotlin.concurrent.thread

class HapalWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = render(c)

    override fun onReceive(c: Context, i: Intent) {
        super.onReceive(c, i)
        Speaker.warm(c)      // mesin suara disiapkan lebih awal supaya ketukan 🔊 tidak menunggu
        when (i.action) {
            "voice_stop" -> { val sv = VoiceService.instance; if (sv != null) sv.stopSession() else voiceUi(c, "idle"); return }
            "voice_forgive" -> { VoiceService.instance?.forgive(); return }
            "noop" -> return
            "tap_next" -> { VoiceService.instance?.tapNext(); return }
            "read_hint" -> { VoiceService.instance?.hint(); return }
            "cycle_mode" -> {
                // ketuk nomor box (pojok kanan atas): ganti mode berurutan pilihan ganda > ketik > baca kata > baca kalimat
                val pending = goAsync()
                thread {
                    try {
                        val st = c.getSharedPreferences("settings", 0)
                        val order = listOf("", "typing", "voice", "read")
                        val cur = listOf("read", "voice", "typing").firstOrNull { st.getBoolean(it, false) } ?: ""
                        val nxt = order[(order.indexOf(cur) + 1) % order.size]
                        st.edit().putBoolean("typing", nxt == "typing").putBoolean("voice", nxt == "voice").putBoolean("read", nxt == "read").commit()
                        val name = when (nxt) {
                            "typing" -> "Ketik di widget"
                            "voice" -> "Baca kata"
                            "read" -> "Baca kalimat"
                            else -> "Pilihan ganda"
                        }
                        Handler(Looper.getMainLooper()).post {
                            VoiceService.instance?.stopSession()
                            Toast.makeText(c, "Mode: $name", Toast.LENGTH_SHORT).show()
                        }
                        voiceSet(c, "idle")
                        render(c)
                    } finally { pending.finish() }
                }
                return
            }
            "speak" -> {
                // ucapkan kata yang benar; receiver ditahan sampai selesai bicara supaya proses tidak dimatikan
                val pending = goAsync()
                val once = AtomicBoolean(false)
                val fin = { if (once.compareAndSet(false, true)) { VoiceService.instance?.hold(false); pending.finish() } }
                val main = Handler(Looper.getMainLooper())
                // kata diambil dari cache (tanpa buka database) dan langsung diucapkan di thread utama, tanpa lompat thread
                val w = (c.getSharedPreferences("quiz", 0).getString("word", null) ?: current(c)?.word)?.split(',')?.firstOrNull()?.trim()
                // mikrofon dibisukan dulu, kalau tidak suara kata dari speaker terdengar mikrofon dan dihitung sebagai jawabanmu
                VoiceService.instance?.hold(true)
                Speaker.say(c, w) { fin() }
                main.postDelayed({ fin() }, 9000)
                return
            }
        }
        if ((i.action != "answer" && i.action != "forgot") || busy) return
        busy = true
        val pending = goAsync()
        thread {
            try { handle(c, i) } finally { busy = false; pending.finish() }
        }
    }

    private fun handle(c: Context, i: Intent) {
        val card = current(c) ?: return render(c)
        if (i.action == "forgot") {
            // sudah benar dan tinggal menunggu pindah soal: tombol menyerah diabaikan supaya tidak menurunkan box
            val sv = VoiceService.instance
            if (sv?.isWaiting() == true) return
            if (voiceOn(c)) { sv?.readAdvance(); voiceSet(c, if (sv != null) "rec" else "idle") }
            skip(c, card); next(c, card.id); return
        }
        val n = i.getIntExtra("n", 0)
        if (c.getSharedPreferences("quiz", 0).getString("o$n", "") != card.word) {
            wrong(c, card); render(c)
            paint(c, n, R.drawable.bad); Thread.sleep(600); paint(c, n, R.drawable.pill)
        } else {
            paint(c, n, R.drawable.ok); Thread.sleep(350)
            right(c, card); next(c, card.id)
        }
    }

    companion object {
        fun voiceOn(c: Context) = c.getSharedPreferences("settings", 0).let { it.getBoolean("voice", false) || it.getBoolean("read", false) }
        fun readOn(c: Context) = c.getSharedPreferences("settings", 0).getBoolean("read", false)

        // ketuk gambar/mic hijau untuk lanjut: hanya mode baca kalimat. Mode baca kata (tebak kata) lanjut otomatis setelah jeda di Pengaturan.
        fun tapNext(c: Context) = readOn(c)

        fun current(c: Context) = Db(c).get(c.getSharedPreferences("quiz", 0).getLong("id", -1))
        private fun missed(c: Context) = c.getSharedPreferences("quiz", 0).getBoolean("missed", false)
        private fun mark(c: Context, id: Long, v: Int) = c.getSharedPreferences("trend", 0).edit().putInt("$id", v).commit()
        // turun satu box, hanya sekali per soal
        private fun demote(c: Context, card: Card) {
            if (missed(c)) return
            val now = System.currentTimeMillis()
            Db(c).progress(card.id, maxOf(1, card.box - 1), now, now)
            mark(c, card.id, -1)
        }
        fun wrong(c: Context, card: Card) {
            demote(c, card)
            c.getSharedPreferences("quiz", 0).edit().putBoolean("missed", true).commit()
        }
        fun skip(c: Context, card: Card) {
            val now = System.currentTimeMillis()
            if (missed(c)) Db(c).progress(card.id, card.box, now, now) else demote(c, card)
        }
        // pengguna menyatakan ucapannya benar: batalkan status salah, lalu hitung benar dari box semula
        fun forgive(c: Context, card: Card) {
            c.getSharedPreferences("quiz", 0).edit().putBoolean("missed", false).commit()
            right(c, card)
        }
        fun right(c: Context, card: Card) {
            val now = System.currentTimeMillis()
            if (missed(c)) { Db(c).progress(card.id, card.box, now, now); return }
            val box = minOf(8, card.box + 1)
            val days = longArrayOf(0, 1, 2, 3, 7, 14, 30, 90, 0)[box]
            Db(c).progress(card.id, box, now + days * 86_400_000L, 0)
            mark(c, card.id, 1)
        }
        // satu animasi saja: soal baru muncul
        fun next(c: Context, skipId: Long) {
            load(c, skipId)
            render(c, true)
            Thread.sleep(400)
            render(c) // bersihkan perintah animasi agar tidak terulang di update berikutnya
        }
        // ganti soal dengan animasi, tapi `shown` dipanggil begitu soal baru tampil (tidak menunggu animasi selesai)
        fun nextAnim(c: Context, skipId: Long, shown: () -> Unit) {
            load(c, skipId)
            render(c, true)
            shown()
            Thread.sleep(400)
            render(c)
        }
        // ganti soal tanpa animasi/jeda (dipakai mode suara)
        fun nextFast(c: Context, skipId: Long) { load(c, skipId); render(c) }
        @Volatile private var busy = false

        private fun partial(c: Context, block: RemoteViews.() -> Unit) {
            val v = RemoteViews(c.packageName, R.layout.widget).apply(block)
            AppWidgetManager.getInstance(c).partiallyUpdateAppWidget(
                AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, HapalWidget::class.java)), v)
        }
        private fun paint(c: Context, n: Int, bg: Int) = partial(c) { setInt(OPTIONS[n], "setBackgroundResource", bg) }
        private val OPTIONS = intArrayOf(R.id.o0, R.id.o1, R.id.o2)

        private fun load(c: Context, skip: Long?) {
            val db = Db(c)
            val due = db.due()
            val card = due.firstOrNull { it.id != skip } ?: due.firstOrNull()
            val e = c.getSharedPreferences("quiz", 0).edit().clear()
            if (card != null) {
                // utamakan pengecoh yang akhirannya sama dengan petunjuk (mis. "....e"), kalau kurang pakai seadanya
                val end = card.hint.trim().takeLastWhile { it.isLetter() }
                val wrong = db.query().map { it.word }.distinct().filter { !it.equals(card.word, true) }.shuffled()
                    .sortedByDescending {
                        when {
                            end.isEmpty() -> 0
                            it.endsWith(end, true) -> 2
                            it.endsWith(end.takeLast(1), true) -> 1
                            else -> 0
                        }
                    }.take(2)
                e.putLong("id", card.id)
                e.putString("word", card.word)
                (wrong + card.word).shuffled().forEachIndexed { n, w -> e.putString("o$n", w) }
            }
            e.commit()
        }

        private fun click(c: Context, action: String, n: Int = 0): PendingIntent = PendingIntent.getBroadcast(
            c, action.hashCode() + n, Intent(c, HapalWidget::class.java).setAction(action).putExtra("n", n),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun number(n: Int, color: Int): Bitmap {
            // kanvas transparan lebih besar = area ketuk (ganti mode) lebih luas; angka tetap di pojok kanan atas, ukuran sama
            val out = Bitmap.createBitmap(180, 210, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 64f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
            t.style = Paint.Style.STROKE; t.strokeWidth = 10f; t.strokeJoin = Paint.Join.ROUND; t.color = Color.BLACK
            canvas.drawText("$n", 144f, 65f, t)
            t.style = Paint.Style.FILL; t.color = color
            canvas.drawText("$n", 144f, 65f, t)
            return out
        }

        @Volatile private var tPath: String? = null
        @Volatile private var tBmp: Bitmap? = null
        fun thumb(path: String): Bitmap? {
            if (path == tPath) tBmp?.let { return it }
            val r = thumbRaw(path)
            if (r != null) { tPath = path; tBmp = r }
            return r
        }
        private fun thumbRaw(path: String): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > 320) sample *= 2
            o.inSampleSize = sample
            o.inJustDecodeBounds = false
            val src = BitmapFactory.decodeFile(path, o) ?: return null
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val r = src.width / 12f
            Canvas(out).drawRoundRect(0f, 0f, src.width.toFloat(), src.height.toFloat(), r, r, paint)
            return out
        }

        // mic kecil + keterangan mode di sampingnya (ikon besar, tulisan setengah ukuran)
        private fun micLabel(label: String): CharSequence {
            val s = android.text.SpannableStringBuilder("🎤  $label")
            s.setSpan(android.text.style.RelativeSizeSpan(0.5f), 2, s.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return s
        }

        // tombol mode ketik/suara; dipakai render penuh dan update sebagian (tanpa kirim ulang gambar soal)
        private fun voiceViews(c: Context, v: RemoteViews): Boolean {
            val st = c.getSharedPreferences("settings", 0)
            val voice = voiceOn(c)
            val read = readOn(c)
            val typing = st.getBoolean("typing", false) || voice
            val vp = c.getSharedPreferences("voice", 0)
            var vs = if (voice) vp.getString("state", "idle") ?: "idle" else "idle"
            if (vs != "idle" && VoiceService.instance == null) vs = "idle"      // sesi sudah mati
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val newTask = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            v.setViewVisibility(R.id.typebox, if (typing) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.rec, if (voice && vs == "rec") View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.type, if (voice && vs == "rec") View.GONE else View.VISIBLE)
            v.setTextViewText(R.id.type, when {
                !voice -> "Ketik jawaban…"
                vs == "ok" || vs == "bad" -> vp.getString("text", "") ?: ""
                else -> micLabel(if (read) "Tebak kalimat" else "Tebak kata")
            })
            v.setTextViewTextSize(R.id.type, android.util.TypedValue.COMPLEX_UNIT_SP, if (voice && vs == "idle") 24f else 15f)
            v.setInt(R.id.type, "setBackgroundResource", when (vs) { "ok" -> R.drawable.ok; "bad" -> R.drawable.bad; else -> R.drawable.pill })
            v.setOnClickPendingIntent(R.id.typebox, when {
                !voice -> PendingIntent.getActivity(c, 100, Intent(c, TypeActivity::class.java).addFlags(newTask), flags)
                vs == "idle" -> PendingIntent.getActivity(c, 101, Intent(c, VoiceStartActivity::class.java).addFlags(newTask), flags)
                vs == "bad" -> click(c, "voice_forgive")
                vs == "ok" -> click(c, "tap_next")          // hijau: ketuk untuk lanjut
                else -> click(c, "voice_stop")
            })
            // mode baca kata & baca kalimat: tombol 💡 Hint (bawah tengah) selalu ada
            v.setViewVisibility(R.id.next, if (voice) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(R.id.next, click(c, "read_hint"))
            return typing
        }

        // tampilan tombol mode suara: idle / rec (animasi) / ok (hijau) / bad (merah)
        // simpan status saja (dipakai bila layar akan digambar ulang oleh pergantian soal)
        fun voiceSet(c: Context, state: String, text: String = "") {
            c.getSharedPreferences("voice", 0).edit().putString("state", state).putString("text", text).commit()
        }
        // ubah tombol saja, tanpa menggambar ulang gambar soal
        fun voiceUi(c: Context, state: String, text: String = "") {
            voiceSet(c, state, text)
            partial(c) { voiceViews(c, this) }
        }

        // muat ulang dari semua kartu di aplikasi
        fun refresh(c: Context) { load(c, null); render(c) }

        fun render(c: Context, animate: Boolean = false) {
            Speaker.warm(c)
            val p = c.getSharedPreferences("quiz", 0)
            val db = Db(c)
            var card = db.get(p.getLong("id", -1))
            // muat soal baru bila kosong atau soal lama sudah tidak jatuh tempo
            if (card == null || db.due().none { it.id == card?.id }) { load(c, null); card = db.get(p.getLong("id", -1)) }
            val v = RemoteViews(c.packageName, R.layout.widget)
            v.setViewVisibility(R.id.quiz, if (card == null) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.done, if (card == null) View.VISIBLE else View.GONE)
            if (card != null) {
                val bmp = card.image?.let { thumb(it) }
                if (bmp != null) v.setImageViewBitmap(R.id.img, bmp)
                v.setViewVisibility(R.id.img, if (bmp == null) View.INVISIBLE else View.VISIBLE)
                v.setTextViewText(R.id.sentence, card.sentence)
                v.setTextViewText(R.id.hint, card.hint)
                // hijau = terakhir naik, merah = terakhir turun, putih = kartu baru/reset
                val trend = if (card.box == 0) 0 else c.getSharedPreferences("trend", 0).getInt("${card.id}", 0)
                v.setImageViewBitmap(R.id.box, number(card.box, Color.parseColor(if (trend > 0) "#35C759" else if (trend < 0) "#FF3B30" else "#FFFFFF")))
                v.setTextViewText(R.id.count, "${db.due().size}")
                val typing = voiceViews(c, v)
                OPTIONS.forEachIndexed { n, id ->
                    val w = p.getString("o$n", null)
                    v.setViewVisibility(id, if (typing || w == null) View.GONE else View.VISIBLE)
                    // jawaban panjang berisi koma ditulis ke bawah supaya terlihat semua
                    val label = w ?: ""
                    v.setTextViewText(id, if (label.length > 11 && ',' in label)
                        label.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",\n") else label)
                    v.setInt(id, "setBackgroundResource", R.drawable.pill)
                    v.setOnClickPendingIntent(id, click(c, "answer", n))
                }
                v.setOnClickPendingIntent(R.id.img, click(c, "tap_next"))
                v.setOnClickPendingIntent(R.id.forgot, click(c, "forgot"))
                v.setOnClickPendingIntent(R.id.speak, click(c, "speak"))
                v.setOnClickPendingIntent(R.id.box, click(c, "cycle_mode"))   // nomor box = ganti mode
            }
            val m = AppWidgetManager.getInstance(c)
            if (animate) v.setDisplayedChild(R.id.flip, 0)
            m.updateAppWidget(ComponentName(c, HapalWidget::class.java), v)
        }
    }
}
