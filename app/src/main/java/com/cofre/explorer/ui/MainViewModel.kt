package com.cofre.explorer.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cofre.explorer.explorer.FileExplorerRepository
import com.cofre.explorer.explorer.LocalFileItem
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.explorer.QuickShortcut
import com.cofre.explorer.explorer.SortField
import com.cofre.explorer.explorer.SortOption
import com.cofre.explorer.security.AndroidKeystoreKeyWrapper
import com.cofre.explorer.security.AuthManager
import com.cofre.explorer.security.BiometricHelper
import com.cofre.explorer.security.ChunkedVaultCrypto
import com.cofre.explorer.security.PinVerificationResult
import com.cofre.explorer.security.SharedPrefsAuthStorage
import com.cofre.explorer.security.VaultAutoLockController
import com.cofre.explorer.security.VaultRandomAccessReader
import com.cofre.explorer.vault.AndroidMediaIndexCleaner
import com.cofre.explorer.vault.VaultEntry
import com.cofre.explorer.vault.VaultOperationProgress
import com.cofre.explorer.vault.VaultRepository
import com.cofre.explorer.vault.VaultSessionFileBridge
import com.cofre.explorer.vault.VaultStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AppTab {
    EXPLORER,
    VAULT
}

enum class ClipboardMode {
    COPY,
    CUT
}

enum class ClipboardSource {
    EXPLORER,
    VAULT
}

data class ClipboardState(
    val mode: ClipboardMode,
    val source: ClipboardSource,
    val explorerPaths: List<String> = emptyList(),
    val vaultEntryIds: List<String> = emptyList(),
    val itemLabels: List<String> = emptyList()
) {
    val count: Int
        get() = if (source == ClipboardSource.EXPLORER) explorerPaths.size else vaultEntryIds.size
}

