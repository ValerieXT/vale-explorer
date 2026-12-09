package com.vale.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Satu baris di penjelajah arsip: folder (tersirat atau tercatat) atau file. */
private class ArcNode(val name: String, val path: String, val entry: ArcEntry?, val isDir: Boolean)

@Composable
fun ArchiveViewer(s: AppState, f: FItem) {
    val p = pal
    val ctx = LocalContext.current
    var password by remember(f.path) { mutableStateOf<String?>(null) }
    var prefix by remember(f.path) { mutableStateOf("") }
    val handle by produceState<Result<Arc.Handle>?>(null, f.path, password) {
        value = withContext(Dispatchers.IO) { runCatching { Arc.open(Fs.readable(ctx, f), password).also { it.entries } } }
    }
    // Tangkap nilainya supaya yang ditutup adalah arsip lama, bukan yang baru dibuka.
    val opened = handle
    DisposableEffect(opened) { onDispose { opened?.getOrNull()?.close() } }
    BackHandler { if (prefix.isNotEmpty()) prefix = prefix.substringBeforeLast('/', "") else s.archive = null }

    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val h = handle?.getOrNull()
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.Close, "Tutup") { s.archive = null }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(f.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    h?.let { a ->
                        val files = a.entries.filter { !it.isDir }
                        "${a.format} · ${files.size} file · ${Fs.size(files.sumOf { it.size })} → ${Fs.size(f.size)}"
                    } ?: Fs.size(f.size),
                    fontSize = 12.sp, color = p.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = p.line, thickness = 0.5.dp)

        val r = handle
        when {
            r == null -> Box(Modifier.weight(1f)) { Spinner() }
            r.exceptionOrNull() is ArcPasswordException -> PasswordAsk(Modifier.weight(1f)) { password = it }
            r.isFailure -> Box(Modifier.weight(1f)) { Empty(r.exceptionOrNull()?.message ?: "Arsip tidak bisa dibuka") }
            else -> {
                val a = r.getOrThrow()
                val nodes = remember(a, prefix) { level(a.entries, prefix) }
                // Jalur di dalam arsip: ketuk untuk naik.
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val parts = listOf("" to f.name) + prefix.split('/').filter { it.isNotEmpty() }.runningReduce { acc, s2 -> "$acc/$s2" }.map { it to it.substringAfterLast('/') }
                    parts.forEachIndexed { i, (path, label) ->
                        if (i > 0) Text("/", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = p.ink3)
                        Text(
                            label, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1,
                            color = if (i == parts.lastIndex) p.ink else p.ink2,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).press { prefix = path }.padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
                    if (nodes.isEmpty()) item { Empty("Folder ini kosong") }
                    items(nodes, key = { it.path }) { n ->
                        Column {
                            Row(
                                Modifier.fillMaxWidth().rowPress { if (n.isDir) prefix = n.path else n.entry?.let { s.openArchiveEntry(f, it, password) } }
                                    .height(60.dp).padding(start = 16.dp, end = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val k = if (n.isDir) Kind.DIR else Fs.kindOf(n.name.substringAfterLast('.', "").lowercase())
                                Box(
                                    Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(if (n.isDir) p.accent.copy(alpha = 0.13f) else p.surface2),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(kindIcon(k), null, tint = if (n.isDir) p.accent else p.ink2, modifier = Modifier.size(20.dp)) }
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(n.name, fontSize = 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                        if (n.entry?.encrypted == true) Icon(Icons.Rounded.Lock, "Terkunci", tint = p.ink3, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                                    }
                                    n.entry?.takeIf { !n.isDir }?.let { e ->
                                        Text(
                                            Fs.size(e.size) + (if (e.packed in 1 until e.size) " · dikompres ${Fs.size(e.packed)}" else "") + (if (e.modified > 0) " · ${Fs.date(e.modified)}" else ""),
                                            fontSize = 12.sp, color = p.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Box(Modifier.padding(start = 68.dp).fillMaxWidth().height(0.5.dp).background(p.line))
                        }
                    }
                }
                HorizontalDivider(color = p.line, thickness = 0.5.dp)
                Row(Modifier.fillMaxWidth().background(p.surface).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (prefix.isEmpty()) {
                        Btn("Ekstrak di sini", Modifier.weight(1f), primary = false) { s.archive = null; s.extractArchive(f, newFolder = false, password) }
                        Btn("Ekstrak ke folder", Modifier.weight(1f)) { s.archive = null; s.extractArchive(f, newFolder = true, password) }
                    } else {
                        Btn("Ekstrak folder ini", Modifier.weight(1f)) { s.archive = null; s.extractArchive(f, newFolder = true, password, sub = prefix) }
                    }
                }
            }
        }
    }
}

/** Isi satu tingkat di dalam arsip; folder yang hanya tersirat dari path file tetap tampil. */
private fun level(entries: List<ArcEntry>, prefix: String): List<ArcNode> {
    val pre = if (prefix.isEmpty()) "" else "$prefix/"
    val out = LinkedHashMap<String, ArcNode>()
    entries.filter { it.path.startsWith(pre) && it.path != prefix }.forEach { e ->
        val rest = e.path.removePrefix(pre)
        val head = rest.substringBefore('/')
        val path = pre + head
        if ('/' in rest || e.isDir) out.putIfAbsent(path, ArcNode(head, path, entries.firstOrNull { it.path == path && it.isDir }, true))
        else out[path] = ArcNode(head, path, e, false)
    }
    return out.values.sortedWith(compareByDescending<ArcNode> { it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

@Composable
private fun PasswordAsk(modifier: Modifier, onOk: (String) -> Unit) {
    val p = pal
    var v by remember { mutableStateOf("") }
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.Lock, null, tint = p.ink3, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        Text("Arsip ini dikunci kata sandi", fontSize = 15.sp, color = p.ink)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            v, { v = it }, singleLine = true, label = { Text("Kata sandi") }, shape = RoundedCornerShape(10.dp),
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Btn("Buka", Modifier.fillMaxWidth()) { if (v.isNotEmpty()) onOk(v) }
        Spacer(Modifier.width(1.dp))
    }
}
