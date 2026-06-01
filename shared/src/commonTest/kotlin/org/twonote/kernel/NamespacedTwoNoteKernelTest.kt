package org.twonote.kernel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import org.twonote.api.*
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.logging.ConsoleLogger
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class NamespacedTwoNoteKernelTest {

    private lateinit var rootKernel: CoreTwoNoteKernel

    // The "Subject Under Test"
    private val myMeta = PluginMeta(
        name = "MyPlugin",
        description = "SUT",
        namespace = "org.my",
        version = "1.0.0",
        publishedEvents = listOf("external.event.*", "global.**"),
        subscribedEvents = listOf("provider.status", "alerts.*"),
        capabilities = listOf("provider.service.*", "system.privileged.action")
    )

    @BeforeTest
    fun setup() {
        rootKernel = CoreTwoNoteKernel(
            CoroutineScope(UnconfinedTestDispatcher()),
            logger = ConsoleLogger()
        )
    }

    // --- 1. Registration & Namespacing ---

    @Test
    fun `capability registration handles prefixing and idempotency`() = runTest {
        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)

        // Standard name
        kernel.registerCapability<String, String>("ping", CapabilityVisibility.PUBLIC) { "pong" }
        // Already prefixed name (should not double-prefix)
        kernel.registerCapability<String, String>("org.my.pong", CapabilityVisibility.PUBLIC) { "ping" }

        assertNotNull(rootKernel.getRegistration("org.my.ping"))
        assertNotNull(rootKernel.getRegistration("org.my.pong"))
        assertNull(rootKernel.getRegistration("org.my.org.my.pong"), "Should not double-prefix")
    }

    // --- 2. RPC Security (sendRequest) ---

    @Test
    fun `calling self is always allowed regardless of visibility`() = runTest {
        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)
        kernel.registerCapability<Unit, String>("internal", CapabilityVisibility.PRIVATE) { "secret" }

        val result = kernel.sendRequest<String>("org.my", "internal", Unit)
        assertEquals("secret", result.getOrThrow())
    }

    @Test
    fun `calling PROTECTED capability requires explicit metadata entry`() = runTest {
        // Setup Provider Plugin
        val providerNs = "provider"
        rootKernel.registerInternal<Unit, String>("provider.service.check", CapabilityVisibility.PROTECTED, providerNs, Unit::class, String::class) { "ok" }
        rootKernel.registerInternal<Unit, String>("provider.hidden", CapabilityVisibility.PROTECTED, providerNs, Unit::class, String::class) { "hidden" }

        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)

        // Case A: Action is in 'capabilities' metadata (provider.service.*)
        val successResult = kernel.sendRequest<String>("provider", "service.check", Unit)
        assertTrue(successResult.isSuccess)

        // Case B: Action is NOT in 'capabilities' metadata
        val failResult = kernel.sendRequest<String>("provider", "hidden", Unit)
        assertTrue(failResult.isFailure)
        assertTrue(failResult.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `calling PRIVATE capability of another plugin is strictly forbidden`() = runTest {
        rootKernel.registerInternal<String, String>("provider.secret", CapabilityVisibility.PRIVATE, "provider", Unit::class, String::class) { "sssh" }

        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)

        // Even if we had "provider.**" in metadata (we don't, but for the sake of the test), PRIVATE is PRIVATE.
        val result = kernel.sendRequest<String>("provider", "secret", Unit)
        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    // --- 3. Event Security (Publish/Subscribe) ---

    @Test
    fun `event publishing respects implicit ownership and metadata wildcards`() {
        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)

        // Implicit: Own namespace
        kernel.publishEvent("org.my.anything", Unit)

        // Explicit: Wildcard match (external.event.*)
        kernel.publishEvent("external.event.data", Unit)

        // Recursive Wildcard match (global.**)
        kernel.publishEvent("global.level1.level2.update", Unit)

        // Violation: No match
        assertFailsWith<SecurityException> {
            kernel.publishEvent("external.event.data.too_deep", Unit)
        }
        assertFailsWith<SecurityException> {
            kernel.publishEvent("other.plugin.event", Unit)
        }
    }

    @Test
    fun `event subscription validation`() {
        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)

        // Allowed: In metadata (provider.status)
        kernel.subscribe<Unit>("provider.status") { }

        // Allowed: Wildcard (alerts.*)
        kernel.subscribe<Unit>("alerts.critical") { }

        // Violation
        assertFailsWith<SecurityException> {
            kernel.subscribe<Unit>("provider.detailed.status") { }
        }
    }

    // --- 4. Resource Management & Teardown ---

    @Test
    fun `teardown ensures total isolation after plugin removal`() = runTest {
        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)
        var eventsReceived = 0

        kernel.subscribe<String>("org.my.heartbeat") { eventsReceived++ }

        // Verify it works before teardown
        rootKernel.publishEvent("org.my.heartbeat", "pulse")
        advanceUntilIdle()
        assertEquals(1, eventsReceived)

        // Execute Teardown
        kernel.teardown()

        // Verify it stops after teardown
        rootKernel.publishEvent("org.my.heartbeat", "pulse")
        advanceUntilIdle()
        assertEquals(1, eventsReceived, "Should not receive events after teardown")
    }

    @Test
    fun `requests fail with proper Result when target is missing`() = runTest {
        val kernel = NamespacedTwoNoteKernel(rootKernel, myMeta)

        // We have permission in metadata for 'system.privileged.action', but it's not registered
        val result = kernel.sendRequest<String>("system", "privileged.action", Unit)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertTrue(result.exceptionOrNull()?.message?.contains("not found") == true)
    }
}