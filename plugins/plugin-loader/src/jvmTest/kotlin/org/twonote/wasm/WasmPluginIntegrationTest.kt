package org.twonote.wasm

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeNotNull
import org.twonote.api.CapabilityVisibility
import org.twonote.api.extensions.sendRequest
import org.twonote.kernel.NamespacedTwoNoteKernel
import org.twonote.kernel.CoreTwoNoteKernel
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class WasmPluginIntegrationTest {

    private lateinit var rootKernel: CoreTwoNoteKernel

    @BeforeTest
    fun setup() {
        rootKernel = CoreTwoNoteKernel(
            CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob()),
            logger = org.twonote.kernel.logging.ConsoleLogger()
        )
    }

    @Test
    fun `full Wasm plugin lifecycle and interactions`() = runTest(UnconfinedTestDispatcher()) {
        // ---- 1. Register mock UIPlugin capability ----------------------------------
        rootKernel.registerCapabilityInternal(
            name = "org.twonote.ui.open",
            visibility = CapabilityVisibility.PUBLIC,
            inputType = Map::class,
            outputType = Boolean::class,
            ownerNamespace = "org.twonote.ui"
        ) { true }

        // ---- 2. Load Wasm binary ---------------------------------------------------
        val wasmUrl = javaClass.getResource("/test_plugin.wasm")
        assumeNotNull(wasmUrl, "test_plugin.wasm not found – run: scripts/build-wasm-test-plugins.sh")
        val wasmBytes = wasmUrl!!.readBytes()

        // ---- 3. Extract metadata & patch test permissions --------------------------
        val rawMeta = WasmMetadataExtractor.extractMetadata(wasmBytes)
        val meta = rawMeta.copy(
            publishedEvents = rawMeta.publishedEvents + "test:event",
            subscribedEvents = rawMeta.subscribedEvents + listOf("test:event", "workspace:initialized")
        )

        assertEquals("TestPlugin", meta.name)
        assertEquals("org.twonote.test", meta.namespace)
        assertEquals("0.1.0", meta.version)
        assertTrue(meta.capabilities.contains("org.twonote.ui.open"))

        // ---- 4. Create Wasm instance & bridge --------------------------------------
        val runtime = WasmRuntime.getInstance()
        val instance = runtime.load(wasmBytes)
        val nsKernel = NamespacedTwoNoteKernel(rootKernel, meta)
        val bridge = WasmPluginBridge(instance, meta)

        // Subscribe to test:event before loading (catches event published during init)
        var receivedEvent: String? = null
        rootKernel.subscribe<String>("test:event") { receivedEvent = it }

        // ---- 5. Load plugin (calls plugin_load -> init()) ---------------------------
        bridge.load(nsKernel)

        // ---- 6. Verify capabilities via invocation ---------------------------------
        val echoResult = nsKernel.sendRequest<String>("org.twonote.test", "echo", "\"hello\"")
        assertTrue(echoResult.isSuccess, "echo capability should be registered")
        assertEquals("\"echo: hello\"", echoResult.getOrThrow())

        val greetResult = nsKernel.sendRequest<String>("org.twonote.test", "greet", "\"Alice\"")
        assertTrue(greetResult.isSuccess, "greet capability should be registered")
        val greetBody = greetResult.getOrThrow()
        assertTrue(greetBody.contains("Hello"), "greet should contain Hello, got: $greetBody")

        // ---- 7. Verify UI was launched (3 components) --------------------------------
        val ui0 = bridge.getUI("c0")
        val ui1 = bridge.getUI("c1")
        val ui2 = bridge.getUI("c2")
        assertNotNull(ui0, "UI component c0 (CounterPanel)")
        assertNotNull(ui1, "UI component c1 (InputPanel)")
        assertNotNull(ui2, "UI component c2 (StatusPanel)")
        assertIs<UIDescriptor.Column>(ui0)
        assertIs<UIDescriptor.Column>(ui1)
        assertIs<UIDescriptor.Column>(ui2)

        // ---- 8. Verify initial CounterPanel UI tree --------------------------------
        val counterPanel = ui0
        assertTrue(counterPanel.children.size >= 2, "CounterPanel should have >=2 children")
        val title = counterPanel.children[0] as? UIDescriptor.Text
        assertNotNull(title)
        assertTrue(title.content.contains("Counter Panel"))
        val valueText = counterPanel.children[1] as? UIDescriptor.Text
        assertNotNull(valueText)
        assertTrue(valueText.content.contains("0"), "Initial count should be 0, got: ${valueText.content}")

        // ---- 9. UI action: increment -----------------------------------------------
        // Action IDs are prefixed by the Rust SDK with componentId (e.g. "c0::increment")
        bridge.dispatchUIAction("c0", "c0::increment", null)
        val afterIncrement = bridge.getUI("c0") as UIDescriptor.Column
        val incValue = afterIncrement.children[1] as? UIDescriptor.Text
        assertNotNull(incValue)
        assertTrue(incValue.content.contains("1"), "After increment count should be 1, got: ${incValue.content}")

        // ---- 10. UI action: decrement ----------------------------------------------
        bridge.dispatchUIAction("c0", "c0::decrement", null)
        val afterDecrement = bridge.getUI("c0") as UIDescriptor.Column
        val decValue = afterDecrement.children[1] as? UIDescriptor.Text
        assertNotNull(decValue)
        assertTrue(decValue.content.contains("0"), "After decrement count should be 0, got: ${decValue.content}")

        // ---- 11. UI action: InputPanel (message update) ----------------------------
        val inputPanel = bridge.getUI("c1") as UIDescriptor.Column
        assertTrue(inputPanel.children.size >= 2)
        val initialMsg = inputPanel.children[1] as? UIDescriptor.Text
        assertNotNull(initialMsg)
        assertTrue(initialMsg.content.contains("Message:"))

        bridge.dispatchUIAction("c1", "c1::update_message", "Hello World")
        val afterInput = bridge.getUI("c1") as UIDescriptor.Column
        val updatedMsg = afterInput.children[1] as? UIDescriptor.Text
        assertNotNull(updatedMsg)
        assertTrue(updatedMsg.content.contains("Hello World"),
            "Message should update to 'Hello World', got: ${updatedMsg.content}")

        // ---- 12. UI action: StatusPanel (reset) ------------------------------------
        bridge.dispatchUIAction("c2", "c2::reset_status", null)
        val afterReset = bridge.getUI("c2") as UIDescriptor.Column
        val statusText = afterReset.children[1] as? UIDescriptor.Text
        assertNotNull(statusText)
        assertTrue(statusText.content.contains("Reset"),
            "Status should be 'Reset', got: ${statusText.content}")

        // ---- 13. Verify event publication ------------------------------------------
        advanceUntilIdle()
        assertNotNull(receivedEvent, "test:event should have been published during init")
        assertEquals("\"plugin_loaded\"", receivedEvent)

        // ---- 14. Verify cross-plugin self-requests completed -----------------------
        // The test plugin sends echo("self-test") and add({a:10,b:20}) during init.
        // If these had crashed, plugin_load would have thrown. Since we reached here
        // without exceptions, the requests and their callbacks succeeded.

        // ---- 15. Lifecycle: suspend / resume ---------------------------------------
        bridge.suspend()
        bridge.resume()

        val echoAgain = nsKernel.sendRequest<String>("org.twonote.test", "echo", "\"after resume\"")
        assertTrue(echoAgain.isSuccess, "echo should work after suspend/resume")
        assertEquals("\"echo: after resume\"", echoAgain.getOrThrow())

        // ---- 16. Lifecycle: unload -------------------------------------------------
        bridge.unload()

        // ---- 17. Cleanup -----------------------------------------------------------
        instance.close()
    }
}
