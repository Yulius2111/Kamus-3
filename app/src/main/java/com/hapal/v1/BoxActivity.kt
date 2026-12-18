package com.hapal.v1
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

// Isi Box 1-7: tujuh tab, tiap tab menampilkan kartu yang sedang ada di box itu
class BoxActivity : Activity() {
    private val db by lazy { Db(this) }
    private lateinit var info: TextView
    private lateinit var list: ListView
    private val tabs = ArrayList<Button>()
    private var sel = 1
    private var byBox: Map<Int, List<Card>> = emptyMap()
    // jeda ulang tiap box (hari), sama dengan jadwal di HapalWidget.right
    private val days = intArrayOf(0, 1, 2, 3, 7, 14, 30, 90, 0)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        title = "Isi Box 1–7"
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(8), px(8), px(8), 0) }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (b in 1..7) {
            val t = Button(this).apply {
                isAllCaps = false; textSize = 13f; minWidth = 0; minimumWidth = 0; setPadding(0, px(6), 0, px(6))
                setOnClickListener { sel = b; render() }
            }
            tabs.add(t)
            bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(px(2), 0, px(2), 0) })
        }
        info = TextView(this).apply { textSize = 14f; setPadding(px(8), px(10), px(8), px(6)) }
        list = ListView(this)
        root.addView(bar); root.addView(info); root.addView(list)
        setContentView(root)
    }

    override fun onResume() { super.onResume(); byBox = db.query().groupBy { it.box }; render() }

    private fun render() {
        tabs.forEachIndexed { i, t ->
            val b = i + 1
            val on = b == sel
            t.text = "$b\n(${byBox[b]?.size ?: 0})"
            t.setBackgroundColor(if (on) 0xFF7A3E2C.toInt() else 0xFFEADFD9.toInt())
            t.setTextColor(if (on) Color.WHITE else 0xFF1B1B30.toInt())
        }
        val cards = (byBox[sel] ?: emptyList()).sortedWith(compareBy({ it.next }, { it.word.lowercase() }))
        val every = if (days[sel] == 1) "tiap hari" else "tiap ${days[sel]} hari"
        info.text = "Box $sel · diulang $every · ${cards.size} kartu\n" +
            "Baru (box 0): ${byBox[0]?.size ?: 0}  ·  Hafal (box 8): ${byBox[8]?.size ?: 0}"
        val now = System.currentTimeMillis()
        val fmt = SimpleDateFormat("d MMM yyyy", Locale("id", "ID"))
        list.adapter = object : ArrayAdapter<Card>(this, android.R.layout.simple_list_item_2, android.R.id.text1, cards) {
            override fun getView(pos: Int, v: View?, parent: ViewGroup): View {
                val row = super.getView(pos, v, parent)
                val c = cards[pos]
                row.findViewById<TextView>(android.R.id.text1).text = c.word
                row.findViewById<TextView>(android.R.id.text2).text =
                    "${c.deck}  ·  " + if (c.next <= now) "siap dikerjakan" else "ulang ${fmt.format(Date(c.next))}"
                return row
            }
        }
        list.emptyView = null
    }
}
