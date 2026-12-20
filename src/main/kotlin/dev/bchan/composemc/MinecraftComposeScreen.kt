@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.InternalComposeUiApi::class,
)
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package dev.bchan.composemc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.toComposeEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.DesktopTextInputService
import androidx.compose.ui.platform.DesktopTextInputService2
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.PlatformComponent
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.FinishComposingTextCommand
import androidx.compose.ui.text.input.PlatformTextInputService
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.unit.Density
import com.mojang.blaze3d.systems.RenderSystem
import java.awt.Component
import java.awt.Rectangle
import java.awt.event.InputEvent
import java.awt.event.InputMethodEvent
import java.awt.event.KeyEvent as AwtKeyEvent
import java.awt.font.TextHitInfo
import java.text.AttributedString
import kotlin.math.roundToInt
import net.minecraft.client.gui.Click
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.input.CharInput
import net.minecraft.client.input.KeyInput
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW
import dev.bchan.composemc.internal.input.GlfwClipboard
import dev.bchan.composemc.internal.input.GlfwClipboardManager
import dev.bchan.composemc.internal.input.WindowsImeBridge
import dev.bchan.composemc.internal.platform.RuntimePlatformDetector
import dev.bchan.composemc.internal.render.ComposeHostBounds
import dev.bchan.composemc.internal.render.ComposeRenderTarget
import dev.bchan.composemc.internal.render.ComposeSceneHost

/**
 * A Minecraft [Screen] whose content is written with normal Compose.
 *
 * Implement [Content] and use normal Compose APIs for pointer, keyboard, scrolling, focus, and text
 * interaction. [hostBounds] is available when the Compose host intentionally occupies a bounded GUI
 * region. [onEscapePressed] is the one screen-level semantic hook, for application-owned temporary
 * state.
 *
 * ComposeMC owns Minecraft's raw rendering, input and lifecycle callbacks. They are not
 * extension points and applications never need to call `super` on them to preserve the ComposeMC
 * Compose pipeline. Create and interact with this screen on Minecraft's render thread. A target
 * recreation caused by framebuffer resize or GUI scale change retains the logical Compose scene;
 * application state has the same lifetime chosen by the application itself. Removing this screen
 * releases screen-local resources, and reopening creates a new screen instance.
 */
abstract class MinecraftComposeScreen(title: Text) : Screen(title) {
    companion object {

        init {
            // Minecraft supplies GLFW wheel callbacks, whereas Compose Desktop otherwise applies
            // a fixed linear AWT fallback animation. The host adapts GLFW metadata directly.
            System.setProperty("compose.scrolling.smooth.enabled", "false")
        }
    }

    private var preloading = false
    internal var retainComposition = false
    private var displayed = false
    private var rendering = false
    /** Changes once per actual opening; resize and offscreen preparation do not restart effects. */
    protected var presentation by mutableIntStateOf(0)
        private set

    private val host by lazy {
        ComposeSceneHost(
            { client },
            platformContext,
            motionDurationScale = { if (preloading) 0f else 1f },
        ) {
            CompositionLocalProvider(
                LocalClipboardManager provides clipboardManager,
                LocalClipboard provides clipboard,
            ) {
                Content()
            }
        }
    }
    private var lastPointerPosition: Offset? = null
    private var deliveredPointerPosition: Offset? = null
    private var deliveredButtons = 0
    private val scene
        get() = host.scene

    private val resources: ComposeRenderTarget?
        get() = host.target

    private val panelWidth
        get() = host.bounds.width

    private val panelHeight
        get() = host.bounds.height

    private val panelX
        get() = host.bounds.x

    private val panelY
        get() = host.bounds.y

    private var mouseButtons = 0
    private val clipboardManager = GlfwClipboardManager { client.window.handle }
    private val clipboard = GlfwClipboard { client.window.handle }
    private var imeBridge: WindowsImeBridge? = null
    private val awtKeySource = object : Component() {}
    private val platformComponent =
        object : PlatformComponent {
            override val locationOnScreen = java.awt.Point(0, 0)
            override val density
                get() = client?.window?.scaleFactor?.toFloat()?.let(::Density) ?: Density(1f)

