package org.nicotine_plus.nicodroid.protocol

import java.security.MessageDigest

object SlskMessages {
    // Server message codes
    const val SERVER_LOGIN = 1
    const val SERVER_SET_WAIT_PORT = 2
    const val SERVER_GET_PEER_ADDRESS = 3
    const val SERVER_WATCH_USER = 5
    const val SERVER_UNWATCH_USER = 6
    const val SERVER_GET_USER_STATUS = 7
    const val SERVER_SAY_CHATROOM = 13
    const val SERVER_JOIN_ROOM = 14
    const val SERVER_LEAVE_ROOM = 15
    const val SERVER_USER_JOINED_ROOM = 16
    const val SERVER_USER_LEFT_ROOM = 17
    const val SERVER_CONNECT_TO_PEER = 18
    const val SERVER_MESSAGE_USER = 22
    const val SERVER_MESSAGE_ACKED = 23
    const val SERVER_FILE_SEARCH = 26
    const val SERVER_SET_STATUS = 28
    const val SERVER_PING = 32
    const val SERVER_SHARED_FOLDERS_FILES = 35
    const val SERVER_GET_USER_STATS = 36
    const val SERVER_RELOGGED = 41
    const val SERVER_USER_SEARCH = 42
    const val SERVER_ADD_THING_I_LIKE = 51
    const val SERVER_REMOVE_THING_I_LIKE = 52
    const val SERVER_RECOMMENDATIONS = 54
    const val SERVER_USER_INTERESTS = 57
    const val SERVER_ROOM_LIST = 64
    const val SERVER_HAVE_NO_PARENT = 71
    const val SERVER_ACCEPT_CHILDREN = 100
    const val SERVER_WISHLIST_SEARCH = 103
    const val SERVER_SIMILAR_USERS = 110
    const val SERVER_ROOM_TICKERS = 113
    const val SERVER_ROOM_TICKER_ADDED = 114
    const val SERVER_ROOM_TICKER_REMOVED = 115
    const val SERVER_ADD_THING_I_HATE = 117
    const val SERVER_REMOVE_THING_I_HATE = 118
    const val SERVER_ROOM_SEARCH = 120
    const val SERVER_SEND_UPLOAD_SPEED = 121
    const val SERVER_CANT_CONNECT_TO_PEER = 1001

    // PeerInit codes (1-byte code)
    const val PEER_INIT_PIERCE_FIREWALL = 0
    const val PEER_INIT_HANDSHAKE = 1

    // Peer message codes (4-byte code)
    const val PEER_SHARED_FILE_LIST_REQUEST = 4
    const val PEER_SHARED_FILE_LIST_RESPONSE = 5
    const val PEER_FILE_SEARCH_REQUEST = 8
    const val PEER_FILE_SEARCH_RESPONSE = 9
    const val PEER_USER_INFO_REQUEST = 15
    const val PEER_USER_INFO_RESPONSE = 16
    const val PEER_FOLDER_CONTENTS_REQUEST = 36
    const val PEER_FOLDER_CONTENTS_RESPONSE = 37
    const val PEER_TRANSFER_REQUEST = 40
    const val PEER_TRANSFER_RESPONSE = 41
    const val PEER_QUEUE_UPLOAD = 43
    const val PEER_PLACE_IN_QUEUE_RESPONSE = 44
    const val PEER_UPLOAD_FAILED = 46
    const val PEER_UPLOAD_DENIED = 50
    const val PEER_PLACE_IN_QUEUE_REQUEST = 51

