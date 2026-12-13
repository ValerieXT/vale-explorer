@file:OptIn(ExperimentalMaterial3Api::class)

package com.vale.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val thumbIo = Dispatchers.IO.limitedParallelism(4)

@Composable
fun ExplorerApp(s: AppState) {
    val p = pal
    // Layar di belakang popup pratinjau diburamkan (Android 12+; versi lama cukup digelapkan).
    val blur by androidx.compose.animation.core.animateDpAsState(if (s.preview != null) 18.dp else 0.dp, tween(220), label = "blur")
    Box(Modifier.fillMaxSize().background(p.bg)) {
        Column(Modifier.fillMaxSize().blur(blur).windowInsetsPadding(WindowInsets.safeDrawing)) {
            TabStrip(s)
            val t = s.tab
            key(t.id) { TabPage(s, t) }
        }
        AnimatedVisibility(
            s.settingsOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { SettingsScreen(s) }
        AnimatedVisibility(
            s.cleanerOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { CleanerScreen(s) }
        AnimatedVisibility(
            s.analysisOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { AnalysisScreen(s) }
        AnimatedVisibility(
            s.dupImagesOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { DupImagesScreen(s) }
        AnimatedVisibility(
            s.appsOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { AppsScreen(s) }

        val beamReq = s.beam
        val lastBeam = remember { mutableStateOf<BeamReq?>(null) }
        if (beamReq != null) lastBeam.value = beamReq
        AnimatedVisibility(
            beamReq != null,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { lastBeam.value?.let { BeamScreen(s, it) } }
        // Di atas layar Kirim/Terima: tombol + di chat membuka pemilih file.
        AnimatedVisibility(
            s.pickOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { SendPicker(s) }
        AnimatedVisibility(
            s.aboutOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { AboutScreen(s) }
        AnimatedVisibility(
            s.adbSetupOpen,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { AdbSetupScreen(s) }
        // Penjelajah arsip di bawah penampil: file yang dibuka dari dalam arsip tampil di atasnya.
        val arc = s.archive
        val lastArc = remember { mutableStateOf<FItem?>(null) }
        if (arc != null) lastArc.value = arc
        AnimatedVisibility(
            arc != null,
            enter = slideInHorizontally(navSpring) { it } + fadeIn(tween(160)),
            exit = slideOutHorizontally(navSpring) { it } + fadeOut(tween(160)),
        ) { lastArc.value?.let { ArchiveViewer(s, it) } }

        // Pratinjau item terpilih; penampil penuh (tombol Buka) tampil di atasnya.
        val pv = s.preview
        val lastPv = remember { mutableStateOf<SelPreview?>(null) }
        if (pv != null) lastPv.value = pv
        AnimatedVisibility(
            pv != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160)),
        ) { lastPv.value?.let { SelectionPreview(s, it) } }

        val v = s.viewer
        val last = remember { mutableStateOf<FItem?>(null) }
        if (v != null) last.value = v
        AnimatedVisibility(
            v != null,
            enter = slideInVertically(navSpring) { it / 8 } + fadeIn(tween(180)),
            exit = slideOutVertically(navSpring) { it / 8 } + fadeOut(tween(140)),
        ) { last.value?.let { TextViewer(s, it) } }

        // Penampil bawaan: foto, video/audio, PDF. Masuk dari bawah, keluar ke bawah.
        val med = s.openMedia
        val lastMed = remember { mutableStateOf<MediaOpen?>(null) }
        if (med != null) lastMed.value = med
        AnimatedVisibility(
            med != null,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.96f),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.96f),
        ) {
            lastMed.value?.let { m -> if (m.kind == Kind.IMAGE) PhotoViewer(s, m) else MediaPlayerScreen(s, m) }
        }
        val pdf = s.pdf
        val lastPdf = remember { mutableStateOf<FItem?>(null) }
        if (pdf != null) lastPdf.value = pdf
        AnimatedVisibility(
            pdf != null,
            enter = slideInVertically(navSpring) { it / 8 } + fadeIn(tween(180)),
            exit = slideOutVertically(navSpring) { it / 8 } + fadeOut(tween(140)),
        ) { lastPdf.value?.let { PdfViewer(s, it) } }

        Dialogs(s)
        TaskLayer()

        AnimatedVisibility(
            s.busy != null,
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 88.dp),
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.96f),
        ) {
            val label = remember { mutableStateOf("") }
            s.busy?.let { label.value = it }
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(p.ink).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), color = p.bg, strokeWidth = 2.dp, trackColor = Color.Transparent)
                Spacer(Modifier.width(10.dp))
                Text(label.value, color = p.bg, fontSize = 14.sp)
            }
        }
    }
}

