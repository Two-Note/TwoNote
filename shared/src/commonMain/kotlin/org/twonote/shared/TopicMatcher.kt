package org.twonote.shared

object TopicMatcher {
    fun compilePattern(pattern: String): Regex {
        val regexString = pattern
            .replace(".", "\\.")
            .replace("**", ".*")
            .replace("*", "[^.]+")

        return Regex("^$regexString$")
    }

    /**
     * Checks if a requested action/topic is allowed by a list of metadata patterns.
     */
    fun isAllowed(requested: String, allowedPatterns: List<String>): Boolean {
        if (allowedPatterns.contains(requested)) return true

        return allowedPatterns.any { pattern ->
            compilePattern(pattern).matches(requested)
        }
    }
}