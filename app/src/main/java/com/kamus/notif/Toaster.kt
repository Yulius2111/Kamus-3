package com.kamus.notif

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast

/**
 * Menampilkan hasil seperti toast, tapi gayanya bisa diatur.
 * Toast bawaan Android 11+ tidak boleh dikustom, jadi dipakai overlay
 * (butuh izin "Tampil di atas app lain"). Tanpa izin -> toast standar.
 */
object Toaster {
    private val handler = Handler(Looper.getMainLooper())
    private var current: View? = null
    private var remover: Runnable? = null

    /** true saat bar input + keyboard tampil: hasil dipindah ke atas supaya tidak tertutup. */
    @Volatile
    var keyboardOpen = false

    fun show(ctx: Context, text: String, underline: Boolean = false) {
        val app = ctx.applicationContext
        handler.post { showNow(app, text, underline) }
    }

    /** Sembunyikan hasil yang sedang tampil (mis. kolom dikosongkan). */
    fun dismiss(ctx: Context) {
        val app = ctx.applicationContext
        handler.post { hide(app) }
    }

    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    private fun showNow(c: Context, msg: String, ul: Boolean) {
        // Tampilan lama dicopot SETELAH yang baru terpasang, supaya hasil live tidak berkedip
        val old = current
        remover?.let { handler.removeCallbacks(it) }
        remover = null
        current = null
        fun dropOld() {
            old?.let {
                try { c.getSystemService(WindowManager::class.java).removeView(it) } catch (ignored: Exception) {}
            }
        }
        if (!Settings.canDrawOverlays(c)) {
            dropOld()
            Toast.makeText(c, msg, Toast.LENGTH_LONG).show()
            return
        }
        val s = Prefs.load(c)
        val dm = c.resources.displayMetrics

        val bg = GradientDrawable().apply {
            val a = s.bgOpacity * 255 / 100
            setColor(Color.argb(a, Color.red(s.bgColor), Color.green(s.bgColor), Color.blue(s.bgColor)))
            cornerRadius = dp(c, s.radiusDp).toFloat()
        }
        val tf = when (s.font) {
            1 -> Typeface.SERIF
            2 -> Typeface.MONOSPACE
            3 -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            else -> Typeface.SANS_SERIF
        }
        val useStroke = s.effect == 1 || s.effect == 3
        val useShadow = s.effect == 2 || s.effect == 3

        val tv = OutlineText(c).apply {
            message = msg
            underline = ul
            sizePx = s.textSp * dm.scaledDensity
            fillColor = s.textColor
            face = tf
            strokePx = if (useStroke) s.outlineDp * dm.density else 0f
            strokeColor = s.outlineColor
            shadowR = if (useShadow) s.shadowDp * dm.density else 0f
            maxW = (dm.widthPixels * 0.92f).toInt()
            background = bg
            prepare(dp(c, 18), dp(c, 12))
        }

        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        when (if (keyboardOpen) 2 else s.position) {
            1 -> lp.gravity = Gravity.CENTER
            2 -> {
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.y = dp(c, 80)
            }
            else -> {
                lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                lp.y = dp(c, 100)
            }
        }

        try {
            val wm = c.getSystemService(WindowManager::class.java)
            wm.addView(tv, lp)
            current = tv
            dropOld()
            val r = Runnable { hide(c) }
            remover = r
            handler.postDelayed(r, s.durationMs.toLong())
        } catch (e: Exception) {
            dropOld()
            Toast.makeText(c, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun hide(c: Context) {
        remover?.let { handler.removeCallbacks(it) }
        remover = null
        current?.let {
            try {
                c.getSystemService(WindowManager::class.java).removeView(it)
            } catch (ignored: Exception) {
            }
        }
        current = null
    }
}
