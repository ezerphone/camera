package com.mediatech.gallery

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

object Ui {
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()
    fun night(c: Context) = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    fun bg(c: Context) = if (night(c)) 0xFF121316.toInt() else Color.WHITE
    fun fg(c: Context) = if (night(c)) 0xFFE8E8EC.toInt() else 0xFF1F1F1F.toInt()
    fun muted(c: Context) = if (night(c)) 0xFF9AA0AE.toInt() else 0xFF6B7280.toInt()
    fun chip(c: Context) = if (night(c)) 0xFF1F2127.toInt() else 0xFFF0F2F5.toInt()
    fun surface(c: Context) = if (night(c)) 0xFF1A1C21.toInt() else Color.WHITE
    val accent = 0xFF1A56DB.toInt()

    fun round(color: Int, radiusDp: Int, c: Context) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(c, radiusDp).toFloat()
    }

    fun text(c: Context, s: CharSequence, sp: Float = 14f, color: Int = fg(c), bold: Boolean = false) = TextView(c).apply {
        text = s; textSize = sp; setTextColor(color)
        textDirection = View.TEXT_DIRECTION_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    /** אייקון וקטורי (Material) בצבע נתון. */
    fun icon(c: Context, res: Int, sizeDp: Int = 24, color: Int = fg(c)) = ImageView(c).apply {
        setImageResource(res); setColorFilter(color); scaleType = ImageView.ScaleType.CENTER_INSIDE
        layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
    }

    /** כפתור אייקון עם אזור מגע של 48dp וריפל. */
    fun iconBtn(c: Context, res: Int, sizeDp: Int = 24, color: Int = fg(c), onClick: (View) -> Unit) = ImageView(c).apply {
        setImageResource(res); setColorFilter(color); scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(c, (48 - sizeDp) / 2)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(dp(c, 48), dp(c, 48))
        val tv = android.util.TypedValue(); c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        if (tv.resourceId != 0) setBackgroundResource(tv.resourceId)
        setOnClickListener { onClick(it) }
    }

    /** טקסט עם אייקון בתחילת השורה (למשל שורת חיפוש). */
    fun withIcon(c: Context, tv: TextView, res: Int, color: Int = muted(c), sizeDp: Int = 20, gap: Int = 10): TextView {
        val d = androidx.core.content.ContextCompat.getDrawable(c, res)!!.mutate()
        d.setTint(color); d.setBounds(0, 0, dp(c, sizeDp), dp(c, sizeDp))
        tv.setCompoundDrawablesRelative(d, null, null, null); tv.compoundDrawablePadding = dp(c, gap)
        return tv
    }

    fun chipView(c: Context, label: String, on: Boolean, onClick: () -> Unit) = TextView(c).apply {
        text = label; textSize = 13f
        setTextColor(if (on) Color.WHITE else fg(c))
        background = round(if (on) accent else chip(c), 16, c)
        setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7))
        setOnClickListener { onClick() }
    }

    fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    fun dayLabel(ms: Long): CharSequence {
        val now = Calendar.getInstance(); val d = Calendar.getInstance().apply { timeInMillis = ms }
        fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (same(now, d)) return "היום"
        val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        if (same(y, d)) return "אתמול"
        val loc = Locale("he")
        val date = SimpleDateFormat(if (now.get(Calendar.YEAR) == d.get(Calendar.YEAR)) "d בMMMM" else "d בMMMM yyyy", loc).format(Date(ms))
        val wd = SimpleDateFormat("EEEE", loc).format(Date(ms))
        val s = android.text.SpannableString("$date  $wd")
        s.setSpan(android.text.style.RelativeSizeSpan(0.8f), date.length, s.length, 0)
        s.setSpan(android.text.style.ForegroundColorSpan(0xFF8A8F9C.toInt()), date.length, s.length, 0)
        return s
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    fun sizeText(b: Long): String = if (b >= 1 shl 30) String.format(Locale.US, "%.1f GB", b / 1073741824.0)
    else String.format(Locale.US, "%.1f MB", b / 1048576.0)

    fun items(n: Int) = if (n == 1) "פריט אחד" else "$n פריטים"

    /** הודעת מסך ריק: אייקון, כותרת ושורת הסבר. */
    fun emptyView(c: Context, icon: Int, title: String, sub: String?) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        setPadding(dp(c, 32), 0, dp(c, 32), dp(c, 40))
        addView(ImageView(c).apply {
            setImageResource(icon); setColorFilter(muted(c)); scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = dp(c, 24); setPadding(p, p, p, p); background = round(chip(c), 28, c)
        }, LinearLayout.LayoutParams(dp(c, 88), dp(c, 88)))
        addView(text(c, title, 18f, fg(c), true).apply { textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(0, dp(c, 14), 0, dp(c, 6)) })
        if (sub != null) addView(text(c, sub, 14f, muted(c)).apply { textAlignment = View.TEXT_ALIGNMENT_CENTER })
        visibility = View.GONE
    }

    fun applyTheme(c: Context) {
        AppCompatDelegate.setDefaultNightMode(when (Prefs.theme(c)) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES; else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        })
    }
}

