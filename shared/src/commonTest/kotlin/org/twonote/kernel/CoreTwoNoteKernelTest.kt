package org.twonote.kernel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import org.twonote.api.CapabilityVisibility
import org.twonote.api.RequestContext
import org.twonote.kernel.logging.ConsoleLogger
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CoreTwoNoteKernelTest {

    private lateinit var kernel: CoreTwoNoteKernel

    @BeforeTest
    fun setup() {
        kernel = CoreTwoNoteKernel(
            CoroutineScope(UnconfinedTestDispatcher()),
            logger = ConsoleLogger()
        )
    }

    // --- 1. RPC Type Safety & Erasure ---

    @Test
    fun `dispatchRequest enforces strict input type matching`() = runTest {
        // Register a capability expecting a String
        kernel.registerInternal<String, String>(
            name = "test.action",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "test",
            inputType = String::class,
            outputType = String::class
        ) { it.uppercase() }

        val context = RequestContext("caller")

        // Case A: Correct type
        val result = kernel.dispatchRequest<String>("test", "action", context, "hello", String::class)
        assertEquals("HELLO", result)

        // Case B: Incorrect type (Int instead of String)
        assertFailsWith<IllegalArgumentException> {
            kernel.dispatchRequest<String>("test", "action", context, 123, String::class)
        }
    }

    @Test
    fun `dispatchRequest enforces strict output type matching`() = runTest {
        // Register a capability that lies about its return type internally
        kernel.registerInternal<Unit, Any>(
            name = "test.liar",
            visibility = CapabilityVisibility.PUBLIC,
            ownerNamespace = "test",
            inputType = Unit::class,
            outputType = String::class // We claim we return String...
        ) { 123 } // ...but we actually return an Int

        val context = RequestContext("caller")

        // The dispatcher should catch the mismatch after the handler executes
        assertFailsWith<IllegalArgumentException> {
            kernel.dispatchRequest<Int>("test", "liar", context, Unit, String::class)
        }
    }

    // --- 2. Event Bus Resilience ---

    @Test
    fun `event bus provides fault isolation between subscribers`() = runTest {
        var subscriberACalled = false
        var subscriberBCalled = false

        // Subscriber A is "broken" and throws an exception
        kernel.subscribe<String>("topic.*") {
            subscriberACalled = true
            throw RuntimeException("I am a bad plugin")
        }

        // Subscriber B is "well-behaved"
        kernel.subscribe<String>("topic.*") {
            subscriberBCalled = true
        }

        kernel.publishEvent("topic.test", "data")
        advanceUntilIdle()

        assertTrue(subscriberACalled, "Subscriber A should have been attempted")
        assertTrue(subscriberBCalled, "Subscriber B should still receive events despite A's failure")
    }

    @Test
    fun `subscription cancellation stops event flow`() = runTest {
        var count = 0
        val sub = kernel.subscribe<String>("ping") { count++ }

        kernel.publishEvent("ping", "1")
        advanceUntilIdle()
        assertEquals(1, count)

        sub.cancel()

        kernel.publishEvent("ping", "2")
        advanceUntilIdle()
        assertEquals(1, count, "Subscriber should not be called after cancellation")
    }

    // --- 3. Lifecycle ---

    @Test
    fun `shutdown cancels the kernel coroutine scope`() = runTest {
        val kernel = CoreTwoNoteKernel(logger = ConsoleLogger())
        assertTrue(kernel.kernelScope.isActive)

        kernel.shutdown()

        assertFalse(kernel.kernelScope.isActive, "Kernel scope should be inactive after shutdown")
    }

    @Test
    fun `setLocale updates localeFlow and publishes locale_changed event`() = runTest {
        var observedEvent: String? = null
        val sub = kernel.subscribe<String>("org.twonote.system.locale_changed") { tag ->
            observedEvent = tag
        }

        kernel.setLocale("de")
        advanceUntilIdle()

        assertEquals("de", kernel.localeFlow.value)
        assertEquals("de", observedEvent)
        sub.cancel()
    }
}
