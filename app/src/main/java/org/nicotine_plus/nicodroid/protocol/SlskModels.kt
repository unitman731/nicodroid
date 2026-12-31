package org.nicotine_plus.nicodroid.protocol

import org.nicotine_plus.nicodroid.ui.theme.ThemeMode

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED }
enum class UserStatus(val code: Int, val label: String) {
    OFFLINE(0, "Offline"),
    AWAY(1, "Away"),
    ONLINE(2, "Online");

    companion object {
        fun fromCode(code: Int): UserStatus = entries.firstOrNull { it.code == code } ?: OFFLINE
    }
}

enum class SearchScope(val label: String) {
    GLOBAL("Global"),
    BUDDIES("Buddies"),
    ROOMS("Rooms"),
    USER("User")
}

enum class TransferDirection { DOWNLOAD, UPLOAD }

enum class TransferStatus(val label: String) {
    QUEUED("Queued"),
    CONNECTING("Connecting"),
    TRANSFERRING("Transferring"),
    FINISHED("Finished"),
    PAUSED("Paused"),
    ABORTED("Aborted"),
    DENIED("Denied"),
    FAILED("Failed")
}

enum class GroupingMode(val label: String) {
    BY_USER("By User"),
    BY_FOLDER("By Folder"),
    UNGROUPED("Ungrouped")
}

data class SearchResult(
    val username: String,
    val token: Long,
    val fullPath: String,
    val fileName: String,
    val folderPath: String,
    val size: Long,
    val extension: String,
    val bitrate: Int? = null,
    val durationSec: Int? = null,
    val isVbr: Boolean = false,
    val freeSlot: Boolean = false,
    val avgSpeed: Long = 0L,
    val queueLength: Long = 0L,
    val isLocked: Boolean = false
)

data class SearchFilter(
    val includeText: String = "",
    val excludeText: String = "",
    val minBitrate: String = "",
    val fileType: String = "",
    val freeSlotOnly: Boolean = false
)

data class SearchTab(
    val token: Long,
    val query: String,
    val scope: SearchScope,
    val targetUser: String = "",
    val results: List<SearchResult> = emptyList(),
    val filter: SearchFilter = SearchFilter()
)

data class TransferItem(
    val id: String,
    val direction: TransferDirection,
    val username: String,
    val remotePath: String,
    val fileName: String,
    val folderName: String,
    val size: Long,
    val transferred: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.QUEUED,
    val queuePosition: Int = 0,
    val statusReason: String = "",
    val localPath: String = "",
    val targetTreeUri: String = "",
    val targetDirLabel: String = "",
    val createUserSubfolder: Boolean = false,
    val token: Long = 0L
)

data class RoomEntry(
    val name: String,
    val userCount: Int
)

data class ChatMessage(
    val id: String,
    val timestamp: Long,
    val username: String,
    val text: String,
    val isSystem: Boolean = false,
    val isOwn: Boolean = false
)

data class JoinedRoom(
    val name: String,
    val users: List<String> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val ticker: String = ""
)

data class PrivateChat(
    val username: String,
    val status: UserStatus = UserStatus.OFFLINE,
    val messages: List<ChatMessage> = emptyList(),
    val unreadCount: Int = 0
)

data class SharedFileItem(
    val fileName: String,
    val fullPath: String,
    val size: Long,
    val extension: String,
    val bitrate: Int? = null,
    val durationSec: Int? = null
)

data class SharedFolderItem(
    val folderPath: String,
    val files: List<SharedFileItem>
)

data class UserProfileTab(
    val username: String,
    val status: UserStatus = UserStatus.OFFLINE,
    val infoLoading: Boolean = true,
    val filesLoading: Boolean = true,
    val error: String? = null,
    val description: String = "",
    val uploadSlots: Int = 0,
    val queuedUploads: Int = 0,
    val slotAvailable: Boolean = false,
    val publicFolders: List<SharedFolderItem> = emptyList(),
    val privateFolders: List<SharedFolderItem> = emptyList()
)

data class FolderTreeNode(
    val name: String,
    val fullPath: String,
    val children: List<FolderTreeNode> = emptyList(),
    val files: List<SharedFileItem> = emptyList(),
    val totalFileCount: Int = 0,
    val totalSize: Long = 0L
)

private class MutableTreeNode(val name: String, val fullPath: String) {
    val children = linkedMapOf<String, MutableTreeNode>()
    val files = linkedMapOf<String, SharedFileItem>()

