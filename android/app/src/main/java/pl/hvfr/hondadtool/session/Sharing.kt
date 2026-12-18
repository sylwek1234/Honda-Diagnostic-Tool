package pl.hvfr.hondadtool.session

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Android share-sheet helpers (text and FileProvider-backed files). */
object Sharing {
    fun shareText(ctx: Context, title: String, text: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TEXT, text)
        val chooser = Intent.createChooser(send, title)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    }

    fun shareFile(ctx: Context, file: File, mime: String, title: String, text: String = "") {
        if (!file.isFile) return
        runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newUri(ctx.contentResolver, file.name, uri)
            if (text.isNotBlank()) send.putExtra(Intent.EXTRA_TEXT, text)
            val chooser = Intent.createChooser(send, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(chooser)
        }.onFailure {
            // Fallback: share as plain text if FileProvider fails
            runCatching {
                shareText(ctx, title, file.readText(Charsets.UTF_8))
            }
        }
    }

    /** Writes a generated text report into filesDir/share/ and returns it. */
    fun writeShareFile(ctx: Context, name: String, content: String): File {
        val dir = File(ctx.filesDir, "share")
        dir.mkdirs()
        val f = File(dir, name)
        f.writeText(content, Charsets.UTF_8)
        return f
    }
}
