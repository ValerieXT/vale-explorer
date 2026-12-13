package com.vale.explorer

import android.os.Build
import android.os.Environment
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing

private val easeOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

@Composable
fun Home(s: AppState, t: Tab) {
    val p = pal
    val counts = s.catCounts
    LazyColumn(Modifier.fillMaxSize(), state = t.listState(null), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp)) {
        // Satu item tetap di atas: kalau disisipkan belakangan, daftar menahan posisi dan kartu ini tergulir ke luar layar.
        item(key = "top") {
            Column {
                if (!s.hasAccess) AccessCard(s)
                if (s.upd == Upd.Available) Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(14.dp)).background(p.surface)
                        .press { s.aboutOpen = true }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Update tersedia: v${s.release?.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.warn)
                        Text("Terpasang v${s.versionName}. Ketuk untuk memasang", fontSize = 13.sp, color = p.ink2)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3)
                }
                s.vols.firstOrNull()?.let { v -> StorageCard(s, t, v) }
            }
        }
        // Kartu SD/flashdisk/HDD sebagai item sendiri: muncul dan hilang dengan animasi saat dicolok atau dicabut,
        // dan kartu di bawahnya ikut bergeser halus.
        items(s.vols.drop(1), key = { "vol:" + it.path }) { v ->
            VolCard(v, Modifier.animateItem().padding(top = 8.dp), onLong = { s.newTab(v.path) }) { s.go(t, v.path) }
        }
        item(key = "tools") {
            Column(Modifier.animateItem()) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolCard(Icons.Rounded.CleaningServices, "Pembersih", "Bebaskan ruang", p.ok, Modifier.weight(1f)) { s.cleanerOpen = true }
                    ToolCard(Icons.Rounded.DonutLarge, "Analisis", "Isi penyimpanan", p.accent, Modifier.weight(1f)) { s.analysisOpen = true }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolCard(Icons.Rounded.Send, "Kirim File", "Ke HP sekitar", p.accent, Modifier.weight(1f)) { s.pickOpen = true }
                    ToolCard(Icons.Rounded.Download, "Terima File", "Dari HP sekitar", p.ok, Modifier.weight(1f)) { s.receiveFiles() }
                }
                ToolCard(Icons.Rounded.Inbox, "File diterima", "Semua kiriman yang masuk", p.warn, Modifier.padding(top = 8.dp).fillMaxWidth()) {
                    s.go(t, Beam.inbox().path)
                }
            }
        }

        item(key = "cat-h") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionLabel("Kategori") }
                Row(Modifier.padding(top = 16.dp)) {
                    IconBtn(Icons.Rounded.ViewList, "Tampilan daftar", tint = if (s.homeGrid) p.ink3 else p.accent, size = 20) { s.chooseHomeGrid(false) }
                    IconBtn(Icons.Rounded.GridView, "Tampilan kisi", tint = if (s.homeGrid) p.accent else p.ink3, size = 20) { s.chooseHomeGrid(true) }
                }
            }
        }
        val home = Fs.home
        val dl = "$home/${Environment.DIRECTORY_DOWNLOADS}"
        val entries = Cat.entries.map { c ->
            HomeEntry(catIcon(c), c.label, counts?.let { (it[c] ?: 0).let { n -> if (n == 0) "Kosong" else "${num(n)} ${c.unit}" } }, catTint(c, p), Catalog.path(c))
        } + listOf(
            HomeEntry(Icons.Rounded.Download, "Download", s.folderStats[dl], p.accent, dl),
            HomeEntry(Icons.Rounded.DeleteOutline, "Sampah", s.folderStats[Fs.trash], p.ink2, Fs.trash),
        )
        item(key = "cat") {
            AnimatedContent(s.homeGrid, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "home") { grid ->
                if (grid) Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).padding(vertical = 14.dp, horizontal = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    entries.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { e -> CatTile(e, Modifier.weight(1f), onLong = { s.newTab(e.path) }) { s.go(t, e.path) } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else Group {
                    entries.forEachIndexed { i, e ->
                        NavRow(e.icon, e.label, trailing = e.trailing, last = i == entries.lastIndex, onLong = { s.newTab(e.path) }) { s.go(t, e.path) }
                    }
                }
            }
        }
        item(key = "hint") {
            Text(
                if (counts == null && s.hasAccess) "Menghitung isi penyimpanan…" else "Tekan lama untuk membuka di tab baru",
                fontSize = 12.sp, color = p.ink3, modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

private class HomeEntry(val icon: ImageVector, val label: String, val trailing: String?, val tint: Color, val path: String)

private fun num(n: Int) = String.format(java.util.Locale.getDefault(), "%,d", n)

fun catIcon(c: Cat): ImageVector = when (c) {
    Cat.IMAGE -> Icons.Rounded.Photo
    Cat.VIDEO -> Icons.Rounded.Movie
    Cat.AUDIO -> Icons.Rounded.MusicNote
    Cat.DOC -> Icons.Rounded.Description
    Cat.APK -> Icons.Rounded.Android
    Cat.ARCHIVE -> Icons.Rounded.FolderZip
    Cat.LARGE -> Icons.Rounded.SdStorage
}

fun catTint(c: Cat, p: Pal): Color = when (c) {
    Cat.IMAGE -> p.photo
    Cat.VIDEO -> p.video
    Cat.AUDIO -> p.audio
    Cat.DOC -> p.accent
    Cat.APK -> p.ok
    Cat.ARCHIVE -> p.warn
    Cat.LARGE -> p.bad
}

/** Ikon kategori ala laman rumah: lingkaran berwarna lembut, nama, dan jumlah. */
@Composable
private fun CatTile(e: HomeEntry, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val p = pal
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).press(onLong = onLong, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(e.tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(e.icon, null, tint = e.tint, modifier = Modifier.size(26.dp))
        }
        Text(e.label, fontSize = 13.sp, color = p.ink, modifier = Modifier.padding(top = 8.dp), maxLines = 1)
        Text(e.trailing ?: " ", fontSize = 11.sp, color = p.ink3, maxLines = 1)
    }
}

@Composable
private fun ToolCard(icon: ImageVector, title: String, sub: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val p = pal
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(p.surface).press(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.padding(start = 10.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.ink)
            Text(sub, fontSize = 12.sp, color = p.ink3)
        }
    }
}

/** Penyimpanan tambahan: tinggi dan gaya sama dengan kartu alat di bawahnya. */
@Composable
private fun VolCard(v: Vol, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val p = pal
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).press(onLong = onLong, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(p.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(if (v.short == "USB") Icons.Rounded.Usb else Icons.Rounded.SdCard, null, tint = p.accent, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            RawText(v.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (v.total > 0) "${Fs.size(v.free)} bebas dari ${Fs.size(v.total)}" else v.path, fontSize = 12.sp, color = p.ink3, maxLines = 1)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3, modifier = Modifier.size(20.dp))
    }
}

/** Kerangka layar lanjutan (Pengaturan, Pembersih, Analisis): judul dengan tombol kembali. */
@Composable
fun SubScreen(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val p = pal
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.ArrowBackIosNew, "Kembali", size = 20, onClick = onBack)
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = p.ink, modifier = Modifier.weight(1f))
            actions()
        }
        content()
    }
}