/** תמונות ממוזערות עם מטמון (מוגבל לפי זיכרון, לא לפי כמות). */
object Thumbs {
    private class T(val bmp: Bitmap, val mod: Long)
    private val cache = object : LruCache<Long, T>((Runtime.getRuntime().maxMemory() / 5 / 1024).toInt().coerceIn(24 * 1024, 160 * 1024)) {
        override fun sizeOf(k: Long, v: T) = v.bmp.allocationByteCount / 1024
    }
    private val io = Executors.newFixedThreadPool(3)

    fun put(id: Long, b: Bitmap) { cache.put(id, T(b, -1)) }
    fun cached(id: Long): Bitmap? = cache.get(id)?.bmp
    private fun fresh(v: Video) = cache.get(v.id)?.takeIf { it.mod == -1L || it.mod == v.modified }?.bmp

    fun load(ctx: Context, v: Video, px: Int, into: ImageView) {
        val again = into.tag == v.id && into.drawable != null
        into.tag = v.id
        fresh(v)?.let { into.setImageBitmap(it); return }
        if (!again) into.setImageDrawable(null)
        val app = ctx.applicationContext
        io.execute {
            // התא כבר עבר לפריט אחר (גלילה מהירה): לא מבזבזים זמן על תמונה שלא נראית
            if (into.tag != v.id) return@execute
            val bmp = fresh(v) ?: try { app.contentResolver.loadThumbnail(v.uri, Size(px, px), null).also { cache.put(v.id, T(it, v.modified)) } } catch (_: Throwable) { null }
            if (bmp != null) into.post { if (into.tag == v.id) into.setImageBitmap(bmp) }
        }
    }
}

/** בסיס לכל המסכים: ערכת נושא, כיוון RTL, ואישורי מערכת (מחיקה, שינוי שם). */
open class BaseActivity : AppCompatActivity() {
    private var pending: (() -> Unit)? = null
    private val sender = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val cb = pending; val no = pendingCancel
        pending = null; pendingCancel = null
        if (r.resultCode == RESULT_OK) cb?.invoke() else no?.invoke()
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        systemBars(Ui.bg(this), !Ui.night(this))
    }

    private val mediaListener: () -> Unit = { onMediaChanged() }
    /** פריטים נוספו, אושרו או השתנו בזמן שהמסך מוצג. */
    open fun onMediaChanged() {}
    override fun onStart() { super.onStart(); Repo.listen(this, mediaListener) }
    override fun onStop() { Repo.unlisten(this, mediaListener); super.onStop() }

    override fun onPostCreate(savedInstanceState: android.os.Bundle?) {
        super.onPostCreate(savedInstanceState)
        // בחלק מהמכשירים צבע האייקונים בפס העליון נקבע רק אחרי שהמסך נבנה
        if (!edge) systemBars(Ui.bg(this), !Ui.night(this))
    }

    private var edge = false

    /** תוכן עד קצה המסך, מתחת לפסי המערכת השקופים; הסרגלים מקבלים ריווח בגובה הפסים. */
    fun edgeToEdge(root: View, top: View, bottom: View) {
        edge = true
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        window.isStatusBarContrastEnforced = false
        // גם סביב המגרעת במסך, כדי שהתמונה לא תזוז כשפסי המערכת נעלמים
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        val t0 = top.paddingTop; val b0 = bottom.paddingBottom
        val tl = top.paddingLeft; val tr = top.paddingRight; val bl = bottom.paddingLeft; val br = bottom.paddingRight
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val s = ins.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            top.setPadding(tl + s.left, t0 + s.top, tr + s.right, top.paddingBottom)
            bottom.setPadding(bl + s.left, bottom.paddingTop, br + s.right, b0 + s.bottom)
            ins
        }
    }

    /** מסתיר/מציג את פסי המערכת (החלקה מהקצה מחזירה אותם זמנית). */
    fun immersive(hide: Boolean) {
        val c = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hide) c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }

    fun barIcons(dark: Boolean) = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run {
        isAppearanceLightStatusBars = dark; isAppearanceLightNavigationBars = dark
    }

    /** צבע פסי המערכת (שעון למעלה, ניווט למטה), כמו בגוגל תמונות: בצבע הרקע של המסך. */
    fun systemBars(color: Int, lightIcons: Boolean) {
        window.statusBarColor = color
        window.navigationBarColor = color
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightIcons
            isAppearanceLightNavigationBars = lightIcons
        }
    }

    private var pendingCancel: (() -> Unit)? = null
    fun request(pi: PendingIntent, onCancel: () -> Unit = {}, onOk: () -> Unit) {
        pending = onOk; pendingCancel = onCancel
        try { sender.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }
        catch (_: Throwable) { pending = null; pendingCancel = null; onCancel(); toast("הפעולה נכשלה") }
    }

    fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()
}

