package ir.thepoo7an.chand.share

import androidx.core.content.FileProvider
import ir.thepoo7an.chand.R

/**
 * Share-only [FileProvider] for the price-card image, present in **both** flavors.
 *
 * It is its own class (not `androidx.core.content.FileProvider`) on purpose: the manifest merger keys
 * providers by class name, and the store flavor removes the updater's `androidx.core.content.FileProvider`
 * entry. A distinct class and authority (`${applicationId}.shareimage`) keep this provider untouched by
 * that removal, and its paths file exposes only `cache/share/`. It needs no permission at all, so the
 * store flavor still declares no `REQUEST_INSTALL_PACKAGES`.
 */
class ShareImageFileProvider : FileProvider(R.xml.share_image_paths) {
    companion object {
        /** Authority suffix after the (flavor/build-type specific) application id. */
        const val AUTHORITY_SUFFIX = ".shareimage"

        fun authority(packageName: String): String = packageName + AUTHORITY_SUFFIX
    }
}
