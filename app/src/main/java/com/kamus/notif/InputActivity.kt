package com.kamus.notif

import android.app.Activity
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout

/**
 * Kalau ada teks tersalin/terpilih yang pendek -> langsung diterjemahkan, tanpa keyboard.
 * Kalau tidak -> kolom kosong di atas keyboard. Enter -> hasil tampil sebagai toast.
 */
class InputActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var et: EditText
    private var decided = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext

        // Dari tile: tutup diri dulu agar app di bawah aktif lagi, lalu minta sesi asisten
        // untuk membaca teks yang sedang disorot (hasilnya membuka activity ini lagi tanpa "probe").
        if (intent.getBooleanExtra("probe", false)) {
            decided = true
            Handler(Looper.getMainLooper()).postDelayed({
                if (!DictVoiceService.requestAssist()) {
                    try {
                        startActivity(
                            Intent(app, InputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (ignored: Exception) {
                    }
                }
            }, 350)
            finish()
            return
        }
        Thread { Dict.get(app) }.start() // muat kamus selagi menunggu

        val d = resources.displayMetrics.density

        root = FrameLayout(this)
        root.setOnClickListener { finish() } // ketuk di luar kolom = tutup
        root.visibility = View.INVISIBLE      // tampil hanya jika tidak ada teks tersalin

        et = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textSize = 18f
            val night = (resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
            setTextColor(if (night) Color.WHITE else Color.BLACK)
            background = ColorDrawable(if (night) 0xFF2B2B2B.toInt() else 0xFFF1F3F9.toInt())
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
        root.addView(et, lp)
        setContentView(root)

        et.setOnEditorActionListener { v, _, _ ->
            val q = v.text.toString().trim()
            if (q.isNotEmpty()) Thread { Lookup.run(app, q, Origin.TYPED) }.start()
            finish()
            true
        }
    }

    // Clipboard hanya bisa dibaca saat jendela ini sudah fokus (aturan Android 10+).
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || decided) return
        decided = true
        val text = directText()
        if (text != null) {
            val app = applicationContext
            Thread { Lookup.run(app, text, Origin.COPIED) }.start()
            finish()
        } else {
            showInput()
        }
    }

    private fun showInput() {
        root.visibility = View.VISIBLE
        et.requestFocus()
        et.post {
            getSystemService(InputMethodManager::class.java)
                .showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    // ---------- teks langsung ----------

    private fun clean(s: String): String =
        s.trim { it.isWhitespace() || it in ",.;:!?\"'()[]{}“”‘’" }

    private fun wordsOk(s: String, max: Int): Boolean {
        val n = s.split(Regex("\\s+")).count { it.isNotEmpty() }
        return n in 1..max
    }

    private fun directText(): String? {
        val st = Prefs.load(this)
        val any = intent.getBooleanExtra("any", false) // dari tombol mengambang: tanpa batas kata/umur
        if (!st.clipEnabled && !any) return null
        val maxWords = if (any) 100 else st.clipMaxWords

        // 1) teks yang sedang disorot (dari gestur asisten), kalau terbaca
        intent.getStringExtra("sel")?.let {
            val c = clean(it)
            if (wordsOk(c, 100)) return c // sorotan eksplisit: tanpa batas kata
        }

        // 2) teks tersalin
        val cm = getSystemService(ClipboardManager::class.java) ?: return null
        val clip = try {
            cm.primaryClip
        } catch (ignored: Exception) {
            null
        } ?: return null
        if (clip.itemCount == 0) return null
        val raw = clip.getItemAt(0).coerceToText(this)?.toString() ?: return null

        val ts = if (Build.VERSION.SDK_INT >= 26) cm.primaryClipDescription?.timestamp ?: 0L else 0L
        if (!any && ts > 0 && st.clipMaxAgeSec > 0 &&
            System.currentTimeMillis() - ts > st.clipMaxAgeSec * 1000L
        ) return null

        val c = clean(raw)
        if (!wordsOk(c, maxWords)) return null

        val key = "$ts:${raw.hashCode()}"
        if (key == Prefs.lastClip(this)) return null // sudah pernah diterjemahkan
        Prefs.setLastClip(this, key)
        return c
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing) finish()
    }
}
