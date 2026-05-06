package org.twonote.kernel

/**
 * A structured representation of a Semantic Version (SemVer).
 *
 * Follows the standard `MAJOR.MINOR.PATCH` format. This class provides
 * type-safe comparison logic to determine the relative order of versions.
 *
 * @property major Incremented for incompatible API changes.
 * @property minor Incremented for functionality in a backward compatible manner.
 * @property patch Incremented for backward compatible bug fixes.
 */
internal data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    companion object {
        /**
         * Parses a version string into a [SemVer] object.
         *
         * This parser is "fuzzy"—it strips non-numeric characters (except dots)
         * to handle common prefixes like 'v' (e.g., "v1.2.3"). Missing segments
         * default to `0`.
         *
         * @param version The raw version string (e.g., "1.2.3" or "v2.0").
         * @return A validated [SemVer] instance.
         */
        fun parse(version: String): SemVer {
            val digits = version.filter { it.isDigit() || it == '.' }
            val parts = digits.split('.').map { it.toIntOrNull() ?: 0 }
            return SemVer(
                parts.getOrElse(0) { 0 },
                parts.getOrElse(1) { 0 },
                parts.getOrElse(2) { 0 }
            )
        }
    }

    /**
     * Compares this version with another based on priority:
     * 1. Major version
     * 2. Minor version
     * 3. Patch version
     */
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }
}
