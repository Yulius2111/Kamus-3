package com.hapal.v1
import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.*
import kotlin.concurrent.thread

class TypeActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var image: ImageView
    private lateinit var sentence: TextView
    private lateinit var input: EditText
    private var card: Card? = null
    private var busy = false
    private var pendingTap = false                // hijau, menunggu gambar diketuk untuk lanjut
    private var red = false                        // kotak sedang merah (salah), bisa diketuk = "tadi saya benar"
    private var normalBg: android.graphics.drawable.Drawable? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(12), px(16), px(12)) }
        image = ImageView(this).apply { setOnClickListener { val c = card; if (pendingTap && c != null) { pendingTap = false; advance(c) } } }
        sentence = TextView(this).apply { textSize = 16f; gravity = android.view.Gravity.CENTER; setPadding(0, px(8), 0, px(8)) }
        input = EditText(this).apply {
            isSingleLine = true
            // tanpa saran kata, supaya keyboard tidak membocorkan jawaban
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ -> check(); true }
            // merah tetap tampil sampai kamu mengetik lagi atau mengetuk kotaknya
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { if (red && !busy) clearColor() }
            })
            setOnClickListener { if (red && !busy) forgive() }
        }
        normalBg = input.background?.constantState?.newDrawable()
        Lemma.init(this)
        val speak = Button(this).apply { text = "🔊  Dengarkan kata"; setOnClickListener { Speaker.say(context, card?.word?.split(',')?.firstOrNull()) } }
        val skip = Button(this).apply { text = "Lewati"; setOnClickListener { card?.let { if (!busy) { HapalWidget.skip(context, it); advance(it) } } } }
        root.addView(image, LinearLayout.LayoutParams(-1, px(110)))
        root.addView(sentence); root.addView(input); root.addView(speak); root.addView(skip)
        setContentView(root)
        if (HapalWidget.current(this) == null) HapalWidget.refresh(this)
        show()
    }

    private fun show() {
        val c = HapalWidget.current(this) ?: run { Toast.makeText(this, "Tidak ada soal lagi", Toast.LENGTH_SHORT).show(); finish(); return }
        card = c
        image.setImageBitmap(c.image?.let { HapalWidget.thumb(it) })
        sentence.text = c.sentence
        input.setText(""); input.hint = c.hint; input.requestFocus()
    }

    private fun check() {
        val c = card ?: return
        val typed = input.text.toString().trim()
        if (busy || typed.isEmpty()) return
        val answers = c.word.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val exact = typed.equals(c.word.trim(), true) || answers.any { it.equals(typed, true) }
        // beda bentuk saja (made/make, jumps/jump) dianggap benar, kecuali yang diketik justru kata kartu lain
        val ok = exact || (answers.any { Lemma.same(typed, it) } && Db(this).query().none { o ->
            o.id != c.id && o.word.split(',').any { it.trim().equals(typed, true) } })
        if (ok) {
            input.setBackgroundColor(0xFFCDE8C9.toInt())
            busy = true
            input.postDelayed({
                clearColor()
                busy = false
                HapalWidget.right(this, c); advance(c)
            }, 500)
        } else {
            // merah dibiarkan sampai diubah; ketuk kotak merah bila ternyata kamu benar
            HapalWidget.wrong(this, c); HapalWidget.render(this)
            input.setBackgroundColor(0xFFF6C6BF.toInt()); red = true
            input.selectAll()
        }
    }

    private fun clearColor() {
        red = false
        input.background = normalBg?.constantState?.newDrawable() ?: normalBg
    }

    // ketuk kotak merah: jadi hijau, ditahan sebentar supaya terlihat, lalu soal berikutnya (dihitung benar dari box semula)
    private fun forgive() {
        val c = card ?: return
        red = false; busy = true
        input.setBackgroundColor(0xFFCDE8C9.toInt())
        val app = applicationContext
        if (HapalWidget.tapNext(this)) {
            // hijau tetap tampil; ketuk gambar untuk ke soal berikutnya
            thread { HapalWidget.forgive(app, c) }
            pendingTap = true
            Toast.makeText(this, "Ketuk gambar untuk lanjut", Toast.LENGTH_SHORT).show()
        } else advance(c) { HapalWidget.forgive(app, c) }
    }

    // ganti soal di widget dan di jendela ini, keyboard tetap terbuka
    private fun advance(c: Card, before: () -> Unit = {}) {
        busy = true
        val app = applicationContext
        thread {
            before()
            HapalWidget.next(app, c.id)
            runOnUiThread {
                busy = false
                clearColor()
                if (!isFinishing) { show(); root.scaleX = 0.8f; root.scaleY = 0.8f; root.alpha = 0f; root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220) }
            }
        }
    }
}
