package com.vale.explorer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.lazy.items
import java.io.File
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.runtime.produceState
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Permintaan membuka layar Kirim File ([send] dengan daftar file) atau Terima File. */
class BeamReq(val send: Boolean, val files: List<Outgoing> = emptyList())

private val beamPerms =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

/** Opsional: tanpa izin Bluetooth radar tetap jalan lewat Wi-Fi Direct saja, hanya lebih lambat. */
private val blePerms =
    if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) else emptyArray()

@Composable
fun BeamScreen(s: AppState, req: BeamReq) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(beamPerms.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) }
    var wifi by remember { mutableStateOf(Beam.wifiOn(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = beamPerms.all { p -> ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED }
    }
    LaunchedEffect(Unit) {
        if (!granted || blePerms.any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }) ask.launch(beamPerms + blePerms)
    }
    // Wi-Fi dinyalakan dari panel sistem; pantau sampai aktif.
    LaunchedEffect(wifi) { while (!wifi) { kotlinx.coroutines.delay(600); wifi = Beam.wifiOn(ctx) } }
    val ready = granted && wifi
    DisposableEffect(ready) {
        if (ready) { if (req.send) Beam.startScanning(ctx) else Beam.startReceiving(ctx) }
        onDispose { Beam.stop() }
    }
    val st by Beam.state.collectAsState()
    SubScreen(if (req.send) "Kirim File" else "Terima File", { s.beam = null }) {
        Box(Modifier.weight(1f).fillMaxWidth()) { when {
            !granted -> Gate(Icons.Rounded.Wifi, "Izinkan akses perangkat sekitar", "Dibutuhkan untuk menemukan HP lain dan menyambung lewat Wi-Fi Direct. Tidak memakai internet.", "Izinkan") { ask.launch(beamPerms + blePerms) }
            !wifi -> Gate(Icons.Rounded.Wifi, "Nyalakan Wi-Fi", "Wi-Fi hanya perlu menyala, tidak harus tersambung ke jaringan mana pun.", "Nyalakan Wi-Fi") {
                runCatching { ctx.startActivity(Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)) }
            }
            req.send -> SendBody(s, req)
            else -> ReceiveBody(s)
        } }
        // Tetap ada saat Wi-Fi mati atau izin ditolak, karena jalur ini tidak memakai Wi-Fi Direct.
        if (req.send && st !is BeamSt.Linked && st !is BeamSt.Connecting) ShareRow { s.shareOut(req.files) }
    }
}

@Composable
private fun Gate(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, action: String, onClick: () -> Unit) {
    val p = pal
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(34.dp))
        }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 20.dp), textAlign = TextAlign.Center)
        Text(sub, fontSize = 14.sp, color = p.ink2, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(24.dp))
        Btn(action, Modifier.fillMaxWidth()) { onClick() }
    }
}

// ---------------- pengirim ----------------

@Composable
private fun SendBody(s: AppState, req: BeamReq) {
    val p = pal
    val ctx = LocalContext.current
    val st by Beam.state.collectAsState()
    val peers by Beam.peers.collectAsState()
    val turboOk = remember { Beam.turboSupported(ctx) }
    var turbo by remember { mutableStateOf(turboOk) }
    val total = req.files.sumOf { it.size }
    AnimatedContent(st is BeamSt.Idle || st is BeamSt.Ready, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "send") { scanning ->
        if (scanning) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${req.files.size} file · ${Fs.size(total)}", fontSize = 14.sp, color = p.ink2, modifier = Modifier.padding(top = 4.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                RadarField(peers) { peer -> Beam.send(ctx, peer, req.files, turbo) }
            }
            Text(
                if (peers.isEmpty()) "Mencari penerima di sekitar…" else "Ketuk penerima untuk mengirim",
                fontSize = 15.sp, color = p.ink, fontWeight = FontWeight.Medium,
            )
            Text("Penerima membuka Terima File di Vale Explorer", fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
            BtHint()
            // Cadangan kalau penerima tidak muncul di radar: pindai QR di layar penerima.
            Row(
                Modifier.padding(bottom = 12.dp).clip(RoundedCornerShape(20.dp)).background(p.accent.copy(alpha = 0.14f))
                    .press { scanQr(ctx) { peer -> Beam.send(ctx, peer, req.files, turbo) } }.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.QrCodeScanner, null, tint = p.accentInk, modifier = Modifier.size(18.dp))
                Text("Pindai QR penerima", fontSize = 14.sp, color = p.accentInk, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
            }
            TurboRow(turbo, turboOk) { turbo = it }
        } else if (st is BeamSt.Linked) ChatView(s, st as BeamSt.Linked) else Progress(s, st)
    }
}

