@file:OptIn(
    androidx.compose.ui.InternalComposeUiApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package org.twonote.twonote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FramebufferFormat
import org.jetbrains.skia.GLAssembledInterface
import org.jetbrains.skia.PixelGeometry
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skia.SurfaceProps
import org.jetbrains.skia.makeGLWithInterface
import uniffi.krwin_toolkit.NativeEvent
import uniffi.krwin_toolkit.NativeMouseButton
import uniffi.krwin_toolkit.NativePointerEventType
import uniffi.krwin_toolkit.NativeWindow
import uniffi.krwin_toolkit.getGlProcAddressFnPtr

private const val MOD_SHIFT = 1u
private const val MOD_CTRL = 2u
private const val MOD_ALT = 4u
private const val MOD_META = 8u
private const val MOD_ALT_GR = 16u

private class MainLoopDispatcher : CoroutineDispatcher() {
    private val queue = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue.add(block)
    }

    fun hasPending(): Boolean = !queue.isEmpty()

    fun drain(): Boolean {
        var ran = false
        while (true) {
            val task = queue.poll() ?: break
            task.run()
            ran = true
        }
        return ran
    }
}

private fun mapEvdevKey(scancode: UInt): Key = when (scancode) {
    1u -> Key.Escape
    2u -> Key.One
    3u -> Key.Two
    4u -> Key.Three
    5u -> Key.Four
    6u -> Key.Five
    7u -> Key.Six
    8u -> Key.Seven
    9u -> Key.Eight
    10u -> Key.Nine
    11u -> Key.Zero
    12u -> Key.Minus
    13u -> Key.Equals
    14u -> Key.Backspace
    15u -> Key.Tab
    16u -> Key.Q
    17u -> Key.W
    18u -> Key.E
    19u -> Key.R
    20u -> Key.T
    21u -> Key.Y
    22u -> Key.U
    23u -> Key.I
    24u -> Key.O
    25u -> Key.P
    26u -> Key.LeftBracket
    27u -> Key.RightBracket
    28u -> Key.Enter
    29u -> Key.CtrlLeft
    30u -> Key.A
    31u -> Key.S
    32u -> Key.D
    33u -> Key.F
    34u -> Key.G
    35u -> Key.H
    36u -> Key.J
    37u -> Key.K
    38u -> Key.L
    39u -> Key.Semicolon
    40u -> Key.Apostrophe
    41u -> Key.Grave
    42u -> Key.ShiftLeft
    43u -> Key.Backslash
    44u -> Key.Z
    45u -> Key.X
    46u -> Key.C
    47u -> Key.V
    48u -> Key.B
    49u -> Key.N
    50u -> Key.M
    51u -> Key.Comma
    52u -> Key.Period
    53u -> Key.Slash
    54u -> Key.ShiftRight
    55u -> Key.NumPadMultiply
    56u -> Key.AltLeft
    57u -> Key.Spacebar
    58u -> Key.CapsLock
    59u -> Key.F1
    60u -> Key.F2
    61u -> Key.F3
    62u -> Key.F4
    63u -> Key.F5
    64u -> Key.F6
    65u -> Key.F7
    66u -> Key.F8
    67u -> Key.F9
    68u -> Key.F10
    69u -> Key.NumLock
    70u -> Key.ScrollLock
    71u -> Key.NumPad7
    72u -> Key.NumPad8
    73u -> Key.NumPad9
    74u -> Key.NumPadSubtract
    75u -> Key.NumPad4
    76u -> Key.NumPad5
    77u -> Key.NumPad6
    78u -> Key.NumPadAdd
    79u -> Key.NumPad1
    80u -> Key.NumPad2
    81u -> Key.NumPad3
    82u -> Key.NumPad0
    83u -> Key.NumPadDot
    87u -> Key.F11
    88u -> Key.F12
    96u -> Key.NumPadEnter
    97u -> Key.CtrlRight
    98u -> Key.NumPadDivide
    99u -> Key.PrintScreen
    100u -> Key.AltRight
    102u -> Key.MoveHome
    103u -> Key.DirectionUp
    104u -> Key.PageUp
    105u -> Key.DirectionLeft
    106u -> Key.DirectionRight
    107u -> Key.MoveEnd
    108u -> Key.DirectionDown
    109u -> Key.PageDown
    110u -> Key.Insert
    111u -> Key.Delete
    119u -> Key.Break
    125u -> Key.MetaLeft
    126u -> Key.MetaRight
    else -> Key.Unknown
}

