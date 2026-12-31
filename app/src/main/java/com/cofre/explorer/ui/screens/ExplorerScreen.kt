package com.cofre.explorer.ui.screens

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cofre.explorer.explorer.Formatters
import com.cofre.explorer.explorer.LocalFileItem
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.explorer.SortField
import com.cofre.explorer.ui.MainUiState
import com.cofre.explorer.ui.ThumbnailLoader
import com.cofre.explorer.ui.components.ClipboardPasteBar
import com.cofre.explorer.ui.components.FileThumbnailBox
import com.cofre.explorer.ui.components.SortFilterBar
import com.cofre.explorer.ui.theme.FolderAmber
import com.cofre.explorer.ui.theme.VaultEmerald
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ExplorerScreen(
    state: MainUiState,
    storageRootPath: String,
    thumbnailLoader: ThumbnailLoader,
    onRequestPermission: () -> Unit,
    onOpenDirectory: (File) -> Unit,
    onOpenLocalFile: (LocalFileItem) -> Unit,
    onHideItems: (List<File>) -> Unit,
    onCopyFiles: (List<File>) -> Unit,
    onCutFiles: (List<File>) -> Unit,
    onShareFiles: (List<File>) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectSortField: (SortField) -> Unit,
    onToggleGridView: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameFile: (File, String) -> Unit,
    onDeleteFiles: (List<File>) -> Unit,
    onQuickOpenVault: () -> Unit
) {
    if (!state.hasStoragePermission) {
        StoragePermissionPrompt(onRequestPermission = onRequestPermission)
        return
    }

    var itemPendingHide by remember { mutableStateOf<List<File>?>(null) }
    var itemPendingRename by remember { mutableStateOf<LocalFileItem?>(null) }
    var itemsPendingDelete by remember { mutableStateOf<List<File>?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }

    val filteredItems = remember(state.explorerItems, state.explorerSearchQuery) {
        val q = state.explorerSearchQuery.trim()
        if (q.isEmpty()) state.explorerItems
        else state.explorerItems.filter { it.name.contains(q, ignoreCase = true) }
    }

    val selectedFiles = remember(state.selectedExplorerPaths) {
        state.selectedExplorerPaths.map { File(it) }
    }
    val hasSelectedRegularFile = remember(selectedFiles) {
        selectedFiles.any { !it.isDirectory }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Quick Vault banner or multi-select action bar
            if (state.selectedExplorerPaths.isEmpty()) {
                QuickVaultAccessCard(
                    folderCount = state.vaultStats.folderCount,
                    fileCount = state.vaultStats.fileCount,
                    isUnlocked = state.isVaultUnlocked,
                    onClick = onQuickOpenVault
                )
            } else {
                SelectionActionBar(
                    selectedCount = state.selectedExplorerPaths.size,
                    canShare = hasSelectedRegularFile,
                    onClear = onClearSelection,
                    onCopy = { onCopyFiles(selectedFiles) },
                    onCut = { onCutFiles(selectedFiles) },
                    onShare = { onShareFiles(selectedFiles) },
                    onHideSelected = { itemPendingHide = selectedFiles },
                    onDeleteSelected = { itemsPendingDelete = selectedFiles }
                )
            }

            // Quick shortcuts strip (Câmera, DCIM, Imagens, Downloads, WhatsApp...)
            if (state.quickShortcuts.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.quickShortcuts, key = { it.path }) { shortcut ->
                        val isActive = state.currentDirectoryPath == shortcut.path
                        AssistChip(
                            onClick = { onOpenDirectory(File(shortcut.path)) },
                            label = { Text(shortcut.label) },
                            leadingIcon = {
                                Icon(
                                    imageVector = shortcutIcon(shortcut.iconKey),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (isActive) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        )
                    }
                }
            }

            // Breadcrumbs bar
            ExplorerBreadcrumbs(
                currentPath = state.currentDirectoryPath,
                rootPath = storageRootPath,
                onSelectPath = { onOpenDirectory(File(it)) }
            )

            // Search + Create Folder row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.explorerSearchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Buscar nesta pasta...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.explorerSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpar busca")
                            }
                        }
                    }
                )

                FilledTonalIconButton(onClick = { showCreateFolderDialog = true }) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nova pasta")
                }
            }

            // Sort filter chips (Nome, Data de criação, Tamanho) + Grid/List toggle
            SortFilterBar(
                sortOption = state.explorerSortOption,
                isGridView = state.isExplorerGridView,
                accentColor = MaterialTheme.colorScheme.primary,
                onSelectSortField = onSelectSortField,
                onToggleGridView = onToggleGridView
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            // Directory content (List or Grid)
            when {
                state.isLoadingExplorer -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                filteredItems.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOff,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                            Text(
                                text = if (state.explorerSearchQuery.isBlank()) "Pasta vazia" else "Nenhum item encontrado",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                state.isExplorerGridView -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        gridItems(filteredItems, key = { it.path }) { item ->
                            val isSelected = item.path in state.selectedExplorerPaths
                            ExplorerGridCard(
                                item = item,
                                isSelected = isSelected,
                                thumbnailLoader = thumbnailLoader,
                                onClick = {
                                    if (state.selectedExplorerPaths.isNotEmpty()) {
                                        onToggleSelection(item.path)
                                    } else if (item.isDirectory) {
                                        onOpenDirectory(item.file)
                                    } else {
                                        onOpenLocalFile(item)
                                    }
                                },
                                onLongClick = { onToggleSelection(item.path) },
                                onCopyClick = { onCopyFiles(listOf(item.file)) },
                                onCutClick = { onCutFiles(listOf(item.file)) },
                                onShareClick = { onShareFiles(listOf(item.file)) },
                                onHideClick = { itemPendingHide = listOf(item.file) },
                                onRenameClick = { itemPendingRename = item },
                                onDeleteClick = { itemsPendingDelete = listOf(item.file) }
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 104.dp)
                    ) {
                        items(filteredItems, key = { it.path }) { item ->
                            val isSelected = item.path in state.selectedExplorerPaths
                            ExplorerItemRow(
                                item = item,
                                isSelected = isSelected,
                                thumbnailLoader = thumbnailLoader,
                                onClick = {
                                    if (state.selectedExplorerPaths.isNotEmpty()) {
                                        onToggleSelection(item.path)
                                    } else if (item.isDirectory) {
                                        onOpenDirectory(item.file)
                                    } else {
                                        onOpenLocalFile(item)
                                    }
                                },
                                onLongClick = { onToggleSelection(item.path) },
                                onCopyClick = { onCopyFiles(listOf(item.file)) },
                                onCutClick = { onCutFiles(listOf(item.file)) },
                                onShareClick = { onShareFiles(listOf(item.file)) },
                                onHideClick = { itemPendingHide = listOf(item.file) },
                                onRenameClick = { itemPendingRename = item },
                                onDeleteClick = { itemsPendingDelete = listOf(item.file) }
                            )
                        }
                    }
                }
            }
        }

        // Bottom overlay: either Selection Hide FAB or Clipboard Paste Bar
        if (state.selectedExplorerPaths.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { itemPendingHide = selectedFiles },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
                containerColor = VaultEmerald,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                icon = { Icon(Icons.Default.VisibilityOff, contentDescription = null) },
                text = { Text("Ocultar (${state.selectedExplorerPaths.size})") }
            )
        } else if (state.clipboard != null) {
            ClipboardPasteBar(
                clipboard = state.clipboard,
                accentColor = MaterialTheme.colorScheme.primary,
                onPasteHere = onPasteHere,
                onCancel = onClearClipboard,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    // Confirm Hide Dialog
    itemPendingHide?.let { targets ->
        val title = if (targets.size == 1) {
            "Ocultar \"${targets.first().name}\"?"
        } else {
            "Ocultar ${targets.size} itens selecionados?"
        }
        AlertDialog(
            onDismissRequest = { itemPendingHide = null },
            icon = { Icon(Icons.Default.Shield, contentDescription = null, tint = VaultEmerald) },
            title = { Text(title) },
            text = {
                Text(
                    "Os arquivos serão criptografados (AES-256) e movidos para o Cofre privado do app. " +
                        "Eles vão desaparecer imediatamente do Google Fotos, da Galeria e de qualquer outro explorador de arquivos."
                )
            },
            confirmButton = {
                Button(onClick = {
                    val toHide = targets
                    itemPendingHide = null
                    onHideItems(toHide)
                }) {
                    Text("Ocultar no Cofre")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemPendingHide = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Create Folder Dialog
    if (showCreateFolderDialog) {
        TextInputDialog(
            title = "Nova pasta",
            placeholder = "Nome da pasta",
            initialValue = "",
            confirmLabel = "Criar",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    // Rename Dialog
    itemPendingRename?.let { target ->
        TextInputDialog(
            title = "Renomear",
            placeholder = "Novo nome",
            initialValue = target.name,
            confirmLabel = "Salvar",
            onDismiss = { itemPendingRename = null },
            onConfirm = { newName ->
                val f = target.file
                itemPendingRename = null
                onRenameFile(f, newName)
            }
        )
    }

    // Delete Confirmation Dialog
    itemsPendingDelete?.let { targets ->
        val title = if (targets.size == 1) {
            "Excluir \"${targets.first().name}\"?"
        } else {
            "Excluir ${targets.size} itens selecionados?"
        }
        AlertDialog(
            onDismissRequest = { itemsPendingDelete = null },
            title = { Text(title) },
            text = {
                Text(
                    if (targets.size == 1 && targets.first().isDirectory) {
                        "Esta pasta e todo o seu conteúdo serão excluídos permanentemente."
                    } else {
                        "Os itens selecionados serão excluídos permanentemente do aparelho."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = targets
                        itemsPendingDelete = null
                        onDeleteFiles(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Excluir")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemsPendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun QuickVaultAccessCard(
    folderCount: Int,
    fileCount: Int,
    isUnlocked: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(VaultEmerald.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = VaultEmerald
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isUnlocked) "Cofre Aberto" else "Cofre Privado (1 toque)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = if (folderCount == 0 && fileCount == 0) {
                        "Toque no cadeado ao lado de qualquer pasta para ocultar"
                    } else {
                        "$folderCount pasta(s) • $fileCount arquivo(s) invisíveis no sistema"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Abrir Cofre",
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    canShare: Boolean,
    onClear: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onShare: () -> Unit,
    onHideSelected: () -> Unit,
    onDeleteSelected: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, contentDescription = "Cancelar seleção")
            }
            Text(
                text = "$selectedCount",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copiar")
            }
            IconButton(onClick = onCut) {
                Icon(Icons.Default.ContentCut, contentDescription = "Recortar / Mover")
            }
            if (canShare) {
                IconButton(onClick = onShare) {
                    Icon(Icons.Default.Share, contentDescription = "Compartilhar")
                }
            }
            IconButton(onClick = onHideSelected) {
                Icon(Icons.Default.VisibilityOff, contentDescription = "Ocultar no Cofre", tint = VaultEmerald)
            }
            IconButton(onClick = onDeleteSelected) {
                Icon(Icons.Default.Delete, contentDescription = "Excluir", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ExplorerBreadcrumbs(
    currentPath: String,
    rootPath: String,
    onSelectPath: (String) -> Unit
) {
    val relative = currentPath.removePrefix(rootPath).trimStart('/')
    val segments = if (relative.isEmpty()) emptyList() else relative.split('/')

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = { onSelectPath(rootPath) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text(
                text = "Memória Interna",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (segments.isEmpty()) FontWeight.Bold else FontWeight.Normal
            )
        }
        var acc = rootPath
        segments.forEachIndexed { index, seg ->
            acc = "$acc/$seg"
            val targetPath = acc
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { onSelectPath(targetPath) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = seg,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (index == segments.lastIndex) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerItemRow(
    item: LocalFileItem,
    isSelected: Boolean,
    thumbnailLoader: ThumbnailLoader,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyClick: () -> Unit,
    onCutClick: () -> Unit,
    onShareClick: () -> Unit,
    onHideClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yy HH:mm", Locale("pt", "BR")) }
    val effectiveMime = remember(item.path, item.mimeType) {
        MimeTypes.resolveEffectiveMimeType(item.name, item.mimeType)
    }

    val rowBg = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selecionado",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            } else {
                FileThumbnailBox(
                    cacheKey = "${item.path}:${item.lastModified}:${item.sizeBytes}",
                    initialBitmap = thumbnailLoader.getCachedExplorerThumbnail(item),
                    loadBitmap = { thumbnailLoader.loadExplorerThumbnail(item) },
                    fallbackIcon = fileIcon(item.isDirectory, effectiveMime, item.name),
                    fallbackTint = if (item.isDirectory) FolderAmber else MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    isVideo = !item.isDirectory && MimeTypes.isVideo(effectiveMime),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val displayDate = if (item.createdAt > 0L) item.createdAt else item.lastModified
            val subtitle = if (item.isDirectory) {
                "${item.childCount} item(ns) • ${dateFormat.format(Date(displayDate))}"
            } else {
                "${Formatters.formatSize(item.sizeBytes)} • ${dateFormat.format(Date(displayDate))}"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onHideClick) {
            Icon(
                imageVector = Icons.Default.VisibilityOff,
                contentDescription = "Ocultar no Cofre",
                tint = VaultEmerald
            )
        }

        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Mais opções")
            }
            ExplorerItemDropdownMenu(
                expanded = menuExpanded,
                isDirectory = item.isDirectory,
                onDismiss = { menuExpanded = false },
                onCopyClick = onCopyClick,
                onCutClick = onCutClick,
                onShareClick = onShareClick,
                onHideClick = onHideClick,
                onRenameClick = onRenameClick,
                onDeleteClick = onDeleteClick
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerGridCard(
    item: LocalFileItem,
    isSelected: Boolean,
    thumbnailLoader: ThumbnailLoader,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyClick: () -> Unit,
    onCutClick: () -> Unit,
    onShareClick: () -> Unit,
    onHideClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val effectiveMime = remember(item.path, item.mimeType) {
        MimeTypes.resolveEffectiveMimeType(item.name, item.mimeType)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                FileThumbnailBox(
                    cacheKey = "${item.path}:${item.lastModified}:${item.sizeBytes}",
                    initialBitmap = thumbnailLoader.getCachedExplorerThumbnail(item),
                    loadBitmap = { thumbnailLoader.loadExplorerThumbnail(item) },
                    fallbackIcon = fileIcon(item.isDirectory, effectiveMime, item.name),
                    fallbackTint = if (item.isDirectory) FolderAmber else MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.surface,
                    isVideo = !item.isDirectory && MimeTypes.isVideo(effectiveMime),
                    cornerRadius = 10.dp,
                    iconSize = 36.dp,
                    playBadgeSize = 30.dp,
                    modifier = Modifier.fillMaxSize()
                )

                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selecionado",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                ) {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(0x88000000))
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Opções",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    ExplorerItemDropdownMenu(
                        expanded = menuExpanded,
                        isDirectory = item.isDirectory,
                        onDismiss = { menuExpanded = false },
                        onCopyClick = onCopyClick,
                        onCutClick = onCutClick,
                        onShareClick = onShareClick,
                        onHideClick = onHideClick,
                        onRenameClick = onRenameClick,
                        onDeleteClick = onDeleteClick
                    )
                }
            }

            Text(
                text = item.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (item.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp)
            )
            Text(
                text = if (item.isDirectory) "${item.childCount} item(ns)" else Formatters.formatSize(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 2.dp)
            )
        }
    }
}

@Composable
private fun ExplorerItemDropdownMenu(
    expanded: Boolean,
    isDirectory: Boolean,
    onDismiss: () -> Unit,
    onCopyClick: () -> Unit,
    onCutClick: () -> Unit,
    onShareClick: () -> Unit,
    onHideClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuItem(
            text = { Text("Copiar") },
            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
            onClick = {
                onDismiss()
                onCopyClick()
            }
        )
        DropdownMenuItem(
            text = { Text("Recortar / Mover") },
            leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
            onClick = {
                onDismiss()
                onCutClick()
            }
        )
        if (!isDirectory) {
            DropdownMenuItem(
                text = { Text("Compartilhar") },
                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onShareClick()
                }
            )
        }
        DropdownMenuItem(
            text = { Text("Ocultar no Cofre") },
            leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = VaultEmerald) },
            onClick = {
                onDismiss()
                onHideClick()
            }
        )
        DropdownMenuItem(
            text = { Text("Renomear") },
            leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
            onClick = {
                onDismiss()
                onRenameClick()
            }
        )
        DropdownMenuItem(
            text = { Text("Excluir") },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            onClick = {
                onDismiss()
                onDeleteClick()
            }
        )
    }
}

@Composable
private fun StoragePermissionPrompt(onRequestPermission: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "Permissão de Acesso aos Arquivos",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Para navegar pelas suas pastas, mover arquivos para o Cofre criptografado e removê-los completamente do Google Fotos e da Galeria, o Cofre Explorer precisa de acesso completo ao armazenamento.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Permitir Acesso aos Arquivos")
                }
            }
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    placeholder: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value.trim()) },
                enabled = value.trim().isNotEmpty()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

fun fileIcon(isDirectory: Boolean, mimeType: String, fileName: String = ""): ImageVector {
    if (isDirectory) return Icons.Default.Folder
    val effective = MimeTypes.resolveEffectiveMimeType(fileName, mimeType)
    return when {
        MimeTypes.isApk(effective, fileName) -> Icons.Default.Android
        MimeTypes.isPdf(effective, fileName) -> Icons.Default.PictureAsPdf
        MimeTypes.isArchive(effective, fileName) -> Icons.Default.FolderZip
        MimeTypes.isImage(effective) -> Icons.Default.Image
        MimeTypes.isVideo(effective) -> Icons.Default.VideoFile
        MimeTypes.isAudio(effective) -> Icons.Default.AudioFile
        MimeTypes.isText(effective) -> Icons.Default.Description
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
}

private fun shortcutIcon(key: String): ImageVector = when (key) {
    "storage" -> Icons.Default.Smartphone
    "camera" -> Icons.Default.CameraAlt
    "photos" -> Icons.Default.PhotoLibrary
    "pictures" -> Icons.Default.Image
    "download" -> Icons.Default.Download
    "video" -> Icons.Default.VideoFile
    "docs" -> Icons.Default.Description
    "chat" -> Icons.Default.Forum
    else -> Icons.Default.Folder
}
