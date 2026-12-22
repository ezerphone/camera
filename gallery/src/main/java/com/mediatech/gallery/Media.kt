package com.mediatech.gallery

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.security.MessageDigest
import java.util.concurrent.Executors

/** פריט מדיה: סרטון (isVideo) או תמונה. סרטונים מוצגים רק אם אומתו; תמונות מוצגות תמיד. */
data class Video(
    val id: Long, val name: String, val taken: Long, val durMs: Long, val size: Long,
    val w: Int, val h: Int, val path: String, val modified: Long, val expires: Long,
    val isVideo: Boolean = true, val ext: Uri? = null
) {
    val uri: Uri get() = ext ?: ContentUris.withAppendedId(
        if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

/** מקור הסרטונים. מציג רק סרטונים שהמצלמה אישרה (בשקט): אין בשום מקום זכר למה שלא אושר. */
object Repo {
    private const val CAMERA_PROVIDER = "content://com.mediatek.camera.meta"
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile var videos: List<Video> = emptyList()
    @Volatile var trashed: List<Video> = emptyList()
    @Volatile var loaded = false

    /** לבדיקות בלבד: משתמש בנתונים שהוזנו ולא קורא מ-MediaStore */
    @Volatile var fixed = false

    fun refresh(ctx: Context, onProgress: ((Int, Int) -> Unit)? = null, done: () -> Unit) {
        if (fixed) { main.post(done); return }
        val app = ctx.applicationContext
        io.execute {
            val store = Store.get(app)
            val v = load(app, store, false, onProgress) { part -> if (!loaded && part.isNotEmpty()) { videos = part; main.post(done) } }
            val t = load(app, store, true, null)
            videos = v; trashed = t; loaded = true
            main.post(done)
        }
    }

    fun remove(ids: Collection<Long>) {
        videos = videos.filter { it.id !in ids }
        trashed = trashed.filter { it.id !in ids }
    }

    fun byIds(ids: LongArray): List<Video> {
        val m = videos.associateBy { it.id }
        return ids.toList().mapNotNull { m[it] }
    }

    private fun load(ctx: Context, store: Store, trashed: Boolean, progress: ((Int, Int) -> Unit)?,
                      partial: ((List<Video>) -> Unit)? = null): List<Video> {
        val raw = query(ctx, trashed)
        val now = System.currentTimeMillis() / 1000
        val verdict = arrayOfNulls<Boolean>(raw.size)
        val todo = ArrayList<Int>()
        raw.forEachIndexed { i, v ->
            val c = store.cache(v.id)
            if (!v.isVideo) verdict[i] = true
            else if (c != null && c.size == v.size && c.mod == v.modified && (c.ok || now - v.modified > 600)) verdict[i] = c.ok
            else todo.add(i)
        }
        // שלב 1: מה שכבר מאומת במטמון מוצג מיד
        if (todo.isNotEmpty()) partial?.invoke(raw.filterIndexed { i, _ -> verdict[i] == true })
        // שלב 2: חישוב במקביל לשאר
        if (todo.isNotEmpty()) {
            val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
            val doneCount = java.util.concurrent.atomic.AtomicInteger(0)
            val futures = todo.map { i ->
                pool.submit {
                    val v = raw[i]
                    val r = try {
                        val (h, len) = fingerprint(ctx, v.uri)
                        isCameraVideo(ctx, h, len)
                    } catch (_: Throwable) { false }
                    synchronized(store) { store.putCache(v.id, v.size, v.modified, r) }
                    verdict[i] = r
                    val d = doneCount.incrementAndGet()
                    progress?.let { p -> main.post { p(d, todo.size) } }
                }
            }
            futures.forEach { try { it.get() } catch (_: Throwable) {} }
            pool.shutdown()
        }
        return raw.filterIndexed { i, _ -> verdict[i] == true }
    }

    /** האם הסרטון מאומת במטמון ולא השתנה מאז (גודל וזמן שינוי זהים). */
    fun trustedByCache(ctx: Context, v: Video): Boolean {
        if (v.id < 0 || !v.isVideo) return false
        val c = Store.get(ctx).cache(v.id) ?: return false
        return c.ok && c.size == v.size && c.mod == v.modified
    }

    /** כל התמונות (בלי סרטונים), מהחדשה לישנה. */
    fun photos(ctx: Context): List<Video> = query(ctx, false, false).sortedByDescending { it.taken }

    private fun query(ctx: Context, trashed: Boolean): List<Video> =
        (query(ctx, trashed, true) + query(ctx, trashed, false)).sortedByDescending { it.taken }

    private fun query(ctx: Context, trashed: Boolean, videos: Boolean): List<Video> {
        val proj = if (!videos) arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT, MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_MODIFIED, MediaStore.MediaColumns.DATE_EXPIRES
        ) else arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_TAKEN,
            MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.RELATIVE_PATH,
            MediaStore.Video.Media.DATE_MODIFIED, MediaStore.MediaColumns.DATE_EXPIRES
        )
        val args = Bundle().apply {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Video.Media.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
        }
        val list = ArrayList<Video>()
        val coll = if (videos) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(coll, proj, args, null)?.use { c ->
            while (c.moveToNext()) {
                val added = c.getLong(3)
                val taken = c.getLong(2).let { if (it > 0) it else added * 1000 }
                list.add(Video(c.getLong(0), c.getString(1) ?: "", taken, if (videos) c.getLong(4) else 0L, c.getLong(5),
                    c.getInt(6), c.getInt(7), c.getString(8) ?: "", c.getLong(9), c.getLong(10), videos))
            }
        }
        return list
    }

    /** (sha256 hex, אורך) של תוכן הקובץ - אותו חישוב כמו במצלמה. */
    fun fingerprint(ctx: Context, uri: Uri): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        var len = 0L
        ctx.contentResolver.openInputStream(uri)!!.use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n); len += n
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) } to len
    }

    fun isCameraVideo(ctx: Context, h: String, len: Long): Boolean = try {
        ctx.contentResolver.query(Uri.parse("$CAMERA_PROVIDER/check?h=$h&l=$len"), null, null, null, null)
            ?.use { it.moveToFirst() && it.getInt(0) == 1 } ?: false
    } catch (_: Throwable) { false }

    /** רישום עותק שהגלריה יצרה (חיתוך) כסרטון מאושר. */
    fun registerWithCamera(ctx: Context, h: String, len: Long): Boolean = try {
        val cv = android.content.ContentValues().apply { put("h", h); put("l", len) }
        ctx.contentResolver.insert(Uri.parse("$CAMERA_PROVIDER/register"), cv) != null
    } catch (_: Throwable) { false }
}
