package com.myplayer.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val AUDIO_EXT = setOf(
    "mp3", "m4a", "aac", "wav", "flac", "ogg", "oga", "opus", "amr", "wma", "mka", "m4b", "3ga", "mid", "midi",
)
private val VIDEO_EXT = setOf(
    "mp4", "mkv", "webm", "3gp", "avi", "mov", "m4v", "ts", "mpg", "mpeg", "flv", "wmv", "mts", "m2ts",
)

/** 0 = مش ميديا، 1 = صوت، 2 = فيديو */
private fun mediaKind(f: File): Int {
    val ext = f.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        ext in AUDIO_EXT -> 1
        ext in VIDEO_EXT -> 2
        else -> 0
    }
}

private data class FileNode(val file: File, val isDir: Boolean, val mediaCount: Int)

private fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            if (ca != cb) return ca.compareTo(cb)
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

private fun listDir(dir: File): List<FileNode> {
    val kids = dir.listFiles() ?: return emptyList()
    val out = ArrayList<FileNode>()
    for (k in kids) {
        if (k.name.startsWith(".")) continue
        if (k.isDirectory) {
            out.add(FileNode(k, true, -1))
        } else if (mediaKind(k) != 0) {
            out.add(FileNode(k, false, 0))
        }
    }
    return out.sortedWith { x, y ->
        if (x.isDir != y.isDir) {
            if (x.isDir) -1 else 1
        } else {
            naturalCompare(x.file.name.lowercase(Locale.ROOT), y.file.name.lowercase(Locale.ROOT))
        }
    }
}

private fun countMedia(dir: File): Int {
    return dir.listFiles()?.count { !it.isDirectory && !it.name.startsWith(".") && mediaKind(it) != 0 } ?: 0
}

private fun collectMedia(dir: File, depth: Int, out: MutableList<File>) {
    if (depth > 8 || out.size > 3000) return
    val kids = dir.listFiles()?.filter { !it.name.startsWith(".") }
        ?.sortedWith { x, y -> naturalCompare(x.name.lowercase(Locale.ROOT), y.name.lowercase(Locale.ROOT)) }
        ?: return
    for (k in kids) if (!k.isDirectory && mediaKind(k) != 0) out.add(k)
    for (k in kids) if (k.isDirectory) collectMedia(k, depth + 1, out)
}

private fun entryOf(vm: PlayerViewModel, f: File): MediaEntry {
    val known = vm.entryForPath(f.absolutePath)
    if (known != null) return known
    return MediaEntry(
        key = "f:" + f.absolutePath,
        uri = Uri.fromFile(f),
        title = f.nameWithoutExtension,
        artist = "",
        album = "",
        folder = f.parentFile?.name ?: "",
        durationMs = 0L,
        isVideo = mediaKind(f) == 2,
        dateAdded = f.lastModified() / 1000L,
        path = f.absolutePath,
    )
}

private fun hasAllFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else true
}