/** Status Bluetooth LE di bawah radar; kalau Bluetooth mati, ketuk untuk menyalakannya lewat dialog sistem. */
@Composable
private fun BtHint() {
    val p = pal
    val ctx = LocalContext.current
    val on by produceState(Beam.bluetoothOn(ctx)) { while (true) { value = Beam.bluetoothOn(ctx); kotlinx.coroutines.delay(1_000) } }
    val status by Beam.bleStatus.collectAsState()
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    fun turnOn() {
        runCatching { enable.launch(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
            .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } }
    }
    // Sekali saat layar dibuka: tawarkan menyalakan Bluetooth, seperti aplikasi berbagi lain.
    LaunchedEffect(Unit) { if (!Beam.bluetoothOn(ctx)) turnOn() }
    AnimatedVisibility(!on, enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
        Row(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp).clip(RoundedCornerShape(14.dp)).background(p.warn.copy(alpha = 0.12f))
                .press { turnOn() }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Bluetooth, null, tint = p.warn, modifier = Modifier.size(18.dp))
            Text("Nyalakan Bluetooth agar perangkat muncul seketika di radar", fontSize = 13.sp, color = p.ink, lineHeight = 17.sp,
                modifier = Modifier.padding(start = 10.dp))
        }
    }
    if (on && status.isNotEmpty()) Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Bluetooth, null, tint = p.ink3, modifier = Modifier.size(14.dp))
        Text(status, fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(start = 4.dp), style = TextStyle(fontFeatureSettings = "tnum"))
    }
}

/** Jalan lain tanpa Vale Explorer di HP penerima: lembar Bagikan Android. */
@Composable
private fun ShareRow(onClick: () -> Unit) {
    val p = pal
    Row(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface)
            .rowPress { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Share, null, tint = p.accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Bagikan", fontSize = 15.sp, color = p.ink, fontWeight = FontWeight.Medium)
            Text("WhatsApp dan lainnya, penerima tidak perlu Vale Explorer", fontSize = 12.sp, color = p.ink3, lineHeight = 16.sp)
        }
    }
}

/** Baris Kirim Turbo: abu-abu dan tidak bisa diaktifkan kalau perangkat tidak mendukung. */
@Composable
private fun TurboRow(on: Boolean, supported: Boolean, onChange: (Boolean) -> Unit) {
    val p = pal
    Row(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface)
            .rowPress { if (supported) onChange(!on) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (supported && on) p.warn else p.ink3
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Bolt, null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("Kirim Turbo", fontSize = 15.sp, color = if (supported) p.ink else p.ink3, fontWeight = FontWeight.Medium)
            Text(
                if (supported) "Wi-Fi Direct 5 GHz, 4 jalur paralel" else "Perangkat ini tidak mendukung Wi-Fi Direct 5 GHz",
                fontSize = 12.sp, color = p.ink3, lineHeight = 16.sp,
            )
        }
        IosSwitch(on && supported, supported)
    }
}

