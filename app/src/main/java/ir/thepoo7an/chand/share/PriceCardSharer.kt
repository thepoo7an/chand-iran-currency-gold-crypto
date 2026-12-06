package ir.thepoo7an.chand.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Writes a rendered price card into `cache/share/` and builds the `ACTION_SEND` chooser for it.
 * Only one card is kept: every share overwrites the previous file, so the cache never grows.
 */
object PriceCardSharer {

    const val SHARE_DIR = "share"
    const val FILE_NAME = "nerkhnama-prices.png"
    const val MIME_TYPE = "image/png"

    fun writePng(context: Context, bitmap: Bitmap): File {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        dir.listFiles()?.filter { it.name != FILE_NAME }?.forEach { it.delete() }
        val file = File(dir, FILE_NAME)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encoding failed" }
        }
        return file
    }

    fun contentUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, ShareImageFileProvider.authority(context.packageName), file)

    fun chooserIntent(uri: Uri, chooserTitle: String, caption: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