/** Pengaturan, dibuka dari menu titik tiga. */
@Composable
fun SettingsScreen(s: AppState) {
    val p = pal
    SubScreen("Pengaturan", { s.settingsOpen = false }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            SectionLabel("Tampilan")
            Group {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Bahasa", fontSize = 15.sp, color = p.ink, modifier = Modifier.weight(1f))
                    Segmented(listOf("Otomatis", "Indonesia", "English"), s.lang.ordinal, Modifier.width(240.dp)) { s.chooseLang(Lang.entries[it]) }
                }
                Hairline()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tema", fontSize = 15.sp, color = p.ink, modifier = Modifier.weight(1f))
                    Segmented(Theme.entries.map { it.label }, s.theme.ordinal, Modifier.width(228.dp)) { s.chooseTheme(Theme.entries[it]) }
                }
                Hairline()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Beranda", fontSize = 15.sp, color = p.ink, modifier = Modifier.weight(1f))
                    Segmented(listOf("Daftar", "Kisi"), if (s.homeGrid) 1 else 0, Modifier.width(160.dp)) { s.chooseHomeGrid(it == 1) }
                }
                Hairline()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Isi folder", fontSize = 15.sp, color = p.ink, modifier = Modifier.weight(1f))
                    Segmented(ViewMode.entries.map { it.label.substringBefore(' ') }, s.viewMode.ordinal, Modifier.width(240.dp)) { s.chooseView(ViewMode.entries[it]) }
                }
                Hairline()
                SwitchRow("Tampilkan file tersembunyi", "File dan folder yang namanya diawali titik", s.showHidden, last = true) { s.toggleHidden() }
            }

            SectionLabel("Akses")
            Group {
                val adbSt by LocalAdb.state.collectAsState()
                SwitchRow(
                    "Mode ADB",
                    when {
                        s.adbMode && adbSt == LocalAdb.St.Connected -> "Aktif lewat ADB bawaan. Android/data dan Android/obb terbuka"
                        s.adbMode && Adb.shizukuGranted() -> "Aktif lewat Shizuku. Android/data dan Android/obb terbuka"
                        s.adbMode -> "Terputus. Nyalakan Wireless debugging, lalu buka Vale Explorer lagi"
                        else -> "Buka Android/data tanpa root lewat Wireless debugging, seperti iADB"
                    },
                    s.adbMode,
                ) { s.setAdb(it) }
                NavRow(Icons.Rounded.Cable, "Pemasangan ADB", if (LocalAdb.paired(s.ctx)) "Sudah dipasangkan" else "Belum dipasangkan") { s.adbSetupOpen = true }
                SwitchRow(
                    "Mode root",
                    when {
                        s.rootMode -> "Aktif. Semua operasi berjalan sebagai root"
                        s.rootPresent -> "Root terdeteksi. Aktifkan untuk membuka folder sistem"
                        else -> "Perangkat ini belum di-root"
                    },
                    s.rootMode, enabled = s.rootPresent, last = true,
                ) { s.setRoot(it) }
            }

            SectionLabel("Lainnya")
            Group {
                NavRow(Icons.Rounded.Info, "Tentang aplikasi", trailing = "v${s.versionName}", last = true) { s.aboutOpen = true }
            }
        }
    }
}
@Composable
private fun AccessCard(s: AppState) {
    val p = pal
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp)).background(p.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text("Izinkan akses semua file", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
            Text(
                "Tanpa izin ini Android hanya memberi akses ke foto dan media. Vale Explorer butuh izin ini untuk membaca dan mengelola seluruh isi penyimpanan.",
                fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp),
            )
        }
        Btn("Buka pengaturan izin", Modifier.fillMaxWidth()) { s.requestAccess() }
    }
}

