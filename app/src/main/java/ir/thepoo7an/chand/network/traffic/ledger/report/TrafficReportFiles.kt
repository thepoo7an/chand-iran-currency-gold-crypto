package ir.thepoo7an.chand.network.traffic.ledger.report

/**
 * The names, limits and prose of a shared diagnostics report, in one place.
 *
 * The archive is self-describing on purpose: whoever receives it needs `README.txt` to know what
 * `encodedBodyBytes` is and is not, and needs the `limitations` list inside `summary.json` to know which
 * numbers are process-local. Keeping that text here (rather than in the UI) means the report explains
 * itself even when it is read months later on another machine.
 */
object TrafficReportFiles {

    /** Version of the archive layout; bump it when an entry or a field changes meaning. */
    const val REPORT_VERSION = 1

    /** Report files live in `cacheDir/traffic-reports/`, never in the ledger directory. */
    const val DIRECTORY = "traffic-reports"

    const val FILE_PREFIX = "nerkhnama-traffic-report-"

    /** Only the newest few archives are kept: a report is a message, not an archive of messages. */
    const val KEEP_REPORTS = 3

    /**
     * Hard budget for `traffic-ledger.jsonl` (before zip compression).
     *
     * A call line is roughly 370 bytes, so 8 MiB is on the order of twenty thousand records - days of
     * normal use - while staying small enough to share over any messenger. Older whole days are dropped
     * first and named in `summary.json`.
     */
    const val MAX_JSONL_BYTES = 8L * 1024L * 1024L

    /** Explains the archive to the person who receives it. Plain text on purpose. */
    val README: String = """
        Nerkhnama - network traffic diagnostics
        =======================================

        This archive was produced by the app itself, on the device, and shared by its user. It was not
        uploaded anywhere: the app has no diagnostics backend.

        Files
        -----
        manifest.json         What produced the archive (app version, ledger schema version), when, and
                              which period the included records cover.
        traffic-ledger.jsonl  The measured records, one JSON object per line, exactly as the app stored
                              them. Three kinds, told apart by the "kind" field:
                                call       one HTTP call: host, path (no query string), method, status,
                                           attempt, redirect hops, outcome, body state, byte counts
                                operation  one logical piece of work (a market refresh, a chart load), with
                                           the number of calls that carried its id
                                counter    an app decision that moved no bytes (a cache hit, a skipped
                                           widget sync), with its origin and value
        traffic-stats.json    The ledger's own write counters, as read from the running process.
        summary.json          Totals per category, per origin and per provider, plus the integrity facts
                              and the limitations of every number in this archive.
        README.txt            This file.

        What the byte counts mean
        -------------------------
        encodedBodyBytes  The response body as OkHttp read it off the connection, before gzip removal.
                          Headers, TLS records, TCP/IP overhead, retransmissions and DNS are NOT included.
                          This is NOT the figure Android's Data usage screen shows, and the two must not
                          be compared as if one were the other.
        decodedBodyBytes  What the app actually read after decompression. Never added to the number above.
        Requests here are all GET, so there are no request bodies to account for.

        What is deliberately NOT in this archive
        ----------------------------------------
        No URLs (only host and path, and the path is stored without its query string), no headers, no
        cookies, no tokens or API keys, no request or response bodies, and no account identifiers. The
        ledger's record types have no field that could hold any of them.

        Limits worth knowing before drawing conclusions
        -----------------------------------------------
        * Records cover at most the ledger's retention period (see manifest.json); anything older has
          already been deleted by the app.
        * "recordsLost" in summary.json counts sequence holes. A hole proves a record is missing, not why:
          a full queue, the size cap and a failed write all leave one.
        * traffic-stats.json describes one process run. Its numbers are zero right after a cold start,
          while the ledger files may still hold days of data.
        * Calls made by the update check and the APK download carry an origin but no operation id, so an
          operation's callCount is "linked calls", never an estimate.
        * The ledger measures response bodies read through OkHttp. A body the app never read (an error
          payload it discarded) is reported as such in bodyState, and traffic an SDK moves outside OkHttp
          would not appear at all.
    """.trimIndent()

    /** Machine-readable version of the same caveats, copied into every `summary.json`. */
    val LIMITATIONS: List<String> = listOf(
        "encodedBodyBytes is a response-body count taken from OkHttp, not interface-level data usage: " +
            "TLS, TCP/IP headers, retransmissions, handshakes and DNS are outside it.",
        "decodedBodyBytes and encodedBodyBytes are separate measurements and must never be summed.",
        "Counts, operations and counters are three categories: they are reported side by side, never added.",
        "recordsLost counts sequence holes. It proves that records are missing, not why; a full queue, a " +
            "size-cap refusal and a failed write are indistinguishable after the fact.",
        "traffic-stats.json describes the process that produced the report; a cold start reports zeros.",
        "A call whose response body was never closed produces no record, so an unclosed body is invisible " +
            "in the ledger rather than counted as zero bytes.",
        "Calls made by the update check and the APK download carry an origin but no operation id, so an " +
            "operation's callCount is linked calls only.",
        "Records older than the retention period have already been deleted by the app and cannot be " +
            "recovered from the device.",
        "The archive is limited in size; when it is, the oldest days are dropped and named in this file."
    )
}
