package pl.hvfr.hondadtool.session

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Publishes ROM backups into the public Download folder visible in system Files. */
object RomDownloads {
    fun publish(ctx: Context, source: File, displayName: String = source.name): String {
        if (!source.isFile) throw IllegalArgumentException("Brak pliku: ${source.absolutePath}")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishMediaStore(ctx, source, displayName)
        } else {
            publishLegacy(ctx, source, displayName)
        }
    }

    private fun publishMediaStore(ctx: Context, source: File, displayName: String): String {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Nie udało się utworzyć pliku w Pobranych")
        try {
            val out = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("Nie udało się otworzyć pliku w Pobranych")
            out.use { target ->
                source.inputStream().use { input -> input.copyTo(target) }
            }
            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return "${Environment.DIRECTORY_DOWNLOADS}/$displayName"
    }

    @Suppress("DEPRECATION")
    private fun publishLegacy(ctx: Context, source: File, displayName: String): String {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("Brak dostępu do folderu Pobrane")
        }
        val dest = File(dir, displayName)
        source.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf("application/octet-stream"), null)
        return dest.absolutePath
    }
}
