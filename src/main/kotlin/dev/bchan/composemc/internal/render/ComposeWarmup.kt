@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package dev.bchan.composemc.internal.render

import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.foundation.gestures.draggable2D
import androidx.compose.foundation.gestures.rememberDraggable2DState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.minecraft.client.MinecraftClient
import dev.bchan.composemc.ComposeFonts
import dev.bchan.composemc.RuntimePlatform
import dev.bchan.composemc.internal.input.WindowsImeBridge
import dev.bchan.composemc.internal.platform.RuntimePlatformDetector

/** Initialize common widget classes and fonts once after the loading overlay closes. */
internal object ComposeWarmup {
    private var complete = false

    /** Returns true when this call did the (one-time) work. */
    fun run(client: MinecraftClient): Boolean {
        if (complete) return false
        complete = true
        if (RuntimePlatformDetector.currentProfile().runtime == RuntimePlatform.WINDOWS)
            WindowsImeBridge.preload()
        ComposeSceneHost({ client }) {
                MaterialTheme(
                    typography = Typography(defaultFontFamily = ComposeFonts.defaultFamily)
                ) {
                    Column(Modifier.fillMaxSize().draggable2D(rememberDraggable2DState {})) {
                        // Warm up pointer input and click feedback in the disposable scene.
                        Box(Modifier.size(8.dp).clickable {})
                        listOf(
                                FontWeight.Normal,
                                FontWeight.Medium,
                                FontWeight.SemiBold,
                                FontWeight.Bold,
                            )
                            .forEach { weight ->
                                BasicText(
                                    "Aa012345",
                                    style =
                                        TextStyle(
                                            fontFamily = ComposeFonts.defaultFamily,
                                            fontWeight = weight,
                                            fontSize = 11.sp,
                                        ),
                                )
                            }
                        BasicTextField(
                            "",
                            onValueChange = {},
                            textStyle = TextStyle(fontFamily = ComposeFonts.defaultFamily),
                        )
                        TextButton(onClick = {}) { BasicText("Button") }
                        Slider(0.5f, onValueChange = {})
                        LazyColumn(Modifier.height(40.dp)) { items(2) { BasicText("Row $it") } }
                    }
                }
            }
            .use { host ->
                host.ensure(ComposeHostBounds(0, 0, 256, 256))
                Snapshot.sendApplyNotifications()
                host.target?.let { target ->
                    target.render()
                    target.pointer(PointerEventType.Move, 4f, 4f, 0)
                    target.pointer(PointerEventType.Press, 4f, 4f, 1, 0)
                    target.pointer(PointerEventType.Release, 4f, 4f, 0, 0)
                    target.render()
                }
            }
        return true
    }
}