    fun packLogin(username: String, password: String, majorVersion: Int = 160, minorVersion: Int = 1): ByteArray {
        val md5 = MessageDigest.getInstance("MD5")
            .digest((username + password).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SlskWriter().apply {
            writeString(username)
            writeString(password)
            writeUInt32(majorVersion)
            writeString(md5)
            writeUInt32(minorVersion)
        }.frame(SERVER_LOGIN)
    }

    fun packSetWaitPort(port: Int): ByteArray =
        SlskWriter().apply { writeUInt32(port) }.frame(SERVER_SET_WAIT_PORT)

    fun packGetPeerAddress(username: String): ByteArray =
        SlskWriter().apply { writeString(username) }.frame(SERVER_GET_PEER_ADDRESS)

    fun packWatchUser(username: String): ByteArray =
        SlskWriter().apply { writeString(username) }.frame(SERVER_WATCH_USER)

    fun packUnwatchUser(username: String): ByteArray =
        SlskWriter().apply { writeString(username) }.frame(SERVER_UNWATCH_USER)

    fun packGetUserStatus(username: String): ByteArray =
        SlskWriter().apply { writeString(username) }.frame(SERVER_GET_USER_STATUS)

    fun packSayChatroom(room: String, message: String): ByteArray =
        SlskWriter().apply {
            writeString(room)
            writeString(message)
        }.frame(SERVER_SAY_CHATROOM)

    fun packJoinRoom(room: String, isPrivate: Boolean = false): ByteArray =
        SlskWriter().apply {
            writeString(room)
            writeBool(isPrivate)
        }.frame(SERVER_JOIN_ROOM)

    fun packLeaveRoom(room: String): ByteArray =
        SlskWriter().apply { writeString(room) }.frame(SERVER_LEAVE_ROOM)

    fun packConnectToPeer(token: Long, username: String, connType: String): ByteArray =
        SlskWriter().apply {
            writeUInt32(token)
            writeString(username)
            writeString(connType)
        }.frame(SERVER_CONNECT_TO_PEER)

    fun packMessageUser(username: String, message: String): ByteArray =
        SlskWriter().apply {
            writeString(username)
            writeString(message)
        }.frame(SERVER_MESSAGE_USER)

    fun packMessageAcked(messageId: Long): ByteArray =
        SlskWriter().apply { writeUInt32(messageId) }.frame(SERVER_MESSAGE_ACKED)

    fun packFileSearch(token: Long, query: String): ByteArray =
        SlskWriter().apply {
            writeUInt32(token)
            writeString(query)
        }.frame(SERVER_FILE_SEARCH)

    fun packUserSearch(username: String, token: Long, query: String): ByteArray =
        SlskWriter().apply {
            writeString(username)
            writeUInt32(token)
            writeString(query)
        }.frame(SERVER_USER_SEARCH)

    fun packRoomSearch(room: String, token: Long, query: String): ByteArray =
        SlskWriter().apply {
            writeString(room)
            writeUInt32(token)
            writeString(query)
        }.frame(SERVER_ROOM_SEARCH)

    fun packWishlistSearch(token: Long, query: String): ByteArray =
        SlskWriter().apply {
            writeUInt32(token)
            writeString(query)
        }.frame(SERVER_WISHLIST_SEARCH)

    fun packSetStatus(status: UserStatus): ByteArray =
        SlskWriter().apply { writeUInt32(status.code) }.frame(SERVER_SET_STATUS)

    fun packServerPing(): ByteArray = SlskWriter().frame(SERVER_PING)

    fun packSharedFoldersFiles(folders: Int, files: Int): ByteArray =
        SlskWriter().apply {
            writeUInt32(folders)
            writeUInt32(files)
        }.frame(SERVER_SHARED_FOLDERS_FILES)

    fun packGetUserStats(username: String): ByteArray =
        SlskWriter().apply { writeString(username) }.frame(SERVER_GET_USER_STATS)

    fun packAddThingILike(item: String): ByteArray =
        SlskWriter().apply { writeString(item) }.frame(SERVER_ADD_THING_I_LIKE)

    fun packRemoveThingILike(item: String): ByteArray =
        SlskWriter().apply { writeString(item) }.frame(SERVER_REMOVE_THING_I_LIKE)

    fun packAddThingIHate(item: String): ByteArray =
        SlskWriter().apply { writeString(item) }.frame(SERVER_ADD_THING_I_HATE)

    fun packRemoveThingIHate(item: String): ByteArray =
        SlskWriter().apply { writeString(item) }.frame(SERVER_REMOVE_THING_I_HATE)

    fun packRecommendations(): ByteArray = SlskWriter().frame(SERVER_RECOMMENDATIONS)
    fun packSimilarUsers(): ByteArray = SlskWriter().frame(SERVER_SIMILAR_USERS)
    fun packUserInterests(username: String): ByteArray =
        SlskWriter().apply { writeString(username) }.frame(SERVER_USER_INTERESTS)

    fun packRoomList(): ByteArray = SlskWriter().frame(SERVER_ROOM_LIST)

    fun packHaveNoParent(haveNoParent: Boolean): ByteArray =
        SlskWriter().apply { writeBool(haveNoParent) }.frame(SERVER_HAVE_NO_PARENT)

    fun packAcceptChildren(accept: Boolean): ByteArray =
        SlskWriter().apply { writeBool(accept) }.frame(SERVER_ACCEPT_CHILDREN)

    fun packCantConnectToPeer(token: Long, username: String): ByteArray =
        SlskWriter().apply {
            writeUInt32(token)
            writeString(username)
        }.frame(SERVER_CANT_CONNECT_TO_PEER)

    // PeerInit
    fun packPierceFireWall(token: Long): ByteArray =
        SlskWriter().apply { writeUInt32(token) }.framePeerInit(PEER_INIT_PIERCE_FIREWALL)

    fun packPeerInit(username: String, connType: String): ByteArray =
        SlskWriter().apply {
            writeString(username)
            writeString(connType)
            writeUInt32(0)
        }.framePeerInit(PEER_INIT_HANDSHAKE)

    // Peer messages
    fun packSharedFileListRequest(): ByteArray = SlskWriter().frame(PEER_SHARED_FILE_LIST_REQUEST)
    fun packUserInfoRequest(): ByteArray = SlskWriter().frame(PEER_USER_INFO_REQUEST)

    fun packUserInfoResponse(
        description: String,
        uploadSlots: Int,
        queuedUploads: Int,
        slotAvailable: Boolean
    ): ByteArray = SlskWriter().apply {
        writeString(description)
        writeBool(false) // no picture
        writeUInt32(uploadSlots)
        writeUInt32(queuedUploads)
        writeBool(slotAvailable)
        writeUInt32(0)
    }.frame(PEER_USER_INFO_RESPONSE)

    fun packQueueUpload(filePath: String): ByteArray =
        SlskWriter().apply { writeString(filePath) }.frame(PEER_QUEUE_UPLOAD)

    fun packTransferRequest(direction: Int, token: Long, filePath: String, fileSize: Long? = null): ByteArray =
        SlskWriter().apply {
            writeUInt32(direction)
            writeUInt32(token)
            writeString(filePath)
            if (direction == 1 && fileSize != null) {
                writeUInt64(fileSize)
            }
        }.frame(PEER_TRANSFER_REQUEST)

    fun packUploadDenied(filePath: String, reason: String): ByteArray =
        SlskWriter().apply {
            writeString(filePath)
            writeString(reason)
        }.frame(PEER_UPLOAD_DENIED)

    fun packFileSearchResponse(
        username: String,
        token: Long,
        files: List<SharedFileItem>,
        freeSlot: Boolean = true,
        avgSpeed: Long = 500_000L,
        queueLength: Long = 0L
    ): ByteArray {
        val raw = SlskWriter().apply {
            writeString(username)
            writeUInt32(token)
            writeUInt32(files.size)
            for (f in files) {
                writeUInt8(1)
                writeString(f.fullPath)
                writeUInt64(f.size)
                writeString(f.extension)
                writeUInt32(0)
            }
            writeBool(freeSlot)
            writeUInt32(avgSpeed)
            writeUInt32(queueLength)
            writeUInt32(0) // locked files
        }.toByteArray()
        val compressed = SlskReader.deflateZlib(raw)
        return SlskWriter().apply { writeBytes(compressed) }.frame(PEER_FILE_SEARCH_RESPONSE)
    }

    fun packTransferResponse(token: Long, allowed: Boolean, reason: String = "", fileSize: Long? = null): ByteArray =
        SlskWriter().apply {
            writeUInt32(token)
            writeBool(allowed)
            if (!allowed) {
                writeString(reason)
            } else if (fileSize != null) {
                writeUInt64(fileSize)
            }
        }.frame(PEER_TRANSFER_RESPONSE)

    fun packPlaceInQueueRequest(filePath: String): ByteArray =
        SlskWriter().apply { writeString(filePath) }.frame(PEER_PLACE_IN_QUEUE_REQUEST)

    fun packFolderContentsRequest(token: Long, folderPath: String): ByteArray =
        SlskWriter().apply {
            writeUInt32(token)
            writeString(folderPath)
        }.frame(PEER_FOLDER_CONTENTS_REQUEST)

    fun parseFolderContentsResponse(payload: ByteArray): Triple<Long, String, List<SharedFolderItem>> {
        val raw = try {
            SlskReader.inflateZlib(payload)
        } catch (_: Exception) {
            payload
        }
        val r = SlskReader(raw)
        val token = r.readUInt32()
        val requestedDir = r.readString()
        val folderCount = if (r.remaining >= 4) r.readUInt32().toInt().coerceIn(0, 50000) else 0
        val folders = ArrayList<SharedFolderItem>(folderCount.coerceAtMost(200))
        for (i in 0 until folderCount) {
            if (r.remaining < 4) break
            val folderPath = r.readString()
            val fileCount = r.readUInt32().toInt().coerceIn(0, 50000)
            val files = ArrayList<SharedFileItem>(fileCount.coerceAtMost(200))
            for (j in 0 until fileCount) {
                if (r.remaining < 8) break
                r.readUInt8() // code
                val name = r.readString()
                val size = r.readUInt64()
                val ext = r.readString()
                val attrCount = r.readUInt32().toInt().coerceIn(0, 20)
                var bitrate: Int? = null
                var duration: Int? = null
                for (k in 0 until attrCount) {
                    val t = r.readUInt32().toInt()
                    val v = r.readUInt32().toInt()
                    when (t) {
                        0 -> bitrate = v
                        1 -> duration = v
                    }
                }
                val full = if (folderPath.isEmpty()) name else "$folderPath\\$name"
                files.add(
                    SharedFileItem(
                        fileName = name,
                        fullPath = full,
                        size = size,
                        extension = ext.ifBlank { name.substringAfterLast('.', "").lowercase() },
                        bitrate = bitrate,
                        durationSec = duration
                    )
                )
            }
            folders.add(SharedFolderItem(folderPath = folderPath, files = files))
        }
        return Triple(token, requestedDir, folders)
    }

    fun parseFileSearchResponse(payload: ByteArray): List<SearchResult> {
        val raw = try {
            SlskReader.inflateZlib(payload)
        } catch (_: Exception) {
            payload
        }
        val r = SlskReader(raw)
        val username = r.readString()
        val token = r.readUInt32()
        val count = r.readUInt32().toInt().coerceIn(0, 5000)
        val out = ArrayList<SearchResult>(count.coerceAtMost(200))

        fun readFileEntry(isLocked: Boolean) {
            r.readUInt8() // code
            val fullPath = r.readString()
            val size = r.readUInt64()
            val ext = r.readString()
            val attrCount = r.readUInt32().toInt().coerceIn(0, 20)
            var bitrate: Int? = null
            var duration: Int? = null
            var isVbr = false
            for (j in 0 until attrCount) {
                val attrType = r.readUInt32().toInt()
                val attrVal = r.readUInt32().toInt()
                when (attrType) {
                    0 -> bitrate = attrVal
                    1 -> duration = attrVal
                    2 -> isVbr = attrVal != 0
                }
            }
            val norm = fullPath.replace('/', '\\')
            val idx = norm.lastIndexOf('\\')
            val fileName = if (idx >= 0) norm.substring(idx + 1) else norm
            val folderPath = if (idx >= 0) norm.substring(0, idx) else ""
            val resolvedExt = ext.ifBlank {
                fileName.substringAfterLast('.', "").lowercase()
            }
            out.add(
                SearchResult(
                    username = username,
                    token = token,
                    fullPath = fullPath,
                    fileName = fileName,
                    folderPath = folderPath,
                    size = size,
                    extension = resolvedExt,
                    bitrate = bitrate,
                    durationSec = duration,
                    isVbr = isVbr,
                    isLocked = isLocked
                )
            )
        }

        for (i in 0 until count) {
            if (r.remaining < 8) break
            readFileEntry(isLocked = false)
        }

        val freeSlot = if (r.remaining >= 1) r.readBool() else false
        val avgSpeed = if (r.remaining >= 4) r.readUInt32() else 0L
        val queueLength = if (r.remaining >= 4) r.readUInt32() else 0L

        if (r.remaining >= 4) {
            val lockedCount = r.readUInt32().toInt().coerceIn(0, 5000)
            for (i in 0 until lockedCount) {
                if (r.remaining < 8) break
                readFileEntry(isLocked = true)
            }
        }

        return out.map {
            it.copy(freeSlot = freeSlot, avgSpeed = avgSpeed, queueLength = queueLength)
        }
    }

    fun parseSharedFileListResponse(payload: ByteArray): Pair<List<SharedFolderItem>, List<SharedFolderItem>> {
        val raw = try {
            SlskReader.inflateZlib(payload)
        } catch (_: Exception) {
            payload
        }
        val r = SlskReader(raw)

        fun readFolders(): List<SharedFolderItem> {
            if (r.remaining < 4) return emptyList()
            val folderCount = r.readUInt32().toInt().coerceIn(0, 50000)
            val folders = ArrayList<SharedFolderItem>(folderCount.coerceAtMost(200))
            for (i in 0 until folderCount) {
                if (r.remaining < 4) break
                val folderPath = r.readString()
                val fileCount = r.readUInt32().toInt().coerceIn(0, 50000)
                val files = ArrayList<SharedFileItem>(fileCount.coerceAtMost(200))
                for (j in 0 until fileCount) {
                    if (r.remaining < 8) break
                    r.readUInt8() // code
                    val name = r.readString()
                    val size = r.readUInt64()
                    val ext = r.readString()
                    val attrCount = r.readUInt32().toInt().coerceIn(0, 20)
                    var bitrate: Int? = null
                    var duration: Int? = null
                    for (k in 0 until attrCount) {
                        val t = r.readUInt32().toInt()
                        val v = r.readUInt32().toInt()
                        when (t) {
                            0 -> bitrate = v
                            1 -> duration = v
                        }
                    }
                    val full = if (folderPath.isEmpty()) name else "$folderPath\\$name"
                    files.add(
                        SharedFileItem(
                            fileName = name,
                            fullPath = full,
                            size = size,
                            extension = ext.ifBlank { name.substringAfterLast('.', "").lowercase() },
                            bitrate = bitrate,
                            durationSec = duration
                        )
                    )
                }
                folders.add(SharedFolderItem(folderPath = folderPath, files = files))
            }
            return folders
        }

        val publicFolders = readFolders()
        if (r.remaining >= 4) r.readUInt32() // unknown
        val privateFolders = readFolders()
        return publicFolders to privateFolders
    }
}
