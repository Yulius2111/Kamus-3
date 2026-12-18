package com.hapal.v1
import android.content.*
import android.database.sqlite.*
import java.io.File

data class Card(val id: Long, val deck: String, val word: String, val sentence: String, val hint: String, val image: String?, val box: Int, val next: Long, val later: Long = 0)

class Db(c: Context) : SQLiteOpenHelper(c.applicationContext, "hapal.db", null, 2) {
    private val appCtx = c.applicationContext
    override fun onCreate(d: SQLiteDatabase) { d.execSQL("CREATE TABLE cards(id INTEGER PRIMARY KEY AUTOINCREMENT,deck TEXT,word TEXT,sentence TEXT,hint TEXT,imagePath TEXT,box INTEGER DEFAULT 0,nextReviewTimestamp INTEGER DEFAULT 0)"); onUpgrade(d, 1, 2) }
    override fun onUpgrade(d: SQLiteDatabase, a: Int, b: Int) { d.execSQL("ALTER TABLE cards ADD COLUMN later INTEGER DEFAULT 0") }

    fun query(where: String? = null, vararg args: String, order: String = "id"): List<Card> =
        readableDatabase.query("cards", null, where, args, null, null, order).use {
            buildList { while (it.moveToNext()) add(Card(it.getLong(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getInt(6), it.getLong(7), it.getLong(8))) }
        }
    // deck yang tidak dicentang (menu "Pilih deck yang dipakai") tidak ikut jadi soal; deck baru otomatis ikut
    fun offDecks(): Set<String> = appCtx.getSharedPreferences("settings", 0).getStringSet("off_decks", emptySet()) ?: emptySet()
    // batas kartu berbeda per hari (ulangan + baru); bawaan 100, 0 = tanpa batas
    fun dailyTarget(): Int = appCtx.getSharedPreferences("settings", 0).getInt("daily_limit", 100)
    private fun today() = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
    // id kartu yang sudah dijawab hari ini; "newtoday" = yang saat dijawab pertama masih box 0. Kosong saat ganti hari
    private fun ids(name: String): Set<String> = appCtx.getSharedPreferences(name, 0).let { p ->
        if (p.getString("date", null) == today()) p.getStringSet("ids", emptySet()) ?: emptySet() else emptySet()
    }
    private fun mark(name: String, id: Long) {
        val set = HashSet(ids(name) + "$id")
        appCtx.getSharedPreferences(name, 0).edit().putString("date", today()).putStringSet("ids", set).commit()
    }
    fun doneToday(): Int = (ids("donetoday") + ids("newtoday")).size

    // Antrean: ulangan urut waktu jadwal (paling lama jatuh tempo keluar dulu), lalu kartu baru.
    // Dipotong di batas harian; kartu yang sudah dijawab hari ini tapi belum lulus tetap boleh muncul lagi.
    fun due(): List<Card> {
        val off = offDecks()
        val all = query("box<=7 AND nextReviewTimestamp<=?", System.currentTimeMillis().toString(), order = "nextReviewTimestamp, id")
            .let { if (off.isEmpty()) it else it.filter { c -> c.deck !in off } }
        val (fresh, reviews) = all.partition { it.box == 0 }
        val queue = reviews + fresh
        val limit = dailyTarget()
        if (limit <= 0) return queue
        val done = ids("donetoday") + ids("newtoday")
        var room = maxOf(0, limit - done.size)
        return queue.filter { "${it.id}" in done || room-- > 0 }
    }
    fun get(id: Long) = query("id=?", "$id").firstOrNull()

    // mengembalikan id kartu (baru atau yang diubah)
    fun save(id: Long?, v: ContentValues): Long =
        if (id == null) writableDatabase.insert("cards", null, v) else { writableDatabase.update("cards", v, "id=$id", null); id }
    fun progress(id: Long, box: Int, next: Long, later: Long): Long {
        // setiap kartu yang dijawab dihitung sekali untuk hari ini
        if (readableDatabase.rawQuery("SELECT box FROM cards WHERE id=?", arrayOf("$id")).use { it.moveToFirst() && it.getInt(0) == 0 }) mark("newtoday", id)
        mark("donetoday", id)
        return save(id, ContentValues().apply { put("box", box); put("nextReviewTimestamp", next); put("later", later) })
    }
    fun reset(where: String?, vararg args: String) {
        writableDatabase.update("cards", ContentValues().apply { put("box", 0); put("nextReviewTimestamp", 0); put("later", 0) }, where, args)
    }
    fun delete(where: String?, vararg args: String) {
        val images = query(where, *args).mapNotNull { it.image }
        writableDatabase.delete("cards", where, args)
        images.forEach { File(it).delete() }
    }
}
