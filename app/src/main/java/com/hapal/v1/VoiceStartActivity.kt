package com.hapal.v1
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast

// Tanpa tampilan: hanya dipanggil tombol widget untuk memulai rekaman, lalu menutup diri.
// (Android hanya mengizinkan mikrofon di layanan latar bila dimulai dari layar yang tampil.)
class VoiceStartActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (VoiceService.instance != null) { finish(); return }
        if (getSharedPreferences("settings", 0).getString("gemini_key", "").isNullOrBlank()) {
            Toast.makeText(this, "Isi API key Gemini dulu di menu Hapal", Toast.LENGTH_LONG).show(); finish(); return
        }
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isEmpty()) go() else requestPermissions(need.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) go()
        else { Toast.makeText(this, "Izin mikrofon ditolak", Toast.LENGTH_LONG).show(); finish() }
    }

    private fun go() { startForegroundService(Intent(this, VoiceService::class.java)); finish() }
}
