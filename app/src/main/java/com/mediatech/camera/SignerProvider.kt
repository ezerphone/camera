package com.mediatech.camera

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * מענה לשאלה "האם הקובץ הזה נוצר על ידי המצלמה": content://com.mediatek.camera.meta/check?h=<sha256 hex>&l=<אורך>
 * מחזיר עמודה "ok" (1/0). מוגן בהרשאת signature, כך שרק אפליקציה החתומה באותו מפתח יכולה לשאול.
 */
class SignerProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? {
        if (uri.lastPathSegment != "check") return null
        val h = uri.getQueryParameter("h") ?: return null
        val l = uri.getQueryParameter("l")?.toLongOrNull() ?: return null
        val ok = VideoSigner.check(context!!, h, l)
        return MatrixCursor(arrayOf("ok")).apply { addRow(arrayOf<Any>(if (ok) 1 else 0)) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        if (uri.lastPathSegment != "register") return null
        val h = values?.getAsString("h") ?: return null
        val l = values.getAsLong("l") ?: return null
        return if (VideoSigner.register(context!!, h, l)) uri else null
    }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
