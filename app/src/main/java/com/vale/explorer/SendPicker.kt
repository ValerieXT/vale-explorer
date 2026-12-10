package com.vale.explorer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class PickTab(val label: String, val icon: ImageVector) {
    RECENT("Terbaru", Icons.Rounded.History), APPS("Aplikasi", Icons.Rounded.Apps), PHOTO("Foto", Icons.Rounded.Photo),
    VIDEO("Video", Icons.Rounded.Movie), MUSIC("Musik", Icons.Rounded.MusicNote), DOC("Dokumen", Icons.Rounded.Description),
    APK("APK", Icons.Rounded.Android), ARCHIVE("Arsip", Icons.Rounded.FolderZip), FILES("File", Icons.Rounded.Folder),
}

private fun tint(t: PickTab, p: Pal) = when (t) {
    PickTab.RECENT -> p.accent; PickTab.APPS -> p.video; PickTab.PHOTO -> p.photo; PickTab.VIDEO -> p.video
    PickTab.MUSIC -> p.audio; PickTab.DOC -> p.accent; PickTab.APK -> p.ok; PickTab.ARCHIVE -> p.warn; PickTab.FILES -> p.ink2
}

/** Pilih apa yang dikirim, langsung dari isi Vale Explorer: campuran file, folder, dan aplikasi dari semua tab. */
@Composable
fun SendPicker(s: AppState) {
    val p = pal
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf<PickTab?>(null) }
    val files = remember { mutableStateMapOf<String, FItem>() }
    val apps = remember { mutableStateMapOf<String, AppInfo>() }
    val ix by produceState<Catalog.Index?>(Catalog.last) { value = Catalog.get(maxAgeMs = 300_000) }
    val allApps by produceState<List<AppInfo>?>(null) { value = withContext(Dispatchers.IO) { Apps.list(ctx).filter { !it.system } } }
    val toggleF = { f: FItem -> if (files.remove(f.path) == null) files[f.path] = f }
    val toggleA = { a: AppInfo -> if (apps.remove(a.pkg) == null) apps[a.pkg] = a }

    SubScreen(tab?.label ?: "Pilih File", { if (tab != null) tab = null else s.pickOpen = false }) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    tab,
                    transitionSpec = {
                        val fwd = targetState != null
                        (androidx.compose.animation.slideInHorizontally(navSpring) { w -> if (fwd) w / 3 else -w / 3 } + fadeIn(tween(200))) togetherWith
                            (androidx.compose.animation.slideOutHorizontally(navSpring) { w -> if (fwd) -w / 4 else w / 4 } + fadeOut(tween(140)))
                    },
                    label = "pick",
                ) { t ->
                    val idx = ix
                    when (t) {
                        null -> PickCategories(idx, allApps, files, apps) { tab = it }
                        PickTab.APPS -> AppGrid(allApps, apps, toggleA)
                        PickTab.FILES -> FolderPick(files, toggleF)
                        else -> if (idx == null) Spinner() else {
                            val list = remember(idx, t) {
                                when (t) {
                                    PickTab.RECENT -> idx.files.sortedByDescending { it.modified }.take(400)
                                    PickTab.PHOTO -> Catalog.items(idx, Cat.IMAGE).sortedByDescending { it.modified }
                                    PickTab.VIDEO -> Catalog.items(idx, Cat.VIDEO).sortedByDescending { it.modified }
                                    PickTab.MUSIC -> Catalog.items(idx, Cat.AUDIO).sortedBy { it.name.lowercase() }
                                    PickTab.DOC -> Catalog.items(idx, Cat.DOC).sortedByDescending { it.modified }
                                    PickTab.APK -> Catalog.items(idx, Cat.APK).sortedByDescending { it.modified }
                                    else -> Catalog.items(idx, Cat.ARCHIVE).sortedByDescending { it.modified }
                                }
                            }
                            if (list.isEmpty()) Empty("Belum ada file di sini")
                            else if (t == PickTab.PHOTO || t == PickTab.VIDEO) MediaGrid(list, files, toggleF)
                            else FileListPick(list, files, toggleF)
                        }
                    }
                }
            }
            // Bilah bawah: ringkasan pilihan dan Berikutnya.
            val count = files.size + apps.size
            val bytes = files.values.sumOf { it.size } + apps.values.sumOf { it.size }
            Column(Modifier.fillMaxWidth().background(p.surface)) {
                HorizontalDivider(color = p.line, thickness = 0.5.dp)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (count == 0) "Belum ada yang dipilih" else "$count dipilih", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.ink)
                        if (count > 0) Text(Fs.size(bytes), fontSize = 12.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"))
                    }
                    Btn("Berikutnya", primary = count > 0) {
                        if (count > 0) { s.pickOpen = false; s.sendSelection(files.values.toList(), apps.values.toList()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Check(on: Boolean, modifier: Modifier = Modifier) {
    val p = pal
    val k by animateFloatAsState(if (on) 1f else 0f, spring(0.55f, 600f), label = "check")
    Box(
        modifier.size(22.dp).clip(CircleShape).background(if (on) p.accent else Color.Black.copy(alpha = 0.25f))
            .border(1.5.dp, if (on) p.accent else Color.White.copy(alpha = 0.9f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(14.dp).graphicsLayer { scaleX = k; scaleY = k }) }
}

@Composable
private fun MediaGrid(list: List<FItem>, sel: Map<String, FItem>, toggle: (FItem) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp, 4.dp, 4.dp, 24.dp)) {
        items(list, key = { it.path }, contentType = { 0 }) { f ->
            val on = sel.containsKey(f.path)
            val img by produceState<ImageBitmap?>(Thumbs.peek(f.path)?.asImageBitmap(), f.path) {
                if (value == null) value = withContext(thumbIo) { Thumbs.load(f) }?.asImageBitmap()
            }
            val shrink by animateFloatAsState(if (on) 0.9f else 1f, spring(0.7f, 600f), label = "shrink")
            Box(Modifier.padding(2.dp).aspectRatio(1f).press { toggle(f) }) {
                Box(Modifier.fillMaxSize().graphicsLayer { scaleX = shrink; scaleY = shrink }.clip(RoundedCornerShape(8.dp)).background(pal.surface2)) {
                    img?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    if (f.kind == Kind.VIDEO) Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(18.dp))
                }
                Check(on, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
    }
}

@Composable
private fun FileListPick(list: List<FItem>, sel: Map<String, FItem>, toggle: (FItem) -> Unit) {
    val p = pal
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(list, key = { it.path }, contentType = { 0 }) { f ->
            val on = sel.containsKey(f.path)
            Row(Modifier.fillMaxWidth().rowPress(on) { toggle(f) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FileIcon(f)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    RawText(f.name, fontSize = 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    RawText("${Fs.size(f.size)} · ${Fs.date(f.modified)}", fontSize = 12.sp, color = p.ink3, maxLines = 1)
                }
                CheckDot(on)
            }
        }
    }
}

@Composable
private fun AppGrid(list: List<AppInfo>?, sel: Map<String, AppInfo>, toggle: (AppInfo) -> Unit) {
    val p = pal
    val ctx = LocalContext.current
    if (list == null) return Spinner()
    LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 24.dp)) {
        items(list, key = { it.pkg }, contentType = { 0 }) { a ->
            val on = sel.containsKey(a.pkg)
            val icon by produceState<ImageBitmap?>(null, a.pkg) { value = withContext(Dispatchers.IO) { Apps.icon(ctx, a.pkg) } }
            val shrink by animateFloatAsState(if (on) 0.88f else 1f, spring(0.6f, 600f), label = "app")
            Column(Modifier.clip(RoundedCornerShape(14.dp)).press { toggle(a) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(60.dp)) {
                    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = shrink; scaleY = shrink }, contentAlignment = Alignment.Center) {
                        val b = icon
                        if (b != null) Image(b, null, Modifier.size(56.dp)) else Icon(Icons.Rounded.Android, null, tint = p.ok, modifier = Modifier.size(32.dp))
                    }
                    Check(on, Modifier.align(Alignment.TopEnd))
                }
                RawText(a.label, fontSize = 12.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp))
                Text(Fs.size(a.size), fontSize = 11.sp, color = p.ink3)
            }
        }
    }
}

