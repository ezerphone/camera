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
        val m = max(src.width, src.height)
        val s = when { m < 800 -> 3f; m < 1700 -> 2f; else -> 1f }
        val out = Bitmap.createBitmap((src.width * s).toInt(), (src.height * s).toInt(), Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        }
        android.graphics.Canvas(out).apply { drawColor(android.graphics.Color.WHITE); scale(s, s); drawBitmap(src, 0f, 0f, p) }
        return out
    }

    /** מסנן שורות "רעש" שנוצרות מאייקונים: שורה עם פחות משתי אותיות/ספרות. */
    private fun clean(t: String) = t.lines().map { it.trim() }
        .filter { l -> l.count { it.isLetterOrDigit() } >= 2 }
        .joinToString("\n")

    fun extract(ctx: Context, uri: Uri): String {
        val src: Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            dec.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / 2600))
        }
        val bmp = prepare(src).also { src.recycle() }
        val api = TessBaseAPI()
        try {
            if (!api.init(dataDir(ctx).absolutePath, "heb+eng")) throw IllegalStateException("init")
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            api.setImage(bmp)
            return clean(api.getUTF8Text().orEmpty())
        } finally { api.recycle(); bmp.recycle() }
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
