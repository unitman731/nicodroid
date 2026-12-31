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

private sealed class ProfileTreeRow {
    data class FolderRow(val node: FolderTreeNode, val depth: Int, val expanded: Boolean) : ProfileTreeRow()
    data class FileRow(val folderPath: String, val file: SharedFileItem, val depth: Int) : ProfileTreeRow()
}

@Composable
fun UserProfileScreen(
    state: SlskState,
    onNavigatePrivate: (String) -> Unit,
    onSearchUser: (String) -> Unit,
    onRequestDownload: (PendingDownload) -> Unit
) {
    val palette = LocalAdwaita.current
    var userInput by remember { mutableStateOf("") }
    var filterText by remember { mutableStateOf("") }
    var infoExpanded by remember { mutableStateOf(false) }

    val activeProfile = state.userProfiles.firstOrNull { it.username == state.activeProfileUser }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.windowBg)
    ) {
        // Top input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.headerBar)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = userInput,
                onValueChange = { userInput = it },
                placeholder = { Text("Open user profile & files...", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    SlskClient.openUserProfile(userInput)
                    userInput = ""
                }),
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                SlskClient.openUserProfile(userInput)
                userInput = ""
            }) {
                Text("Open", fontSize = 12.sp)
            }
        }

        // Closable profile tabs with live status dots
        ClosableTabStrip(
            items = state.userProfiles,
            selectedKey = state.activeProfileUser,
            keyOf = { it.username },
            labelOf = { it.username },
            onSelect = { SlskClient.openUserProfile(it.username) },
            onClose = { SlskClient.closeUserProfile(it.username) },
            leadingDotColor = {
                when (it.status) {
                    UserStatus.ONLINE -> NicoColors.Online
                    UserStatus.AWAY -> NicoColors.Away
                    UserStatus.OFFLINE -> NicoColors.Offline
                }
            }
        )

        if (activeProfile == null) {
            AdwaitaEmptyState(
                icon = Icons.Default.FolderShared,
                title = "User Profile & Files",
                description = "Tap any username anywhere in Nicotine+ or enter a username above to view their profile and browse their shared directory tree"
            )
        } else {
            val isBuddy = state.buddies.any { it.username == activeProfile.username }
            val treeRoots = remember(activeProfile.publicFolders, activeProfile.privateFolders) {
                buildFolderTree(activeProfile.publicFolders + activeProfile.privateFolders)
            }
            var expandedPaths by remember(activeProfile.username, treeRoots) {
                mutableStateOf(treeRoots.map { it.fullPath }.toSet())
            }

            // Compact User Header Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.cardSurface)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusDot(activeProfile.status, 10)
                        Text(
                            text = activeProfile.username,
                            color = palette.accent,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (isBuddy) SlskClient.removeBuddy(activeProfile.username)
                                else SlskClient.addBuddy(activeProfile.username)
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (isBuddy) Icons.Default.PersonRemove else Icons.Default.PersonAdd,
                                contentDescription = if (isBuddy) "Remove Buddy" else "Add Buddy",
                                tint = if (isBuddy) NicoColors.Online else palette.textDim,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onNavigatePrivate(activeProfile.username) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Mail, "Message", tint = palette.accentSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { onSearchUser(activeProfile.username) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Search, "Search User", tint = palette.textDim, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { SlskClient.openUserProfile(activeProfile.username, forceRefresh = true) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Refresh, "Refresh", tint = palette.textDim, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Info summary row (tappable to expand description)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { infoExpanded = !infoExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val infoSummary = if (activeProfile.infoLoading) {
                        "Loading profile info..."
                    } else {
                        val slotText = if (activeProfile.slotAvailable) "Free Slot" else "No Free Slot"
                        "Slots: ${activeProfile.uploadSlots} • Queue: ${activeProfile.queuedUploads} • $slotText"
                    }
                    Text(
                        text = infoSummary,
                        color = if (!activeProfile.infoLoading && activeProfile.slotAvailable) NicoColors.Online else palette.textDim,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = if (infoExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle Info",
                        tint = palette.textDim,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (infoExpanded) {
                    Text(
                        text = activeProfile.description.ifBlank { "No profile description provided." },
                        color = palette.textPrimary,
                        fontSize = 12.sp
                    )
                }
            }

            HorizontalDivider(color = palette.border)

            // File Tree Controls Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.headerBar)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    placeholder = { Text("Filter files & folders...", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val allPaths = mutableSetOf<String>()
                        fun collectPaths(nodes: List<FolderTreeNode>) {
                            for (n in nodes) {
                                allPaths.add(n.fullPath)
                                collectPaths(n.children)
                            }
                        }
                        collectPaths(treeRoots)
                        expandedPaths = allPaths
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.UnfoldMore, "Expand All", tint = palette.textDim, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { expandedPaths = emptySet() },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.UnfoldLess, "Collapse All", tint = palette.textDim, modifier = Modifier.size(20.dp))
                }
            }

            if (activeProfile.filesLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.accent)
                        Spacer(Modifier.height(12.dp))
                        Text("Loading shared files from ${activeProfile.username}...", color = palette.textDim, fontSize = 13.sp)
                    }
                }
            } else if (treeRoots.isEmpty()) {
                if (activeProfile.error != null) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.WifiOff, null, tint = NicoColors.Offline, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(activeProfile.error, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { SlskClient.openUserProfile(activeProfile.username, forceRefresh = true) }) {
                            Text("Retry")
                        }
                    }
                } else {
                    AdwaitaEmptyState(
                        icon = Icons.Default.FolderOff,
                        title = "No Shared Files",
                        description = "${activeProfile.username} has no public shared folders"
                    )
                }
            } else {
                val visibleRows = remember(treeRoots, expandedPaths, filterText) {
                    val rows = mutableListOf<ProfileTreeRow>()
                    val q = filterText.trim()

                    fun matchesFilter(node: FolderTreeNode): Boolean {
                        if (q.isEmpty()) return true
                        if (node.name.contains(q, true) || node.fullPath.contains(q, true)) return true
                        if (node.files.any { it.fileName.contains(q, true) }) return true
                        return node.children.any { matchesFilter(it) }
                    }

                    fun walk(nodes: List<FolderTreeNode>, depth: Int) {
                        for (node in nodes) {
                            if (!matchesFilter(node)) continue
                            val isExp = q.isNotEmpty() || node.fullPath in expandedPaths
                            rows.add(ProfileTreeRow.FolderRow(node, depth, isExp))
                            if (isExp) {
                                walk(node.children, depth + 1)
                                val files = if (q.isEmpty()) node.files else node.files.filter {
                                    it.fileName.contains(q, true) || node.fullPath.contains(q, true)
                                }
                                for (f in files) {
                                    rows.add(ProfileTreeRow.FileRow(node.fullPath, f, depth + 1))
                                }
                            }
                        }
                    }
                    walk(treeRoots, 0)
                    rows
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(visibleRows, key = { row ->
                        when (row) {
                            is ProfileTreeRow.FolderRow -> "D:${row.node.fullPath}"
                            is ProfileTreeRow.FileRow -> "F:${row.file.fullPath}"
                        }
                    }) { row ->
                        when (row) {
                            is ProfileTreeRow.FolderRow -> {
                                val indent = (row.depth * 14).dp
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = indent)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.cardSurface)
                                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            expandedPaths = if (row.expanded) expandedPaths - row.node.fullPath else expandedPaths + row.node.fullPath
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
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = row.node.name,
                                            color = palette.textPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${row.node.totalFileCount} files • ${formatBytes(row.node.totalSize)}",
                                            color = palette.textDim,
                                            fontSize = 11.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            onRequestDownload(PendingDownload.ProfileFolder(activeProfile.username, row.node))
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
                            is ProfileTreeRow.FileRow -> {
                                val indent = (row.depth * 14).dp
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = indent)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.windowBg)
                                        .clickable {
                                            onRequestDownload(
                                                PendingDownload.SingleFile(
                                                    activeProfile.username,
                                                    row.file.fullPath,
                                                    row.file.fileName,
                                                    row.folderPath,
                                                    row.file.size
                                                )
                                            )
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AudioFile,
                                        contentDescription = null,
                                        tint = palette.accentSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = row.file.fileName,
                                            color = palette.textPrimary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val meta = buildList {
                                            add(formatBytes(row.file.size))
                                            row.file.bitrate?.let { add("${it}kbps") }
                                            formatDuration(row.file.durationSec).takeIf { it.isNotEmpty() }?.let { add(it) }
                                        }.joinToString(" • ")
                                        Text(meta, color = palette.textDim, fontSize = 10.sp)
                                    }
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Download",
                                        tint = palette.textDim,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
