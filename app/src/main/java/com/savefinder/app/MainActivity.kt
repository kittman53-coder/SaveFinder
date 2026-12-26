package com.savefinder.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.savefinder.app.model.FoundSaveItem
import com.savefinder.app.model.MatchCategory
import com.savefinder.app.ui.theme.SaveFinderTheme
import com.savefinder.app.viewmodel.SaveFinderViewModel

class MainActivity : ComponentActivity() {

    private var vmRef: SaveFinderViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: SaveFinderViewModel = viewModel()
            vmRef = vm
            SaveFinderTheme {
                SaveFinderApp(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vmRef?.checkPermission()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveFinderApp(vm: SaveFinderViewModel) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHost = androidx.compose.runtime.remember { SnackbarHostState() }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            vm.addSafFolder(uri)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHost.showSnackbar(it)
            vm.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SaveFinder", fontWeight = FontWeight.Bold)
                        Text(
                            "Найдено: ${state.filteredItems.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { folderPicker.launch(null) }) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Добавить папку (SAF)")
                    }
                    IconButton(onClick = { vm.setShowNoRootInfo(true) }) {
                        Icon(Icons.Rounded.Info, contentDescription = "Где хранятся сохранения")
                    }
                    if (state.scanProgress.isScanning) {
                        IconButton(onClick = { vm.stopScan() }) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Остановить")
                        }
                    } else {
                        IconButton(onClick = { vm.startScan() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Сканировать")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (state.selectedIds.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { vm.exportSelectedBackup() },
                    icon = { Icon(Icons.Rounded.Archive, contentDescription = null) },
                    text = { Text("Бэкап в ZIP (${state.selectedIds.size})") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!state.hasPermission) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Нужен доступ к файлам",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                "Для поиска скрытых папок и сохранений выдайте разрешение без root.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Button(onClick = { vm.repo.openAllFilesSettings() }) {
                            Text("Разрешить")
                        }
                    }
                }
            }

            if (state.scanProgress.isScanning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Папок: ${state.scanProgress.scannedDirs} • Файлов: ${state.scanProgress.scannedFiles} • Найдено: ${state.scanProgress.foundCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        state.scanProgress.currentPath,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { vm.setSearchQuery(it) },
                placeholder = { Text("Поиск по имени, папке или расширению (.sav, .json)") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.setSearchQuery("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )

            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MatchCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { vm.setCategory(cat) },
                        label = { Text(cat.label) }
                    )
                }
            }

            if (state.safRoots.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("SAF:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    state.safRoots.forEach { root ->
                        AssistChip(
                            onClick = { vm.removeSafFolder(root.uriString) },
                            label = { Text(root.displayName) },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Удалить", modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }

            if (state.selectedIds.isNotEmpty()) {
                Surface(
                    tonalElevation = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Выбрано: ${state.selectedIds.size}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.selectAllFiltered() }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Выбрать всё")
                        }
                        IconButton(onClick = { vm.clearSelection() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Снять")
                        }
                    }
                }
            }

            val itemsList = state.filteredItems
            if (itemsList.isEmpty() && !state.scanProgress.isScanning) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text("Подходящие файлы не найдены", fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { folderPicker.launch(null) }) {
                            Text("Выбрать папку вручную (SAF)")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(itemsList, key = { it.id }) { item ->
                        val selected = item.id in state.selectedIds
                        SaveItemRow(
                            item = item,
                            selected = selected,
                            formattedSize = vm.repo.formatSize(item.size),
                            formattedDate = vm.repo.formatDate(item.lastModified),
                            onClick = {
                                if (state.selectedIds.isNotEmpty()) {
                                    vm.toggleSelection(item.id)
                                } else {
                                    vm.openPreview(item)
                                }
                            },
                            onLongClick = { vm.toggleSelection(item.id) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(start = 66.dp))
                    }
                }
            }
        }
    }

    state.previewItem?.let { item ->
        PreviewDialog(
            item = item,
            content = state.previewText,
            isLoading = state.isLoadingPreview,
            onDismiss = { vm.closePreview() },
            onShare = {
                try {
                    val uri = item.documentUri ?: item.file?.let {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
                    }
                    if (uri != null) {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "*/*"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Отправить сохранение"))
                    }
                } catch (_: Exception) {
                }
            }
        )
    }

    if (state.showNoRootInfoDialog) {
        NoRootGuideDialog(onDismiss = { vm.setShowNoRootInfo(false) })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SaveItemRow(
    item: FoundSaveItem,
    selected: Boolean,
    formattedSize: String,
    formattedDate: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val icon = when {
        item.isDirectory && item.isHidden -> Icons.Rounded.FolderSpecial
        item.isDirectory -> Icons.Rounded.Folder
        item.isHidden -> Icons.Rounded.VisibilityOff
        else -> Icons.Rounded.Save
    }
    val tint = when {
        item.isSaveMatch -> Color(0xFF0F766E)
        item.isHidden -> Color(0xFFD97706)
        else -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                else MaterialTheme.colorScheme.surface
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f))
        ) {
            Icon(icon, contentDescription = null, tint = tint)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.name,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = tint.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        item.reasonTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
            }
            Text(
                item.displayPath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (item.isDirectory) "Папка • $formattedDate" else "$formattedSize • $formattedDate",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (selected) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = "Выбрано", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewDialog(
    item: FoundSaveItem,
    content: String,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onShare: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.displayPath, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                        }
                    },
                    actions = {
                        IconButton(onClick = { clipboard.setText(AnnotatedString(item.displayPath)) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать путь")
                        }
                        IconButton(onClick = onShare) {
                            Icon(Icons.Rounded.Share, contentDescription = "Отправить")
                        }
                    }
                )
            }
        ) { padding ->
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                Text(
                    text = content,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun NoRootGuideDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Где находятся сохранения без Root") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "1. Общая память и скрытые папки (`.`)",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "SaveFinder автоматически находит скрытые папки (начинающиеся с точки), папки эмуляторов (PPSSPP, RetroArch, Dolphin), Minecraft, Terraria, Documents, Download и файлы .sav, .dat, .json, .xml, .db.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "2. Папка Android/data (ограничение Android 11–15)",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Система Android запрещает сторонним приложениям напрямую сканировать Android/data других программ. Доступ к ней без root возможен при подключении телефона к ПК по USB.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "3. Защищённая область /data/data/",
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Игры часто хранят прогресс во внутренней песочнице /data/data/. Без root-прав ни одно приложение не может прочитать эту область — для переноса таких сохранений используйте облачную синхронизацию внутри самой игры (Google Play Игры).",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Понятно") }
        }
    )
}
