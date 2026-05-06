package org.twonote.kernel

/**
 * Evaluates whether a version string satisfies a specific requirement.
 *
 * This class supports three primary matching strategies:
 *
 * | Prefix | Strategy | Description |
 * | :--- | :--- | :--- |
 * | `^` | **Caret** | Allows updates that do not change the left-most non-zero digit. |
 * | `~` | **Tilde** | Allows patch-level changes if a minor version is specified. |
 * | (none) | **Exact** | The actual version must match the requirement exactly. |
 *
 * @param raw The requirement string extracted from the manifest (e.g., "^1.0.0").
 */
internal class VersionRequirement(val raw: String) {

    /** The matching strategy extracted from the [raw] input. Defaults to `=` (Exact). */
    private val prefix: String = when {
        raw.startsWith("^") -> "^"
        raw.startsWith("~") -> "~"
        else -> "="
    }

    /** The numeric version requirement parsed from the string. */
    private val requiredVersion = SemVer.parse(raw)

    /**
     * Determines if the [actual] version meets the criteria of this requirement.
     *
     * Logic breakdown:
     * - **Caret (`^`)**: `actual >= required` AND `actual.major == required.major`.
     * - **Tilde (`~`)**: `actual >= required` AND `major` and `minor` match.
     * - **Exact (`=`)**: `actual == required`.
     *
     * @param actual The version currently loaded in the kernel.
     * @return `true` if compatible, `false` otherwise.
     */
    fun isSatisfiedBy(actual: SemVer): Boolean {
        return when (prefix) {
            "^" -> actual >= requiredVersion && actual.major == requiredVersion.major
            "~" -> actual >= requiredVersion &&
                    actual.major == requiredVersion.major &&
                    actual.minor == requiredVersion.minor
            "=" -> actual == requiredVersion
            else -> false
        }
    }
}
