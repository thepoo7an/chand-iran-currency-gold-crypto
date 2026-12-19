package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.ConditionalGetStore
import ir.thepoo7an.chand.network.FileConditionalGetPersistence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class DiskConditionalGetStoreTest {

    @Test
    fun `fresh ConditionalGetStore reuses persisted validator and original receivedAtMillis`() {
        val tempDir = Files.createTempDirectory("etag_test_").toFile()
        try {
            var now = 1_000_000L
            val url = "https://api.wallex.ir/v1/markets"
            val persistence = FileConditionalGetPersistence(tempDir)
            val firstStore = ConditionalGetStore(clock = { now }, persistence = persistence)

            firstStore.remember(
                url = url,
                etag = "\"abc-123\"",
                body = "{\"ok\":true}",
                receivedAtMillis = 995_000L
            )

            // Simulate a fresh background worker process with empty in-memory map.
            now += 60_000L
            val freshStore = ConditionalGetStore(
                clock = { now },
                persistence = FileConditionalGetPersistence(tempDir)
            )
            assertEquals("\"abc-123\"", freshStore.validatorFor(url))
            val remembered = freshStore.remembered(url)
            assertNotNull(remembered)
            assertEquals("{\"ok\":true}", remembered?.body)
            assertEquals(995_000L, remembered?.receivedAtMillis)

            // Past MAX_AGE_MILLIS the entry is evicted from both memory and disk.
            now += ConditionalGetStore.MAX_AGE_MILLIS + 1_000L
            assertNull(freshStore.validatorFor(url))
            assertNull(freshStore.remembered(url))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `forget and clear remove persisted entries`() {
        val tempDir = Files.createTempDirectory("etag_clear_").toFile()
        try {
            val store = ConditionalGetStore(
                clock = { 10_000L },
                persistence = FileConditionalGetPersistence(tempDir)
            )
            store.remember("https://example.com/a", "\"e1\"", "body-a", 9_000L)
            store.remember("https://example.com/b", "\"e2\"", "body-b", 9_000L)

            store.forget("https://example.com/a")
            assertNull(store.validatorFor("https://example.com/a"))
            assertEquals("\"e2\"", store.validatorFor("https://example.com/b"))

            store.clear()
            val reloaded = ConditionalGetStore(
                clock = { 10_000L },
                persistence = FileConditionalGetPersistence(tempDir)
            )
            assertNull(reloaded.validatorFor("https://example.com/b"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
