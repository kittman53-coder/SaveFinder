package com.savefinder.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.documentfile.provider.DocumentFile
import com.savefinder.app.model.FoundSaveItem
import com.savefinder.app.model.SafRootFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.log10
import kotlin.math.pow

class SaveScannerRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("savefinder_prefs", Context.MODE_PRIVATE)

    private val saveExtensions = setOf(
        "sav", "save", "srm", "state", "mcworld", "mcpack", "mctemplate",
        "plr", "wld", "bak", "slot", "profile", "gme", "mcr", "ps2",
        "st0", "st1", "st2", "st3", "st4", "st5", "st6", "st7", "st8", "st9"
    )

    private val configDbExtensions = setOf(
        "json", "xml", "db", "sqlite", "sqlite3", "ini", "cfg", "conf", "dat", "bin", "prefs"
    )

    private val savePathKeywords = listOf(
        "save", "saves", "savegame", "savegames", "backup", "backups",
        "profile", "profiles", "world", "worlds", "userdata", "slots",
        "com.mojang", "ppsspp", "retroarch", "dolphin", "citra", "aethersx2", "nethersx2", "terraria"
    )

    private val ignoredFolders = setOf(
        ".thumbnails", ".trash", ".ultrafiles", "cache", "code_cache",
        "obb", "whatsapp", "telegram"
    )

    private val dateFormatter = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())

    fun hasAllFilesPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    fun openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            } catch (_: Exception) {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    fun getSafRoots(): List<SafRootFolder> {
        val raw = prefs.getStringSet("saf_roots", emptySet()) ?: emptySet()
        return raw.mapNotNull { entry ->
            val parts = entry.split("|", limit = 2)
            if (parts.size == 2) SafRootFolder(parts[0], parts[1]) else null
        }.sortedBy { it.displayName }
    }

    fun addSafRoot(uri: Uri) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val doc = DocumentFile.fromTreeUri(context, uri)
        val name = doc?.name ?: uri.lastPathSegment ?: "Выбранная папка"
        val current = (prefs.getStringSet("saf_roots", emptySet()) ?: emptySet()).toMutableSet()
        current.removeAll { it.startsWith("$uri|") }
        current.add("$uri|$name")
        prefs.edit().putStringSet("saf_roots", current).apply()
    }

    fun removeSafRoot(uriString: String) {
        val current = (prefs.getStringSet("saf_roots", emptySet()) ?: emptySet()).toMutableSet()
        current.removeAll { it.startsWith("$uriString|") }
        prefs.edit().putStringSet("saf_roots", current).apply()
    }

    suspend fun scanAll(
        includeMediaNoise: Boolean,
        maxResults: Int = 1500,
        onProgress: (dirs: Int, files: Int, found: Int, path: String) -> Unit
    ): List<FoundSaveItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<FoundSaveItem>()
        val seenIds = HashSet<String>()
        var scannedDirs = 0
        var scannedFiles = 0

        val internalRoot = Environment.getExternalStorageDirectory()
        val queue = ArrayDeque<File>()
        if (internalRoot.exists() && internalRoot.canRead()) {
            queue.add(internalRoot)
        }

        while (queue.isNotEmpty() && results.size < maxResults) {
            coroutineContext.ensureActive()
            val dir = queue.removeFirst()
            scannedDirs++
            if (scannedDirs % 15 == 0) {
                onProgress(scannedDirs, scannedFiles, results.size, dir.absolutePath)
            }

            val lowerDirName = dir.name.lowercase()
            if (!includeMediaNoise && lowerDirName in ignoredFolders) {
                continue
            }
            // Skip Android/data and Android/obb direct file scan since Android 11+ restricts them to SAF/PC
            if (dir.absolutePath.endsWith("/Android/data") || dir.absolutePath.endsWith("/Android/obb")) {
                continue
            }

            val children = dir.listFiles() ?: continue
            for (child in children) {
                coroutineContext.ensureActive()
                val childLower = child.name.lowercase()
                val pathLower = child.absolutePath.lowercase()
                val isHidden = child.isHidden || child.name.startsWith(".") || pathLower.contains("/.")

                if (child.isDirectory) {
                    if (!includeMediaNoise && childLower in ignoredFolders) continue

                    val isSaveDir = savePathKeywords.any { childLower.contains(it) }
                    if ((isHidden || isSaveDir) && child.absolutePath != internalRoot.absolutePath) {
                        val reason = when {
                            isHidden && isSaveDir -> "Скрытая папка сохранений"
                            isHidden -> "Скрытая папка"
                            else -> "Папка сохранений"
                        }
                        if (seenIds.add(child.absolutePath)) {
                            results.add(
                                FoundSaveItem(
                                    id = child.absolutePath,
                                    name = child.name,
                                    displayPath = child.absolutePath.removePrefix(internalRoot.absolutePath),
                                    isDirectory = true,
                                    isHidden = isHidden,
                                    isSaveMatch = isSaveDir,
                                    isConfigOrDb = false,
                                    size = 0L,
                                    lastModified = child.lastModified(),
                                    extension = "",
                                    reasonTag = reason,
                                    file = child
                                )
                            )
                        }
                    }
                    queue.add(child)
                } else {
                    scannedFiles++
                    val ext = child.extension.lowercase()
                    val isSaveExt = ext in saveExtensions
                    val isConfigDb = ext in configDbExtensions
                    val inSavePath = savePathKeywords.any { pathLower.contains(it) }
                    val nameHasSave = childLower.contains("save") || childLower.contains("slot") ||
                        childLower.contains("profile") || childLower.contains("progress") ||
                        childLower.contains("backup")

                    // Avoid showing random non-hidden images/videos/music
                    val isMatch = isSaveExt ||
                        (isConfigDb && (isHidden || inSavePath || nameHasSave || child.length() < 20 * 1024 * 1024)) ||
                        (isHidden && ext !in setOf("nomedia", "jpg", "jpeg", "png", "webp", "mp4", "mp3")) ||
                        (nameHasSave && ext !in setOf("apk", "mp4", "mp3", "png", "jpg"))

                    if (isMatch && seenIds.add(child.absolutePath)) {
                        val reason = when {
                            isHidden && (isSaveExt || inSavePath || nameHasSave) -> "Скрытое сохранение"
                            isSaveExt -> "Файл сохранения (.$ext)"
                            isConfigDb && (inSavePath || nameHasSave) -> "Данные/БД игры (.$ext)"
                            isConfigDb -> "Конфиг / БД (.$ext)"
                            isHidden -> "Скрытый файл"
                            else -> "Похоже на сохранение"
                        }
                        results.add(
                            FoundSaveItem(
                                id = child.absolutePath,
                                name = child.name,
                                displayPath = child.absolutePath.removePrefix(internalRoot.absolutePath),
                                isDirectory = false,
                                isHidden = isHidden,
                                isSaveMatch = isSaveExt || inSavePath || nameHasSave,
                                isConfigOrDb = isConfigDb,
                                size = child.length(),
                                lastModified = child.lastModified(),
                                extension = ext,
                                reasonTag = reason,
                                file = child
                            )
                        )
                    }
                }
                if (results.size >= maxResults) break
            }
        }

        // Also scan any user-selected SAF folders
        for (safRoot in getSafRoots()) {
            if (results.size >= maxResults) break
            val uri = Uri.parse(safRoot.uriString)
            val rootDoc = DocumentFile.fromTreeUri(context, uri) ?: continue
            val safQueue = ArrayDeque<Pair<DocumentFile, String>>()
            safQueue.add(rootDoc to safRoot.displayName)

            while (safQueue.isNotEmpty() && results.size < maxResults) {
                coroutineContext.ensureActive()
                val (doc, relPath) = safQueue.removeFirst()
                scannedDirs++
                onProgress(scannedDirs, scannedFiles, results.size, relPath)

                for (child in doc.listFiles()) {
                    coroutineContext.ensureActive()
                    val childName = child.name ?: continue
                    val childPath = "$relPath/$childName"
                    val isHidden = childName.startsWith(".")
                    val childLower = childName.lowercase()

                    if (child.isDirectory) {
                        val isSaveDir = savePathKeywords.any { childLower.contains(it) }
                        if ((isHidden || isSaveDir) && seenIds.add(child.uri.toString())) {
                            results.add(
                                FoundSaveItem(
                                    id = child.uri.toString(),
                                    name = childName,
                                    displayPath = "SAF:/$childPath",
                                    isDirectory = true,
                                    isHidden = isHidden,
                                    isSaveMatch = isSaveDir,
                                    isConfigOrDb = false,
                                    size = 0L,
                                    lastModified = child.lastModified(),
                                    extension = "",
                                    reasonTag = "SAF папка сохранений",
                                    documentUri = child.uri
                                )
                            )
                        }
                        safQueue.add(child to childPath)
                    } else {
                        scannedFiles++
                        val ext = childName.substringAfterLast('.', "").lowercase()
                        val isSaveExt = ext in saveExtensions
                        val isConfigDb = ext in configDbExtensions
                        val inSavePath = savePathKeywords.any { childPath.lowercase().contains(it) }
                        if ((isSaveExt || isConfigDb || isHidden || inSavePath) && seenIds.add(child.uri.toString())) {
                            results.add(
                                FoundSaveItem(
                                    id = child.uri.toString(),
                                    name = childName,
                                    displayPath = "SAF:/$childPath",
                                    isDirectory = false,
                                    isHidden = isHidden,
                                    isSaveMatch = isSaveExt || inSavePath,
                                    isConfigOrDb = isConfigDb,
                                    size = child.length(),
                                    lastModified = child.lastModified(),
                                    extension = ext,
                                    reasonTag = if (isSaveExt) "SAF сохранение (.$ext)" else "SAF файл",
                                    documentUri = child.uri
                                )
                            )
                        }
                    }
                    if (results.size >= maxResults) break
                }
            }
        }

        onProgress(scannedDirs, scannedFiles, results.size, "Завершено")
        results.sortedWith(
            compareByDescending<FoundSaveItem> { it.isSaveMatch && !it.isDirectory }
                .thenByDescending { it.isHidden }
                .thenByDescending { it.lastModified }
        )
    }

    suspend fun readPreview(item: FoundSaveItem, maxBytes: Int = 64 * 1024): String =
        withContext(Dispatchers.IO) {
            val bytes = when {
                item.file != null && item.file.isFile -> {
                    val toRead = item.file.length().coerceAtMost(maxBytes.toLong()).toInt()
                    val buf = ByteArray(toRead)
                    FileInputStream(item.file).use { fis ->
                        var off = 0
                        while (off < toRead) {
                            val r = fis.read(buf, off, toRead - off)
                            if (r == -1) break
                            off += r
                        }
                    }
                    buf
                }
                item.documentUri != null -> {
                    context.contentResolver.openInputStream(item.documentUri)?.use { ins ->
                        val buf = ByteArray(maxBytes)
                        val r = ins.read(buf)
                        if (r > 0) buf.copyOf(r) else ByteArray(0)
                    } ?: ByteArray(0)
                }
                else -> ByteArray(0)
            }

            if (bytes.isEmpty()) return@withContext "(Файл пуст или недоступен для чтения)"

            val nonPrintable = bytes.count { b ->
                val v = b.toInt() and 0xFF
                v < 9 || (v in 14..31)
            }
            if (nonPrintable > bytes.size * 0.15) {
                // Binary hex + ASCII preview
                val previewLen = bytes.size.coerceAtMost(1024)
                val sb = StringBuilder("Бинарный файл (${formatSize(item.size)}). Hex-просмотр первых $previewLen байт:\n\n")
                for (i in 0 until previewLen step 16) {
                    sb.append(String.format("%04X: ", i))
                    for (j in 0 until 16) {
                        if (i + j < previewLen) {
                            sb.append(String.format("%02X ", bytes[i + j]))
                        } else {
                            sb.append("   ")
                        }
                    }
                    sb.append(" ")
                    for (j in 0 until 16) {
                        if (i + j < previewLen) {
                            val ch = bytes[i + j].toInt() and 0xFF
                            sb.append(if (ch in 32..126) ch.toChar() else '.')
                        }
                    }
                    sb.append("\n")
                }
                sb.toString()
            } else {
                String(bytes, Charsets.UTF_8)
            }
        }

    suspend fun exportBackupZip(items: List<FoundSaveItem>): File = withContext(Dispatchers.IO) {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val backupDir = File(downloads, "SaveFinder_Backups").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val zipFile = File(backupDir, "saves_backup_$stamp.zip")
        val addedEntries = HashSet<String>()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            val buffer = ByteArray(16 * 1024)
            for (item in items) {
                coroutineContext.ensureActive()
                if (item.file != null) {
                    addFileToZip(item.file, item.file.parentFile ?: item.file, zos, buffer, addedEntries)
                } else if (item.documentUri != null && !item.isDirectory) {
                    val entryName = "SAF/${item.name}"
                    if (addedEntries.add(entryName)) {
                        zos.putNextEntry(ZipEntry(entryName))
                        context.contentResolver.openInputStream(item.documentUri)?.use { ins ->
                            var read: Int
                            while (ins.read(buffer).also { read = it } != -1) {
                                zos.write(buffer, 0, read)
                            }
                        }
                        zos.closeEntry()
                    }
                }
            }
        }
        zipFile
    }

    private fun addFileToZip(
        file: File,
        baseDir: File,
        zos: ZipOutputStream,
        buffer: ByteArray,
        added: MutableSet<String>
    ) {
        val rel = file.absolutePath.removePrefix(baseDir.absolutePath).trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
            .ifEmpty { file.name }
        if (file.isDirectory) {
            file.listFiles()?.forEach { child ->
                addFileToZip(child, baseDir, zos, buffer, added)
            }
        } else if (added.add(rel)) {
            zos.putNextEntry(ZipEntry(rel))
            BufferedInputStream(FileInputStream(file)).use { bis ->
                var read: Int
                while (bis.read(buffer).also { read = it } != -1) {
                    zos.write(buffer, 0, read)
                }
            }
            zos.closeEntry()
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 Б"
        val units = arrayOf("Б", "КБ", "МБ", "ГБ")
        val group = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(group.toDouble())
        return if (group == 0) "$bytes Б" else String.format(Locale.getDefault(), "%.1f %s", value, units[group])
    }

    fun formatDate(ts: Long): String = if (ts <= 0L) "—" else dateFormatter.format(Date(ts))
}