/** Jelajah folder di dalam pemilih: ketuk folder untuk masuk, ketuk lingkaran untuk memilih file atau seluruh folder. */
@Composable
private fun FolderPick(sel: Map<String, FItem>, toggle: (FItem) -> Unit) {
    val p = pal
    var dir by remember { mutableStateOf(Fs.home) }
    val list by produceState<List<FItem>?>(null, dir) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching { Fs.list(dir).first }.getOrDefault(emptyList()).filterNot { it.hidden }
                .sortedWith(compareByDescending<FItem> { it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dir != Fs.home) IconBtn(Icons.Rounded.ArrowBackIosNew, "Folder atas", size = 18) { dir = Fs.parent(dir) ?: Fs.home }
            RawText(dir.removePrefix(Fs.home).ifEmpty { "/" }.let { tr("Internal") + it }, fontSize = 12.sp, color = p.ink2, fontFamily = FontFamily.Monospace,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
        }
        val l = list
        if (l == null) Spinner()
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(l, key = { _, f -> f.path }) { _, f ->
                val on = sel.containsKey(f.path)
                Row(
                    Modifier.fillMaxWidth().rowPress(on) { if (f.isDir) dir = f.path else toggle(f) }.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FileIcon(f)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        RawText(f.name, fontSize = 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        RawText(if (f.isDir) Fs.date(f.modified) else "${Fs.size(f.size)} · ${Fs.date(f.modified)}", fontSize = 12.sp, color = p.ink3, maxLines = 1)
                    }
                    Box(Modifier.clip(CircleShape).rowPress { toggle(f) }.padding(8.dp)) { CheckDot(on) }
                }
            }
        }
    }
}

