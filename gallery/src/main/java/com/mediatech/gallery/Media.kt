package com.mediatech.gallery

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** פריט מדיה: סרטון (isVideo) או תמונה. סרטונים מוצגים רק אם אומתו; תמונות מוצגות תמיד. */
data class Video(
    val id: Long, val name: String, val taken: Long, val durMs: Long, val size: Long,
    val w: Int, val h: Int, val path: String, val modified: Long, val expires: Long,
    val isVideo: Boolean = true, val ext: Uri? = null, val vol: String = ""
) {
    val uri: Uri get() = ext ?: ContentUris.withAppendedId(
        if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    /** מזהה התיקייה, כולל אמצעי האחסון (כדי שתיקייה בכרטיס זיכרון לא תתערבב עם תיקייה באותו שם במכשיר). */
    val folder: String get() = "$vol|${path.trimEnd('/')}"
}

/**
 * מקור הפריטים. מציג רק סרטונים שהמצלמה אישרה (בשקט): אין בשום מקום זכר למה שלא אושר.
 *
 * הסריקה עצמה מהירה: תמונות וסרטונים שכבר אושרו מתפרסמים מיד. הבדיקה של השאר רצה ברקע,
 * וכל סרטון מצטרף לרשימה ברגע שאושר. רענון נוסף לא ממתין לבדיקות שעוד רצות.
 */
object Repo {
    private const val CAMERA_PROVIDER = "content://com.mediatek.camera.meta"
    private const val NO = 0
    private const val YES = 1
    private const val UNKNOWN = 2                       // הקובץ חושב, אבל המצלמה לא הייתה זמינה לתשובה
    private val io = Executors.newSingleThreadExecutor()
    private val asker = Executors.newSingleThreadExecutor()
    private val hasher = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    @Volatile var videos: List<Video> = emptyList()
    @Volatile var trashed: List<Video> = emptyList()
    @Volatile var loaded = false

    /** לבדיקות בלבד: משתמש בנתונים שהוזנו ולא קורא מ-MediaStore */
    @Volatile var fixed = false

    private val lock = Any()
    private var rawV: List<Video> = emptyList()
    private var rawT: List<Video> = emptyList()
    private val approved = HashMap<Long, Pair<Long, Long>>()   // id -> (גודל, זמן שינוי) שאושרו
    private val inFlight = HashSet<Long>()
    private val removedAt = HashMap<Long, Int>()
    private var seq = 0
    private val lastAsk = HashMap<Long, Long>()

    /** הסריקה הסתיימה ואין יותר מה לחכות לו (רק אז מותר להציג "אין פריטים"). */
    val settled: Boolean get() = fixed || (loaded && synchronized(lock) { inFlight.isEmpty() })

    // ---- האזנה לשינויים, מתוך האפליקציה ומחוצה לה
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var observer: ContentObserver? = null
    private var autoRefresh: Runnable? = null

    fun listen(ctx: Context, l: () -> Unit) {
        listeners.add(l)
        if (observer != null || fixed) return
        val app = ctx.applicationContext
        val o = object : ContentObserver(main) { override fun onChange(self: Boolean) = refreshSoon(app, 800) }
        try {
            app.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, o)
            app.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, o)
            observer = o
        } catch (_: Throwable) {}
    }

    fun unlisten(ctx: Context, l: () -> Unit) {
        listeners.remove(l)
        if (listeners.isEmpty()) {
            observer?.let { ctx.applicationContext.contentResolver.unregisterContentObserver(it) }; observer = null
            autoRefresh?.let { main.removeCallbacks(it) }; autoRefresh = null
        }
    }

    /** נקרא רק מהשרשור הראשי. */
    private fun refreshSoon(app: Context, delay: Long) {
        if (autoRefresh != null || !loaded || listeners.isEmpty()) return
        val r = Runnable { autoRefresh = null; refresh(app) { listeners.forEach { it() } } }
        autoRefresh = r
        main.postDelayed(r, delay)
    }

    private var notifyPosted = false
    private fun notifySoon() = main.post {
        if (notifyPosted) return@post
        notifyPosted = true
        main.postDelayed({ notifyPosted = false; publish(); listeners.forEach { it() } }, 250)
    }

    // ---- סריקה
    fun refresh(ctx: Context, done: () -> Unit) {
        if (fixed) { main.post(done); return }
        val app = ctx.applicationContext
        io.execute {
            try { scan(app) } catch (_: Throwable) {}       // אין הרשאה / MediaStore לא זמין: נשארים עם מה שיש
            main.post(done)
        }
    }

    private fun scan(ctx: Context) {
        val store = Store.get(ctx)
        val start = synchronized(lock) { seq }
        val v = query(ctx, false); val t = query(ctx, true)
        val cache = store.caches()
        val now = System.currentTimeMillis() / 1000
        val tick = SystemClock.elapsedRealtime()
        val ask = ArrayList<Pair<Video, Store.Cache>>()
        val hash = ArrayList<Video>()
        synchronized(lock) {
            // פריט שנמחק בזמן שהסריקה רצה לא חוזר לרשימה
            rawV = v.filter { (removedAt[it.id] ?: 0) <= start }
            rawT = t.filter { (removedAt[it.id] ?: 0) <= start }
            for (m in rawV + rawT) {
                if (!m.isVideo) continue
                val c = cache[m.id]?.takeIf { it.size == m.size && it.mod == m.modified }
                if (c != null && c.ok == YES) { approved[m.id] = m.size to m.modified; continue }
                if (m.id in inFlight) continue
                if (c?.hash != null) {
                    // הטביעה כבר ידועה: שואלים שוב את המצלמה בלי לקרוא את הקובץ
                    val again = c.ok == UNKNOWN || now - m.modified < 600 || tick - (lastAsk[m.id] ?: -600_000L) >= 600_000L
                    if (again) { inFlight.add(m.id); lastAsk[m.id] = tick; ask.add(m to c) }
                } else { inFlight.add(m.id); lastAsk[m.id] = tick; hash.add(m) }
            }
        }
        loaded = true
        publish()
        for ((m, c) in ask) asker.execute { settle(ctx, m, isCameraVideo(ctx, c.hash!!, c.len), c.hash, c.len) }
        for (m in hash) hasher.execute {
            val f = try { fingerprint(ctx, m.uri) } catch (_: Throwable) { null }
            settle(ctx, m, f?.let { isCameraVideo(ctx, it.first, it.second) }, f?.first, f?.second ?: 0)
        }
    }

    /** תשובה לסרטון אחד. null = לא ידוע: לא מוצג, אבל גם לא נפסל, ונבדק שוב ברענון הבא. */
    private fun settle(ctx: Context, v: Video, ok: Boolean?, hash: String?, len: Long) {
        synchronized(lock) {
            inFlight.remove(v.id)
            if (ok == true) approved[v.id] = v.size to v.modified
        }
        // קובץ שעוד נכתב (האורך לא תואם) לא נשמר במטמון
        val stable = len == v.size || System.currentTimeMillis() / 1000 - v.modified > 3600
        if (hash != null && stable) try {
            Store.get(ctx).putCache(v.id, v.size, v.modified, when (ok) { true -> YES; false -> NO; null -> UNKNOWN }, hash, len)
        } catch (_: Throwable) {}
        notifySoon()
        // סרטון חדש שהמצלמה אולי עוד לא סיימה לרשום
        if (ok != true && System.currentTimeMillis() / 1000 - v.modified < 120) main.post { refreshSoon(ctx, 5000) }
    }

    private fun publish() {
        if (fixed) return
        synchronized(lock) {
            fun allowed(v: Video) = !v.isVideo || approved[v.id].let { it != null && it.first == v.size && it.second == v.modified }
            val v = rawV.filter(::allowed); if (v != videos) videos = v
            val t = rawT.filter(::allowed); if (t != trashed) trashed = t
        }
    }

    fun remove(ids: Collection<Long>) {
        val s = ids.toHashSet()
        synchronized(lock) {
            seq++
            for (id in s) removedAt[id] = seq
            rawV = rawV.filter { it.id !in s }; rawT = rawT.filter { it.id !in s }
            videos = videos.filter { it.id !in s }
            trashed = trashed.filter { it.id !in s }
        }
    }

    fun byIds(ids: LongArray): List<Video> {
        val m = videos.associateBy { it.id }
        return ids.toList().mapNotNull { m[it] }
    }

    /** פריט יחיד ישירות מהמכשיר (אחרי שהמערכת סגרה את האפליקציה והרשימה ריקה). סרטון עדיין חייב לעבור verify. */
    fun lookup(ctx: Context, id: Long, video: Boolean): Video? =
        try { query(ctx, false, video, "${MediaStore.MediaColumns._ID}=$id").firstOrNull() } catch (_: Throwable) { null }

    /**
     * בדיקה לפני הפעלה. סרטון מהגלריה שכבר אושר ולא השתנה מאז נפתח מיד;
     * כל השאר (קובץ מבחוץ, או קובץ שהשתנה) עובר בדיקה מלאה.
     */
    fun verify(ctx: Context, v: Video, cancelled: () -> Boolean = { false }): Boolean =
        trustedByCache(ctx, v) || try {
            val (h, len) = fingerprint(ctx, v.uri, cancelled); isCameraVideo(ctx, h, len) == true
        } catch (_: Throwable) { false }

    /** משווה את המטמון למצב הקובץ עכשיו, ולא למה שהיה בזמן הרענון האחרון. */
    private fun trustedByCache(ctx: Context, v: Video): Boolean = try {
        val c = if (v.id < 0 || !v.isVideo || v.ext != null) null else Store.get(ctx).cache(v.id)
        if (c == null || c.ok != YES) false
        else {
            val row = lookup(ctx, v.id, true)
            row != null && row.size == c.size && row.modified == c.mod &&
                ctx.contentResolver.openFileDescriptor(v.uri, "r")!!.use {
                    val st = android.system.Os.fstat(it.fileDescriptor)
                    st.st_size == c.size && st.st_mtime <= c.mod + 1
                }
        }
    } catch (_: Throwable) { false }

    /** כל התמונות (בלי סרטונים), מהחדשה לישנה. */
    fun photos(ctx: Context): List<Video> = query(ctx, false, false).sortedByDescending { it.taken }

    private fun query(ctx: Context, trashed: Boolean): List<Video> =
        (query(ctx, trashed, true) + query(ctx, trashed, false)).sortedByDescending { it.taken }

    private fun query(ctx: Context, trashed: Boolean, videos: Boolean, where: String? = null): List<Video> {
        val dur = if (videos) MediaStore.Video.Media.DURATION else MediaStore.MediaColumns.SIZE
        val proj = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED, dur, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATE_EXPIRES, MediaStore.MediaColumns.VOLUME_NAME
        )
        val args = Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.MediaColumns.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
            if (where != null) putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
        }
        val list = ArrayList<Video>()
        val coll = if (videos) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(coll, proj, args, null)?.use { c ->
            while (c.moveToNext()) {
                val added = c.getLong(3)
                val taken = c.getLong(2).let { if (it > 0) it else added * 1000 }
                list.add(Video(c.getLong(0), c.getString(1) ?: "", taken, if (videos) c.getLong(4) else 0L, c.getLong(5),
                    c.getInt(6), c.getInt(7), c.getString(8) ?: "", c.getLong(9), c.getLong(10), videos, null, c.getString(11) ?: ""))
            }
        }
        return list
    }

    /** (sha256 hex, אורך) של תוכן הקובץ - אותו חישוב כמו במצלמה. */
    fun fingerprint(ctx: Context, uri: Uri, cancelled: () -> Boolean = { false }): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        var len = 0L
        ctx.contentResolver.openInputStream(uri)!!.use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                if (cancelled()) throw java.util.concurrent.CancellationException()
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n); len += n
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) } to len
    }

    /** true/false = תשובה מפורשת של המצלמה. null = המצלמה לא זמינה (לא מותקנת, מתעדכנת, שגיאה). */
    fun isCameraVideo(ctx: Context, h: String, len: Long): Boolean? = try {
        ctx.contentResolver.query(Uri.parse("$CAMERA_PROVIDER/check?h=$h&l=$len"), null, null, null, null)
            ?.use { if (it.moveToFirst()) it.getInt(0) == 1 else null }
    } catch (_: Throwable) { null }

    /** רישום עותק שהגלריה יצרה (חיתוך) כסרטון מאושר. */
    fun registerWithCamera(ctx: Context, h: String, len: Long): Boolean = try {
        val cv = android.content.ContentValues().apply { put("h", h); put("l", len) }
        ctx.contentResolver.insert(Uri.parse("$CAMERA_PROVIDER/register"), cv) != null
    } catch (_: Throwable) { false }
}
