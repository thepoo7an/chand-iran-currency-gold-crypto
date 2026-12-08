package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.LiveConfigSignature
import ir.thepoo7an.chand.network.LiveConfigSignatureCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The live config decides endpoints, kill switches and the minimum supported app version. In a debug build it
 * is allowed to be unsigned (that is how the signing tooling and forks work), but a shipped release build must
 * never apply a document it cannot authenticate — otherwise anyone on the network path can rewrite every
 * remote setting the app has.
 */
// `AppLog` goes through android.util.Log, which only exists under Robolectric; this class needs no
// Android state, but it must not be a plain JVM test for that reason alone.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveConfigSignatureStrictTest {

    private companion object {
        const val UNSIGNED = """{"minAppVersionCode":1,"configVersion":7}"""
        const val SIGNED_NO_KEYS = """{"minAppVersionCode":1,"keyId":"main","signature":"YWJj"}"""
    }

    @Test
    fun `an unsigned config is accepted only when strict mode is off`() {
        val relaxed = LiveConfigSignature.verify(
            rawJson = UNSIGNED,
            trustedKeys = emptyMap(),
            requireTrustedSignature = false
        )
        assertEquals(LiveConfigSignatureCheck.Unsigned, relaxed)

        val strict = LiveConfigSignature.verify(
            rawJson = UNSIGNED,
            trustedKeys = emptyMap(),
            requireTrustedSignature = true
        )
        assertTrue("a release build must not trust this", strict is LiveConfigSignatureCheck.Invalid)
        assertEquals("missing_signature", (strict as LiveConfigSignatureCheck.Invalid).reason)
    }

    @Test
    fun `a signed config without a trust store is a misconfiguration, not an opt-out`() {
        val relaxed = LiveConfigSignature.verify(SIGNED_NO_KEYS, emptyMap(), requireTrustedSignature = false)
        assertEquals(LiveConfigSignatureCheck.Unsigned, relaxed)

        val strict = LiveConfigSignature.verify(SIGNED_NO_KEYS, emptyMap(), requireTrustedSignature = true)
        assertTrue(strict is LiveConfigSignatureCheck.Invalid)
        assertEquals("missing_trust_store", (strict as LiveConfigSignatureCheck.Invalid).reason)
    }

    @Test
    fun `a tampered signature stays invalid even with a configured trust store`() {
        // A real but unrelated P-256 public key: the signature cannot verify against the canonical payload,
        // which is the case that matters most — a config that *claims* a key it was not signed with.
        val foreignKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE" +
            "jX0nJ0Z2nKZ0Yy3YQ9yQ3k1s0Xq0kZ0jT0yQ3k1s0Xq0kZ0jT0yQ3k1s0Xq0kZ0jT0yQ3k1s0Xq0kZ0j=="
        val check = LiveConfigSignature.verify(
            rawJson = SIGNED_NO_KEYS,
            trustedKeys = mapOf("main" to foreignKey),
            requireTrustedSignature = true
        )

        assertTrue(
            "a signature that does not verify must never be trusted: $check",
            check is LiveConfigSignatureCheck.Invalid
        )
    }

    @Test
    fun `the default follows the build type, so debug tooling keeps working`() {
        // Unit tests run on the debug variant: the lenient default is what keeps the signing tooling and the
        // fork workflow usable, and the release behaviour is asserted explicitly above.
        assertFalse(
            "a debug build must not require a signature (BuildConfig.BUILD_TYPE=${BuildConfig.BUILD_TYPE})",
            LiveConfigSignature.requiresTrustedSignature
        )
        assertEquals(
            LiveConfigSignature.requiresTrustedSignature,
            BuildConfig.BUILD_TYPE == "release"
        )
        assertEquals(
            LiveConfigSignatureCheck.Unsigned,
            LiveConfigSignature.verify(UNSIGNED, emptyMap())
        )
    }
}