/** Halaman pertama Pilih File: kisi kategori seperti Kategori di Beranda, dengan jumlah isi dan jumlah yang sudah dipilih. */
@Composable
private fun PickCategories(ix: Catalog.Index?, apps: List<AppInfo>?, selFiles: Map<String, FItem>, selApps: Map<String, AppInfo>, onOpen: (PickTab) -> Unit) {
    val p = pal
    val counts = remember(ix) { ix?.let { Catalog.counts(it) } }
    fun sub(t: PickTab): String = when (t) {
        PickTab.RECENT -> "File terakhir"
        PickTab.APPS -> apps?.let { "${it.size} aplikasi" } ?: "…"
        PickTab.FILES -> "Jelajahi folder"
        else -> counts?.let { m ->
            val c = when (t) { PickTab.PHOTO -> Cat.IMAGE; PickTab.VIDEO -> Cat.VIDEO; PickTab.MUSIC -> Cat.AUDIO; PickTab.DOC -> Cat.DOC; PickTab.APK -> Cat.APK; else -> Cat.ARCHIVE }
            val n = m[c] ?: 0
            if (n == 0) "Kosong" else "${String.format(I18n.locale, "%,d", n)} ${c.unit}"
        } ?: "…"
    }
    val picked = { t: PickTab ->
        when (t) {
            PickTab.APPS -> selApps.size
            PickTab.PHOTO -> selFiles.values.count { it.kind == Kind.IMAGE }
            PickTab.VIDEO -> selFiles.values.count { it.kind == Kind.VIDEO }
            PickTab.MUSIC -> selFiles.values.count { it.kind == Kind.AUDIO }
            PickTab.APK -> selFiles.values.count { it.kind == Kind.APK }
            else -> 0
        }
    }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface).padding(vertical = 18.dp, horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                PickTab.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { t ->
                            val c = tint(t, p)
                            val n = picked(t)
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).press { onOpen(t) }.padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.size(68.dp)) {
                                    Box(Modifier.fillMaxSize().clip(CircleShape).background(c.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                        Icon(t.icon, null, tint = c, modifier = Modifier.size(30.dp))
                                    }
                                    // Lencana jumlah yang sudah dipilih di kategori ini.
                                    androidx.compose.animation.AnimatedVisibility(
                                        n > 0, Modifier.align(Alignment.TopEnd),
                                        enter = androidx.compose.animation.scaleIn(spring(0.55f, 500f), 0.6f) + fadeIn(), exit = androidx.compose.animation.scaleOut(targetScale = 0.6f) + fadeOut(),
                                    ) {
                                        Box(Modifier.clip(CircleShape).background(p.accent).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                            Text("$n", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                Text(t.label, fontSize = 15.sp, color = p.ink, modifier = Modifier.padding(top = 10.dp), maxLines = 1)
                                Text(sub(t), fontSize = 12.sp, color = p.ink3, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}