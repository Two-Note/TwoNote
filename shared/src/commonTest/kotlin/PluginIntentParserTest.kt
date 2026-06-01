package org.twonote.api.intents

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tests that verify PluginIntent parser handles both URL formats:
 * - Full URLs with authority: http://127.0.0.1:43123/org.twonote.sync/callback?code=...&state=...
 * - Path-only (e.g. from Web fragments): /org.twonote.sync/callback&state=...
 */
class PluginIntentParserTest {
    @Test
    fun testParseFullUrlWithLocalhost() {
        val uri = "http://127.0.0.1:43123/org.twonote.sync/callback?code=qpFEXIejlNnR&state=0OFPQiW314xvxDVJGpUv"
        val intent = parsePluginIntent(uri)

        assertEquals("org.twonote.sync", intent.targetPlugin)
        assertEquals("/callback", intent.relativePath)
        assertEquals(mapOf("code" to "qpFEXIejlNnR", "state" to "0OFPQiW314xvxDVJGpUv"), intent.queryParameters)
    }

    @Test
    fun testParsePathOnlyWithAmpersandQuery() {
        val uri = "/org.twonote.sync/callback&state=0OFPQiW314xvxDVJGpUv"
        val intent = parsePluginIntent(uri)

        assertEquals("org.twonote.sync", intent.targetPlugin)
        assertEquals("/callback", intent.relativePath)
        assertEquals(mapOf("state" to "0OFPQiW314xvxDVJGpUv"), intent.queryParameters)
    }

    @Test
    fun testParsePathOnlyWithMultipleParams() {
        val uri = "/org.twonote.sync/callback&state=abc&code=def"
        val intent = parsePluginIntent(uri)

        assertEquals("org.twonote.sync", intent.targetPlugin)
        assertEquals("/callback", intent.relativePath)
        assertEquals(mapOf("state" to "abc", "code" to "def"), intent.queryParameters)
    }
}

