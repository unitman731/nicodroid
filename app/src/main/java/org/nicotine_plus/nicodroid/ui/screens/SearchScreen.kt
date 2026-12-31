package org.nicotine_plus.nicodroid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.nicotine_plus.nicodroid.protocol.*
import org.nicotine_plus.nicodroid.ui.components.*
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita
import org.nicotine_plus.nicodroid.ui.theme.NicoColors

private sealed class SearchTreeRow {
    data class UserRow(
        val username: String,
        val fileCount: Int,
        val freeSlot: Boolean,
        val queueLength: Long,
        val avgSpeed: Long,
        val expanded: Boolean
    ) : SearchTreeRow()

    data class FolderRow(
        val username: String,
        val folderPath: String,
        val shortName: String,
        val files: List<SearchResult>,
        val totalSize: Long,
        val expanded: Boolean
    ) : SearchTreeRow()

    data class FileRow(val res: SearchResult) : SearchTreeRow()
}

@Composable
fun SearchScreen(
    state: SlskState,
    onOpenWishlist: () -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onNavigatePrivate: (String) -> Unit,
    onRequestDownload: (PendingDownload) -> Unit
) {
    val palette = LocalAdwaita.current
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf(SearchScope.GLOBAL) }
    var targetUser by remember { mutableStateOf("") }
    var scopeMenuExpanded by remember { mutableStateOf(false) }
    var showFilters by remember { mutableStateOf(false) }
    var treeView by remember { mutableStateOf(true) }
    var selectedResultForMenu by remember { mutableStateOf<SearchResult?>(null) }

    val activeTab = state.searchTabs.firstOrNull { it.token == state.activeSearchToken }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.windowBg)
    ) {
        // Search Toolbar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.headerBar)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.cardElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .clickable { scopeMenuExpanded = true }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(scope.label, color = palette.textPrimary, fontSize = 12.sp)
                        Icon(Icons.Default.ArrowDropDown, null, tint = palette.textDim, modifier = Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = scopeMenuExpanded, onDismissRequest = { scopeMenuExpanded = false }) {
                        SearchScope.entries.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(s.label) },
                                onClick = { scope = s; scopeMenuExpanded = false }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search Files...", fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        SlskClient.startSearch(query, scope, targetUser)
                    }),
                    modifier = Modifier.weight(1f),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp)
                )

                IconButton(onClick = { SlskClient.startSearch(query, scope, targetUser) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Search, "Search", tint = palette.accent)
                }
                IconButton(onClick = { treeView = !treeView }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (treeView) Icons.Default.AccountTree else Icons.Default.ViewAgenda,
                        contentDescription = "Toggle Tree View",
                        tint = if (treeView) palette.accent else palette.textDim
                    )
                }
                IconButton(onClick = { showFilters = !showFilters }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.FilterList, "Filters", tint = if (showFilters) palette.accent else palette.textDim)
                }
                IconButton(onClick = onOpenWishlist, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.BookmarkBorder, "Wishlist", tint = palette.textDim)
                }
            }

            if (scope == SearchScope.USER) {
                OutlinedTextField(
                    value = targetUser,
                    onValueChange = { targetUser = it },
                    placeholder = { Text("Target username", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Closable Search Tabs
        ClosableTabStrip(
            items = state.searchTabs,
            selectedKey = state.activeSearchToken,
            keyOf = { it.token },
            labelOf = { "${it.query} (${it.results.size})" },
            onSelect = { SlskClient.selectSearchTab(it.token) },
            onClose = { SlskClient.closeSearchTab(it.token) }
        )

        // Collapsible Filter Bar
        if (showFilters && activeTab != null) {
            val f = activeTab.filter
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.cardSurface)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = f.includeText,
                        onValueChange = { SlskClient.updateSearchFilter(activeTab.token, f.copy(includeText = it)) },
                        label = { Text("Include", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = f.excludeText,
                        onValueChange = { SlskClient.updateSearchFilter(activeTab.token, f.copy(excludeText = it)) },
                        label = { Text("Exclude", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = f.minBitrate,
                        onValueChange = { SlskClient.updateSearchFilter(activeTab.token, f.copy(minBitrate = it)) },
                        label = { Text("Min kbps", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = f.fileType,
                        onValueChange = { SlskClient.updateSearchFilter(activeTab.token, f.copy(fileType = it)) },
                        label = { Text("Ext (flac,mp3)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            SlskClient.updateSearchFilter(activeTab.token, f.copy(freeSlotOnly = !f.freeSlotOnly))
                        }
                    ) {
                        Checkbox(
                            checked = f.freeSlotOnly,
                            onCheckedChange = { SlskClient.updateSearchFilter(activeTab.token, f.copy(freeSlotOnly = it)) }
                        )
                        Text("Free slot", color = palette.textPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        // Results or Empty State
        if (activeTab == null) {
            AdwaitaEmptyState(
                icon = Icons.Default.Search,
                title = "Search Files",
                description = "Enter a search term to search for files shared by other online users"
            )
        } else {
            val filtered = remember(activeTab.results, activeTab.filter) {
                val f = activeTab.filter
                val minBr = f.minBitrate.toIntOrNull()
                val exts = f.fileType.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                activeTab.results.filter { r ->
                    if (f.freeSlotOnly && !r.freeSlot) return@filter false
                    if (f.includeText.isNotBlank() && !r.fullPath.contains(f.includeText, ignoreCase = true)) return@filter false
                    if (f.excludeText.isNotBlank() && r.fullPath.contains(f.excludeText, ignoreCase = true)) return@filter false
                    if (minBr != null && (r.bitrate ?: 0) < minBr) return@filter false
                    if (exts.isNotEmpty() && r.extension.lowercase() !in exts) return@filter false
                    true
                }
            }

            if (filtered.isEmpty()) {
                AdwaitaEmptyState(
                    icon = Icons.Default.HourglassEmpty,
                    title = "Waiting for results...",
                    description = "Searching Soulseek peers for \"${activeTab.query}\""
                )
            } else if (!treeView) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { "${it.username}|${it.fullPath}" }) { res ->
                        SearchResultCard(
                            res = res,
                            onDownload = {
                                onRequestDownload(PendingDownload.SingleFile(res.username, res.fullPath, res.fileName, res.folderPath, res.size))
                            },
                            onOpenUserProfile = { onOpenUserProfile(res.username) },
                            onMore = { selectedResultForMenu = res }
                        )
                    }
                }
            } else {
                // Tree View: User -> Folder -> Files
                var expandedUsers by remember(activeTab.token) { mutableStateOf(setOf<String>()) }
                var expandedFolders by remember(activeTab.token) { mutableStateOf(setOf<String>()) }

                val groupedByUser = remember(filtered) {
                    filtered.groupBy { it.username }
                }

                val treeRows = remember(groupedByUser, expandedUsers, expandedFolders) {
                    val rows = mutableListOf<SearchTreeRow>()
                    groupedByUser.forEach { (user, userFiles) ->
                        val first = userFiles.first()
                        val uExp = user in expandedUsers
                        rows.add(
                            SearchTreeRow.UserRow(
                                username = user,
                                fileCount = userFiles.size,
                                freeSlot = first.freeSlot,
                                queueLength = first.queueLength,
                                avgSpeed = first.avgSpeed,
                                expanded = uExp
                            )
                        )
                        if (uExp) {
                            val byFolder = userFiles.groupBy { it.folderPath }
                            byFolder.forEach { (folderPath, files) ->
                                val fKey = "$user|$folderPath"
                                val fExp = fKey in expandedFolders
                                val shortName = folderPath.replace('/', '\\').substringAfterLast('\\').ifBlank { "Shared" }
                                rows.add(
                                    SearchTreeRow.FolderRow(
                                        username = user,
                                        folderPath = folderPath,
                                        shortName = shortName,
                                        files = files,
                                        totalSize = files.sumOf { it.size },
                                        expanded = fExp
                                    )
                                )
                                if (fExp) {
                                    files.forEach { f -> rows.add(SearchTreeRow.FileRow(f)) }
                                }
                            }
                        }
                    }
                    rows
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(treeRows, key = { row ->
                        when (row) {
                            is SearchTreeRow.UserRow -> "U:${row.username}"
                            is SearchTreeRow.FolderRow -> "D:${row.username}|${row.folderPath}"
                            is SearchTreeRow.FileRow -> "F:${row.res.username}|${row.res.fullPath}"
                        }
                    }) { row ->
                        when (row) {
                            is SearchTreeRow.UserRow -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.cardSurface)
                                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            expandedUsers = if (row.expanded) expandedUsers - row.username else expandedUsers + row.username
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (row.expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = palette.textDim,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = row.username,
                                        color = palette.accentSecondary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onOpenUserProfile(row.username) }
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (row.freeSlot) NicoColors.Online.copy(alpha = 0.2f) else NicoColors.Away.copy(alpha = 0.2f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (row.freeSlot) "Free" else "Q:${row.queueLength}",
                                            color = if (row.freeSlot) NicoColors.Online else NicoColors.Away,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("${row.fileCount} files", color = palette.textDim, fontSize = 11.sp)
                                }
                            }
                            is SearchTreeRow.FolderRow -> {
                                val fKey = "${row.username}|${row.folderPath}"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.cardElevated)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            expandedFolders = if (row.expanded) expandedFolders - fKey else expandedFolders + fKey
                                        }
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (row.expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = palette.textDim,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = if (row.expanded) Icons.Default.FolderOpen else Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = row.shortName,
                                            color = palette.textPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${row.files.size} files • ${formatBytes(row.totalSize)}",
                                            color = palette.textDim,
                                            fontSize = 11.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            onRequestDownload(PendingDownload.SearchFolder(row.username, row.folderPath, row.shortName, row.files))
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DownloadForOffline,
                                            contentDescription = "Download Folder",
                                            tint = palette.accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            is SearchTreeRow.FileRow -> {
                                val res = row.res
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 28.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.windowBg)
                                        .clickable {
                                            onRequestDownload(PendingDownload.SingleFile(res.username, res.fullPath, res.fileName, res.folderPath, res.size))
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.AudioFile, null, tint = palette.accentSecondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(res.fileName, color = palette.textPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val meta = buildList {
                                            add(formatBytes(res.size))
                                            res.bitrate?.let { add("${it}kbps") }
                                            formatDuration(res.durationSec).takeIf { it.isNotEmpty() }?.let { add(it) }
                                        }.joinToString(" • ")
                                        Text(meta, color = palette.textDim, fontSize = 10.sp)
                                    }
                                    IconButton(onClick = { selectedResultForMenu = res }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.MoreVert, "More", tint = palette.textDim, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedResultForMenu?.let { res ->
        AlertDialog(
            onDismissRequest = { selectedResultForMenu = null },
            title = { Text(res.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        onRequestDownload(PendingDownload.SingleFile(res.username, res.fullPath, res.fileName, res.folderPath, res.size))
                        selectedResultForMenu = null
                    }) { Text("Download File") }
                    TextButton(onClick = {
                        val sameFolder = activeTab?.results?.filter { it.username == res.username && it.folderPath == res.folderPath } ?: listOf(res)
                        val short = res.folderPath.replace('/', '\\').substringAfterLast('\\').ifBlank { "Folder" }
                        onRequestDownload(PendingDownload.SearchFolder(res.username, res.folderPath, short, sameFolder))
                        selectedResultForMenu = null
                    }) { Text("Download Folder") }
                    TextButton(onClick = {
                        selectedResultForMenu = null
                        onOpenUserProfile(res.username)
                    }) { Text("Open User Profile (${res.username})") }
                    TextButton(onClick = {
                        selectedResultForMenu = null
                        onNavigatePrivate(res.username)
                    }) { Text("Message User") }
                    TextButton(onClick = {
                        SlskClient.addBuddy(res.username)
                        selectedResultForMenu = null
                    }) { Text("Add Buddy") }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedResultForMenu = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SearchResultCard(
    res: SearchResult,
    onDownload: () -> Unit,
    onOpenUserProfile: () -> Unit,
    onMore: () -> Unit
) {
    val palette = LocalAdwaita.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(palette.cardSurface)
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
            .clickable { onDownload() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = res.fileName,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDownload, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Download, "Download", tint = palette.accent, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onMore, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.MoreVert, "More", tint = palette.textDim, modifier = Modifier.size(18.dp))
            }
        }
        Text(
            text = res.folderPath,
            color = palette.textDim,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (res.freeSlot) NicoColors.Online.copy(alpha = 0.2f) else NicoColors.Away.copy(alpha = 0.2f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (res.freeSlot) "Free" else "Q:${res.queueLength}",
                        color = if (res.freeSlot) NicoColors.Online else NicoColors.Away,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = res.username,
                    color = palette.accentSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenUserProfile() }
                )
            }
            val meta = buildList {
                add(formatBytes(res.size))
                res.bitrate?.let { add("${it}kbps") }
                formatDuration(res.durationSec).takeIf { it.isNotEmpty() }?.let { add(it) }
                if (res.avgSpeed > 0) add(formatSpeed(res.avgSpeed))
            }.joinToString(" • ")
            Text(meta, color = palette.textDim, fontSize = 11.sp)
        }
    }
}
