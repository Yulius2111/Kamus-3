package com.kamus.notif

import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.content.pm.PackageManager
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
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tab: ML Kit, Kata saya, Pengaturan. */
class MainActivity : Activity() {

    private class ModelRow(val lang: String, val label: String) {
        lateinit var info: TextView
        lateinit var btn: Button
        var downloaded = false
        var busy = false
    }

    private lateinit var st: Prefs.Style
    private lateinit var target: LinearLayout
    private lateinit var boxes: List<LinearLayout>
    private lateinit var tabButtons: List<Button>
    private lateinit var wordsCount: TextView
    private lateinit var wordsList: LinearLayout
    private lateinit var mlTotal: TextView
    private lateinit var permBtn: Button
    private lateinit var assistBtn: Button
    private lateinit var batteryBtn: Button
    private lateinit var mlCache: TextView
    private lateinit var mlCheck: TextView
    private var currentTab = 0

    private val modelRows = ArrayList<ModelRow>()
    private val reqExport = 77

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun update(s: Prefs.Style) {
        st = s
        Prefs.save(this, s)
    }

    private fun mb(b: Long) = String.format(Locale.US, "%.1f MB", b / 1048576.0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        st = Prefs.load(this)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(page) })

        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        page.addView(tabRow)

        boxes = listOf(newBox(), newBox(), newBox())
        val names = listOf("ML Kit", "Kata saya", "Pengaturan")
        tabButtons = names.mapIndexed { i, n ->
            Button(this).apply {
                text = n
                isAllCaps = false
                setOnClickListener { showTab(i) }
            }
        }
        for (b in tabButtons) {
            tabRow.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        for (b in boxes) page.addView(b)

        target = boxes[0]; buildMl()
        target = boxes[1]; buildWords()
        target = boxes[2]; buildSettings()
        showTab(0)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 5)
        if (st.keepAlive) KeepAliveService.start(this)
    }

    private fun newBox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun showTab(i: Int) {
        currentTab = i
        for ((j, b) in boxes.withIndex()) b.visibility = if (j == i) View.VISIBLE else View.GONE
        for ((j, b) in tabButtons.withIndex()) b.alpha = if (j == i) 1f else 0.55f
        if (i == 0) refreshMl()
        if (i == 1) refreshWords()
    }

    // ================= TAB 1: ML KIT =================

    private fun buildMl() {
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val rb0 = RadioButton(this).apply { text = "ML Kit (offline)"; id = View.generateViewId() }
        val rb1 = RadioButton(this).apply { text = "Google (online)"; id = View.generateViewId() }
        group.addView(rb0)
        group.addView(rb1)
        group.check(if (st.source == 1) rb1.id else rb0.id)
        group.setOnCheckedChangeListener { _, checked ->
            update(st.copy(source = if (checked == rb1.id) 1 else 0))
        }
        target.addView(group)

        switch("Unduh hanya lewat Wi-Fi", st.mlWifiOnly) { update(st.copy(mlWifiOnly = it)) }

        for ((lang, label) in listOf(MlKit.EN to "Inggris", MlKit.ID to "Indonesia")) {
            val r = ModelRow(lang, label)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, 0)
            }
            r.info = TextView(this).apply { textSize = 16f; text = "$label\n…" }
            r.btn = Button(this).apply {
                isAllCaps = false
                text = "…"
                setOnClickListener { onModelButton(r) }
            }
            row.addView(r.info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(r.btn, LinearLayout.LayoutParams(dp(110), LinearLayout.LayoutParams.WRAP_CONTENT))
            target.addView(row)
            modelRows.add(r)
        }

        mlTotal = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(16), 0, 0)
        }
        target.addView(mlTotal)

        mlCache = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(8), 0, 0)
        }
        target.addView(mlCache)
        button("Bersihkan cache") {
            MlKit.clearCache(this)
            renderMl()
        }
        button("Cek") { checkNow() }
        mlCheck = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(8), 0, 0)
        }
        target.addView(mlCheck)
    }

    private fun onModelButton(r: ModelRow) {
        r.busy = true
        r.btn.isEnabled = false
        if (r.downloaded) {
            r.info.text = "${r.label}\nmenghapus…"
            MlKit.delete(r.lang) { e ->
                r.busy = false
                if (e != null) Toast.makeText(this, "Gagal: $e", Toast.LENGTH_LONG).show()
                refreshMl()
            }
        } else {
            r.info.text = "${r.label}\nmengunduh…"
            MlKit.download(r.lang, st.mlWifiOnly) { e ->
                r.busy = false
                if (e != null) Toast.makeText(this, "Gagal: $e", Toast.LENGTH_LONG).show()
                MlKit.clearCache(this)
                if (e == null) Thread { MlKit.warmUp() }.start()
                refreshMl()
            }
        }
    }

    private fun refreshMl() {
        var pending = modelRows.size
        for (r in modelRows) {
            MlKit.isDownloaded(r.lang) { ok ->
                r.downloaded = ok
                pending--
                if (pending == 0) renderMl()
            }
        }
    }

    private fun checkNow() {
        val app = applicationContext
        mlCheck.text = "memeriksa…"
        Thread {
            val test = try {
                "✓ " + MlKit.translate("hello", "en").take(30)
            } catch (e: Exception) {
                "✗"
            }
            runOnUiThread {
                mlCheck.text = "Tes ML Kit: $test"
            }
        }.start()
    }

    private fun renderMl() {
        val app = applicationContext
        Thread {
            val sizes = modelRows.map { MlKit.sizeOf(app, it.lang) }
            val total = MlKit.totalSize(app)
            val cache = MlKit.cacheSize(app)
            runOnUiThread {
                for ((i, r) in modelRows.withIndex()) {
                    if (r.busy) continue
                    val s = if (r.downloaded) "✓ " + (if (sizes[i] > 0) mb(sizes[i]) else "terunduh") else "✗"
                    r.info.text = "${r.label}\n$s"
                    r.btn.text = if (r.downloaded) "Hapus" else "Unduh"
                    r.btn.isEnabled = true
                }
                mlTotal.text = "Model: ${mb(total)}"
                mlCache.text = "Cache: ${mb(cache)}"
            }
        }.start()
    }

    // ================= TAB 2: KATA SAYA =================

    private fun buildWords() {
        wordsCount = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(12), 0, dp(4))
        }
        target.addView(wordsCount)
        button("Ekspor Excel") { exportXlsx() }
        button("Hapus semua") {
            AlertDialog.Builder(this)
                .setMessage("Hapus semua kata?")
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
        wordsCount.text = "${list.size} kata"
        wordsList.removeAllViews()
        for (e in shown) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val tv = TextView(this).apply {
                text = "${e.word} → ${e.meaning}\n${e.source}"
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
            Toast.makeText(this, "Kosong", Toast.LENGTH_SHORT).show()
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

    // ================= TAB 3: PENGATURAN =================

    private fun buildSettings() {
        permBtn = button("Izinkan tampil di atas app lain") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        button("Tambahkan tile") { addTile() }
        assistBtn = button("Jadikan asisten default (geser pojok bawah)") { openAssistSettings() }

        switch("Muat ML Kit lebih dulu (saat kolom ketik dibuka)", st.preload) { update(st.copy(preload = it)) }
        switch("Selalu aktif di latar (tidak dimatikan sistem)", st.keepAlive) {
            update(st.copy(keepAlive = it))
            if (it) KeepAliveService.start(this) else KeepAliveService.stop(this)
        }
        batteryBtn = button("Abaikan optimasi baterai") {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            } catch (ignored: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        button("Mulai otomatis saat HP nyala") { openAutoStart() }

        switch("Garis bawah (hanya hasil online)", st.underline) { update(st.copy(underline = it)) }
        switch("Tampilkan judul", st.showTitle) { update(st.copy(showTitle = it)) }
        switch("Tampilkan sumber", st.showSource) { update(st.copy(showSource = it)) }

        seek("Lama tampil", 1, 15, st.durationMs / 1000, { "$it detik" }) {
            update(st.copy(durationMs = it * 1000))
        }
        seek("Ukuran font", 10, 60, st.textSp, { "$it sp" }) { update(st.copy(textSp = it)) }
        seek("Opasitas latar", 20, 100, st.bgOpacity, { "$it%" }) { update(st.copy(bgOpacity = it)) }
        seek("Sudut membulat", 0, 40, st.radiusDp, { "$it dp" }) { update(st.copy(radiusDp = it)) }

        spinner("Font", arrayOf("Sans", "Serif", "Mono", "Sans tebal"), st.font) {
            update(st.copy(font = it))
        }
        spinner("Posisi", arrayOf("Bawah", "Tengah", "Atas"), st.position) {
            update(st.copy(position = it))
        }
        spinner("Efek teks", arrayOf("Tidak ada", "Outline", "Bayangan", "Outline + bayangan"), st.effect) {
            update(st.copy(effect = it))
        }
        seek("Tebal outline", 1, 8, st.outlineDp, { "$it dp" }) { update(st.copy(outlineDp = it)) }
        seek("Kekuatan bayangan", 1, 12, st.shadowDp, { "$it dp" }) { update(st.copy(shadowDp = it)) }

        colorField("Warna teks", st.textColor) { update(st.copy(textColor = it)) }
        colorField("Warna outline", st.outlineColor) { update(st.copy(outlineColor = it)) }
        colorField("Warna latar", st.bgColor) { update(st.copy(bgColor = it)) }

        button("Coba tampilkan") {
            Toaster.show(
                this,
                (if (st.showTitle) "hello\n" else "") + "halo" + (if (st.showSource) "\nvia Google" else ""),
                underline = st.underline
            )
        }
    }

    // ================= UMUM =================

    override fun onResume() {
        super.onResume()
        permBtn.text = if (Settings.canDrawOverlays(this)) "✓ Izin tampil aktif"
        else "Izinkan tampil di atas app lain"
        assistBtn.text = if (isDefaultAssistant()) "✓ Asisten default aktif"
        else "Jadikan asisten default (geser pojok bawah)"
        batteryBtn.text = if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
            "✓ Optimasi baterai diabaikan" else "Abaikan optimasi baterai"
        if (currentTab == 0) refreshMl()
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

    /** Layar "mulai otomatis" milik pabrikan (Tecno/Transsion dll.); kalau tidak ada, buka info app. */
    private fun openAutoStart() {
        val names = listOf(
            "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
            "com.itel.autostart" to "com.itel.autostart.AutoStartActivity",
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
        )
        for ((pkg, cls) in names) {
            try {
                startActivity(Intent().setComponent(ComponentName(pkg, cls)))
                return
            } catch (ignored: Exception) {
            }
        }
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        } catch (ignored: Exception) {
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
            Toast.makeText(this, "Tambahkan lewat Edit di Quick Settings", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- helper UI ----------

    private fun button(t: String, onClick: () -> Unit): Button {
        val b = Button(this).apply {
            text = t
            isAllCaps = false
            setOnClickListener { onClick() }
        }
        target.addView(b)
        return b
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