            override fun enableInput(inputMethodRequests: java.awt.im.InputMethodRequests) {

                imeBridge?.updateCandidatePosition()
            }

            override fun disableInput() = Unit

            override fun endComposition() {

                imeBridge?.cancel()
            }
        }

    final override fun init() {
        super.init()
        enableNativeInput()
    }

    final override fun onDisplayed() {
        RenderSystem.assertOnRenderThread()
        displayed = true
        presentation++
        enableNativeInput()
        onShown()
    }

    /** Application state for an actual opening, including reuse of a prepared screen. */
    protected open fun onShown() = Unit

    /** Commit editing and dismiss transient application state when the screen is removed. */
    protected open fun onHidden() = Unit

    /** Premultiplied ARGB modulation for the final cached texture blit. */
    protected open fun frameTint(): Int = -1

    protected open fun onFrameDrawn() = Unit

    private fun enableNativeInput() {
        // This selects a Windows-native implementation. Capability reporting remains separate.
        if (
            imeBridge == null &&
                RuntimePlatformDetector.currentProfile().runtime == RuntimePlatform.WINDOWS
        ) {
            imeBridge =
                WindowsImeBridge(
                    glfwWindow = client.window.handle,
                    isInputActive = { activeTextInputRequest != null },
                    caretInClient = caret@{
                            val request = activeTextInputRequest ?: return@caret null
                            val rect = request.focusedRectInRoot() ?: return@caret null
                            val scale = client.window.scaleFactor.toFloat()
                            Rectangle(
                                (panelX * scale + rect.left).roundToInt(),
                                (panelY * scale + rect.top).roundToInt(),
                                rect.width.roundToInt().coerceAtLeast(1),
                                rect.height.roundToInt().coerceAtLeast(1),
                            )
                        },
                    onText = ::submitPlatformText,
                )
        }
    }

    private val desktopTextInputService = DesktopTextInputService(platformComponent)
    private val desktopTextInputService2 = DesktopTextInputService2(platformComponent)
    private var activeTextInputRequest: PlatformTextInputMethodRequest? = null
    private val platformContext =
        object : PlatformContext.Empty() {
            override val textInputService: PlatformTextInputService = desktopTextInputService

            override suspend fun startInputMethod(
                request: PlatformTextInputMethodRequest
            ): Nothing {
                activeTextInputRequest = request

                try {
                    desktopTextInputService2.startInputMethod(request)
                } finally {
                    if (activeTextInputRequest === request) {
                        activeTextInputRequest = null
                    }
                }
            }
        }

    internal fun recreateRenderTarget(retainScene: Boolean = true) {
        host.recreate(retainScene)
    }

    /**
     * Defines the logical GUI rectangle owned by Compose. Override only when a screen deliberately
     * presents Compose in a bounded region.
     */
    protected open fun hostBounds(screenWidth: Int, screenHeight: Int): HostBounds =
        HostBounds(0, 0, screenWidth.coerceAtLeast(1), screenHeight.coerceAtLeast(1))

    /** Logical Minecraft GUI bounds for the hosted Compose content. */
    protected data class HostBounds(val x: Int, val y: Int, val width: Int, val height: Int)

    /** Supplies the screen's Compose UI. */
    @Composable protected abstract fun Content()

    /** Null makes the host background transparent; raw render callbacks remain host-owned. */
    protected open val backgroundColor: Int?
        get() = 0xB0101420.toInt()

    final override fun renderBackground(
        context: DrawContext,
        mouseX: Int,
        mouseY: Int,
        deltaTicks: Float,
    ) {
        if (backgroundColor != null) super.renderBackground(context, mouseX, mouseY, deltaTicks)
        else client.inGameHud.renderDeferredSubtitles()
    }

