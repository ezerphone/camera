package com.mediatech.gallery

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "gallery.db", null, 1) {
    companion object {
        @Volatile private var inst: Store? = null
        fun get(ctx: Context): Store = inst ?: synchronized(this) { inst ?: Store(ctx.applicationContext).also { inst = it } }
    }

    class Cache(val size: Long, val mod: Long, val ok: Boolean)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE vcache(id INTEGER PRIMARY KEY, size INTEGER, mod INTEGER, ok INTEGER)")
        db.execSQL("CREATE TABLE fav(id INTEGER PRIMARY KEY)")
        db.execSQL("CREATE TABLE alb(name TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE albi(album TEXT, id INTEGER, PRIMARY KEY(album, id))")
        db.execSQL("CREATE TABLE recent(q TEXT PRIMARY KEY, t INTEGER)")
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}

    // ---- verification cache
    fun cache(id: Long): Cache? = readableDatabase.rawQuery("SELECT size, mod, ok FROM vcache WHERE id=?", arrayOf("$id")).use {
        if (it.moveToFirst()) Cache(it.getLong(0), it.getLong(1), it.getInt(2) == 1) else null
    }
    fun putCache(id: Long, size: Long, mod: Long, ok: Boolean) {
        val cv = ContentValues().apply { put("id", id); put("size", size); put("mod", mod); put("ok", if (ok) 1 else 0) }
        writableDatabase.insertWithOnConflict("vcache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- favorites
    fun favorites(): Set<Long> = readableDatabase.rawQuery("SELECT id FROM fav", null).use { c ->
        val s = HashSet<Long>(); while (c.moveToNext()) s.add(c.getLong(0)); s
    }
    fun setFavorite(ids: Collection<Long>, on: Boolean) {
        val db = writableDatabase
        for (id in ids) if (on) db.insertWithOnConflict("fav", null, ContentValues().apply { put("id", id) }, SQLiteDatabase.CONFLICT_IGNORE)
        else db.delete("fav", "id=?", arrayOf("$id"))
    }

    // ---- albums
    fun albums(): List<String> = readableDatabase.rawQuery("SELECT name FROM alb ORDER BY name", null).use { c ->
        val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(0)); l
    }
    fun createAlbum(name: String) {
        writableDatabase.insertWithOnConflict("alb", null, ContentValues().apply { put("name", name) }, SQLiteDatabase.CONFLICT_IGNORE)
    }
    fun deleteAlbum(name: String) {
        writableDatabase.delete("alb", "name=?", arrayOf(name)); writableDatabase.delete("albi", "album=?", arrayOf(name))
    }
    fun renameAlbum(old: String, new: String) {
        val db = writableDatabase
        db.execSQL("UPDATE OR IGNORE alb SET name=? WHERE name=?", arrayOf(new, old))
        db.execSQL("UPDATE OR IGNORE albi SET album=? WHERE album=?", arrayOf(new, old))
    }
    fun addToAlbum(name: String, ids: Collection<Long>) {
        createAlbum(name)
        for (id in ids) writableDatabase.insertWithOnConflict("albi", null,
            ContentValues().apply { put("album", name); put("id", id) }, SQLiteDatabase.CONFLICT_IGNORE)
    }
    fun removeFromAlbum(name: String, ids: Collection<Long>) {
        for (id in ids) writableDatabase.delete("albi", "album=? AND id=?", arrayOf(name, "$id"))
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
