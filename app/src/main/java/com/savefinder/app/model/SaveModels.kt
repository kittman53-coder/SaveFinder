package com.savefinder.app.model

import android.net.Uri
import java.io.File

enum class MatchCategory(val label: String) {
    ALL("Все найденные"),
    HIDDEN("Скрытые (.)"),
    SAVES("Файлы сохранений"),
    CONFIGS_DB("Конфиги и БД"),
    RECENT("За 7 дней")
}

data class FoundSaveItem(
    val id: String,
    val name: String,
    val displayPath: String,
    val isDirectory: Boolean,
    val isHidden: Boolean,
    val isSaveMatch: Boolean,
    val isConfigOrDb: Boolean,
    val size: Long,
    val lastModified: Long,
    val extension: String,
    val reasonTag: String,
    val file: File? = null,
    val documentUri: Uri? = null
)

data class SafRootFolder(
    val uriString: String,
    val displayName: String
)

data class ScanProgress(
    val isScanning: Boolean = false,
    val scannedDirs: Int = 0,
    val scannedFiles: Int = 0,
    val foundCount: Int = 0,
    val currentPath: String = ""
)
