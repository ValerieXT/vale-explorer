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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlin.math.roundToInt

private const val DEV_NAME = "Valerie Xaviera"
private const val DEV_WA = "+628 1818 7373 49"
private const val DEV_WA_LINK = "https://wa.me/6281818737349"
private val brand = Color(0xFF2F5BEA)

/** Tentang aplikasi: susunan dan alur update sama dengan Kasir BSJ. */
@Composable
fun AboutScreen(s: AppState) {
    val p = pal
    BackHandler { s.aboutOpen = false }
    LaunchedEffect(Unit) { if (s.upd == Upd.Idle && s.autoUpd) s.checkUpdate() }
    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.ArrowBackIosNew, "Kembali", size = 20) { s.aboutOpen = false }
            Text("Tentang aplikasi", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = p.ink)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.padding(start = 2.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(60.dp).clip(RoundedCornerShape(15.dp)).background(brand), contentAlignment = Alignment.Center) {
                    Text("VE", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Vale Explorer", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, color = p.ink)
                    Text("Versi ${s.versionName}", fontSize = 14.sp, color = p.ink3, modifier = Modifier.padding(top = 2.dp))
                }
            }

            AboutH("Pembaruan")
            Group {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    UpdateBody(s)
                }
                Hairline(0)
                SwitchRow("Cek update otomatis", "Tawarkan update saat aplikasi dibuka", s.autoUpd, last = true) { s.setAutoUpdate(it) }
            }

            AboutH("Pengembang")
            Group {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("© ${Calendar.getInstance().get(Calendar.YEAR)} $DEV_NAME", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
                    Text("Dikembangkan untuk pengguna Android", fontSize = 13.sp, color = p.ink2, modifier = Modifier.padding(top = 2.dp))
                }
                Hairline(0)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).rowPress { s.openUrl(DEV_WA_LINK) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Chat, null, tint = p.ok, modifier = Modifier.size(20.dp))
                    Text("WhatsApp", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    Text(DEV_WA, fontSize = 13.sp, color = p.ink2)
                    Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3, modifier = Modifier.size(16.dp))
                }
            }

            Text(
                "Pengelola file untuk Android: penyimpanan internal, kartu SD, dan sistem berkas root.",
                fontSize = 13.sp, color = p.ink3, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun AboutH(text: String) {
    Text(text, fontSize = 13.sp, color = pal.ink3, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
}

private fun mb(b: Long) = String.format(java.util.Locale("id"), "%.1f MB", b / 1048576.0)

@Composable
private fun UpdateBody(s: AppState) {
    val p = pal
    val v = s.versionName
    val rel = s.release
    when (val st = s.upd) {
        Upd.Idle -> { UpdRow("Pembaruan aplikasi", "Terpasang v$v. Periksa apakah ada versi baru."); Btn("Cek update", Modifier.fillMaxWidth()) { s.checkUpdate() } }
        Upd.Checking -> UpdRow("Memeriksa update", "Menghubungi server, tunggu sebentar.", busy = true)
        Upd.Latest -> {
            UpdRow("Sudah versi terbaru", "Terpasang v$v" + (rel?.let { " · terbaru di server v${it.name}" } ?: " · belum ada update diterbitkan"), p.ok)
            Btn("Cek lagi", Modifier.fillMaxWidth(), primary = false) { s.checkUpdate() }
        }
        Upd.Available -> {
            UpdRow("Update tersedia: v${rel?.name}", "Terpasang v$v" + (rel?.size?.takeIf { it > 0 }?.let { " · ukuran ${mb(it)}" } ?: ""), p.warn)
            rel?.notes?.takeIf { it.isNotBlank() }?.let { Note("Yang baru", it) }
            Btn("Unduh dan pasang", Modifier.fillMaxWidth()) { s.download() }
        }
        is Upd.Downloading -> {
            val pct = if (st.total > 0) (st.got * 100f / st.total).coerceIn(0f, 100f) else null
            UpdRow(
                "Mengunduh update" + (pct?.let { " · ${it.roundToInt()}%" } ?: ""),
                mb(st.got) + (if (st.total > 0) " dari ${mb(st.total)}" else "") + " · jangan tutup aplikasi",
            )
            val m = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
            if (pct != null) LinearProgressIndicator({ pct / 100f }, m, color = p.accent, trackColor = p.surface2, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
            else LinearProgressIndicator(m, color = p.accent, trackColor = p.surface2)
        }
        Upd.Installing -> {
            UpdRow("Memasang update", "Jika muncul konfirmasi, tekan Perbarui / Install.", busy = true)
            Note(null, "Aplikasi akan tertutup sendiri setelah update terpasang. Buka lagi Vale Explorer, file kamu tidak tersentuh.")
            Btn("Pasang ulang", Modifier.fillMaxWidth(), primary = false) { s.install() }
        }
        Upd.Perm -> {
            UpdRow("Izinkan pemasangan update", "Sekali saja untuk perangkat ini.", p.warn)
            Note(null, "Aktifkan “Izinkan dari sumber ini”. Setelah kembali ke aplikasi, update langsung dipasang.")
            Btn("Buka pengaturan izin", Modifier.fillMaxWidth()) { s.openInstallSettings() }
        }
        Upd.Done -> UpdRow("Update terpasang", "Buka kembali aplikasi jika belum terbuka.", p.ok)
        is Upd.Error -> {
            UpdRow("Update gagal", st.message, p.bad)
            Btn("Coba lagi", Modifier.fillMaxWidth(), primary = false) { if (st.retryDownload && rel != null) s.download() else s.checkUpdate() }
        }
    }
}

@Composable
private fun UpdRow(title: String, desc: String?, tone: Color? = null, busy: Boolean = false) {
    val p = pal
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(14.dp), color = p.ink2, strokeWidth = 2.dp, trackColor = p.surface2)
                Spacer(Modifier.width(8.dp))
            }
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tone ?: p.ink)
        }
        if (desc != null) Text(desc, fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun Note(title: String?, text: String) {
    val p = pal
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.surface2).padding(horizontal = 12.dp, vertical = 10.dp)) {
        if (title != null) Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(bottom = 2.dp))
        Text(text, fontSize = 13.sp, color = p.ink2, lineHeight = 18.sp)
    }
}
