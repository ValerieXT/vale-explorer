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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private class FabAction(
    val icon: ImageVector, val label: String, val enabled: Boolean,
    val danger: Boolean = false, val why: String? = null, val run: () -> Unit,
)

/**
 * Tombol (+) melayang: membuka panel 3×3 yang tumbuh dari tombol itu sendiri.
 * Lebar ubin tetap dan label satu baris, jadi tetap rapi di layar sempit atau ukuran huruf besar.
 */
@Composable
fun BoxScope.FabMenu(s: AppState, t: Tab) {
    val p = pal
    val hap = LocalHapticFeedback.current
    val open = s.fabOpen
    val sel = t.selected.isNotEmpty()
    val needSel = "Tekan lama file untuk memilihnya dulu"
    val real = !Catalog.isCat(t.path)
    val needDir = "Buka folder biasa untuk menempel atau membuat file"
    val close = { s.fabOpen = false }

    // Baris atas ke bawah; baris paling bawah (paling dekat ibu jari) berisi aksi yang paling sering.
    val actions = listOf(
        FabAction(Icons.Rounded.SelectAll, "Pilih semua", true) { s.selectAll(t) },
        if (s.inTrash(t)) FabAction(Icons.Rounded.RestoreFromTrash, "Pulihkan", sel, why = needSel) { s.restore(t) }
        else FabAction(Icons.Rounded.DeleteOutline, "Sampah", sel, why = needSel) { s.trash(t) },
        FabAction(Icons.Rounded.DeleteForever, "Hapus", sel, danger = true, why = needSel) { s.askRemove(t) },
        FabAction(Icons.Rounded.ContentCut, "Pindah", sel, why = needSel) { s.cut(t, move = true) },
        FabAction(Icons.Rounded.SwapVert, "Urutkan", true) { s.sortOpen = true },
        FabAction(Icons.Rounded.NoteAdd, "File baru", real, why = needDir) { s.askNew(t, false) },
        FabAction(Icons.Rounded.ContentCopy, "Salin", sel, why = needSel) { s.cut(t, move = false) },
        FabAction(Icons.Rounded.ContentPaste, "Tempel", s.clip != null && real, why = if (real) "Belum ada yang disalin" else needDir) { s.paste(t) },
        FabAction(Icons.Rounded.CreateNewFolder, "Folder baru", real, why = needDir) { s.askNew(t, true) },
    )

    val panel by animateFloatAsState(
        if (open) 1f else 0f,
        if (open) spring(dampingRatio = 0.78f, stiffness = 520f) else spring(dampingRatio = 1f, stiffness = 900f),
        label = "panel",
    )
    // Ubin muncul bergiliran dari baris terdekat ke tombol, ke atas.
    val tiles = remember { List(actions.size) { Animatable(0f) } }
    actions.indices.forEach { i ->
        LaunchedEffect(open) {
            val fromFab = actions.lastIndex - i
            if (open) delay(40L + fromFab * 22L)
            tiles[i].animateTo(if (open) 1f else 0f, if (open) spring(dampingRatio = 0.75f, stiffness = 500f) else tween(90))
        }
    }
    val spin by animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "fab")
    BackHandler(enabled = open) { close() }

    if (panel > 0.01f) Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f * panel.coerceIn(0f, 1f)))
            .clickable(remember { MutableInteractionSource() }, null) { close() },
    )

    if (panel > 0.01f) Column(
        Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 88.dp)
            .graphicsLayer {
                val sc = 0.55f + 0.45f * panel
                scaleX = sc; scaleY = sc; alpha = panel.coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(0.92f, 1f) // tumbuh dari arah tombol (+)
            }
            .shadow(20.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(p.surface)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        actions.chunked(3).forEachIndexed { r, row ->
            Row {
                row.forEachIndexed { c, a ->
                    val v = tiles[r * 3 + c].value
                    Tile(a, Modifier.graphicsLayer { alpha = v.coerceIn(0f, 1f); translationY = (1f - v) * 14.dp.toPx() }) {
                        if (!a.enabled) { s.toast(a.why ?: "Belum bisa dipakai"); return@Tile }
                        hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        close(); a.run()
                    }
                }
            }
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

@Composable
private fun Tile(a: FabAction, modifier: Modifier, onClick: () -> Unit) {
    val p = pal
    val tint = when { !a.enabled -> p.ink3; a.danger -> p.bad; else -> p.ink }
    Column(
        modifier.width(88.dp).clip(RoundedCornerShape(16.dp)).press(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (a.danger && a.enabled) p.bad.copy(alpha = 0.12f) else p.surface2),
            contentAlignment = Alignment.Center,
        ) { Icon(a.icon, null, tint = tint, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.height(6.dp))
        Text(
            a.label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (a.enabled) p.ink2 else p.ink3,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
