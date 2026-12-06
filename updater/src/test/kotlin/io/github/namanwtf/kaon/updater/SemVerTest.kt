package io.github.namanwtf.kaon.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SemVerTest {
    private fun v(s: String) = assertNotNull(SemVer.parse(s), s)

    @Test
    fun parsesPlainAndTaggedVersions() {
        assertEquals("0.1.3", v("0.1.3").toString())
        assertEquals("0.1.3", v("v0.1.3").toString())
        assertEquals("1.2.3-rc.1", v("1.2.3-rc.1").toString())
        assertEquals("1.2.3", v("1.2.3+build.5").toString())
        assertTrue(v("1.0.0-dev").isPreRelease)
        assertTrue(!v("1.0.0").isPreRelease)
    }

    @Test
    fun rejectsWhatIsNotAVersion() {
        for (s in listOf("", "v", "1", "1.2", "1.2.3.4", "01.2.3", "1.02.3", "1.2.x", "a.b.c", "1.2.3-", "1.2.3-a..b", "1.2.3-01", "1.2.3+", "-1.2.3", "1.2.3-é", "1234567890.0.0", "latest", "1.2.3 beta")) {
            assertNull(SemVer.parse(s), "'$s' is not a version")
        }
    }

    @Test
    fun ordersByNumbersNotText() {
        assertTrue(v("0.1.10") > v("0.1.9"))
        assertTrue(v("0.2.0") > v("0.1.99"))
        assertTrue(v("1.0.0") > v("0.99.99"))
        assertTrue(v("0.1.3") > v("0.1.2"))
        assertEquals(0, v("0.1.2").compareTo(v("v0.1.2")))
    }

    @Test
    fun followsTheSemverPrecedenceExample() {
        val ordered = listOf("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0")
            .map(::v)
        for (i in 0 until ordered.size - 1) assertTrue(ordered[i] < ordered[i + 1], "${ordered[i]} < ${ordered[i + 1]}")
    }

    @Test
    fun buildMetadataDoesNotMatterAndEqualityIsByPrecedence() {
        assertEquals(v("1.2.3+a"), v("1.2.3+b"))
        assertEquals(v("1.2.3").hashCode(), v("v1.2.3+zzz").hashCode())
    }
}
