package io.github.namanwtf.kaon.vault

import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyInfo
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalKind
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/**
 * The real Android Keystore, which the JVM tests cannot reach (Robolectric has none): the master key is made in secure
 * hardware, cannot be read out, wraps and unwraps the data key, and losing it starts the learned data fresh without a crash.
 * Uses its own key alias and a temporary folder, never the keyboard's own key or files.
 */
@RunWith(AndroidJUnit4::class)
class VaultDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val alias = "kaon-device-test"
    private val dir = File(context.cacheDir, "vault-device-test").apply { deleteRecursively(); mkdirs() }

    private fun keyStore() = KeyStore.getInstance(KeystoreMasterKey.PROVIDER).apply { load(null) }

    @After
    fun tearDown() {
        runCatching { keyStore().deleteEntry(alias) }
        runCatching { keyStore().deleteEntry("$alias-sb") }
        dir.deleteRecursively()
    }

    @Test
    fun theKeystoreIsThere() {
        assertTrue(KeystoreMasterKey.available())
    }

    @Test
    fun theMasterKeyWrapsAndUnwrapsAndCannotBeReadOut() {
        val master = KeystoreMasterKey(strongBox = false, alias = alias)
        val raw = ByteArray(32) { (it * 7).toByte() }
        val blob = master.wrap(raw)
        assertArrayEquals(raw, master.unwrap(blob))
        assertArrayEquals(raw, KeystoreMasterKey(strongBox = false, alias = alias).unwrap(blob))
        assertEquals("tee", master.madeIn)
        val key = keyStore().getKey(alias, null) as SecretKey
        assertNull("the key material never leaves the Keystore", key.encoded)
        val info = SecretKeyFactory.getInstance(key.algorithm, KeystoreMasterKey.PROVIDER).getKeySpec(key, KeyInfo::class.java) as KeyInfo
        assertFalse("no lock-screen authentication: the keyboard saves while the phone locks", info.isUserAuthenticationRequired)
        @Suppress("DEPRECATION")
        Log.i("KaonVault", "secure hardware: ${info.isInsideSecureHardware}" +
            if (Build.VERSION.SDK_INT >= 31) ", security level ${info.securityLevel}" else "")
    }

    @Test
    fun strongBoxIsUsedWhereThePhoneHasIt() {
        val has = Build.VERSION.SDK_INT >= 28 && context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        val master = KeystoreMasterKey(strongBox = has, alias = "$alias-sb")
        val raw = ByteArray(32) { it.toByte() }
        assertArrayEquals(raw, master.unwrap(master.wrap(raw)))
        Log.i("KaonVault", "StrongBox feature: $has, key made in: ${master.madeIn}")
        assertTrue(master.madeIn == "strongbox" || master.madeIn == "tee")
        if (!has) assertEquals("tee", master.madeIn)
    }

    @Test
    fun learnedDataSealedWithTheRealKeyComesBackInANewProcess() {
        val keyFile = File(dir, "vault.key")
        val first = EnvelopeSealer(KeystoreMasterKey(strongBox = false, alias = alias), keyFile)
        val words = UserDictionaryStore(dir, sealer = first)
        words.dictionary("en").learnPick("zorblax", false)
        words.changed("en")
        words.saveNow()
        val file = File(dir, "userdict_en.sealed")
        assertTrue(file.isFile)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("zorblax"))
        // a new process: a new sealer unwraps the data key through the Keystore
        val second = EnvelopeSealer(KeystoreMasterKey(strongBox = false, alias = alias), keyFile)
        assertEquals(listOf("zorblax"), UserDictionaryStore(dir, sealer = second).dictionary("en").learnedWords())
        assertEquals(0, second.keysMade)
    }

    @Test
    fun aDeletedMasterKeyStartsTheDataFreshWithoutACrash() {
        val keyFile = File(dir, "vault.key")
        val sealer = EnvelopeSealer(KeystoreMasterKey(strongBox = false, alias = alias), keyFile)
        val store = PersonalDetailsStore(dir, sealer)
        store.loaded()
        repeat(2) { store.observe(PersonalKind.EMAIL, "naman@example.com") }
        store.saveNow()
        assertEquals(1, PersonalDetailsStore(dir, EnvelopeSealer(KeystoreMasterKey(false, alias), keyFile)).count())

        keyStore().deleteEntry(alias) // the Keystore was wiped (or the files were copied to another phone)
        val after = EnvelopeSealer(KeystoreMasterKey(strongBox = false, alias = alias), keyFile)
        val fresh = PersonalDetailsStore(dir, after)
        assertEquals(0, fresh.count())
        assertEquals(1, after.keysMade)
        assertTrue("the old wrapped key is kept", File(dir, "vault.key.old").isFile)
        repeat(2) { fresh.observe(PersonalKind.EMAIL, "new@example.com") }
        fresh.saveNow()
        assertEquals(listOf("new@example.com"), PersonalDetailsStore(dir, EnvelopeSealer(KeystoreMasterKey(false, alias), keyFile)).all().map { it.value })
    }

    @Test
    fun aMasterKeyThatIsThereButDoesNotOpenTheDataKeyIsHeldUntilALaterRun() {
        val keyFile = File(dir, "vault.key")
        val sealed = EnvelopeSealer(KeystoreMasterKey(strongBox = false, alias = alias), keyFile).seal("zorblax".toByteArray(), "x")
        val before = keyFile.readBytes()
        // another key under the alias the data key is asked of: it exists, and the wrapped data key does not open with it
        val other = KeystoreMasterKey(strongBox = false, alias = "$alias-sb").also { it.wrap(ByteArray(32)) }
        val one = EnvelopeSealer(other, keyFile)
        try {
            one.open(sealed, "x")
            fail("opened")
        } catch (e: VaultUnavailable) {
            // held in the run that first sees it
        }
        assertArrayEquals(before, keyFile.readBytes())
        assertEquals(0, one.keysMade)
        val two = EnvelopeSealer(other, keyFile)
        try {
            two.open(sealed, "x")
            fail("opened")
        } catch (e: SealedDataLost) {
            // a later run: the old data is taken as gone
        }
        assertEquals(1, two.keysMade)
        assertArrayEquals(before, File(dir, "vault.key.old").readBytes())
    }

    @Test
    fun aSealedFileFromAnotherKeyNeverOpens() {
        val a = EnvelopeSealer(KeystoreMasterKey(strongBox = false, alias = alias), File(dir, "a.key"))
        val b = EnvelopeSealer(MemoryMasterKey(), File(dir, "b.key"))
        val sealed = a.seal("naman@example.com".toByteArray(), "personal")
        try {
            b.open(sealed, "personal")
            fail("opened with another key")
        } catch (e: SealedDataLost) {
            // expected
        }
    }
}
