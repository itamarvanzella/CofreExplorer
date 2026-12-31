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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cofre.explorer.explorer.Formatters
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.explorer.SortField
import com.cofre.explorer.ui.MainUiState
import com.cofre.explorer.ui.ThumbnailLoader
import com.cofre.explorer.ui.components.ClipboardPasteBar
import com.cofre.explorer.ui.components.FileThumbnailBox
import com.cofre.explorer.ui.components.SortFilterBar
import com.cofre.explorer.ui.theme.VaultEmerald
import com.cofre.explorer.vault.VaultEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VaultScreen(
    state: MainUiState,
    thumbnailLoader: ThumbnailLoader,
    onOpenFolder: (VaultEntry) -> Unit,
    onOpenFilePreview: (VaultEntry) -> Unit,
    onOpenFileExternally: (VaultEntry) -> Unit,
    onCopyEntries: (List<VaultEntry>) -> Unit,
    onCutEntries: (List<VaultEntry>) -> Unit,
    onShareEntries: (List<VaultEntry>) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onNavigateStackIndex: (Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectSortField: (SortField) -> Unit,
    onToggleGridView: () -> Unit,
    onCreateVaultFolder: (String) -> Unit,
    onRenameEntry: (VaultEntry, String) -> Unit,
    onRestoreEntries: (List<VaultEntry>) -> Unit,
    onDeletePermanently: (List<VaultEntry>) -> Unit,
    onLockNow: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var entryToRename by remember { mutableStateOf<VaultEntry?>(null) }
    var entriesToRestore by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var entriesToDelete by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var showPhotosInfoTip by remember { mutableStateOf(true) }

    val filteredItems = remember(state.vaultItems, state.vaultSearchQuery) {
        val q = state.vaultSearchQuery.trim()
        if (q.isEmpty()) state.vaultItems
        else state.vaultItems.filter { it.name.contains(q, ignoreCase = true) }
    }

    val selectedEntries = remember(state.vaultItems, state.selectedVaultIds) {
        state.vaultItems.filter { it.id in state.selectedVaultIds }
    }
    val hasSelectedVaultFile = remember(selectedEntries) {
        selectedEntries.any { !it.isDirectory }
    }

    fun handleEntryTap(entry: VaultEntry) {
        if (state.selectedVaultIds.isNotEmpty()) {
            onToggleSelection(entry.id)
        } else if (entry.isDirectory) {
            onOpenFolder(entry)
        } else {
            val effectiveMime = MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
            if (MimeTypes.supportsInAppPreview(effectiveMime, entry.name)) {
                onOpenFilePreview(entry)
            } else {
                onOpenFileExternally(entry)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Vault Status Header Card or Multi-Select Action Bar
            if (state.selectedVaultIds.isEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(VaultEmerald.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = VaultEmerald
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Cofre Criptografado • AES-256",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "${state.vaultStats.folderCount} pasta(s) • ${state.vaultStats.fileCount} arquivo(s) • ${Formatters.formatSize(state.vaultStats.totalBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Configurações do Cofre",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        FilledTonalIconButton(onClick = onLockNow) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Trancar Cofre agora",
                                tint = VaultEmerald
                            )
                        }
                    }
                }
            } else {
                VaultSelectionActionBar(
                    selectedCount = state.selectedVaultIds.size,
                    canShare = hasSelectedVaultFile,
                    onClear = onClearSelection,
                    onCopy = { onCopyEntries(selectedEntries) },
                    onCut = { onCutEntries(selectedEntries) },
                    onShare = { onShareEntries(selectedEntries) },
                    onRestore = { entriesToRestore = selectedEntries },
                    onDelete = { entriesToDelete = selectedEntries }
                )
            }

            // Helpful privacy tip on root
            if (showPhotosInfoTip && state.vaultPathStack.isEmpty() && state.selectedVaultIds.isEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Com o Cofre aberto, tudo funciona direto: toque para abrir, segure para selecionar vários, copie/recorte entre pastas ou compartilhe sem precisar restaurar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { showPhotosInfoTip = false },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Fechar dica", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Vault Breadcrumbs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { onNavigateStackIndex(-1) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "Cofre",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (state.vaultPathStack.isEmpty()) FontWeight.Bold else FontWeight.Normal,
                        color = VaultEmerald
                    )
                }
                state.vaultPathStack.forEachIndexed { idx, folder ->
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { onNavigateStackIndex(idx) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = folder.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (idx == state.vaultPathStack.lastIndex) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            // Search + New Vault Folder
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.vaultSearchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Buscar no Cofre...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.vaultSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpar")
                            }
                        }
                    }
                )
                FilledTonalIconButton(onClick = { showNewFolderDialog = true }) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nova pasta oculta")
                }
            }

            // Sort filter chips (Nome, Data de criação, Tamanho) + Grid/List toggle
            SortFilterBar(
                sortOption = state.vaultSortOption,
                isGridView = state.isVaultGridView,
                accentColor = VaultEmerald,
                onSelectSortField = onSelectSortField,
                onToggleGridView = onToggleGridView
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            when {
                state.isLoadingVault -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = VaultEmerald)
                    }
                }
                filteredItems.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = VaultEmerald.copy(alpha = 0.65f)
                            )
                            Text(
                                text = if (state.vaultPathStack.isEmpty()) "Seu Cofre está vazio" else "Pasta oculta vazia",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (state.clipboard != null) {
                                    "Toque em \"Colar\" abaixo para transferir os itens selecionados para cá."
                                } else {
                                    "Volte para a aba Explorador e toque no ícone de olho cortado em qualquer pasta ou arquivo para ocultá-lo aqui."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                state.isVaultGridView -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        gridItems(filteredItems, key = { it.id }) { entry ->
                            VaultGridCard(
                                entry = entry,
                                isSelected = entry.id in state.selectedVaultIds,
                                childCount = state.vaultChildCounts[entry.id] ?: 0,
                                thumbnailLoader = thumbnailLoader,
                                onClick = { handleEntryTap(entry) },
                                onLongClick = { onToggleSelection(entry.id) },
                                onCopyClick = { onCopyEntries(listOf(entry)) },
                                onCutClick = { onCutEntries(listOf(entry)) },
                                onShareClick = { onShareEntries(listOf(entry)) },
                                onOpenExternalClick = { onOpenFileExternally(entry) },
                                onRestoreClick = { entriesToRestore = listOf(entry) },
                                onRenameClick = { entryToRename = entry },
                                onDeleteClick = { entriesToDelete = listOf(entry) }
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 104.dp)
                    ) {
                        items(filteredItems, key = { it.id }) { entry ->
                            VaultEntryRow(
                                entry = entry,
                                isSelected = entry.id in state.selectedVaultIds,
                                childCount = state.vaultChildCounts[entry.id] ?: 0,
                                thumbnailLoader = thumbnailLoader,
                                onClick = { handleEntryTap(entry) },
                                onLongClick = { onToggleSelection(entry.id) },
                                onCopyClick = { onCopyEntries(listOf(entry)) },
                                onCutClick = { onCutEntries(listOf(entry)) },
                                onShareClick = { onShareEntries(listOf(entry)) },
                                onOpenExternalClick = { onOpenFileExternally(entry) },
                                onRestoreClick = { entriesToRestore = listOf(entry) },
                                onRenameClick = { entryToRename = entry },
                                onDeleteClick = { entriesToDelete = listOf(entry) }
                            )
                        }
                    }
                }
            }
        }

        if (state.clipboard != null && state.selectedVaultIds.isEmpty()) {
            ClipboardPasteBar(
                clipboard = state.clipboard,
                accentColor = VaultEmerald,
                onPasteHere = onPasteHere,
                onCancel = onClearClipboard,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = "Nova pasta oculta",
            placeholder = "Nome da pasta",
            initialValue = "",
            confirmLabel = "Criar",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                onCreateVaultFolder(name)
            }
        )
    }

    entryToRename?.let { target ->
        TextInputDialog(
            title = "Renomear no Cofre",
            placeholder = "Novo nome",
            initialValue = target.name,
            confirmLabel = "Salvar",
            onDismiss = { entryToRename = null },
            onConfirm = { newName ->
                val e = target
                entryToRename = null
                onRenameEntry(e, newName)
            }
        )
    }

    entriesToRestore?.let { targets ->
        val title = if (targets.size == 1) {
            "Desocultar \"${targets.first().name}\"?"
        } else {
            "Desocultar ${targets.size} itens selecionados?"
        }
        val destText = if (targets.size == 1 && targets.first().originalPath.isNotBlank()) {
            "O conteúdo será descriptografado e restaurado em:\n${targets.first().originalPath}\n\nEle voltará a aparecer na Galeria e no Google Fotos."
        } else {
            "Os itens serão descriptografados e restaurados no local original (ou em \"Restaurados_Cofre\") e voltarão a aparecer na Galeria e no Google Fotos."
        }
        AlertDialog(
            onDismissRequest = { entriesToRestore = null },
            icon = { Icon(Icons.Default.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(title) },
            text = { Text(destText) },
            confirmButton = {
                Button(onClick = {
                    val list = targets
                    entriesToRestore = null
                    onRestoreEntries(list)
                }) {
                    Text("Desocultar")
                }
            },
            dismissButton = {
                TextButton(onClick = { entriesToRestore = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    entriesToDelete?.let { targets ->
        val title = if (targets.size == 1) {
            "Excluir \"${targets.first().name}\" permanentemente?"
        } else {
            "Excluir ${targets.size} itens permanentemente?"
        }
        AlertDialog(
            onDismissRequest = { entriesToDelete = null },
            icon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(title) },
            text = {
                Text("Os itens serão apagados definitivamente do Cofre e não poderão ser recuperados.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        val list = targets
                        entriesToDelete = null
                        onDeletePermanently(list)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Excluir de vez")
                }
            },
            dismissButton = {
                TextButton(onClick = { entriesToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun VaultSelectionActionBar(
    selectedCount: Int,
    canShare: Boolean,
    onClear: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onShare: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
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
            IconButton(onClick = onRestore) {
                Icon(Icons.Default.Visibility, contentDescription = "Desocultar", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteForever, contentDescription = "Excluir", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultEntryRow(
    entry: VaultEntry,
    isSelected: Boolean,
    childCount: Int,
    thumbnailLoader: ThumbnailLoader,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyClick: () -> Unit,
    onCutClick: () -> Unit,
    onShareClick: () -> Unit,
    onOpenExternalClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yy HH:mm", Locale("pt", "BR")) }
    val effectiveMime = remember(entry.id, entry.name, entry.mimeType) {
        MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
    }
    val isApk = !entry.isDirectory && MimeTypes.isApk(effectiveMime, entry.name)
    val supportsPreview = !entry.isDirectory && MimeTypes.supportsInAppPreview(effectiveMime, entry.name)

    val rowBg = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(VaultEmerald),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selecionado",
                        tint = Color.White
                    )
                }
            } else {
                FileThumbnailBox(
                    cacheKey = "${entry.id}:${entry.blobFileName}:${entry.sizeBytes}",
                    initialBitmap = thumbnailLoader.getCachedVaultThumbnail(entry),
                    loadBitmap = { thumbnailLoader.loadVaultThumbnail(entry) },
                    fallbackIcon = fileIcon(entry.isDirectory, effectiveMime, entry.name),
                    fallbackTint = VaultEmerald,
                    containerColor = VaultEmerald.copy(alpha = 0.14f),
                    isVideo = !entry.isDirectory && MimeTypes.isVideo(effectiveMime),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val dateText = dateFormat.format(Date(entry.effectiveCreatedAt))
            val subtitle = when {
                entry.isDirectory -> "$childCount item(ns) • $dateText"
                isApk -> "${Formatters.formatSize(entry.sizeBytes)} • Instalar • $dateText"
                !supportsPreview -> "${Formatters.formatSize(entry.sizeBytes)} • Abrir • $dateText"
                else -> "${Formatters.formatSize(entry.sizeBytes)} • $dateText"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onRestoreClick) {
            Icon(
                imageVector = Icons.Default.Visibility,
                contentDescription = "Desocultar",
                tint = MaterialTheme.colorScheme.primary
            )
        }

        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Mais opções")
            }
            VaultEntryDropdownMenu(
                expanded = menuExpanded,
                isDirectory = entry.isDirectory,
                isApk = isApk,
                onDismiss = { menuExpanded = false },
                onCopyClick = onCopyClick,
                onCutClick = onCutClick,
                onShareClick = onShareClick,
                onOpenExternalClick = onOpenExternalClick,
                onRestoreClick = onRestoreClick,
                onRenameClick = onRenameClick,
                onDeleteClick = onDeleteClick
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultGridCard(
    entry: VaultEntry,
    isSelected: Boolean,
    childCount: Int,
    thumbnailLoader: ThumbnailLoader,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyClick: () -> Unit,
    onCutClick: () -> Unit,
    onShareClick: () -> Unit,
    onOpenExternalClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val effectiveMime = remember(entry.id, entry.name, entry.mimeType) {
        MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
    }
    val isApk = !entry.isDirectory && MimeTypes.isApk(effectiveMime, entry.name)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f)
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
                    cacheKey = "${entry.id}:${entry.blobFileName}:${entry.sizeBytes}",
                    initialBitmap = thumbnailLoader.getCachedVaultThumbnail(entry),
                    loadBitmap = { thumbnailLoader.loadVaultThumbnail(entry) },
                    fallbackIcon = fileIcon(entry.isDirectory, effectiveMime, entry.name),
                    fallbackTint = VaultEmerald,
                    containerColor = VaultEmerald.copy(alpha = 0.12f),
                    isVideo = !entry.isDirectory && MimeTypes.isVideo(effectiveMime),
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
                            .background(VaultEmerald),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selecionado",
                            tint = Color.White,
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
                            contentDescription = "Mais opções",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    VaultEntryDropdownMenu(
                        expanded = menuExpanded,
                        isDirectory = entry.isDirectory,
                        isApk = isApk,
                        onDismiss = { menuExpanded = false },
                        onCopyClick = onCopyClick,
                        onCutClick = onCutClick,
                        onShareClick = onShareClick,
                        onOpenExternalClick = onOpenExternalClick,
                        onRestoreClick = onRestoreClick,
                        onRenameClick = onRenameClick,
                        onDeleteClick = onDeleteClick
                    )
                }
            }

            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp)
            )
            Text(
                text = if (entry.isDirectory) "$childCount item(ns)" else Formatters.formatSize(entry.sizeBytes),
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
private fun VaultEntryDropdownMenu(
    expanded: Boolean,
    isDirectory: Boolean,
    isApk: Boolean,
    onDismiss: () -> Unit,
    onCopyClick: () -> Unit,
    onCutClick: () -> Unit,
    onShareClick: () -> Unit,
    onOpenExternalClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        if (!isDirectory) {
            DropdownMenuItem(
                text = { Text(if (isApk) "Instalar app" else "Abrir com outro app") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isApk) Icons.Default.InstallMobile else Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = VaultEmerald
                    )
                },
                onClick = {
                    onDismiss()
                    onOpenExternalClick()
                }
            )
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
        DropdownMenuItem(
            text = { Text("Desocultar (Restaurar)") },
            leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null) },
            onClick = {
                onDismiss()
                onRestoreClick()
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
            text = { Text("Excluir permanentemente") },
            leadingIcon = {
                Icon(
                    Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            onClick = {
                onDismiss()
                onDeleteClick()
            }
        )
    }
}
