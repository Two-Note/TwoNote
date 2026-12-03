package org.twonote.api

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TwoNoteKernelExtensionsTest {

    // A Spy Kernel to see what the extension functions are doing
    class SpyKernel : TwoNoteKernel {
        var lastRegisteredName: String? = null
        var lastInputType: KClass<*>? = null
        var lastOutputType: KClass<*>? = null

        var lastRequestTarget: String? = null
        var lastRequestAction: String? = null
        var lastRequestResultType: KClass<*>? = null

        override suspend fun registerCapabilityInternal(
            name: String,
            visibility: CapabilityVisibility,
            inputType: KClass<*>,
            outputType: KClass<*>,
            handler: suspend RequestContext.(Any?) -> Any?
        ) {
            lastRegisteredName = name
            lastInputType = inputType
            lastOutputType = outputType
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <R : Any> sendRequestInternal(
            targetNamespace: String,
            action: String,
            payload: Any,
            resultType: KClass<R>
        ): Result<R> {
            lastRequestTarget = targetNamespace
            lastRequestAction = action
            lastRequestResultType = resultType

            // Return a fake success for the Spy
            return Result.success("Mock Result" as R)
        }

        override val localeFlow: StateFlow<String> = MutableStateFlow("en")
        override fun <T : Any> publishEvent(topic: String, payload: T) {}
        override fun <T : Any> subscribe(topic: String, handler: (T) -> Unit) = Subscription {}
    }

    @Test
    fun `registerCapability extension should pass correct KClass types`() = runTest {
        val spy = SpyKernel()

        // Using the reified extension function
        spy.registerCapability<Int, String>("compute", CapabilityVisibility.PUBLIC) { input ->
            input.toString()
        }

        assertEquals("compute", spy.lastRegisteredName)
        assertEquals(Int::class, spy.lastInputType, "Should correctly capture reified input type")
        assertEquals(String::class, spy.lastOutputType, "Should correctly capture reified output type")
    }

    @Test
    fun `sendRequest extension should pass correct KClass and wrap result`() = runTest {
        val spy = SpyKernel()

        // Using the reified extension function
        val result = spy.sendRequest<String>(
            targetNamespace = "other.plugin",
            action = "get_data",
            payload = 123
        )

        assertTrue(result.isSuccess)
        assertEquals("other.plugin", spy.lastRequestTarget)
        assertEquals("get_data", spy.lastRequestAction)
        assertEquals(String::class, spy.lastRequestResultType, "Should correctly capture reified result type")
        assertEquals("Mock Result", result.getOrNull())
    }
}