    fun toImmutable(): FolderTreeNode {
        val childNodes = children.values.map { it.toImmutable() }.sortedBy { it.name.lowercase() }
        val sortedFiles = files.values.sortedBy { it.fileName.lowercase() }
        val count = sortedFiles.size + childNodes.sumOf { it.totalFileCount }
        val size = sortedFiles.sumOf { it.size } + childNodes.sumOf { it.totalSize }
        return FolderTreeNode(
            name = name,
            fullPath = fullPath,
            children = childNodes,
            files = sortedFiles,
            totalFileCount = count,
            totalSize = size
        )
    }
}

fun buildFolderTree(folders: List<SharedFolderItem>): List<FolderTreeNode> {
    val roots = linkedMapOf<String, MutableTreeNode>()
    for (folder in folders) {
        val parts = folder.folderPath.replace('/', '\\').split('\\').filter { it.isNotEmpty() }
        if (parts.isEmpty()) {
            val root = roots.getOrPut("") { MutableTreeNode("Shared", "") }
            folder.files.forEach { root.files[it.fullPath] = it }
            continue
        }
        var currentMap = roots
        var currentPath = ""
        var currentNode: MutableTreeNode? = null
        for (part in parts) {
            currentPath = if (currentPath.isEmpty()) part else "$currentPath\\$part"
            val node = currentMap.getOrPut(part) { MutableTreeNode(part, currentPath) }
            currentNode = node
            currentMap = node.children
        }
        currentNode?.let { n -> folder.files.forEach { n.files[it.fullPath] = it } }
    }
    return roots.values.map { it.toImmutable() }.sortedBy { it.name.lowercase() }
}

fun collectAllFiles(node: FolderTreeNode): List<Pair<String, SharedFileItem>> {
    val out = ArrayList<Pair<String, SharedFileItem>>(node.totalFileCount.coerceAtLeast(1))
    fun walk(n: FolderTreeNode) {
        for (f in n.files) {
            out.add(n.fullPath to f)
        }
        for (c in n.children) {
            walk(c)
        }
    }
    walk(node)
    return out
}

data class BuddyItem(
    val username: String,
    val status: UserStatus = UserStatus.OFFLINE,
    val avgSpeed: Long = 0L,
    val filesCount: Int = 0,
    val dirsCount: Int = 0,
    val comment: String = ""
)

enum class LogCategory(val label: String) {
    NETWORK("Network"),
    SEARCH("Search"),
    TRANSFER("Transfer"),
    CHAT("Chat"),
    PEER("Peer")
}

data class LogEntry(
    val timestamp: Long,
    val category: LogCategory,
    val message: String
)

data class AppConfig(
    val serverHost: String = "server.slsknet.org",
    val serverPort: Int = 2242,
    val username: String = "",
    val password: String = "",
    val listenPort: Int = 2234,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val downloadTreeUri: String = "",
    val downloadDirLabel: String = "Download/Nicotine+",
    val rememberDownloadFolder: Boolean = false,
    val createUserSubfolder: Boolean = false
)

data class SlskStats(
    val downloadSpeed: Long = 0L,
    val uploadSpeed: Long = 0L,
    val activeDownloadUsers: Int = 0,
    val activeUploadUsers: Int = 0,
    val peerConnectionsCount: Int = 0,
    val totalDownloadedBytes: Long = 0L,
    val totalUploadedBytes: Long = 0L,
    val sharedFoldersCount: Int = 0,
    val sharedFilesCount: Int = 0,
    val sharedTotalBytes: Long = 0L
)

data class SlskState(
    val config: AppConfig = AppConfig(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val userStatus: UserStatus = UserStatus.OFFLINE,
    val motd: String = "",
    val externalIp: String = "",
    val searchTabs: List<SearchTab> = emptyList(),
    val activeSearchToken: Long? = null,
    val downloads: List<TransferItem> = emptyList(),
    val uploads: List<TransferItem> = emptyList(),
    val roomsList: List<RoomEntry> = emptyList(),
    val joinedRooms: List<JoinedRoom> = emptyList(),
    val activeRoomName: String? = null,
    val privateChats: List<PrivateChat> = emptyList(),
    val activePrivateUser: String? = null,
    val userProfiles: List<UserProfileTab> = emptyList(),
    val activeProfileUser: String? = null,
    val buddies: List<BuddyItem> = emptyList(),
    val likes: List<String> = emptyList(),
    val dislikes: List<String> = emptyList(),
    val recommendations: List<Pair<String, Int>> = emptyList(),
    val similarUsers: List<Pair<String, Int>> = emptyList(),
    val wishlist: List<String> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val localSharedFolders: List<SharedFolderItem> = emptyList(),
    val stats: SlskStats = SlskStats()
)