private fun openAllFilesSettings(ctx: android.content.Context) {
    if (Build.VERSION.SDK_INT < 30) return
    try {
        val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
        ctx.startActivity(i)
    } catch (e: Exception) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        } catch (e2: Exception) {
            AppLog.log("FILES", "could not open all-files settings", e2)
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

@Composable
fun FilesScreen(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var granted by remember { mutableStateOf(hasAllFilesAccess()) }
    LaunchedEffect(granted) {
        while (!granted) {
            delay(600)
            granted = hasAllFilesAccess()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val type = ctx.contentResolver.getType(uri) ?: ""
            vm.playExternal(uri, type.startsWith("video"))
        }
    }

    val internalRoot = remember { Environment.getExternalStorageDirectory() }
    val roots = remember {
        val list = ArrayList<Pair<Int, File>>()
        list.add(Pair(R.string.files_internal, internalRoot))
        try {
            for (d in ctx.getExternalFilesDirs(null)) {
                if (d == null) continue
                val p = d.absolutePath.substringBefore("/Android")
                if (!p.startsWith(internalRoot.absolutePath) && File(p).exists()) {
                    list.add(Pair(R.string.files_sd, File(p)))
                }
            }
        } catch (e: Exception) {
            AppLog.log("FILES", "sd detect failed", e)
        }
        list
    }

    fun volumeRoot(path: String): File {
        for ((_, r) in roots) if (path == r.absolutePath || path.startsWith(r.absolutePath + "/")) return r
        return internalRoot
    }

    val startPath = remember {
        val last = vm.lastFilesFolder()
        if (last != null && File(last).isDirectory) last else internalRoot.absolutePath
    }
    val path = vm.filesPath ?: startPath
    val rootFile = volumeRoot(path)

    var nodes by remember { mutableStateOf<List<FileNode>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var playlistDialog by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(path, granted, reload) {
        selected = emptySet()
        if (granted) {
            val first = withContext(Dispatchers.IO) { listDir(File(path)) }
            nodes = first
            // عدد الميديا في كل فولدر بيتحسب بعد ما القائمة تظهر، على دفعات
            val dirs = first.filter { it.isDir }
            val counts = HashMap<String, Int>()
            var i = 0
            while (i < dirs.size) {
                val batch = dirs.subList(i, minOf(i + 6, dirs.size))
                withContext(Dispatchers.IO) {
                    for (d in batch) counts[d.file.absolutePath] = countMedia(d.file)
                }
                nodes = first.map { n -> if (n.isDir && counts.containsKey(n.file.absolutePath)) n.copy(mediaCount = counts[n.file.absolutePath] ?: 0) else n }
                i += 6
            }
        }
    }

    val files = remember(nodes) { nodes.filter { !it.isDir }.map { it.file } }

    fun goTo(p: String) {
        vm.setFilesFolder(p)
    }

    fun playFiles(list: List<File>, index: Int, shuffle: Boolean = false) {
        if (list.isEmpty()) return
        vm.play(list.map { entryOf(vm, it) }, index, shuffle)
    }

    fun playFolder(dir: File, recursive: Boolean, shuffle: Boolean) {
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                val out = ArrayList<File>()
                if (recursive) {
                    collectMedia(dir, 0, out)
                } else {
                    dir.listFiles()?.filter { !it.isDirectory && !it.name.startsWith(".") && mediaKind(it) != 0 }
                        ?.sortedWith { x, y -> naturalCompare(x.name.lowercase(Locale.ROOT), y.name.lowercase(Locale.ROOT)) }
                        ?.let { out.addAll(it) }
                }
                out
            }
            if (found.isEmpty()) {
                vm.message = UiMessage(R.string.files_empty)
            } else {
                playFiles(found, 0, shuffle)
            }
        }
    }

    BackHandler(enabled = !vm.showPlayer) {
        if (selected.isNotEmpty()) {
            selected = emptySet()
        } else if (granted && path != rootFile.absolutePath) {
            val parent = File(path).parentFile
            goTo(if (parent != null && (parent.absolutePath.startsWith(rootFile.absolutePath))) parent.absolutePath else rootFile.absolutePath)
        } else {
            vm.showFiles = false
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column(modifier = Modifier.navigationBarsPadding()) {
                if (vm.currentItem != null && !vm.showPlayer && !vm.isStatusPlaying) MiniPlayer(vm)
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // ----- الشريط العلوي -----
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected.isEmpty()) {
                    IconButton(onClick = { vm.showFiles = false }) { Ico(R.drawable.ic_back, stringResource(R.string.back)) }
                    Text(
                        stringResource(R.string.files_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Ico(R.drawable.ic_more, null) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.files_use_picker)) },
                                onClick = {
                                    menu = false
                                    picker.launch(arrayOf("audio/*", "video/*", "application/ogg"))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.refresh)) },
                                onClick = {
                                    menu = false
                                    reload++
                                },
                            )
                        }
                    }
                } else {
                    IconButton(onClick = { selected = emptySet() }) { Ico(R.drawable.ic_close, stringResource(R.string.close)) }
                    Text(
                        stringResource(R.string.files_selected_n, selected.size.toString()),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { selected = files.map { it.absolutePath }.toSet() }) {
                        Ico(R.drawable.ic_check, stringResource(R.string.files_select_all))
                    }
                    IconButton(onClick = {
                        val list = files.filter { selected.contains(it.absolutePath) }
                        selected = emptySet()
                        playFiles(list, 0)
                    }) { Ico(R.drawable.ic_play, stringResource(R.string.play)) }
                    IconButton(onClick = {
                        val list = files.filter { selected.contains(it.absolutePath) }
                        selected = emptySet()
                        for (f in list.reversed()) vm.playNext(entryOf(vm, f))
                    }) { Ico(R.drawable.ic_next, stringResource(R.string.menu_play_next)) }
                    IconButton(onClick = { playlistDialog = true }) {
                        Ico(R.drawable.ic_playlist_add, stringResource(R.string.add_to_playlist_title))
                    }
                }
            }

            if (!granted) {
                FilesPermission(
                    onGrant = { openAllFilesSettings(ctx) },
                    onPicker = { picker.launch(arrayOf("audio/*", "video/*", "application/ogg")) },
                )
            } else {
                // ----- اختصارات -----
                val shortcuts = remember {
                    val list = ArrayList<Pair<String?, File>>()
                    for ((res, r) in roots) list.add(Pair(ctx.getString(res), r))
                    for (n in listOf("Download", "DCIM", "Movies", "Music")) {
                        val f = File(internalRoot, n)
                        if (f.isDirectory) list.add(Pair(n, f))
                    }
                    val wa = listOf(
                        File(internalRoot, "Android/media/com.whatsapp/WhatsApp/Media"),
                        File(internalRoot, "WhatsApp/Media"),
                    ).firstOrNull { it.isDirectory }
                    if (wa != null) list.add(Pair("WhatsApp", wa))
                    list
                }
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shortcuts) { (label, f) ->
                        FilterChip(
                            selected = path == f.absolutePath,
                            onClick = { goTo(f.absolutePath) },
                            label = { Text(label ?: f.name, maxLines = 1) },
                        )
                    }
                }

                // ----- مسار الفولدر -----
                val crumbs = remember(path, rootFile) {
                    val list = ArrayList<Pair<String, String>>()
                    list.add(Pair(rootFile.name.ifEmpty { "/" }, rootFile.absolutePath))
                    var cur = rootFile
                    val rel = path.removePrefix(rootFile.absolutePath).trim('/')
                    if (rel.isNotEmpty()) {
                        for (part in rel.split('/')) {
                            cur = File(cur, part)
                            list.add(Pair(part, cur.absolutePath))
                        }
                    }
                    list
                }
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(crumbs.size) { i ->
                        val (name, p) = crumbs[i]
                        val last = i == crumbs.lastIndex
                        val shown = if (i == 0) {
                            roots.firstOrNull { it.second.absolutePath == p }?.let { ctx.getString(it.first) } ?: name
                        } else name
                        Text(
                            shown,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                            color = if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable(enabled = !last) { goTo(p) }.padding(vertical = 4.dp),
                        )
                        if (!last) {
                            Text("  ›  ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // ----- تشغيل الكل / عشوائي -----
                if (files.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(onClick = { playFiles(files, 0) }, modifier = Modifier.weight(1f)) {
                            Ico(R.drawable.ic_play, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.files_play_all), maxLines = 1)
                        }
                        FilledTonalButton(onClick = { playFiles(files, 0, shuffle = true) }, modifier = Modifier.weight(1f)) {
                            Ico(R.drawable.ic_shuffle, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.shuffle), maxLines = 1)
                        }
                    }
                }

                // ----- القائمة -----
                if (nodes.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.files_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val playingId = vm.currentItem?.mediaId
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(nodes, key = { it.file.absolutePath }) { node ->
                            if (node.isDir) {
                                FolderRow(
                                    node = node,
                                    onOpen = { goTo(node.file.absolutePath) },
                                    onPlay = { playFolder(node.file, recursive = false, shuffle = false) },
                                    onPlaySub = { playFolder(node.file, recursive = true, shuffle = false) },
                                    onShuffle = { playFolder(node.file, recursive = true, shuffle = true) },
                                )
                            } else {
                                val f = node.file
                                val entry = remember(f.absolutePath, vm.libraryLoaded) { entryOf(vm, f) }
                                val isSel = selected.contains(f.absolutePath)
                                val isPlaying = playingId != null && playingId == entry.key
                                FileRow(
                                    file = f,
                                    entry = entry,
                                    selected = isSel,
                                    playing = isPlaying,
                                    onTap = {
                                        if (selected.isNotEmpty()) {
                                            selected = if (isSel) selected - f.absolutePath else selected + f.absolutePath
                                        } else {
                                            playFiles(files, files.indexOf(f).coerceAtLeast(0))
                                        }
                                    },
                                    onLong = {
                                        selected = if (isSel) selected - f.absolutePath else selected + f.absolutePath
                                    },
                                )
                            }
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
    }

    if (playlistDialog) {
        AlertDialog(
            onDismissRequest = { playlistDialog = false },
            title = { Text(stringResource(R.string.add_to_playlist_title)) },
            text = {
                if (vm.playlists.isEmpty()) {
                    Text(stringResource(R.string.files_no_playlists))
                } else {
                    Column {
                        for (name in vm.playlists.keys) {
                            TextButton(onClick = {
                                val keys = files.filter { selected.contains(it.absolutePath) }
                                    .map { entryOf(vm, it).key }
                                    .filter { !it.startsWith("f:") }
                                for (k in keys) vm.addToPlaylist(name, k)
                                vm.message = UiMessage(R.string.files_added_n, keys.size.toString())
                                selected = emptySet()
                                playlistDialog = false
                            }) { Text(name) }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { playlistDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun FilesPermission(onGrant: () -> Unit, onPicker: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Ico(R.drawable.ic_folder, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.files_perm_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.files_perm_body), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.files_perm_hint),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onGrant) { Text(stringResource(R.string.files_perm_grant)) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPicker) { Text(stringResource(R.string.files_use_picker)) }
    }
}

@Composable
private fun FolderRow(
    node: FileNode,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onPlaySub: () -> Unit,
    onShuffle: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Ico(R.drawable.ic_folder, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(node.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (node.mediaCount > 0) {
                Text(
                    stringResource(R.string.files_items_n, node.mediaCount.toString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Ico(R.drawable.ic_more, null) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.files_play_folder)) },
                    onClick = {
                        menu = false
                        onPlay()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.files_play_sub)) },
                    onClick = {
                        menu = false
                        onPlaySub()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.shuffle)) },
                    onClick = {
                        menu = false
                        onShuffle()
                    },
                )
            }
        }
    }
}

@Composable
private fun FileRow(
    file: File,
    entry: MediaEntry,
    selected: Boolean,
    playing: Boolean,
    onTap: () -> Unit,
    onLong: () -> Unit,
) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .pointerInput(file.absolutePath) {
                detectTapGestures(onTap = { onTap() }, onLongPress = { onLong() })
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val inLibrary = !entry.key.startsWith("f:")
        MediaThumb(if (inLibrary) entry else null, entry.isVideo, 48.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                file.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
            )
            val sub = if (entry.durationMs > 0L) {
                formatTime(entry.durationMs) + " · " + formatSize(file.length())
            } else {
                formatSize(file.length())
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected) {
            Ico(R.drawable.ic_check, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}
