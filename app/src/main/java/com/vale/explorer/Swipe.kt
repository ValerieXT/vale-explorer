package com.vale.explorer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Tarik popup ke bawah lalu lepas untuk menutup, seperti lembar di iOS.
 * Popup mengikuti jari 1:1; ke atas diberi hambatan. Saat dilepas, popup menutup bila sudah ditarik
 * cukup jauh atau dilempar cepat (kecepatan jari diteruskan ke pegas), selain itu memantul kembali.
 * Area yang bisa digulir di dalam popup tetap menggulir karena gesernya dikonsumsi lebih dulu.
 */
@Composable
fun Modifier.swipeDown(onDismiss: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val y = remember { Animatable(0f) }
    val d = LocalDensity.current
    val screen = with(d) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val far = with(d) { 120.dp.toPx() }
    val fling = with(d) { 900.dp.toPx() }
    val state = rememberDraggableState { delta ->
        scope.launch { y.snapTo(y.value + if (y.value + delta < 0f) delta * 0.2f else delta) }
    }
    // draggable harus di luar graphicsLayer: kalau di dalamnya, posisi jari diukur di ruang yang ikut bergeser
    // sehingga selisih geser selalu nol dan popup tidak bisa ditarik.
    return this
        .draggable(
            state, Orientation.Vertical,
            onDragStopped = { v ->
                if (y.value > far || (v > fling && y.value > 0f)) {
                    var gone = false
                    y.animateTo(screen, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), initialVelocity = maxOf(v, fling)) {
                        if (!gone && value > screen * 0.5f) { gone = true; onDismiss() }
                    }
                    if (!gone) onDismiss()
                } else {
                    y.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow), initialVelocity = v)
                }
            },
        )
        .graphicsLayer {
            val t = (y.value / screen).coerceIn(0f, 1f)
            translationY = y.value
            scaleX = 1f - t * 0.06f
            scaleY = scaleX
        }
}
