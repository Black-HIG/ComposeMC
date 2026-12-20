package dev.bchan.composemc.internal.input

import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.*
import com.sun.jna.platform.win32.WinUser.WindowProc
import com.sun.jna.win32.StdCallLibrary
import java.awt.Rectangle
import org.lwjgl.glfw.GLFWNativeWin32
import org.slf4j.LoggerFactory

/**
 * Windows native input-method bridge. Compose, rather than this bridge, owns the editing buffer.
 */
internal class WindowsImeBridge(
    glfwWindow: Long,
    private val isInputActive: () -> Boolean,
    private val caretInClient: () -> Rectangle?,
    private val onText: (committed: String, composing: String) -> Unit,
) : AutoCloseable {
    companion object {
        private val imm by lazy { Native.load("imm32", Imm32::class.java) }

        fun preload() {
            User32.INSTANCE
            imm
        }
    }

    private val log = LoggerFactory.getLogger("composemc-ime")
    private val user32 = User32.INSTANCE
    private val hwnd = HWND(Pointer(GLFWNativeWin32.glfwGetWin32Window(glfwWindow)))
    private var previous: Pointer? = null
    private var composing = false
    private var closed = false
    // Strong reference for as long as Windows holds the native callback pointer.
    private val procedure = WindowProc { window, message, wParam, lParam ->
        try {
            if (isInputActive()) {
                when (message) {
                    0x010D -> { // WM_IME_STARTCOMPOSITION
                        composing = true
                        updateCandidatePosition()

                        return@WindowProc LRESULT(0)
                    }
                    0x010F -> { // WM_IME_COMPOSITION
                        withContext { context ->
                            val flags = lParam.toInt()
                            val result =
                                if (flags and 0x0800 != 0) readString(context, 0x0800) else ""
                            val preedit =
                                if (flags and 0x0008 != 0) readString(context, 0x0008) else ""
                            if (flags and (0x0800 or 0x0008) != 0 || flags == 0) {
                                composing = preedit.isNotEmpty()
                                onText(result, preedit)
                            }
                        }
                        updateCandidatePosition()
                        // Do not let DefWindowProc turn the same GCS_RESULTSTR into WM_CHAR.
                        return@WindowProc LRESULT(0)
                    }
                    0x010E -> { // WM_IME_ENDCOMPOSITION; no result means cancel remaining preedit.
                        if (composing) onText("", "")
                        composing = false

                        return@WindowProc LRESULT(0)
                    }
                    0x0286 ->
                        return@WindowProc LRESULT(0) // WM_IME_CHAR (result already handled above)
                    0x0281 -> { // WM_IME_SETCONTEXT: retain system candidates, suppress native
                        // preedit UI.
                        val flags = lParam.toLong() and 0x80000000L.inv()
                        return@WindowProc user32.CallWindowProc(
                            previous,
                            window,
                            message,
                            wParam,
                            LPARAM(flags),
                        )
                    }
                    0x0008 -> cancel() // WM_KILLFOCUS
                }
            }
        } catch (e: Throwable) {
            // Never unwind a Java exception across a Win32 callback.
            log.error("IME message {} failed", message, e)
        }
        user32.CallWindowProc(previous, window, message, wParam, lParam)
    }

    init {
        previous =
            user32.SetWindowLongPtr(hwnd, -4, CallbackReference.getFunctionPointer(procedure))
        check(previous != null && Pointer.nativeValue(previous) != 0L) {
            "Could not subclass GLFW HWND: ${Native.getLastError()}"
        }
    }

    fun updateCandidatePosition() {
        if (closed || !isInputActive()) return
        val rect = caretInClient() ?: return
        withContext { context ->
            val candidate =
                CandidateForm().apply {
                    style = 0x0080 // CFS_EXCLUDE
                    point = POINT(rect.x, rect.y + rect.height)
                    area =
                        RECT().apply {
                            left = rect.x
                            top = rect.y
                            right = rect.x + rect.width
                            bottom = rect.y + rect.height
                        }
                }
            imm.ImmSetCandidateWindow(context, candidate)
            val composition =
                CompositionForm().apply {
                    style = 0x0002 // CFS_POINT
                    point = POINT(rect.x, rect.y)
                }
            imm.ImmSetCompositionWindow(context, composition)
        }
    }

    fun cancel() {
        if (closed || !composing) return
        withContext { imm.ImmNotifyIME(it, 0x0015, 0x0004, 0) } // NI_COMPOSITIONSTR, CPS_CANCEL
        if (composing) onText("", "")
        composing = false
    }

    override fun close() {
        if (closed) return
        cancel()
        user32.SetWindowLongPtr(hwnd, -4, previous)
        closed = true
    }

    private inline fun withContext(block: (Pointer) -> Unit) {
        val context = imm.ImmGetContext(hwnd) ?: return
        try {
            block(context)
        } finally {
            imm.ImmReleaseContext(hwnd, context)
        }
    }

    private fun readString(context: Pointer, kind: Int): String {
        val bytes = imm.ImmGetCompositionStringW(context, kind, null, 0)
        if (bytes <= 0) return ""
        Memory(bytes.toLong()).use { buffer ->
            val copied = imm.ImmGetCompositionStringW(context, kind, buffer, bytes)
            check(copied >= 0) { "ImmGetCompositionStringW failed: $copied" }
            return String(buffer.getByteArray(0, copied), Charsets.UTF_16LE)
        }
    }

    interface Imm32 : StdCallLibrary {
        fun ImmGetContext(hwnd: HWND): Pointer?

        fun ImmReleaseContext(hwnd: HWND, context: Pointer): Boolean

        fun ImmGetCompositionStringW(context: Pointer, index: Int, buffer: Pointer?, size: Int): Int

        fun ImmSetCandidateWindow(context: Pointer, form: CandidateForm): Boolean

        fun ImmSetCompositionWindow(context: Pointer, form: CompositionForm): Boolean

        fun ImmNotifyIME(context: Pointer, action: Int, index: Int, value: Int): Boolean
    }

    @Structure.FieldOrder("index", "style", "point", "area")
    class CandidateForm : Structure() {
        @JvmField var index = 0
        @JvmField var style = 0
        @JvmField var point = POINT()
        @JvmField var area = RECT()
    }

    @Structure.FieldOrder("style", "point", "area")
    class CompositionForm : Structure() {
        @JvmField var style = 0
        @JvmField var point = POINT()
        @JvmField var area = RECT()
    }
}
