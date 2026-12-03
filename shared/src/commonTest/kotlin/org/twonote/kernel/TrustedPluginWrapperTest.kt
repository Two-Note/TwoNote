package org.twonote.kernel

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.twonote.api.CapabilityVisibility
import org.twonote.api.RequestContext
import org.twonote.api.Subscription
import org.twonote.api.TwoNoteKernel
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class TrustedPluginWrapperTest {

    // A simple fake plugin to test transitions
    class MockPlugin(
        override val metadata: PluginMeta = PluginMeta("test", "test", "org.test", "1.0"),
        private val shouldFail: Boolean = false
    ) : Plugin {
        var loadCalled = false
        override suspend fun load(kernel: TwoNoteKernel) {
            loadCalled = true
            if (shouldFail) throw IllegalStateException("Boom!")
        }
    }

    // We don't need a real kernel yet, just a mock
    class MockKernel : TwoNoteKernel {
        override suspend fun registerCapabilityInternal(
            name: String,
            visibility: CapabilityVisibility,
            inputType: KClass<*>,
            outputType: KClass<*>,
            handler: suspend RequestContext.(Any?) -> Any?
        ) {}
        override suspend fun <R : Any> sendRequestInternal(
            targetNamespace: String,
            action: String,
            payload: Any,
            resultType: KClass<R>
        ): Result<R> = Result.failure(Exception())
        override val localeFlow: StateFlow<String> = MutableStateFlow("en")
        override fun <T : Any> publishEvent(topic: String, payload: T) {}
        override fun <T : Any> subscribe(topic: String, handler: (T) -> Unit) = Subscription {}
    }

    @Test
    fun `successful load should transition state to ACTIVE`() = runTest {
        val plugin = MockPlugin()
        val wrapper = TrustedPluginWrapper(plugin, plugin.metadata)
        val kernel = MockKernel()

        assertEquals(PluginState.REGISTERED, wrapper.state)

        wrapper.load(kernel)

        assertEquals(PluginState.ACTIVE, wrapper.state)
        assertTrue(plugin.loadCalled)
    }

    @Test
    fun `failed load should transition state to FAILED and rethrow`() = runTest {
        val plugin = MockPlugin(shouldFail = true)
        val wrapper = TrustedPluginWrapper(plugin, plugin.metadata)
        val kernel = MockKernel()

        assertFails {
            wrapper.load(kernel)
        }

        assertEquals(PluginState.FAILED, wrapper.state)
    }

    @Test
    fun `suspend and resume should update state correctly`() = runTest {
        val plugin = MockPlugin()
        val wrapper = TrustedPluginWrapper(plugin, plugin.metadata)
        val kernel = MockKernel()

        wrapper.load(kernel)

        wrapper.suspend()
        assertEquals(PluginState.SUSPENDED, wrapper.state)

        wrapper.resume()
        assertEquals(PluginState.ACTIVE, wrapper.state)
    }
}
