package org.nicotine_plus.nicodroid.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.nicotine_plus.nicodroid.R
import org.nicotine_plus.nicodroid.protocol.*
import org.nicotine_plus.nicodroid.ui.components.formatBytes
import org.nicotine_plus.nicodroid.ui.components.formatTime
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita
import org.nicotine_plus.nicodroid.ui.theme.ThemeMode

sealed class PendingDownload {
    data class SingleFile(
        val username: String,
        val fullPath: String,
        val fileName: String,
        val folderName: String,
        val size: Long
    ) : PendingDownload()

    data class SearchFolder(
        val username: String,
        val folderPath: String,
        val shortName: String,
        val files: List<SearchResult>
    ) : PendingDownload()

    data class ProfileFolder(
        val username: String,
        val node: FolderTreeNode
    ) : PendingDownload()
}

@Composable
fun DownloadDestinationDialog(
    pending: PendingDownload,
    currentTreeUri: String,
    currentLabel: String,
    initialCreateUserSubfolder: Boolean,
    onPickFolder: () -> Unit,
    onResetDefault: () -> Unit,
    onConfirm: (rememberChoice: Boolean, createUserSubfolder: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAdwaita.current
    var rememberChoice by remember { mutableStateOf(false) }
    var createUserSubfolder by remember { mutableStateOf(initialCreateUserSubfolder) }

    val titleText = when (pending) {
        is PendingDownload.SingleFile -> "Скачать файл"
        is PendingDownload.SearchFolder -> "Скачать папку (${pending.files.size}+ файлов)"
        is PendingDownload.ProfileFolder -> "Скачать папку (${pending.node.totalFileCount} файлов)"
    }
    val itemLabel = when (pending) {
        is PendingDownload.SingleFile -> pending.fileName
        is PendingDownload.SearchFolder -> pending.shortName
        is PendingDownload.ProfileFolder -> pending.node.name
    }
    val peerName = when (pending) {
        is PendingDownload.SingleFile -> pending.username
        is PendingDownload.SearchFolder -> pending.username
        is PendingDownload.ProfileFolder -> pending.username
    }
    val albumFolder = when (pending) {
        is PendingDownload.SingleFile -> FileHelper.lastFolderName(pending.folderName)
        is PendingDownload.SearchFolder -> FileHelper.lastFolderName(pending.folderPath)
        is PendingDownload.ProfileFolder -> FileHelper.sanitizeName(pending.node.name)
    }
    val baseLabel = currentLabel.ifBlank { "Download/Nicotine+" }.trimEnd('/')
    val previewPath = buildString {
        append(baseLabel)
        if (createUserSubfolder && peerName.isNotBlank()) append("/$peerName")
        if (albumFolder.isNotBlank()) append("/$albumFolder")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleText, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(itemLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text("Папка сохранения:", fontSize = 12.sp, color = palette.textDim)
                Text(
                    text = previewPath,
                    fontSize = 12.sp,
                    color = palette.accent,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickFolder, modifier = Modifier.weight(1f)) {
                        Text("Выбрать папку...", fontSize = 12.sp)
                    }
                    if (currentTreeUri.isNotBlank()) {
                        TextButton(onClick = onResetDefault) {
                            Text("По умолчанию", fontSize = 12.sp)
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { createUserSubfolder = !createUserSubfolder },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Подпапка с именем пира", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (createUserSubfolder) "Пир / Альбом" else "Сразу папка альбома",
                            fontSize = 11.sp,
                            color = palette.textDim
                        )
                    }
                    Switch(
                        checked = createUserSubfolder,
                        onCheckedChange = { createUserSubfolder = it }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { rememberChoice = !rememberChoice }
                ) {
                    Checkbox(checked = rememberChoice, onCheckedChange = { rememberChoice = it })
                    Text("Запомнить выбор (больше не спрашивать)", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(rememberChoice, createUserSubfolder) }) { Text("Скачать") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
fun PreferencesDialog(
    state: SlskState,
    onPickDownloadFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    val cfg = state.config
    var host by remember { mutableStateOf(cfg.serverHost) }
    var port by remember { mutableStateOf(cfg.serverPort.toString()) }
    var username by remember { mutableStateOf(cfg.username) }
    var password by remember { mutableStateOf(cfg.password) }
    var listenPort by remember { mutableStateOf(cfg.listenPort.toString()) }
    var theme by remember { mutableStateOf(cfg.themeMode) }
    var askEveryTime by remember(cfg.rememberDownloadFolder) { mutableStateOf(!cfg.rememberDownloadFolder) }
    var createUserSubfolder by remember(cfg.createUserSubfolder) { mutableStateOf(cfg.createUserSubfolder) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Preferences") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Server Host") }, singleLine = true)
                OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Server Port") }, singleLine = true)
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true)
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true)
                OutlinedTextField(value = listenPort, onValueChange = { listenPort = it }, label = { Text("Listen Port") }, singleLine = true)
                Text("Theme", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { m ->
                        FilterChip(
                            selected = theme == m,
                            onClick = { theme = m; SlskClient.setThemeMode(m) },
                            label = { Text(m.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Text("Download Folder: ${cfg.downloadDirLabel}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickDownloadFolder, modifier = Modifier.weight(1f)) {
                        Text("Выбрать папку", fontSize = 12.sp)
                    }
                    if (cfg.downloadTreeUri.isNotBlank()) {
                        TextButton(onClick = {
                            SlskClient.setDownloadFolder("", "Download/Nicotine+", !askEveryTime)
                        }) {
                            Text("По умолчанию", fontSize = 12.sp)
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable {
                        askEveryTime = !askEveryTime
                        SlskClient.setRememberDownloadFolder(!askEveryTime)
                    }
                ) {
                    Checkbox(
                        checked = askEveryTime,
                        onCheckedChange = {
                            askEveryTime = it
                            SlskClient.setRememberDownloadFolder(!it)
                        }
                    )
                    Text("Спрашивать папку перед скачиванием", fontSize = 12.sp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            createUserSubfolder = !createUserSubfolder
                            SlskClient.setCreateUserSubfolder(createUserSubfolder)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Создавать подпапку с именем пира", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = createUserSubfolder,
                        onCheckedChange = {
                            createUserSubfolder = it
                            SlskClient.setCreateUserSubfolder(it)
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val updated = cfg.copy(
                    serverHost = host.trim(),
                    serverPort = port.toIntOrNull() ?: 2242,
                    username = username.trim(),
                    password = password,
                    listenPort = listenPort.toIntOrNull() ?: 2234,
                    themeMode = theme,
                    rememberDownloadFolder = !askEveryTime,
                    createUserSubfolder = createUserSubfolder
                )
                SlskClient.updateConfig(updated, reconnectIfNeeded = true)
                onDismiss()
            }) { Text("Save & Reconnect") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun WishlistDialog(state: SlskState, onDismiss: () -> Unit, onSearchItem: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search Wishlist") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Add wishlist query...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { SlskClient.addWishlistItem(input); input = "" }) { Text("Add") }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(state.wishlist) { q ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onSearchItem(q); onDismiss() }.padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(q, fontSize = 14.sp)
                            IconButton(onClick = { SlskClient.removeWishlistItem(q) }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, null, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun StatisticsDialog(state: SlskState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Statistics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Username: ${state.config.username}")
                Text("External IP: ${state.externalIp.ifBlank { "Unknown" }}")
                Text("Peer Connections: ${state.stats.peerConnectionsCount}")
                Text("Total Downloaded: ${formatBytes(state.stats.totalDownloadedBytes)}")
                Text("Total Uploaded: ${formatBytes(state.stats.totalUploadedBytes)}")
                Text("Shared Library: ${state.stats.sharedFoldersCount} folders • ${state.stats.sharedFilesCount} files (${formatBytes(state.stats.sharedTotalBytes)})")
                Text("Downloads in Queue: ${state.downloads.size}")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painter = painterResource(R.drawable.ic_nicotine_logo), contentDescription = null, modifier = Modifier.size(36.dp))
                Text("Nicotine+ (Nicodroid)")
            }
        },
        text = {
            Text("Graphical client for the Soulseek peer-to-peer network, ported 1-to-1 for Android 16.\n\nLicense: GPL-3.0-or-later")
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogPaneSheet(state: SlskState, onDismiss: () -> Unit) {
    val palette = LocalAdwaita.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Nicotine+ Log (${state.logs.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 420.dp)
                    .background(palette.windowBg)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(state.logs.reversed()) { entry ->
                    Text(
                        text = "[${formatTime(entry.timestamp)}] [${entry.category.label}] ${entry.message}",
                        color = palette.textPrimary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
