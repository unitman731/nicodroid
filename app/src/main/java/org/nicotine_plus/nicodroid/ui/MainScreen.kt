package org.nicotine_plus.nicodroid.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.nicotine_plus.nicodroid.R
import org.nicotine_plus.nicodroid.protocol.*
import org.nicotine_plus.nicodroid.ui.components.StatusDot
import org.nicotine_plus.nicodroid.ui.components.formatSpeed
import org.nicotine_plus.nicodroid.ui.screens.*
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita
import org.nicotine_plus.nicodroid.ui.theme.NicoColors

enum class NavSection(val label: String, val icon: ImageVector) {
    SEARCH("Search", Icons.Default.Search),
    DOWNLOADS("Downloads", Icons.Default.Download),
    UPLOADS("Uploads", Icons.Default.Upload),
    ROOMS("Rooms", Icons.Default.Forum),
    PRIVATE("Private", Icons.Default.MailOutline),
    PROFILE("User Profile", Icons.Default.FolderShared),
    BUDDIES("Buddies", Icons.Default.People),
    INTERESTS("Interests", Icons.Default.Favorite)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(state: SlskState) {
    val palette = LocalAdwaita.current
    var activeSection by remember { mutableStateOf(NavSection.SEARCH) }
    var navHistory by remember { mutableStateOf(listOf<NavSection>()) }
    var showMainMenu by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showPreferences by remember { mutableStateOf(false) }
    var showWishlist by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showLogPane by remember { mutableStateOf(false) }

    var pendingDownload by remember { mutableStateOf<PendingDownload?>(null) }
    var dialogTreeUri by remember { mutableStateOf(state.config.downloadTreeUri) }
    var dialogDirLabel by remember { mutableStateOf(state.config.downloadDirLabel) }
    var pickForPreferences by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            val label = FileHelper.treeUriToDisplayPath(uri)
            if (pickForPreferences) {
                SlskClient.setDownloadFolder(uri.toString(), label, state.config.rememberDownloadFolder)
            } else {
                dialogTreeUri = uri.toString()
                dialogDirLabel = label
            }
        }
        pickForPreferences = false
    }

    fun navigateTo(section: NavSection) {
        if (section != activeSection) {
            navHistory = (navHistory + activeSection).takeLast(12)
            activeSection = section
        }
    }

    fun navigateBack() {
        if (navHistory.isNotEmpty()) {
            activeSection = navHistory.last()
            navHistory = navHistory.dropLast(1)
        }
    }

    fun showQueuedSnackbar(message: String) {
        uiScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val res = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Downloads",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                navigateTo(NavSection.DOWNLOADS)
            }
        }
    }

    val openProfile: (String) -> Unit = { username ->
        SlskClient.openUserProfile(username)
        navigateTo(NavSection.PROFILE)
    }

    fun executeDownload(req: PendingDownload, treeUri: String, dirLabel: String, createUserSubfolder: Boolean) {
        when (req) {
            is PendingDownload.SingleFile -> {
                SlskClient.downloadFile(req.username, req.fullPath, req.fileName, req.folderName, req.size, treeUri, dirLabel, createUserSubfolder)
                showQueuedSnackbar("Queued ${req.fileName}")
            }
            is PendingDownload.SearchFolder -> {
                val count = SlskClient.downloadFolderFromSearch(req.username, req.folderPath, req.files, treeUri, dirLabel, createUserSubfolder)
                showQueuedSnackbar("Queued folder ${req.shortName} ($count+ files)")
            }
            is PendingDownload.ProfileFolder -> {
                val count = SlskClient.downloadFolderTree(req.username, req.node, treeUri, dirLabel, createUserSubfolder)
                showQueuedSnackbar("Queued $count files from ${req.node.name}")
            }
        }
    }

    val requestDownload: (PendingDownload) -> Unit = { req ->
        if (state.config.rememberDownloadFolder) {
            executeDownload(req, state.config.downloadTreeUri, state.config.downloadDirLabel, state.config.createUserSubfolder)
        } else {
            dialogTreeUri = state.config.downloadTreeUri
            dialogDirLabel = state.config.downloadDirLabel
            pendingDownload = req
        }
    }

    BackHandler(enabled = navHistory.isNotEmpty()) {
        navigateBack()
    }

    Scaffold(
        containerColor = palette.windowBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            // GTK4 HeaderBar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.headerBar)
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (navHistory.isNotEmpty()) {
                        IconButton(onClick = { navigateBack() }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = palette.textPrimary)
                        }
                    } else {
                        Image(
                            painter = painterResource(R.drawable.ic_nicotine_logo),
                            contentDescription = "Nicotine+",
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = activeSection.label,
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box {
                    IconButton(onClick = { showMainMenu = true }) {
                        Icon(Icons.Default.Menu, "Main Menu", tint = palette.textPrimary)
                    }
                    DropdownMenu(expanded = showMainMenu, onDismissRequest = { showMainMenu = false }) {
                        val isConn = state.connectionState != ConnectionState.DISCONNECTED
                        DropdownMenuItem(
                            text = { Text(if (isConn) "Disconnect" else "Connect") },
                            onClick = {
                                if (isConn) SlskClient.disconnect() else SlskClient.connect()
                                showMainMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (state.userStatus == UserStatus.AWAY) "Set Online" else "Set Away") },
                            onClick = { SlskClient.toggleStatus(); showMainMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Wishlist") },
                            onClick = { showWishlist = true; showMainMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Statistics") },
                            onClick = { showStats = true; showMainMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Preferences") },
                            onClick = { showPreferences = true; showMainMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("About Nicotine+") },
                            onClick = { showAbout = true; showMainMenu = false }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                // Nicotine+ Status Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.headerBar)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.clickable {
                            if (state.connectionState == ConnectionState.DISCONNECTED) SlskClient.connect() else SlskClient.toggleStatus()
                        }
                    ) {
                        StatusDot(state.userStatus, 9)
                        val label = when (state.connectionState) {
                            ConnectionState.CONNECTING -> "Connecting..."
                            ConnectionState.DISCONNECTED -> "Offline"
                            ConnectionState.CONNECTED -> state.userStatus.label
                        }
                        Text(label, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "↓ ${formatSpeed(state.stats.downloadSpeed)}",
                            color = NicoColors.DownloadSpeed,
                            fontSize = 11.sp
                        )
                        Text(
                            "↑ ${formatSpeed(state.stats.uploadSpeed)}",
                            color = NicoColors.UploadSpeed,
                            fontSize = 11.sp
                        )
                        Text(
                            "Peers: ${state.stats.peerConnectionsCount}",
                            color = palette.textDim,
                            fontSize = 11.sp
                        )
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = "Log Pane",
                            tint = palette.textDim,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { showLogPane = true }
                        )
                    }
                }

                HorizontalDivider(color = palette.border)

                // Vertical Bottom Navigation Bar
                NavigationBar(
                    containerColor = palette.headerBar,
                    tonalElevation = 0.dp
                ) {
                    listOf(NavSection.SEARCH, NavSection.DOWNLOADS, NavSection.ROOMS, NavSection.PRIVATE).forEach { sec ->
                        NavigationBarItem(
                            selected = activeSection == sec,
                            onClick = { navigateTo(sec) },
                            icon = { Icon(sec.icon, sec.label) },
                            label = { Text(sec.label, fontSize = 11.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = palette.accent,
                                selectedTextColor = palette.accent,
                                unselectedIconColor = palette.textDim,
                                unselectedTextColor = palette.textDim,
                                indicatorColor = palette.cardElevated
                            )
                        )
                    }
                    NavigationBarItem(
                        selected = activeSection !in listOf(NavSection.SEARCH, NavSection.DOWNLOADS, NavSection.ROOMS, NavSection.PRIVATE),
                        onClick = { showMoreSheet = true },
                        icon = { Icon(Icons.Default.Apps, "More") },
                        label = { Text("More", fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = palette.accent,
                            selectedTextColor = palette.accent,
                            unselectedIconColor = palette.textDim,
                            unselectedTextColor = palette.textDim,
                            indicatorColor = palette.cardElevated
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (activeSection) {
                NavSection.SEARCH -> SearchScreen(
                    state = state,
                    onOpenWishlist = { showWishlist = true },
                    onOpenUserProfile = openProfile,
                    onNavigatePrivate = { u -> SlskClient.openPrivateChat(u); navigateTo(NavSection.PRIVATE) },
                    onRequestDownload = requestDownload
                )
                NavSection.DOWNLOADS -> TransfersScreen(
                    isDownloads = true,
                    items = state.downloads,
                    stats = state.stats,
                    onOpenUserProfile = openProfile
                )
                NavSection.UPLOADS -> TransfersScreen(
                    isDownloads = false,
                    items = state.uploads,
                    stats = state.stats,
                    onOpenUserProfile = openProfile
                )
                NavSection.ROOMS -> ChatRoomsScreen(
                    state = state,
                    onOpenUserProfile = openProfile
                )
                NavSection.PRIVATE -> PrivateChatScreen(
                    state = state,
                    onOpenUserProfile = openProfile
                )
                NavSection.PROFILE -> UserProfileScreen(
                    state = state,
                    onNavigatePrivate = { u -> SlskClient.openPrivateChat(u); navigateTo(NavSection.PRIVATE) },
                    onSearchUser = { u ->
                        SlskClient.startSearch("*", SearchScope.USER, targetUser = u)
                        navigateTo(NavSection.SEARCH)
                    },
                    onRequestDownload = requestDownload
                )
                NavSection.BUDDIES -> BuddiesScreen(
                    state = state,
                    onOpenUserProfile = openProfile,
                    onNavigatePrivate = { u -> SlskClient.openPrivateChat(u); navigateTo(NavSection.PRIVATE) }
                )
                NavSection.INTERESTS -> InterestsScreen(
                    state = state,
                    onOpenUserProfile = openProfile,
                    onSearchItem = { q ->
                        SlskClient.startSearch(q, SearchScope.GLOBAL)
                        navigateTo(NavSection.SEARCH)
                    }
                )
            }
        }
    }

    if (showMoreSheet) {
        ModalBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nicotine+ Views", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                listOf(NavSection.PROFILE, NavSection.UPLOADS, NavSection.BUDDIES, NavSection.INTERESTS).forEach { sec ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { navigateTo(sec); showMoreSheet = false }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(sec.icon, null, tint = palette.accent)
                        Text(sec.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    if (showPreferences) PreferencesDialog(
        state = state,
        onPickDownloadFolder = {
            pickForPreferences = true
            folderPickerLauncher.launch(null)
        },
        onDismiss = { showPreferences = false }
    )
    pendingDownload?.let { req ->
        DownloadDestinationDialog(
            pending = req,
            currentTreeUri = dialogTreeUri,
            currentLabel = dialogDirLabel,
            initialCreateUserSubfolder = state.config.createUserSubfolder,
            onPickFolder = {
                pickForPreferences = false
                folderPickerLauncher.launch(null)
            },
            onResetDefault = {
                dialogTreeUri = ""
                dialogDirLabel = "Download/Nicotine+"
            },
            onConfirm = { rememberChoice, createUserSubfolder ->
                if (rememberChoice) {
                    SlskClient.setDownloadFolder(dialogTreeUri, dialogDirLabel, remember = true, createUserSubfolder = createUserSubfolder)
                }
                executeDownload(req, dialogTreeUri, dialogDirLabel, createUserSubfolder)
                pendingDownload = null
            },
            onDismiss = { pendingDownload = null }
        )
    }
    if (showWishlist) WishlistDialog(
        state = state,
        onDismiss = { showWishlist = false },
        onSearchItem = { q -> SlskClient.startSearch(q, SearchScope.GLOBAL); navigateTo(NavSection.SEARCH) }
    )
    if (showStats) StatisticsDialog(state = state, onDismiss = { showStats = false })
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
    if (showLogPane) LogPaneSheet(state = state, onDismiss = { showLogPane = false })
}
