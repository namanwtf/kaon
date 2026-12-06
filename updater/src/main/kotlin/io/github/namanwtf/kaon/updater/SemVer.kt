package io.github.namanwtf.kaon.updater

/**
 * A semantic version (semver.org): MAJOR.MINOR.PATCH, an optional pre-release (`-rc.1`) and optional build metadata
 * (`+abc`, ignored when comparing). A leading `v` (as in a git tag) is accepted by [parse].
 */
class SemVer private constructor(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String>,
) : Comparable<SemVer> {

    val isPreRelease: Boolean get() = preRelease.isNotEmpty()

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        // a version with a pre-release part is lower than the same version without one
        if (preRelease.isEmpty() || other.preRelease.isEmpty()) {
            return other.preRelease.size.coerceAtMost(1).compareTo(preRelease.size.coerceAtMost(1))
        }
        for (i in 0 until minOf(preRelease.size, other.preRelease.size)) {
            val c = compareIdentifier(preRelease[i], other.preRelease[i])
            if (c != 0) return c
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }

    override fun equals(other: Any?): Boolean = other is SemVer && compareTo(other) == 0
    override fun hashCode(): Int = listOf(major, minor, patch, preRelease).hashCode()

    /** The canonical text without build metadata: `1.2.3` or `1.2.3-rc.1`. */
    override fun toString(): String =
        "$major.$minor.$patch" + if (preRelease.isEmpty()) "" else "-" + preRelease.joinToString(".")

    companion object {
        /** Parses [text] strictly; null if it is not a semantic version. */
        fun parse(text: String): SemVer? {
            var s = text.trim()
            if (s.startsWith("v")) s = s.substring(1)
            if (s.isEmpty() || s.length > 64) return null
            val plus = s.indexOf('+')
            if (plus >= 0) {
                val build = s.substring(plus + 1)
                if (build.isEmpty() || !build.split('.').all { it.isNotEmpty() && it.all(::isIdentifierChar) }) return null
                s = s.substring(0, plus)
            }
            val dash = s.indexOf('-')
            val core = if (dash >= 0) s.substring(0, dash) else s
            val pre = if (dash >= 0) s.substring(dash + 1).split('.') else emptyList()
            if (dash >= 0 && s.substring(dash + 1).isEmpty()) return null
            val parts = core.split('.')
            if (parts.size != 3) return null
            val nums = parts.map { numeric(it) ?: return null }
            for (id in pre) {
                if (id.isEmpty() || !id.all(::isIdentifierChar)) return null
                // numeric identifiers have no leading zeros
                if (id.all { it in '0'..'9' } && numeric(id) == null) return null
            }
            return SemVer(nums[0], nums[1], nums[2], pre)
        }

        private fun isIdentifierChar(c: Char) = c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c == '-'

        /** A non-negative number of at most nine digits without a leading zero, or null. */
        private fun numeric(s: String): Int? {
            if (s.isEmpty() || s.length > 9 || !s.all { it in '0'..'9' }) return null
            if (s.length > 1 && s[0] == '0') return null
            return s.toInt()
        }

        private fun compareIdentifier(a: String, b: String): Int {
            val an = a.all { it in '0'..'9' }
            val bn = b.all { it in '0'..'9' }
            return when {
                an && bn -> a.toLong().compareTo(b.toLong())
                an -> -1 // numeric identifiers sort below alphanumeric ones
                bn -> 1
                else -> a.compareTo(b)
            }
        }
    }
}