    /**
     * Handles Escape before ComposeMC forwards the physical key to Compose and Minecraft.
     * Return `true` only when this semantic back action is consumed.
     */
    protected open fun onEscapePressed(): Boolean = false

    internal fun submitPlatformText(committed: String, composing: String = "") {
        val request = activeTextInputRequest
        if (request != null) {
            val commands =
                buildList<EditCommand> {
                    // Commit replaces the current composition/selection and explicitly advances the
                    // cursor.
                    add(CommitTextCommand(committed, 1))
                    if (composing.isNotEmpty()) add(SetComposingTextCommand(composing, 1))
                    else add(FinishComposingTextCommand())
                }
            request.onEditCommand(commands)
        } else submitLegacyText(committed, composing)
    }

    /** Value-based fields use the legacy text service rather than a platform request. */
    private fun submitLegacyText(committed: String, composing: String = ""): Boolean {
        val event =
            InputMethodEvent(
                awtKeySource,
                InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                AttributedString(committed + composing).iterator,
                committed.length,
                TextHitInfo.leading(composing.length),
                null,
            )
        desktopTextInputService.inputMethodTextChanged(event)
        return event.isConsumed
    }

    final override fun render(context: DrawContext, mouseX: Int, mouseY: Int, deltaTicks: Float) {
        rendering = true
        try {
            backgroundColor?.let { context.fill(0, 0, width, height, it) }
            ensureResources()
            resources?.let { compose ->
                // Render receives integer GUI coordinates; retain the precise GLFW input while
                // dragging.
                val position = lastPointerPosition ?: Offset(mouseX.toFloat(), mouseY.toFloat())
                if (position != deliveredPointerPosition || mouseButtons != deliveredButtons) {
                    compose.pointer(PointerEventType.Move, position.x, position.y, mouseButtons)
                    deliveredPointerPosition = position
                    deliveredButtons = mouseButtons
                }
                host.draw(context, frameTint())
                onFrameDrawn()
            }
        } finally {
            rendering = false
        }
    }

    /** Compose animation is frame-driven; no raw Minecraft tick hook is exposed. */
    final override fun tick() = Unit

    private fun sendPointer(
        type: PointerEventType,
        x: Double,
        y: Double,
        changedButton: Int? = null,
    ) {
        val position = Offset(x.toFloat(), y.toFloat())
        lastPointerPosition = position
        resources?.pointer(type, position.x, position.y, mouseButtons, changedButton)
        deliveredPointerPosition = position
        deliveredButtons = mouseButtons
    }

    protected open val coalescePointerMoves: Boolean get() = false

    final override fun mouseMoved(mouseX: Double, mouseY: Double) {
        // render() delivers the latest subpixel position before drawing. Release flushes short drags between frames.
        if (coalescePointerMoves) {
            lastPointerPosition = Offset(mouseX.toFloat(), mouseY.toFloat())
            return
        }
        sendPointer(PointerEventType.Move, mouseX, mouseY)
    }

    final override fun mouseClicked(click: Click, doubled: Boolean): Boolean {
        if (click.button() !in 0..4) return super.mouseClicked(click, doubled)
        if (!inside(click.x(), click.y())) return super.mouseClicked(click, doubled)
        mouseButtons = mouseButtons or (1 shl click.button())

        sendPointer(PointerEventType.Press, click.x(), click.y(), click.button())
        return true
    }

    final override fun mouseReleased(click: Click): Boolean {
        if (click.button() !in 0..4) return super.mouseReleased(click)
        if (coalescePointerMoves && mouseButtons != 0) {
            val end = Offset(click.x().toFloat(), click.y().toFloat())
            if (end != deliveredPointerPosition) sendPointer(PointerEventType.Move, click.x(), click.y())
        }
        mouseButtons = mouseButtons and (1 shl click.button()).inv()
        sendPointer(PointerEventType.Release, click.x(), click.y(), click.button())
        return true
    }

