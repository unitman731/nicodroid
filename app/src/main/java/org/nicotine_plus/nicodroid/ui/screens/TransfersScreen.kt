package org.nicotine_plus.nicodroid.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.nicotine_plus.nicodroid.protocol.*
import org.nicotine_plus.nicodroid.ui.components.AdwaitaEmptyState
import org.nicotine_plus.nicodroid.ui.components.formatBytes
import org.nicotine_plus.nicodroid.ui.components.formatSpeed
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita
import org.nicotine_plus.nicodroid.ui.theme.NicoColors

private data class TransferGroupSelection(
    val title: String,
    val username: String,
    val items: List<TransferItem>
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(
    isDownloads: Boolean,
    items: List<TransferItem>,
    stats: SlskStats,
    onOpenUserProfile: (String) -> Unit
) {
    val palette = LocalAdwaita.current
    val context = LocalContext.current
    var grouping by remember { mutableStateOf(GroupingMode.BY_USER) }
    var groupMenu by remember { mutableStateOf(false) }
    var expandedGroups by remember { mutableStateOf(setOf<String>()) }

    var selectedFile by remember { mutableStateOf<TransferItem?>(null) }
    var selectedGroup by remember { mutableStateOf<TransferGroupSelection?>(null) }
    var propertiesItem by remember { mutableStateOf<TransferItem?>(null) }
    var confirmDeleteItems by remember { mutableStateOf<Pair<String, List<TransferItem>>?>(null) }

    val userCount = remember(items) { items.map { it.username }.distinct().size }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.windowBg)
    ) {
        // Toolbar matching Nicotine+ downloads/uploads toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.headerBar)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Users: $userCount", color = palette.textDim, fontSize = 13.sp)
                Text("Files: ${items.size}", color = palette.textDim, fontSize = 13.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box {
                    TextButton(onClick = { groupMenu = true }) {
                        Icon(Icons.AutoMirrored.Filled.ViewList, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(grouping.label, fontSize = 12.sp)
                    }
                    DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                        GroupingMode.entries.forEach { g ->
                            DropdownMenuItem(
                                text = { Text(g.label) },
                                onClick = { grouping = g; groupMenu = false }
                            )
                        }
                    }
                }
                if (isDownloads) {
                    IconButton(onClick = { SlskClient.scanDownloadsFolder() }) {
                        Icon(Icons.Default.Sync, "Rescan Downloads/Nicotine+", tint = palette.textDim)
                    }
                    if (items.isNotEmpty()) {
                        val hasFailed = items.any {
                            it.status == TransferStatus.FAILED || it.status == TransferStatus.ABORTED || it.status == TransferStatus.DENIED
                        }
                        if (hasFailed) {
                            IconButton(onClick = { SlskClient.retryAllFailedDownloads() }) {
                                Icon(Icons.Default.Refresh, "Retry Failed", tint = palette.accent)
                            }
                        }
                        IconButton(onClick = { SlskClient.clearFinishedDownloads() }) {
                            Icon(Icons.Default.ClearAll, "Clear Finished", tint = palette.textDim)
                        }
                    }
                }
            }
        }

        if (!isDownloads) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.cardSurface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Sharing Download/Nicotine+: ${stats.sharedFoldersCount} folders • ${stats.sharedFilesCount} files (${formatBytes(stats.sharedTotalBytes)})",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { SlskClient.scanDownloadsFolder() }) {
                    Text("Rescan", fontSize = 12.sp)
                }
            }
            HorizontalDivider(color = palette.border)
        }

        if (items.isEmpty()) {
            AdwaitaEmptyState(
                icon = if (isDownloads) Icons.Default.Download else Icons.Default.Upload,
                title = if (isDownloads) "Downloads" else "Uploads",
                description = if (isDownloads) {
                    "Files you download from other users are queued here, and can be paused and resumed on demand"
                } else {
                    "Files you upload to other users will appear here"
                }
            )
        } else if (grouping == GroupingMode.UNGROUPED) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(items, key = { it.id }) { t ->
                    TransferCard(
                        item = t,
                        isDownloads = isDownloads,
                        onOpenUserProfile = onOpenUserProfile,
                        onClick = {
                            if (t.status == TransferStatus.FINISHED && t.localPath.isNotBlank()) {
                                FileHelper.openFileExternally(context, t)
                            } else {
                                selectedFile = t
                            }
                        },
                        onLongClick = { selectedFile = t }
                    )
                }
            }
        } else {
            val grouped = remember(items, grouping) {
                if (grouping == GroupingMode.BY_USER) {
                    items.groupBy { it.username }
                } else {
                    items.groupBy { "${it.username}|${it.folderName}" }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                grouped.forEach { (groupKey, groupItems) ->
                    val isExpanded = groupKey in expandedGroups
                    val first = groupItems.first()
                    val title = if (grouping == GroupingMode.BY_USER) first.username else first.folderName.ifBlank { first.username }
                    val totalSize = groupItems.sumOf { it.size }
                    val totalTransferred = groupItems.sumOf { it.transferred }
                    val totalSpeed = groupItems.sumOf { it.speedBytesPerSec }
                    val doneCount = groupItems.count { it.status == TransferStatus.FINISHED }
                    val progress = if (totalSize > 0) (totalTransferred.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f) else 0f

                    item(key = "G:$groupKey") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.cardSurface)
                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                .combinedClickable(
                                    onClick = {
                                        expandedGroups = if (isExpanded) expandedGroups - groupKey else expandedGroups + groupKey
                                    },
                                    onLongClick = {
                                        selectedGroup = TransferGroupSelection(title, first.username, groupItems)
                                    }
                                )
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = palette.textDim,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (grouping == GroupingMode.BY_USER) Icons.Default.Person else Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = if (grouping == GroupingMode.BY_USER) palette.accentSecondary else palette.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = title,
                                    color = if (grouping == GroupingMode.BY_USER) palette.accentSecondary else palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onOpenUserProfile(first.username) }
                                )
                                Text(
                                    text = "$doneCount/${groupItems.size} • ${formatBytes(totalSize)}",
                                    color = palette.textDim,
                                    fontSize = 11.sp
                                )
                                IconButton(
                                    onClick = { selectedGroup = TransferGroupSelection(title, first.username, groupItems) },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Default.MoreVert, "Меню группы", tint = palette.textDim, modifier = Modifier.size(16.dp))
                                }
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = palette.accent,
                                trackColor = palette.cardElevated
                            )
                            if (totalSpeed > 0) {
                                Text(formatSpeed(totalSpeed), color = NicoColors.DownloadSpeed, fontSize = 11.sp)
                            }
                        }
                    }

                    if (isExpanded) {
                        items(groupItems, key = { it.id }) { t ->
                            Box(modifier = Modifier.padding(start = 14.dp)) {
                                TransferCard(
                                    item = t,
                                    isDownloads = isDownloads,
                                    onOpenUserProfile = onOpenUserProfile,
                                    onClick = {
                                        if (t.status == TransferStatus.FINISHED && t.localPath.isNotBlank()) {
                                            FileHelper.openFileExternally(context, t)
                                        } else {
                                            selectedFile = t
                                        }
                                    },
                                    onLongClick = { selectedFile = t }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // File Context Sheet (long-press or MoreVert)
    selectedFile?.let { item ->
        ModalBottomSheet(onDismissRequest = { selectedFile = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(item.fileName, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${item.status.label} • ${formatBytes(item.size)} • ${item.targetDirLabel.ifBlank { "Download/Nicotine+" }}",
                    fontSize = 12.sp,
                    color = palette.textDim
                )
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = palette.border)

                if (item.status == TransferStatus.FINISHED && item.localPath.isNotBlank()) {
                    SheetActionRow(Icons.Default.PlayArrow, "Открыть файл", palette.accent) {
                        selectedFile = null
                        FileHelper.openFileExternally(context, item)
                    }
                }
                SheetActionRow(Icons.Default.FolderOpen, "Открыть в CX Проводник", palette.accent) {
                    selectedFile = null
                    FileHelper.openFolderInCxExplorer(context, item, SlskClient.state.value.config)
                }
                SheetActionRow(Icons.Default.Folder, "Открыть папку в другом проводнике", palette.textPrimary) {
                    selectedFile = null
                    FileHelper.openFolderInSystemExplorer(context, item, SlskClient.state.value.config)
                }
                SheetActionRow(Icons.Default.Person, "Профиль пользователя (${item.username})", palette.accentSecondary) {
                    selectedFile = null
                    onOpenUserProfile(item.username)
                }
                if (isDownloads && (item.status == TransferStatus.FAILED || item.status == TransferStatus.DENIED || item.status == TransferStatus.ABORTED || item.status == TransferStatus.QUEUED)) {
                    SheetActionRow(Icons.Default.Refresh, "Повторить загрузку", palette.accent) {
                        selectedFile = null
                        SlskClient.retryTransfer(item.id)
                    }
                }
                if (isDownloads && item.status != TransferStatus.FINISHED && item.status != TransferStatus.ABORTED) {
                    SheetActionRow(Icons.Default.Cancel, "Отменить загрузку", palette.textDim) {
                        selectedFile = null
                        SlskClient.abortTransfer(item.id)
                    }
                }
                SheetActionRow(Icons.Default.Info, "Свойства / Путь", palette.textPrimary) {
                    selectedFile = null
                    propertiesItem = item
                }
                SheetActionRow(Icons.Default.PlaylistRemove, "Удалить из списка", palette.textPrimary) {
                    selectedFile = null
                    SlskClient.removeTransferFromList(item.id)
                }
                if (isDownloads) {
                    SheetActionRow(Icons.Default.DeleteForever, "Удалить файл с устройства", NicoColors.Offline) {
                        selectedFile = null
                        confirmDeleteItems = item.fileName to listOf(item)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // Group Context Sheet (long-press or MoreVert)
    selectedGroup?.let { grp ->
        val rep = grp.items.first()
        ModalBottomSheet(onDismissRequest = { selectedGroup = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(grp.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${grp.items.size} файлов • ${formatBytes(grp.items.sumOf { it.size })}", fontSize = 12.sp, color = palette.textDim)
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = palette.border)

                SheetActionRow(Icons.Default.FolderOpen, "Открыть в CX Проводник", palette.accent) {
                    selectedGroup = null
                    FileHelper.openFolderInCxExplorer(context, rep, SlskClient.state.value.config)
                }
                SheetActionRow(Icons.Default.Folder, "Открыть папку в другом проводнике", palette.textPrimary) {
                    selectedGroup = null
                    FileHelper.openFolderInSystemExplorer(context, rep, SlskClient.state.value.config)
                }
                SheetActionRow(Icons.Default.Person, "Профиль пользователя (${grp.username})", palette.accentSecondary) {
                    selectedGroup = null
                    onOpenUserProfile(grp.username)
                }
                val failedIds = grp.items.filter {
                    it.status == TransferStatus.FAILED || it.status == TransferStatus.ABORTED || it.status == TransferStatus.DENIED
                }.map { it.id }
                if (isDownloads && failedIds.isNotEmpty()) {
                    SheetActionRow(Icons.Default.Refresh, "Повторить упавшие (${failedIds.size})", palette.accent) {
                        selectedGroup = null
                        SlskClient.retryTransfers(failedIds)
                    }
                }
                val activeIds = grp.items.filter {
                    it.status != TransferStatus.FINISHED && it.status != TransferStatus.ABORTED
                }.map { it.id }
                if (isDownloads && activeIds.isNotEmpty()) {
                    SheetActionRow(Icons.Default.Cancel, "Отменить активные (${activeIds.size})", palette.textDim) {
                        selectedGroup = null
                        SlskClient.abortTransfers(activeIds)
                    }
                }
                SheetActionRow(Icons.Default.PlaylistRemove, "Удалить группу из списка", palette.textPrimary) {
                    selectedGroup = null
                    SlskClient.removeTransfersFromList(grp.items.map { it.id })
                }
                if (isDownloads) {
                    SheetActionRow(Icons.Default.DeleteForever, "Удалить все файлы группы с устройства", NicoColors.Offline) {
                        selectedGroup = null
                        confirmDeleteItems = "${grp.title} (${grp.items.size} файлов)" to grp.items
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // Properties Dialog
    propertiesItem?.let { item ->
        AlertDialog(
            onDismissRequest = { propertiesItem = null },
            title = { Text("Свойства", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Файл: ${item.fileName}", fontSize = 13.sp)
                    Text("Пользователь: ${item.username}", fontSize = 13.sp)
                    Text("Размер: ${formatBytes(item.size)}", fontSize = 13.sp)
                    Text("Статус: ${item.status.label}", fontSize = 13.sp)
                    if (item.statusReason.isNotBlank()) {
                        Text("Детали: ${item.statusReason}", fontSize = 12.sp, color = palette.textDim)
                    }
                    Text("Папка: ${item.targetDirLabel.ifBlank { "Download/Nicotine+" }}", fontSize = 12.sp, color = palette.textDim)
                    Text("Локальный путь: ${item.localPath.ifBlank { "—" }}", fontSize = 11.sp, color = palette.textDim)
                    Text("Путь у пира: ${item.remotePath}", fontSize = 11.sp, color = palette.textDim)
                }
            },
            confirmButton = {
                TextButton(onClick = { propertiesItem = null }) { Text("Закрыть") }
            }
        )
    }

    // Confirm Delete Dialog
    confirmDeleteItems?.let { (label, list) ->
        AlertDialog(
            onDismissRequest = { confirmDeleteItems = null },
            title = { Text("Удалить с устройства?", fontWeight = FontWeight.Bold) },
            text = { Text("Файлы будут удалены с диска и из списка загрузок:\n$label") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = NicoColors.Offline),
                    onClick = {
                        SlskClient.deleteTransfersWithFiles(list.map { it.id })
                        confirmDeleteItems = null
                    }
                ) { Text("Удалить", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteItems = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransferCard(
    item: TransferItem,
    isDownloads: Boolean,
    onOpenUserProfile: (String) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalAdwaita.current
    val progress = if (item.size > 0) (item.transferred.toFloat() / item.size.toFloat()).coerceIn(0f, 1f) else 0f
    val statusColor = when (item.status) {
        TransferStatus.FINISHED -> NicoColors.Online
        TransferStatus.TRANSFERRING, TransferStatus.CONNECTING -> palette.accentSecondary
        TransferStatus.DENIED, TransferStatus.FAILED, TransferStatus.ABORTED -> NicoColors.Offline
        else -> palette.accent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(palette.cardSurface)
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = item.username,
                        color = palette.accentSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { onOpenUserProfile(item.username) }
                    )
                    Text(
                        text = "• ${item.folderName}",
                        color = palette.textDim,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isDownloads && item.status != TransferStatus.FINISHED && item.status != TransferStatus.ABORTED) {
                IconButton(onClick = { SlskClient.abortTransfer(item.id) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Cancel, "Abort", tint = palette.textDim, modifier = Modifier.size(18.dp))
                }
            }
            if (isDownloads && (item.status == TransferStatus.FAILED || item.status == TransferStatus.DENIED || item.status == TransferStatus.ABORTED || item.status == TransferStatus.QUEUED)) {
                IconButton(onClick = { SlskClient.retryTransfer(item.id) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Refresh, "Retry", tint = palette.accent, modifier = Modifier.size(18.dp))
                }
            }
            IconButton(onClick = onLongClick, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.MoreVert, "Меню", tint = palette.textDim, modifier = Modifier.size(18.dp))
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = statusColor,
            trackColor = palette.cardElevated
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val statusText = buildString {
                append(item.status.label)
                if (item.queuePosition > 0 && item.status == TransferStatus.QUEUED) append(" (#${item.queuePosition})")
                if (item.statusReason.isNotBlank()) append(": ${item.statusReason}")
            }
            Text(statusText, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            val rightText = buildString {
                append("${formatBytes(item.transferred)} / ${formatBytes(item.size)}")
                if (item.speedBytesPerSec > 0) append(" • ${formatSpeed(item.speedBytesPerSec)}")
            }
            Text(rightText, color = palette.textDim, fontSize = 11.sp)
        }
    }
}
