package org.nicotine_plus.nicodroid.protocol

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import org.nicotine_plus.nicodroid.ui.theme.ThemeMode
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object SlskClient {
    private const val TAG = "SlskClient"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val peerExecutor = ThreadPoolExecutor(
        16, 128, 30L, TimeUnit.SECONDS,
        LinkedBlockingQueue(256),
        ThreadPoolExecutor.DiscardOldestPolicy()
    ).apply { allowCoreThreadTimeOut(true) }
    private val peerScope = CoroutineScope(SupervisorJob() + peerExecutor.asCoroutineDispatcher())
    private val incomingPeerSemaphore = Semaphore(64)

    private val _state = MutableStateFlow(SlskState())
    val state: StateFlow<SlskState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var serverSocket: Socket? = null
    private var listenServerSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var listenerJob: Job? = null
    private var pingJob: Job? = null

    private val tokenGen = AtomicLong(1000L)
    private val peerSockets = ConcurrentHashMap<String, Socket>()
    private val connectingPeers = ConcurrentHashMap.newKeySet<String>()
    private val peerAddresses = ConcurrentHashMap<String, Pair<String, Int>>()
    private val pendingPeerMessages = ConcurrentHashMap<String, MutableList<ByteArray>>()
    private val pendingIndirectTokens = ConcurrentHashMap<Long, Pair<String, String>>() // token -> (username, connType)
    private data class UploadTask(
        val uploadId: String,
        val username: String,
        val transferToken: Long,
        val uri: Uri,
        val size: Long
    )

    private val pendingFolderDownloads = ConcurrentHashMap<Long, Pair<String, String>>() // token -> (username, folderPath)
    private val localSharedFileUris = ConcurrentHashMap<String, Pair<Uri, Long>>() // sharePath -> (uri, size)
    private val pendingUploads = ConcurrentHashMap<Long, UploadTask>() // transferToken -> UploadTask
    private val pendingUploadIndirect = ConcurrentHashMap<Long, UploadTask>() // indirectToken -> UploadTask
    private val activeTransfers = ConcurrentHashMap<String, Job>()
    private val activeTransferSockets = ConcurrentHashMap<String, Socket>()
    private val serverOutChannel = Channel<ByteArray>(Channel.UNLIMITED)
    private val knownFileHashes = ConcurrentHashMap<String, String>() // sha256 -> localPath
    @Volatile private var lastNetworkId: String? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        loadConfig()
        loadHashes()
        loadDownloads()
        scanDownloadsFolder()
        registerNetworkCallback(context.applicationContext)
        connect()
    }

    private fun loadHashes() {
        val prefs = appContext?.getSharedPreferences("nicodroid_hashes", Context.MODE_PRIVATE) ?: return
        prefs.all.forEach { (k, v) ->
            if (v is String) knownFileHashes[k] = v
        }
    }

    private fun saveHash(sha256: String, path: String) {
        knownFileHashes[sha256] = path
        appContext?.getSharedPreferences("nicodroid_hashes", Context.MODE_PRIVATE)?.edit()
            ?.putString(sha256, path)
            ?.apply()
    }

    private fun isExistingFileValid(uriOrPath: String): Boolean {
        val ctx = appContext ?: return false
        return runCatching {
            if (uriOrPath.startsWith("content://")) {
                ctx.contentResolver.openFileDescriptor(Uri.parse(uriOrPath), "r")?.use { true } ?: false
            } else {
                File(uriOrPath).exists()
            }
        }.getOrDefault(false)
    }

    private fun saveDownloads() {
        val ctx = appContext ?: return
        val st = _state.value
        val arr = JSONArray()
        st.downloads.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id)
                put("username", d.username)
                put("remotePath", d.remotePath)
                put("fileName", d.fileName)
                put("folderName", d.folderName)
                put("size", d.size)
                put("transferred", d.transferred)
                put("status", d.status.name)
                put("statusReason", d.statusReason)
                put("localPath", d.localPath)
                put("targetTreeUri", d.targetTreeUri)
                put("targetDirLabel", d.targetDirLabel)
                put("createUserSubfolder", d.createUserSubfolder)
            })
        }
        ctx.getSharedPreferences("nicodroid_downloads", Context.MODE_PRIVATE).edit()
            .putString("items", arr.toString())
            .putLong("total_bytes", st.stats.totalDownloadedBytes)
            .apply()
    }

    fun scanDownloadsFolder() {
        val ctx = appContext ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        scope.launch {
            val discovered = linkedMapOf<String, Triple<String, String, Pair<String, Long>>>() // key -> (user, folder, (fileName, size))
            val uris = linkedMapOf<String, Uri>()

            fun queryStore(storeUri: Uri) {
                val proj = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE
                )
                val sel = "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH}=?) AND ${MediaStore.MediaColumns.IS_PENDING}=0"
                runCatching {
                    ctx.contentResolver.query(storeUri, proj, sel, arrayOf("Download/Nicotine+/%", "Download/Nicotine+/"), null)?.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getLong(0)
                            val name = c.getString(1) ?: continue
                            if (name.startsWith(".pending")) continue
                            val rel = c.getString(2) ?: continue
                            val sz = c.getLong(3)
                            val sub = rel.removePrefix("Download/Nicotine+/").trim('/')
                            val parts = sub.split('/').filter { it.isNotEmpty() }
                            val user = parts.firstOrNull() ?: "Local"
                            val folder = if (parts.size > 1) parts.drop(1).joinToString("\\") else ""
                            val key = "$user|$folder|$name"
                            if (!discovered.containsKey(key)) {
                                discovered[key] = Triple(user, folder, name to sz)
                                uris[key] = android.content.ContentUris.withAppendedId(storeUri, id)
                            }
                        }
                    }
                }
            }

            queryStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            queryStore(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)

            val folderMap = linkedMapOf<String, MutableList<SharedFileItem>>()
            localSharedFileUris.clear()
            var totalBytes = 0L
            discovered.forEach { (key, triple) ->
                val (user, folder, filePair) = triple
                val (name, sz) = filePair
                totalBytes += sz
                val sharePath = if (folder.isEmpty()) "Nicotine+\\$user" else "Nicotine+\\$user\\$folder"
                val fullSharePath = "$sharePath\\$name"
                uris[key]?.let { localSharedFileUris[fullSharePath] = it to sz }
                val list = folderMap.getOrPut(sharePath) { mutableListOf() }
                list.add(
                    SharedFileItem(
                        fileName = name,
                        fullPath = fullSharePath,
                        size = sz,
                        extension = name.substringAfterLast('.', "").lowercase()
                    )
                )
            }
            val sharedFolders = folderMap.map { (p, files) -> SharedFolderItem(p, files) }

            var addedCount = 0
            _state.update { st ->
                val existingKeys = st.downloads.map { d ->
                    val u = d.username.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val f = d.folderName.replace('/', '\\').substringAfterLast('\\').trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val n = d.fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    "$u|$f|$n"
                }.toMutableSet()

                val newItems = mutableListOf<TransferItem>()
                discovered.forEach { (key, triple) ->
                    val (user, folder, filePair) = triple
                    val (name, sz) = filePair
                    if (key !in existingKeys) {
                        existingKeys.add(key)
                        addedCount++
                        newItems.add(
                            TransferItem(
                                id = UUID.randomUUID().toString(),
                                direction = TransferDirection.DOWNLOAD,
                                username = user,
                                remotePath = "Nicotine+\\$user\\$folder\\$name",
                                fileName = name,
                                folderName = folder,
                                size = sz,
                                transferred = sz,
                                status = TransferStatus.FINISHED,
                                statusReason = "In Downloads/Nicotine+",
                                localPath = uris[key]?.toString() ?: "Download/Nicotine+/$user/$folder/$name"
                            )
                        )
                    }
                }
                st.copy(
                    downloads = st.downloads + newItems,
                    localSharedFolders = sharedFolders,
                    stats = st.stats.copy(
                        sharedFoldersCount = sharedFolders.size,
                        sharedFilesCount = discovered.size,
                        sharedTotalBytes = totalBytes,
                        totalDownloadedBytes = maxOf(st.stats.totalDownloadedBytes, totalBytes)
                    )
                )
            }
            if (addedCount > 0) saveDownloads()
            if (_state.value.connectionState == ConnectionState.CONNECTED) {
                sendServer(SlskMessages.packSharedFoldersFiles(sharedFolders.size, discovered.size))
            }
            log(LogCategory.TRANSFER, "Scanned Download/Nicotine+: ${sharedFolders.size} folders, ${discovered.size} files")
        }
    }

    private fun loadDownloads() {
        val ctx = appContext ?: return
        val prefs = ctx.getSharedPreferences("nicodroid_downloads", Context.MODE_PRIVATE)
        val raw = prefs.getString("items", null) ?: return
        val totalBytes = prefs.getLong("total_bytes", 0L)
        val list = mutableListOf<TransferItem>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val st = runCatching { TransferStatus.valueOf(o.getString("status")) }.getOrDefault(TransferStatus.QUEUED)
                val restoredStatus = if (st == TransferStatus.CONNECTING || st == TransferStatus.TRANSFERRING) {
                    TransferStatus.QUEUED
                } else st
                list.add(
                    TransferItem(
                        id = o.getString("id"),
                        direction = TransferDirection.DOWNLOAD,
                        username = o.getString("username"),
                        remotePath = o.getString("remotePath"),
                        fileName = o.getString("fileName"),
                        folderName = o.optString("folderName", ""),
                        size = o.optLong("size", 0L),
                        transferred = if (restoredStatus == TransferStatus.FINISHED) o.optLong("transferred", 0L) else 0L,
                        status = restoredStatus,
                        statusReason = o.optString("statusReason", ""),
                        localPath = o.optString("localPath", ""),
                        targetTreeUri = o.optString("targetTreeUri", ""),
                        targetDirLabel = o.optString("targetDirLabel", ""),
                        createUserSubfolder = if (o.has("createUserSubfolder")) o.optBoolean("createUserSubfolder", false) else true
                    )
                )
            }
        }
        _state.update {
            it.copy(
                downloads = list,
                stats = it.stats.copy(totalDownloadedBytes = totalBytes)
            )
        }
    }

    private fun computeSha256(uri: Uri): String? {
        val resolver = appContext?.contentResolver ?: return null
        return runCatching {
            resolver.openInputStream(uri)?.use { inp ->
                val md = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(65536)
                while (true) {
                    val r = inp.read(buf)
                    if (r <= 0) break
                    md.update(buf, 0, r)
                }
                md.digest().joinToString("") { "%02x".format(it) }
            }
        }.getOrNull()
    }

    private fun findExistingDownload(
        safeUser: String,
        lastFolder: String,
        safeFile: String,
        expectedSize: Long,
        targetTreeUri: String = "",
        createUserSubfolder: Boolean = false
    ): Pair<String, Uri>? {
        val ctx = appContext ?: return null
        val segments = if (createUserSubfolder) {
            listOf(safeUser, lastFolder).filter { it.isNotEmpty() }
        } else {
            listOf(lastFolder).filter { it.isNotEmpty() }
        }
        if (targetTreeUri.isNotBlank()) {
            val dir = FileHelper.findOrCreateSafPath(ctx, targetTreeUri, segments)
            val existing = dir?.findFile(safeFile)
            if (existing != null && existing.isFile && (expectedSize <= 0L || existing.length() == expectedSize)) {
                return existing.uri.toString() to existing.uri
            }
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val relDir = if (segments.isEmpty()) "Download/Nicotine+/" else "Download/Nicotine+/${segments.joinToString("/")}/"
        val proj = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.SIZE)
        val sel = "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=? AND ${MediaStore.Downloads.IS_PENDING}=0"
        return runCatching {
            ctx.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                proj,
                sel,
                arrayOf(safeFile, relDir),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val sz = c.getLong(1)
                    if (expectedSize <= 0L || sz == expectedSize) {
                        val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        return@use ("$relDir$safeFile" to uri)
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun registerNetworkCallback(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    val id = "${network}_vpn=$isVpn"
                    val prev = lastNetworkId
                    lastNetworkId = id
                    if (prev != null && prev != id) {
                        reconnectForNetworkChange(isVpn)
                    }
                }

                override fun onLost(network: Network) {
                    log(LogCategory.NETWORK, "Network lost, waiting for new route...")
                }
            })
        }
    }

    private fun reconnectForNetworkChange(isVpn: Boolean) {
        log(LogCategory.NETWORK, "Network/VPN changed (vpn=$isVpn), reconnecting...")
        peerSockets.values.forEach { runCatching { it.close() } }
        peerSockets.clear()
        connectingPeers.clear()
        peerAddresses.clear()
        _state.update { st ->
            st.copy(
                stats = st.stats.copy(peerConnectionsCount = 0, downloadSpeed = 0L),
                downloads = st.downloads.map { d ->
                    if (d.status == TransferStatus.CONNECTING || d.status == TransferStatus.TRANSFERRING) {
                        d.copy(status = TransferStatus.QUEUED, speedBytesPerSec = 0L)
                    } else d
                }
            )
        }
        closeServerSocket()
    }

    private fun configureSocket(sock: Socket, isFile: Boolean = false) {
        runCatching {
            sock.keepAlive = true
            sock.tcpNoDelay = true
            sock.receiveBufferSize = if (isFile) 512 * 1024 else 256 * 1024
            sock.sendBufferSize = 256 * 1024
        }
    }

    private fun loadConfig() {
        val prefs = appContext?.getSharedPreferences("nicodroid_prefs", Context.MODE_PRIVATE) ?: return
        val cfg = AppConfig(
            serverHost = prefs.getString("server_host", "server.slsknet.org") ?: "server.slsknet.org",
            serverPort = prefs.getInt("server_port", 2242),
            username = prefs.getString("username", "") ?: "",
            password = prefs.getString("password", "") ?: "",
            listenPort = prefs.getInt("listen_port", 2234),
            themeMode = ThemeMode.entries.getOrNull(prefs.getInt("theme_mode", 0)) ?: ThemeMode.DARK,
            downloadTreeUri = prefs.getString("download_tree_uri", "") ?: "",
            downloadDirLabel = prefs.getString("download_dir_label", "Download/Nicotine+") ?: "Download/Nicotine+",
            rememberDownloadFolder = prefs.getBoolean("remember_download_folder", false),
            createUserSubfolder = prefs.getBoolean("create_user_subfolder", false)
        )
        val wishlist = prefs.getStringSet("wishlist", emptySet())?.toList()?.sorted() ?: emptyList()
        val buddies = prefs.getStringSet("buddies", emptySet())?.map { BuddyItem(username = it) } ?: emptyList()
        _state.update { it.copy(config = cfg, wishlist = wishlist, buddies = buddies) }
    }

    fun updateConfig(cfg: AppConfig, reconnectIfNeeded: Boolean = false) {
        appContext?.getSharedPreferences("nicodroid_prefs", Context.MODE_PRIVATE)?.edit()?.apply {
            putString("server_host", cfg.serverHost)
            putInt("server_port", cfg.serverPort)
            putString("username", cfg.username)
            putString("password", cfg.password)
            putInt("listen_port", cfg.listenPort)
            putInt("theme_mode", cfg.themeMode.ordinal)
            putString("download_tree_uri", cfg.downloadTreeUri)
            putString("download_dir_label", cfg.downloadDirLabel)
            putBoolean("remember_download_folder", cfg.rememberDownloadFolder)
            putBoolean("create_user_subfolder", cfg.createUserSubfolder)
            apply()
        }
        _state.update { it.copy(config = cfg) }
        if (reconnectIfNeeded) {
            disconnect()
            connect()
        }
    }

    fun setDownloadFolder(
        treeUri: String,
        label: String,
        remember: Boolean,
        createUserSubfolder: Boolean = _state.value.config.createUserSubfolder
    ) {
        val updated = _state.value.config.copy(
            downloadTreeUri = treeUri,
            downloadDirLabel = label.ifBlank { "Download/Nicotine+" },
            rememberDownloadFolder = remember,
            createUserSubfolder = createUserSubfolder
        )
        updateConfig(updated, reconnectIfNeeded = false)
    }

    fun setRememberDownloadFolder(remember: Boolean) {
        updateConfig(_state.value.config.copy(rememberDownloadFolder = remember), reconnectIfNeeded = false)
    }

    fun setCreateUserSubfolder(enabled: Boolean) {
        updateConfig(_state.value.config.copy(createUserSubfolder = enabled), reconnectIfNeeded = false)
    }

    fun setThemeMode(mode: ThemeMode) {
        updateConfig(_state.value.config.copy(themeMode = mode), reconnectIfNeeded = false)
    }

    private fun log(cat: LogCategory, msg: String) {
        Log.i(TAG, "[${cat.label}] $msg")
        _state.update { st ->
            val next = (st.logs + LogEntry(System.currentTimeMillis(), cat, msg)).takeLast(400)
            st.copy(logs = next)
        }
    }

    fun connect() {
        if (serverJob?.isActive == true) return
        val cfg = _state.value.config
        if (cfg.username.isBlank() || cfg.password.isBlank()) {
            log(LogCategory.NETWORK, "Cannot connect: username or password is empty")
            return
        }
        startPeerListener(cfg.listenPort)
        serverJob = scope.launch {
            var backoffMs = 2000L
            while (isActive) {
                try {
                    _state.update { it.copy(connectionState = ConnectionState.CONNECTING) }
                    log(LogCategory.NETWORK, "Connecting to ${cfg.serverHost}:${cfg.serverPort} as ${cfg.username}...")
                    val sock = Socket()
                    configureSocket(sock, isFile = false)
                    sock.soTimeout = 75_000
                    sock.connect(InetSocketAddress(cfg.serverHost, cfg.serverPort), 10000)
                    serverSocket = sock
                    backoffMs = 1000L

                    while (serverOutChannel.tryReceive().isSuccess) { /* drain stale packets */ }
                    val writerJob = launch {
                        val out = sock.getOutputStream()
                        for (pkt in serverOutChannel) {
                            out.write(pkt)
                            out.flush()
                        }
                    }
                    try {
                        sendServer(SlskMessages.packLogin(cfg.username, cfg.password))
                        readServerLoop(sock)
                    } finally {
                        writerJob.cancel()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log(LogCategory.NETWORK, "Server connection error: ${e.message}")
                } finally {
                    closeServerSocket()
                    _state.update {
                        it.copy(
                            connectionState = ConnectionState.DISCONNECTED,
                            userStatus = UserStatus.OFFLINE
                        )
                    }
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(30000L)
            }
        }
    }

    fun disconnect() {
        serverJob?.cancel()
        serverJob = null
        pingJob?.cancel()
        pingJob = null
        listenerJob?.cancel()
        listenerJob = null
        try { listenServerSocket?.close() } catch (_: Exception) {}
        listenServerSocket = null
        closeServerSocket()
        peerSockets.values.forEach { runCatching { it.close() } }
        peerSockets.clear()
        _state.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                userStatus = UserStatus.OFFLINE,
                stats = it.stats.copy(peerConnectionsCount = 0)
            )
        }
        log(LogCategory.NETWORK, "Disconnected from server")
    }

    private fun closeServerSocket() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun sendServer(bytes: ByteArray) {
        serverOutChannel.trySend(bytes)
    }

    private fun startPeerListener(preferredPort: Int) {
        if (listenerJob?.isActive == true) return
        listenerJob = scope.launch {
            try {
                val ss = try {
                    ServerSocket(preferredPort)
                } catch (_: Exception) {
                    ServerSocket(0)
                }
                listenServerSocket = ss
                log(LogCategory.PEER, "Listening for peers on port ${ss.localPort}")
                while (isActive) {
                    val client = ss.accept()
                    peerScope.launch { handleIncomingPeerSocket(client) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log(LogCategory.PEER, "Peer listener stopped: ${e.message}")
            }
        }
    }

    private suspend fun readServerLoop(sock: Socket) {
        val dis = DataInputStream(sock.getInputStream())
        while (currentCoroutineContext().isActive) {
            val lenBuf = ByteArray(4)
            dis.readFully(lenBuf)
            val length = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
            if (length < 4 || length > 16 * 1024 * 1024) break
            val payload = ByteArray(length)
            dis.readFully(payload)
            val code = ByteBuffer.wrap(payload, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val body = payload.copyOfRange(4, payload.size)
            handleServerMessage(code, body)
        }
    }

    private fun handleServerMessage(code: Int, body: ByteArray) {
        val r = SlskReader(body)
        when (code) {
            SlskMessages.SERVER_LOGIN -> {
                val success = r.readBool()
                if (success) {
                    val motd = r.readString()
                    val ip = if (r.remaining >= 4) r.readIpAddress() else ""
                    _state.update {
                        it.copy(
                            connectionState = ConnectionState.CONNECTED,
                            userStatus = UserStatus.ONLINE,
                            motd = motd,
                            externalIp = ip
                        )
                    }
                    log(LogCategory.NETWORK, "Logged in as ${_state.value.config.username} (IP: $ip)")
                    val port = listenServerSocket?.localPort ?: _state.value.config.listenPort
                    sendServer(SlskMessages.packSetWaitPort(port))
                    val st = _state.value.stats
                    sendServer(SlskMessages.packSharedFoldersFiles(st.sharedFoldersCount, st.sharedFilesCount))
                    sendServer(SlskMessages.packHaveNoParent(true))
                    sendServer(SlskMessages.packAcceptChildren(false))
                    sendServer(SlskMessages.packSetStatus(UserStatus.ONLINE))
                    sendServer(SlskMessages.packRoomList())
                    _state.value.buddies.forEach { sendServer(SlskMessages.packWatchUser(it.username)) }
                    _state.value.downloads.filter { it.status == TransferStatus.QUEUED }.forEach { d ->
                        sendPeerMessage(d.username, SlskMessages.packQueueUpload(d.remotePath))
                    }
                    startPingLoop()
                } else {
                    val reason = r.readString()
                    log(LogCategory.NETWORK, "Login rejected: $reason")
                    disconnect()
                }
            }
            SlskMessages.SERVER_RELOGGED -> {
                log(LogCategory.NETWORK, "Disconnected: logged in from another location")
                disconnect()
            }
            SlskMessages.SERVER_GET_PEER_ADDRESS -> {
                val user = r.readString()
                val ip = r.readIpAddress()
                val port = r.readUInt32().toInt()
                if (ip != "0.0.0.0" && port > 0) {
                    peerAddresses[user] = ip to port
                    connectDirectToPeer(user, ip, port)
                } else {
                    log(LogCategory.PEER, "No address for $user, trying indirect ConnectToPeer")
                    requestIndirectConnect(user, "P")
                }
            }
            SlskMessages.SERVER_CANT_CONNECT_TO_PEER -> {
                val token = r.readUInt32()
                val user = r.readString()
                pendingIndirectTokens.remove(token)
                connectingPeers.remove(user)
                markProfileUnavailable(user, "Could not connect to $user")
                log(LogCategory.PEER, "CantConnectToPeer: $user")
            }
            SlskMessages.SERVER_WATCH_USER -> {
                val user = r.readString()
                val exists = r.readBool()
                if (exists && r.remaining >= 24) {
                    val status = UserStatus.fromCode(r.readUInt32().toInt())
                    val avgSpeed = r.readUInt32()
                    r.readUInt32() // upload_number
                    r.readUInt32() // unknown
                    val files = r.readUInt32().toInt()
                    val dirs = r.readUInt32().toInt()
                    _state.update { st ->
                        st.copy(
                            buddies = st.buddies.map {
                                if (it.username == user) it.copy(status = status, avgSpeed = avgSpeed, filesCount = files, dirsCount = dirs) else it
                            },
                            privateChats = st.privateChats.map { if (it.username == user) it.copy(status = status) else it },
                            userProfiles = st.userProfiles.map { if (it.username == user) it.copy(status = status) else it }
                        )
                    }
                }
            }
            SlskMessages.SERVER_CONNECT_TO_PEER -> {
                val user = r.readString()
                val type = r.readString()
                val ip = r.readIpAddress()
                val port = r.readUInt32().toInt()
                val token = r.readUInt32()
                if (ip != "0.0.0.0" && port > 0) {
                    peerAddresses[user] = ip to port
                }
                peerScope.launch {
                    val s = Socket()
                    try {
                        configureSocket(s, isFile = (type == "F"))
                        if (type == "F") {
                            s.connect(InetSocketAddress(ip, port), 5000)
                            s.getOutputStream().write(SlskMessages.packPierceFireWall(token))
                            s.getOutputStream().flush()
                        } else {
                            incomingPeerSemaphore.withPermit {
                                s.connect(InetSocketAddress(ip, port), 3000)
                                s.getOutputStream().write(SlskMessages.packPierceFireWall(token))
                                s.getOutputStream().flush()
                            }
                        }
                        if (type == "P") {
                            registerPeerSocket(user, s)
                            readPeerLoop(user, s)
                        } else if (type == "F") {
                            handleIncomingFileSocket(user, s)
                        } else {
                            s.close()
                        }
                    } catch (e: Exception) {
                        runCatching { s.close() }
                        sendServer(SlskMessages.packCantConnectToPeer(token, user))
                    }
                }
            }
            SlskMessages.SERVER_ROOM_LIST -> {
                val count = r.readUInt32().toInt().coerceIn(0, 5000)
                val names = (0 until count).map { r.readString() }
                val countsCount = r.readUInt32().toInt().coerceIn(0, 5000)
                val rooms = names.mapIndexed { idx, name ->
                    val uc = if (idx < countsCount) r.readUInt32().toInt() else 0
                    RoomEntry(name, uc)
                }.sortedByDescending { it.userCount }
                _state.update { it.copy(roomsList = rooms) }
            }
            SlskMessages.SERVER_JOIN_ROOM -> {
                val room = r.readString()
                val userCount = r.readUInt32().toInt().coerceIn(0, 5000)
                val users = (0 until userCount).map { r.readString() }
                _state.update { st ->
                    val existing = st.joinedRooms.any { it.name == room }
                    val updated = if (existing) {
                        st.joinedRooms.map { if (it.name == room) it.copy(users = users) else it }
                    } else {
                        st.joinedRooms + JoinedRoom(
                            name = room,
                            users = users,
                            messages = listOf(
                                ChatMessage(UUID.randomUUID().toString(), System.currentTimeMillis(), "", "Joined room $room (${users.size} users)", isSystem = true)
                            )
                        )
                    }
                    st.copy(joinedRooms = updated, activeRoomName = room)
                }
                log(LogCategory.CHAT, "Joined room $room")
            }
            SlskMessages.SERVER_LEAVE_ROOM -> {
                val room = r.readString()
                _state.update { st ->
                    val rem = st.joinedRooms.filterNot { it.name == room }
                    val nextActive = if (st.activeRoomName == room) rem.firstOrNull()?.name else st.activeRoomName
                    st.copy(joinedRooms = rem, activeRoomName = nextActive)
                }
            }
            SlskMessages.SERVER_USER_JOINED_ROOM -> {
                val room = r.readString()
                val user = r.readString()
                _state.update { st ->
                    st.copy(joinedRooms = st.joinedRooms.map {
                        if (it.name == room && user !in it.users) it.copy(users = it.users + user) else it
                    })
                }
            }
            SlskMessages.SERVER_USER_LEFT_ROOM -> {
                val room = r.readString()
                val user = r.readString()
                _state.update { st ->
                    st.copy(joinedRooms = st.joinedRooms.map {
                        if (it.name == room) it.copy(users = it.users - user) else it
                    })
                }
            }
            SlskMessages.SERVER_SAY_CHATROOM -> {
                val room = r.readString()
                val user = r.readString()
                val msg = r.readString()
                val isOwn = user == _state.value.config.username
                _state.update { st ->
                    st.copy(joinedRooms = st.joinedRooms.map {
                        if (it.name == room) {
                            it.copy(messages = (it.messages + ChatMessage(UUID.randomUUID().toString(), System.currentTimeMillis(), user, msg, isOwn = isOwn)).takeLast(300))
                        } else it
                    })
                }
            }
            SlskMessages.SERVER_ROOM_TICKERS -> {
                val room = r.readString()
                val count = r.readUInt32().toInt().coerceIn(0, 200)
                val firstTicker = if (count > 0) {
                    val u = r.readString()
                    val t = r.readString()
                    "$u: $t"
                } else ""
                _state.update { st ->
                    st.copy(joinedRooms = st.joinedRooms.map { if (it.name == room) it.copy(ticker = firstTicker) else it })
                }
            }
            SlskMessages.SERVER_MESSAGE_USER -> {
                val msgId = r.readUInt32()
                r.readUInt32() // timestamp
                val user = r.readString()
                val msg = r.readString()
                sendServer(SlskMessages.packMessageAcked(msgId))
                _state.update { st ->
                    val existing = st.privateChats.any { it.username == user }
                    val chatMsg = ChatMessage(UUID.randomUUID().toString(), System.currentTimeMillis(), user, msg, isOwn = false)
                    val updated = if (existing) {
                        st.privateChats.map {
                            if (it.username == user) it.copy(
                                messages = (it.messages + chatMsg).takeLast(300),
                                unreadCount = if (st.activePrivateUser == user) 0 else it.unreadCount + 1
                            ) else it
                        }
                    } else {
                        st.privateChats + PrivateChat(username = user, messages = listOf(chatMsg), unreadCount = 1)
                    }
                    st.copy(privateChats = updated, activePrivateUser = st.activePrivateUser ?: user)
                }
                log(LogCategory.CHAT, "PM from $user")
            }
            SlskMessages.SERVER_GET_USER_STATUS -> {
                val user = r.readString()
                val status = UserStatus.fromCode(r.readUInt32().toInt())
                _state.update { st ->
                    st.copy(
                        buddies = st.buddies.map { if (it.username == user) it.copy(status = status) else it },
                        privateChats = st.privateChats.map { if (it.username == user) it.copy(status = status) else it },
                        userProfiles = st.userProfiles.map { if (it.username == user) it.copy(status = status) else it }
                    )
                }
            }
            SlskMessages.SERVER_RECOMMENDATIONS -> {
                val count = r.readUInt32().toInt().coerceIn(0, 200)
                val recs = (0 until count).map { r.readString() to r.readInt32() }
                _state.update { it.copy(recommendations = recs) }
            }
            SlskMessages.SERVER_SIMILAR_USERS -> {
                val count = r.readUInt32().toInt().coerceIn(0, 200)
                val sim = (0 until count).map { r.readString() to r.readInt32() }
                _state.update { it.copy(similarUsers = sim) }
            }
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                sendServer(SlskMessages.packServerPing())
            }
        }
    }

    private fun markProfileUnavailable(username: String, reason: String) {
        _state.update { st ->
            st.copy(userProfiles = st.userProfiles.map {
                if (it.username == username && (it.infoLoading || it.filesLoading)) {
                    it.copy(infoLoading = false, filesLoading = false, error = reason)
                } else it
            })
        }
    }

    private fun requestIndirectConnect(username: String, connType: String) {
        val tok = tokenGen.incrementAndGet()
        pendingIndirectTokens[tok] = username to connType
        sendServer(SlskMessages.packConnectToPeer(tok, username, connType))
        scope.launch {
            delay(15_000L)
            if (pendingIndirectTokens.remove(tok) != null) {
                connectingPeers.remove(username)
                markProfileUnavailable(username, "Connection to $username timed out")
            }
        }
    }

    private fun connectDirectToPeer(username: String, ip: String, port: Int) {
        peerScope.launch {
            try {
                val s = Socket()
                configureSocket(s, isFile = false)
                s.connect(InetSocketAddress(ip, port), 3000)
                s.getOutputStream().write(SlskMessages.packPeerInit(_state.value.config.username, "P"))
                s.getOutputStream().flush()
                registerPeerSocket(username, s)
                readPeerLoop(username, s)
            } catch (e: Exception) {
                requestIndirectConnect(username, "P")
            }
        }
    }

    private fun registerPeerSocket(username: String, sock: Socket) {
        connectingPeers.remove(username)
        val existing = peerSockets[username]
        if (existing == null || existing.isClosed) {
            peerSockets[username] = sock
        }
        val activeSock = peerSockets[username] ?: sock
        _state.update { it.copy(stats = it.stats.copy(peerConnectionsCount = peerSockets.size)) }
        val queued = pendingPeerMessages.remove(username) ?: return
        peerScope.launch {
            val copy = synchronized(queued) { queued.toList() }
            val out = activeSock.getOutputStream()
            copy.forEach { msg ->
                runCatching {
                    synchronized(out) {
                        out.write(msg)
                        out.flush()
                    }
                }
            }
        }
    }

    private fun sendPeerMessage(username: String, bytes: ByteArray) {
        val existing = peerSockets[username]
        if (existing != null && !existing.isClosed) {
            scope.launch {
                try {
                    val out = existing.getOutputStream()
                    synchronized(out) {
                        out.write(bytes)
                        out.flush()
                    }
                } catch (_: Exception) {
                    peerSockets.remove(username)
                    pendingPeerMessages.getOrPut(username) { Collections.synchronizedList(mutableListOf()) }.add(bytes)
                    if (connectingPeers.add(username)) {
                        val cached = peerAddresses[username]
                        if (cached != null) connectDirectToPeer(username, cached.first, cached.second)
                        else sendServer(SlskMessages.packGetPeerAddress(username))
                    }
                }
            }
        } else {
            pendingPeerMessages.getOrPut(username) { Collections.synchronizedList(mutableListOf()) }.add(bytes)
            if (connectingPeers.add(username)) {
                val cached = peerAddresses[username]
                if (cached != null) connectDirectToPeer(username, cached.first, cached.second)
                else sendServer(SlskMessages.packGetPeerAddress(username))
            }
        }
    }

    private suspend fun handleIncomingPeerSocket(sock: Socket) {
        try {
            sock.soTimeout = 10_000
            val dis = DataInputStream(sock.getInputStream())
            val lenBuf = ByteArray(4)
            dis.readFully(lenBuf)
            val length = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
            if (length <= 0 || length > 4096) { sock.close(); return }
            val payload = ByteArray(length)
            dis.readFully(payload)
            val initCode = payload[0].toInt() and 0xFF
            val r = SlskReader(payload, 1)
            if (initCode == SlskMessages.PEER_INIT_HANDSHAKE) {
                val user = r.readString()
                val type = r.readString()
                when (type) {
                    "P" -> {
                        registerPeerSocket(user, sock)
                        readPeerLoop(user, sock)
                    }
                    "F" -> handleIncomingFileSocket(user, sock)
                    else -> sock.close()
                }
            } else if (initCode == SlskMessages.PEER_INIT_PIERCE_FIREWALL) {
                val token = r.readUInt32()
                val uploadTask = pendingUploadIndirect.remove(token)
                if (uploadTask != null) {
                    pendingIndirectTokens.remove(token)
                    streamUploadOverSocket(uploadTask, sock)
                    return
                }
                val info = pendingIndirectTokens.remove(token)
                if (info != null && info.second == "P") {
                    registerPeerSocket(info.first, sock)
                    readPeerLoop(info.first, sock)
                } else if (info != null && info.second == "F") {
                    handleIncomingFileSocket(info.first, sock)
                } else {
                    sock.close()
                }
            } else {
                sock.close()
            }
        } catch (_: Exception) {
            runCatching { sock.close() }
        }
    }

    private suspend fun readPeerLoop(username: String, sock: Socket) {
        try {
            sock.soTimeout = 30_000
            val dis = DataInputStream(sock.getInputStream())
            while (currentCoroutineContext().isActive) {
                val lenBuf = ByteArray(4)
                dis.readFully(lenBuf)
                val length = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
                if (length < 4 || length > 32 * 1024 * 1024) break
                val payload = ByteArray(length)
                dis.readFully(payload)
                val code = ByteBuffer.wrap(payload, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
                val body = payload.copyOfRange(4, payload.size)
                handlePeerMessage(username, code, body)
            }
        } catch (_: Exception) {
        } finally {
            peerSockets.remove(username, sock)
            _state.update { it.copy(stats = it.stats.copy(peerConnectionsCount = peerSockets.size)) }
            runCatching { sock.close() }
        }
    }

    private fun handlePeerMessage(username: String, code: Int, body: ByteArray) {
        when (code) {
            SlskMessages.PEER_FILE_SEARCH_RESPONSE -> {
                val results = SlskMessages.parseFileSearchResponse(body)
                if (results.isEmpty()) return
                val token = results.first().token
                _state.update { st ->
                    val buddySet = st.buddies.map { it.username }.toSet()
                    st.copy(searchTabs = st.searchTabs.map { tab ->
                        if (tab.token == token) {
                            val filteredNew = if (tab.scope == SearchScope.BUDDIES) {
                                results.filter { it.username in buddySet }
                            } else results
                            val map = LinkedHashMap<String, SearchResult>(tab.results.size + filteredNew.size)
                            tab.results.forEach { map["${it.username}|${it.fullPath}"] = it }
                            filteredNew.forEach { map["${it.username}|${it.fullPath}"] = it }
                            tab.copy(results = map.values.take(2500))
                        } else tab
                    })
                }
            }
            SlskMessages.PEER_SHARED_FILE_LIST_RESPONSE -> {
                val (pub, priv) = SlskMessages.parseSharedFileListResponse(body)
                _state.update { st ->
                    st.copy(
                        userProfiles = st.userProfiles.map {
                            if (it.username == username) it.copy(filesLoading = false, error = null, publicFolders = pub, privateFolders = priv) else it
                        }
                    )
                }
            }
            SlskMessages.PEER_FOLDER_CONTENTS_RESPONSE -> {
                val (token, _, folders) = SlskMessages.parseFolderContentsResponse(body)
                if (pendingFolderDownloads.remove(token) != null) {
                    var count = 0
                    for (folder in folders) {
                        for (file in folder.files) {
                            downloadFile(username, file.fullPath, file.fileName, folder.folderPath, file.size)
                            count++
                        }
                    }
                    log(LogCategory.TRANSFER, "Queued $count files from folder response ($username)")
                }
            }
            SlskMessages.PEER_USER_INFO_RESPONSE -> {
                val r = SlskReader(body)
                val desc = r.readString()
                if (r.readBool()) {
                    val picLen = r.readInt32()
                    r.readBytes(picLen)
                }
                val slots = r.readInt32()
                val queued = r.readInt32()
                val free = r.readBool()
                _state.update { st ->
                    st.copy(
                        userProfiles = st.userProfiles.map {
                            if (it.username == username) it.copy(
                                infoLoading = false,
                                description = desc,
                                uploadSlots = slots,
                                queuedUploads = queued,
                                slotAvailable = free
                            ) else it
                        }
                    )
                }
            }
            SlskMessages.PEER_SHARED_FILE_LIST_REQUEST -> {
                val folders = _state.value.localSharedFolders
                val writer = SlskWriter()
                writer.writeUInt32(folders.size)
                for (folder in folders) {
                    writer.writeString(folder.folderPath)
                    writer.writeUInt32(folder.files.size)
                    for (f in folder.files) {
                        writer.writeUInt8(1)
                        writer.writeString(f.fileName)
                        writer.writeUInt64(f.size)
                        writer.writeString(f.extension)
                        writer.writeUInt32(0)
                    }
                }
                writer.writeUInt32(0) // unknown
                writer.writeUInt32(0) // private folders
                val compressed = SlskReader.deflateZlib(writer.toByteArray())
                val resp = SlskWriter().apply { writeBytes(compressed) }.frame(SlskMessages.PEER_SHARED_FILE_LIST_RESPONSE)
                sendPeerMessage(username, resp)
            }
            SlskMessages.PEER_USER_INFO_REQUEST -> {
                sendPeerMessage(username, SlskMessages.packUserInfoResponse("Nicotine+ Android 16 (Nicodroid)", 2, 0, true))
            }
            SlskMessages.PEER_FILE_SEARCH_REQUEST -> {
                val r = SlskReader(body)
                val ticket = r.readUInt32()
                val query = r.readString().trim()
                if (query.isNotEmpty()) {
                    val terms = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
                    val matches = _state.value.localSharedFolders
                        .flatMap { it.files }
                        .filter { f ->
                            val hay = f.fullPath.lowercase()
                            terms.all { hay.contains(it) }
                        }
                        .take(100)
                    if (matches.isNotEmpty()) {
                        sendPeerMessage(
                            username,
                            SlskMessages.packFileSearchResponse(_state.value.config.username, ticket, matches)
                        )
                    }
                }
            }
            SlskMessages.PEER_QUEUE_UPLOAD -> {
                val r = SlskReader(body)
                val filePath = r.readString()
                val match = localSharedFileUris[filePath]
                    ?: localSharedFileUris.entries.firstOrNull { it.key.equals(filePath, ignoreCase = true) }?.value
                if (match == null) {
                    sendPeerMessage(username, SlskMessages.packUploadDenied(filePath, "File not shared."))
                } else {
                    val (uri, size) = match
                    val fileName = filePath.replace('/', '\\').substringAfterLast('\\')
                    val folderName = filePath.replace('/', '\\').substringBeforeLast('\\', "")
                    val uploadId = UUID.randomUUID().toString()
                    val token = tokenGen.incrementAndGet()
                    val item = TransferItem(
                        id = uploadId,
                        direction = TransferDirection.UPLOAD,
                        username = username,
                        remotePath = filePath,
                        fileName = fileName,
                        folderName = folderName,
                        size = size,
                        status = TransferStatus.CONNECTING,
                        token = token
                    )
                    pendingUploads[token] = UploadTask(uploadId, username, token, uri, size)
                    _state.update { it.copy(uploads = it.uploads + item) }
                    sendPeerMessage(username, SlskMessages.packTransferRequest(1, token, filePath, size))
                    log(LogCategory.TRANSFER, "Upload requested by $username: $fileName")
                }
            }
            SlskMessages.PEER_TRANSFER_RESPONSE -> {
                val r = SlskReader(body)
                val token = r.readUInt32()
                val allowed = r.readBool()
                val reason = if (!allowed && r.remaining >= 4) r.readString() else ""
                val upload = pendingUploads.remove(token)
                if (upload != null) {
                    if (!allowed) {
                        _state.update { st ->
                            st.copy(uploads = st.uploads.map {
                                if (it.id == upload.uploadId) it.copy(status = TransferStatus.DENIED, statusReason = reason) else it
                            })
                        }
                    } else {
                        startUploadFileTransfer(upload)
                    }
                }
            }
            SlskMessages.PEER_TRANSFER_REQUEST -> {
                val r = SlskReader(body)
                val direction = r.readInt32()
                val token = r.readUInt32()
                val file = r.readString()
                val size = if (direction == 1 && r.remaining >= 8) r.readUInt64() else 0L
                if (direction == 1) {
                    val matching = _state.value.downloads.firstOrNull { it.username == username && it.remotePath == file }
                    if (matching != null) {
                        _state.update { st ->
                            st.copy(downloads = st.downloads.map {
                                if (it.id == matching.id) it.copy(token = token, size = if (size > 0) size else it.size, status = TransferStatus.CONNECTING) else it
                            })
                        }
                        sendPeerMessage(username, SlskMessages.packTransferResponse(token, allowed = true))
                        scope.launch {
                            delay(20_000L)
                            val cur = _state.value.downloads.firstOrNull { it.id == matching.id }
                            if (cur != null && cur.status == TransferStatus.CONNECTING && cur.token == token) {
                                _state.update { st ->
                                    st.copy(downloads = st.downloads.map {
                                        if (it.id == matching.id) it.copy(status = TransferStatus.FAILED, statusReason = "Connection timed out") else it
                                    })
                                }
                                saveDownloads()
                            }
                        }
                    } else {
                        sendPeerMessage(username, SlskMessages.packTransferResponse(token, allowed = false, reason = "Cancelled"))
                    }
                }
            }
            SlskMessages.PEER_PLACE_IN_QUEUE_RESPONSE -> {
                val r = SlskReader(body)
                val file = r.readString()
                val place = r.readInt32()
                _state.update { st ->
                    st.copy(downloads = st.downloads.map {
                        if (it.username == username && it.remotePath == file) it.copy(queuePosition = place) else it
                    })
                }
            }
            SlskMessages.PEER_UPLOAD_DENIED -> {
                val r = SlskReader(body)
                val file = r.readString()
                val reason = r.readString()
                _state.update { st ->
                    st.copy(downloads = st.downloads.map {
                        if (it.username == username && it.remotePath == file) it.copy(status = TransferStatus.DENIED, statusReason = reason) else it
                    })
                }
                saveDownloads()
            }
            SlskMessages.PEER_UPLOAD_FAILED -> {
                val r = SlskReader(body)
                val file = r.readString()
                _state.update { st ->
                    st.copy(downloads = st.downloads.map {
                        if (it.username == username && it.remotePath == file) it.copy(status = TransferStatus.FAILED) else it
                    })
                }
                saveDownloads()
            }
        }
    }

    private fun openDownloadOutputStream(
        safeUser: String,
        lastFolder: String,
        safeFile: String,
        targetTreeUri: String = "",
        createUserSubfolder: Boolean = false
    ): Pair<OutputStream, Pair<String, Uri?>> {
        val ctx = appContext
        val segments = if (createUserSubfolder) {
            listOf(safeUser, lastFolder).filter { it.isNotEmpty() }
        } else {
            listOf(lastFolder).filter { it.isNotEmpty() }
        }
        if (ctx != null && targetTreeUri.isNotBlank()) {
            val dir = FileHelper.findOrCreateSafPath(ctx, targetTreeUri, segments)
            if (dir != null) {
                dir.findFile(safeFile)?.delete()
                val doc = dir.createFile(FileHelper.guessMimeType(safeFile), safeFile)
                if (doc != null) {
                    val os = ctx.contentResolver.openOutputStream(doc.uri)
                    if (os != null) {
                        return os to (doc.uri.toString() to doc.uri)
                    }
                }
            }
        }
        val relDir = if (segments.isEmpty()) "Download/Nicotine+" else "Download/Nicotine+/${segments.joinToString("/")}"
        if (ctx != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeFile)
                put(MediaStore.Downloads.RELATIVE_PATH, relDir)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                val os = resolver.openOutputStream(uri)
                if (os != null) {
                    return os to ("$relDir/$safeFile" to uri)
                }
            }
        }
        val legacySub = if (lastFolder.isNotEmpty()) "Nicotine+/$safeUser/$lastFolder" else "Nicotine+/$safeUser"
        val dlDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), legacySub)
        dlDir.mkdirs()
        val outFile = File(dlDir, safeFile)
        return FileOutputStream(outFile) to (outFile.absolutePath to null)
    }

    private fun updateUploadStats() {
        _state.update { st ->
            val active = st.uploads.filter { it.status == TransferStatus.TRANSFERRING }
            val speed = active.sumOf { it.speedBytesPerSec }
            val users = active.map { it.username }.distinct().size
            st.copy(
                stats = st.stats.copy(
                    uploadSpeed = speed,
                    activeUploadUsers = users
                )
            )
        }
    }

    private fun startUploadFileTransfer(task: UploadTask) {
        peerScope.launch {
            val addr = peerAddresses[task.username]
            if (addr != null) {
                val sock = Socket()
                try {
                    configureSocket(sock, isFile = true)
                    sock.soTimeout = 30_000
                    sock.connect(InetSocketAddress(addr.first, addr.second), 5000)
                    sock.getOutputStream().write(SlskMessages.packPeerInit(_state.value.config.username, "F"))
                    sock.getOutputStream().flush()
                    streamUploadOverSocket(task, sock)
                    return@launch
                } catch (_: Exception) {
                    runCatching { sock.close() }
                }
            }
            // Fallback to indirect ConnectToPeer("F") when peer address is unknown or behind NAT
            val indirectTok = tokenGen.incrementAndGet()
            pendingUploadIndirect[indirectTok] = task
            pendingIndirectTokens[indirectTok] = task.username to "F"
            sendServer(SlskMessages.packConnectToPeer(indirectTok, task.username, "F"))
            scope.launch {
                delay(20_000L)
                if (pendingUploadIndirect.remove(indirectTok) != null) {
                    pendingIndirectTokens.remove(indirectTok)
                    _state.update { st ->
                        st.copy(uploads = st.uploads.map {
                            if (it.id == task.uploadId && it.status == TransferStatus.CONNECTING) {
                                it.copy(status = TransferStatus.FAILED, statusReason = "Upload connection timed out")
                            } else it
                        })
                    }
                }
            }
        }
    }

    private suspend fun streamUploadOverSocket(task: UploadTask, sock: Socket) {
        try {
            configureSocket(sock, isFile = true)
            sock.soTimeout = 30_000
            val out = sock.getOutputStream()
            val tokBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(task.transferToken.toInt()).array()
            out.write(tokBytes)
            out.flush()

            val offBuf = ByteArray(8)
            DataInputStream(sock.getInputStream()).readFully(offBuf)
            val offset = ByteBuffer.wrap(offBuf).order(ByteOrder.LITTLE_ENDIAN).long.coerceAtLeast(0L)

            _state.update { st ->
                st.copy(uploads = st.uploads.map {
                    if (it.id == task.uploadId) it.copy(status = TransferStatus.TRANSFERRING, transferred = offset) else it
                })
            }
            val resolver = appContext?.contentResolver ?: throw IllegalStateException("No context")
            resolver.openInputStream(task.uri)?.use { inp ->
                var toSkip = offset
                while (toSkip > 0) {
                    val skipped = inp.skip(toSkip)
                    if (skipped <= 0) break
                    toSkip -= skipped
                }
                val buf = ByteArray(131072)
                var sent = offset
                var lastTick = System.currentTimeMillis()
                var bytesSinceTick = 0L
                while (true) {
                    val read = inp.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    sent += read
                    bytesSinceTick += read
                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 350L) {
                        val speed = (bytesSinceTick * 1000L) / (now - lastTick).coerceAtLeast(1L)
                        _state.update { st ->
                            st.copy(uploads = st.uploads.map {
                                if (it.id == task.uploadId) it.copy(transferred = sent, speedBytesPerSec = speed) else it
                            })
                        }
                        updateUploadStats()
                        lastTick = now
                        bytesSinceTick = 0L
                    }
                }
                out.flush()
                _state.update { st ->
                    st.copy(
                        uploads = st.uploads.map {
                            if (it.id == task.uploadId) it.copy(transferred = sent, speedBytesPerSec = 0L, status = TransferStatus.FINISHED) else it
                        },
                        stats = st.stats.copy(totalUploadedBytes = st.stats.totalUploadedBytes + (sent - offset).coerceAtLeast(0L))
                    )
                }
                updateUploadStats()
                log(LogCategory.TRANSFER, "Finished uploading to ${task.username} ($sent / ${task.size} B)")
            } ?: throw IllegalStateException("Cannot open shared file")
        } catch (e: Exception) {
            log(LogCategory.TRANSFER, "Upload error to ${task.username}: ${e.message}")
            _state.update { st ->
                st.copy(uploads = st.uploads.map {
                    if (it.id == task.uploadId && it.status != TransferStatus.FINISHED) {
                        it.copy(status = TransferStatus.FAILED, speedBytesPerSec = 0L, statusReason = e.message ?: "Error")
                    } else it
                })
            }
            updateUploadStats()
        } finally {
            runCatching { sock.close() }
        }
    }

    private fun updateDownloadStats() {
        _state.update { st ->
            val active = st.downloads.filter { it.status == TransferStatus.TRANSFERRING }
            val speed = active.sumOf { it.speedBytesPerSec }
            val users = active.map { it.username }.distinct().size
            st.copy(
                stats = st.stats.copy(
                    downloadSpeed = speed,
                    activeDownloadUsers = users
                )
            )
        }
    }

    private suspend fun handleIncomingFileSocket(username: String, sock: Socket) {
        var matchedItemId: String? = null
        var mediaUri: Uri? = null
        try {
            configureSocket(sock, isFile = true)
            sock.soTimeout = 30_000
            val inp = sock.getInputStream()
            val tokBuf = ByteArray(4)
            DataInputStream(inp).readFully(tokBuf)
            val token = ByteBuffer.wrap(tokBuf).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            var item = _state.value.downloads.firstOrNull { it.username == username && it.token == token }
            var waits = 0
            while (item == null && waits < 10) {
                delay(100L)
                waits++
                item = _state.value.downloads.firstOrNull { it.username == username && it.token == token }
            }
            if (item == null) {
                sock.close()
                return
            }
            matchedItemId = item.id
            activeTransferSockets[item.id] = sock
            currentCoroutineContext()[Job]?.let { activeTransfers[item.id] = it }
            val startOffset = 0L
            val offBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(startOffset).array()
            sock.getOutputStream().write(offBuf)
            sock.getOutputStream().flush()

            val safeUser = item.username.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val lastFolder = item.folderName.replace('/', '\\').substringAfterLast('\\').trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val safeFile = item.fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")

            val (rawOut, pathAndUri) = openDownloadOutputStream(safeUser, lastFolder, safeFile, item.targetTreeUri, item.createUserSubfolder)
            val (localPath, uri) = pathAndUri
            mediaUri = uri

            _state.update { st ->
                st.copy(downloads = st.downloads.map {
                    if (it.id == item.id) it.copy(status = TransferStatus.TRANSFERRING, localPath = localPath) else it
                })
            }

            BufferedOutputStream(rawOut, 256 * 1024).use { bos ->
                val expectedSize = item.size
                val md = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(131072)
                var total = 0L
                var lastTick = System.currentTimeMillis()
                var bytesSinceTick = 0L
                while (expectedSize <= 0L || total < expectedSize) {
                    val maxRead = if (expectedSize > 0L) {
                        minOf(buf.size.toLong(), expectedSize - total).toInt()
                    } else {
                        buf.size
                    }
                    if (maxRead <= 0) break
                    val read = inp.read(buf, 0, maxRead)
                    if (read <= 0) break
                    bos.write(buf, 0, read)
                    md.update(buf, 0, read)
                    total += read
                    bytesSinceTick += read
                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 350L) {
                        val speed = (bytesSinceTick * 1000L) / (now - lastTick).coerceAtLeast(1L)
                        _state.update { st ->
                            st.copy(downloads = st.downloads.map {
                                if (it.id == item.id) it.copy(transferred = total, speedBytesPerSec = speed) else it
                            })
                        }
                        updateDownloadStats()
                        lastTick = now
                        bytesSinceTick = 0L
                    }
                }
                bos.flush()
                if (total == 0L || (expectedSize > 0L && total < expectedSize)) {
                    if (uri != null) {
                        deleteUriSafely(uri)
                    }
                    _state.update { st ->
                        st.copy(downloads = st.downloads.map {
                            if (it.id == item.id && it.status != TransferStatus.ABORTED) {
                                it.copy(
                                    transferred = total,
                                    speedBytesPerSec = 0L,
                                    status = TransferStatus.FAILED,
                                    statusReason = if (total == 0L) "Empty transfer (0 B)" else "Incomplete ($total / $expectedSize B)"
                                )
                            } else it
                        })
                    }
                    updateDownloadStats()
                    saveDownloads()
                    log(LogCategory.TRANSFER, "Incomplete transfer ${item.fileName}: $total / $expectedSize B")
                } else {
                    val sha256 = md.digest().joinToString("") { "%02x".format(it) }
                    val dupRef = knownFileHashes[sha256]
                    if (dupRef != null && isExistingFileValid(dupRef) && uri != null) {
                        deleteUriSafely(uri)
                        _state.update { st ->
                            st.copy(downloads = st.downloads.map {
                                if (it.id == item.id) it.copy(
                                    transferred = total,
                                    speedBytesPerSec = 0L,
                                    status = TransferStatus.FINISHED,
                                    statusReason = "Duplicate (SHA-256 match)",
                                    localPath = dupRef
                                ) else it
                            })
                        }
                        updateDownloadStats()
                        saveDownloads()
                        log(LogCategory.TRANSFER, "Skipped duplicate ${item.fileName} (SHA-256 match)")
                    } else {
                        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.authority == MediaStore.AUTHORITY) {
                            val doneVals = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                            appContext?.contentResolver?.update(uri, doneVals, null, null)
                        }
                        val storedPath = uri?.toString() ?: localPath
                        saveHash(sha256, storedPath)
                        _state.update { st ->
                            st.copy(
                                downloads = st.downloads.map {
                                    if (it.id == item.id) it.copy(transferred = total, speedBytesPerSec = 0L, status = TransferStatus.FINISHED, localPath = storedPath) else it
                                },
                                stats = st.stats.copy(totalDownloadedBytes = st.stats.totalDownloadedBytes + total)
                            )
                        }
                        updateDownloadStats()
                        saveDownloads()
                        log(LogCategory.TRANSFER, "Finished downloading ${item.fileName} (${total} B)")
                    }
                }
            }
        } catch (e: Exception) {
            log(LogCategory.TRANSFER, "File transfer error from $username: ${e.message}")
            if (mediaUri != null) {
                deleteUriSafely(mediaUri!!)
            }
            matchedItemId?.let { id ->
                _state.update { st ->
                    st.copy(downloads = st.downloads.map {
                        if (it.id == id && it.status != TransferStatus.FINISHED && it.status != TransferStatus.ABORTED) {
                            it.copy(status = TransferStatus.FAILED, speedBytesPerSec = 0L, statusReason = e.message ?: "Error")
                        } else it
                    })
                }
                updateDownloadStats()
                saveDownloads()
            }
        } finally {
            matchedItemId?.let {
                activeTransferSockets.remove(it)
                activeTransfers.remove(it)
            }
            runCatching { sock.close() }
        }
    }

    // Public UI actions
    fun toggleStatus() {
        val next = if (_state.value.userStatus == UserStatus.ONLINE) UserStatus.AWAY else UserStatus.ONLINE
        _state.update { it.copy(userStatus = next) }
        sendServer(SlskMessages.packSetStatus(next))
    }

    fun startSearch(query: String, scope: SearchScope, targetUser: String = "", roomName: String = "") {
        val q = query.trim()
        if (q.isEmpty()) return
        val token = tokenGen.incrementAndGet()
        val tab = SearchTab(token = token, query = q, scope = scope, targetUser = targetUser)
        _state.update { st ->
            st.copy(searchTabs = st.searchTabs + tab, activeSearchToken = token)
        }
        when (scope) {
            SearchScope.GLOBAL -> sendServer(SlskMessages.packFileSearch(token, q))
            SearchScope.USER -> if (targetUser.isNotBlank()) sendServer(SlskMessages.packUserSearch(targetUser, token, q))
            SearchScope.ROOMS -> {
                val r = roomName.ifBlank { _state.value.activeRoomName ?: "" }
                if (r.isNotBlank()) sendServer(SlskMessages.packRoomSearch(r, token, q))
            }
            SearchScope.BUDDIES -> sendServer(SlskMessages.packFileSearch(token, q))
        }
        log(LogCategory.SEARCH, "Started ${scope.label} search for \"$q\" (token=$token)")
    }

    fun selectSearchTab(token: Long) {
        _state.update { it.copy(activeSearchToken = token) }
    }

    fun closeSearchTab(token: Long) {
        _state.update { st ->
            val rem = st.searchTabs.filterNot { it.token == token }
            val nextActive = if (st.activeSearchToken == token) rem.lastOrNull()?.token else st.activeSearchToken
            st.copy(searchTabs = rem, activeSearchToken = nextActive)
        }
    }

    fun updateSearchFilter(token: Long, filter: SearchFilter) {
        _state.update { st ->
            st.copy(searchTabs = st.searchTabs.map { if (it.token == token) it.copy(filter = filter) else it })
        }
    }

    private fun deleteUriSafely(uri: Uri) {
        val ctx = appContext ?: return
        runCatching {
            if (uri.authority == MediaStore.AUTHORITY) {
                ctx.contentResolver.delete(uri, null, null)
            } else {
                DocumentFile.fromSingleUri(ctx, uri)?.delete()
            }
        }
    }

    private fun deleteLocalFileRef(ref: String) {
        if (ref.isBlank()) return
        val ctx = appContext
        runCatching {
            if (ref.startsWith("content://")) {
                deleteUriSafely(Uri.parse(ref))
            } else {
                val f = File(ref)
                if (f.exists()) f.delete()
                else if (ctx != null && !ref.startsWith("/")) {
                    val f2 = File(Environment.getExternalStorageDirectory(), ref)
                    if (f2.exists()) f2.delete()
                }
            }
        }
    }

    private fun removeHashesForRefs(refs: Set<String>) {
        if (refs.isEmpty()) return
        val toRemove = knownFileHashes.entries.filter { it.value in refs }.map { it.key }
        if (toRemove.isEmpty()) return
        val ed = appContext?.getSharedPreferences("nicodroid_hashes", Context.MODE_PRIVATE)?.edit()
        toRemove.forEach { k ->
            knownFileHashes.remove(k)
            ed?.remove(k)
        }
        ed?.apply()
    }

    fun downloadFile(
        username: String,
        fullPath: String,
        fileName: String,
        folderName: String,
        size: Long,
        targetTreeUri: String = _state.value.config.downloadTreeUri,
        targetDirLabel: String = _state.value.config.downloadDirLabel,
        createUserSubfolder: Boolean = _state.value.config.createUserSubfolder
    ) {
        val safeUser = username.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val lastFolder = folderName.replace('/', '\\').substringAfterLast('\\').trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val safeFile = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val normKey = "$safeUser|$lastFolder|$safeFile"

        val existing = _state.value.downloads.any { d ->
            if (d.status == TransferStatus.ABORTED) return@any false
            if (d.username == username && d.remotePath == fullPath) return@any true
            val du = d.username.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val df = d.folderName.replace('/', '\\').substringAfterLast('\\').trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val dn = d.fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            "$du|$df|$dn" == normKey
        }
        if (existing) return

        val itemId = UUID.randomUUID().toString()
        val item = TransferItem(
            id = itemId,
            direction = TransferDirection.DOWNLOAD,
            username = username,
            remotePath = fullPath,
            fileName = fileName,
            folderName = folderName,
            size = size,
            status = TransferStatus.QUEUED,
            targetTreeUri = targetTreeUri,
            targetDirLabel = targetDirLabel,
            createUserSubfolder = createUserSubfolder
        )
        _state.update { it.copy(downloads = it.downloads + item) }

        scope.launch {
            val existingDisk = findExistingDownload(safeUser, lastFolder, safeFile, size, targetTreeUri, createUserSubfolder)
            if (existingDisk != null) {
                val (existingPath, existingUri) = existingDisk
                computeSha256(existingUri)?.let { saveHash(it, existingUri.toString()) }
                _state.update { st ->
                    st.copy(downloads = st.downloads.map {
                        if (it.id == itemId) it.copy(
                            transferred = size,
                            status = TransferStatus.FINISHED,
                            statusReason = "Already exists (SHA-256 cached)",
                            localPath = existingPath
                        ) else it
                    })
                }
                saveDownloads()
                log(LogCategory.TRANSFER, "Skipped $fileName (already exists on disk)")
            } else {
                saveDownloads()
                sendPeerMessage(username, SlskMessages.packQueueUpload(fullPath))
                log(LogCategory.TRANSFER, "Queued $fileName from $username")
            }
        }
    }

    fun abortTransfer(id: String) {
        runCatching { activeTransferSockets.remove(id)?.close() }
        activeTransfers.remove(id)?.cancel()
        _state.update { st ->
            st.copy(downloads = st.downloads.map { if (it.id == id) it.copy(status = TransferStatus.ABORTED, speedBytesPerSec = 0) else it })
        }
        updateDownloadStats()
        saveDownloads()
    }

    fun clearFinishedDownloads() {
        _state.update { st ->
            st.copy(downloads = st.downloads.filterNot { it.status == TransferStatus.FINISHED || it.status == TransferStatus.ABORTED })
        }
        saveDownloads()
    }

    fun retryTransfer(id: String) {
        val item = _state.value.downloads.firstOrNull { it.id == id } ?: return
        _state.update { st ->
            st.copy(downloads = st.downloads.map {
                if (it.id == id) it.copy(status = TransferStatus.QUEUED, transferred = 0L, speedBytesPerSec = 0L, statusReason = "") else it
            })
        }
        saveDownloads()
        sendPeerMessage(item.username, SlskMessages.packQueueUpload(item.remotePath))
        log(LogCategory.TRANSFER, "Retrying ${item.fileName} from ${item.username}")
    }

    fun retryAllFailedDownloads() {
        val toRetry = _state.value.downloads.filter {
            it.status == TransferStatus.FAILED || it.status == TransferStatus.ABORTED || it.status == TransferStatus.DENIED
        }
        toRetry.forEach { retryTransfer(it.id) }
    }

    fun abortTransfers(ids: List<String>) {
        ids.forEach { abortTransfer(it) }
    }

    fun retryTransfers(ids: List<String>) {
        ids.forEach { retryTransfer(it) }
    }

    fun removeTransferFromList(id: String) {
        removeTransfersFromList(listOf(id))
    }

    fun removeTransfersFromList(ids: List<String>) {
        val idSet = ids.toSet()
        ids.forEach { id ->
            runCatching { activeTransferSockets.remove(id)?.close() }
            activeTransfers.remove(id)?.cancel()
        }
        _state.update { st ->
            st.copy(
                downloads = st.downloads.filterNot { it.id in idSet },
                uploads = st.uploads.filterNot { it.id in idSet }
            )
        }
        updateDownloadStats()
        updateUploadStats()
        saveDownloads()
    }

    fun deleteTransferWithFile(id: String) {
        deleteTransfersWithFiles(listOf(id))
    }

    fun deleteTransfersWithFiles(ids: List<String>) {
        val idSet = ids.toSet()
        val targets = _state.value.downloads.filter { it.id in idSet }
        ids.forEach { id ->
            runCatching { activeTransferSockets.remove(id)?.close() }
            activeTransfers.remove(id)?.cancel()
        }
        _state.update { st ->
            st.copy(downloads = st.downloads.filterNot { it.id in idSet })
        }
        updateDownloadStats()
        saveDownloads()
        scope.launch {
            val refs = targets.map { it.localPath }.filter { it.isNotBlank() }.toSet()
            targets.forEach { d ->
                deleteLocalFileRef(d.localPath)
            }
            removeHashesForRefs(refs)
            log(LogCategory.TRANSFER, "Deleted ${targets.size} file(s) from device")
        }
    }

    fun joinRoom(room: String) {
        val r = room.trim()
        if (r.isEmpty()) return
        sendServer(SlskMessages.packJoinRoom(r))
    }

    fun leaveRoom(room: String) {
        sendServer(SlskMessages.packLeaveRoom(room))
    }

    fun selectRoom(room: String) {
        _state.update { it.copy(activeRoomName = room) }
    }

    fun sendRoomMessage(room: String, message: String) {
        val m = message.trim()
        if (m.isEmpty()) return
        sendServer(SlskMessages.packSayChatroom(room, m))
    }

    fun openPrivateChat(username: String) {
        val u = username.trim()
        if (u.isEmpty()) return
        _state.update { st ->
            val exists = st.privateChats.any { it.username == u }
            val chats = if (exists) {
                st.privateChats.map { if (it.username == u) it.copy(unreadCount = 0) else it }
            } else {
                st.privateChats + PrivateChat(username = u)
            }
            st.copy(privateChats = chats, activePrivateUser = u)
        }
        sendServer(SlskMessages.packGetUserStatus(u))
    }

    fun closePrivateChat(username: String) {
        _state.update { st ->
            val rem = st.privateChats.filterNot { it.username == username }
            val next = if (st.activePrivateUser == username) rem.lastOrNull()?.username else st.activePrivateUser
            st.copy(privateChats = rem, activePrivateUser = next)
        }
    }

    fun sendPrivateMessage(username: String, message: String) {
        val m = message.trim()
        if (m.isEmpty()) return
        sendServer(SlskMessages.packMessageUser(username, m))
        val msg = ChatMessage(UUID.randomUUID().toString(), System.currentTimeMillis(), _state.value.config.username, m, isOwn = true)
        _state.update { st ->
            st.copy(privateChats = st.privateChats.map {
                if (it.username == username) it.copy(messages = (it.messages + msg).takeLast(300)) else it
            })
        }
    }

    fun openUserProfile(username: String, forceRefresh: Boolean = false) {
        val u = username.trim()
        if (u.isEmpty()) return
        val existing = _state.value.userProfiles.firstOrNull { it.username == u }
        _state.update { st ->
            val list = if (existing != null) {
                if (forceRefresh) {
                    st.userProfiles.map {
                        if (it.username == u) it.copy(infoLoading = true, filesLoading = true, error = null) else it
                    }
                } else {
                    st.userProfiles
                }
            } else {
                st.userProfiles + UserProfileTab(username = u)
            }
            st.copy(userProfiles = list, activeProfileUser = u)
        }
        if (existing == null || forceRefresh) {
            sendServer(SlskMessages.packGetUserStatus(u))
            sendPeerMessage(u, SlskMessages.packUserInfoRequest())
            sendPeerMessage(u, SlskMessages.packSharedFileListRequest())
            scope.launch {
                delay(25_000L)
                val cur = _state.value.userProfiles.firstOrNull { it.username == u }
                if (cur != null && cur.filesLoading) {
                    markProfileUnavailable(u, "Timed out waiting for $u's shared files")
                }
            }
        }
    }

    fun closeUserProfile(username: String) {
        _state.update { st ->
            val rem = st.userProfiles.filterNot { it.username == username }
            val next = if (st.activeProfileUser == username) rem.lastOrNull()?.username else st.activeProfileUser
            st.copy(userProfiles = rem, activeProfileUser = next)
        }
    }

    fun downloadFolderFromSearch(
        username: String,
        folderPath: String,
        knownFiles: List<SearchResult>,
        targetTreeUri: String = _state.value.config.downloadTreeUri,
        targetDirLabel: String = _state.value.config.downloadDirLabel,
        createUserSubfolder: Boolean = _state.value.config.createUserSubfolder
    ): Int {
        knownFiles.forEach { res ->
            downloadFile(res.username, res.fullPath, res.fileName, res.folderPath, res.size, targetTreeUri, targetDirLabel, createUserSubfolder)
        }
        val token = tokenGen.incrementAndGet()
        pendingFolderDownloads[token] = username to folderPath
        sendPeerMessage(username, SlskMessages.packFolderContentsRequest(token, folderPath))
        log(LogCategory.TRANSFER, "Requesting full folder contents for $folderPath from $username")
        return knownFiles.size
    }

    fun downloadFolderTree(
        username: String,
        node: FolderTreeNode,
        targetTreeUri: String = _state.value.config.downloadTreeUri,
        targetDirLabel: String = _state.value.config.downloadDirLabel,
        createUserSubfolder: Boolean = _state.value.config.createUserSubfolder
    ): Int {
        val all = collectAllFiles(node)
        all.forEach { (folderPath, file) ->
            downloadFile(username, file.fullPath, file.fileName, folderPath, file.size, targetTreeUri, targetDirLabel, createUserSubfolder)
        }
        log(LogCategory.TRANSFER, "Queued ${all.size} files from folder ${node.name} ($username)")
        return all.size
    }

    fun addBuddy(username: String) {
        val u = username.trim()
        if (u.isEmpty()) return
        _state.update { st ->
            if (st.buddies.any { it.username == u }) st else st.copy(buddies = st.buddies + BuddyItem(u))
        }
        appContext?.getSharedPreferences("nicodroid_prefs", Context.MODE_PRIVATE)?.edit()
            ?.putStringSet("buddies", _state.value.buddies.map { it.username }.toSet())?.apply()
        sendServer(SlskMessages.packWatchUser(u))
    }

    fun removeBuddy(username: String) {
        _state.update { st -> st.copy(buddies = st.buddies.filterNot { it.username == username }) }
        appContext?.getSharedPreferences("nicodroid_prefs", Context.MODE_PRIVATE)?.edit()
            ?.putStringSet("buddies", _state.value.buddies.map { it.username }.toSet())?.apply()
        sendServer(SlskMessages.packUnwatchUser(username))
    }

    fun addLike(item: String) {
        val t = item.trim()
        if (t.isEmpty()) return
        _state.update { if (t in it.likes) it else it.copy(likes = it.likes + t) }
        sendServer(SlskMessages.packAddThingILike(t))
    }

    fun removeLike(item: String) {
        _state.update { it.copy(likes = it.likes - item) }
        sendServer(SlskMessages.packRemoveThingILike(item))
    }

    fun addDislike(item: String) {
        val t = item.trim()
        if (t.isEmpty()) return
        _state.update { if (t in it.dislikes) it else it.copy(dislikes = it.dislikes + t) }
        sendServer(SlskMessages.packAddThingIHate(t))
    }

    fun removeDislike(item: String) {
        _state.update { it.copy(dislikes = it.dislikes - item) }
        sendServer(SlskMessages.packRemoveThingIHate(item))
    }

    fun refreshRecommendations() {
        sendServer(SlskMessages.packRecommendations())
        sendServer(SlskMessages.packSimilarUsers())
    }

    fun addWishlistItem(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        _state.update { if (q in it.wishlist) it else it.copy(wishlist = it.wishlist + q) }
        appContext?.getSharedPreferences("nicodroid_prefs", Context.MODE_PRIVATE)?.edit()
            ?.putStringSet("wishlist", _state.value.wishlist.toSet())?.apply()
    }

    fun removeWishlistItem(query: String) {
        _state.update { it.copy(wishlist = it.wishlist - query) }
        appContext?.getSharedPreferences("nicodroid_prefs", Context.MODE_PRIVATE)?.edit()
            ?.putStringSet("wishlist", _state.value.wishlist.toSet())?.apply()
    }
}