/** Satu-satunya bagian berwarna di layar: isi penyimpanan per jenis. */
@Composable
private fun StorageCard(s: AppState, t: Tab, v: Vol) {
    val p = pal
    val used = (v.total - v.free).coerceAtLeast(0)
    val m = s.media ?: LongArray(3)
    val other = (used - m.sum()).coerceAtLeast(0)
    val segs = listOf(
        Triple("Foto", m[0], p.photo), Triple("Video", m[1], p.video),
        Triple("Audio", m[2], p.audio), Triple("Aplikasi & sistem", other, p.ink3),
    )
    val grow = remember(v.path) { Animatable(0f) }
    LaunchedEffect(v.path) { grow.animateTo(1f, tween(700, easing = easeOut)) }

    Column(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(16.dp)).background(p.surface)
            .press(onLong = { s.newTab(v.path) }) { s.go(t, v.path) }.padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(v.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = p.ink, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3, modifier = Modifier.size(20.dp))
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(Fs.size(used), fontSize = 28.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp, color = p.ink,
                style = TextStyle(fontFeatureSettings = "tnum"))
            Text(" dari ${Fs.size(v.total)}", fontSize = 15.sp, color = p.ink3, modifier = Modifier.padding(bottom = 4.dp))
        }
        Row(
            Modifier.padding(top = 12.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(p.surface2),
        ) {
            segs.forEach { (_, bytes, color) ->
                val f = if (v.total > 0) bytes.toFloat() / v.total * grow.value else 0f
                if (f > 0.002f) Box(Modifier.fillMaxHeight().weight(f).background(color))
            }
            val rest = 1f - segs.sumOf { it.second }.toFloat() / v.total.coerceAtLeast(1) * grow.value
            if (rest > 0.001f) Spacer(Modifier.weight(rest))
        }
        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            segs.forEach { (label, bytes, color) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(label, fontSize = 12.sp, color = p.ink2)
                        Text(Fs.size(bytes), fontSize = 12.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"))
                    }
                }
            }
        }
        Text("${Fs.size(v.free)} bebas", fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(top = 10.dp))
    }
}

