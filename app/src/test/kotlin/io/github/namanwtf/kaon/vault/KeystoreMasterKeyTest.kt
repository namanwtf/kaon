package io.github.namanwtf.kaon.vault

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What each Keystore answer means. Only a key that is certainly absent (no key returned and no entry listed) counts as lost;
 * every exception, `UnrecoverableKeyException` included, is a passing failure that must never cost the learned data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeystoreMasterKeyTest {
    private val access = FakeKeystoreAccess()
    private val master = KeystoreMasterKey(strongBox = false, access = access)
    private val dataKey = ByteArray(32) { (it * 7).toByte() }

    @Test
    fun theWrappedKeyIsVersionThenTwelveByteIvThenCiphertextAndTag() {
        val blob = master.wrap(dataKey)
        assertEquals(1 + 12 + 32 + 16, blob.size)
        assertEquals(1.toByte(), blob[0])
        assertFalse(SealedFormat.isSealed(blob), "not the file format: the master key has its own")
        assertFalse(blob.toList().windowed(8).any { it == dataKey.take(8) }, "the data key is not in it in the clear")
        assertContentEquals(dataKey, master.unwrap(blob))
        assertEquals(0, access.generated, "the key that was there is used")
    }

    @Test
    fun unrecoverableKeyIsAPassingFailureNotALoss() {
        val blob = master.wrap(dataKey)
        access.failKey = UnrecoverableKeyException("keystore busy")
        assertFailsWith<VaultUnavailable> { master.unwrap(blob) }
        assertFailsWith<VaultUnavailable> { master.wrap(dataKey) }
        assertEquals(0, access.generated, "never replaced")
        assertEquals(0, access.deleted)
        access.failKey = null
        assertContentEquals(dataKey, master.unwrap(blob))
    }

    @Test
    fun anyOtherKeystoreExceptionIsAPassingFailure() {
        val blob = master.wrap(dataKey)
        for (e in listOf(KeyStoreException("x"), ProviderException("dead binder"), IllegalStateException("x"))) {
            access.failKey = e
            assertFailsWith<VaultUnavailable>(e.toString()) { master.unwrap(blob) }
        }
        assertEquals(0, access.generated)
    }

    @Test
    fun aKeyThatIsListedButNotReturnedIsAPassingFailure() {
        val blob = master.wrap(dataKey)
        access.hideKey = true
        assertFailsWith<VaultUnavailable> { master.unwrap(blob) }
        assertFailsWith<VaultUnavailable> { master.wrap(dataKey) }
        assertTrue(master.exists())
        assertEquals(0, access.generated)
    }

    @Test
    fun onlyAKeyThatIsCertainlyAbsentIsLost() {
        val blob = master.wrap(dataKey)
        access.stored = null
        assertFailsWith<SealedDataLost> { master.unwrap(blob) }
        assertFalse(master.exists())
        master.wrap(dataKey)
        assertEquals(1, access.generated, "made again only now")
        assertEquals("tee", master.madeIn)
    }

    @Test
    fun whenTheKeystoreCannotSayWhetherTheKeyExistsItIsAPassingFailure() {
        access.failContains = KeyStoreException("x")
        assertFailsWith<VaultUnavailable> { master.exists() }
        access.stored = null
        assertFailsWith<VaultUnavailable> { master.unwrap(byteArrayOf(1) + ByteArray(60)) }
        assertFailsWith<VaultUnavailable> { master.wrap(dataKey) }
        assertEquals(0, access.generated, "not made while the Keystore cannot say")
    }

    @Test
    fun aDataKeyWrappedByAnotherMasterKeyDoesNotOpen() {
        val blob = KeystoreMasterKey(strongBox = false, access = FakeKeystoreAccess(seed = 9)).wrap(dataKey)
        assertFailsWith<SealedDataLost> { master.unwrap(blob) }
        assertFailsWith<SealedDataLost> { master.unwrap(byteArrayOf(2) + blob.copyOfRange(1, blob.size)) }
        assertFailsWith<SealedDataLost> { master.unwrap(ByteArray(5)) }
        assertEquals(1, access.keyCalls, "a damaged blob is refused before the Keystore is asked")
    }
}
