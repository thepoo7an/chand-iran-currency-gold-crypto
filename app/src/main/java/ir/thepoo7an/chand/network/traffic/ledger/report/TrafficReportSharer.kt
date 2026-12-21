package ir.thepoo7an.chand.network.traffic.ledger.report

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import ir.thepoo7an.chand.share.TrafficReportFileProvider
import java.io.File

/**
 * Hands a finished archive to Android's share sheet - and to nothing else.
 *
 * The file stays inside the app's cache directory; what leaves the app is a `content://` URI carrying a
 * one-shot read grant ([Intent.FLAG_GRANT_READ_URI_PERMISSION]) for the target the user picks. There is no
 * upload path here, no background send, no analytics: if the user does not choose a target, the file is
 * never read by anything.
 *
 * The [ClipData] is not decoration: some share targets read the URI from `clipData` instead of
 * `EXTRA_STREAM`, and without it the grant would not travel with the item.
 */
object TrafficReportSharer {

    /** A zip, so a receiving app offers "save" rather than trying to open it as text. */
    const val MIME_TYPE = "application/zip"

    /** The `content://` URI the share sheet may read, through the app's share-only provider. */
    fun contentUri(context: Context, file: File): Uri = FileProvider.getUriForFile(
        context,
        TrafficReportFileProvider.authority(context.packageName),
        file
    )

    /** A chooser that can read [uri] and nothing else. */
    fun chooserIntent(
        uri: Uri,
        chooserTitle: String,
        subject: String,
        mimeType: String = MIME_TYPE
    ): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            clipData = ClipData.newRawUri(subject, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Convenience for the settings screen: the URI for [file] plus the chooser around it. */
    fun shareIntent(
        context: Context,
        file: File,
        chooserTitle: String,
        subject: String,
        mimeType: String = MIME_TYPE
    ): Intent = chooserIntent(contentUri(context, file), chooserTitle, subject, mimeType)
}
