package com.mediatech.gallery

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "gallery.db", null, 2) {
    companion object {
        @Volatile private var inst: Store? = null
        fun get(ctx: Context): Store = inst ?: synchronized(this) { inst ?: Store(ctx.applicationContext).also { inst = it } }
    }

    /** ok: 0 לא, 1 כן, 2 המצלמה לא הייתה זמינה. hash נשמר כדי לשאול שוב בלי לקרוא את הקובץ. */
    class Cache(val size: Long, val mod: Long, val ok: Int, val hash: String?, val len: Long)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE vcache(id INTEGER PRIMARY KEY, size INTEGER, mod INTEGER, ok INTEGER, h TEXT, len INTEGER)")
        db.execSQL("CREATE TABLE fav(id INTEGER PRIMARY KEY)")
        db.execSQL("CREATE TABLE alb(name TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE albi(album TEXT, id INTEGER, PRIMARY KEY(album, id))")
        db.execSQL("CREATE TABLE recent(q TEXT PRIMARY KEY, t INTEGER)")
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        if (o < 2) {
            db.execSQL("ALTER TABLE vcache ADD COLUMN h TEXT")
            db.execSQL("ALTER TABLE vcache ADD COLUMN len INTEGER")
            // בגרסה הקודמת גם "המצלמה לא זמינה" נשמר כפסילה: מוחקים כדי שייבדקו מחדש
            db.execSQL("DELETE FROM vcache WHERE ok=0")
        }
    }

    private inline fun tx(body: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try { body(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    // ---- verification cache
    fun cache(id: Long): Cache? = readableDatabase.rawQuery("SELECT size, mod, ok, h, len FROM vcache WHERE id=?", arrayOf("$id")).use {
        if (it.moveToFirst()) Cache(it.getLong(0), it.getLong(1), it.getInt(2), it.getString(3), it.getLong(4)) else null
    }
    fun caches(): Map<Long, Cache> = readableDatabase.rawQuery("SELECT id, size, mod, ok, h, len FROM vcache", null).use { c ->
        val m = HashMap<Long, Cache>()
        while (c.moveToNext()) m[c.getLong(0)] = Cache(c.getLong(1), c.getLong(2), c.getInt(3), c.getString(4), c.getLong(5))
        m
    }
    fun putCache(id: Long, size: Long, mod: Long, ok: Int, hash: String, len: Long) {
        val cv = ContentValues().apply { put("id", id); put("size", size); put("mod", mod); put("ok", ok); put("h", hash); put("len", len) }
        writableDatabase.insertWithOnConflict("vcache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- favorites
    fun favorites(): Set<Long> = readableDatabase.rawQuery("SELECT id FROM fav", null).use { c ->
        val s = HashSet<Long>(); while (c.moveToNext()) s.add(c.getLong(0)); s
    }
    fun setFavorite(ids: Collection<Long>, on: Boolean) = tx { db ->
        for (id in ids) if (on) db.insertWithOnConflict("fav", null, ContentValues().apply { put("id", id) }, SQLiteDatabase.CONFLICT_IGNORE)
        else db.delete("fav", "id=?", arrayOf("$id"))
    }

    // ---- albums
    fun albums(): List<String> = readableDatabase.rawQuery("SELECT name FROM alb ORDER BY name", null).use { c ->
        val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(0)); l
    }
    /** false אם כבר קיים אלבום בשם הזה. */
    fun createAlbum(name: String): Boolean =
        writableDatabase.insertWithOnConflict("alb", null, ContentValues().apply { put("name", name) }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    fun deleteAlbum(name: String) {
        writableDatabase.delete("alb", "name=?", arrayOf(name)); writableDatabase.delete("albi", "album=?", arrayOf(name))
    }
    /** false (בלי לשנות כלום) אם כבר קיים אלבום אחר בשם הזה. */
    fun renameAlbum(old: String, new: String): Boolean {
        if (old == new) return true
        if (new in albums()) return false
        tx { db ->
            db.execSQL("UPDATE alb SET name=? WHERE name=?", arrayOf(new, old))
            db.execSQL("DELETE FROM albi WHERE album=?", arrayOf(new))
            db.execSQL("UPDATE albi SET album=? WHERE album=?", arrayOf(new, old))
        }
        return true
    }
    fun addToAlbum(name: String, ids: Collection<Long>) {
        createAlbum(name)
        tx { db -> for (id in ids) db.insertWithOnConflict("albi", null,
            ContentValues().apply { put("album", name); put("id", id) }, SQLiteDatabase.CONFLICT_IGNORE) }
    }
    fun removeFromAlbum(name: String, ids: Collection<Long>) {
        tx { db -> for (id in ids) db.delete("albi", "album=? AND id=?", arrayOf(name, "$id")) }
    }
    fun albumIds(name: String): Set<Long> = readableDatabase.rawQuery("SELECT id FROM albi WHERE album=?", arrayOf(name)).use { c ->
        val s = HashSet<Long>(); while (c.moveToNext()) s.add(c.getLong(0)); s
    }

    // ---- recent searches
    fun recent(): List<String> = readableDatabase.rawQuery("SELECT q FROM recent ORDER BY t DESC LIMIT 8", null).use { c ->
        val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(0)); l
    }
    fun addRecent(q: String) {
        if (q.isBlank()) return
        writableDatabase.insertWithOnConflict("recent", null,
            ContentValues().apply { put("q", q.trim()); put("t", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
    }
}

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun theme(c: Context) = sp(c).getInt("theme", 0)                // 0 מערכת, 1 בהיר, 2 כהה
    fun setTheme(c: Context, v: Int) = sp(c).edit().putInt("theme", v).apply()
    fun cols(c: Context) = sp(c).getInt("cols", 3)
    fun setCols(c: Context, v: Int) = sp(c).edit().putInt("cols", v).apply()
    fun showDuration(c: Context) = sp(c).getBoolean("dur", true)
    fun setShowDuration(c: Context, v: Boolean) = sp(c).edit().putBoolean("dur", v).apply()
    fun autoplay(c: Context) = sp(c).getBoolean("auto", false)
    fun setAutoplay(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto", v).apply()
    fun rememberVolume(c: Context) = sp(c).getBoolean("remvol", true)
    fun setRememberVolume(c: Context, v: Boolean) = sp(c).edit().putBoolean("remvol", v).apply()
    fun volume(c: Context) = sp(c).getFloat("vol", 1f)
    fun setVolume(c: Context, v: Float) = sp(c).edit().putFloat("vol", v).apply()
}
