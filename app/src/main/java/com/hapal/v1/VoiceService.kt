package com.hapal.v1
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// Mode 3 tanpa pop-up: rekaman berjalan di layanan latar, tombol widget yang berubah (animasi saat merekam,
// hijau/merah saat menilai). Ketuk tombol = berhenti; ketuk saat merah = "tadi saya benar" (simpan alias).
class VoiceService : Service() {
    companion object {
        const val MODEL_DEFAULT = "gemini-transcribe-live-1"
        private val FALLBACKS = listOf("gemini-4-live", "gemini-3.5-transcribe-live")
        private const val VOCAB_CARDS = 6            // soal ke depan yang ikut jadi referensi
        private const val MAX_MISS_WORDS = 3         // ucapan lebih panjang dari ini dianggap obrolan, bukan jawaban
        private const val CHANNEL = "voice"
        @Volatile var instance: VoiceService? = null
    }

    private val ui = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    private val prefs by lazy { getSharedPreferences("settings", 0) }

    private var allWords: Set<String> = emptySet()
    private var vocabWords: Set<String> = emptySet()
    private var models = listOf(MODEL_DEFAULT)
    private var workingIdx = 0
    private var advancing = false
    private var consumed = 0
    private var lastToks: List<String> = emptyList()
    private var lastFinal = false
    private var lastId = -1L
    private val completed = HashSet<Long>()
    private var firstTry = 0
    private var afterMiss = 0
    private var skipped = 0
    private val missedIds = HashSet<Long>()
    private val wrongWords = LinkedHashSet<String>()
    private var heardWrong: String? = null
    private var wrongCard: Card? = null
    private var hinted = false                       // mode baca kata: 💡 sudah dipakai di kartu ini; jawaban merah tetap tampil sampai benar
    private var pendingNext: (() -> Unit)? = null    // dijalankan bila sesi berhenti saat jawaban benar masih menunggu ketukan

    // dibisukan saat suara kata diputar dari tombol 🔊 (mikrofon bisa mendengar speaker)
    @Volatile private var muted = false
    private val unmute = Runnable {
        muted = false
        lastToks = emptyList(); consumed = 0
        if (recording && !connecting) connect(workingIdx, false)   // sambungan baru: sisa transkrip suara tadi terbuang
    }
    fun hold(on: Boolean) = ui.post {
        lastActive = System.currentTimeMillis()
        ui.removeCallbacks(unmute)
        if (on) { muted = true; ui.removeCallbacks(stall) } else ui.postDelayed(unmute, 1200)
    }

    // mode baca kalimat
    private val read get() = prefs.getBoolean("read", false)
    @Volatile private var locked = false             // benar, hijau sebentar sebelum soal berikutnya
    private var failed = false                       // sudah ditandai gagal (merah), tetap mendengar sampai benar
    private var failedCard: Card? = null             // kartu sebelum diturunkan, untuk ketukan "tadi saya benar"
    private val readAcc = ArrayList<String>()        // kata dari potongan ucapan sebelumnya di kartu ini

    @Volatile private var recording = false
    // auto-off: sesi suara mati sendiri bila tidak ada aktivitas (kamu pergi dari widget) atau layar mati; bisa dinyalakan manual lagi
    @Volatile private var lastActive = 0L
    private var screenRx: BroadcastReceiver? = null
    private val idle = object : Runnable {
        override fun run() {
            if (!recording) return
            val lim = prefs.getInt("auto_off_s", 90) * 1000L
            if (lim > 0 && System.currentTimeMillis() - lastActive > lim) {
                Toast.makeText(this@VoiceService, "Suara dimatikan otomatis (tidak ada aktivitas)", Toast.LENGTH_LONG).show()
                stopSession(); return
            }
            ui.postDelayed(this, 5000)
        }
    }
    @Volatile private var active: WebSocket? = null
    @Volatile private var gen = 0
    private var connecting = false
    private var stopped = false

