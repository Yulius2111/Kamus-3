package com.hapal.v1
import android.app.*
import android.appwidget.AppWidgetManager
import android.content.*
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.widget.*

// Beranda dengan 3 tab: Belajar, Folder (import, export, buka, reset, hapus), Pengaturan (SettingsPanel.kt)
class MainActivity : Activity() {
    private val db by lazy { Db(this) }
    private lateinit var list: ListView
    private lateinit var content: FrameLayout
    private lateinit var dueInfo: TextView
    private lateinit var views: List<View>
    private val tabButtons = ArrayList<Button>()
    private var modeSync: (() -> Unit)? = null
    private var tab = 0
    private var deck: String? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        // "Pilih deck yang dipakai" sudah dihapus: semua folder selalu dipakai, sisa pilihan lama dibersihkan
        getSharedPreferences("settings", 0).edit().remove("off_decks").remove("voice_deck").commit()
        java.io.File(filesDir, "voice_log.tsv").delete()
        // ringkasan latihan suara sudah dihapus: bersihkan notifikasi lama kalau masih ada
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(2)

        // ---- tab Belajar ----
        val learn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(0), dp(14), dp(24)) }
        dueInfo = TextView(this).apply { textSize = 15f; setPadding(dp(4), dp(18), dp(4), dp(8)); setTextColor(0xFF212121.toInt()) }
        learn.addView(dueInfo)
        modeSync = buildModePicker(learn)
        header(learn, "WIDGET")
        menuItem(learn, "Pasang widget di Home", "Tambahkan widget kartu ke layar utama") {
            val m = AppWidgetManager.getInstance(this)
            if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(this, HapalWidget::class.java), null, null))
                toast("Tambahkan manual: tahan layar Home > Widget > Hapal v1")
        }
        menuItem(learn, "Refresh widget", "Perbarui soal di widget sekarang") {
            HapalWidget.refresh(this); refresh(); toast("Widget diperbarui: ${db.due().size} soal")
        }
        header(learn, "BELAJAR")
        menuItem(learn, "Isi Box 1–7", "Lihat kartu di tiap box dan jadwal ulangnya") { startActivity(Intent(this, BoxActivity::class.java)) }

        // ---- tab Folder ----
        list = ListView(this)
        val folder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(4), dp(10), 0) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf<Pair<String, () -> Unit>>(
            "Import file" to { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1) },
            "Export" to { exportYulius() },
            "+ Kartu" to { edit(null) }
        ).forEach { (t, f) ->
            bar.addView(Button(this).apply { text = t; setAllCaps(false); textSize = 13f; setOnClickListener { f() } },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        folder.addView(bar)
        folder.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        views = listOf(ScrollView(this).apply { addView(learn) }, folder, buildSettings())

        // ---- kerangka: isi + tab di bawah ----
        content = FrameLayout(this)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("📚 Belajar", "📁 Folder", "⚙ Pengaturan").forEachIndexed { i, t ->
            val b = Button(this).apply { text = t; setAllCaps(false); textSize = 14f; setOnClickListener { select(i) } }
            tabButtons.add(b)
            tabs.addView(b, LinearLayout.LayoutParams(0, dp(52), 1f))
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(tabs)
        setContentView(root)
        select(0)
    }

    private fun select(i: Int) {
        tab = i
        content.removeAllViews(); content.addView(views[i])
        tabButtons.forEachIndexed { k, b ->
            b.setBackgroundColor(if (k == i) 0xFF00796B.toInt() else 0xFFE0E0E0.toInt())
            b.setTextColor(if (k == i) 0xFFFFFFFF.toInt() else 0xFF424242.toInt())
        }
        if (i == 1) refresh() else title = if (i == 2) "Pengaturan" else "Hapal v1"
    }

    override fun onResume() { super.onResume(); refresh(); modeSync?.invoke() }

    private fun refresh() {
        val all = db.query()
        fun inside(c: Card, d: String) = c.deck == d || c.deck.startsWith("$d/")
        while (deck != null && all.none { inside(it, deck!!) }) deck = parent(deck!!)
        val d = deck
        val prefix = if (d == null) "" else "$d/"
        val folders = all.filter { it.deck.startsWith(prefix) && it.deck != d }
            .groupingBy { it.deck.removePrefix(prefix).substringBefore('/') }.eachCount().toList()
        val cards = if (d == null) emptyList() else all.filter { it.deck == d }
        val back = if (d == null) 0 else 1
        if (tab == 1) title = d?.substringAfterLast('/') ?: "Folder · ${all.size} kartu"
        dueInfo.text = "Hari ini ${db.doneToday()}" + (if (db.dailyTarget() > 0) "/${db.dailyTarget()}" else "") + " · antre ${db.due().size} · total ${all.size} kartu"
        show((if (d == null) emptyList() else listOf("← Kembali")) +
            folders.map { "📁 ${it.first}  (${it.second})" } +
            cards.map { "${it.word}  · box ${it.box}" }) { i ->
            when {
                i < back -> up()
                i - back < folders.size -> deckMenu(prefix + folders[i - back].first)
                else -> cardMenu(cards[i - back - folders.size])
            }
        }
        HapalWidget.render(this)
    }
    // format Yulius: kartu + gambar + level box & jadwal + pengaturan + token, satu file .yulius
    private fun exportYulius() {
        AlertDialog.Builder(this).setTitle("Export format Yulius")
            .setMessage("Semua kartu, gambar, level box dan jadwal ulang, pengaturan, alias suara, serta API key Gemini disimpan dalam satu file .yulius. File ini sebenarnya ZIP berisi folder text dan images; ganti namanya jadi .zip kalau ingin membukanya.\n\nAPI key tersimpan sebagai teks biasa di dalam file, jadi simpan file ini dengan aman dan jangan dibagikan.")
            .setPositiveButton("Export") { _, _ ->
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "hapal-$stamp.${Yulius.EXT}"), 2)
            }.setNegativeButton("Batal", null).show()
    }
    private fun parent(d: String) = if ('/' in d) d.substringBeforeLast('/') else null
    private fun up() { deck = deck?.let { parent(it) }; refresh() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (tab == 1 && deck != null) up() else if (tab != 0) select(0) else super.onBackPressed() }

    private fun show(items: List<String>, click: (Int) -> Unit) {
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        list.setOnItemClickListener { _, _, i, _ -> click(i) }
    }
    private fun menu(t: String, vararg items: Pair<String, () -> Unit>) {
        AlertDialog.Builder(this).setTitle(t).setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show()
    }
    private fun confirm(t: String, f: () -> Unit) {
        AlertDialog.Builder(this).setMessage(t).setPositiveButton("Ya") { _, _ -> f(); HapalWidget.refresh(this); refresh() }.setNegativeButton("Batal", null).show()
    }
    private fun deckMenu(d: String) {
        val where = "deck=? OR substr(deck,1,length(?))=?"
        val args = arrayOf(d, "$d/", "$d/")
        val name = d.substringAfterLast('/')
        menu(name,
            "Buka folder" to { deck = d; refresh() },
            "Reset progres" to { confirm("Reset progres $name?") { db.reset(where, *args) } },
            "Hapus folder" to { confirm("Hapus $name beserta isinya?") { db.delete(where, *args) } })
    }
    private fun cardMenu(c: Card) = menu(c.word,
        "Edit" to { edit(c) },
        "Reset progres" to { confirm("Reset ${c.word}?") { db.reset("id=?", "${c.id}") } },
        "Hapus kartu" to { confirm("Hapus ${c.word}?") { db.delete("id=?", "${c.id}") } })

    private fun edit(c: Card?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
        val f = listOf("Kata" to c?.word, "Kalimat" to c?.sentence, "Petunjuk huruf" to c?.hint).map { (h, t) ->
            EditText(this).apply { hint = h; setText(t ?: ""); box.addView(this) }
        }
        AlertDialog.Builder(this).setView(box).setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
            val word = f[0].text.toString().trim()
            if (word.isNotEmpty()) {
                db.save(c?.id, ContentValues().apply {
                    if (c == null) put("deck", deck ?: "Manual")
                    put("word", word); put("sentence", f[1].text.toString())
                    put("hint", f[2].text.toString().ifBlank { "......" + word.last() })
                })
                HapalWidget.refresh(this)
                refresh()
            }
        }.show()
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (res != RESULT_OK) return
        if (req == 2) {
            toast("Mengexport…")
            val app = applicationContext
            Thread {
                val msg = try {
                    val n = contentResolver.openOutputStream(uri, "wt")!!.use { Yulius.export(app, it) }
                    "$n kartu beserta progres & pengaturan di-export"
                } catch (e: Exception) { "Gagal export: ${e.message}" }
                runOnUiThread { toast(msg) }
            }.start()
            return
        }
        val name = try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "deck.lxf"
        } catch (e: Exception) { "deck.lxf" }
        if (name.substringAfterLast('.').equals(Yulius.EXT, true)) {
            toast("Mengimport…")
            val app = applicationContext
            Thread {
                val msg = try {
                    val r = contentResolver.openInputStream(uri)!!.use { Yulius.import(app, it) }
                    "Yulius: ${r.added} kartu baru, ${r.updated} diperbarui progresnya, ${r.settings} pengaturan dipulihkan"
                } catch (e: Exception) { "Gagal import: ${e.message}" }
                HapalWidget.refresh(app)
                runOnUiThread { toast(msg); recreate() }
            }.start()
            return
        }
        try {
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            toast("${Importer.import(this, bytes, name)} kartu diimport")
        } catch (e: Exception) { toast("Gagal import: ${e.message}") }
        HapalWidget.refresh(this)
        refresh()
    }
}
