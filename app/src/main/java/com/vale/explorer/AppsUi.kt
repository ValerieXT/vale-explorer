package com.vale.explorer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Aplikasi terpasang: pilih lalu kirim APK-nya ke HP lain (Quick Share, Bluetooth, dll.) atau simpan. */
@Composable
fun AppsScreen(s: AppState) {
    val p = pal
    val ctx = LocalContext.current
    var system by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val picked = remember { mutableStateMapOf<String, AppInfo>() }
    val all by produceState<List<AppInfo>?>(null) { value = withContext(Dispatchers.IO) { Apps.list(ctx) } }
    val shown = remember(all, system, q) {
        all?.filter { it.system == system && (q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true)) }
    }
    SubScreen("Aplikasi", { s.appsOpen = false }) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(40.dp).clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = p.ink3, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Cari aplikasi", color = p.ink3, fontSize = 15.sp)
                    BasicTextField(q, { q = it }, singleLine = true, textStyle = TextStyle(color = p.ink, fontSize = 15.sp),
                        cursorBrush = SolidColor(p.accent), modifier = Modifier.fillMaxWidth())
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(shown?.let { "${it.size} aplikasi" } ?: "Memuat…", fontSize = 13.sp, color = p.ink2, modifier = Modifier.weight(1f))
                Segmented(listOf("Pengguna", "Sistem"), if (system) 1 else 0, Modifier.width(184.dp)) { system = it == 1 }
            }
            Box(Modifier.weight(1f)) {
                val list = shown
                if (list == null) Spinner()
                else {
                    val state = rememberLazyListState()
                    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(list, key = { it.pkg }, contentType = { 0 }) { a -> AppRow(a, picked.containsKey(a.pkg)) { if (picked.remove(a.pkg) == null) picked[a.pkg] = a } }
                    }
                }
            }
            AnimatedVisibility(picked.isNotEmpty(), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                Column(Modifier.fillMaxWidth().background(p.surface)) {
                    HorizontalDivider(color = p.line, thickness = 0.5.dp)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("${picked.size} dipilih", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.ink)
                            Text(Fs.size(picked.values.sumOf { it.size }), fontSize = 12.sp, color = p.ink3)
                        }
                        IconBtn(androidx.compose.material.icons.Icons.Rounded.SaveAlt, "Simpan") { s.saveApps(picked.values.toList()); picked.clear() }
                        IconBtn(androidx.compose.material.icons.Icons.Rounded.Share, "Bagikan (Quick Share)") { s.shareApps(picked.values.toList()) }
                        Btn("Kirim File") { s.sendApps(picked.values.toList()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(a: AppInfo, on: Boolean, onClick: () -> Unit) {
    val p = pal
    val ctx = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, a.pkg) { value = withContext(Dispatchers.IO) { Apps.icon(ctx, a.pkg) } }
    Row(
        Modifier.fillMaxWidth().rowPress(on, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            val b = icon
            if (b != null) Image(b, null, Modifier.size(44.dp))
            else Icon(Icons.Rounded.Android, null, tint = p.ok, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            RawText(a.label, fontSize = 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RawText(
                listOfNotNull(a.version.takeIf { it.isNotEmpty() }, Fs.size(a.size), if (a.split) "${a.apks.size} bagian" else null).joinToString(" · "),
                fontSize = 12.sp, color = p.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        CheckDot(on)
    }
}
