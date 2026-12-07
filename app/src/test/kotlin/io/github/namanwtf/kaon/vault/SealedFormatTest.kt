package io.github.namanwtf.kaon.vault

import java.security.SecureRandom
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SealedFormatTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val other = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
    private val random = SecureRandom()
    private val plain = "zorblax\t3\nnaman@example.com".toByteArray()

    @Test
    fun aSealedBlobOpensWithTheSameKeyAndLabel() {
        val sealed = SealedFormat.seal(key, plain, "userdict:en", random)
        assertContentEquals(plain, SealedFormat.open(key, sealed, "userdict:en"))
    }

    @Test
    fun theLayoutIsMagicVersionIvThenCiphertextWithItsTag() {
        val sealed = SealedFormat.seal(key, plain, "x", random)
        assertTrue(SealedFormat.isSealed(sealed))
        assertEquals("KAONSEAL", String(sealed.copyOfRange(0, 8), Charsets.US_ASCII))
        assertEquals(1, sealed[8].toInt())
        assertEquals(plain.size + SealedFormat.OVERHEAD, sealed.size)
        assertEquals(9 + 12 + 16, SealedFormat.OVERHEAD)
    }

    @Test
    fun theTextIsNotInTheBlob() {
        val sealed = SealedFormat.seal(key, plain, "x", random)
        val asText = String(sealed, Charsets.ISO_8859_1)
        assertFalse("zorblax" in asText)
        assertFalse("example.com" in asText)
    }

    @Test
    fun everySealUsesAFreshIv() {
        val a = SealedFormat.seal(key, plain, "x", random)
        val b = SealedFormat.seal(key, plain, "x", random)
        assertNotEquals(a.copyOfRange(9, 21).toList(), b.copyOfRange(9, 21).toList())
        assertNotEquals(a.toList(), b.toList())
    }

    @Test
    fun anotherKeyIsLostDataNotACrash() {
        val sealed = SealedFormat.seal(key, plain, "x", random)
        assertFailsWith<SealedDataLost> { SealedFormat.open(other, sealed, "x") }
    }

    @Test
    fun anotherLabelDoesNotOpenSoFilesCannotBeSwapped() {
        val sealed = SealedFormat.seal(key, plain, "userdict:en", random)
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, sealed, "userdict:de") }
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, sealed, "personal") }
    }

    @Test
    fun aChangedByteAnywhereIsDetected() {
        val sealed = SealedFormat.seal(key, plain, "x", random)
        for (i in sealed.indices) {
            val bad = sealed.copyOf().also { it[i] = (it[i].toInt() xor 0x01).toByte() }
            assertFailsWith<SealedDataLost>("byte $i") { SealedFormat.open(key, bad, "x") }
        }
    }

    @Test
    fun truncatedEmptyOrForeignBlobsAreLost() {
        val sealed = SealedFormat.seal(key, plain, "x", random)
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, sealed.copyOf(sealed.size - 1), "x") }
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, sealed.copyOf(20), "x") }
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, ByteArray(0), "x") }
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, "zorblax\t1\n".toByteArray(), "x") }
        assertFalse(SealedFormat.isSealed("zorblax".toByteArray()))
    }

    @Test
    fun anUnknownVersionIsLost() {
        val sealed = SealedFormat.seal(key, plain, "x", random)
        sealed[8] = 2
        assertFailsWith<SealedDataLost> { SealedFormat.open(key, sealed, "x") }
    }

    @Test
    fun anEmptyTextSealsAndOpens() {
        val sealed = SealedFormat.seal(key, ByteArray(0), "x", random)
        assertEquals(0, SealedFormat.open(key, sealed, "x").size)
    }

    @Test
    fun sealedTextRoundTripsAndReadsPlainValuesAsLegacy() {
        val sealer = FakeSealer()
        val stored = SealedText.seal(sealer, "emoji:recents", "😀 👍")
        assertTrue(stored.startsWith(SealedText.PREFIX))
        assertFalse("😀" in stored)
        val opened = SealedText.open(sealer, "emoji:recents", stored) as SealedText.Opened.Text
        assertEquals("😀 👍", opened.text)
        assertFalse(opened.legacy)
        val legacy = SealedText.open(sealer, "emoji:recents", "😀") as SealedText.Opened.Text
        assertEquals("😀", legacy.text)
        assertTrue(legacy.legacy)
    }

    @Test
    fun sealedTextThatIsDamagedOrFromAnotherKeyIsLostAndAFailingVaultIsUnavailable() {
        val sealer = FakeSealer()
        val stored = SealedText.seal(sealer, "emoji:recents", "abc")
        assertEquals(SealedText.Opened.Lost, SealedText.open(sealer, "emoji:recents", SealedText.PREFIX + "%%%not base64"))
        assertEquals(SealedText.Opened.Lost, SealedText.open(sealer, "emoji:tones", stored))
        sealer.unavailable = true
        assertEquals(SealedText.Opened.Unavailable, SealedText.open(sealer, "emoji:recents", stored))
        sealer.unavailable = false
        sealer.loseKey()
        assertEquals(SealedText.Opened.Lost, SealedText.open(sealer, "emoji:recents", stored))
    }
}