/** Radar: sapuan berputar dari diri sendiri di tengah; penerima muncul di posisi tetap dengan pegas. */
@Composable
private fun RadarField(peers: List<Peer>, onPick: (Peer) -> Unit) {
    val p = pal
    val inf = rememberInfiniteTransition(label = "radar")
    val angle by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "a")
    val pulse by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "p")
    BoxWithConstraints(Modifier.padding(16.dp).widthIn(max = 380.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        Box(Modifier.size(side), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                val c = center
                listOf(1f, 0.72f, 0.44f).forEach { drawCircle(p.accent.copy(alpha = 0.14f), r * it - 1, c, style = Stroke(1.dp.toPx())) }
                // Denyut keluar dari pusat
                for (k in 0..1) {
                    val ph = (pulse + k / 2f) % 1f
                    drawCircle(p.accent.copy(alpha = (1 - ph) * 0.18f), r * (0.18f + 0.82f * ph), c, style = Stroke(2.dp.toPx()))
                }
                rotate(angle, c) {
                    drawArc(
                        Brush.sweepGradient(0f to Color.Transparent, 0.78f to p.accent.copy(alpha = 0.04f), 1f to p.accent.copy(alpha = 0.32f), center = c),
                        -70f, 70f, true, Offset(c.x - r, c.y - r), Size(r * 2, r * 2),
                    )
                    drawLine(p.accent.copy(alpha = 0.8f), c, Offset(c.x + r, c.y), 2.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            Avatar("Saya", 64.dp, p.accent)
            val half = with(LocalDensity.current) { side.toPx() / 2 }
            peers.forEach { peer ->
                key(peer.ssid) {
                    val h = peer.ssid.hashCode()
                    val a = Math.toRadians(((h ushr 3) % 360).toDouble())
                    val d = half * (0.52f + ((h ushr 11) % 30) / 100f)
                    PeerChip(peer, Modifier.offset { IntOffset((cos(a) * d).roundToInt(), (sin(a) * d).roundToInt()) }) { onPick(peer) }
                }
            }
        }
    }
}

@Composable
private fun PeerChip(peer: Peer, modifier: Modifier, onClick: () -> Unit) {
    val p = pal
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(0.6f, 420f)) }
    val colors = listOf(p.ok, p.video, p.photo, p.audio, p.warn)
    Column(
        modifier.graphicsLayer { val v = 0.6f + 0.4f * enter.value; scaleX = v; scaleY = v; alpha = enter.value.coerceIn(0f, 1f) }
            .clip(RoundedCornerShape(16.dp)).press(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(peer.name, 54.dp, colors[(peer.ssid.hashCode() and 0x7fffffff) % colors.size])
        RawText(peer.name, fontSize = 12.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).widthIn(max = 96.dp))
        if (peer.band5) Text("5 GHz", fontSize = 10.sp, color = p.warn, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Avatar(name: String, size: Dp, color: Color) {
    val initials = name.split(' ', '-', '_').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(color.copy(alpha = 0.95f), color.copy(alpha = 0.7f))))
            .border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { RawText(initials, color = Color.White, fontSize = (size.value * 0.34f).sp, fontWeight = FontWeight.SemiBold) }
}

// ---------------- penerima ----------------

@Composable
private fun ReceiveBody(s: AppState) {
    val p = pal
    val st by Beam.state.collectAsState()
    when (val cur = st) {
        is BeamSt.Idle, is BeamSt.Ready, is BeamSt.Ask -> Box(Modifier.fillMaxSize()) {
          Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { Waves(p.accent, (cur as? BeamSt.Ready)?.name ?: "") }
            val ready = cur as? BeamSt.Ready
            Text(if (cur is BeamSt.Idle) "Menyiapkan Wi-Fi Direct…" else "Siap menerima", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
            if (ready != null) RawText(tr("Terlihat sebagai") + " " + ready.name, fontSize = 14.sp, color = p.ink2, modifier = Modifier.padding(top = 4.dp))
            Text("Minta pengirim membuka Kirim File, lalu mengetuk perangkat ini", fontSize = 12.sp, color = p.ink3, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp))
            if (ready?.band5 == true) Row(Modifier.padding(bottom = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null, tint = p.warn, modifier = Modifier.size(16.dp))
                Text("Turbo siap (5 GHz)", fontSize = 12.sp, color = p.warn, fontWeight = FontWeight.Medium)
            } else Spacer(Modifier.height(24.dp))
            BtHint()
            ready?.qr?.takeIf { it.isNotEmpty() }?.let { QrCard(it) }
            Spacer(Modifier.height(120.dp))
          }
            AnimatedVisibility(cur is BeamSt.Ask, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(spring(1f, 500f)) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                (cur as? BeamSt.Ask)?.let { AskCard(it) }
            }
        }
        is BeamSt.Linked -> ChatView(s, cur)
        else -> Progress(s, cur)
    }
}

