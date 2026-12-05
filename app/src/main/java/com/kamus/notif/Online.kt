package com.kamus.notif

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Google Translate (translate_a/single, client=gtx): online, tanpa key. */
object Google {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", UA)
            val code = c.responseCode
            if (code !in 200..299) throw Exception("Google: HTTP $code")
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun call(q: String, from: String?, to: String): Pair<String, String> {
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx" +
                "&sl=${from ?: "auto"}&tl=$to&dt=t&q=${URLEncoder.encode(q, "UTF-8")}"
        val json = JSONArray(get(url))
        val segs = json.getJSONArray(0)
        val sb = StringBuilder()
        for (i in 0 until segs.length()) sb.append(segs.getJSONArray(i).optString(0, ""))
        return sb.toString().trim() to json.optString(2, "")
    }

    /** `from` = "en" / "id" / null (otomatis). Memblokir: panggil dari thread latar. */
    fun translate(q: String, from: String?): String {
        val to = if (from == "id") "en" else "id"
        var r = try {
            call(q, from, to)
        } catch (e: java.io.IOException) {
            call(q, from, to)
        }
        if (from == null && r.second == "id") r = call(q, null, "en")
        return r.first
    }
}
