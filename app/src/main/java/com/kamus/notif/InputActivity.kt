package com.kamus.notif

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout

/** Kolom ketik di atas keyboard. Enter -> hasil tampil sebagai toast. */
class InputActivity : Activity() {

    private lateinit var et: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val d = resources.displayMetrics.density

        // Selagi keyboard muncul, ML Kit dimuat ke memori supaya terjemahan langsung jalan
        if (Prefs.load(app).preload) Thread { MlKit.warmUp() }.start()

        val root = FrameLayout(this)
        root.setOnClickListener { finish() }

        et = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textSize = 18f
            val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            setTextColor(if (night) Color.WHITE else Color.BLACK)
            background = ColorDrawable(if (night) 0xFF2B2B2B.toInt() else 0xFFF1F3F9.toInt())
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }
        root.addView(
            et,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)

        et.setOnEditorActionListener { v, _, _ ->
            val q = v.text.toString().trim()
            if (q.isNotEmpty()) Thread { Lookup.run(app, q) }.start()
            finish()
            true
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        et.requestFocus()
        et.post {
            getSystemService(InputMethodManager::class.java)
                .showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing) finish()
    }
}