data class MainUiState(
    val activeTab: AppTab = AppTab.EXPLORER,
    val hasStoragePermission: Boolean = false,

    // Explorer state
    val currentDirectoryPath: String = "",
    val explorerItems: List<LocalFileItem> = emptyList(),
    val quickShortcuts: List<QuickShortcut> = emptyList(),
    val explorerSearchQuery: String = "",
    val explorerSortOption: SortOption = SortOption(),
    val isExplorerGridView: Boolean = false,
    val selectedExplorerPaths: Set<String> = emptySet(),
    val isLoadingExplorer: Boolean = false,

    // Auth & Vault lock state
    val isPinConfigured: Boolean = false,
    val isVaultUnlocked: Boolean = false,
    val isBiometricAvailable: Boolean = false,
    val isBiometricEnabled: Boolean = true,
    val isAutoLockEnabled: Boolean = true,
    val authError: String? = null,
    val lockoutRemainingSeconds: Long = 0L,

    // Vault browser state
    val vaultPathStack: List<VaultEntry> = emptyList(),
    val vaultItems: List<VaultEntry> = emptyList(),
    val vaultChildCounts: Map<String, Int> = emptyMap(),
    val vaultStats: VaultStats = VaultStats(0, 0, 0L),
    val vaultSearchQuery: String = "",
    val vaultSortOption: SortOption = SortOption(),
    val isVaultGridView: Boolean = false,
    val selectedVaultIds: Set<String> = emptySet(),
    val isLoadingVault: Boolean = false,

    // Shared Copy / Cut clipboard (works within Explorer, within Vault, and between both)
    val clipboard: ClipboardState? = null,

    // Progress overlay
    val busyTitle: String? = null,
    val busyProgress: VaultOperationProgress? = null,

    // Secure in-app preview
    val previewEntry: VaultEntry? = null,
    val previewSiblings: List<VaultEntry> = emptyList(),

    // Feedback
    val snackbarMessage: String? = null
) {
    val currentVaultParentId: String?
        get() = vaultPathStack.lastOrNull()?.id

    val isSecureScreenActive: Boolean
        get() = isVaultUnlocked && (activeTab == AppTab.VAULT || previewEntry != null)
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val explorerRepo = FileExplorerRepository()
    private val authManager = AuthManager(SharedPrefsAuthStorage(application))
    private val mediaCleaner = AndroidMediaIndexCleaner(application)
    private val vaultRepo = VaultRepository(
        vaultRootDir = File(application.filesDir, "cofre_vault"),
        crypto = ChunkedVaultCrypto(AndroidKeystoreKeyWrapper()),
        mediaCleaner = mediaCleaner
    )
    private val sessionBridge = VaultSessionFileBridge(File(application.cacheDir, "vault_open_session"))
    private val autoLockController = VaultAutoLockController()
    val thumbnailLoader = ThumbnailLoader(application, vaultRepo)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        sessionBridge.clearSessionBlocking()
        val rootPath = explorerRepo.getStorageRoot().absolutePath
        val bioAvailable = BiometricHelper.canUseBiometrics(application)
        _uiState.update {
            it.copy(
                currentDirectoryPath = rootPath,
                quickShortcuts = explorerRepo.getQuickShortcuts(),
                isPinConfigured = authManager.isPinConfigured(),
                isBiometricAvailable = bioAvailable,
                isBiometricEnabled = authManager.isBiometricEnabled(),
                isAutoLockEnabled = authManager.isAutoLockOnBackground(),
                lockoutRemainingSeconds = authManager.getLockoutRemainingSeconds()
            )
        }
        refreshVaultStats()
    }

    fun updateStoragePermission(granted: Boolean) {
        val prev = _uiState.value.hasStoragePermission
        _uiState.update { it.copy(hasStoragePermission = granted) }
        if (granted && (!prev || _uiState.value.explorerItems.isEmpty())) {
            val root = explorerRepo.getStorageRoot()
            _uiState.update { it.copy(quickShortcuts = explorerRepo.getQuickShortcuts()) }
            loadDirectory(File(_uiState.value.currentDirectoryPath.ifBlank { root.absolutePath }))
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                selectedExplorerPaths = emptySet(),
                selectedVaultIds = emptySet(),
                authError = null,
                lockoutRemainingSeconds = authManager.getLockoutRemainingSeconds()
            )
        }
        if (tab == AppTab.VAULT && _uiState.value.isVaultUnlocked) {
            loadVaultDirectory(_uiState.value.currentVaultParentId)
        }
    }

    // ---------- Explorer Actions ----------

    fun loadDirectory(directory: File) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    currentDirectoryPath = directory.absolutePath,
                    selectedExplorerPaths = emptySet(),
                    isLoadingExplorer = true
                )
            }
            val items = withContext(Dispatchers.IO) {
                explorerRepo.listDirectory(directory, _uiState.value.explorerSortOption)
            }
            _uiState.update {
                it.copy(
                    explorerItems = items,
                    isLoadingExplorer = false
                )
            }
        }
    }

    fun navigateExplorerUp(): Boolean {
        val current = File(_uiState.value.currentDirectoryPath)
        val root = explorerRepo.getStorageRoot()
        if (current.absolutePath == root.absolutePath) return false
        val parent = current.parentFile ?: return false
        if (!parent.absolutePath.startsWith(root.absolutePath)) {
            loadDirectory(root)
            return true
        }
        loadDirectory(parent)
        return true
    }

    fun setExplorerSearchQuery(query: String) {
        _uiState.update { it.copy(explorerSearchQuery = query) }
    }

    fun selectExplorerSortField(field: SortField) {
        _uiState.update { state ->
            val nextOption = state.explorerSortOption.selectField(field)
            state.copy(
                explorerSortOption = nextOption,
                explorerItems = explorerRepo.sortItems(state.explorerItems, nextOption)
            )
        }
    }

    fun toggleExplorerGridView() {
        _uiState.update { it.copy(isExplorerGridView = !it.isExplorerGridView) }
    }

    fun toggleExplorerSelection(path: String) {
        _uiState.update { state ->
            val next = state.selectedExplorerPaths.toMutableSet()
            if (!next.add(path)) next.remove(path)
            state.copy(selectedExplorerPaths = next)
        }
    }

    fun clearExplorerSelection() {
        _uiState.update { it.copy(selectedExplorerPaths = emptySet()) }
    }

    fun createLocalFolder(name: String) {
        viewModelScope.launch {
            val currentDir = File(_uiState.value.currentDirectoryPath)
            val created = withContext(Dispatchers.IO) {
                explorerRepo.createFolder(currentDir, name)
            }
            if (created) {
                loadDirectory(currentDir)
                postMessage("Pasta \"$name\" criada")
            } else {
                postMessage("Não foi possível criar a pasta (já existe ou nome inválido)")
            }
        }
    }

    fun renameLocalFile(file: File, newName: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { explorerRepo.rename(file, newName) }
            if (ok) {
                loadDirectory(File(_uiState.value.currentDirectoryPath))
                postMessage("Renomeado para \"$newName\"")
            } else {
                postMessage("Não foi possível renomear")
            }
        }
    }

    fun deleteLocalFile(file: File) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { explorerRepo.deleteRecursively(file) }
            if (ok) {
                loadDirectory(File(_uiState.value.currentDirectoryPath))
                postMessage("\"${file.name}\" excluído")
            } else {
                postMessage("Falha ao excluir \"${file.name}\"")
            }
        }
    }

    // ---------- Auth Actions ----------

    fun setupPin(pin: String, enableBiometric: Boolean) {
        runCatching {
            authManager.setupPin(pin)
            authManager.setBiometricEnabled(enableBiometric)
        }.onSuccess {
            _uiState.update {
                it.copy(
                    isPinConfigured = true,
                    isBiometricEnabled = enableBiometric,
                    isVaultUnlocked = true,
                    authError = null,
                    lockoutRemainingSeconds = 0L
                )
            }
            loadVaultDirectory(null)
            postMessage("Cofre configurado com sucesso")
        }.onFailure { err ->
            _uiState.update { it.copy(authError = err.message ?: "PIN inválido") }
        }
    }

    fun verifyPin(pin: String) {
        when (val result = authManager.verifyPin(pin)) {
            is PinVerificationResult.Success -> {
                unlockVaultInternal()
            }
            is PinVerificationResult.WrongPin -> {
                _uiState.update {
                    it.copy(
                        authError = "PIN/senha incorreto. Restam ${result.attemptsRemaining} tentativa(s).",
                        lockoutRemainingSeconds = 0L
                    )
                }
            }
            is PinVerificationResult.LockedOut -> {
                _uiState.update {
                    it.copy(
                        authError = "Muitas tentativas. Aguarde ${result.remainingSeconds}s.",
                        lockoutRemainingSeconds = result.remainingSeconds
                    )
                }
            }
        }
    }

    fun onBiometricAuthenticated() {
        unlockVaultInternal()
    }

    fun onBiometricError(message: String) {
        _uiState.update { it.copy(authError = message) }
    }

    private fun unlockVaultInternal() {
        _uiState.update {
            it.copy(
                isVaultUnlocked = true,
                authError = null,
                lockoutRemainingSeconds = 0L
            )
        }
        loadVaultDirectory(_uiState.value.currentVaultParentId)
    }

    fun lockVault(switchToExplorer: Boolean = false) {
        autoLockController.reset()
        sessionBridge.clearSessionBlocking()
        thumbnailLoader.clearVaultCache()
        _uiState.update { state ->
            state.copy(
                isVaultUnlocked = false,
                vaultPathStack = emptyList(),
                vaultItems = emptyList(),
                vaultSearchQuery = "",
                selectedVaultIds = emptySet(),
                clipboard = if (state.clipboard?.source == ClipboardSource.VAULT) null else state.clipboard,
                previewEntry = null,
                previewSiblings = emptyList(),
                authError = null,
                activeTab = if (switchToExplorer) AppTab.EXPLORER else state.activeTab
            )
        }
    }

    fun beginExternalVaultAction() {
        autoLockController.beginExternalAction()
    }

    fun cancelExternalVaultAction() {
        autoLockController.cancelExternalAction()
    }

    fun onAppBackgrounded() {
        val state = _uiState.value
        if (autoLockController.shouldLockOnBackground(state.isVaultUnlocked, state.isAutoLockEnabled)) {
            lockVault(switchToExplorer = false)
        }
    }

    fun onAppForegrounded() {
        val state = _uiState.value
        if (autoLockController.shouldLockOnForeground(state.isVaultUnlocked, state.isAutoLockEnabled)) {
            lockVault(switchToExplorer = false)
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        authManager.setBiometricEnabled(enabled)
        _uiState.update { it.copy(isBiometricEnabled = enabled) }
    }

    fun setAutoLockEnabled(enabled: Boolean) {
        authManager.setAutoLockOnBackground(enabled)
        _uiState.update { it.copy(isAutoLockEnabled = enabled) }
    }

    fun changePin(currentPin: String, newPin: String): String? {
        if (newPin.length < AuthManager.MIN_SECRET_LENGTH) {
            return "A nova senha deve ter pelo menos ${AuthManager.MIN_SECRET_LENGTH} caracteres."
        }
        val ok = authManager.changePin(currentPin, newPin)
        return if (ok) {
            postMessage("PIN/senha atualizado com sucesso")
            null
        } else {
            "PIN/senha atual incorreto."
        }
    }

    // ---------- Vault Actions ----------

    fun hideFilesIntoVault(files: List<File>, targetVaultParentId: String? = null) {
        if (files.isEmpty()) return
        if (!authManager.isPinConfigured()) {
            _uiState.update {
                it.copy(
                    activeTab = AppTab.VAULT,
                    snackbarMessage = "Defina seu PIN/senha primeiro para proteger as pastas ocultas."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busyTitle = "Ocultando e criptografando (AES-256)...",
                    busyProgress = VaultOperationProgress(0, files.size, files.first().name)
                )
            }
            var totalHiddenFiles = 0
            var totalHiddenFolders = 0
            var errorText: String? = null

            for (file in files) {
                runCatching {
                    vaultRepo.hideSource(
                        source = file,
                        targetVaultParentId = targetVaultParentId
                    ) { progress ->
                        _uiState.update { it.copy(busyProgress = progress) }
                    }
                }.onSuccess { result ->
                    totalHiddenFiles += result.hiddenFiles
                    totalHiddenFolders += result.hiddenFolders
                }.onFailure { err ->
                    errorText = err.message ?: "Erro ao ocultar ${file.name}"
                }
            }

            _uiState.update {
                it.copy(
                    busyTitle = null,
                    busyProgress = null,
                    selectedExplorerPaths = emptySet()
                )
            }
            loadDirectory(File(_uiState.value.currentDirectoryPath))
            refreshVaultStats()
            if (_uiState.value.isVaultUnlocked) {
                loadVaultDirectory(_uiState.value.currentVaultParentId)
            }

            if (errorText != null) {
                postMessage(errorText!!)
            } else {
                val summary = buildString {
                    append("Ocultado no Cofre: ")
                    if (totalHiddenFolders > 0) append("$totalHiddenFolders pasta(s)")
                    if (totalHiddenFolders > 0 && totalHiddenFiles > 0) append(" e ")
                    if (totalHiddenFiles > 0) append("$totalHiddenFiles arquivo(s)")
                    append(". Removido do Google Fotos e da Galeria.")
                }
                postMessage(summary)
            }
        }
    }

    fun loadVaultDirectory(parentId: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingVault = true) }
            val sortOption = _uiState.value.vaultSortOption
            val items = vaultRepo.listChildren(parentId, sortOption)
            val counts = vaultRepo.getDirectChildCountMap()
            val stats = vaultRepo.getStats()
            _uiState.update {
                it.copy(
                    vaultItems = items,
                    vaultChildCounts = counts,
                    vaultStats = stats,
                    isLoadingVault = false
                )
            }
        }
    }

    fun openVaultFolder(folder: VaultEntry) {
        if (!folder.isDirectory) return
        val nextStack = _uiState.value.vaultPathStack + folder
        _uiState.update {
            it.copy(
                vaultPathStack = nextStack,
                vaultSearchQuery = "",
                selectedVaultIds = emptySet()
            )
        }
        loadVaultDirectory(folder.id)
    }

    fun navigateVaultUp(): Boolean {
        val stack = _uiState.value.vaultPathStack
        if (stack.isEmpty()) return false
        val nextStack = stack.dropLast(1)
        _uiState.update {
            it.copy(
                vaultPathStack = nextStack,
                vaultSearchQuery = "",
                selectedVaultIds = emptySet()
            )
        }
        loadVaultDirectory(nextStack.lastOrNull()?.id)
        return true
    }

    fun navigateVaultToStackIndex(index: Int) {
        val nextStack = if (index < 0) emptyList() else _uiState.value.vaultPathStack.take(index + 1)
        _uiState.update {
            it.copy(
                vaultPathStack = nextStack,
                vaultSearchQuery = "",
                selectedVaultIds = emptySet()
            )
        }
        loadVaultDirectory(nextStack.lastOrNull()?.id)
    }

    fun toggleVaultSelection(entryId: String) {
        _uiState.update { state ->
            val next = state.selectedVaultIds.toMutableSet()
            if (!next.add(entryId)) next.remove(entryId)
            state.copy(selectedVaultIds = next)
        }
    }

    fun clearVaultSelection() {
        _uiState.update { it.copy(selectedVaultIds = emptySet()) }
    }

    fun setVaultSearchQuery(query: String) {
        _uiState.update { it.copy(vaultSearchQuery = query) }
    }

    fun selectVaultSortField(field: SortField) {
        _uiState.update { state ->
            val nextOption = state.vaultSortOption.selectField(field)
            state.copy(
                vaultSortOption = nextOption,
                vaultItems = vaultRepo.sortEntries(state.vaultItems, nextOption)
            )
        }
    }

    fun toggleVaultGridView() {
        _uiState.update { it.copy(isVaultGridView = !it.isVaultGridView) }
    }

    fun createVaultFolder(name: String) {
        viewModelScope.launch {
            runCatching {
                vaultRepo.createVaultFolder(name, _uiState.value.currentVaultParentId)
            }.onSuccess {
                loadVaultDirectory(_uiState.value.currentVaultParentId)
                postMessage("Pasta oculta \"$name\" criada")
            }.onFailure { err ->
                postMessage(err.message ?: "Erro ao criar pasta")
            }
        }
    }

    fun renameVaultEntry(entry: VaultEntry, newName: String) {
        viewModelScope.launch {
            val ok = vaultRepo.renameEntry(entry.id, newName)
            if (ok) {
                loadVaultDirectory(_uiState.value.currentVaultParentId)
                postMessage("Renomeado para \"$newName\"")
            } else {
                postMessage("Nome inválido")
            }
        }
    }

    fun restoreVaultEntry(entry: VaultEntry) {
        restoreVaultEntries(listOf(entry))
    }

    fun restoreVaultEntries(entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busyTitle = "Desocultando e restaurando...",
                    busyProgress = VaultOperationProgress(0, entries.size, entries.first().name)
                )
            }
            val fallback = File(explorerRepo.getStorageRoot(), "Restaurados_Cofre")
            var lastDest = ""
            var errorMsg: String? = null
            var restoredCount = 0

            for (entry in entries) {
                runCatching {
                    vaultRepo.restoreEntry(entry.id, fallback) { progress ->
                        _uiState.update { it.copy(busyProgress = progress) }
                    }
                }.onSuccess { result ->
                    restoredCount++
                    lastDest = result.destinationPath
                }.onFailure { err ->
                    errorMsg = err.message ?: "Erro ao restaurar ${entry.name}"
                }
            }

            _uiState.update {
                it.copy(
                    busyTitle = null,
                    busyProgress = null,
                    selectedVaultIds = emptySet()
                )
            }
            loadVaultDirectory(_uiState.value.currentVaultParentId)
            loadDirectory(File(_uiState.value.currentDirectoryPath))

            when {
                errorMsg != null -> postMessage(errorMsg!!)
                restoredCount == 1 -> postMessage("Restaurado em $lastDest")
                else -> postMessage("$restoredCount item(ns) desocultados com sucesso")
            }
        }
    }

    fun deleteVaultEntryPermanently(entry: VaultEntry) {
        deleteVaultEntriesPermanently(listOf(entry))
    }

    fun deleteVaultEntriesPermanently(entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            var totalRemoved = 0
            for (entry in entries) {
                totalRemoved += vaultRepo.deletePermanently(entry.id)
                if (_uiState.value.previewEntry?.id == entry.id) {
                    closePreview()
                }
            }
            _uiState.update { it.copy(selectedVaultIds = emptySet()) }
            loadVaultDirectory(_uiState.value.currentVaultParentId)
            if (entries.size == 1) {
                postMessage("\"${entries.first().name}\" excluído permanentemente ($totalRemoved item(ns))")
            } else {
                postMessage("${entries.size} item(ns) excluídos permanentemente")
            }
        }
    }

    fun deleteLocalFiles(files: List<File>) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            val deletedPaths = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                files.forEach { file ->
                    if (explorerRepo.deleteRecursively(file)) {
                        deletedPaths += file.absolutePath
                    }
                }
                if (deletedPaths.isNotEmpty()) {
                    mediaCleaner.purgeHiddenPaths(deletedPaths)
                }
            }
            _uiState.update { it.copy(selectedExplorerPaths = emptySet()) }
            loadDirectory(File(_uiState.value.currentDirectoryPath))
            postMessage("${deletedPaths.size} item(ns) excluído(s)")
        }
    }

    // ---------- Clipboard: Copy, Cut & Paste (Explorer <-> Explorer, Vault <-> Vault, Explorer <-> Vault) ----------

    fun copyExplorerItems(files: List<File>) {
        if (files.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(
                    mode = ClipboardMode.COPY,
                    source = ClipboardSource.EXPLORER,
                    explorerPaths = files.map { f -> f.absolutePath },
                    itemLabels = files.map { f -> f.name }
                ),
                selectedExplorerPaths = emptySet()
            )
        }
        postMessage("${files.size} item(ns) copiado(s). Abra a pasta de destino e toque em Colar.")
    }

    fun cutExplorerItems(files: List<File>) {
        if (files.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(
                    mode = ClipboardMode.CUT,
                    source = ClipboardSource.EXPLORER,
                    explorerPaths = files.map { f -> f.absolutePath },
                    itemLabels = files.map { f -> f.name }
                ),
                selectedExplorerPaths = emptySet()
            )
        }
        postMessage("${files.size} item(ns) recortado(s). Abra a pasta de destino e toque em Colar.")
    }

    fun copyVaultEntries(entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(
                    mode = ClipboardMode.COPY,
                    source = ClipboardSource.VAULT,
                    vaultEntryIds = entries.map { e -> e.id },
                    itemLabels = entries.map { e -> e.name }
                ),
                selectedVaultIds = emptySet()
            )
        }
        postMessage("${entries.size} item(ns) copiado(s). Abra a pasta de destino e toque em Colar.")
    }

    fun cutVaultEntries(entries: List<VaultEntry>) {
        if (entries.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardState(
                    mode = ClipboardMode.CUT,
                    source = ClipboardSource.VAULT,
                    vaultEntryIds = entries.map { e -> e.id },
                    itemLabels = entries.map { e -> e.name }
                ),
                selectedVaultIds = emptySet()
            )
        }
        postMessage("${entries.size} item(ns) recortado(s). Abra a pasta de destino e toque em Colar.")
    }

    fun clearClipboard() {
        _uiState.update { it.copy(clipboard = null) }
    }

    fun pasteIntoCurrentExplorerDir() {
        val clip = _uiState.value.clipboard ?: return
        val destDir = File(_uiState.value.currentDirectoryPath)
        if (!destDir.exists()) destDir.mkdirs()

        viewModelScope.launch {
            val isCut = clip.mode == ClipboardMode.CUT
            _uiState.update {
                it.copy(
                    busyTitle = if (isCut) "Movendo para ${destDir.name}..." else "Copiando para ${destDir.name}...",
                    busyProgress = VaultOperationProgress(0, clip.count.coerceAtLeast(1), clip.itemLabels.firstOrNull().orEmpty())
                )
            }

            var successCount = 0
            var errorMsg: String? = null

            when (clip.source) {
                ClipboardSource.EXPLORER -> {
                    val createdPaths = mutableListOf<String>()
                    val removedPaths = mutableListOf<String>()
                    withContext(Dispatchers.IO) {
                        clip.explorerPaths.forEachIndexed { idx, path ->
                            val src = File(path)
                            _uiState.update {
                                it.copy(busyProgress = VaultOperationProgress(idx, clip.explorerPaths.size, src.name))
                            }
                            runCatching {
                                if (isCut) {
                                    val moved = explorerRepo.moveItem(src, destDir)
                                    if (moved.absolutePath != src.absolutePath) {
                                        removedPaths += src.absolutePath
                                        createdPaths += moved.absolutePath
                                    }
                                } else {
                                    val copied = explorerRepo.copyItem(src, destDir)
                                    createdPaths += copied.absolutePath
                                }
                            }.onSuccess {
                                successCount++
                            }.onFailure { err ->
                                errorMsg = err.message ?: "Erro ao transferir ${src.name}"
                            }
                        }
                        if (removedPaths.isNotEmpty()) mediaCleaner.purgeHiddenPaths(removedPaths)
                        if (createdPaths.isNotEmpty()) mediaCleaner.reindexRestoredPaths(createdPaths)
                    }
                }

                ClipboardSource.VAULT -> {
                    clip.vaultEntryIds.forEachIndexed { idx, entryId ->
                        runCatching {
                            vaultRepo.exportOrRestoreEntryToDirectory(
                                entryId = entryId,
                                targetDirectory = destDir,
                                keepInVault = !isCut
                            ) { progress ->
                                _uiState.update { it.copy(busyProgress = progress) }
                            }
                        }.onSuccess {
                            successCount++
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Erro ao transferir item ${idx + 1}"
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    busyTitle = null,
                    busyProgress = null,
                    clipboard = if (isCut && errorMsg == null) null else it.clipboard
                )
            }
            loadDirectory(destDir)
            refreshVaultStats()
            if (_uiState.value.isVaultUnlocked) {
                loadVaultDirectory(_uiState.value.currentVaultParentId)
            }

            if (errorMsg != null) {
                postMessage(errorMsg!!)
            } else {
                val verb = if (isCut) "movido(s)" else "copiado(s)"
                postMessage("$successCount item(ns) $verb para \"${destDir.name}\"")
            }
        }
    }

    fun pasteIntoCurrentVaultDir() {
        val clip = _uiState.value.clipboard ?: return
        val targetParentId = _uiState.value.currentVaultParentId
        val targetLabel = _uiState.value.vaultPathStack.lastOrNull()?.name ?: "Cofre"

        viewModelScope.launch {
            val isCut = clip.mode == ClipboardMode.CUT
            _uiState.update {
                it.copy(
                    busyTitle = if (isCut) "Movendo para $targetLabel..." else "Copiando para $targetLabel...",
                    busyProgress = VaultOperationProgress(0, clip.count.coerceAtLeast(1), clip.itemLabels.firstOrNull().orEmpty())
                )
            }

            var successCount = 0
            var errorMsg: String? = null

            when (clip.source) {
                ClipboardSource.VAULT -> {
                    runCatching {
                        if (isCut) {
                            vaultRepo.moveEntries(clip.vaultEntryIds, targetParentId)
                        } else {
                            vaultRepo.copyEntries(clip.vaultEntryIds, targetParentId) { progress ->
                                _uiState.update { it.copy(busyProgress = progress) }
                            }
                        }
                    }.onSuccess { count ->
                        successCount = count
                    }.onFailure { err ->
                        errorMsg = err.message ?: "Erro ao transferir itens no Cofre"
                    }
                }

                ClipboardSource.EXPLORER -> {
                    clip.explorerPaths.forEach { path ->
                        val src = File(path)
                        runCatching {
                            vaultRepo.hideSource(
                                source = src,
                                targetVaultParentId = targetParentId,
                                keepOriginal = !isCut
                            ) { progress ->
                                _uiState.update { it.copy(busyProgress = progress) }
                            }
                        }.onSuccess {
                            successCount++
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Erro ao criptografar ${src.name}"
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    busyTitle = null,
                    busyProgress = null,
                    clipboard = if (isCut && errorMsg == null) null else it.clipboard
                )
            }
            loadVaultDirectory(targetParentId)
            if (clip.source == ClipboardSource.EXPLORER) {
                loadDirectory(File(_uiState.value.currentDirectoryPath))
            }

            if (errorMsg != null) {
                postMessage(errorMsg!!)
            } else if (successCount == 0 && isCut && clip.source == ClipboardSource.VAULT) {
                postMessage("Os itens já estão nesta pasta.")
            } else {
                val verb = if (isCut) "movido(s)" else "copiado(s)"
                postMessage("$successCount item(ns) $verb para \"$targetLabel\"")
            }
        }
    }

    // ---------- Secure In-Memory Preview & External Share ----------

    fun openVaultPreview(entry: VaultEntry) {
        val supportedSiblings = _uiState.value.vaultItems.filter { item ->
            !item.isDirectory && MimeTypes.supportsInAppPreview(
                MimeTypes.resolveEffectiveMimeType(item.name, item.mimeType),
                item.name
            )
        }
        val siblings = if (supportedSiblings.any { it.id == entry.id }) {
            supportedSiblings
        } else {
            supportedSiblings + entry
        }
        _uiState.update {
            it.copy(
                previewEntry = entry,
                previewSiblings = siblings
            )
        }
    }

    fun closePreview() {
        _uiState.update { it.copy(previewEntry = null, previewSiblings = emptyList()) }
    }

    suspend fun readVaultBytesInMemory(entry: VaultEntry): ByteArray {
        return vaultRepo.readBytesInMemory(entry)
    }

    fun openVaultRandomAccess(entry: VaultEntry): VaultRandomAccessReader {
        return vaultRepo.openRandomAccess(entry)
    }

    fun prepareVaultFileForExternalUse(
        entry: VaultEntry,
        onReady: (file: File, effectiveMimeType: String) -> Unit
    ) {
        val effectiveMime = MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
        val isApk = MimeTypes.isApk(effectiveMime, entry.name)
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busyTitle = if (isApk) "Preparando instalador de ${entry.name}..." else "Abrindo ${entry.name}...",
                    busyProgress = null
                )
            }
            val result = runCatching {
                sessionBridge.stageEntry(entry) { dest ->
                    vaultRepo.decryptEntryToFile(entry, dest)
                }
            }
            _uiState.update { it.copy(busyTitle = null, busyProgress = null) }
            result.onSuccess { stagedFile ->
                onReady(stagedFile, effectiveMime)
            }.onFailure { err ->
                postMessage(err.message ?: "Não foi possível preparar \"${entry.name}\"")
            }
        }
    }

    fun prepareVaultEntriesForShare(
        entries: List<VaultEntry>,
        onReady: (files: List<Pair<File, String>>) -> Unit
    ) {
        val filesOnly = entries.filter { !it.isDirectory }
        if (filesOnly.isEmpty()) {
            postMessage("Selecione arquivos para compartilhar (pastas não podem ser compartilhadas diretamente).")
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busyTitle = "Preparando ${filesOnly.size} arquivo(s) para compartilhar...",
                    busyProgress = VaultOperationProgress(0, filesOnly.size, filesOnly.first().name)
                )
            }
            val staged = mutableListOf<Pair<File, String>>()
            var errorMsg: String? = null

            filesOnly.forEachIndexed { idx, entry ->
                _uiState.update {
                    it.copy(busyProgress = VaultOperationProgress(idx, filesOnly.size, entry.name))
                }
                val mime = MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
                runCatching {
                    sessionBridge.stageEntry(entry) { dest ->
                        vaultRepo.decryptEntryToFile(entry, dest)
                    }
                }.onSuccess { file ->
                    staged += file to mime
                }.onFailure { err ->
                    errorMsg = err.message ?: "Erro ao preparar ${entry.name}"
                }
            }

            _uiState.update {
                it.copy(
                    busyTitle = null,
                    busyProgress = null,
                    selectedVaultIds = emptySet()
                )
            }

            if (staged.isNotEmpty()) {
                onReady(staged)
            } else {
                postMessage(errorMsg ?: "Não foi possível preparar os arquivos para compartilhar.")
            }
        }
    }

    private fun refreshVaultStats() {
        viewModelScope.launch {
            val stats = vaultRepo.getStats()
            _uiState.update { it.copy(vaultStats = stats) }
        }
    }

    fun postMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    override fun onCleared() {
        thumbnailLoader.clearAllCaches()
        sessionBridge.clearSessionBlocking()
        super.onCleared()
    }
}