// ---------------- tab ----------------

@Composable
private fun TabStrip(s: AppState) {
    val p = pal
    val ls = rememberLazyListState()
    LaunchedEffect(s.tabs.size, s.cur) { ls.animateScrollToItem(s.cur.coerceAtLeast(0)) }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), state = ls, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(s.tabs, key = { _, t -> t.id }) { i, t ->
                val on = i == s.cur
                Row(
                    Modifier.animateItem()
                        .height(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) p.surface else Color.Transparent)
                        .border(0.5.dp, if (on) p.line else Color.Transparent, RoundedCornerShape(10.dp))
                        .press { s.cur = i }
                        .padding(start = 12.dp, end = if (s.tabs.size > 1) 2.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        t.title, fontSize = 13.sp, color = if (on) p.ink else p.ink2,
                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp),
                    )
                    if (s.tabs.size > 1) Box(
                        Modifier.size(28.dp).clip(CircleShape).press { s.closeTab(i) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "Tutup tab", tint = p.ink3, modifier = Modifier.size(14.dp)) }
                }
            }
        }
        IconBtn(Icons.Rounded.Home, "Beranda") { s.go(s.tab, null) }
        IconBtn(Icons.Rounded.Add, "Tab baru") { s.newTab(null) }
    }
}

@Composable
private fun TabPage(s: AppState, t: Tab) {
    BackHandler(enabled = s.canBack(t)) { s.back(t) }
    Column(Modifier.fillMaxSize()) {
        Header(s, t)
        AnimatedVisibility(t.query != null) { SearchField(s, t) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val results = t.results
            if (t.query != null && (results != null || t.searching)) {
                if (results == null) Spinner()
                else if (results.isEmpty()) Empty("Tidak ada yang cocok dengan “${t.query}”")
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(results, key = { it.path }) { FileRow(s, t, it, showPath = true) }
                }
            } else AnimatedContent(
                targetState = t.path,
                transitionSpec = {
                    val d = if (t.forward) 1 else -1
                    (slideInHorizontally(navSpring) { w -> d * w / 3 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(navSpring) { w -> -d * w / 4 } + fadeOut(tween(140)))
                },
                label = "nav",
            ) { path ->
                when {
                    path == null -> Home(s, t)
                    Catalog.isCat(path) -> CategoryPage(s, t, path)
                    else -> Folder(s, t, path)
                }
            }
            if (t.path != null && t.query == null) FabMenu(s, t)
        }
        BottomBars(s, t)
    }
}

// ---------------- header ----------------

@Composable
private fun Header(s: AppState, t: Tab) {
    val p = pal
    val sel = t.selected.size
    // Keluar dari mode pilih begitu pilihan habis (batal, salin, hapus, dan sebagainya).
    LaunchedEffect(t) { var prev = 0; snapshotFlow { t.selected.size }.collect { if (it == 0 && prev > 0) t.picking = false; prev = it } }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (t.selMode) {
            IconBtn(Icons.Rounded.Close, "Batal pilih") { t.selected.clear(); t.picking = false }
            Text(if (sel > 0) "$sel dipilih" else "Pilih item", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = p.ink, modifier = Modifier.weight(1f).padding(start = 4.dp))
            TextBtn("Pilih semua") { s.selectAll(t) }
            return@Row
        }
        if (t.path != null) IconBtn(Icons.Rounded.ArrowBackIosNew, "Folder atas", size = 20) { s.goParent(t) }
        else Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (t.path == null) "Vale Explorer" else t.title,
                fontSize = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp, color = p.ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            val via = t.path?.let { t.listings[it]?.via } ?: Priv.NONE
            if (via != Priv.NONE) RootMark(via, Modifier.padding(start = 8.dp))
        }
        IconBtn(Icons.Rounded.Search, "Cari") { s.openSearch(t) }
        SortMenu(s)
        if (t.path != null) IconBtn(Icons.Rounded.CheckCircleOutline, "Pilih") { t.picking = true }
        if (t.path != null) ViewToggle(s, t)
        MoreMenu(s, t)
    }
}