    private val clearFeedback = Runnable { heardWrong = null; HapalWidget.voiceUi(this@VoiceService, "rec") }
    private val stall = Runnable { onStall() }
    private val poll = object : Runnable {
        override fun run() { if (!recording) return; if (!advancing) syncCard(); ui.postDelayed(this, 2000) }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val ch = NotificationChannel(CHANNEL, "Rekam live", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        if (recording) return START_NOT_STICKY
        instance = this
        stopped = false
        Lemma.init(this)
        allWords = Db(this).query().flatMap { c -> answers(c).flatMap { tokens(it) } }.toSet()
        val chosen = prefs.getString("gemini_model", MODEL_DEFAULT) ?: MODEL_DEFAULT
        models = (listOf(chosen, MODEL_DEFAULT) + FALLBACKS).distinct()
        begin()
        return START_NOT_STICKY
    }

    override fun onDestroy() { stopSession(); super.onDestroy() }

    private fun notification(): Notification {
        val stop = PendingIntent.getBroadcast(this, 7, Intent(this, HapalWidget::class.java).setAction("voice_stop"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        return Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hapal · rekam live").setContentText("Mendengarkan jawabanmu…").setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Berhenti", stop).build()
    }

    // ---------- soal ----------
    private fun answers(c: Card) = c.word.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    // soal di widget bisa berganti (jawab benar atau tombol lewati di widget); ikuti yang tampil
    private fun syncCard(): Card? {
        val c = HapalWidget.current(this) ?: return null
        if (c.id != lastId) {
            if (lastId != -1L && lastId !in completed) skipped++
            lastId = c.id
            lastActive = System.currentTimeMillis()
            hinted = false
            if (read) { locked = false; failed = false; readAcc.clear(); consumed = lastToks.size }
            if (recording && !connecting && active != null && needsReconnect(c)) connect(workingIdx, false)
        }
        return c
    }

    // ---------- kemiripan kata ----------
    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val t = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = t
            }
        }
        return d[b.length]
    }

    // kata pendek yang beda 1-2 huruf (bet/bid/bite) gampang tertukar saat didengar
    private fun confusable(a: String, b: String): Boolean {
        val x = a.lowercase(); val y = b.lowercase()
        if (x == y) return false
        return lev(x, y) <= if (minOf(x.length, y.length) <= 4) 2 else 1
    }

    // kerangka bunyi kasar: huruf diam & vokal dibuang, jadi right/write, nite/night, phone/fone sama
    private fun phon(w: String): String {
        var s = w.lowercase().filter { it.isLetter() }
        if (s.length < 2) return s
        for (p in listOf("kn", "gn", "pn", "wr")) if (s.startsWith(p)) { s = s.substring(1); break }
        s = s.replace("ght", "t").replace("gh", "").replace("ph", "f").replace("tch", "ch").replace("dge", "j")
            .replace("ck", "k").replace("wh", "w").replace("th", "0").replace("sh", "S").replace("ch", "C")
            .replace("q", "k").replace("z", "s").replace("x", "ks")
            .replace(Regex("c(?=[eiy])"), "s").replace('c', 'k')
        val first = if (s[0] in "aeiou") 'a' else s[0]
        val rest = s.drop(1).filter { it !in "aeiouyhw" }
        val out = StringBuilder()
        for (ch in first + rest) if (out.isEmpty() || out.last() != ch) out.append(ch)
        return out.toString()
    }

    // terdengar mirip jawaban: beda sedikit huruf, atau kerangka bunyinya sama (hanya jawaban 5 huruf ke atas)
    private fun soundsLike(heard: String, answer: String): Boolean {
        val x = heard.lowercase(); val y = answer.lowercase()
        if (x == y) return false
        if (lev(x, y) <= if (minOf(x.length, y.length) <= 4) 1 else 2) return true
        return y.length >= 5 && Math.abs(x.length - y.length) <= 2 && phon(x).length >= 2 && phon(x) == phon(y)
    }

    // salah dengar yang sama terulang 2x untuk kartu yang sama, dan mirip jawabannya: simpan jadi alias sendiri.
    // Kata yang merupakan jawaban kartu lain, atau tebakan yang jauh beda, tidak pernah jadi alias.
    private fun autoAlias(c: Card, heard: List<String>) {
        if (heard.size != 1) return
        val h = heard[0]
        if (h.length < 3 || h in allWords) return
        if (answers(c).none { a -> tokens(a).let { it.size == 1 && soundsLike(h, it[0]) } }) return
        val sp = getSharedPreferences("autoalias", 0)
        val k = "${c.id}|$h"
        val n = sp.getInt(k, 0) + 1
        if (n >= 2) {
            sp.edit().remove(k).apply()
            getSharedPreferences("alias", 0).edit().putStringSet("${c.id}", (aliases(c.id) + h).toHashSet()).apply()
        } else sp.edit().putInt(k, n).apply()
    }

    private fun needsReconnect(c: Card): Boolean {
        val a = answers(c)
        return a.any { it.lowercase() !in vocabWords } ||
            vocabWords.any { w -> a.none { it.equals(w, true) } && a.any { confusable(it, w) } }
    }

    // ---------- penilaian ----------
    private fun tokens(t: String) = Regex("[\\p{L}\\p{N}']+").findAll(t.lowercase().replace('’', '\'')).map { it.value }.toList()

    private class M(val end: Int, val answer: String, val heard: String)

    private fun aliases(id: Long): Set<String> = getSharedPreferences("alias", 0).getStringSet("$id", emptySet()) ?: emptySet()

    // sama persis, atau beda bentuk saja (made/make) selama yang terdengar bukan kata kartu lain
    private fun sameRun(heard: List<String>, want: List<String>): Boolean =
        heard.indices.all { k -> heard[k] == want[k] || (heard[k] !in allWords && Lemma.same(heard[k], want[k])) }

    // cari jawaban (atau alias pribadi) di kata baru
    private fun match(fresh: List<String>, c: Card, loose: Boolean = false): M? {
        var best: M? = null
        val ans = answers(c)
        val main = ans.firstOrNull() ?: return null
        val cands = ans.map { it to it } + aliases(c.id).map { it to main }
        for ((a, canon) in cands) {
            val want = tokens(a)
            if (want.isEmpty()) continue
            for (i in 0..fresh.size - want.size) {
                if (sameRun(fresh.subList(i, i + want.size), want)) {
                    val end = i + want.size
                    if (best == null || end < best.end) best = M(end, canon, fresh.subList(i, end).joinToString(" "))
                    break
                }
            }
        }
        if (best != null) return best
        // salah dengar satu huruf: hanya jawaban 1 kata minimal 5 huruf, dan kata yang terdengar bukan kata lain di daftar
        for (a in ans) {
            val w = a.lowercase()
            if (tokens(w).size != 1 || w.length < 5) continue
            val i = fresh.indexOfFirst { it.length >= 4 && it !in allWords && lev(it, w) == 1 }
            if (i >= 0 && (best == null || i + 1 < best.end)) best = M(i + 1, a, fresh[i])
        }
        // kerangka bunyi sama (right/write): hanya dari ucapan final atau yang sudah berhenti, bukan transkrip sementara
        if (best == null && loose) for (a in ans) {
            val w = a.lowercase()
            if (tokens(w).size != 1 || w.length < 5) continue
            val pw = phon(w)
            if (pw.length < 2) continue
            val i = fresh.indexOfFirst { it.length >= 3 && it != w && it !in allWords && Math.abs(it.length - w.length) <= 2 && phon(it) == pw }
            if (i >= 0 && (best == null || i + 1 < best.end)) best = M(i + 1, a, fresh[i])
        }
        return best
    }

    private fun onTranscript(text: String, final: Boolean) {
        if (muted) return
        lastSpeechAt = System.currentTimeMillis(); if (waitingTap == null) lastActive = lastSpeechAt   // menunggu ketukan: suara sekitar tidak menahan auto-off
        lastToks = tokens(text); lastFinal = final
        if (!advancing) process(lastToks, final)
    }

    // ---------- mode baca kalimat ----------
    // kira-kira berapa kata sudah harus terdengar sebelum bisa dinyatakan salah (kalimat dibaca penuh)
    private fun needWords(c: Card): Int { val n = tokens(c.sentence).size; return if (n <= 2) 1 else maxOf(2, (n * 0.6).toInt()) }

    // Trace urut: berapa bagian kalimat kartu sudah terucap, dicocokkan berurutan (LCS) dengan toleransi kata samar
    private fun sameWord(h: String, w: String): Boolean {
        if (h == w) return true
        if (Lemma.same(h, w)) return true
        if (h.length >= 4 && w.length >= 4 && lev(h, w) <= 1) return true
        return h.length >= 3 && w.length >= 3 && phon(h).length >= 2 && phon(h) == phon(w)
    }
    private fun coverage(c: Card, heard: List<String>): Double {
        val sent = tokens(c.sentence)
        if (sent.isEmpty() || heard.isEmpty()) return 0.0
        val dp = Array(heard.size + 1) { IntArray(sent.size + 1) }
        for (i in 1..heard.size) for (j in 1..sent.size)
            dp[i][j] = if (sameWord(heard[i - 1], sent[j - 1])) dp[i - 1][j - 1] + 1 else maxOf(dp[i - 1][j], dp[i][j - 1])
        return dp[heard.size][sent.size].toDouble() / sent.size
    }
    // kalimat dianggap selesai dibaca bila ~80% kata sudah terucap berurutan
    private fun sentenceDone(c: Card, heard: List<String>) = coverage(c, heard) >= 0.8

    private fun processRead(c: Card, toks: List<String>, final: Boolean) {
        if (locked) return
        ui.removeCallbacks(stall)
        if (toks.size < consumed) consumed = 0
        val cur = toks.drop(consumed)
        val all = readAcc + cur
        if (all.isEmpty()) return
        val m = match(all, c)
        if (m != null) { readRight(c, m.answer); return }
        if (final) {
            readAcc.addAll(cur); consumed = 0
            while (readAcc.size > 80) readAcc.removeAt(0)
        }
        if (failed) return
        val now = readAcc + (if (final) emptyList() else cur)
        // salah hanya dinilai SETELAH kalimat selesai diucapkan; jeda napas di tengah kalimat tidak dihakimi
        if (final && sentenceDone(c, now)) {
            val loose = match(now, c, true)
            if (loose != null) readRight(c, loose.answer) else readFail(c, now.joinToString(" "), "salah (baca)")
        } else ui.postDelayed(stall, if (sentenceDone(c, now)) 1200L else 4000L)
    }

    // ditandai gagal: box turun sekali, jawaban tampil merah, tetapi sesi tidak berhenti
    private fun readFail(c: Card, heard: String, why: String) {
        failed = true; failedCard = c
        missedIds.add(c.id); answers(c).firstOrNull()?.let { wrongWords.add(it) }
        HapalWidget.voiceUi(this, "bad", answers(c).joinToString("   "))
        val app = applicationContext
        thread { HapalWidget.wrong(app, c) }
    }

    // benar: hijau sebentar, lalu otomatis ke soal berikutnya. Kalau tadi sudah gagal, box tetap turun.
    private fun readRight(c: Card, shown: String) {
        locked = true
        readAcc.clear(); ui.removeCallbacks(stall)
        completed.add(c.id)
        if (failed) afterMiss++ else firstTry++
        HapalWidget.voiceUi(this, "ok", shown)
        val app = applicationContext
        readNextSoon(c, thread { HapalWidget.right(app, c) })
    }

    // Setelah benar/dibenarkan: hijau tetap tampil. Bila "ketuk gambar" aktif (bawaan), soal baru muncul saat gambar diketuk;
    // bila mati, langsung pindah begitu ucapanmu selesai (transkrip final atau hening ~0,4 detik, maks 10 detik), tanpa jeda lain.
    @Volatile private var lastSpeechAt = 0L
    @Volatile private var waitingTap: Runnable? = null
    fun tapNext() { ui.post { lastActive = System.currentTimeMillis(); waitingTap?.let { waitingTap = null; pendingNext = null; it.run() } } }

    // jawaban sudah benar: hijau tetap tampil dan ucapan diabaikan sampai gambar/mic hijau diketuk
    private fun holdForTap(c: Card, saving: Thread, go: Runnable) {
        waitingTap = go
        val app = applicationContext
        pendingNext = { thread { saving.join(); HapalWidget.nextFast(app, c.id) } }
    }

    // mode baca kata: hijau sekilas selama jeda dari Pengaturan (milidetik), lalu lanjut sendiri; ketuk gambar/mic hijau = lanjut lebih cepat
    private fun autoNext(c: Card, saving: Thread, go: Runnable) {
        holdForTap(c, saving, go)
        val ms = prefs.getInt("word_next_ms", 600).coerceIn(0, 10_000)
        val auto = Runnable { if (waitingTap === go) { waitingTap = null; pendingNext = null; go.run() } }
        if (ms <= 0) auto.run() else ui.postDelayed(auto, ms.toLong())
    }

    private fun readNextSoon(c: Card, saving: Thread) {
        val app = applicationContext
        val start = System.currentTimeMillis()
        val go = Runnable {
            HapalWidget.voiceSet(this, if (recording) "rec" else "idle")
            thread {
                saving.join()
                HapalWidget.nextAnim(app, c.id) {
                    ui.post {
                        locked = false; failed = false; readAcc.clear(); ui.removeCallbacks(stall); consumed = lastToks.size
                        if (recording && syncCard() == null) stopSession()
                    }
                }
            }
        }
        if (HapalWidget.tapNext(this)) { holdForTap(c, saving, go); return }
        val check = object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                val talking = !lastFinal && now - lastSpeechAt < 400
                if (recording && talking && now - start < 10_000) ui.postDelayed(this, 100) else go.run()
            }
        }
        ui.post(check)
    }

    // tombol 💡 di tengah: dihitung gagal, jawaban ditampilkan, kamu tetap lanjut bicara sampai cocok
    fun hint() {
        ui.post {
            lastActive = System.currentTimeMillis()
            if (!recording) return@post
            val c = syncCard() ?: return@post
            if (read) {
                if (locked || failed) return@post
                readFail(c, "", "hint")
                return@post
            }
            // mode baca kata: dihitung gagal sekali, jawaban tampil merah dan tetap tampil sampai kamu mengucapkannya dengan benar
            if (advancing || hinted) return@post
            hinted = true
            heardWrong = null
            missedIds.add(c.id); answers(c).firstOrNull()?.let { wrongWords.add(it) }
            ui.removeCallbacks(clearFeedback)
            HapalWidget.voiceUi(this, "bad", answers(c).joinToString("   "))
            val app = applicationContext
            thread { HapalWidget.wrong(app, c) }
        }
    }
    fun isWaiting() = locked || waitingTap != null     // jawaban sudah benar, menunggu pindah soal

    // dipanggil saat kartu diganti dari luar (tombol lewati): sisa ucapan kartu lama diabaikan
    fun readAdvance() { ui.post { locked = false; failed = false; hinted = false; readAcc.clear(); ui.removeCallbacks(stall); consumed = lastToks.size } }

    private fun process(toks: List<String>, final: Boolean) {
        if (muted || advancing) return
        val c = syncCard() ?: return
        if (read) { processRead(c, toks, final); return }
        ui.removeCallbacks(stall)
        if (toks.size < consumed) consumed = 0          // segmen ucapan baru
        val fresh = toks.drop(consumed)
        if (fresh.isEmpty()) { if (final) consumed = 0; return }
        val m = match(fresh, c, final)
        when {
            m != null -> { consumed += m.end; correct(c, m) }
            final -> { consumed = 0; if (fresh.size <= MAX_MISS_WORDS) flashWrong(c, fresh) }   // ucapan panjang = obrolan, diabaikan
            else -> ui.postDelayed(stall, 700)           // ucapan berhenti tapi belum "final"
        }
    }

    private fun onStall() {
        if (advancing || muted) return
        val c = HapalWidget.current(this) ?: return
        if (read) {
            if (!locked && !failed) {
                val all = readAcc + lastToks.drop(consumed)
                if (all.isEmpty()) return
                val m = match(all, c, true)
                when {
                    m != null -> readRight(c, m.answer)
                    // sudah selesai membaca, atau diam lama (menyerah) setelah mengucapkan cukup banyak kata
                    sentenceDone(c, all) || all.size >= needWords(c) -> readFail(c, all.joinToString(" "), "salah (baca)")
                }
            }
            return
        }
        val fresh = lastToks.drop(consumed)
        if (fresh.isEmpty()) return
        val m = match(fresh, c, true)   // ucapan sudah berhenti: boleh cocok lewat bunyi
        if (m != null) { consumed += m.end; correct(c, m); return }
        consumed = lastToks.size
        if (fresh.size <= MAX_MISS_WORDS) flashWrong(c, fresh)
    }

    private fun flashWrong(c: Card, heard: List<String>) {
        missedIds.add(c.id); answers(c).firstOrNull()?.let { wrongWords.add(it) }
        heardWrong = heard.joinToString(" "); wrongCard = c
        autoAlias(c, heard)
        HapalWidget.voiceUi(this, "bad", answers(c).joinToString("   "))
        ui.removeCallbacks(clearFeedback); if (!hinted) ui.postDelayed(clearFeedback, 2500)   // cukup lama untuk diketuk
        val app = applicationContext
        thread { HapalWidget.wrong(app, c) }
    }

    // ketuk tombol merah = "tadi saya benar": yang terdengar disimpan sebagai alias kartu ini
    fun forgive() {
        if (read) {
            // mode baca: ketuk merah = "tadi saya benar": hijau sebentar, box kembali naik dari box semula, lalu otomatis lanjut
            val fc = failedCard ?: return
            val c = HapalWidget.current(this) ?: return
            if (locked || !failed || fc.id != c.id) return
            locked = true
            readAcc.clear(); ui.removeCallbacks(stall)
            completed.add(c.id); missedIds.remove(c.id); answers(c).firstOrNull()?.let { wrongWords.remove(it) }
            firstTry++
            HapalWidget.voiceUi(this, "ok", answers(c).firstOrNull() ?: "")
            val app = applicationContext
            readNextSoon(c, thread { HapalWidget.forgive(app, fc) })
            return
        }
        val c = wrongCard ?: return
        val heard = heardWrong ?: return
        if (HapalWidget.current(this)?.id != c.id || advancing) return
        if (tokens(heard).any { it in allWords }) {
            Toast.makeText(this, "Itu jawaban kartu lain, tidak disimpan", Toast.LENGTH_SHORT).show(); return
        }
        heardWrong = null
        getSharedPreferences("alias", 0).edit().putStringSet("${c.id}", (aliases(c.id) + heard).toHashSet()).commit()
        missedIds.remove(c.id); answers(c).firstOrNull()?.let { wrongWords.remove(it) }
        firstTry++; completed.add(c.id)
        // kotak yang sama berubah jadi hijau dan ditahan sebentar supaya terlihat, baru lanjut ke soal berikutnya
        advancing = true                                  // selama jeda: ucapan tidak dinilai, ketukan kedua diabaikan
        ui.removeCallbacks(clearFeedback)
        HapalWidget.voiceUi(this, "ok", answers(c).firstOrNull() ?: "")
        val app = applicationContext
        val saving = thread { HapalWidget.forgive(app, c) }
        val go = Runnable {
            hinted = false
            HapalWidget.voiceSet(this, if (recording) "rec" else "idle")
            consumed = lastToks.size
            advance(c) { saving.join() }
        }
        autoNext(c, saving, go)
    }

    private fun correct(c: Card, m: M) {
        heardWrong = null
        ui.removeCallbacks(clearFeedback)
        // salah satu jawaban dalam daftar benar = benar, box naik
        if (c.id in missedIds) afterMiss++ else firstTry++
        completed.add(c.id)
        val app = applicationContext
        // hijau sekilas; selama jeda ucapan tidak dinilai, lalu soal berikutnya muncul sendiri
        advancing = true
        HapalWidget.voiceUi(this, "ok", m.answer)
        val saving = thread { HapalWidget.right(app, c) }
        autoNext(c, saving, Runnable {
            hinted = false
            HapalWidget.voiceSet(this, if (recording) "rec" else "idle")
            consumed = lastToks.size                // sisa ucapan lama tidak dinilai untuk soal berikutnya
            advance(c) { saving.join() }
        })
    }

    private fun advance(c: Card, update: () -> Unit) {
        advancing = true
        val app = applicationContext
        thread {
            update()
            HapalWidget.nextFast(app, c.id)
            ui.post {
                advancing = false
                if (!recording) return@post
                if (syncCard() == null) { stopSession(); return@post }
                process(lastToks, lastFinal)             // sisa kata yang sudah terucap langsung dinilai untuk soal berikutnya
            }
        }
    }

    // ---------- mikrofon ----------
    private fun begin() {
        if (prefs.getString("gemini_key", "").isNullOrBlank()) { stopSession(); return }
        recording = true
        lastActive = System.currentTimeMillis()
        ui.postDelayed(idle, 5000)
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (prefs.getInt("auto_off_s", 90) > 0) ui.post { stopSession() } }
        }
        screenRx = rx
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(rx, IntentFilter(Intent.ACTION_SCREEN_OFF))
        HapalWidget.refresh(this)
        HapalWidget.voiceUi(this, "rec")
        syncCard()
        startAudio()
        connect(0, true)
        ui.postDelayed(poll, 2000)
    }

    private fun startAudio() {
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
        // peredam noise + gain otomatis bila tersedia di HP
        val fx = mutableListOf<AudioEffect>()
        try { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.let { fx += it } } catch (_: Exception) {}
        try { if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(rec.audioSessionId)?.let { fx += it } } catch (_: Exception) {}
        rec.startRecording()
        thread {
            val buf = ByteArray(3200)                    // 100 ms
            // VAD lokal: begitu kamu selesai bicara, kirim audioStreamEnd supaya hasil akhir keluar tanpa menunggu diam server
            var inSpeech = false; var silentMs = 0; var floor = 300.0
            while (recording) {
                var n = 0
                while (n < buf.size && recording) { val r = rec.read(buf, n, buf.size - n); if (r <= 0) break; n += r }
                val ws = active
                if (muted) { inSpeech = false; silentMs = 0; continue }   // suara kata dari speaker tidak dikirim
                if (n >= 2) {
                    var sum = 0.0
                    for (k in 0 until n / 2) { val x = ((buf[2 * k + 1].toInt() shl 8) or (buf[2 * k].toInt() and 0xFF)).toShort().toDouble(); sum += x * x }
                    val rms = Math.sqrt(sum / (n / 2))
                    floor = if (rms < floor) rms else floor * 0.995 + rms * 0.005
                    if (rms > maxOf(600.0, floor * 2.5)) { inSpeech = true; silentMs = 0 }
                    else if (inSpeech) {
                        silentMs += 100
                        if (silentMs >= 450) {
                            inSpeech = false
                            ws?.send(JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true)).toString())
                        }
                    }
                }
                if (n > 0 && ws != null) {
                    val msg = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject()
                        .put("data", Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)).put("mimeType", "audio/pcm;rate=16000")))
                    ws.send(msg.toString())
                }
            }
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
            fx.forEach { try { it.release() } catch (_: Exception) {} }
        }
    }

    fun stopSession() {
        if (stopped) return
        stopped = true
        recording = false
        ui.removeCallbacksAndMessages(null)
        active?.let { ws ->
            ws.send(JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true)).toString())
            ws.close(1000, null)
        }
        active = null
        instance = null
        val pend = if (waitingTap != null) pendingNext else null   // jawaban benar yang belum diketuk: soal berikutnya tetap dimuat
        waitingTap = null; pendingNext = null
        screenRx?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }; screenRx = null
        HapalWidget.voiceUi(this, "idle")
        pend?.invoke()
        @Suppress("DEPRECATION")
        stopForeground(true)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).apply { cancel(1); cancel(2) }
        stopSelf()
    }

    // ---------- Gemini Live ----------
    // referensi: jawaban soal aktif lebih dulu, lalu soal berikutnya, tanpa kata yang mirip jawaban aktif
    private fun vocabulary(): List<String> {
        val cur = HapalWidget.current(this)
        val now = cur?.let { answers(it) } ?: emptyList()
        val list = now.toMutableList()
        Db(this).due().filter { it.id != cur?.id }.take(VOCAB_CARDS).forEach { c ->
            answers(c).forEach { w -> if (now.none { confusable(it, w) }) list += w }
        }
        return list.distinct().take(100)
    }

    // idx = urutan model di daftar; chain = bila gagal sebelum tersambung, coba model berikutnya
    private fun connect(idx: Int, chain: Boolean) {
        connecting = true
        val my = ++gen
        val model = models[idx]
        val vocab = vocabulary()
        val vset = vocab.map { it.lowercase() }.toSet()
        val key = prefs.getString("gemini_key", "") ?: ""
        val req = Request.Builder().url("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key").build()
        var ready = false
        client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, r: Response) {
                val setup = JSONObject()
                    .put("model", "models/$model")
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT")))
                    .put("inputAudioTranscription", JSONObject()
                        .put("languageCodes", JSONArray().put("en-US"))
                        .put("customVocabulary", JSONArray(vocab)))
                // model percakapan (mis. gemini-4-live) dipakai hanya untuk mendengar, jangan menjawab
                if (!model.contains("transcribe")) setup.put("systemInstruction", JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", "You are a silent speech recognizer. Never reply to the user."))))
                ws.send(JSONObject().put("setup", setup).toString())
            }
            override fun onMessage(ws: WebSocket, text: String) = handle(ws, text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handle(ws, bytes.utf8())
            private fun handle(ws: WebSocket, text: String) {
                val j = try { JSONObject(text) } catch (_: Exception) { return }
                if (j.has("setupComplete") && !ready) {
                    ready = true
                    ui.post {
                        if (my != gen || !recording) { ws.close(1000, null); return@post }
                        val old = active
                        active = ws; connecting = false; workingIdx = idx
                        vocabWords = vset; consumed = 0; lastToks = emptyList()
                        old?.close(1000, null)
                        HapalWidget.current(this@VoiceService)?.let { if (needsReconnect(it)) connect(idx, false) }   // soal sudah ganti selagi menyambung
                    }
                }
                val sc = j.optJSONObject("serverContent") ?: return
                if (ws !== active) return
                val fin = sc.optJSONObject("inputTranscription")?.optString("text")
                val interim = sc.optJSONObject("interimInputTranscription")?.optString("text")
                if (!interim.isNullOrEmpty()) ui.post { if (recording) onTranscript(interim, false) }
                if (!fin.isNullOrEmpty()) ui.post { if (recording) onTranscript(fin, true) }
            }
            override fun onFailure(ws: WebSocket, t: Throwable, r: Response?) = lost(ws, t.message ?: "koneksi gagal")
            override fun onClosed(ws: WebSocket, code: Int, reason: String) = lost(ws, "$code $reason")
            private fun lost(ws: WebSocket, why: String) {
                ui.post {
                    if (my != gen || !recording) return@post
                    connecting = false
                    if (!ready && chain && idx + 1 < models.size) { connect(idx + 1, true); return@post }
                    if (ws === active) active = null
                    if (!ready && chain) {
                        Toast.makeText(this@VoiceService, "Gagal tersambung: $why", Toast.LENGTH_LONG).show()
                        HapalWidget.voiceUi(this@VoiceService, "bad", "Gagal tersambung")
                        ui.postDelayed({ stopSession() }, 2500)
                        return@post
                    }
                    ui.postDelayed({ if (recording && !connecting) connect(workingIdx, false) }, 800)   // sesi putus: sambung ulang diam-diam
                }
            }
        })
    }
}
