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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val easeOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

@Composable
fun Home(s: AppState, t: Tab) {
    val p = pal
    val home = Fs.home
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

        item(key = "loc-h") { SectionLabel("Lokasi") }
        item(key = "loc") {
            Group {
                s.vols.drop(1).forEach { v ->
                    NavRow(Icons.Rounded.SdCard, v.name, "${Fs.size(v.free)} bebas dari ${Fs.size(v.total)}",
                        onLong = { s.newTab(v.path) }) { s.go(t, v.path) }
                }
                val locked = Build.VERSION.SDK_INT >= 30 && !s.rootMode
                NavRow(Icons.Rounded.Android, "Android/data", if (locked) "Terkunci sejak Android 11, buka dengan mode root" else "Data aplikasi",
                    onLong = { s.newTab("$home/Android/data") }) { s.go(t, "$home/Android/data") }
                NavRow(Icons.Rounded.Gamepad, "Android/obb", if (locked) "Terkunci sejak Android 11, buka dengan mode root" else "Data game",
                    onLong = { s.newTab("$home/Android/obb") }) { s.go(t, "$home/Android/obb") }
                NavRow(Icons.Rounded.Memory, "Root sistem", "/", mono = true, last = !s.rootMode, onLong = { s.newTab("/") }) { s.go(t, "/") }
                if (s.rootMode) {
                    NavRow(Icons.Rounded.Storage, "Data internal", "/data", mono = true, onLong = { s.newTab("/data") }) { s.go(t, "/data") }
                    NavRow(Icons.Rounded.Settings, "Sistem", "/system", mono = true, last = true, onLong = { s.newTab("/system") }) { s.go(t, "/system") }
                }
            }
        }

        item(key = "fold-h") { SectionLabel("Folder") }
        item(key = "fold") {
            Group {
                listOf(
                    Triple(Icons.Rounded.Download, "Download", Environment.DIRECTORY_DOWNLOADS),
                    Triple(Icons.Rounded.PhotoCamera, "Kamera", Environment.DIRECTORY_DCIM),
                    Triple(Icons.Rounded.Photo, "Gambar", Environment.DIRECTORY_PICTURES),
                    Triple(Icons.Rounded.Description, "Dokumen", Environment.DIRECTORY_DOCUMENTS),
                    Triple(Icons.Rounded.MusicNote, "Musik", Environment.DIRECTORY_MUSIC),
                    Triple(Icons.Rounded.Movie, "Film", Environment.DIRECTORY_MOVIES),
                ).forEachIndexed { i, (icon, label, dir) ->
                    val path = "$home/$dir"
                    NavRow(icon, label, last = i == 5, onLong = { s.newTab(path) }) { s.go(t, path) }
                }
            }
        }

        item(key = "set-h") { SectionLabel("Pengaturan") }
        item(key = "set") {
            Group {
                SwitchRow("Tampilkan file tersembunyi", "File dan folder yang namanya diawali titik", s.showHidden) { s.toggleHidden() }
                SwitchRow(
                    "Mode root",
                    when {
                        s.rootMode -> "Aktif. Semua operasi berjalan sebagai root"
                        s.rootPresent -> "Root terdeteksi. Aktifkan untuk membuka folder sistem"
                        else -> "Perangkat ini belum di-root"
                    },
                    s.rootMode, enabled = s.rootPresent,
                ) { s.setRoot(it) }
                NavRow(Icons.Rounded.Info, "Tentang aplikasi", trailing = "v${s.versionName}", last = true) { s.aboutOpen = true }
            }
        }
        item(key = "hint") {
            Text(
                "Tekan lama lokasi untuk membukanya di tab baru",
                fontSize = 12.sp, color = p.ink3, modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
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
        Triple("Audio", m[2], p.audio), Triple("Lainnya", other, p.ink3),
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