/** Penanda kecil: folder ini dibaca lewat root atau ADB. */
@Composable
fun RootMark(via: Priv, modifier: Modifier = Modifier) {
    val p = pal
    Text(
        if (via == Priv.ROOT) "# root" else "# adb", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = p.warn,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(p.warn.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun SortMenu(s: AppState) {
    // Status buka di AppState supaya menu (+) juga bisa membukanya.
    Box {
        IconBtn(Icons.Rounded.SwapVert, "Urutkan") { s.sortOpen = true }
        Menu(s.sortOpen, { s.sortOpen = false }) {
            SortBy.entries.forEach { by ->
                val (cur, asc) = s.sortOf(s.tab.path)
                MenuItem(by.label, if (cur == by) (if (asc) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward) else null) {
                    s.setSort(s.tab.path, by); s.sortOpen = false
                }
            }
            HorizontalDivider(color = pal.line)
            MenuItem("Tampilkan tersembunyi", if (s.showHidden) Icons.Rounded.Check else null) { s.toggleHidden(); s.sortOpen = false }
        }
    }
}

/** Ganti tampilan folder/halaman ini saja: Daftar → Ringkas → Kisi → Ikon besar, ikonnya menunjukkan tampilan saat ini. */
@Composable
private fun ViewToggle(s: AppState, t: Tab) {
    val v = s.viewOf(t.path)
    val icon = when (v) {
        ViewMode.LIST -> Icons.Rounded.ViewList
        ViewMode.COMPACT -> Icons.Rounded.ViewHeadline
        ViewMode.GRID -> Icons.Rounded.GridView
        ViewMode.LARGE -> Icons.Rounded.ViewModule
    }
    androidx.compose.animation.Crossfade(icon, label = "view") { ic ->
        IconBtn(ic, v.label) { s.setView(t.path, ViewMode.entries[(v.ordinal + 1) % ViewMode.entries.size]) }
    }
}

@Composable
private fun MoreMenu(s: AppState, t: Tab) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconBtn(Icons.Rounded.MoreHoriz, "Lainnya") { open = true }
        Menu(open, { open = false }) {
            if (t.path != null && !Catalog.isCat(t.path)) {
                MenuItem("Folder baru", Icons.Rounded.CreateNewFolder) { open = false; s.askNew(t, true) }
                MenuItem("File baru", Icons.Rounded.NoteAdd) { open = false; s.askNew(t, false) }
                MenuItem("Muat ulang", Icons.Rounded.Refresh) { open = false; s.load(t, t.path!!) }
                if (s.inTrash(t)) MenuItem("Kosongkan Sampah", Icons.Rounded.DeleteForever) { open = false; s.askEmptyTrash() }
                HorizontalDivider(color = pal.line)
            }
            MenuItem("Buka di tab baru", Icons.Rounded.Tab) { open = false; s.newTab(t.path) }
            MenuItem("Buka di jendela baru", Icons.Rounded.OpenInNew) { open = false; s.newWindow(t.path) }
            HorizontalDivider(color = pal.line)
            MenuItem("Pembersih", Icons.Rounded.CleaningServices) { open = false; s.cleanerOpen = true }
            MenuItem("Analisis penyimpanan", Icons.Rounded.DonutLarge) { open = false; s.analysisOpen = true }
            MenuItem("Aplikasi", Icons.Rounded.Apps) { open = false; s.appsOpen = true }
            MenuItem("Terima File", Icons.Rounded.Download) { open = false; s.receiveFiles() }
            HorizontalDivider(color = pal.line)
            MenuItem("Pengaturan", Icons.Rounded.Settings) { open = false; s.settingsOpen = true }
            MenuItem("Tentang aplikasi", Icons.Rounded.Info) { open = false; s.aboutOpen = true }
        }
    }
}

@Composable
private fun SearchField(s: AppState, t: Tab) {
    val p = pal
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp).height(40.dp)
            .clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = p.ink3, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (t.query.isNullOrEmpty()) Text("Cari di ${t.title}", color = p.ink3, fontSize = 15.sp)
            BasicTextField(
                t.query ?: "", { s.search(t, it) }, singleLine = true,
                textStyle = TextStyle(color = p.ink, fontSize = 15.sp), cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth().focusRequester(fr),
            )
        }
        if (t.searching) CircularProgressIndicator(Modifier.size(14.dp), color = p.ink3, strokeWidth = 2.dp)
        Spacer(Modifier.width(4.dp))
        Text("Batal", color = p.accentInk, fontSize = 15.sp, modifier = Modifier.press { s.closeSearch(t) }.padding(4.dp))
    }
}

