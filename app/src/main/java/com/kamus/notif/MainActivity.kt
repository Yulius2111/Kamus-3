package com.kamus.notif

import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tab: Pengaturan, Kata saya, ML Kit, Tes sumber. */
class MainActivity : Activity() {

    private lateinit var st: Prefs.Style
    private lateinit var status: TextView
    private lateinit var assistStatus: TextView
    private lateinit var target: LinearLayout
    private lateinit var boxes: List<LinearLayout>
    private lateinit var testInput: EditText
    private lateinit var wordsCount: TextView
    private lateinit var wordsList: LinearLayout
    private lateinit var mlStatus: TextView
    private var currentTab = 0

    private val rows = ArrayList<TextView>()
    private val sourceNames = listOf("Offline (Gidic)", "Google", "MyMemory", "ML Kit (di perangkat)")

    private val reqExport = 77

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun update(s: Prefs.Style) {
        st = s
        Prefs.save(this, s)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        st = Prefs.load(this)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(page) })

        val tabNames = listOf("Pengaturan", "Kata saya", "ML Kit", "Tes sumber")
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        page.addView(HorizontalScrollView(this).apply { addView(tabRow) })

        val b0 = newBox()
        val b1 = newBox()
        val b2 = newBox()
        val b3 = newBox()
        boxes = listOf(b0, b1, b2, b3)
        for ((i, n) in tabNames.withIndex()) {
            tabRow.addView(Button(this).apply {
                text = n
                isAllCaps = false
                setOnClickListener { showTab(i) }
            })
        }
        for (b in boxes) page.addView(b)

        target = b0; buildSettings()
        target = b1; buildWords()
        target = b2; buildMl()
        target = b3; buildTest()
        showTab(0)
    }

    private fun newBox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun showTab(i: Int) {
        currentTab = i
        for ((j, b) in boxes.withIndex()) b.visibility = if (j == i) View.VISIBLE else View.GONE
        if (i == 1) refreshWords()
        if (i == 2) refreshMl()
    }

    // ================= TAB 1: PENGATURAN =================

    private fun buildSettings() {
        header("Kamus Notif")
        text(
            "Buka panel Quick Settings, tekan ikon pensil/Edit, lalu tarik tile \"Kamus\" ke panel. " +
                    "Sorot teks di app mana saja lalu ketuk tile: langsung diterjemahkan (Kamus harus jadi " +
                    "asisten default, lihat di bawah). Tanpa sorotan, tile memakai teks tersalin atau " +
                    "membuka kolom ketik."
        )

        status = text("")
        button("Izinkan tampil di atas app lain") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        button("Tambahkan tile ke Quick Settings") { addTile() }

        header("Geser dari pojok bawah (ganti Gemini)")
        assistStatus = text("")
        text(
            "Pilih Kamus sebagai \"Aplikasi asisten digital\". Setelah itu geser dari pojok kiri/kanan " +
                    "bawah layar membuka kolom ketik. Pastikan navigasi gestur aktif dan opsi " +
                    "\"Geser dari pojok untuk asisten\" menyala di Pengaturan sistem → Gestur."
        )
        button("Jadikan asisten default") { openAssistSettings() }

        header("Terjemahan langsung (tanpa keyboard)")
        text(
            "Urutan saat tile diketuk atau gestur pojok digeser: (1) teks yang sedang disorot, dibaca lewat " +
                    "asisten default (tergantung app; sebagian app tidak membagikannya), (2) teks tersalin yang " +
                    "baru, (3) kolom ketik. Sorotan diterjemahkan berapa pun jumlah katanya; batas kata di bawah " +
                    "hanya untuk teks tersalin."
        )
        switch("Terjemahkan teks tersalin/terpilih langsung", st.clipEnabled) {
            update(st.copy(clipEnabled = it))
        }
        seek("Maksimal jumlah kata", 1, 10, st.clipMaxWords, { "$it kata" }) {
            update(st.copy(clipMaxWords = it))
        }
        seek("Teks tersalin dianggap baru jika disalin dalam", 10, 600, st.clipMaxAgeSec, { "$it detik" }) {
            update(st.copy(clipMaxAgeSec = it))
        }
        text(
            "Pilih kata di app mana saja, tekan Copy, lalu ketuk tile Kamus atau geser dari pojok bawah. " +
                    "Kalau teks tersalin tidak lebih dari batas kata di atas, langsung diterjemahkan tanpa " +
                    "membuka keyboard."
        )

        header("Kata saya (riwayat)")
        switch("Simpan kata dari teks tersalin/terpilih", st.saveCopied) { update(st.copy(saveCopied = it)) }
        switch("Simpan juga kata yang diketik", st.saveTyped) { update(st.copy(saveTyped = it)) }
        text("Daftar dan ekspor Excel ada di tab \"Kata saya\".")

        header("Sumber terjemahan")
        spinner(
            "Mode kamus",
            arrayOf(
                "1. Offline saja (Gidic)",
                "2. Online saja (Google → MyMemory)",
                "3. Gabungan: Gidic dulu, kalau tidak ada lanjut online, lalu ML Kit",
                "4. ML Kit saja (di perangkat, butuh model terunduh)"
            ),
            st.mode
        ) { update(st.copy(mode = it)) }
        spinner("Urutan lapis (dipakai di mode 3)", Online.orderLabels(), st.order) {
            update(st.copy(order = it))
        }
        switch("Kalau online gagal, otomatis pakai ML Kit lalu Gidic (mode 2)", st.fallback) {
            update(st.copy(fallback = it))
        }
        switch("Garis bawah untuk hasil non-Gidic", st.underline) { update(st.copy(underline = it)) }
        switch("Tampilkan keterangan sumber (via Google dst.)", st.showSource) {
            update(st.copy(showSource = it))
        }
        text(
            "Lapis: Google Translate dan MyMemory (online, tanpa API key) serta Google ML Kit (di perangkat). " +
                    "Kalau satu lapis gagal atau tidak menerjemahkan, lanjut ke lapis berikutnya. " +
                    "Kelola model ML Kit di tab \"ML Kit\", bandingkan sumber di tab \"Tes sumber\"."
        )

        header("Tampilan toast")

        seek("Lama tampil", 1, 15, st.durationMs / 1000, { "$it detik" }) {
            update(st.copy(durationMs = it * 1000))
        }
        seek("Ukuran font", 10, 60, st.textSp, { "$it sp" }) {
            update(st.copy(textSp = it))
        }
        seek("Kebeningan latar (opasitas)", 20, 100, st.bgOpacity, { "$it%" }) {
            update(st.copy(bgOpacity = it))
        }
        seek("Sudut membulat", 0, 40, st.radiusDp, { "$it dp" }) {
            update(st.copy(radiusDp = it))
        }

        spinner("Jenis font", arrayOf("Sans", "Serif", "Mono", "Sans tebal"), st.font) {
            update(st.copy(font = it))
        }
        spinner("Posisi", arrayOf("Bawah", "Tengah", "Atas"), st.position) {
            update(st.copy(position = it))
        }
        switch("Tampilkan judul (kata + arah bahasa)", st.showTitle) {
            update(st.copy(showTitle = it))
        }

        spinner(
            "Efek teks",
            arrayOf("Tidak ada", "Outline", "Bayangan", "Outline + bayangan"),
            st.effect
        ) { update(st.copy(effect = it)) }
        seek("Tebal outline", 1, 8, st.outlineDp, { "$it dp" }) {
            update(st.copy(outlineDp = it))
        }
        seek("Kekuatan bayangan", 1, 12, st.shadowDp, { "$it dp" }) {
            update(st.copy(shadowDp = it))
        }

        colorField("Warna teks (hex)", st.textColor) { update(st.copy(textColor = it)) }
        colorField("Warna outline (hex)", st.outlineColor) { update(st.copy(outlineColor = it)) }
        colorField("Warna latar (hex)", st.bgColor) { update(st.copy(bgColor = it)) }

        button("Coba tampilkan (offline)") {
            Toaster.show(this, if (st.showTitle) "hello  (EN → ID)\nsalam; halo" else "salam; halo")
        }
        button("Coba tampilkan (hasil online)") {
            Toaster.show(
                this,
                "salam" + (if (st.showSource) "\nvia Google" else ""),
                underline = st.underline
            )
        }
    }

    // ================= TAB 2: KATA SAYA =================

    private fun buildWords() {
        header("Kata saya")
        wordsCount = text("")
        button("Ekspor ke Excel (.xlsx)") { exportXlsx() }
        button("Hapus semua") {
            AlertDialog.Builder(this)
                .setMessage("Hapus semua kata tersimpan?")
                .setPositiveButton("Hapus") { _, _ ->
                    History.clear(this)
                    refreshWords()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
        wordsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        target.addView(wordsList)
    }

    private fun refreshWords() {
        val list = History.load(this)
        val shown = list.take(300)
        wordsCount.text = "${list.size} kata tersimpan" +
                (if (list.size > shown.size) " (menampilkan ${shown.size} terbaru, ekspor memuat semuanya)" else "")
        wordsList.removeAllViews()
        val fmt = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
        for (e in shown) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val tv = TextView(this).apply {
                text = "${e.word} → ${e.meaning}\n${e.source} · ${e.count}× · ${fmt.format(Date(e.ts))}"
                textSize = 15f
            }
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val del = Button(this).apply {
                text = "×"
                textSize = 18f
                minWidth = 0
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    History.remove(this@MainActivity, e.word)
                    refreshWords()
                }
            }
            row.addView(del, LinearLayout.LayoutParams(dp(48), dp(48)))
            wordsList.addView(row)
        }
    }

    private fun exportXlsx() {
        if (History.load(this).isEmpty()) {
            Toast.makeText(this, "Belum ada kata tersimpan", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            putExtra(Intent.EXTRA_TITLE, "kamus-saya.xlsx")
        }
        startActivityForResult(i, reqExport)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqExport || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            val rows = ArrayList<List<Any>>()
            rows.add(listOf("Kata", "Arti", "Sumber", "Jumlah dicari", "Terakhir"))
            for (e in History.load(this)) {
                rows.add(listOf(e.word, e.meaning, e.source, e.count, fmt.format(Date(e.ts))))
            }
            val bytes = Xlsx.build("Kata saya", rows)
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            Toast.makeText(this, "Tersimpan: ${rows.size - 1} kata", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal ekspor: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ================= TAB 3: ML KIT =================

    private fun buildMl() {
        header("Google ML Kit Translate")
        text(
            "Terjemahan di perangkat (offline) Inggris ↔ Indonesia. Model diunduh sekali (puluhan MB " +
                    "per bahasa), setelah itu bisa dipakai tanpa internet. ML Kit jadi lapis ke-3 di mode " +
                    "berlapis, atau dipakai sendiri di mode \"ML Kit saja\"."
        )
        switch("Aktifkan ML Kit", st.mlEnabled) { update(st.copy(mlEnabled = it)) }
        switch("Unduh model hanya lewat Wi-Fi", st.mlWifiOnly) { update(st.copy(mlWifiOnly = it)) }

        mlStatus = text("")
        button("Unduh model Inggris + Indonesia") { downloadModels() }
        button("Hapus model Indonesia") { deleteModel(MlKit.ID) }
        button("Hapus model Inggris") { deleteModel(MlKit.EN) }
        button("Cek status") { refreshMl() }
    }

    private fun refreshMl() {
        val res = arrayOf("memeriksa…", "memeriksa…")
        fun render() {
            mlStatus.text = "Model Inggris: ${res[0]}\nModel Indonesia: ${res[1]}"
        }
        render()
        MlKit.isDownloaded(MlKit.EN) {
            res[0] = if (it) "✓ terunduh" else "✗ belum diunduh"
            render()
        }
        MlKit.isDownloaded(MlKit.ID) {
            res[1] = if (it) "✓ terunduh" else "✗ belum diunduh"
            render()
        }
    }

    private fun downloadModels() {
        mlStatus.text = "Mengunduh model… (tunggu beberapa saat, jangan tutup app)"
        var pending = 2
        var err: String? = null
        for (lang in listOf(MlKit.EN, MlKit.ID)) {
            MlKit.download(lang, st.mlWifiOnly) { e ->
                if (e != null) err = e
                pending--
                if (pending == 0) {
                    val msg = err
                    if (msg == null) {
                        refreshMl()
                    } else {
                        mlStatus.text = "Gagal mengunduh: $msg"
                    }
                }
            }
        }
    }

    private fun deleteModel(lang: String) {
        MlKit.delete(lang) { e ->
            if (e == null) {
                refreshMl()
            } else {
                mlStatus.text = "Gagal menghapus: $e"
            }
        }
    }

    // ================= TAB 4: TES SUMBER =================

    private fun buildTest() {
        header("Tes sumber terjemahan")
        text(
            "Ketik satu kata atau kalimat, lalu bandingkan hasil dan kecepatan semua sumber. " +
                    "Waktu pertama Offline sudah termasuk memuat kamus; ML Kit butuh model terunduh."
        )
        testInput = EditText(this).apply {
            hint = "mis. search atau mencari"
            setSingleLine(true)
        }
        target.addView(testInput)

        button("Bandingkan semua sumber") { compare() }
        button("Tampilkan sebagai toast (sesuai mode & pengaturan)") {
            val q = testInput.text.toString().trim()
            if (q.isNotEmpty()) {
                val app = applicationContext
                Thread { Lookup.run(app, q, Origin.TYPED) }.start()
            }
        }

        for (n in sourceNames) {
            val tv = TextView(this).apply {
                text = "$n\n–"
                textSize = 15f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    setColor(0x14808080)
                    cornerRadius = dp(10).toFloat()
                }
            }
            rows.add(tv)
            target.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(8), 0, 0) })
        }
    }

    private fun compare() {
        val q = testInput.text.toString().trim()
        if (q.isEmpty()) return
        for (i in rows.indices) rows[i].text = "${sourceNames[i]}\nMenunggu…"

        val app = applicationContext
        val results = arrayOfNulls<String>(sourceNames.size)
        var done = 0

        Thread {
            val dict = Dict.get(app)
            val from = dict.detect(q)
            for (i in sourceNames.indices) {
                Thread {
                    val t0 = System.nanoTime()
                    var ok = true
                    var out = ""
                    try {
                        out = if (i == 0) {
                            val r = dict.lookup(q)
                            if (!r.found) throw Exception("tidak ditemukan")
                            r.plain
                        } else {
                            Online.translate(app, i - 1, q, from)
                        }
                    } catch (e: Exception) {
                        ok = false
                        out = e.message ?: "error"
                    }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    runOnUiThread {
                        rows[i].text = (if (ok) "✓ " else "✗ ") + "${sourceNames[i]} — $ms ms\n$out"
                        results[i] = if (ok) out else null
                        done++
                        if (done == sourceNames.size) markAgreement(results)
                    }
                }.start()
            }
        }.start()
    }

    private fun markAgreement(res: Array<String?>) {
        fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        for (i in res.indices) {
            val a = res[i] ?: continue
            val same = res.indices.count { j ->
                j != i && res[j] != null && norm(res[j]!!) == norm(a)
            }
            if (same > 0) rows[i].append("\n↳ sama dengan $same sumber lain")
        }
    }

    // ================= UMUM =================

    override fun onResume() {
        super.onResume()
        status.text = if (Settings.canDrawOverlays(this))
            "✓ Izin tampil di atas app lain aktif. Semua pengaturan toast berlaku."
        else
            "⚠ Izin belum aktif. Toast memakai gaya standar sistem, jadi font, warna, ukuran, " +
                    "dan lama tampil belum berlaku. Tekan tombol di bawah lalu aktifkan."
        assistStatus.text = if (isDefaultAssistant())
            "✓ Kamus sudah jadi asisten default."
        else
            "Belum jadi asisten default (Gemini/asisten lain masih aktif)."
        if (currentTab == 1) refreshWords()
    }

    private fun isDefaultAssistant(): Boolean = try {
        Settings.Secure.getString(contentResolver, "assistant")?.contains(packageName) == true
    } catch (ignored: Exception) {
        false
    }

    private fun openAssistSettings() {
        val tries = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in tries) {
            try {
                startActivity(i)
                return
            } catch (ignored: Exception) {
            }
        }
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(this, DictTile::class.java),
                "Kamus",
                Icon.createWithResource(this, R.drawable.ic_tile),
                mainExecutor
            ) { _: Int -> }
        } else {
            status.text = "Android ini tidak bisa menambah tile otomatis. Tambahkan lewat Edit di Quick Settings."
        }
    }

    // ---------- helper UI ----------

    private fun header(t: String) {
        target.addView(TextView(this).apply {
            text = t
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(6))
        })
    }

    private fun text(t: String): TextView {
        val tv = TextView(this).apply {
            text = t
            textSize = 14f
            setPadding(0, dp(4), 0, dp(8))
        }
        target.addView(tv)
        return tv
    }

    private fun button(t: String, onClick: () -> Unit) {
        target.addView(Button(this).apply {
            text = t
            isAllCaps = false
            setOnClickListener { onClick() }
        })
    }

    private fun switch(label: String, init: Boolean, onChange: (Boolean) -> Unit) {
        target.addView(Switch(this).apply {
            text = label
            isChecked = init
            setPadding(0, dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, c -> onChange(c) }
        })
    }

    private fun seek(
        label: String, min: Int, max: Int, init: Int,
        fmt: (Int) -> String, onChange: (Int) -> Unit
    ) {
        val tv = TextView(this).apply {
            text = "$label: ${fmt(init)}"
            setPadding(0, dp(12), 0, 0)
        }
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = (init - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + min
                    tv.text = "$label: ${fmt(v)}"
                    if (fromUser) onChange(v)
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        target.addView(tv)
        target.addView(sb)
    }

    private fun spinner(label: String, items: Array<String>, init: Int, onPick: (Int) -> Unit) {
        target.addView(TextView(this).apply {
            text = label
            setPadding(0, dp(12), 0, 0)
        })
        target.addView(Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items
            )
            setSelection(init)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    onPick(pos)
                }

                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })
    }

    private fun colorField(label: String, init: Int, onPick: (Int) -> Unit) {
        target.addView(TextView(this).apply {
            text = label
            setPadding(0, dp(12), 0, 0)
        })
        val et = EditText(this).apply {
            setText(String.format("#%06X", init and 0xFFFFFF))
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(7))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val t = s?.toString() ?: return
                    if (t.length == 7) {
                        try {
                            onPick(Color.parseColor(t))
                        } catch (ignored: IllegalArgumentException) {
                        }
                    }
                }
            })
        }
        target.addView(et)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF1E1E1E.toInt(), 0xFF222222.toInt(),
            0xFF808080.toInt(), 0xFF9E9E9E.toInt(), 0xFFFFEB3B.toInt(), 0xFF4CAF50.toInt(),
            0xFF2196F3.toInt(), 0xFFE91E63.toInt()
        )
        for (c in presets) {
            val sw = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(c)
                    setStroke(dp(1), 0xFF888888.toInt())
                    cornerRadius = dp(6).toFloat()
                }
                setOnClickListener { et.setText(String.format("#%06X", c and 0xFFFFFF)) }
            }
            row.addView(sw, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                setMargins(0, dp(6), dp(8), 0)
            })
        }
        target.addView(row)
    }
}
