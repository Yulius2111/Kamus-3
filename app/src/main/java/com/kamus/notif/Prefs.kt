package com.kamus.notif

import android.content.Context
import android.graphics.Color

object Prefs {
    data class Style(
        val source: Int,         // 0 ML Kit, 1 Google (online)
        val keepAlive: Boolean,  // layanan latar permanen + auto start
        val preload: Boolean,    // muat ML Kit ke memori lebih dulu
        val mlWifiOnly: Boolean, // unduh model hanya lewat Wi-Fi
        val underline: Boolean,  // garis bawah hanya untuk hasil online
        val showTitle: Boolean,
        val showSource: Boolean,
        val durationMs: Int,
        val textSp: Int,
        val textColor: Int,
        val bgColor: Int,
        val bgOpacity: Int,      // 20..100 (persen)
        val radiusDp: Int,
        val font: Int,           // 0 sans, 1 serif, 2 mono, 3 sans tebal
        val position: Int,       // 0 bawah, 1 tengah, 2 atas
        val effect: Int,         // 0 tanpa, 1 outline, 2 bayangan, 3 keduanya
        val outlineDp: Int,
        val outlineColor: Int,
        val shadowDp: Int
    )

    private fun sp(c: Context) =
        c.getSharedPreferences("kamus_prefs_v2", Context.MODE_PRIVATE)

    fun load(c: Context): Style {
        val p = sp(c)
        return Style(
            source = p.getInt("mode2", 1),
            keepAlive = p.getBoolean("keep", true),
            preload = p.getBoolean("pre", true),
            mlWifiOnly = p.getBoolean("mlwifi", false),
            underline = p.getBoolean("ul2", true),
            showTitle = p.getBoolean("title", false),
            showSource = p.getBoolean("src", false),
            durationMs = p.getInt("dur", 5000),
            textSp = p.getInt("size", 20),
            textColor = p.getInt("tc", Color.WHITE),
            bgColor = p.getInt("bc", 0xFF4CAF50.toInt()),
            bgOpacity = p.getInt("op", 100),
            radiusDp = p.getInt("rad", 33),
            font = p.getInt("font", 3),
            position = p.getInt("pos", 1),
            effect = p.getInt("fx", 1),
            outlineDp = p.getInt("ow", 4),
            outlineColor = p.getInt("oc", Color.BLACK),
            shadowDp = p.getInt("sr", 4)
        )
    }

    fun save(c: Context, s: Style) {
        sp(c).edit()
            .putInt("mode2", s.source)
            .putBoolean("keep", s.keepAlive)
            .putBoolean("pre", s.preload)
            .putBoolean("mlwifi", s.mlWifiOnly)
            .putBoolean("ul2", s.underline)
            .putBoolean("title", s.showTitle)
            .putBoolean("src", s.showSource)
            .putInt("dur", s.durationMs)
            .putInt("size", s.textSp)
            .putInt("tc", s.textColor)
            .putInt("bc", s.bgColor)
            .putInt("op", s.bgOpacity)
            .putInt("rad", s.radiusDp)
            .putInt("font", s.font)
            .putInt("pos", s.position)
            .putInt("fx", s.effect)
            .putInt("ow", s.outlineDp)
            .putInt("oc", s.outlineColor)
            .putInt("sr", s.shadowDp)
            .apply()
    }
}