// ---------------- folder ----------------

@Composable
private fun Folder(s: AppState, t: Tab, path: String) {
    val l = t.listings[path]
    val sort = s.sortOf(path)
    val items = remember(l, s.showHidden, sort) { l?.let { s.arrange(it.items, path) } }
    Box(Modifier.fillMaxSize()) {
        when {
            l == null || items == null -> Spinner()
            l.error != null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Crumbs(s, t, path)
                ErrorState(s, l.error)
            }
            else -> FileList(
                s, t, items, t.listState(path), t.gridState(path),
                header = {
                    Column {
                        Crumbs(s, t, path)
                        if (items.isEmpty()) Empty(if (l.items.isEmpty()) "Folder kosong" else "Hanya berisi file tersembunyi")
                    }
                },
                footer = if (items.isEmpty()) null else ({
                    val dirs = items.count { it.isDir }
                    Text(
                        "$dirs folder · ${items.size - dirs} file", fontSize = 12.sp, color = pal.ink3,
                        modifier = Modifier.fillMaxWidth().padding(16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }),
            )
        }
    }
}

/** Jalur dalam huruf mono: tiap bagian bisa diketuk untuk naik ke sana. */
@Composable
private fun Crumbs(s: AppState, t: Tab, path: String) {
    val p = pal
    val parts = remember(path, s.vols) {
        val v = s.vols.firstOrNull { path == it.path || path.startsWith(it.path + "/") }
        val rootPath = v?.path ?: "/"
        var acc = rootPath
        listOf((v?.short ?: "/") to rootPath) +
            path.removePrefix(rootPath).split('/').filter { it.isNotEmpty() }.map { acc = Fs.join(acc, it); Fs.label(acc) to acc }
    }
    val ls = rememberLazyListState()
    LaunchedEffect(parts.size) { ls.scrollToItem(parts.lastIndex) }
    LazyRow(state = ls, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        itemsIndexed(parts) { i, (label, target) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (i > 0) Text("/", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = p.ink3)
                Text(
                    label, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    color = if (i == parts.lastIndex) p.ink else p.ink2, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).press { s.go(t, target, forward = false) }.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
fun FileRow(s: AppState, t: Tab, f: FItem, showPath: Boolean = false, compact: Boolean = false) {
    val p = pal
    val hap = LocalHapticFeedback.current
    val selMode = t.selMode
    val on = t.selected.containsKey(f.path)
    Column {
        Row(
            Modifier.fillMaxWidth()
                .rowPress(on, onLong = { hap.performHapticFeedback(HapticFeedbackType.LongPress); s.toggle(t, f) }) {
                    if (selMode) s.toggle(t, f) else s.open(t, f)
                }
                .height(if (compact) 44.dp else 60.dp).padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Tahan thumbnail: popup pratinjau item ini. Ketuk biasa sama dengan mengetuk barisnya.
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).press(onLong = {
                    hap.performHapticFeedback(HapticFeedbackType.LongPress)
                    s.preview = SelPreview(t, listOf(f))
                }) { if (selMode) s.toggle(t, f) else s.open(t, f) },
            ) { FileIcon(f, if (compact) 28.dp else 40.dp) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                RawText(f.name, fontSize = if (compact) 14.sp else 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!compact) Text(
                    if (showPath) Fs.parent(f.path) ?: "/" else meta(f), fontSize = 12.sp, color = p.ink3,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (compact && !f.isDir && !selMode) Text(Fs.size(f.size), fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(start = 8.dp))
            AnimatedVisibility(selMode, enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.8f), exit = fadeOut(tween(100))) {
                CheckDot(on)
            }
        }
        Box(Modifier.padding(start = if (compact) 56.dp else 68.dp).fillMaxWidth().height(0.5.dp).background(p.line))
    }
}

private fun meta(f: FItem) = if (f.isDir) Fs.date(f.modified) else "${Fs.size(f.size)} · ${Fs.date(f.modified)}"

@Composable
internal fun FileIcon(f: FItem, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val p = pal
    val k = f.kind
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(f.path)?.asImageBitmap(), f.path) {
        if (value == null && (k == Kind.IMAGE || k == Kind.VIDEO)) value = withContext(thumbIo) { Thumbs.load(f) }?.asImageBitmap()
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(if (k == Kind.DIR) p.accent.copy(alpha = 0.13f) else p.surface2),
        contentAlignment = Alignment.Center,
    ) {
        val b = thumb
        if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(kindIcon(k), null, tint = if (k == Kind.DIR) p.accent else p.ink2, modifier = Modifier.size(size / 2))
    }
}

fun kindIcon(k: Kind): ImageVector = when (k) {
    Kind.DIR -> Icons.Rounded.Folder
    Kind.IMAGE -> Icons.Rounded.Image
    Kind.VIDEO -> Icons.Rounded.Movie
    Kind.AUDIO -> Icons.Rounded.MusicNote
    Kind.ARCHIVE -> Icons.Rounded.FolderZip
    Kind.APK -> Icons.Rounded.Android
    Kind.PDF -> Icons.Rounded.PictureAsPdf
    Kind.TEXT -> Icons.Rounded.Description
    Kind.CODE -> Icons.Rounded.Code
    Kind.OTHER -> Icons.Rounded.InsertDriveFile
}

@Composable
internal fun CheckDot(on: Boolean) {
    val p = pal
    Box(
        Modifier.size(22.dp).clip(CircleShape)
            .background(if (on) p.accent else Color.Transparent)
            .border(1.5.dp, if (on) p.accent else p.ink3, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, null, tint = p.onAccent, modifier = Modifier.size(14.dp)) }
}

@Composable
private fun ErrorState(s: AppState, msg: String) {
    val p = pal
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Lock, null, tint = p.ink3, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(12.dp))
        Text(msg, color = p.ink2, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (s.priv == Priv.NONE) {
            Spacer(Modifier.height(16.dp))
            Btn("Aktifkan Mode ADB (Shizuku)") { s.setAdb(true) }
        }
        if (!s.rootMode && s.rootPresent) {
            Spacer(Modifier.height(8.dp))
            Btn("Aktifkan mode root", primary = false) { s.setRoot(true) }
        }
    }
}

// ---------------- bar bawah ----------------

@Composable
private fun BottomBars(s: AppState, t: Tab) {
    val sel = t.selected.isNotEmpty()
    AnimatedVisibility(sel, enter = slideInVertically(navSpring) { it } + fadeIn(), exit = slideOutVertically(navSpring) { it } + fadeOut()) {
        SelectionBar(s, t)
    }
    AnimatedVisibility(
        !sel && s.clip != null && t.path != null,
        enter = slideInVertically(navSpring) { it } + fadeIn(), exit = slideOutVertically(navSpring) { it } + fadeOut(),
    ) { PasteBar(s, t) }
}

@Composable
private fun SelectionBar(s: AppState, t: Tab) {
    val p = pal
    val items = t.selected.values.toList()
    val one = items.singleOrNull()
    var more by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        HorizontalDivider(color = p.line, thickness = 0.5.dp)
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BarAction(Icons.Rounded.Visibility, "Lihat") { s.preview = SelPreview(t, items) }
            BarAction(Icons.Rounded.ContentCopy, "Salin") { s.cut(t, move = false) }
            BarAction(Icons.Rounded.DriveFileMove, "Pindah") { s.cut(t, move = true) }
            BarAction(Icons.Rounded.DriveFileRenameOutline, "Ganti nama", enabled = one != null) { s.askRename(t) }
            if (s.inTrash(t)) BarAction(Icons.Rounded.RestoreFromTrash, "Pulihkan") { s.restore(t) }
            else BarAction(Icons.Rounded.DeleteOutline, "Hapus", tint = p.bad) { s.askRemove(t) }
            Box(Modifier.weight(1f)) {
                BarItem(Icons.Rounded.MoreHoriz, "Lainnya") { more = true }
                Menu(more, { more = false }) {
                    if (items.any { !it.isDir }) MenuItem("Kirim File", Icons.Rounded.Send) { more = false; s.sendFiles(items); t.selected.clear() }
                    MenuItem("Bagikan", Icons.Rounded.Share) { more = false; s.share(items); t.selected.clear() }
                    MenuItem("Kompres…", Icons.Rounded.FolderZip) { more = false; s.zip(t) }
                    if (one != null && one.kind != Kind.APK && Arc.canOpen(one)) {
                        MenuItem("Lihat isi arsip", Icons.Rounded.FolderOpen) { more = false; t.selected.clear(); s.archive = one }
                        MenuItem("Ekstrak ke folder", Icons.Rounded.Unarchive) { more = false; s.unzip(t) }
                    }
                    if (one != null && !one.isDir) MenuItem("Buka dengan", Icons.Rounded.OpenInBrowser) { more = false; t.selected.clear(); s.openExternal(one, chooser = true) }
                    if (one != null && !one.isDir) MenuItem("Buka sebagai teks", Icons.Rounded.Description) { more = false; t.selected.clear(); s.viewer = one }
                    if (one != null && one.isDir) {
                        MenuItem("Buka di tab baru", Icons.Rounded.Tab) { more = false; t.selected.clear(); s.newTab(one.path) }
                        MenuItem("Buka di jendela baru", Icons.Rounded.OpenInNew) { more = false; t.selected.clear(); s.newWindow(one.path) }
                    }
                    if (one != null) {
                        MenuItem("Salin path", Icons.Rounded.Link) { more = false; s.copyPath(one) }
                        MenuItem("Properti", Icons.Rounded.Info) { more = false; s.dialog = Dlg.Props(one) }
                    }
                    MenuItem("Hapus permanen", Icons.Rounded.DeleteForever) { more = false; s.askDelete(t) }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarAction(
    icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = pal.ink2, onClick: () -> Unit,
) {
    Box(Modifier.weight(1f)) { BarItem(icon, label, enabled, tint, onClick) }
}

@Composable
private fun BarItem(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = pal.ink2, onClick: () -> Unit) {
    val c = if (enabled) tint else pal.ink3.copy(alpha = 0.5f)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).press(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 11.sp, color = c, maxLines = 1)
    }
}

@Composable
private fun PasteBar(s: AppState, t: Tab) {
    val p = pal
    val c = s.clip ?: return
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        HorizontalDivider(color = p.line, thickness = 0.5.dp)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${c.items.size} item siap ${if (c.move) "dipindah" else "disalin"}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.ink)
                Text("Buka folder tujuan, lalu tempel", fontSize = 12.sp, color = p.ink3)
            }
            TextBtn("Batal") { s.clip = null }
            Spacer(Modifier.width(4.dp))
            val here = !Catalog.isCat(t.path)
            Btn("Tempel", primary = here) { if (here) s.paste(t) else s.toast("Buka folder tujuan, lalu tempel") }
        }
    }
}

