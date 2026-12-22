package id.sch.man3merangin.ujian.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import id.sch.man3merangin.ujian.ui.theme.Space
import id.sch.man3merangin.ujian.ui.theme.TapTarget
import kotlin.math.roundToInt

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 5f
private const val STEP = 1.5f

/**
 * Full-screen question image with pinch, double-tap and button zoom. Drawn inside the exam window
 * on purpose, like the other exam dialogs: a Dialog window would take window focus from the exam
 * (logged as a NOTIFICATION_PANEL violation) and would not carry the exam window's FLAG_SECURE.
 */
@Composable
fun ImageViewer(image: ImageBitmap, title: String, onClose: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }

    // keeps the zoomed image covering the screen edge to edge, never panned out of view
    fun clamp(o: Offset, z: Float): Offset {
        val maxX = box.width * (z - 1) / 2
        val maxY = box.height * (z - 1) / 2
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    fun zoomTo(z: Float) {
        zoom = z.coerceIn(MIN_ZOOM, MAX_ZOOM)
        offset = clamp(offset, zoom)
    }

    BackHandler(onBack = onClose)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .semantics { paneTitle = title }
    ) {
        Image(
            bitmap = image,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { box = it }
                .semantics { stateDescription = "Perbesaran ${(zoom * 100).roundToInt()}%" }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        zoom = (zoom * gestureZoom).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        offset = clamp(offset + pan, zoom)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { zoomTo(if (zoom > MIN_ZOOM) MIN_ZOOM else 2.5f) })
                }
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = offset.x
                    translationY = offset.y
                }
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(Space.m),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // single-pointer alternatives to pinching
            FilledTonalIconButton(onClick = { zoomTo(zoom / STEP) }, enabled = zoom > MIN_ZOOM, modifier = Modifier.size(TapTarget)) {
                Icon(Icons.Default.ZoomOut, contentDescription = "Perkecil")
            }
            FilledTonalIconButton(onClick = { zoomTo(zoom * STEP) }, enabled = zoom < MAX_ZOOM, modifier = Modifier.size(TapTarget)) {
                Icon(Icons.Default.ZoomIn, contentDescription = "Perbesar")
            }
            FilledTonalButton(onClick = onClose, modifier = Modifier.heightIn(min = TapTarget)) {
                Icon(Icons.Default.Close, contentDescription = null)
                Text("Tutup")
            }
        }
    }
}
