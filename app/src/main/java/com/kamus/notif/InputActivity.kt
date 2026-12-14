package com.kamus.notif

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bar ketik di atas keyboard: [kolom] [bintik] [Eng/Ind].
 * Bintik abu-abu = sekali pakai. Tahan -> biru = standby: bar tetap ada setelah Enter dan layar mati.
 * Standby berakhir kalau bintik ditahan lagi, tombol kembali, atau app dimatikan sistem.
 */
class InputActivity : Activity() {

    companion object {
        // Sengaja hanya di memori: kalau sistem mematikan app, standby ikut mati
        private var standby = false
        private var english = true
    }

    private lateinit var et: EditText

    // Terjemahan langsung saat mengetik / memilih saran keyboard
    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool()
    private val seq = AtomicInteger()
    private var pending: Runnable? = null
    private var suppress = false

    /** Jadwalkan terjemahan live; ketikan berikutnya membatalkan yang lama. */
    private fun scheduleLive() {
        pending?.let { ui.removeCallbacks(it) }
        pending = null
        val app = applicationContext
        val q = et.text.toString().trim()
        val my = seq.incrementAndGet()
        if (q.isEmpty()) {
            Toaster.dismiss(app)
            return
        }
        val from = if (english) "en" else "id"
        val r = Runnable {
            pool.execute {
                if (my == seq.get()) Lookup.run(app, q, from, live = true) { my == seq.get() }
            }
        }
        pending = r
        // ML Kit offline cepat -> jeda pendek; Google online -> jeda lebih panjang supaya hemat panggilan jaringan
        ui.postDelayed(r, if (Prefs.load(app).source == 1) 300L else 120L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()

        // Default selalu Eng, kecuali sedang standby
        if (!standby && savedInstanceState == null) english = true

        // Selagi keyboard muncul, ML Kit dimuat ke memori supaya terjemahan langsung jalan
        if (Prefs.load(app).preload) Thread { MlKit.warmUp() }.start()

        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val fg = if (night) Color.WHITE else Color.BLACK

        val root = FrameLayout(this)
        // Ketuk di luar bar: standby -> disembunyikan saja, biasa -> ditutup
        root.setOnClickListener { if (standby) moveTaskToBack(true) else finish() }

        et = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textSize = 18f
            setTextColor(fg)
            background = null
            setPadding(px(16), px(14), px(8), px(14))
        }

        val dot = Dot(this).apply {
            on = standby
            setOnLongClickListener {
                standby = !standby
                on = standby
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                // Layanan latar membantu proses bertahan selama standby
                if (standby) KeepAliveService.start(app)
                else if (!Prefs.load(app).keepAlive) KeepAliveService.stop(app)
                true
            }
        }

        val lang = TextView(this).apply {
            text = if (english) "Eng" else "Ind"
            textSize = 18f
            setTextColor(fg)
            gravity = Gravity.CENTER
            minWidth = px(60)
            setPadding(px(4), 0, px(16), 0)
            setOnClickListener {
                english = !english
                text = if (english) "Eng" else "Ind"
                scheduleLive()
            }
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(if (night) 0xFF2B2B2B.toInt() else 0xFFF1F3F9.toInt())
            isClickable = true // ketukan di bar tidak diteruskan ke latar
            addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(dot, LinearLayout.LayoutParams(px(48), px(48)))
            addView(lang, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(48)))
        }
        root.addView(
            bar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)

        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (!suppress) scheduleLive() }
        })

        et.setOnEditorActionListener { v, _, _ ->
            val q = v.text.toString().trim()
            val from = if (english) "en" else "id"
            // batalkan terjemahan live yang masih menunggu / berjalan
            pending?.let { ui.removeCallbacks(it) }
            pending = null
            seq.incrementAndGet()
            if (!standby) Toaster.keyboardOpen = false // hasil akhir tampil di posisi pilihan, bukan di atas
            if (standby) {
                suppress = true // mengosongkan kolom tidak boleh menyembunyikan hasil
                et.text.clear()
                suppress = false
            }
            if (q.isNotEmpty()) Thread { Lookup.run(app, q, from) }.start()
            if (!standby) {
                // keyboard dan bar hilang seketika, tanpa animasi
                getSystemService(InputMethodManager::class.java)
                    .hideSoftInputFromWindow(et.windowToken, 0)
                finish()
                overridePendingTransition(0, 0)
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        Toaster.keyboardOpen = true
    }

    override fun onPause() {
        super.onPause()
        Toaster.keyboardOpen = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        et.requestFocus()
        // Jeda singkat supaya keyboard juga muncul lagi setelah layar dinyalakan
        et.postDelayed({
            getSystemService(InputMethodManager::class.java)
                .showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
        }, 100)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        standby = false
        finish()
    }

    override fun onStop() {
        super.onStop()
        if (!standby && !isFinishing && !isChangingConfigurations) finish()
    }

    /** Bintik status: abu-abu = mati, biru = standby. */
    private class Dot(c: Context) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var on = false
            set(v) {
                field = v
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            paint.color = if (on) 0xFF1A73E8.toInt() else 0xFF9AA0A6.toInt()
            canvas.drawCircle(width / 2f, height / 2f, 7 * resources.displayMetrics.density, paint)
        }
    }
}
