package dev.bchan.composemc.internal.input

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import org.lwjgl.glfw.GLFW

/** Supplies the platform hook Compose expects without introducing another editing model. */
internal class GlfwClipboardManager(private val window: () -> Long) : ClipboardManager {
    override fun getText(): AnnotatedString? =
        GLFW.glfwGetClipboardString(window())?.let(::AnnotatedString)

    override fun setText(annotatedString: AnnotatedString) {
        GLFW.glfwSetClipboardString(window(), annotatedString.text)
    }

    override fun hasText(): Boolean = !GLFW.glfwGetClipboardString(window()).isNullOrEmpty()
}

/** Modern Compose clipboard API backed by the Minecraft GLFW window. */
@OptIn(ExperimentalComposeUiApi::class)
internal class GlfwClipboard(private val window: () -> Long) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? =
        GLFW.glfwGetClipboardString(window())?.let { ClipEntry(StringSelection(it)) }

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val native = clipEntry?.nativeClipEntry as? Transferable
        val text =
            native
                ?.takeIf { it.isDataFlavorSupported(DataFlavor.stringFlavor) }
                ?.getTransferData(DataFlavor.stringFlavor) as? String
        GLFW.glfwSetClipboardString(window(), text ?: "")
    }

    override val nativeClipboard: Any
        get() = window()
}
