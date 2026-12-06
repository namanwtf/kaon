package io.github.namanwtf.kaon.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ApkCheckTest {
    private val installed = ApkFacts("io.github.namanwtf.kaon", 102, setOf("aa"))
    private fun check(c: ApkFacts?) = ApkCheck.check(installed, c)

    @Test
    fun acceptsTheSamePackageNewerCodeAndTheSameSigner() {
        assertEquals(ApkCheck.Result.Ok, check(ApkFacts("io.github.namanwtf.kaon", 103, setOf("aa"))))
    }

    @Test
    fun refusesAnotherPackage() {
        assertEquals(ApkCheck.Result.WrongPackage("io.github.namanwtf.kaon.voice"), check(ApkFacts("io.github.namanwtf.kaon.voice", 103, setOf("aa"))))
    }

    @Test
    fun refusesTheSameOrAnOlderVersionCode() {
        assertEquals(ApkCheck.Result.NotNewer, check(ApkFacts("io.github.namanwtf.kaon", 102, setOf("aa"))))
        assertEquals(ApkCheck.Result.NotNewer, check(ApkFacts("io.github.namanwtf.kaon", 101, setOf("aa"))))
    }

    @Test
    fun refusesADifferentOrPartiallyDifferentSetOfSigners() {
        assertEquals(ApkCheck.Result.SignerMismatch, check(ApkFacts("io.github.namanwtf.kaon", 103, setOf("bb"))))
        // an extra signer, or only one of two: not the same identity
        assertEquals(ApkCheck.Result.SignerMismatch, check(ApkFacts("io.github.namanwtf.kaon", 103, setOf("aa", "bb"))))
        val two = ApkFacts("io.github.namanwtf.kaon", 102, setOf("aa", "bb"))
        assertEquals(ApkCheck.Result.SignerMismatch, ApkCheck.check(two, ApkFacts("io.github.namanwtf.kaon", 103, setOf("aa"))))
        assertEquals(ApkCheck.Result.Ok, ApkCheck.check(two, ApkFacts("io.github.namanwtf.kaon", 103, setOf("bb", "aa"))))
    }

    @Test
    fun anUnreadableOrUnsignedFileIsRefused() {
        assertEquals(ApkCheck.Result.Unreadable, check(null))
        assertEquals(ApkCheck.Result.Unreadable, check(ApkFacts("io.github.namanwtf.kaon", 103, emptySet())))
    }

    @Test
    fun anInstalledAppWithoutReadableSignersCannotBeMatched() {
        val blind = ApkFacts("io.github.namanwtf.kaon", 102, emptySet())
        assertEquals(ApkCheck.Result.SignerMismatch, ApkCheck.check(blind, ApkFacts("io.github.namanwtf.kaon", 103, setOf("aa"))))
    }

    @Test
    fun mapsResultsToErrors() {
        assertNull(ApkCheck.toError(ApkCheck.Result.Ok))
        assertEquals(ErrorKind.WRONG_PACKAGE, ApkCheck.toError(ApkCheck.Result.WrongPackage("x"))?.kind)
        assertEquals(ErrorKind.SIGNER_MISMATCH, ApkCheck.toError(ApkCheck.Result.SignerMismatch)?.kind)
    }

    @Test
    fun digestsACertificateLikeSha256() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ApkCheck.signerDigest("abc".toByteArray()))
    }
}

class ApkCheckTargetTest {
    private val voice = "io.github.namanwtf.kaon.voice"
    private val keyboardSigners = setOf("aa")

    @Test
    fun anAbsentAddonAcceptsAnyVersionCodeButOnlyTheKeyboardsKey() {
        assertEquals(ApkCheck.Result.Ok, ApkCheck.check(voice, null, keyboardSigners, ApkFacts(voice, 1, setOf("aa"))))
        assertEquals(ApkCheck.Result.SignerMismatch, ApkCheck.check(voice, null, keyboardSigners, ApkFacts(voice, 9, setOf("bb"))))
        assertEquals(ApkCheck.Result.SignerMismatch, ApkCheck.check(voice, null, emptySet(), ApkFacts(voice, 9, setOf("bb"))))
    }

    @Test
    fun anInstalledAddonNeedsAHigherCodeAndTheSameKeyOnBothSides() {
        val have = ApkFacts(voice, 5, setOf("aa"))
        assertEquals(ApkCheck.Result.Ok, ApkCheck.check(voice, have, keyboardSigners, ApkFacts(voice, 6, setOf("aa"))))
        assertEquals(ApkCheck.Result.NotNewer, ApkCheck.check(voice, have, keyboardSigners, ApkFacts(voice, 5, setOf("aa"))))
        // the download is signed like the keyboard, but the installed add-on is not: Android would refuse, so say it
        assertEquals(ApkCheck.Result.InstalledSignerDiffers, ApkCheck.check(voice, ApkFacts(voice, 5, setOf("old")), keyboardSigners, ApkFacts(voice, 6, setOf("aa"))))
        assertEquals(ErrorKind.ADDON_SIGNER_DIFFERS, ApkCheck.toError(ApkCheck.Result.InstalledSignerDiffers)?.kind)
    }

    @Test
    fun theKeyboardsOwnPackageIsNotTheAddon() {
        assertEquals(ApkCheck.Result.WrongPackage("io.github.namanwtf.kaon"), ApkCheck.check(voice, null, keyboardSigners, ApkFacts("io.github.namanwtf.kaon", 9, setOf("aa"))))
    }
}
