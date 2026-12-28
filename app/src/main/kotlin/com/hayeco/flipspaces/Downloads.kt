package com.hayeco.flipspaces

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.InputStream

/** Files Pocket XR leaves in the phone's Downloads folder, through MediaStore: no permission and no other app needed. */
object Downloads {
    /** What [from] reads, saved as Downloads/[name]; the name it got there (Android adds " (1)" to one in use). */
    fun save(app: Context, name: String, mime: String, from: InputStream): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = app.contentResolver
        val u = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("MediaStore gave no place for the file")
        try {
            resolver.openOutputStream(u, "w")?.use { from.copyTo(it) } ?: error("cannot write")
            resolver.update(u, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(u, null, null)
            throw e
        }
        return resolver.query(u, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: name
    }
}
