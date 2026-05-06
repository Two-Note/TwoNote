package org.twonote.api

/**
 * Utility for matching hierarchical topic strings against pattern expressions.
 *
 * TwoNote uses a dot-separated hierarchy for topics and capabilities (e.g., `org.twonote.system.ui.refresh`).
 * This matcher allows for flexible subscriptions and permission declarations using wildcards:
 *
 * | Pattern | Behavior | Example Match |
 * | :--- | :--- | :--- |
 * | `*` | Matches exactly one segment between dots. | `org.twonote.system.*` matches `org.twonote.system.ui` |
 * | `**` | Matches any number of segments (recursive). | `org.twonote.system.**` matches `org.twonote.system.ui.sidebar.color` |
 * | `.` | Acts as a literal segment separator. | `a.b` matches only `a.b` |
 */
object TopicMatcher {

    /**
     * Converts a simplified topic pattern into a [Regex].
     *
     * The conversion follows these rules:
     * 1. Literal dots (`.`) are escaped.
     * 2. Double asterisks (`**`) are converted to match any character sequence.
     * 3. Single asterisks (`*`) are converted to match any sequence of characters *excluding* dots.
     *
     * @param pattern The wildcard pattern to compile (e.g., `"org.twonote.audio.*"`).
     * @return A [Regex] that enforces a full-string match of the pattern.
     */
    fun compilePattern(pattern: String): Regex {
        val regexString = pattern
            .replace(".", "\\.")
            .replace("**", "___RECURSIVE___")
            .replace("*", "[^.]+")
            .replace("___RECURSIVE___", ".*")

        return Regex("^$regexString$")
    }

    /**
     * Determines if a specific topic or action name satisfies any of the provided patterns.
     *
     * This is used by the [TwoNoteKernel] to validate if a plugin is authorized to
     * publish to a topic or invoke a capability based on its [org.twonote.api.plugin.PluginMeta].
     *
     * @param requested The literal topic or capability name being accessed.
     * @param allowedPatterns A list of patterns (potentially containing wildcards)
     * that are considered authorized.
     * @return `true` if [requested] matches at least one pattern in [allowedPatterns].
     */
    fun isAllowed(requested: String, allowedPatterns: List<String>): Boolean {
        if (allowedPatterns.contains(requested)) return true

        return allowedPatterns.any { pattern ->
            compilePattern(pattern).matches(requested)
        }
    }
}