package com.mediatech.camera

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * רישום פרטי של סרטונים שצולמו על ידי המצלמה הזו.
 *
 * הקובץ עצמו לא משתנה בכלל: אין בו שום חתימה או סימן. בסיום ההקלטה המצלמה מחשבת SHA-256 של הקובץ,
 * חותמת (ECDSA, מפתח ב-Android Keystore שאי אפשר לייצא) על ה-hash והאורך, ושומרת את הרשומה
 * במאגר פרטי של האפליקציה. מי שרוצה לדעת אם קובץ נוצר כאן שואל את [SignerProvider], שמחשב מחדש
 * ומאמת את החתימה. קובץ שלא נרשם, או שנערך בבית אחד, או שהועתק ממכשיר אחר - לא יאומת.
 */
object VideoSigner {
    private const val ALIAS = "camera_video_sign_v1"

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "meta.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE r(h TEXT PRIMARY KEY, l INTEGER NOT NULL, s BLOB NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}
    }

    @Synchronized
    private fun entry(): KeyStore.PrivateKeyEntry {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.let { return it }
        fun generate(strongBox: Boolean) {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
            if (strongBox && Build.VERSION.SDK_INT >= 28) spec.setIsStrongBoxBacked(true)
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                .apply { initialize(spec.build()) }
                .generateKeyPair()
        }
        try { generate(true) } catch (_: Exception) { generate(false) }
        return ks.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
    }

    private fun message(hash: ByteArray, len: Long): ByteArray =
        ByteBuffer.allocate(hash.size + 8).put(hash).putLong(len).array()

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** מחשב hash לתוכן של [uri] (בלי לשנות אותו). מחזיר זוג (hex, אורך). */
    fun fingerprint(context: Context, uri: Uri): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        var len = 0L
        context.contentResolver.openInputStream(uri)!!.use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n); len += n
            }
        }
        return hex(md.digest()) to len
    }

    /** רושם את הסרטון ב-[uri] כסרטון שצולם כאן. הקובץ עצמו לא נוגעים בו. */
    fun sign(context: Context, uri: Uri): Boolean = try {
        val (h, len) = fingerprint(context, uri)
        register(context, h, len)
    } catch (_: Throwable) { false }

    /** רושם hash+אורך (למשל של עותק חתוך שהגלריה יצרה). */
    fun register(context: Context, h: String, len: Long): Boolean = try {
        val hashBytes = h.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(entry().privateKey) }
            .also { it.update(message(hashBytes, len)) }.sign()
        val cv = ContentValues().apply { put("h", h); put("l", len); put("s", sig) }
        Db(context).writableDatabase.use { it.insertWithOnConflict("r", null, cv, SQLiteDatabase.CONFLICT_REPLACE) }
        true
    } catch (_: Throwable) { false }

    /** האם קובץ עם ה-hash והאורך האלה נרשם כאן, והחתימה שלו תקפה. */
    fun check(context: Context, hash: String, len: Long): Boolean = try {
        Db(context).readableDatabase.use { db ->
            db.rawQuery("SELECT l, s FROM r WHERE h = ?", arrayOf(hash)).use { c ->
                if (!c.moveToFirst() || c.getLong(0) != len) false
                else {
                    val hashBytes = hash.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    Signature.getInstance("SHA256withECDSA").apply { initVerify(entry().certificate.publicKey) }
                        .also { it.update(message(hashBytes, len)) }.verify(c.getBlob(1))
                }
            }
        }
    } catch (_: Throwable) { false }
}
