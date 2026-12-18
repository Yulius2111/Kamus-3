package com.hapal.v1
import android.app.*
import android.content.*
import android.graphics.Typeface
import android.view.View
import android.widget.*

private const val TEAL = 0xFF00796B.toInt()
private const val RED = 0xFFC62828.toInt()

internal fun Activity.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
internal fun Activity.toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

internal fun Activity.header(root: LinearLayout, t: String, color: Int = TEAL) = root.addView(TextView(this).apply {
    text = t; textSize = 13f; setTypeface(typeface, Typeface.BOLD)
    setTextColor(color); setPadding(dp(4), dp(22), 0, dp(4))
})
internal fun Activity.note(root: LinearLayout, t: String) = root.addView(TextView(this).apply {
    text = t; textSize = 12f; setTextColor(0xFF757575.toInt()); setPadding(dp(4), 0, dp(4), dp(4))
})
internal fun Activity.menuItem(root: LinearLayout, t: String, sub: String, titleColor: Int = 0xFF212121.toInt(), f: () -> Unit) {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(12), dp(4), dp(12))
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { f() }
    }
    box.addView(TextView(this).apply { text = t; textSize = 16f; setTextColor(titleColor) })
    box.addView(TextView(this).apply { text = sub; textSize = 12f; setTextColor(0xFF757575.toInt()) })
    root.addView(box)
}

// Pilihan mode latihan di widget (tab Belajar): 4 mode, hanya satu yang terpilih.
// Pilihan ganda = tidak ada flag menyala (bawaan); lainnya menyalakan tepat satu flag.
internal fun Activity.buildModePicker(root: LinearLayout): () -> Unit {
    val st = getSharedPreferences("settings", 0)
    val modes = listOf(
        Triple("Pilihan ganda", "Pilih salah satu dari 3 jawaban", ""),
        Triple("Ketik di widget", "Ketik jawabannya", "typing"),
        Triple("Baca kata", "Ucapkan kata jawabannya (suara live Gemini); setelah benar, lanjut otomatis (jeda diatur di Pengaturan)", "voice"),
        Triple("Baca kalimat", "Baca kalimatnya dengan suara; setelah benar, ketuk gambar atau mic hijau untuk lanjut", "read")
    )
    header(root, "MODE LATIHAN DI WIDGET")
    val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
    val current = listOf("read", "voice", "typing").firstOrNull { st.getBoolean(it, false) } ?: ""
    val ids = HashMap<Int, String>()
    modes.forEach { (title, sub, key) ->
        val rb = RadioButton(this).apply {
            id = View.generateViewId(); text = "$title\n$sub"; textSize = 16f
            setPadding(dp(8), dp(12), dp(4), dp(12))
        }
        ids[rb.id] = key
        group.addView(rb)
        if (key == current) group.check(rb.id)
    }
    var updating = false
    group.setOnCheckedChangeListener { _, id ->
        if (updating) return@setOnCheckedChangeListener
        val key = ids[id] ?: return@setOnCheckedChangeListener
        st.edit().putBoolean("typing", key == "typing").putBoolean("voice", key == "voice").putBoolean("read", key == "read").commit()
        VoiceService.instance?.stopSession()
        HapalWidget.render(this)
    }
    root.addView(group)
    // dipanggil saat layar Hapal dibuka lagi: mode bisa saja diganti lewat nomor box di widget
    return {
        val now = listOf("read", "voice", "typing").firstOrNull { st.getBoolean(it, false) } ?: ""
        val id = ids.entries.firstOrNull { it.value == now }?.key
        if (id != null && group.checkedRadioButtonId != id) { updating = true; group.check(id); updating = false }
    }
}

// Tab Pengaturan: dikelompokkan per topik, bisa di-scroll; tombol berbahaya di paling bawah (merah)
internal fun Activity.buildSettings(): View {
    val settings = getSharedPreferences("settings", 0)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(0), dp(14), dp(28)) }
    header(root, "KARTU")
    menuItem(root, "Batas harian", "Maksimal kartu per hari, urut jadwal") { targetSettings() }

    header(root, "SUARA & GEMINI")
    menuItem(root, "API key & model Gemini", "Dipakai oleh mode baca kata dan baca kalimat") { geminiSettings() }
    menuItem(root, "Jeda lanjut setelah benar (baca kata)", "${settings.getInt("word_next_ms", 600)} md · hijau sekilas lalu soal berikutnya otomatis") { wordDelaySettings() }
    menuItem(root, "Auto-off suara", "Mikrofon mati sendiri bila tidak ada aktivitas") { autoOffSettings() }
    menuItem(root, "Reset alias suara", "Hapus semua alias hasil koreksi suara") { confirmAct("Hapus semua alias suara?") { getSharedPreferences("alias", 0).edit().clear().commit(); getSharedPreferences("autoalias", 0).edit().clear().commit() } }

    header(root, "TENTANG")
    menuItem(root, "Tentang & lisensi data", "Sumber daftar lemma dan suara") { credits() }

    header(root, "ZONA BERBAHAYA", RED)
    note(root, "Tindakan di bawah ini tidak bisa dibatalkan. Export dulu bila perlu.")
    menuItem(root, "Reset semua progres", "Kembalikan semua kartu ke box awal", RED) { confirmAct("Reset semua progres?") { Db(this).reset(null) } }
    menuItem(root, "Hapus semua kartu", "Hapus seluruh kartu dari semua folder", RED) { confirmAct("Hapus SEMUA kartu?") { Db(this).delete(null) } }

    return ScrollView(this).apply { addView(root) }
}

