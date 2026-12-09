package com.vale.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pemasangan ADB bawaan: satu kali per HP, setelah itu Vale Explorer menyambung sendiri. */
@Composable
fun AdbSetupScreen(s: AppState) {
    val p = pal
    val st by LocalAdb.state.collectAsState()
    BackHandler { s.adbSetupOpen = false }
    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.ArrowBackIosNew, "Kembali", size = 20) { s.adbSetupOpen = false }
            Text("Mode ADB", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = p.ink)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Buka Android/data dan Android/obb tanpa root. Vale Explorer menyambung sendiri ke Wireless debugging, seperti iADB, jadi tidak perlu aplikasi lain.",
                fontSize = 14.sp, color = p.ink2, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )

            if (!LocalAdb.supported) {
                Notice("ADB bawaan butuh Android 11 ke atas. Di HP ini pakai Shizuku di bawah.")
            } else {
                SectionLabel("ADB bawaan")
                Group {
                    Step(1, "Sambungkan HP ke Wi-Fi", "Internet tidak wajib. Wireless debugging hanya menyala saat ada Wi-Fi.")
                    Step(2, "Nyalakan Wireless debugging", "Pengaturan → Opsi pengembang → Wireless debugging.")
                    Step(3, "Ketuk “Pasangkan perangkat dengan kode pasangan”", "Lalu ketik 6 digit kodenya di notifikasi Vale Explorer yang muncul di atas layar.", last = true)
                }
                Spacer(Modifier.height(4.dp))
                AdbStatus(st)
                if (st == LocalAdb.St.Connected) Btn("Selesai", Modifier.fillMaxWidth()) { s.adbSetupOpen = false }
                else Btn("Mulai pemasangan", Modifier.fillMaxWidth()) { s.startPairing() }

                SectionLabel("Layar terbagi")
                ManualPair(s)

                if (LocalAdb.paired(s.ctx)) {
                    SectionLabel("Perangkat ini")
                    Group { NavRow(Icons.Rounded.LinkOff, "Lupakan pasangan ADB", "Pasangkan ulang kalau sambungan selalu ditolak", last = true) { s.forgetAdb() } }
                }
            }

            SectionLabel("Alternatif")
            Group {
                NavRow(Icons.Rounded.Extension, "Pakai Shizuku", "Kalau Shizuku sudah terpasang dan berjalan", last = true) { s.useShizuku() }
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, sub: String, last: Boolean = false) {
    val p = pal
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Text("$n", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.accentInk)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontSize = 15.sp, color = p.ink)
            Text(sub, fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
    if (!last) Hairline(52)
}

@Composable
private fun AdbStatus(st: LocalAdb.St) {
    val p = pal
    val (title, desc, tone, busy) = when (st) {
        LocalAdb.St.Idle -> return
        LocalAdb.St.Searching -> Quad("Mencari layanan pasangan", "Buka dialog kode pasangan di Wireless debugging.", null, true)
        LocalAdb.St.WaitCode -> Quad("Siap dipasangkan", "Ketuk Masukkan kode di notifikasi Vale Explorer.", p.warn, false)
        LocalAdb.St.Pairing -> Quad("Memasangkan", "Tunggu sebentar.", null, true)
        LocalAdb.St.Connecting -> Quad("Menyambung", "Mencari port Wireless debugging.", null, true)
        LocalAdb.St.Connected -> Quad("Tersambung", "Mode ADB aktif. Android/data dan Android/obb sekarang bisa dibuka.", p.ok, false)
        is LocalAdb.St.Failed -> Quad("Belum berhasil", st.message, p.bad, false)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(14.dp), color = p.ink2, strokeWidth = 2.dp, trackColor = p.surface2)
                Spacer(Modifier.width(8.dp))
            }
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tone ?: p.ink)
        }
        Text(desc, fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

private data class Quad(val a: String, val b: String, val c: Color?, val d: Boolean)

@Composable
private fun ManualPair(s: AppState) {
    val p = pal
    var port by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Kalau Pengaturan dan Vale Explorer terbuka berdampingan, ketik port (angka setelah titik dua) dan kode pasangan di sini.",
            fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true,
                label = { Text("Port") }, shape = RoundedCornerShape(10.dp), colors = colors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(
                code, { code = it.filter(Char::isDigit).take(6) }, Modifier.weight(1f), singleLine = true,
                label = { Text("Kode") }, shape = RoundedCornerShape(10.dp), colors = colors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        }
        Btn("Pasangkan", Modifier.fillMaxWidth(), primary = false) {
            val pt = port.toIntOrNull()
            if (pt == null || code.length != 6) s.toast("Isi port dan 6 digit kode") else s.manualPair(pt, code)
        }
    }
}

@Composable
private fun Notice(text: String) {
    val p = pal
    Text(
        text, fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(horizontal = 12.dp, vertical = 10.dp),
    )
}