/** Gelombang yang memancar dari diri sendiri, tanda sedang terlihat oleh pengirim. */
@Composable
private fun Waves(color: Color, name: String) {
    val inf = rememberInfiniteTransition(label = "waves")
    val t by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "t")
    Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            for (k in 0..2) {
                val ph = (t + k / 3f) % 1f
                drawCircle(color.copy(alpha = (1 - ph) * 0.35f), r * (0.3f + 0.7f * ph), center)
            }
        }
        Avatar(name.ifEmpty { "Saya" }, 96.dp, color)
    }
}

@Composable
private fun AskCard(a: BeamSt.Ask) {
    val p = pal
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.surface).padding(18.dp),
    ) {
        RawText(a.from, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
        Text("ingin mengirim ${a.count} file · ${Fs.size(a.bytes)}", fontSize = 14.sp, color = p.ink2, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Tolak", Modifier.weight(1f), primary = false) { Beam.answer(false) }
            Btn("Terima", Modifier.weight(1f)) { Beam.answer(true) }
        }
    }
}

// ---------------- menyambung, gagal ----------------

@Composable
private fun Progress(s: AppState, st: BeamSt) {
    val p = pal
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(32.dp))
        when (st) {
            is BeamSt.Connecting -> {
                Waves(p.accent, st.to)
                Text("Menyambung ke ${st.to}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.ink, textAlign = TextAlign.Center)
                Text("Menunggu penerima menekan Terima", fontSize = 13.sp, color = p.ink3, modifier = Modifier.padding(top = 4.dp))
            }
            is BeamSt.Failed -> {
                Box(Modifier.size(96.dp).clip(CircleShape).background(p.bad.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = p.bad, modifier = Modifier.size(44.dp))
                }
                Text("Belum berhasil", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 20.dp))
                Text(st.msg, fontSize = 14.sp, color = p.ink2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(24.dp))
                val req = s.beam
                Btn("Coba lagi", Modifier.fillMaxWidth()) {
                    val ctx0 = s.ctx
                    if (req?.send == true) Beam.startScanning(ctx0) else Beam.startReceiving(ctx0)
                }
            }
            else -> Unit
        }
    }
}

// ---------------- sesi chat ----------------

/** Setelah tersambung: kartu kecepatan, riwayat kiriman seperti chat, tombol batal, dan kolom pesan + tombol kirim file lagi. */
@Composable
private fun ChatView(s: AppState, l: BeamSt.Linked) {
    val p = pal
    val items by Beam.chat.collectAsState()
    val live by Beam.live.collectAsState()
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(items.size) { if (items.isNotEmpty()) list.animateScrollToItem(items.size) }
    Column(Modifier.fillMaxSize()) {
        StatsCard(l, live, items)
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "head") {
                RawText(tr("Tersambung dengan") + " " + l.peer, fontSize = 12.sp, color = p.ink3, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            items(items, key = { it.id }) { item ->
                when (item) {
                    is ChatText -> TextBubble(item)
                    is ChatBatch -> BatchBubble(s, item, l.peer)
                }
            }
        }
        AnimatedVisibility(live != null, enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 }, exit = fadeOut(tween(140))) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.bad.copy(alpha = 0.12f))
                    .press { Beam.cancel() }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Close, null, tint = p.bad, modifier = Modifier.size(18.dp))
                Text("Batalkan pengiriman", fontSize = 15.sp, color = p.bad, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
            }
        }
        if (l.alive) InputBar(s) else Row(
            Modifier.fillMaxWidth().background(p.surface).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Sambungan terputus", fontSize = 14.sp, color = p.ink2, modifier = Modifier.weight(1f))
            Btn("Tutup", primary = false) { s.beam = null }
        }
    }
}

