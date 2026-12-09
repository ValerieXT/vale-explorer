package com.vale.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Penampil dan editor teks: bisa membuka file sistem lewat root (build.prop, hosts, config). */
@Composable
fun TextViewer(s: AppState, f: FItem) {
    val p = pal
    var field by remember(f.path) { mutableStateOf<TextFieldValue?>(null) }
    var cut by remember(f.path) { mutableStateOf(false) }
    var err by remember(f.path) { mutableStateOf<String?>(null) }
    var edit by remember(f.path) { mutableStateOf(false) }
    var original by remember(f.path) { mutableStateOf("") }

    LaunchedEffect(f.path) {
        try {
            val (text, truncated) = withContext(Dispatchers.IO) { Fs.readText(f.path) }
            original = text; cut = truncated; field = TextFieldValue(text)
        } catch (e: Exception) { err = e.message ?: "Gagal membaca file" }
    }
    BackHandler { if (edit) edit = false else s.viewer = null }

    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.Close, "Tutup") { s.viewer = null }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(f.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    Fs.size(f.size) + (if (cut) " · hanya 512 KB pertama" else "") + (if (edit) " · mode ubah" else ""),
                    fontSize = 12.sp, color = p.ink3, maxLines = 1,
                )
            }
            val v = field
            if (v != null && !cut) {
                if (edit) TextBtn(if (v.text == original) "Selesai" else "Simpan") {
                    if (v.text == original) edit = false
                    else s.saveText(f, v.text) { original = v.text; edit = false }
                } else TextBtn("Ubah") { edit = true }
            }
        }
        HorizontalDivider(color = p.line, thickness = 0.5.dp)
        val v = field
        when {
            err != null -> Empty(err!!)
            v == null -> Spinner()
            else -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                BasicTextField(
                    v, { field = it }, readOnly = !edit,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = p.ink),
                    cursorBrush = SolidColor(p.accent),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
}