    final override fun mouseDragged(click: Click, offsetX: Double, offsetY: Double): Boolean {
        mouseMoved(click.x(), click.y())
        return true
    }

    final override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        sendPointer(PointerEventType.Move, mouseX, mouseY)
        resources?.scroll(
            mouseX.roundToInt(),
            mouseY.roundToInt(),
            horizontalAmount,
            verticalAmount,
        )
        return true
    }

    final override fun keyPressed(input: KeyInput): Boolean {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE && onEscapePressed()) return true
        val composeConsumed = sendKey(input, AwtKeyEvent.KEY_PRESSED)
        // Printable key-down is intentionally not consumed by Compose; its character callback owns
        // the text. Keep Minecraft hotkeys from observing that physical key while an editor is
        // active.
        val textSessionOwns = activeTextInputRequest != null && isPrintableTextKey(input)
        val handled = composeConsumed || textSessionOwns

        return handled || super.keyPressed(input)
    }

    final override fun keyReleased(input: KeyInput): Boolean =
        sendKey(input, AwtKeyEvent.KEY_RELEASED) ||
            (activeTextInputRequest != null && isPrintableTextKey(input))

    final override fun charTyped(input: CharInput): Boolean {
        val text = input.asString()
        if (activeTextInputRequest == null) return submitLegacyText(text)
        // EditProcessor explicitly advances selection after each commit. This also preserves
        // supplementary Unicode code points when several GLFW callbacks share a frame.
        activeTextInputRequest?.onEditCommand?.invoke(listOf(CommitTextCommand(text, 1)))

        return true
    }

    final override fun removed() {
        RenderSystem.assertOnRenderThread()
        if (displayed) {
            displayed = false
            onHidden()
        }
        resources?.cancelInput()
        imeBridge?.close()
        imeBridge = null
        if (!retainComposition) host.close()
        mouseButtons = 0
        lastPointerPosition = null
        deliveredPointerPosition = null
        deliveredButtons = 0
    }

    internal fun releaseComposition() {
        RenderSystem.assertOnRenderThread()
        retainComposition = false
        host.close()
    }

    final override fun resize(width: Int, height: Int) {
        super.resize(width, height)
        lastPointerPosition = null
        deliveredPointerPosition = null
        recreateRenderTarget(retainScene = true)
    }

    final override fun close() {
        if (client.currentScreen !== this) return
        // Animation continuations can resume inside scene.render. Retire resources only after
        // this draw finishes, and never close a screen that has since replaced this one.
        if (rendering) client.send(::close) else super.close()
    }

    final override fun shouldCloseOnEsc() = true

    final override fun shouldPause() = false

    private fun inside(x: Double, y: Double) =
        x >= panelX && x < panelX + panelWidth && y >= panelY && y < panelY + panelHeight

    private fun ensureResources() {
        val bounds = hostBounds(width, height)
        host.ensure(ComposeHostBounds(bounds.x, bounds.y, bounds.width, bounds.height))
    }

    /** Advance one optional offscreen view before the first opening. */
    protected open fun advancePreload(): Boolean = false

    internal fun preloadStep(): Boolean {
        if (displayed || presentation != 0 || !advancePreload()) return false
        // Run a real transition frame before settling it. A zero motion scale alone skips
        // the animation paths used on the first interactive category change.
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        resources?.render()
        preloading = true
        try {
            repeat(2) {
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                resources?.render()
            }
        } finally {
            preloading = false
        }
        return true
    }

    internal fun matchesWindow(client: net.minecraft.client.MinecraftClient): Boolean {
        val window = client.window
        return width == window.scaledWidth && height == window.scaledHeight &&
            resources?.scale == window.scaleFactor.toFloat()
    }

    internal fun preload(client: net.minecraft.client.MinecraftClient) {
        RenderSystem.assertOnRenderThread()
        preloading = true
        try {
            init(client.window.scaledWidth, client.window.scaledHeight)
            ensureResources()
            resources?.pointer(PointerEventType.Move, 0f, 0f, 0)
            repeat(3) {
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                resources?.render()
            }
            keyReleased(KeyInput(GLFW.GLFW_KEY_RIGHT_SHIFT, 0, 0))
        } finally {
            removed()
            preloading = false
        }
    }

    private fun sendKey(input: KeyInput, id: Int): Boolean =
        sendAwtKey(
            id = id,
            awtCode = toAwtKeyCode(input.key()),
            character = AwtKeyEvent.CHAR_UNDEFINED,
            modifiers = input.modifiers(),
            minecraftCode = input.key(),
        )

    private fun sendAwtKey(
        id: Int,
        awtCode: Int,
        character: Char,
        modifiers: Int,
        minecraftCode: Int? = null,
    ): Boolean {
        val awtModifiers =
            (if (modifiers and GLFW.GLFW_MOD_CONTROL != 0) InputEvent.CTRL_DOWN_MASK else 0) or
                (if (modifiers and GLFW.GLFW_MOD_SHIFT != 0) InputEvent.SHIFT_DOWN_MASK else 0) or
                (if (modifiers and GLFW.GLFW_MOD_ALT != 0) InputEvent.ALT_DOWN_MASK else 0) or
                (if (modifiers and GLFW.GLFW_MOD_SUPER != 0) InputEvent.META_DOWN_MASK else 0)
        val event =
            MinecraftAwtKeyEvent(
                awtKeySource,
                id,
                System.currentTimeMillis(),
                awtModifiers,
                awtCode,
                character,
                AwtKeyEvent.KEY_LOCATION_STANDARD,
                minecraftCode,
            )
        desktopTextInputService.onKeyEvent(event)
        desktopTextInputService2.onKeyEvent(event)
        return scene?.sendKeyEvent(event.toComposeEvent()) == true
    }

    private fun toAwtKeyCode(key: Int): Int =
        when (key) {
            GLFW.GLFW_KEY_BACKSPACE -> AwtKeyEvent.VK_BACK_SPACE
            GLFW.GLFW_KEY_DELETE -> AwtKeyEvent.VK_DELETE
            GLFW.GLFW_KEY_LEFT -> AwtKeyEvent.VK_LEFT
            GLFW.GLFW_KEY_RIGHT -> AwtKeyEvent.VK_RIGHT
            GLFW.GLFW_KEY_UP -> AwtKeyEvent.VK_UP
            GLFW.GLFW_KEY_DOWN -> AwtKeyEvent.VK_DOWN
            GLFW.GLFW_KEY_HOME -> AwtKeyEvent.VK_HOME
            GLFW.GLFW_KEY_END -> AwtKeyEvent.VK_END
            GLFW.GLFW_KEY_ENTER -> AwtKeyEvent.VK_ENTER
            GLFW.GLFW_KEY_TAB -> AwtKeyEvent.VK_TAB
            GLFW.GLFW_KEY_ESCAPE -> AwtKeyEvent.VK_ESCAPE
            GLFW.GLFW_KEY_LEFT_SHIFT,
            GLFW.GLFW_KEY_RIGHT_SHIFT -> AwtKeyEvent.VK_SHIFT
            GLFW.GLFW_KEY_LEFT_CONTROL,
            GLFW.GLFW_KEY_RIGHT_CONTROL -> AwtKeyEvent.VK_CONTROL
            GLFW.GLFW_KEY_LEFT_ALT,
            GLFW.GLFW_KEY_RIGHT_ALT -> AwtKeyEvent.VK_ALT
            else -> key
        }

    private fun isPrintableTextKey(input: KeyInput): Boolean {
        val commandModifiers = GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_ALT or GLFW.GLFW_MOD_SUPER
        return input.modifiers() and commandModifiers == 0 &&
            GLFW.glfwGetKeyName(input.key(), input.scancode()) != null
    }
}
