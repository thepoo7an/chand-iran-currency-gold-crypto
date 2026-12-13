package ir.thepoo7an.chand.network.traffic.ledger.report

import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerReadResult
import ir.thepoo7an.chand.network.traffic.ledger.TrafficLedgerStore
import java.io.File

/**
 * The three things the report builder needs from the ledger, as an interface.
 *
 * It exists for one reason: the builder must *handle* a read that fails, and the real store is written so
 * that it never throws (it reports per-shard trouble inside [TrafficLedgerReadResult] instead). A seam lets
 * a test prove the failure branch really produces a reported failure and no half-written file, without
 * making production code able to fail in a way it cannot.
 *
 * The production implementation is a one-line adapter and adds no behaviour of its own: locking, ordering
 * and de-duplication stay exactly where S2 put them.
 */
interface TrafficLedgerSource {

    suspend fun read(): TrafficLedgerReadResult

    /** Best-effort listing for the status screen's counts; never used as proof of anything. */
    fun shards(): List<File>

    /**
     * Deletes every shard and confirms that none is left, under the writer's own lock.
     *
     * `true` means "verified gone", never "delete was requested": an implementation that cannot inspect the
     * directory must answer `false`. The builder treats anything other than `true` as a failed action.
     */
    suspend fun deleteAllVerified(): Boolean

    /** The real ledger. Every call is the S2 method, unchanged. */
    class Store(private val store: TrafficLedgerStore) : TrafficLedgerSource {
        override suspend fun read(): TrafficLedgerReadResult = store.read()

        override fun shards(): List<File> = store.shards()

        override suspend fun deleteAllVerified(): Boolean = store.deleteAllVerified()

        /** The store this source wraps, for tests that want to write through the same instance. */
        fun ledgerStore(): TrafficLedgerStore = store
    }
}
