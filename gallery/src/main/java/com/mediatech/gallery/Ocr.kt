package com.mediatech.gallery

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/** חילוץ טקסט מתמונה, אופליין לגמרי (Tesseract, עברית ואנגלית). */
object Ocr {
    private val io = Executors.newSingleThreadExecutor()

    /** מעתיק את נתוני השפות מה-assets פעם אחת, ומחזיר את התיקייה ש-Tesseract מצפה לה. */
    private fun dataDir(ctx: Context): File {
        val dir = File(ctx.filesDir, "tess/tessdata")
        for (l in listOf("heb", "eng")) {
            val f = File(dir, "$l.traineddata")
            if (f.length() > 0) continue
            dir.mkdirs()
            val tmp = File(dir, "$l.tmp")
            ctx.assets.open("tessdata/$l.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(f)
        }
        return dir.parentFile!!
    }

    /**
     * הכנה לזיהוי: אפור, ותמונה קטנה (כמו צילום מסך) מוגדלת פי 2-3.
     * בבדיקה על צילום מסך של 640 פיקסלים, ההגדלה הוסיפה את רוב השורות שלא זוהו.
     */
    private fun prepare(src: Bitmap): Bitmap {
        val m = if (src.height > src.width * 1.9f) src.width * 16 / 9 else max(src.width, src.height)
        val s = when { m < 800 -> 3f; m < 1700 -> 2f; else -> 1f }
        val out = Bitmap.createBitmap((src.width * s).toInt(), (src.height * s).toInt(), Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        }
        android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE); scale(s, s); drawBitmap(src, 0f, 0f, p) }
        return out
    }

    private class Word(val t: String, val c: Float, val r: android.graphics.Rect)

    /** מילים לפי שורות, עם רמת הביטחון והמיקום של כל מילה. */
    private fun lines(api: TessBaseAPI): List<List<Word>> {
        val out = ArrayList<List<Word>>()
        var cur = ArrayList<Word>()
        val it = api.resultIterator ?: return out
        val W = TessBaseAPI.PageIteratorLevel.RIL_WORD
        it.begin()
        do {
            val t = it.getUTF8Text(W)?.trim(' ', '\u200e', '\u200f')
            if (!t.isNullOrEmpty()) cur.add(Word(t, it.confidence(W), it.getBoundingRect(W)))
            if (it.isAtFinalElement(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE, W)) { if (cur.isNotEmpty()) out.add(cur); cur = ArrayList() }
        } while (it.next(W))
        if (cur.isNotEmpty()) out.add(cur)
        it.delete()
        return out
    }

    private fun heb(s: String) = s.any { it in '\u0590'..'\u05FF' }
    private fun latin(s: String) = s.any { it in 'a'..'z' || it in 'A'..'Z' }
    private fun alnum(s: String) = s.count { it.isLetterOrDigit() }
    private fun hashStar(s: String) = '#' in s || '*' in s
    private const val PUNCT = "-–—/,.:;!?()\"'"

    private fun overlap(a: android.graphics.Rect, b: android.graphics.Rect): Float {
        val i = android.graphics.Rect()
        if (!i.setIntersect(a, b)) return 0f
        val ia = i.width().toFloat() * i.height()
        return ia / (a.width() * a.height() + b.width() * b.height() - ia)
    }

    /**
     * ניקוי התוצאה:
     * - אייקונים (חצים, +, נקודות, צורות) נזרקים; סולמית וכוכבית נשמרות תמיד.
     * - מילה באותיות לועזיות עם ביטחון נמוך (למשל "יוצאת" שזוהתה כ-NANI) מזוהה מחדש בעברית בלבד באותו מקום.
     */
    private fun build(bmp: Bitmap, dir: String, main: List<List<Word>>): String {
        var hebOnly: List<Word>? = null
        fun hebAt(r: android.graphics.Rect): String? {
            val ws = hebOnly ?: run {
                val api = TessBaseAPI()
                try { if (api.init(dir, "heb")) { api.setImage(bmp); api.getUTF8Text(); lines(api).flatten() } else emptyList() }
                finally { api.recycle() }
            }.also { hebOnly = it }
            val m = ws.maxByOrNull { overlap(it.r, r) } ?: return null
            return if (overlap(m.r, r) > 0.4f && heb(m.t) && m.c >= 60f) m.t else null
        }
        val sb = StringBuilder()
        for (line in main) {
            val lineHeb = line.any { heb(it.t) }
            val kept = ArrayList<String>()
            for (w in line) {
                val t = w.t
                when {
                    hashStar(t) -> kept.add(t)
                    alnum(t) == 0 -> if (t.all { it in PUNCT } && w.c >= 60f) kept.add(t)
                    w.c < 45f -> {}
                    latin(t) && !heb(t) && t.none { it.isDigit() } && (w.c < 80f || (lineHeb && w.c < 88f) || t.length <= 1) ->
                        hebAt(w.r)?.let { kept.add(it) }
                    else -> kept.add(t)
                }
            }
            // סימן בודד בקצה השורה הוא כמעט תמיד אייקון
            while (kept.isNotEmpty() && alnum(kept.first()) == 0 && !hashStar(kept.first())) kept.removeAt(0)
            while (kept.isNotEmpty() && alnum(kept.last()) == 0 && !hashStar(kept.last())) kept.removeAt(kept.size - 1)
            val l = kept.joinToString(" ")
            if (alnum(l) >= 2 || hashStar(l)) { if (sb.isNotEmpty()) sb.append('\n'); sb.append(l) }
        }
        return sb.toString()
    }

    fun extract(ctx: Context, uri: Uri): String {
        val src: Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width; val h = info.size.height
            // צילום מסך ארוך: ההקטנה לפי הרוחב (אחרת הטקסט נעלם), ועד 40 מיליון פיקסלים בזיכרון
            var s = if (h > w * 3) max(1, w / 1600) else max(1, max(w, h) / 2600)
            while ((w / s).toLong() * (h / s) > 40_000_000L) s++
            dec.setTargetSampleSize(s)
        }
        val dir = dataDir(ctx).absolutePath
        try {
            if (src.height <= src.width * 3) return page(src, dir)
            // קטעים בגובה של מסך, שנחתכים ברווח שבין שורות
            val out = ArrayList<String>()
            var y = 0
            while (y < src.height) {
                val want = y + src.width * 2
                val end = if (want >= src.height) src.height else quietRow(src, want - src.width / 4, want)
                val part = Bitmap.createBitmap(src, 0, y, src.width, end - y)
                page(part, dir).takeIf { it.isNotEmpty() }?.let { out.add(it) }
                if (part !== src) part.recycle()
                y = end
            }
            return out.joinToString("\n")
        } finally { src.recycle() }
    }

    /** השורה הכי "ריקה" בטווח, כדי לא לחתוך שורת טקסט באמצע. */
    internal fun quietRow(b: Bitmap, from: Int, to: Int): Int {
        val px = IntArray(b.width); var best = to; var bestV = Long.MAX_VALUE
        for (r in to downTo from) {
            b.getPixels(px, 0, b.width, 0, r - 1, b.width, 1)
            var v = 0L; var i = 4
            while (i < px.size) { v += abs(android.graphics.Color.green(px[i]) - android.graphics.Color.green(px[i - 4])); i += 4 }
            if (v < bestV) { bestV = v; best = r; if (v == 0L) break }
        }
        return best
    }

    private fun page(src: Bitmap, dir: String): String {
        val bmp = prepare(src)
        try {
            val api = TessBaseAPI()
            val main = try {
                if (!api.init(dir, "heb+eng")) throw IllegalStateException("init")
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                api.setImage(bmp)
                api.getUTF8Text()
                lines(api)
            } finally { api.recycle() }
            return build(bmp, dir, main)
        } finally { bmp.recycle() }
    }

    fun show(a: BaseActivity, uri: Uri) {
        val sheet = BottomSheetDialog(a)
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 16)) }
        box.addView(Ui.text(a, "טקסט מהתמונה", 18f, Ui.fg(a), true))
        val wait = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, Ui.dp(a, 18), 0, Ui.dp(a, 18))
            addView(ProgressBar(a), LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)))
            addView(Ui.text(a, "מזהה טקסט…", 14f, Ui.muted(a)).apply { setPadding(Ui.dp(a, 12), 0, 0, 0) })
        }
        box.addView(wait)
        val out = TextView(a).apply {
            textSize = 15f; setTextColor(Ui.fg(a)); setTextIsSelectable(true); visibility = View.GONE
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG; setLineSpacing(0f, 1.15f)
            setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12))
            background = Ui.round(Ui.chip(a), 12, a)
        }
        // הטקסט נגלל בתוך חלון בגובה מוגבל, והכפתורים תמיד נראים מתחתיו
        val maxH = (a.resources.displayMetrics.heightPixels * 0.5f).toInt()
        val scroll = object : ScrollView(a) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
        }
        scroll.addView(out)
        box.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(a, 12) })
        val btns = LinearLayout(a).apply { gravity = Gravity.END; visibility = View.GONE; setPadding(0, Ui.dp(a, 12), 0, 0) }
        fun btn(label: String, icon: Int, primary: Boolean, click: () -> Unit) = TextView(a).apply {
            text = label; textSize = 14f; gravity = Gravity.CENTER
            setTextColor(if (primary) android.graphics.Color.WHITE else Ui.accent)
            Ui.withIcon(a, this, icon, if (primary) android.graphics.Color.WHITE else Ui.accent, 18, 6)
            background = Ui.round(if (primary) Ui.accent else Ui.chip(a), 20, a)
            setPadding(Ui.dp(a, 18), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 10)); setOnClickListener { click() }
        }
        btns.addView(btn("העתק", R.drawable.ic_text_snippet, true) {
            (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("טקסט", out.text))
            a.toast("הטקסט הועתק")
        })
        btns.addView(btn("שתף", R.drawable.ic_share, false) {
            a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, out.text.toString()), null))
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Ui.dp(a, 8) })
        box.addView(btns)
        sheet.setContentView(box)
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
        io.execute {
            if (!sheet.isShowing) return@execute            // החלון נסגר לפני שהגיע התור
            val r = try { Result.success(extract(a.applicationContext, uri)) } catch (t: Throwable) { Result.failure(t) }
            a.runOnUiThread {
                if (!sheet.isShowing) return@runOnUiThread
                wait.visibility = View.GONE
                val text = r.getOrNull()
                out.visibility = View.VISIBLE
                if (text.isNullOrEmpty()) {
                    out.text = if (r.isFailure) "לא ניתן לזהות טקסט בתמונה הזו" else "לא נמצא טקסט בתמונה"
                    out.setTextIsSelectable(false); out.setTextColor(Ui.muted(a))
                } else { out.text = text; btns.visibility = View.VISIBLE }
            }
        }
    }
}