// ---------------- dialog ----------------

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Dialogs(s: AppState) {
    val p = pal
    when (val d = s.dialog) {
        is Dlg.Input -> {
            var v by remember(d) {
                val end = if (d.selectBase && d.initial.contains('.')) d.initial.lastIndexOf('.') else d.initial.length
                mutableStateOf(TextFieldValue(d.initial, TextRange(0, end)))
            }
            val fr = remember { FocusRequester() }
            LaunchedEffect(d) { fr.requestFocus() }
            val name = v.text.trim()
            val bad = name.isEmpty() || name.contains('/') || name == "." || name == ".."
            AlertDialog(
                onDismissRequest = { s.dialog = null },
                modifier = Modifier.swipeDown { s.dialog = null },
                shape = RoundedCornerShape(20.dp),
                title = { Text(d.title, fontSize = 18.sp, fontWeight = FontWeight.Medium) },
                text = {
                    OutlinedTextField(
                        v, { v = it }, singleLine = true, shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().focusRequester(fr),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line),
                        supportingText = { if (name.contains('/')) Text("Nama tidak boleh berisi /") },
                    )
                },
                confirmButton = { TextButton({ s.dialog = null; d.onOk(name) }, enabled = !bad) { Text(d.action, fontWeight = FontWeight.Medium) } },
                dismissButton = { TextButton({ s.dialog = null }) { Text("Batal", color = p.ink2) } },
            )
        }
        is Dlg.Confirm -> AlertDialog(
            onDismissRequest = { s.dialog = null },
            modifier = Modifier.swipeDown { s.dialog = null },
            shape = RoundedCornerShape(20.dp),
            title = { Text(d.title, fontSize = 18.sp, fontWeight = FontWeight.Medium) },
            text = { Text(d.text, color = p.ink2, fontSize = 14.sp) },
            confirmButton = { TextButton({ s.dialog = null; d.onOk() }) { Text(d.action, color = p.bad, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton({ s.dialog = null }) { Text("Batal", color = p.ink2) } },
        )
        // Pilihan hapus: lembar pendek dari bawah, dekat ibu jari, bukan dialog di tengah layar.
        is Dlg.Choice -> {
            val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val close = { then: () -> Unit ->
                scope.launch { sheet.hide() }.invokeOnCompletion { s.dialog = null; then() }
                Unit
            }
            androidx.compose.material3.ModalBottomSheet(
                onDismissRequest = { s.dialog = null }, sheetState = sheet, containerColor = p.surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 8.dp).size(36.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(p.ink3.copy(alpha = 0.4f))) },
            ) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(d.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                    d.options.forEach { o ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface2)
                                .rowPress { close { o.run() } }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (o.danger) Icons.Rounded.DeleteForever else Icons.Rounded.DeleteOutline, null,
                                tint = if (o.danger) p.bad else p.ink2, modifier = Modifier.size(22.dp),
                            )
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(o.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (o.danger) p.bad else p.ink)
                                Text(o.sub, fontSize = 12.sp, color = p.ink3, lineHeight = 16.sp)
                            }
                        }
                    }
                    Text(
                        "Batal", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = p.ink2, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).rowPress { close {} }.padding(14.dp),
                    )
                }
            }
        }        is Dlg.Props -> {
            val f = d.item
            val size by produceState<String?>(if (f.isDir) null else Fs.size(f.size), f.path) {
                if (f.isDir) value = withContext(Dispatchers.IO) { runCatching { Fs.size(Fs.sizeOf(f.path)) }.getOrDefault("-") }
            }
            AlertDialog(
                onDismissRequest = { s.dialog = null },
                modifier = Modifier.swipeDown { s.dialog = null },
                shape = RoundedCornerShape(20.dp),
                title = { RawText(f.name, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PropRow("Lokasi", Fs.parent(f.path) ?: "/", mono = true)
                        PropRow("Jenis", if (f.isDir) "Folder" else f.ext.uppercase().ifEmpty { "File" })
                        PropRow("Ukuran", size ?: "Menghitung…")
                        PropRow("Diubah", Fs.date(f.modified))
                        if (f.perms.isNotEmpty()) PropRow("Izin", f.perms, mono = true)
                    }
                },
                confirmButton = { TextButton({ s.dialog = null }) { Text("Tutup", fontWeight = FontWeight.Medium) } },
                dismissButton = { TextButton({ s.copyPath(f) }) { Text("Salin path", color = p.ink2) } },
            )
        }
        is Dlg.Compress -> CompressDialog(s, d)
        is Dlg.Password -> {
            var v by remember(d) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { s.dialog = null },
                modifier = Modifier.swipeDown { s.dialog = null },
                shape = RoundedCornerShape(20.dp),
                title = { Text(d.title, fontSize = 18.sp, fontWeight = FontWeight.Medium) },
                text = {
                    OutlinedTextField(
                        v, { v = it }, singleLine = true, shape = RoundedCornerShape(10.dp), label = { Text("Kata sandi") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = { TextButton({ s.dialog = null; d.onOk(v) }, enabled = v.isNotEmpty()) { Text("Buka", fontWeight = FontWeight.Medium) } },
                dismissButton = { TextButton({ s.dialog = null }) { Text("Batal", color = p.ink2) } },
            )
        }
        null -> Unit
    }
}

