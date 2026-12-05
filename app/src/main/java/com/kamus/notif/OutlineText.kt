package com.kamus.notif

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Teks dengan outline dan/atau bayangan yang bisa diatur. */
class OutlineText(c: Context) : View(c) {
    var message: String = ""
    var sizePx = 40f
    var fillColor = Color.WHITE
    var strokePx = 0f
    var strokeColor = Color.BLACK
    var shadowR = 0f
    var face: Typeface = Typeface.SANS_SERIF
    var maxW = 1000
    var underline = false

    private var layout: StaticLayout? = null

    /** Panggil setelah semua properti diisi. padH/padV = jarak dalam latar. */
    fun prepare(padH: Int, padV: Int) {
        val extra = ceil(strokePx + shadowR * 1.5f).toInt()
        setPadding(padH + extra, padV + extra, padH + extra, padV + extra)

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            typeface = face
        }
        val avail = max(1, maxW - paddingLeft - paddingRight)
        val want = ceil(StaticLayout.getDesiredWidth(message, tp)).toInt()
        val w = min(max(want, 1), avail)
        layout = StaticLayout.Builder.obtain(message, 0, message.length, tp, w)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val l = layout
        if (l == null) {
            setMeasuredDimension(0, 0)
            return
        }
        setMeasuredDimension(
            l.width + paddingLeft + paddingRight,
            l.height + paddingTop + paddingBottom
        )
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        val p = l.paint
        p.isUnderlineText = underline
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())

        val shadowColor = 0xCC000000.toInt()
        if (strokePx > 0f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = strokePx
            p.strokeJoin = Paint.Join.ROUND
            p.color = strokeColor
            if (shadowR > 0f) p.setShadowLayer(shadowR, 0f, shadowR / 3f, shadowColor)
            l.draw(canvas)
            p.clearShadowLayer()
            p.style = Paint.Style.FILL
            p.color = fillColor
            l.draw(canvas)
        } else {
            p.style = Paint.Style.FILL
            p.color = fillColor
            if (shadowR > 0f) p.setShadowLayer(shadowR, 0f, shadowR / 3f, shadowColor)
            l.draw(canvas)
            p.clearShadowLayer()
        }
        canvas.restore()
    }
}