// ---------------- grup ala daftar iOS ----------------

@Composable
fun SectionLabel(text: String) {
    Text(text, fontSize = 13.sp, color = pal.ink3, modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.surface), content = content)
}

@Composable
fun Hairline(start: Int = 16) {
    Box(Modifier.padding(start = start.dp).fillMaxWidth().height(0.5.dp).background(pal.line))
}

@Composable
fun NavRow(
    icon: ImageVector, title: String, sub: String? = null, trailing: String? = null, mono: Boolean = false, last: Boolean = false,
    onLong: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val p = pal
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).rowPress(onLong = onLong, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, fontSize = 15.sp, color = p.ink)
            if (sub != null) Text(
                sub, fontSize = 12.sp, color = p.ink3, lineHeight = 16.sp,
                fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null,
            )
        }
        if (trailing != null) Text(trailing, fontSize = 14.sp, color = p.ink3, modifier = Modifier.padding(end = 4.dp))
        Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }
    if (!last) Hairline(50)
}

@Composable
fun SwitchRow(title: String, sub: String?, checked: Boolean, enabled: Boolean = true, last: Boolean = false, onChange: (Boolean) -> Unit) {
    val p = pal
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).rowPress { if (enabled) onChange(!checked) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, color = if (enabled) p.ink else p.ink3)
            if (sub != null) Text(sub, fontSize = 12.sp, color = p.ink3, lineHeight = 16.sp)
        }
        IosSwitch(checked, enabled)
    }
    if (!last) Hairline()
}

/** Saklar 51×31 seperti iOS: hijau saat aktif, jempol meluncur dengan pegas. */
@Composable
fun IosSwitch(on: Boolean, enabled: Boolean = true) {
    val p = pal
    val bg by animateColorAsState(if (on) p.ok else p.ink3.copy(alpha = 0.3f), tween(200), label = "sw")
    val x by animateDpAsState(if (on) 22.dp else 2.dp, spring(dampingRatio = 0.85f, stiffness = 700f), label = "swx")
    Box(Modifier.size(51.dp, 31.dp).clip(RoundedCornerShape(16.dp)).background(if (enabled) bg else bg.copy(alpha = 0.15f))) {
        Box(
            Modifier.offset(x = x, y = 2.dp).size(27.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(Color.White),
        )
    }
}


/** Kontrol segmen ala iOS: penanda putih meluncur dengan pegas ke pilihan baru. */
@Composable
fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val p = pal
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.height(34.dp).clip(RoundedCornerShape(9.dp)).background(p.ink.copy(alpha = 0.07f)).padding(2.dp),
    ) {
        val w = maxWidth / options.size
        val x by animateDpAsState(w * selected, spring(dampingRatio = 1f, stiffness = 500f), label = "seg")
        Box(
            Modifier.offset(x = x).width(w).fillMaxHeight().shadow(1.dp, RoundedCornerShape(7.dp))
                .clip(RoundedCornerShape(7.dp)).background(if (p == DarkPal) Color(0xFF48484E) else Color.White),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp)).press { onSelect(i) }, contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 13.sp, color = p.ink, fontWeight = if (i == selected) FontWeight.Medium else FontWeight.Normal)
                }
            }
        }
    }
}