/** Dialog kompres: nama, format, tingkat kompresi, dan uji integritas setelah selesai. */
@Composable
private fun CompressDialog(s: AppState, d: Dlg.Compress) {
    val p = pal
    var name by remember(d) { mutableStateOf(d.name) }
    var fmt by remember(d) { mutableStateOf(ArcFormat.SEVEN_ZIP) }
    var level by remember(d) { mutableStateOf(ArcLevel.MAX) }
    var verify by remember(d) { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = { s.dialog = null },
        modifier = Modifier.swipeDown { s.dialog = null },
        shape = RoundedCornerShape(20.dp),
        title = { Text("Kompres ${if (d.items.size == 1) "1 item" else "${d.items.size} item"}", fontSize = 18.sp, fontWeight = FontWeight.Medium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    name, { name = it }, singleLine = true, shape = RoundedCornerShape(10.dp), label = { Text("Nama arsip") },
                    suffix = { Text(".${fmt.ext}", color = p.ink3) },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Format", fontSize = 13.sp, color = p.ink3)
                ArcFormat.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { f ->
                            val on = f == fmt
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .background(if (on) p.accent.copy(alpha = 0.14f) else p.surface2)
                                    .border(1.dp, if (on) p.accent else Color.Transparent, RoundedCornerShape(12.dp))
                                    .press { fmt = f }.padding(horizontal = 8.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(f.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) p.accentInk else p.ink)
                                Text(f.note, fontSize = 11.sp, color = p.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Text("Kompresi", fontSize = 13.sp, color = p.ink3)
                Segmented(ArcLevel.entries.map { it.label }, level.ordinal, Modifier.fillMaxWidth()) { level = ArcLevel.entries[it] }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).press { verify = !verify }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Uji arsip setelah selesai", fontSize = 14.sp, color = p.ink)
                        Text("Memastikan setiap file bisa dikembalikan utuh", fontSize = 12.sp, color = p.ink3)
                    }
                    IosSwitch(verify)
                }
                Text(
                    "Semua format lossless: isi file kembali persis sama. 7Z Maksimal memberi hasil terkecil. RAR dan ISO hanya bisa dibuka dan diekstrak, karena pembuat RAR berlisensi tertutup.",
                    fontSize = 12.sp, color = p.ink3, lineHeight = 17.sp,
                )
            }
        },
        confirmButton = {
            TextButton({ s.dialog = null; s.compress(d.items, d.dir, name.trim(), fmt, level, verify) }, enabled = name.isNotBlank() && !name.contains('/')) {
                Text("Kompres", fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = { TextButton({ s.dialog = null }) { Text("Batal", color = p.ink2) } },
    )
}

@Composable
private fun PropRow(label: String, value: String, mono: Boolean = false) {
    val p = pal
    Column {
        Text(label, fontSize = 12.sp, color = p.ink3)
        Text(value, fontSize = 14.sp, color = p.ink, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default)
    }
}

// ---------------- komponen kecil ----------------

@Composable
fun IconBtn(icon: ImageVector, desc: String, tint: Color = pal.ink2, size: Int = 22, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).press(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(size.dp))
    }
}

@Composable
fun TextBtn(text: String, onClick: () -> Unit) {
    Text(
        text, color = pal.accentInk, fontSize = 15.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).press(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, primary: Boolean = true, onClick: () -> Unit) {
    val p = pal
    Box(
        modifier.height(46.dp).clip(RoundedCornerShape(12.dp)).background(if (primary) p.btn else p.surface2)
            .press(onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (primary) p.onBtn else p.accentInk) }
}

@Composable
fun Menu(open: Boolean, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    DropdownMenu(open, onDismiss, shape = RoundedCornerShape(14.dp), containerColor = pal.surface, content = content)
}

@Composable
fun MenuItem(text: String, icon: ImageVector?, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, fontSize = 15.sp, color = pal.ink) },
        onClick = onClick,
        trailingIcon = icon?.let { { Icon(it, null, tint = pal.ink2, modifier = Modifier.size(18.dp)) } },
    )
}

@Composable
fun Spinner() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), color = pal.ink3, strokeWidth = 2.dp)
    }
}

@Composable
fun Empty(text: String) {
    Text(
        text, color = pal.ink3, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp),
    )
}
