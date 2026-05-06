package org.twonote.api

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class TopicMatcherTest {

    @Test
    fun `literal matches should be exact`() {
        val pattern = "system.ui.refresh"
        val regex = TopicMatcher.compilePattern(pattern)

        assertTrue(regex.matches("system.ui.refresh"), "Should match exact string")
        assertFalse(regex.matches("system.ui"), "Should not match partial prefix")
        assertFalse(regex.matches("system.ui.refresh.extra"), "Should not match partial suffix")
    }

    @Test
    fun `single wildcard should match exactly one segment`() {
        val pattern = "plugin.*.start"
        val regex = TopicMatcher.compilePattern(pattern)

        assertTrue(regex.matches("plugin.audio.start"), "Should match one segment")
        assertTrue(regex.matches("plugin.video.start"), "Should match a different segment")
        assertFalse(regex.matches("plugin.start"), "Should fail when segment is missing")
        assertFalse(regex.matches("plugin.audio.ui.start"), "Single star should not match multiple segments")
    }

    @Test
    fun `double wildcard should match recursively`() {
        val pattern = "system.**"
        val regex = TopicMatcher.compilePattern(pattern)

        assertTrue(regex.matches("system.ui"), "Should match one level deep")
        assertTrue(regex.matches("system.ui.sidebar.color"), "Should match deeply nested levels")
        assertFalse(regex.matches("other.ui"), "Should not match different roots")
    }

    @Test
    fun `isAllowed should validate against a list of patterns`() {
        val allowedPatterns = listOf(
            "system.ui.*",
            "plugin.audio.**",
            "core.init"
        )

        // Test literal inclusion
        assertTrue(TopicMatcher.isAllowed("core.init", allowedPatterns))

        // Test single star match
        assertTrue(TopicMatcher.isAllowed("system.ui.refresh", allowedPatterns))
        assertFalse(TopicMatcher.isAllowed("system.ui.sidebar.refresh", allowedPatterns), "Should be blocked (too deep)")

        // Test double star match
        assertTrue(TopicMatcher.isAllowed("plugin.audio.driver.load", allowedPatterns))
        assertTrue(TopicMatcher.isAllowed("plugin.audio.volume", allowedPatterns))

        // Test complete mismatch
        assertFalse(TopicMatcher.isAllowed("core.shutdown", allowedPatterns))
    }
}