package com.mediatech.gallery

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.security.MessageDigest

/** מצלמה ו-MediaStore מדומים, כדי לבדוק את ההתנהגות האמיתית של הגלריה מולם. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "he-rIL-w390dp-h844dp-notnight-xxhdpi")
class BugTest {
    class F(val id: Long, val video: Boolean, var file: File, var mod: Long, var path: String = "DCIM/Camera/", val vol: String = "external_primary")
    companion object {
        val files = ArrayList<F>(); val signed = HashSet<String>(); var cameraUp = true; var opens = 0; var slowId = -1L
        fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    }
    open class Base : ContentProvider() {
        override fun onCreate() = true
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(u: Uri): String? = null
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }
    class Media : Base() {
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = query(u, p, null as Bundle?, null)
        override fun query(u: Uri, p: Array<out String>?, q: Bundle?, c: CancellationSignal?): Cursor {
            val cols = p ?: arrayOf("_display_name", "_size")
            val m = MatrixCursor(cols)
            val trash = q?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) == MediaStore.MATCH_ONLY
            val where = q?.getString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION)
            val one = u.lastPathSegment?.toLongOrNull()
            if (!trash) for (f in files.toList()) {
                if (one == null && f.video != u.toString().contains("/video/")) continue
                if (one != null && f.id != one) continue
                if (where != null && where != "_id=${f.id}") continue
                m.addRow(cols.map { when (it) { "_id" -> f.id; "_display_name" -> f.file.name; "datetaken" -> f.mod * 1000; "date_added", "date_modified" -> f.mod
                    "_size" -> f.file.length(); "relative_path" -> f.path; "volume_name" -> f.vol; "duration" -> 5000; else -> 0 } })
            }
            return m
        }
        override fun openFile(u: Uri, mode: String): ParcelFileDescriptor {
            val f = files.first { it.id == u.lastPathSegment!!.toLong() }
            return ParcelFileDescriptor.open(f.file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }
    class Camera : Base() {
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
            if (!cameraUp) return null
            return MatrixCursor(arrayOf("ok")).apply { addRow(arrayOf(if (u.getQueryParameter("h") in signed) 1 else 0)) }
        }
        override fun query(u: Uri, p: Array<out String>?, q: Bundle?, c: CancellationSignal?) = query(u, p, null, null, null)
    }

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val old = System.currentTimeMillis() / 1000 - 90_000

    private fun file(id: Long, name: String, body: String) = File(app.cacheDir, name).apply { writeBytes(ByteArray(5000) { body[it % body.length].code.toByte() }); setLastModified(old * 1000) }
    private fun video(id: Long, ok: Boolean, mod: Long = old) = F(id, true, file(id, "v$id.3gp", "video$id"), mod).also { files.add(it)
        shadowOf(app.contentResolver).registerInputStreamSupplier(Uri.parse("content://media/external/video/media/$id")) { opens++; if (id == slowId) Thread.sleep(3000); files.first { f -> f.id == id }.file.inputStream() }
        if (ok) signed.add(sha(it.file)) }
    private fun photo(id: Long) = F(id, false, file(id, "p$id.jpg", "photo$id"), old).also { files.add(it) }

    @Before fun setUp() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        files.clear(); signed.clear(); cameraUp = true; opens = 0; slowId = -1
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
        val f = Store::class.java.getDeclaredField("inst").apply { isAccessible = true }; f.set(null, null)
        for (n in listOf("approved", "inFlight", "removedAt", "lastAsk")) Repo::class.java.getDeclaredField(n).apply { isAccessible = true }.get(Repo).let { (it as? MutableMap<*, *>)?.clear(); (it as? MutableSet<*>)?.clear() }
        Repo::class.java.getDeclaredField("notifyPosted").apply { isAccessible = true }.set(Repo, false)
        Repo::class.java.getDeclaredField("autoRefresh").apply { isAccessible = true }.set(Repo, null)
        Repo.fixed = false; Repo.loaded = false; Repo.videos = emptyList(); Repo.trashed = emptyList()
        ShadowContentResolver.registerProviderInternal("media", Robolectric.buildContentProvider(Media::class.java).create("media").get())
        ShadowContentResolver.registerProviderInternal("com.mediatek.camera.meta", Robolectric.buildContentProvider(Camera::class.java).create("com.mediatek.camera.meta").get())
    }

    private fun pump(ms: Long = 5000, until: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60)); if (until()) return; Thread.sleep(15) }
        assertTrue("timeout", until())
    }
    private fun refresh() { var d = false; Repo.refresh(app) { d = true }; pump { d } }
    private fun ids() = Repo.videos.map { it.id }.toSet()
    private fun texts(v: View): List<String> = when (v) { is TextView -> if (v.isShown) listOf(v.text.toString()) else emptyList()
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }; else -> emptyList() }

    @Test fun onlySignedVideosAndAllPhotos() {
        photo(1); video(2, true); video(3, false)
        refresh(); pump { Repo.settled && 2L in ids() }
        assertEquals(setOf(1L, 2L), ids())
        // רענון שני: בלי לקרוא שוב אף קובץ
        val n = opens; refresh(); pump { Repo.settled }
        assertEquals(n, opens); assertEquals(setOf(1L, 2L), ids())
    }

    @Test fun cameraDownThenUp_videoComesBack() {
        video(2, true); cameraUp = false
        refresh(); pump { Repo.settled }; assertEquals(emptySet<Long>(), ids())
        val n = opens; cameraUp = true
        refresh(); pump { 2L in ids() }
        assertEquals("קובץ נקרא שוב בלי צורך", n, opens)
    }

    @Test fun slowVideoDoesNotDelayOthers() {
        photo(1); video(2, true); video(9, true); slowId = 9
        refresh(); assertTrue(1L in ids())
        pump(1500) { 2L in ids() }
        assertFalse(9L in ids()); assertFalse(Repo.settled)
        photo(5); refresh(); assertTrue("תמונה חדשה חיכתה לסרטון הגדול", 5L in ids())
        pump { 9L in ids() }
    }

    @Test fun replacedFileIsNotTrusted() {
        val f = video(2, true); refresh(); pump { 2L in ids() }
        val v = Repo.videos.single()
        assertTrue(Repo.verify(app, v))
        f.file.writeBytes(ByteArray(5000) { 7 })                    // אותו גודל, תוכן אחר, הרשימה בזיכרון עוד ישנה
        assertFalse(Repo.verify(app, v))
        f.file = file(2, "v2.3gp", "video2"); assertTrue(Repo.verify(app, v))
        f.mod += 50; refresh(); pump { ids() == setOf(2L) }
    }

    @Test fun removedItemDoesNotReturnFromRunningScan_andUpgradeKeepsApproved() {
        photo(1); photo(2); refresh(); assertEquals(setOf(1L, 2L), ids())
        Repo.remove(listOf(1L)); assertEquals(setOf(2L), ids())
        val p = app.getDatabasePath("up.db"); p.parentFile!!.mkdirs()
        val db = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(p, null)
        db.execSQL("CREATE TABLE vcache(id INTEGER PRIMARY KEY, size INTEGER, mod INTEGER, ok INTEGER)")
        db.execSQL("INSERT INTO vcache VALUES(1,10,10,1)"); db.execSQL("INSERT INTO vcache VALUES(2,10,10,0)")
        Store.get(app).onUpgrade(db, 1, 2)
        db.rawQuery("SELECT id, h FROM vcache", null).use { assertEquals(1, it.count) }
        db.close()
    }

    @Test fun albumRenameCollision() {
        val s = Store.get(app); assertTrue(s.createAlbum("א")); s.addToAlbum("א", listOf(1, 2)); s.createAlbum("ב"); s.addToAlbum("ב", listOf(3))
        assertFalse(s.createAlbum("א")); assertFalse(s.renameAlbum("א", "ב"))
        assertEquals(setOf(1L, 2L), s.albumIds("א")); assertEquals(setOf(3L), s.albumIds("ב"))
        assertTrue(s.renameAlbum("א", "ג")); assertEquals(setOf(1L, 2L), s.albumIds("ג")); assertEquals(listOf("ב", "ג"), s.albums())
    }

    @Test fun noLoadingOrFilteringTexts() {
        video(9, false); slowId = 9
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val a = c.get()
        pump { Repo.loaded }
        var t = texts(a.window.decorView)
        assertFalse(t.toString(), t.any { "טוען" in it || "בודק" in it || "אין פריטים" in it })
        pump { Repo.settled }; pump { texts(a.window.decorView).any { "אין פריטים" in it } }
        // גם כשריק: הלשוניות וההגדרות נגישות
        val tab = MainActivity::class.java.getDeclaredMethod("selectTab", Int::class.java, Boolean::class.java).apply { isAccessible = true }
        tab.invoke(a, 1, false); t = texts(a.window.decorView); assertTrue(t.toString(), t.any { "סל המחזור" in it })
        c.pause().stop().destroy()
    }

    @Test fun searchSelectionCanBeClosed() {
        photo(1); photo(2)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); pump { ids().size == 2 }
        val s = MainActivity::class.java.getDeclaredField("search").apply { isAccessible = true }.get(a) as SearchView
        val tab = MainActivity::class.java.getDeclaredMethod("selectTab", Int::class.java, Boolean::class.java).apply { isAccessible = true }
        tab.invoke(a, 2, false); s.restore(Bundle().apply { putString("q", "p"); }); assertEquals(2, s.grid.videos.size)
        s.grid.selected.add(1L); s.grid.startSelecting()
        assertTrue(texts(a.window.decorView).any { it == "נבחרו 1" })
        a.onBackPressed(); assertFalse(s.grid.selecting); assertFalse(a.isFinishing)
    }

    @Test fun trimAndViewerAfterProcessDeath() {
        photo(1); video(2, true)
        Robolectric.buildActivity(TrimActivity::class.java, Intent(app, TrimActivity::class.java).putExtra("id", 2L)).setup().pause().stop().destroy()
        val v = Robolectric.buildActivity(ViewerActivity::class.java, Intent(app, ViewerActivity::class.java).putExtra("ids", longArrayOf(1L)).putExtra("index", 0)).setup().get()
        assertFalse(v.isFinishing)
    }

    private fun field(o: Any, n: String): Any? = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
    private fun png(f: F) = f.also { val b = Bitmap.createBitmap(390, 844, Bitmap.Config.ARGB_8888); b.eraseColor(Color.RED); it.file.outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 90, o) } }

    private fun layout(a: android.app.Activity) = a.window.decorView.apply {
        measure(View.MeasureSpec.makeMeasureSpec(1170, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2532, View.MeasureSpec.EXACTLY)); layout(0, 0, 1170, 2532) }

    @Test fun openWithPhoto_findsNeighbours_andDeleteIsSafe() {
        png(photo(1)); png(photo(2)); png(photo(3))
        val i = Intent(Intent.ACTION_VIEW).setClass(app, ViewerActivity::class.java).setDataAndType(Uri.parse("content://media/external/images/media/2"), "image/jpeg")
        val a = Robolectric.buildActivity(ViewerActivity::class.java, i).setup().get()
        pump { field(a, "external") == false }
        assertEquals(3, (field(a, "list") as List<*>).size)
        ViewerActivity::class.java.getDeclaredMethod("deleteCurrent").apply { isAccessible = true }.invoke(a)
        val cb = BaseActivity::class.java.getDeclaredField("pending").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (cb.get(a) as (() -> Unit)?)?.invoke()
        assertFalse(a.isFinishing)
    }

    private fun ev(t: Long, act: Int, vararg pts: Pair<Float, Float>): MotionEvent {
        val p = pts.mapIndexed { i, _ -> MotionEvent.PointerProperties().apply { id = i } }.toTypedArray()
        val c = pts.map { MotionEvent.PointerCoords().apply { x = it.first; y = it.second; pressure = 1f; size = 1f } }.toTypedArray()
        return MotionEvent.obtain(0, t, act, pts.size, p, c, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    @Test fun gestures_pinchNeverPages_andTwoFastSwipesMoveTwo() {
        for (k in 1L..4L) png(photo(k))
        refresh()
        val order = Repo.videos.map { it.id }.toLongArray()
        val a = Robolectric.buildActivity(ViewerActivity::class.java, Intent(app, ViewerActivity::class.java).putExtra("ids", order).putExtra("index", 1)).setup().get()
        layout(a)
        val t = field(a, "touch") as View
        // צביטה ואז הרמת אצבע אחת: האצבע שנשארה רחוקה מאוד מנקודת ההתחלה
        t.dispatchTouchEvent(ev(0, MotionEvent.ACTION_DOWN, 200f to 900f))
        t.dispatchTouchEvent(ev(10, MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 200f to 900f, 900f to 1200f))
        t.dispatchTouchEvent(ev(20, MotionEvent.ACTION_MOVE, 210f to 900f, 890f to 1200f))
        t.dispatchTouchEvent(ev(30, MotionEvent.ACTION_POINTER_UP, 210f to 900f, 890f to 1200f))
        t.dispatchTouchEvent(ev(40, MotionEvent.ACTION_MOVE, 890f to 1300f))
        t.dispatchTouchEvent(ev(50, MotionEvent.ACTION_UP, 890f to 1300f))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        assertEquals(1, field(a, "index")); assertFalse(a.isFinishing)
        fun swipe() { t.dispatchTouchEvent(ev(0, MotionEvent.ACTION_DOWN, 200f to 900f)); for (k in 1..5) t.dispatchTouchEvent(ev(k * 10L, MotionEvent.ACTION_MOVE, 200f + k * 120 to 900f)); t.dispatchTouchEvent(ev(60, MotionEvent.ACTION_UP, 800f to 900f)) }
        swipe(); swipe()
        repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
        assertEquals(3, field(a, "index")); assertEquals(0f, (field(a, "img") as View).translationX)
    }

    @Test fun longPressNearEdgeSelectsOnlyOne() {
        for (k in 1L..90L) photo(k)
        refresh()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); pump { ids().size == 90 }
        val g = (field(a, "videosPage") as VideoPage).grid
        layout(a); shadowOf(Looper.getMainLooper()).idle(); layout(a)
        val y = g.height - 60f; val x = 200f
        g.dispatchTouchEvent(ev(0, MotionEvent.ACTION_DOWN, x to y))
        g.findChildViewUnder(x, y)!!.performLongClick()
        for (k in 1..20) { g.dispatchTouchEvent(ev(k * 16L, MotionEvent.ACTION_MOVE, x + k % 3 to y)); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
        g.dispatchTouchEvent(ev(400, MotionEvent.ACTION_UP, x to y))
        assertEquals(1, g.selected.size)
        // סינון שמסיר את הנבחרים מעדכן את המונה / יוצא מהבחירה
        g.videos = g.videos.filter { it.id !in g.selected }; assertFalse(g.selecting)
    }

    @Test fun sameFolderOnCardIsSeparate() {
        photo(1); files.add(F(2, false, file(2, "c.jpg", "c"), old, "DCIM/Camera/", "1a2b-3c4d")); refresh()
        val f = Repo.videos.map { it.folder }.toSet(); assertEquals(2, f.size)
        assertEquals(setOf("מצלמה", "מצלמה (כרטיס זיכרון)"), f.map { folderName(it) }.toSet())
    }

    @Test fun ocrCutsBetweenLines() {
        val b = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.WHITE)
        val p = Paint().apply { color = Color.BLACK }
        for (l in 0 until 10) for (x in 0 until 20) c.drawRect(x * 10f, l * 40f, x * 10f + 5, l * 40f + 30, p)
        val r = Ocr.quietRow(b, 300, 350); assertTrue("$r", (r - 1) % 40 >= 30)
    }
}
