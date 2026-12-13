package ir.thepoo7an.chand.share

import androidx.core.content.FileProvider
import ir.thepoo7an.chand.R

/**
 * Share-only [FileProvider] for the diagnostics archive, present in **both** flavors.
 *
 * Same reasoning as [ShareImageFileProvider]: the manifest merger keys providers by class name, and the
 * store flavor removes the updater's `androidx.core.content.FileProvider` entry, so this needs its own
 * class and its own authority (`${applicationId}.trafficreport`). It exposes exactly one directory -
 * `cache/traffic-reports/` - which holds nothing but archives this app generated moments ago.
 *
 * The archive is never written anywhere a file manager or another app can reach on its own: it lives in
 * the app's cache directory, it is granted to the chosen share target through
 * [android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION], and it is deleted with the cache.
 */
class TrafficReportFileProvider : FileProvider(R.xml.traffic_report_paths) {
    companion object {
        /** Authority suffix after the (flavor/build-type specific) application id. */
        const val AUTHORITY_SUFFIX = ".trafficreport"

        fun authority(packageName: String): String = packageName + AUTHORITY_SUFFIX
    }
}
