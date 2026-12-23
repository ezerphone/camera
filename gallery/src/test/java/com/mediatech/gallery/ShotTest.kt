package com.mediatech.gallery

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "he-rIL-w390dp-h844dp-notnight-xxhdpi")
class ShotTest {
    private fun scene(i: Int): Bitmap {
        val r = Random(i.toLong()); val b = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val pal = listOf(intArrayOf(0xFFF6B26B.toInt(), 0xFFE06666.toInt(), 0xFF2D3A55.toInt()), intArrayOf(0xFF9FC5E8.toInt(), 0xFF6FA8DC.toInt(), 0xFF274E13.toInt()),
            intArrayOf(0xFFFFD966.toInt(), 0xFFF6B26B.toInt(), 0xFF38761D.toInt()), intArrayOf(0xFFB4A7D6.toInt(), 0xFF8E7CC3.toInt(), 0xFF20124D.toInt()))
        val p = pal[r.nextInt(pal.size)]
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, 360f, p[0], p[1], Shader.TileMode.CLAMP); c.drawRect(0f, 0f, 360f, 360f, paint); paint.shader = null
        paint.color = Color.argb(190, 255, 255, 255); c.drawCircle(60f + r.nextInt(240), 60f + r.nextInt(80), 28f, paint)
        paint.color = p[2]; val path = Path(); path.moveTo(0f, 230f); path.quadTo(90f, 170f, 180f, 225f); path.quadTo(270f, 255f, 360f, 215f); path.lineTo(360f, 360f); path.lineTo(0f, 360f); c.drawPath(path, paint)
        return b
    }

    private fun fake(): List<Video> {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        return (0 until 90).map { i ->
            val isV = i % 3 != 2
            val path = if (i % 7 == 5) "Pictures/Screenshots/" else if (i % 11 == 4) "Pictures/WhatsApp/" else "DCIM/Camera/"
            Video(100L + i, "VID_2026121${i % 10}_214502.3gp", now - (i / 3) * day * (1 + i / 30) - i * 3_600_000L, if (isV) (7_000L + i * 17_000L) else 0L, 38_400_000L, 1920, 1080, path, 0, 0, isV)
        }.also { l -> l.forEach { Thumbs.put(it.id, scene(it.id.toInt())) } }
    }

    private fun shot(a: Activity, name: String) {
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1170, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2532, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1170, 2532)
        val bmp = Bitmap.createBitmap(1170, 2532, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File("/tmp/shots").mkdirs()
        File("/tmp/shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun main_and_others() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
        val vids = fake()
        Repo.fixed = true; Repo.videos = vids; Repo.loaded = true
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        shot(main, "01_gallery")
        val album = Robolectric.buildActivity(AlbumActivity::class.java, Intent(app, AlbumActivity::class.java).putExtra("kind", "camera")).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        shot(album, "03_album")
        val set = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        shot(set, "09_settings")
        val tab = MainActivity::class.java.getDeclaredMethod("selectTab", Int::class.java, Boolean::class.java).apply { isAccessible = true }
        tab.invoke(main, 1, false); shadowOf(android.os.Looper.getMainLooper()).idle(); shot(main, "02_albums")
        tab.invoke(main, 2, false); shadowOf(android.os.Looper.getMainLooper()).idle(); shot(main, "04_search")
        tab.invoke(main, 0, false)
        val grid = MainActivity::class.java.getDeclaredField("videosPage").apply { isAccessible = true }.get(main) as VideoPage
        grid.grid.startSelecting(); grid.grid.selected.addAll(listOf(100L, 101L, 102L, 104L)); grid.grid.startSelecting()
        shadowOf(android.os.Looper.getMainLooper()).idle(); shot(main, "07_select")
        grid.grid.clearSelection()
        grid.grid.scrollBy(0, 2600); shadowOf(android.os.Looper.getMainLooper()).idle(); shot(main, "13_fastscroll")
        for ((c, n) in listOf(5 to "14_cols5", 7 to "15_months", 2 to "16_cols2")) {
            Prefs.setCols(app, c); grid.grid.reloadColumns(); grid.grid.scrollToPosition(0)
            shadowOf(android.os.Looper.getMainLooper()).idle(); shot(main, n)
        }
        Prefs.setCols(app, 3); grid.grid.reloadColumns()
        val photo = vids.first { !it.isVideo }
        val vw = Robolectric.buildActivity(ViewerActivity::class.java, Intent(app, ViewerActivity::class.java).putExtra("ids", longArrayOf(photo.id)).putExtra("index", 0).putExtra("tn", "media_${photo.id}")).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle(); shot(vw, "05_photo")
        Repo.videos = emptyList()
        val empty = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle(); shot(empty, "12_empty")
        val tr = Robolectric.buildActivity(TrashActivity::class.java).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle(); shot(tr, "17_trash_empty")
        Repo.fixed = false; Repo.loaded = false
    }

    @Test fun icon() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val out = Bitmap.createBitmap(1000, 330, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawColor(0xFF3C4043.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val shapes = listOf<(Path) -> Unit>({ it.addCircle(150f, 150f, 120f, Path.Direction.CW) },
            { it.addRoundRect(380f, 30f, 620f, 270f, 60f, 60f, Path.Direction.CW) },
            { it.addRoundRect(710f, 30f, 950f, 270f, 24f, 24f, Path.Direction.CW) })
        val xs = listOf(30, 380, 710)
        for ((i, mk) in shapes.withIndex()) {
            val layer = Bitmap.createBitmap(1000, 330, Bitmap.Config.ARGB_8888); val lc = Canvas(layer)
            // שכבות האייקון: 108 יחידות, החלק הנראה הוא 72 האמצעיות
            val size = (240 * 108 / 72f).toInt(); val off = (size - 240) / 2
            for (res in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
                val d = app.getDrawable(res)!!; d.setBounds(xs[i] - off, 30 - off, xs[i] - off + size, 30 - off + size); d.draw(lc)
            }
            val path = Path(); mk(path)
            c.save(); c.clipPath(path); c.drawBitmap(layer, 0f, 0f, p); c.restore()
        }
        File("/tmp/shots").mkdirs()
        File("/tmp/shots/icon.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
