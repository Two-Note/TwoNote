package org.twonote.kernel

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import org.twonote.api.*
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.logging.ConsoleLogger
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class PluginManagerTest {

    private lateinit var rootKernel: CoreTwoNoteKernel
    private lateinit var manager: PluginManager
    private val loadOrder = mutableListOf<String>()

    @BeforeTest
    fun setup() {
        rootKernel = CoreTwoNoteKernel(logger = ConsoleLogger())
        manager = PluginManager(rootKernel)
        loadOrder.clear()
    }

    /** Helper to create a plugin that records when it was loaded */
    private fun createMockPlugin(id: String, deps: List<String> = emptyList(), version: String = "1.0.0"): Plugin {
        return object : Plugin {
            override val metadata = PluginMeta(
                name = id,
                description = "Test",
                namespace = id,
                version = version,
                dependencies = deps
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                loadOrder.add(id)
            }
        }
    }

    // --- 1. Dependency Resolution Tests ---

    @Test
    fun `plugins should load in dependency order`() = runTest {
        // C depends on B, B depends on A.
        val pluginA = createMockPlugin("A")
        val pluginB = createMockPlugin("B", listOf("A"))
        val pluginC = createMockPlugin("C", listOf("B"))

        // We pass them in reverse order to ensure the manager actually sorts/waits
        manager.start(listOf(pluginC, pluginB, pluginA))

        assertEquals(listOf("A", "B", "C"), loadOrder, "Plugins did not boot in dependency order")
    }

    @Test
    fun `plugins with missing dependencies should remain REGISTERED`() = runTest {
        val pluginA = createMockPlugin("A", listOf("NON_EXISTENT"))

        manager.start(listOf(pluginA))

        assertTrue(loadOrder.isEmpty(), "Plugin should not have loaded with missing dependency")
    }

    @Test
    fun `version mismatch should prevent loading`() = runTest {
        // 1. Create Plugin A at version 1.0.0
        val pluginA = object : Plugin {
            override val metadata = PluginMeta(
                name = "Auth Service",
                description = "Legacy Auth",
                namespace = "org.twonote.auth",
                version = "1.0.0"
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                loadOrder.add("org.twonote.auth")
            }
        }

        // 2. Create Plugin B which STRICTLY requires version 2.0.0
        val pluginB = object : Plugin {
            override val metadata = PluginMeta(
                name = "Profile Service",
                description = "New Profile",
                namespace = "org.twonote.profile",
                version = "1.0.0",
                dependencies = listOf("org.twonote.auth@2.0.0") // Mismatch!
            )
            override suspend fun load(kernel: TwoNoteKernel) {
                loadOrder.add("org.twonote.profile")
            }
        }

        manager.start(listOf(pluginA, pluginB))

        assertFalse(
            loadOrder.contains("org.twonote.profile"),
            "Profile should NOT load because Auth version (1.0.0) does not satisfy requirement (2.0.0)"
        )
    }

    @Test
    fun `caret requirement allows compatible minor version boot`() = runTest {
        // Dependency is 1.5.0
        val auth = createMockPlugin("auth", version = "1.5.0")
        // Requirement is ^1.0.0 (Compatible)
        val profile = createMockPlugin("profile", version = "1.0.0", deps = listOf("auth@^1.0.0"))

        manager.start(listOf(auth, profile))

        assertTrue(loadOrder.contains("profile"), "Profile should load because 1.5.0 satisfies ^1.0.0")
    }

    @Test
    fun `tilde requirement blocks minor version update`() = runTest {
        // Dependency is 1.3.0
        val auth = createMockPlugin("auth", version = "1.3.0")
        // Requirement is ~1.2.0 (Incompatible)
        val profile = createMockPlugin("profile", version = "1.0.0", deps = listOf("auth@~1.2.0"))

        manager.start(listOf(auth, profile))

        assertFalse(loadOrder.contains("profile"), "Profile should NOT load because 1.3.0 violates ~1.2.0")
    }

    @Test
    fun `exact match blocks any variation`() = runTest {
        // Dependency is 2.0.1
        val auth = createMockPlugin("auth", version = "2.0.1")
        // Requirement is 2.0.0 (Strict)
        val profile = createMockPlugin("profile", version = "1.0.0", deps = listOf("auth@2.0.0"))

        manager.start(listOf(auth, profile))

        assertFalse(loadOrder.contains("profile"), "Profile should NOT load because 2.0.1 is not exactly 2.0.0")
    }

    // --- 2. Dynamic Loading Tests ---

    @Test
    fun `loadDynamicPlugin should trigger cascade boot`() = runTest {
        val pluginB = createMockPlugin("B", listOf("A"))

        // 1. Start with B (it won't load because A is missing)
        manager.start(listOf(pluginB))
        assertTrue(loadOrder.isEmpty())

        // 2. Dynamically load A
        val pluginA = createMockPlugin("A")
        manager.loadDynamicPlugin(pluginA)

        // 3. Both should now be loaded in order
        assertEquals(listOf("A", "B"), loadOrder)
    }

    // --- 3. System Capability Tests ---

    @Test
    fun `system capabilities are registered and functional`() = runTest {
        val pluginA = createMockPlugin("A")
        manager.start(listOf(pluginA))

        // Manually create a context to simulate a system request
        // (In a real scenario, this happens via NamespacedTwoNoteKernel)
        val context = RequestContext("org.twonote.system")

        // Test 'get_plugin_meta' capability
        val meta = rootKernel.dispatchRequest<PluginMeta>(
            targetNamespace = "org.twonote.system",
            action = "get_plugin_meta",
            context = context,
            payload = "A",
            expectedResultType = PluginMeta::class
        )

        assertEquals("A", meta.namespace)
    }

    // --- 4. Defensive Integrity Tests ---

    @Test
    fun `metadata is defensively copied upon registration`() = runTest {
        val mutableCapabilities = mutableListOf("initial.cap")
        val plugin = object : Plugin {
            override val metadata = PluginMeta(
                name = "MutablePlugin",
                description = "Test",
                namespace = "mutable",
                version = "1.0.0",
                capabilities = mutableCapabilities
            )
            override suspend fun load(kernel: TwoNoteKernel) {}
        }

        manager.start(listOf(plugin))

        // Modify the original list after registration
        mutableCapabilities.add("malicious.cap")

        // Retrieve the metadata from the system capability
        val context = RequestContext("org.twonote.system")
        val registeredMeta = rootKernel.dispatchRequest<PluginMeta>(
            targetNamespace = "org.twonote.system",
            action = "get_plugin_meta",
            context = context,
            payload = "mutable",
            expectedResultType = PluginMeta::class
        )

        assertFalse(
            registeredMeta.capabilities.contains("malicious.cap"),
            "Kernel should use a defensive copy of the metadata"
        )
    }

    @Test
    fun `set_locale updates locale flow and file system`() = runTest {
        val fakeFs = okio.fakefilesystem.FakeFileSystem()
        val fakeHostEnv = object : HostEnvironment {
            override val rootDir = "/mock_app".toPath()
        }
        fakeHostEnv.ensureDirectoriesExist(fakeFs)

        val kernel = CoreTwoNoteKernel(logger = ConsoleLogger())
        val pm = PluginManager(kernel, fs = fakeFs, hostEnv = fakeHostEnv)

        pm.start(emptyList())

        val context = RequestContext("org.twonote.test")
        kernel.dispatchRequest<Unit>(
            targetNamespace = "org.twonote.system",
            action = "set_locale",
            context = context,
            payload = "de",
            expectedResultType = Unit::class
        )

        assertEquals("de", kernel.localeFlow.value)
        val readLocale = fakeFs.readAsync(fakeHostEnv.globalDir / "locale").decodeToString()
        assertEquals("de", readLocale)

        val retrieved = kernel.dispatchRequest<String>(
            targetNamespace = "org.twonote.system",
            action = "get_locale",
            context = context,
            payload = Unit,
            expectedResultType = String::class
        )
        assertEquals("de", retrieved)
    }

    @Test
    fun `start restores saved locale from file system and persists default when absent`() = runTest {
        val fakeFs = okio.fakefilesystem.FakeFileSystem()
        val fakeHostEnv = object : HostEnvironment {
            override val rootDir = "/mock_app".toPath()
        }
        fakeHostEnv.ensureDirectoriesExist(fakeFs)

        // When no locale file exists, start writes the initial locale
        val initialKernel = CoreTwoNoteKernel(logger = ConsoleLogger())
        PluginManager(initialKernel, fs = fakeFs, hostEnv = fakeHostEnv).start(emptyList())
        assertTrue(fakeFs.existsAsync(fakeHostEnv.globalDir / "locale"))

        // When a locale file exists, start restores it into localeFlow
        fakeFs.writeAsync(fakeHostEnv.globalDir / "locale", "de\n".encodeToByteArray())
        val restoredKernel = CoreTwoNoteKernel(logger = ConsoleLogger())
        PluginManager(restoredKernel, fs = fakeFs, hostEnv = fakeHostEnv).start(emptyList())
        assertEquals("de", restoredKernel.localeFlow.value)
    }
}