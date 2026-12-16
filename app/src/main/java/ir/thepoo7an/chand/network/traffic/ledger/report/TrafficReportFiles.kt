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

    /**
     * Version of the archive layout; bump it when an entry or a field changes meaning.
     *
     * 1 - first production layout (S3.1).
     * 2 - separates the two kinds of "not everything": a shard that could not be read (`readIncomplete`,
     *     `unreadableShards`) and days left out for size, which are now reported as *fully* excluded
     *     (`shardsFullyExcludedForSize`) or *partly* included (`shardsPartiallyIncludedForSize`) instead of
     *     the single previous `shardsDroppedForSize`. `recordsLost` now always describes the whole readable
     *     ledger, never the exported subset. A reader of version 1 still finds every entry it knew.
     * 3 - adds `calls.csv` (the same call rows, flattened for a spreadsheet) and `failures` in
     *     `summary.json` (why calls failed, by family). Requires ledger schema 2, which is where a failed
     *     call started saying `failureReason`/`failureClass`; a version-1 line reads as `NONE`. A reader of
     *     version 2 still finds every entry it knew.
     */
    const val REPORT_VERSION = 3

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
        summary.json          Totals per category, per origin, per provider and per failure family, plus
                              the integrity facts and the limitations of every number in this archive.
        calls.csv             The same call rows as traffic-ledger.jsonl, one row per call, for a
                              spreadsheet. The JSONL remains the record of authority.
        README.txt            This file.

        What the byte counts mean
        -------------------------
        encodedBodyBytes  The response body as OkHttp read it off the connection, before gzip removal.
                          Headers, TLS records, TCP/IP overhead, retransmissions and DNS are NOT included.
                          This is NOT the figure Android's Data usage screen shows, and the two must not
                          be compared as if one were the other.
        decodedBodyBytes  What the app actually read after decompression. Never added to the number above.
        Requests here are all GET, so there are no request bodies to account for.

        Failure reasons
        ---------------
        failureReason names the family a failed call died in: UNKNOWN_HOST, CONNECT_TIMEOUT, READ_TIMEOUT,
        CALL_TIMEOUT, TLS, CONNECT_REFUSED, CONNECTION_RESET, PROTOCOL or OTHER. failureClass is the simple
        name of the exception (never its message, which can contain a host or a path). NONE means the call
        did not fail - and a 3xx is not a failure: a redirect leg is recorded as SUCCESS with its status.

        What is deliberately NOT in this archive
        ----------------------------------------
        No URLs (only host and path, and the path is stored without its query string), no headers, no
        cookies, no tokens or API keys, no request or response bodies, and no account identifiers. The
        ledger's record types have no field that could hold any of them.

        What "incomplete" means here
        ----------------------------
        Two different things, and they are named separately on purpose:

        * readIncomplete is true when a shard could not be read at all. unreadableShards lists it. Every
          number in this archive is then a LOWER BOUND - the missing records are unknown, not zero.
          A single bad line inside a readable file is not this: it is counted in malformedLinesExcluded.
        * truncated is true when this file was cut to stay small. shardsFullyExcludedForSize are days with
          no record here at all; shardsPartiallyIncludedForSize are days with some records here and some
          left out. A record left out for size was still recorded by the app: it is not a lost record.
        * recordsLost counts sequence holes over the whole readable ledger, before the size budget is
          applied, so truncation can neither create nor hide a loss.

        Limits worth knowing before drawing conclusions
        -----------------------------------------------
        * Records cover at most the ledger's retention period (see manifest.json); anything older has
          already been deleted by the app.
        * "recordsLost" in summary.json counts sequence holes. A hole proves a record is missing, not why:
          a full queue, the size cap and a failed write all leave one. It is computed over everything the
          ledger could read, so a truncated export does not change it.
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
        "The archive is limited in size; when it is, the oldest days are dropped or cut and named in this " +
            "file as fully excluded or partially included.",
        "readIncomplete means a shard could not be read at all: every number here is then a lower bound, " +
            "not a total. It is not the same as a malformed line, which is counted separately.",
        "failureReason names a family, not a cause: it separates DNS, connect, read, call, TLS and reset " +
            "failures, and says nothing about why the network did that. A record written before ledger " +
            "schema 2 carries NONE because the reason was not measured then.",
        "A 3xx is recorded as SUCCESS: a redirect leg is not an error, and a 304 is a valid answer. Only " +
            "4xx and 5xx count as HTTP_ERROR."
    )
}