/** Kartu atas: jumlah terkirim dan sisa waktu; latar terisi sesuai progres kiriman yang sedang berjalan. */
@Composable
private fun StatsCard(l: BeamSt.Linked, live: Live?, items: List<ChatItem>) {
    val p = pal
    val tint = if (live?.turbo == true) p.warn else p.accent
    val frac by animateFloatAsState(if (live != null && live.total > 0) live.done.toFloat() / live.total else 0f, tween(300, easing = LinearEasing), label = "card")
    val moved = items.filterIsInstance<ChatBatch>().filter { it.st == ChatBatch.DONE }.sumOf { b -> b.files.sumOf { it.size } }
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(92.dp).clip(RoundedCornerShape(22.dp))
            .background(tint.copy(alpha = 0.55f)).drawBehind { drawRect(tint, size = Size(size.width * frac, size.height)) }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Fs.size(live?.done ?: moved), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = Color.White, letterSpacing = (-0.6).sp,
                    style = TextStyle(fontFeatureSettings = "tnum"))
                Text(
                    when { live == null -> if (l.alive) "dipindahkan" else "Terputus"; live.sending -> "terkirim"; else -> "diterima" },
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f),
                )
            }
            if (live != null) Column(horizontalAlignment = Alignment.End) {
                val left = if (live.speed < 1) -1 else ((live.total - live.done) / live.speed).roundToInt()
                Text(if (left < 0) "–" else if (left >= 60) "${left / 60}:${"%02d".format(left % 60)}" else "$left", fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold, color = Color.White, style = TextStyle(fontFeatureSettings = "tnum"))
                RawText(speed(live.speed) + " " + tr("MB/detik") + " · " + tr(if (left >= 60) "mnt tersisa" else "dtk tersisa"),
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
            } else if (live == null && l.alive) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (items.isEmpty()) Icons.Rounded.Wifi else Icons.Rounded.Bolt, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text("Tersambung", fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
private fun TextBubble(m: ChatText) {
    val p = pal
    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.mine) Alignment.CenterEnd else Alignment.CenterStart) {
        RawText(
            m.text, fontSize = 15.sp, color = if (m.mine) Color.White else p.ink,
            modifier = Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(18.dp)).background(if (m.mine) p.accent else p.surface)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun BatchBubble(s: AppState, b: ChatBatch, peer: String) {
    val p = pal
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(1f, 500f)) }
    Column(
        Modifier.fillMaxWidth().graphicsLayer { alpha = enter.value; translationY = (1 - enter.value) * 24.dp.toPx() },
        horizontalAlignment = if (b.mine) Alignment.End else Alignment.Start,
    ) {
        RawText(if (b.mine) tr("Saya") else peer, fontSize = 11.sp, color = p.ink3, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        Column(Modifier.widthIn(max = 320.dp).fillMaxWidth(0.88f).clip(RoundedCornerShape(18.dp)).background(p.surface).padding(vertical = 6.dp)) {
            b.files.forEach { f -> ChatFileRow(s, f, b) }
            if (b.st == ChatBatch.FAILED || b.st == ChatBatch.CANCELLED) Text(
                b.msg.ifEmpty { "Gagal" }, fontSize = 12.sp, color = p.bad, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ChatFileRow(s: AppState, f: ChatFile, b: ChatBatch) {
    val p = pal
    val done = b.st == ChatBatch.DONE
    val local = !f.path.startsWith("content://") && (b.mine || done)
    // File yang masih diterima belum boleh dibaca untuk thumbnail (isinya belum lengkap).
    val item = FItem(f.name, if (local) f.path else "", false, f.size, 0)
    Row(
        Modifier.fillMaxWidth().then(if (done && local) Modifier.rowPress { with(Fs) { s.openFile(File(f.path).toItem()) } } else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileIcon(item, 44.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            RawText(f.name, fontSize = 14.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (b.st == ChatBatch.RUNNING) "${Fs.size(f.done)} / ${Fs.size(f.size)}" else Fs.size(f.size),
                fontSize = 12.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"),
            )
            if (b.st == ChatBatch.RUNNING) {
                val fr by animateFloatAsState(if (f.size > 0) f.done.toFloat() / f.size else 1f, tween(300, easing = LinearEasing), label = "f")
                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(fr).height(3.dp).clip(CircleShape).background(p.accent))
                }
            }
        }
        if (done) Icon(Icons.Rounded.CheckCircle, null, tint = p.ok, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}

/** Kolom pesan; tombol + membuka pemilih file Vale untuk mengirim lagi dalam sesi yang sama. */
@Composable
private fun InputBar(s: AppState) {
    val p = pal
    var text by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(p.accent).press { s.pickOpen = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, "Kirim file", tint = Color.White, modifier = Modifier.size(24.dp))
        }
        androidx.compose.foundation.text.BasicTextField(
            text, { text = it },
            Modifier.weight(1f).padding(horizontal = 8.dp).clip(RoundedCornerShape(22.dp)).background(p.surface2).padding(horizontal = 16.dp, vertical = 12.dp),
            textStyle = TextStyle(color = p.ink, fontSize = 15.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(p.accent),
            maxLines = 4,
            decorationBox = { inner -> Box { if (text.isEmpty()) Text("Tulis pesan", fontSize = 15.sp, color = p.ink3); inner() } },
        )
        AnimatedVisibility(text.isNotBlank(), enter = fadeIn(tween(150)) + androidx.compose.animation.scaleIn(tween(180), 0.9f), exit = fadeOut(tween(120))) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(p.accent).press { Beam.say(text.trim()); text = "" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.Send, "Kirim", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private fun speed(bytesPerSec: Double) = "%.1f".format(I18n.locale, bytesPerSec / (1 shl 20))

/** Kode QR penerima di atas latar putih (kontras tetap terbaca di tema gelap). */
@Composable
private fun QrCard(text: String) {
    val p = pal
    val img = remember(text) {
        runCatching {
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
            val bmp = android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
            for (x in 0 until m.width) for (y in 0 until m.height) bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            bmp.asImageBitmap()
        }.getOrNull()
    } ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 4.dp)) {
        Text("Tidak muncul di radar pengirim? Pindai QR ini", fontSize = 12.sp, color = p.ink3, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp))
        Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp)) {
            androidx.compose.foundation.Image(img, "Kode QR", Modifier.size(180.dp), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        }
    }
}

/** Pindai QR penerima dengan pemindai Google (tanpa izin kamera di aplikasi ini). */
private fun scanQr(ctx: android.content.Context, onPeer: (Peer) -> Unit) {
    val opts = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
    com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(ctx, opts).startScan()
        .addOnSuccessListener { b ->
            val peer = b.rawValue?.let { Beam.peerFromQr(it) }
            if (peer != null) onPeer(peer)
            else android.widget.Toast.makeText(ctx, tr("Ini bukan QR Terima File Vale Explorer"), android.widget.Toast.LENGTH_SHORT).show()
        }
        .addOnFailureListener { e -> android.widget.Toast.makeText(ctx, e.message ?: tr("Pemindai QR tidak tersedia"), android.widget.Toast.LENGTH_SHORT).show() }
}