private fun Activity.confirmAct(t: String, f: () -> Unit) {
    AlertDialog.Builder(this).setMessage(t).setPositiveButton("Ya") { _, _ -> f(); HapalWidget.refresh(this) }.setNegativeButton("Batal", null).show()
}
private fun Activity.credits() {
    AlertDialog.Builder(this).setTitle("Tentang & lisensi data")
        .setMessage("Pencocokan bentuk kata (make/made, jump/jumps, see/seen) memakai daftar lemma bahasa Inggris dari Michal Boleslav Měchura (github.com/michmech/lemmatization-lists), lisensi Open Database License (ODbL) 1.0.\n\nSuara kata memakai mesin Text-to-speech bawaan Android.")
        .setPositiveButton("Tutup", null).show()
}
private fun Activity.targetSettings() {
    val db = Db(this)
    val st = getSharedPreferences("settings", 0)
    val input = EditText(this).apply {
        inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText("${db.dailyTarget()}"); hint = "0 = tanpa batas"
    }
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0); addView(input) }
    AlertDialog.Builder(this).setTitle("Batas harian")
        .setMessage("Kartu keluar urut jadwal, sisanya menunggu besok. Hari ini sudah ${db.doneToday()} kartu. Isi 0 untuk tanpa batas. Bawaan: 100.")
        .setView(box).setNegativeButton("Batal", null)
        .setPositiveButton("Simpan") { _, _ ->
            val n = (input.text.toString().trim().toIntOrNull() ?: 100).coerceIn(0, 100000)
            st.edit().putInt("daily_limit", n).commit()
            HapalWidget.refresh(this)
            toast(if (n == 0) "Tanpa batas harian" else "Maks $n kartu per hari · ${db.due().size} soal antre di widget")
        }.show()
}
private fun Activity.wordDelaySettings() {
    val st = getSharedPreferences("settings", 0)
    val input = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText("${st.getInt("word_next_ms", 600)}") }
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0); addView(input) }
    AlertDialog.Builder(this).setTitle("Jeda lanjut setelah benar (md)")
        .setMessage("Mode baca kata (tebak kata): setelah jawabanmu benar, kotak mic hijau sekilas selama waktu ini (milidetik), lalu soal berikutnya muncul sendiri. Selama jeda ucapanmu tidak dinilai. Ketuk gambar atau mic hijau untuk lanjut lebih cepat. Isi 0 untuk langsung lanjut. Bawaan 600, maksimal 10000. Mode baca kalimat tetap menunggu ketukan.")
        .setView(box).setNegativeButton("Batal", null)
        .setPositiveButton("Simpan") { _, _ ->
            val n = (input.text.toString().trim().toIntOrNull() ?: 600).coerceIn(0, 10_000)
            st.edit().putInt("word_next_ms", n).commit()
            toast(if (n == 0) "Langsung lanjut setelah benar" else "Lanjut otomatis $n md setelah benar")
        }.show()
}
private fun Activity.autoOffSettings() {
    val st = getSharedPreferences("settings", 0)
    val input = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText("${st.getInt("auto_off_s", 90)}") }
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0); addView(input) }
    AlertDialog.Builder(this).setTitle("Auto-off suara (detik)")
        .setMessage("Mode suara dan baca kalimat mati sendiri bila tidak ada suara atau aktivitas selama waktu ini, atau saat layar mati, supaya mikrofon tidak menyala terus kalau lupa. Nyalakan lagi manual dari widget. Isi 0 untuk tidak pernah mati otomatis. Bawaan 90.")
        .setView(box).setNegativeButton("Batal", null)
        .setPositiveButton("Simpan") { _, _ ->
            val n = (input.text.toString().trim().toIntOrNull() ?: 90).coerceIn(0, 3600)
            st.edit().putInt("auto_off_s", n).commit()
            toast(if (n == 0) "Auto-off dimatikan" else "Suara mati otomatis setelah $n detik tanpa aktivitas")
        }.show()
}
private fun Activity.geminiSettings() {
    val st = getSharedPreferences("settings", 0)
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
    val key = EditText(this).apply { hint = "API key Gemini"; setText(st.getString("gemini_key", "")); box.addView(this) }
    val model = EditText(this).apply { hint = "Model"; setText(st.getString("gemini_model", VoiceService.MODEL_DEFAULT)); box.addView(this) }
    AlertDialog.Builder(this).setTitle("Gemini Live").setView(box).setNegativeButton("Batal", null)
        .setPositiveButton("Simpan") { _, _ ->
            st.edit().putString("gemini_key", key.text.toString().trim())
                .putString("gemini_model", model.text.toString().trim().ifBlank { VoiceService.MODEL_DEFAULT }).commit()
        }.show()
}