private fun mapMouseButton(button: NativeMouseButton): PointerButton = when (button) {
    NativeMouseButton.LEFT -> PointerButton.Primary
    NativeMouseButton.RIGHT -> PointerButton.Secondary
    NativeMouseButton.MIDDLE -> PointerButton.Tertiary
    NativeMouseButton.BACK -> PointerButton.Back
    NativeMouseButton.FORWARD -> PointerButton.Forward
    NativeMouseButton.OTHER -> PointerButton.Primary
}

/**
 * Launches the Compose UI inside a native Wayland window backed by krwin-toolkit + Skiko GL.
 */
fun launchWaylandWindow(
    title: String,
    width: Int = 1280,
    height: Int = 800,
    content: @Composable () -> Unit,
) {
    val window = NativeWindow(width.toUInt(), height.toUInt(), title)
    window.makeCurrent()
    org.jetbrains.skiko.Library.load()

    val glInterface = GLAssembledInterface.createFromNativePointers(
        0L,
        getGlProcAddressFnPtr().toLong(),
    )
    val context = DirectContext.makeGLWithInterface(glInterface)

    var currentSize = window.getSize()
    var containerSizeState by mutableStateOf(
        IntSize(currentSize.framebufferWidth.toInt(), currentSize.framebufferHeight.toInt())
    )
    var isFocusedState by mutableStateOf(true)

    val windowInfoImpl = object : WindowInfo {
        override val isWindowFocused: Boolean get() = isFocusedState
        override val containerSize: IntSize get() = containerSizeState
    }

    val platformContext = object : PlatformContext by PlatformContext.Empty() {
        override val windowInfo: WindowInfo get() = windowInfoImpl
    }

    val waylandClipboard = object : Clipboard {
        override suspend fun getClipEntry(): ClipEntry? {
            val text = window.clipboardGet() ?: return null
            return ClipEntry(StringSelection(text))
        }

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            if (clipEntry == null) {
                window.clipboardSet("")
                return
            }
            val transferable = clipEntry.nativeClipEntry as? Transferable ?: return
            if (transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                val text = runCatching {
                    transferable.getTransferData(DataFlavor.stringFlavor) as? String
                }.getOrNull()
                if (text != null) {
                    window.clipboardSet(text)
                }
            }
        }

        override val nativeClipboard: Any get() = window
    }

    @Suppress("DEPRECATION")
    val waylandClipboardManager = object : ClipboardManager {
        override fun setText(annotatedString: AnnotatedString) {
            window.clipboardSet(annotatedString.text)
        }

        override fun getText(): AnnotatedString? = window.clipboardGet()?.let { AnnotatedString(it) }

        override fun hasText(): Boolean = !window.clipboardGet().isNullOrEmpty()
    }

    val mainDispatcher = MainLoopDispatcher()
    WaylandMainDispatcherBridge.activeDispatcher = mainDispatcher
    // Compose Desktop's TextFieldKeyInput checks nativeEvent is java.awt.event.KeyEvent(KEY_TYPED).
    // Constructing the AWT KeyEvent POJO does not start the AWT toolkit.
    val dummyAwtComponent = object : java.awt.Component() {}
    val debugKeys = System.getenv("TWONOTE_DEBUG_KEYS") == "1"
    var isDirty = true

    val scene = CanvasLayersComposeScene(
        density = Density(currentSize.scaleFactor.toFloat()),
        layoutDirection = LayoutDirection.Ltr,
        size = containerSizeState,
        coroutineContext = mainDispatcher,
        platformContext = platformContext,
        invalidate = { isDirty = true },
    ).apply {
        setContent {
            @Suppress("DEPRECATION")
            CompositionLocalProvider(
                LocalClipboard provides waylandClipboard,
                LocalClipboardManager provides waylandClipboardManager,
            ) {
                content()
            }
        }
    }

    var surface: Surface? = null
    var renderTarget: BackendRenderTarget? = null

    fun disposeSurface() {
        surface?.close()
        surface = null
        renderTarget?.close()
        renderTarget = null
    }

    var primaryDown = false
    var secondaryDown = false
    var tertiaryDown = false
    var lastModifiers = 0u
    var pendingScrollX = 0f
    var pendingScrollY = 0f
    var lastScrollPos = Offset.Zero

    val startNano = System.nanoTime()
    var lastFrameNano = 0L

    fun renderFrame() {
        window.makeCurrent()
        val logicalW = currentSize.width.toInt()
        val logicalH = currentSize.height.toInt()
        val fbW = currentSize.framebufferWidth.toInt()
        val fbH = currentSize.framebufferHeight.toInt()
        if (logicalW <= 0 || logicalH <= 0 || fbW <= 0 || fbH <= 0) return

        if (surface == null || renderTarget == null) {
            disposeSurface()
            renderTarget = BackendRenderTarget.makeGL(
                width = fbW,
                height = fbH,
                sampleCnt = 0,
                stencilBits = 8,
                fbId = 0,
                fbFormat = FramebufferFormat.GR_GL_RGBA8,
            )
            surface = Surface.makeFromBackendRenderTarget(
                context = context,
                rt = renderTarget!!,
                origin = SurfaceOrigin.BOTTOM_LEFT,
                colorFormat = SurfaceColorFormat.RGBA_8888,
                colorSpace = ColorSpace.sRGB,
                surfaceProps = SurfaceProps(pixelGeometry = PixelGeometry.UNKNOWN),
            )
        }

        val currentSurface = surface ?: return
        val canvas = currentSurface.canvas
        val nanoTime = System.nanoTime() - startNano
        val dt = if (lastFrameNano == 0L) 1f / 60f else ((nanoTime - lastFrameNano) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNano = nanoTime

        if (abs(pendingScrollX) > 0.001f || abs(pendingScrollY) > 0.001f) {
            val factor = 1f - exp(-7f * dt)
            val stepX = if (abs(pendingScrollX) < 0.005f) pendingScrollX else pendingScrollX * factor
            val stepY = if (abs(pendingScrollY) < 0.005f) pendingScrollY else pendingScrollY * factor
            pendingScrollX -= stepX
            pendingScrollY -= stepY
            scene.sendPointerEvent(
                eventType = PointerEventType.Scroll,
                position = lastScrollPos,
                scrollDelta = Offset(stepX, stepY),
                buttons = PointerButtons(
                    isPrimaryPressed = primaryDown,
                    isSecondaryPressed = secondaryDown,
                    isTertiaryPressed = tertiaryDown,
                ),
                keyboardModifiers = PointerKeyboardModifiers(
                    isShiftPressed = (lastModifiers and MOD_SHIFT) != 0u,
                    isCtrlPressed = (lastModifiers and MOD_CTRL) != 0u,
                    isAltPressed = (lastModifiers and MOD_ALT) != 0u,
                    isMetaPressed = (lastModifiers and MOD_META) != 0u,
                ),
            )
        }

        canvas.clear(0xFF000000.toInt())
        scene.render(canvas.asComposeCanvas(), nanoTime)

        currentSurface.flushAndSubmit()
        window.swapBuffers()

        if (scene.hasInvalidations() || abs(pendingScrollX) > 0.001f || abs(pendingScrollY) > 0.001f) {
            isDirty = true
        }
    }

    var shouldClose = false
    try {
        while (!shouldClose) {
            val pollTimeoutMs = if (isDirty || mainDispatcher.hasPending()) 0u else 50u
            if (!window.pollEventsTimeout(pollTimeoutMs)) break
            if (mainDispatcher.drain()) {
                isDirty = true
            }

        for (event in window.getEvents()) {
            when (event) {
                is NativeEvent.Pointer -> {
                    val pe = event.event
                    val scale = currentSize.scaleFactor.toFloat()
                    val pos = Offset((pe.x * scale).toFloat(), (pe.y * scale).toFloat())
                    val button = mapMouseButton(pe.button)
                    when (pe.eventType) {
                        NativePointerEventType.PRESS -> when (pe.button) {
                            NativeMouseButton.LEFT -> primaryDown = true
                            NativeMouseButton.RIGHT -> secondaryDown = true
                            NativeMouseButton.MIDDLE -> tertiaryDown = true
                            else -> {}
                        }
                        NativePointerEventType.RELEASE -> when (pe.button) {
                            NativeMouseButton.LEFT -> primaryDown = false
                            NativeMouseButton.RIGHT -> secondaryDown = false
                            NativeMouseButton.MIDDLE -> tertiaryDown = false
                            else -> {}
                        }
                        else -> {}
                    }

                    if (pe.eventType == NativePointerEventType.SCROLL) {
                        lastScrollPos = pos
                        pendingScrollX += -pe.scrollDeltaX.toFloat() / 20f
                        pendingScrollY += -pe.scrollDeltaY.toFloat() / 20f
                    } else {
                        val eventType = when (pe.eventType) {
                            NativePointerEventType.PRESS -> PointerEventType.Press
                            NativePointerEventType.RELEASE -> PointerEventType.Release
                            NativePointerEventType.MOVE -> PointerEventType.Move
                            NativePointerEventType.ENTER -> PointerEventType.Enter
                            NativePointerEventType.EXIT -> PointerEventType.Exit
                            NativePointerEventType.SCROLL -> PointerEventType.Scroll
                        }
                        scene.sendPointerEvent(
                            eventType = eventType,
                            position = pos,
                            scrollDelta = Offset.Zero,
                            buttons = PointerButtons(
                                isPrimaryPressed = primaryDown,
                                isSecondaryPressed = secondaryDown,
                                isTertiaryPressed = tertiaryDown,
                            ),
                            keyboardModifiers = PointerKeyboardModifiers(
                                isShiftPressed = (lastModifiers and MOD_SHIFT) != 0u,
                                isCtrlPressed = (lastModifiers and MOD_CTRL) != 0u,
                                isAltPressed = (lastModifiers and MOD_ALT) != 0u,
                                isMetaPressed = (lastModifiers and MOD_META) != 0u,
                            ),
                            button = if (pe.eventType == NativePointerEventType.PRESS ||
                                pe.eventType == NativePointerEventType.RELEASE
                            ) {
                                button
                            } else {
                                null
                            },
                        )
                    }
                    isDirty = true
                }
                is NativeEvent.Key -> {
                    val ke = event.event
                    lastModifiers = ke.modifiers
                    val mappedKey = mapEvdevKey(ke.keyCode)
                    if (debugKeys) {
                        System.err.println(
                            "[KEY] code=${ke.keyCode} mapped=$mappedKey pressed=${ke.isPressed} mods=${ke.modifiers}"
                        )
                    }
                    scene.sendKeyEvent(
                        KeyEvent(
                            key = mappedKey,
                            type = if (ke.isPressed) KeyEventType.KeyDown else KeyEventType.KeyUp,
                            isShiftPressed = (ke.modifiers and MOD_SHIFT) != 0u,
                            isCtrlPressed = (ke.modifiers and MOD_CTRL) != 0u,
                            isAltPressed = (ke.modifiers and MOD_ALT) != 0u,
                            isMetaPressed = (ke.modifiers and MOD_META) != 0u,
                        )
                    )
                    isDirty = true
                }
                is NativeEvent.Char -> {
                    val ce = event.event
                    lastModifiers = ce.modifiers
                    if (debugKeys) {
                        val cps = ce.character.map { "U+%04X".format(it.code) }.joinToString(",")
                        System.err.println("[CHAR] text=$cps mods=${ce.modifiers}")
                    }
                    // Skip text input when Ctrl/Meta is held, or when Alt is held without AltGr,
                    // so shortcuts (e.g. Ctrl+C, Alt+F) don't insert characters while AltGr (@, {, [, ...) works.
                    val isAltGr = (ce.modifiers and MOD_ALT_GR) != 0u
                    if ((ce.modifiers and (MOD_CTRL or MOD_META)) == 0u &&
                        ((ce.modifiers and MOD_ALT) == 0u || isAltGr)
                    ) {
                        var awtMods = 0
                        if ((ce.modifiers and MOD_SHIFT) != 0u) awtMods = awtMods or java.awt.event.InputEvent.SHIFT_DOWN_MASK
                        val now = System.currentTimeMillis()
                        for (ch in ce.character) {
                            if (ch.code >= 0x20 && ch.code != 0x7f) {
                                val awtTyped = java.awt.event.KeyEvent(
                                    dummyAwtComponent,
                                    java.awt.event.KeyEvent.KEY_TYPED,
                                    now,
                                    awtMods,
                                    java.awt.event.KeyEvent.VK_UNDEFINED,
                                    ch,
                                )
                                scene.sendKeyEvent(
                                    KeyEvent(
                                        key = Key.Unknown,
                                        type = KeyEventType.KeyDown,
                                        codePoint = ch.code,
                                        isShiftPressed = (ce.modifiers and MOD_SHIFT) != 0u,
                                        isCtrlPressed = false,
                                        isAltPressed = false,
                                        isMetaPressed = false,
                                        nativeEvent = awtTyped,
                                    )
                                )
                            }
                        }
                        isDirty = true
                    }
                }
                is NativeEvent.Resize -> {
                    currentSize = event.size
                    disposeSurface()
                    val newSize = IntSize(
                        currentSize.framebufferWidth.toInt(),
                        currentSize.framebufferHeight.toInt(),
                    )
                    containerSizeState = newSize
                    scene.density = Density(currentSize.scaleFactor.toFloat())
                    scene.size = newSize
                    isDirty = true
                }
                is NativeEvent.FocusChanged -> {
                    isFocusedState = event.focused
                    isDirty = true
                }
                is NativeEvent.RedrawRequested -> {
                    isDirty = true
                }
                is NativeEvent.CloseRequested -> {
                    shouldClose = true
                }
            }
        }

            if (isDirty) {
                isDirty = false
                renderFrame()
            }
        }
    } finally {
        WaylandMainDispatcherBridge.activeDispatcher = null
        scene.close()
        disposeSurface()
        context.close()
        window.cleanup()
        window.close()
    }
}
