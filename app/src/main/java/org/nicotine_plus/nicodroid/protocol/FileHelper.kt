package org.nicotine_plus.nicodroid.protocol

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.File

object FileHelper {
    const val CX_EXPLORER_PKG = "com.cxinventor.file.explorer"

    fun treeUriToDisplayPath(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: uri.lastPathSegment
            ?: return uri.toString()
        val idx = docId.indexOf(':')
        val rel = if (idx >= 0) docId.substring(idx + 1) else docId
        return rel.ifBlank { "Internal Storage" }
    }

    fun treeUriToDocumentId(uri: Uri): String? =
        runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()

    fun sanitizeName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()

    fun lastFolderName(folderPath: String): String =
        sanitizeName(folderPath.replace('/', '\\').substringAfterLast('\\'))

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "flac" -> "audio/flac"
                "mp3" -> "audio/mpeg"
                "ogg", "opus" -> "audio/ogg"
                "wav" -> "audio/wav"
                "m4a", "aac" -> "audio/mp4"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                else -> "application/octet-stream"
            }
    }

    fun folderSegments(item: TransferItem): List<String> {
        val safeUser = sanitizeName(item.username)
        val lastFolder = lastFolderName(item.folderName)
        return if (item.createUserSubfolder) {
            listOf(safeUser, lastFolder).filter { it.isNotEmpty() }
        } else {
            listOf(lastFolder).filter { it.isNotEmpty() }
        }
    }

    fun buildFolderAbsolutePath(item: TransferItem): String {
        val segs = folderSegments(item)
        if (item.targetTreeUri.isNotBlank()) {
            val rel = treeUriToDisplayPath(Uri.parse(item.targetTreeUri)).trim('/')
            val base = if (rel == "Internal Storage" || rel.isBlank()) "/storage/emulated/0" else "/storage/emulated/0/$rel"
            val full = if (segs.isNotEmpty()) "$base/${segs.joinToString("/")}" else base
            return if (File(full).exists()) full else base
        }
        val base = "/storage/emulated/0/Download/Nicotine+"
        val full = if (segs.isNotEmpty()) "$base/${segs.joinToString("/")}" else base
        return if (File(full).exists()) full else base
    }

    fun resolveOwnedSafFolderUri(context: Context, item: TransferItem): Uri? {
        if (item.targetTreeUri.isBlank()) return null
        return runCatching {
            findOrCreateSafPath(context, item.targetTreeUri, folderSegments(item))?.uri
        }.getOrNull()
    }

    fun buildFolderDocumentUri(item: TransferItem, config: AppConfig): Uri {
        val treeStr = item.targetTreeUri.ifBlank { "" }
        val segs = folderSegments(item)
        val subPath = segs.joinToString("/")
        if (treeStr.isNotBlank()) {
            val treeUri = Uri.parse(treeStr)
            val baseDocId = treeUriToDocumentId(treeUri)
            if (!baseDocId.isNullOrBlank()) {
                val targetDocId = if (subPath.isNotEmpty()) {
                    if (baseDocId.endsWith("/") || baseDocId.endsWith(":")) "$baseDocId$subPath"
                    else "$baseDocId/$subPath"
                } else baseDocId
                return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", targetDocId)
            }
        }
        val rel = if (subPath.isNotEmpty()) "primary:Download/Nicotine+/$subPath" else "primary:Download/Nicotine+"
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", rel)
    }

    fun isCxInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(CX_EXPLORER_PKG, 0)
            true
        }.getOrDefault(false)
    }

    fun openFolderInCxExplorer(context: Context, item: TransferItem, config: AppConfig) {
        val absPath = buildFolderAbsolutePath(item)
        val docUri = buildFolderDocumentUri(item, config)
        val ownedSafUri = resolveOwnedSafFolderUri(context, item)

        val attempts = buildList {
            // 1. Raw path URI without file:// scheme (avoids FileUriExposedException & SecurityException)
            add(
                Intent(Intent.ACTION_VIEW).apply {
                    setPackage(CX_EXPLORER_PKG)
                    setDataAndType(Uri.parse(absPath), "resource/folder")
                    putExtra("org.openintents.extra.ABSOLUTE_PATH", absPath)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            // 2. DocumentsContract URI without FLAG_GRANT_READ_URI_PERMISSION
            add(
                Intent(Intent.ACTION_VIEW).apply {
                    setPackage(CX_EXPLORER_PKG)
                    setDataAndType(docUri, "resource/folder")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            add(
                Intent(Intent.ACTION_VIEW).apply {
                    setPackage(CX_EXPLORER_PKG)
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            // 3. Owned SAF URI with grant flag
            if (ownedSafUri != null) {
                add(
                    Intent(Intent.ACTION_VIEW).apply {
                        setPackage(CX_EXPLORER_PKG)
                        setDataAndType(ownedSafUri, DocumentsContract.Document.MIME_TYPE_DIR)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                )
            }
        }
        for (intent in attempts) {
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            if (ok) return
        }
        openFolderInSystemExplorer(context, item, config)
    }

    fun openFolderInSystemExplorer(context: Context, item: TransferItem, config: AppConfig) {
        val absPath = buildFolderAbsolutePath(item)
        val docUri = buildFolderDocumentUri(item, config)
        val ownedSafUri = resolveOwnedSafFolderUri(context, item)

        val attempts = buildList {
            if (ownedSafUri != null) {
                add(
                    Intent.createChooser(
                        Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(ownedSafUri, DocumentsContract.Document.MIME_TYPE_DIR)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        },
                        "Открыть папку"
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            }
            // DocumentsContract URI WITHOUT FLAG_GRANT_READ_URI_PERMISSION (avoids SecurityException)
            add(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            add(
                Intent.createChooser(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(absPath), "resource/folder")
                        putExtra("org.openintents.extra.ABSOLUTE_PATH", absPath)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                    "Открыть папку"
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            )
            add(
                Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
        for (intent in attempts) {
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            if (ok) return
        }
        Toast.makeText(context, "Не удалось открыть проводник", Toast.LENGTH_SHORT).show()
    }

    fun openFileExternally(context: Context, item: TransferItem) {
        val path = item.localPath
        if (path.isBlank()) {
            Toast.makeText(context, "Файл ещё не скачан", Toast.LENGTH_SHORT).show()
            return
        }
        if (!path.startsWith("content://")) {
            openFolderInCxExplorer(context, item, SlskClient.state.value.config)
            return
        }
        val uri = Uri.parse(path)
        val mime = guessMimeType(item.fileName)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Открыть файл").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure {
            Toast.makeText(context, "Нет приложения для открытия файла", Toast.LENGTH_SHORT).show()
        }
    }

    fun findOrCreateSafSubfolder(context: Context, treeUriStr: String, subFolderName: String): DocumentFile? {
        return findOrCreateSafPath(context, treeUriStr, listOf(subFolderName).filter { it.isNotBlank() })
    }

    fun findOrCreateSafPath(context: Context, treeUriStr: String, segments: List<String>): DocumentFile? {
        var current = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr)) ?: return null
        for (seg in segments) {
            if (seg.isBlank()) continue
            val existing = current.findFile(seg)
            current = if (existing != null && existing.isDirectory) {
                existing
            } else {
                current.createDirectory(seg) ?: return current
            }
        }
        return current
    }
}
