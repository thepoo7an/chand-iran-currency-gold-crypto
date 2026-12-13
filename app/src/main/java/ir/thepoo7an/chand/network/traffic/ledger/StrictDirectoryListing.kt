package ir.thepoo7an.chand.network.traffic.ledger

import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * What one attempt to inspect a directory actually established.
 *
 * The ledger's normal listing ([TrafficLedgerStore.shards]) is best-effort by design: recording must never be
 * disturbed by a filesystem that refuses to answer, so a broken directory reads as "no shards". That is the
 * right answer for *reading* and the wrong answer for *deleting*: "I could not look" is not "there is
 * nothing left", and a deletion that reports success it could not verify is worse than a deletion that
 * admits it failed.
 *
 * This type exists so those three facts can never be confused:
 * - [Absent] - the path is genuinely not there (a readable parent does not contain it);
 * - [Present] - the directory was listed, so its contents are known exactly, empty or not;
 * - [Failed] - the path exists but could not be inspected, or even that cannot be decided.
 *
 * Only [Absent] and an empty [Present] mean "nothing is left".
 */
sealed interface StrictDirectoryListing {

    /** The path does not exist, and a readable parent directory proves it was not merely unreadable. */
    data object Absent : StrictDirectoryListing

    /** The directory was listed: [files] is exactly what it holds right now. */
    data class Present(val files: List<File>) : StrictDirectoryListing

    /** The listing could not be performed, so nothing about the contents is known. */
    data class Failed(val cause: Throwable? = null) : StrictDirectoryListing

    /**
     * True **only** when the attempt proved there is nothing left: a genuinely absent path, or a listed
     * directory with no files. A failed listing is never proof, whatever the caller hopes.
     */
    val isProvenEmpty: Boolean
        get() = when (this) {
            Absent -> true
            is Present -> files.isEmpty()
            is Failed -> false
        }
}

/**
 * Inspects [directory] without ever turning a failure into an empty result.
 *
 * `File.exists() == false` is two different facts - the path is gone, or it cannot be stat'ed - so a missing
 * path is only called [StrictDirectoryListing.Absent] when its parent is readable and does not list an entry
 * with that name. Everything else is [StrictDirectoryListing.Failed], which callers must treat as "cannot
 * verify" rather than "empty".
 */
fun listDirectoryStrictly(directory: File): StrictDirectoryListing = try {
    if (directory.exists()) {
        val files = directory.listFiles()
        if (files == null) {
            // Exists and cannot be listed: a file where a directory was expected, a permission wall, a card
            // that stopped answering. All of them are "unknown", not "empty".
            StrictDirectoryListing.Failed()
        } else {
            StrictDirectoryListing.Present(files.toList())
        }
    } else {
        val parent = directory.parentFile
        val siblings = parent?.takeIf { it.exists() }?.listFiles()
        when {
            siblings == null -> StrictDirectoryListing.Failed()
            siblings.any { it.name == directory.name } -> StrictDirectoryListing.Failed()
            else -> StrictDirectoryListing.Absent
        }
    }
} catch (ce: CancellationException) {
    throw ce
} catch (t: Throwable) {
    StrictDirectoryListing.Failed(t)
}
