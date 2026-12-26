package com.savefinder.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.savefinder.app.data.SaveScannerRepository
import com.savefinder.app.model.FoundSaveItem
import com.savefinder.app.model.MatchCategory
import com.savefinder.app.model.SafRootFolder
import com.savefinder.app.model.ScanProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SaveFinderUiState(
    val hasPermission: Boolean = true,
    val selectedCategory: MatchCategory = MatchCategory.ALL,
    val searchQuery: String = "",
    val includeMediaNoise: Boolean = false,
    val scanProgress: ScanProgress = ScanProgress(),
    val allItems: List<FoundSaveItem> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val safRoots: List<SafRootFolder> = emptyList(),
    val previewItem: FoundSaveItem? = null,
    val previewText: String = "",
    val isLoadingPreview: Boolean = false,
    val showNoRootInfoDialog: Boolean = false,
    val message: String? = null
) {
    val filteredItems: List<FoundSaveItem>
        get() {
            val now = System.currentTimeMillis()
            val sevenDaysMs = 7L * 24 * 60 * 60 * 1000
            val q = searchQuery.trim().lowercase()
            return allItems.filter { item ->
                val catOk = when (selectedCategory) {
                    MatchCategory.ALL -> true
                    MatchCategory.HIDDEN -> item.isHidden
                    MatchCategory.SAVES -> item.isSaveMatch
                    MatchCategory.CONFIGS_DB -> item.isConfigOrDb
                    MatchCategory.RECENT -> (now - item.lastModified) <= sevenDaysMs
                }
                val queryOk = q.isEmpty() ||
                    item.name.lowercase().contains(q) ||
                    item.displayPath.lowercase().contains(q) ||
                    item.reasonTag.lowercase().contains(q)
                catOk && queryOk
            }
        }
}

class SaveFinderViewModel(application: Application) : AndroidViewModel(application) {

    val repo = SaveScannerRepository(application)

    private val _uiState = MutableStateFlow(
        SaveFinderUiState(
            hasPermission = repo.hasAllFilesPermission(),
            safRoots = repo.getSafRoots()
        )
    )
    val uiState: StateFlow<SaveFinderUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null

    init {
        if (repo.hasAllFilesPermission()) {
            startScan()
        }
    }

    fun checkPermission() {
        val granted = repo.hasAllFilesPermission()
        val prev = _uiState.value.hasPermission
        _uiState.update { it.copy(hasPermission = granted, safRoots = repo.getSafRoots()) }
        if (granted && !prev && _uiState.value.allItems.isEmpty()) {
            startScan()
        }
    }

    fun startScan() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    scanProgress = ScanProgress(isScanning = true, currentPath = "Инициализация..."),
                    selectedIds = emptySet()
                )
            }
            runCatching {
                repo.scanAll(
                    includeMediaNoise = _uiState.value.includeMediaNoise
                ) { dirs, files, found, path ->
                    _uiState.update {
                        it.copy(
                            scanProgress = ScanProgress(
                                isScanning = true,
                                scannedDirs = dirs,
                                scannedFiles = files,
                                foundCount = found,
                                currentPath = path
                            )
                        )
                    }
                }
            }.onSuccess { found ->
                _uiState.update {
                    it.copy(
                        allItems = found,
                        scanProgress = ScanProgress(isScanning = false, foundCount = found.size)
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        scanProgress = ScanProgress(isScanning = false),
                        message = "Ошибка сканирования: ${err.message}"
                    )
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        _uiState.update { it.copy(scanProgress = ScanProgress(isScanning = false)) }
    }

    fun setCategory(category: MatchCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleSelection(id: String) {
        _uiState.update { state ->
            val next = state.selectedIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            state.copy(selectedIds = next)
        }
    }

    fun selectAllFiltered() {
        val ids = _uiState.value.filteredItems.map { it.id }.toSet()
        _uiState.update { it.copy(selectedIds = ids) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun addSafFolder(uri: Uri) {
        repo.addSafRoot(uri)
        _uiState.update {
            it.copy(
                safRoots = repo.getSafRoots(),
                message = "Папка добавлена, запускаю сканирование..."
            )
        }
        startScan()
    }

    fun removeSafFolder(uriString: String) {
        repo.removeSafRoot(uriString)
        _uiState.update { it.copy(safRoots = repo.getSafRoots()) }
        startScan()
    }

    fun openPreview(item: FoundSaveItem) {
        if (item.isDirectory) {
            _uiState.update { it.copy(searchQuery = item.name, selectedCategory = MatchCategory.ALL) }
            return
        }
        _uiState.update { it.copy(previewItem = item, previewText = "", isLoadingPreview = true) }
        viewModelScope.launch {
            val content = runCatching { repo.readPreview(item) }
                .getOrElse { "Не удалось прочитать файл: ${it.message}" }
            _uiState.update { it.copy(previewText = content, isLoadingPreview = false) }
        }
    }

    fun closePreview() {
        _uiState.update { it.copy(previewItem = null, previewText = "", isLoadingPreview = false) }
    }

    fun exportSelectedBackup() {
        val state = _uiState.value
        val targets = state.allItems.filter { it.id in state.selectedIds }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            runCatching { repo.exportBackupZip(targets) }
                .onSuccess { zip ->
                    _uiState.update {
                        it.copy(
                            selectedIds = emptySet(),
                            message = "Бэкап сохранён: Download/SaveFinder_Backups/${zip.name}"
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(message = "Ошибка экспорта: ${e.message}") }
                }
        }
    }

    fun setShowNoRootInfo(show: Boolean) {
        _uiState.update { it.copy(showNoRootInfoDialog = show) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