object Actions {
    fun share(ctx: Context, vs: List<Video>) {
        if (vs.isEmpty()) return
        // אנדרואיד לא מעביר רשימות ארוכות מאוד בין אפליקציות
        if (vs.size > MAX_SHARE) { (ctx as? BaseActivity)?.toast("אפשר לשתף עד $MAX_SHARE פריטים בבת אחת"); return }
        val i = if (vs.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, vs[0].uri)
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(vs.map { it.uri }))
        // סוג הקובץ האמיתי: תמונות כ-image, סרטונים כ-video (קודם הכול נשלח כ"וידאו" ולכן הופיע רק בלוטות')
        i.type = when {
            vs.size == 1 -> ctx.contentResolver.getType(vs[0].uri) ?: if (vs[0].isVideo) "video/*" else "image/*"
            vs.all { it.isVideo } -> "video/*"
            vs.none { it.isVideo } -> "image/*"
            else -> "*/*"
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(Intent.createChooser(i, null)) } catch (_: Throwable) { (ctx as? BaseActivity)?.toast("לא ניתן לשתף את הקובץ") }
    }

    private const val MAX_SHARE = 500
    private const val BATCH = 500

    /** מבצע בקשת מערכת במנות, אחת אחרי השנייה (בקשה אחת עם אלפי פריטים קורסת). */
    private fun batched(a: BaseActivity, vs: List<Video>, make: (List<android.net.Uri>) -> PendingIntent, each: (List<Video>) -> Unit, onDone: () -> Unit) {
        val parts = vs.chunked(BATCH)
        fun step(i: Int) {
            if (i == parts.size) { onDone(); return }
            val pi = try { make(parts[i].map { it.uri }) } catch (_: Throwable) { a.toast("הפעולה נכשלה"); if (i > 0) onDone(); return }
            a.request(pi, onCancel = { if (i > 0) onDone() }) { each(parts[i]); step(i + 1) }
        }
        step(0)
    }

    /** העברה לסל המחזור: הודעת האישור היא של המערכת. */
    fun trash(a: BaseActivity, vs: List<Video>, onDone: () -> Unit) {
        if (vs.isEmpty()) return
        batched(a, vs, { MediaStore.createTrashRequest(a.contentResolver, it, true) }, { p -> Repo.remove(p.map { it.id }) }, onDone)
    }

    fun restore(a: BaseActivity, vs: List<Video>, onDone: () -> Unit) {
        if (vs.isEmpty()) return
        batched(a, vs, { MediaStore.createTrashRequest(a.contentResolver, it, false) }, {}) { Repo.refresh(a) { onDone() } }
    }

    fun deleteForever(a: BaseActivity, vs: List<Video>, onDone: () -> Unit) {
        if (vs.isEmpty()) return
        val go = { batched(a, vs, { MediaStore.createDeleteRequest(a.contentResolver, it) }, { p -> Repo.remove(p.map { it.id }) }, onDone) }
        if (systemAsks(a)) { go(); return }
        AlertDialog.Builder(a)
            .setTitle(if (vs.size == 1) "למחוק את הפריט לצמיתות?" else "למחוק ${vs.size} פריטים לצמיתות?")
            .setMessage("אי אפשר לשחזר אחרי המחיקה.")
            .setPositiveButton("מחק לצמיתות") { _, _ -> go() }
            .setNegativeButton("ביטול", null).show()
    }

    /** האם אנדרואיד עצמו יציג חלון אישור (תמיד, אלא אם לגלריה ניתנה הרשאת "ניהול מדיה"). */
    private fun systemAsks(a: Context) = android.os.Build.VERSION.SDK_INT < 31 || !MediaStore.canManageMedia(a)

    fun rename(a: BaseActivity, v: Video, onDone: (String) -> Unit) {
        val dot = v.name.lastIndexOf('.')
        val base = if (dot > 0) v.name.substring(0, dot) else v.name
        val ext = if (dot > 0) v.name.substring(dot) else ""
        val et = EditText(a).apply { setText(base); setSelection(base.length); layoutDirection = View.LAYOUT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        val box = FrameLayout(a).apply { setPadding(Ui.dp(a, 22), Ui.dp(a, 8), Ui.dp(a, 22), 0); addView(et) }
        AlertDialog.Builder(a).setTitle("שינוי שם").setView(box)
            .setMessage("הסיומת $ext תישמר")
            .setPositiveButton("שמור") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty() && n != base) {
                    val pi = try { MediaStore.createWriteRequest(a.contentResolver, listOf(v.uri)) } catch (_: Throwable) { a.toast("לא ניתן לשנות שם"); return@setPositiveButton }
                    a.request(pi) {
                        val cv = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, n + ext) }
                        val ok = try { a.contentResolver.update(v.uri, cv, null, null) > 0 } catch (_: Throwable) { false }
                        if (ok) Repo.refresh(a) { onDone(n + ext) } else a.toast("לא ניתן לשנות שם")
                    }
                }
            }.setNegativeButton("ביטול", null).show()
    }

    fun promptName(a: BaseActivity, title: String, initial: String = "", onName: (String) -> Unit) {
        val et = EditText(a).apply { setText(initial); setSelection(initial.length) }
        val box = FrameLayout(a).apply { setPadding(Ui.dp(a, 22), Ui.dp(a, 8), Ui.dp(a, 22), 0); addView(et) }
        AlertDialog.Builder(a).setTitle(title).setView(box)
            .setPositiveButton("אישור") { _, _ -> et.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onName) }
            .setNegativeButton("ביטול", null).show()
    }

    fun newAlbum(a: BaseActivity, onDone: () -> Unit) = promptName(a, "אלבום חדש") { n ->
        if (Store.get(a).createAlbum(n)) onDone() else a.toast("כבר קיים אלבום בשם הזה")
    }

    fun renameAlbum(a: BaseActivity, old: String, onDone: (String) -> Unit) = promptName(a, "שנה שם אלבום", old) { n ->
        if (Store.get(a).renameAlbum(old, n)) onDone(n) else a.toast("כבר קיים אלבום בשם הזה")
    }

    fun addToAlbum(a: BaseActivity, vs: List<Video>, onDone: () -> Unit) {
        if (vs.isEmpty()) return
        val store = Store.get(a)
        val names = store.albums()
        val items = (listOf("+  אלבום חדש") + names).toTypedArray()
        AlertDialog.Builder(a).setTitle("הוספה לאלבום").setItems(items) { _, i ->
            if (i == 0) promptName(a, "אלבום חדש") { n -> store.addToAlbum(n, vs.map { it.id }); onDone() }
            else { store.addToAlbum(names[i - 1], vs.map { it.id }); onDone() }
        }.show()
    }

    /**
     * מחיקה (העברה לסל המחזור) עם אישור אחד בלבד:
     * בדרך כלל אנדרואיד עצמו מציג חלון אישור, ולכן לא מוסיפים חלון משלנו.
     * רק אם לגלריה ניתנה הרשאת "ניהול מדיה" (אז המערכת לא שואלת), מוצג חלון האישור שלנו.
     */
    fun confirmTrash(a: BaseActivity, vs: List<Video>, onDone: () -> Unit) {
        if (vs.isEmpty()) return
        if (systemAsks(a)) { trash(a, vs, onDone); return }
        val what = when {
            vs.size == 1 -> if (vs[0].isVideo) "הסרטון" else "התמונה"
            vs.all { it.isVideo } -> "${vs.size} סרטונים"
            vs.none { it.isVideo } -> "${vs.size} תמונות"
            else -> "${vs.size} פריטים"
        }
        AlertDialog.Builder(a)
            .setTitle("להעביר את $what לסל המחזור?")
            .setMessage("פריטים בסל המחזור נמחקים לצמיתות אחרי 30 יום.")
            .setPositiveButton("העבר לסל") { _, _ -> trash(a, vs, onDone) }
            .setNegativeButton("ביטול", null).show()
    }
}
