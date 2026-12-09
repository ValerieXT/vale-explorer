package com.vale.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private class FabAction(
    val icon: ImageVector, val label: String, val enabled: Boolean,
    val danger: Boolean = false, val why: String? = null, val run: () -> Unit,
)

// Tiga busur seperempat lingkaran di kiri atas tombol, 3 aksi per busur; yang paling sering dipakai paling dekat.
private const val PER_RING = 3
private val RADII = listOf(120.dp, 202.dp, 284.dp)

/** Tombol (+) melayang: membuka menu aksi yang menyebar melingkar di sekitarnya. */
@Composable
fun BoxScope.FabMenu(s: AppState, t: Tab) {
    val p = pal
    val hap = LocalHapticFeedback.current
    val open = s.fabOpen
    val sel = t.selected.isNotEmpty()
    val needSel = "Tekan lama file untuk memilihnya dulu"
    val close = { s.fabOpen = false }

    val actions = listOf(
        FabAction(Icons.Rounded.CreateNewFolder, "Folder", true) { s.askNew(t, true) },
        FabAction(Icons.Rounded.ContentPaste, "Tempel", s.clip != null, why = "Belum ada yang disalin") { s.paste(t) },
        FabAction(Icons.Rounded.ContentCopy, "Salin", sel, why = needSel) { s.cut(t, move = false) },
        FabAction(Icons.Rounded.ContentCut, "Pindah", sel, why = needSel) { s.cut(t, move = true) },
        FabAction(Icons.Rounded.SwapVert, "Urutkan", true) { s.sortOpen = true },
        FabAction(Icons.Rounded.NoteAdd, "File", true) { s.askNew(t, false) },
        FabAction(Icons.Rounded.SelectAll, "Semua", true) { s.selectAll(t) },
        if (s.inTrash(t)) FabAction(Icons.Rounded.RestoreFromTrash, "Pulihkan", sel, why = needSel) { s.restore(t) }
        else FabAction(Icons.Rounded.DeleteOutline, "Sampah", sel, why = needSel) { s.trash(t) },
        FabAction(Icons.Rounded.DeleteForever, "Hapus", sel, danger = true, why = needSel) { s.askDelete(t) },
    )

    // Satu pegas per item, dimulai bergiliran: buka dari dalam ke luar, tutup dari luar ke dalam.
    val anims = remember { List(actions.size) { Animatable(0f) } }
    actions.indices.forEach { i ->
        LaunchedEffect(open) {
            delay(if (open) i * 18L else (actions.lastIndex - i) * 10L)
            anims[i].animateTo(
                if (open) 1f else 0f,
                if (open) spring(dampingRatio = 0.72f, stiffness = 420f) else spring(dampingRatio = 1f, stiffness = 900f),
            )
        }
    }
    val spin by animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "fab")
    val scrim by animateFloatAsState(if (open) 1f else 0f, tween(if (open) 220 else 160), label = "scrim")
    BackHandler(enabled = open) { close() }

    if (scrim > 0.01f) Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f * scrim))
            .clickable(remember { MutableInteractionSource() }, null) { close() },
    )

    val visible = open || anims.any { it.value > 0.001f }
    if (visible) actions.forEachIndexed { i, a ->
        val r = RADII[i / PER_RING]
        // Sudut 180° (kiri) sampai 270° (atas), sedikit masuk dari tepi supaya label tidak terpotong.
        val deg = 186.0 + 39.0 * (i % PER_RING)
        val rad = Math.toRadians(deg)
        val v = anims[i].value
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 4.dp).width(76.dp)
                .offset {
                    val d = r.toPx() * v
                    IntOffset((cos(rad) * d).roundToInt(), (sin(rad) * d).roundToInt())
                }
                .graphicsLayer { val sc = 0.4f + 0.6f * v; scaleX = sc; scaleY = sc; alpha = v.coerceIn(0f, 1f) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val tint = when { !a.enabled -> p.ink3; a.danger -> p.bad; else -> p.ink }
            Box(
                Modifier.size(50.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(if (p == DarkPal) Color(0xFF2E2E33) else p.surface)
                    .press {
                        if (!a.enabled) { s.toast(a.why ?: "Belum bisa dipakai"); return@press }
                        hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        close(); a.run()
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(a.icon, a.label, tint = tint, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.height(4.dp))
            Text(
                a.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1,
                color = Color.White, modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }

    Box(
        Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 20.dp).size(56.dp)
            .shadow(8.dp, CircleShape).clip(CircleShape).background(p.accent)
            .press {
                hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                s.fabOpen = !open
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Add, if (open) "Tutup menu" else "Buka menu", tint = p.onAccent,
            modifier = Modifier.size(28.dp).graphicsLayer { rotationZ = 135f * spin },
        )
    }
}
