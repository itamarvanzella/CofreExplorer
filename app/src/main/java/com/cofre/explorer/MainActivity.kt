package com.cofre.explorer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.cofre.explorer.explorer.LocalFileItem
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.security.BiometricHelper
import com.cofre.explorer.ui.AppTab
import com.cofre.explorer.ui.MainUiState
import com.cofre.explorer.ui.MainViewModel
import com.cofre.explorer.ui.screens.ExplorerScreen
import com.cofre.explorer.ui.screens.SecureVaultViewer
import com.cofre.explorer.ui.screens.VaultLockScreen
import com.cofre.explorer.ui.screens.VaultScreen
import com.cofre.explorer.ui.screens.VaultSettingsDialog
import com.cofre.explorer.ui.theme.CofreExplorerTheme
import com.cofre.explorer.ui.theme.VaultEmerald
import java.io.File

private data class PendingApkInstall(
    val file: File,
    val fromVault: Boolean
)

class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val activeGrantedUris = mutableSetOf<Uri>()
    private var pendingApkInstall: PendingApkInstall? = null

    private val legacyStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStoragePermissionState()
    }

    private val manageAllFilesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshStoragePermissionState()
    }

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val pending = pendingApkInstall
        pendingApkInstall = null
        if (pending == null) return@registerForActivityResult

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()) {
            if (pending.file.exists()) {
                launchApkInstaller(pending.file, pending.fromVault)
            } else {
                if (pending.fromVault) viewModel.cancelExternalVaultAction()
                viewModel.postMessage("O arquivo temporário expirou. Toque novamente para instalar.")
            }
        } else {
            if (pending.fromVault) viewModel.cancelExternalVaultAction()
            viewModel.postMessage("Ative \"Instalar apps desconhecidos\" para instalar APKs.")
        }
    }

    private val appLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            viewModel.onAppForegrounded()
        }

        override fun onStop(owner: LifecycleOwner) {
            viewModel.onAppBackgrounded()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)
        refreshStoragePermissionState()

        setContent {
            CofreExplorerTheme {
                val state by viewModel.uiState.collectAsState()

                // Toggle FLAG_SECURE dynamically so screenshots and Recents thumbnails
                // are blocked whenever the unlocked Vault or a hidden file is visible.
                LaunchedEffect(state.isSecureScreenActive) {
                    if (state.isSecureScreenActive) {
                        window.setFlags(
                            WindowManager.LayoutParams.FLAG_SECURE,
                            WindowManager.LayoutParams.FLAG_SECURE
                        )
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                // Immediately revoke temporary FileProvider grants when the Vault locks.
                LaunchedEffect(state.isVaultUnlocked) {
                    if (!state.isVaultUnlocked) {
                        revokeActiveGrantedUris()
                    }
                }

                // Always restore normal system bars and orientation when closing the media viewer.
                LaunchedEffect(state.previewEntry == null) {
                    if (state.previewEntry == null) {
                        applyViewerWindowMode(
                            edgeToEdge = false,
                            hideSystemBars = false,
                            keepScreenOn = false
                        )
                        setPreferredOrientation(null)
                    }
                }

                CofreExplorerApp(
                    state = state,
                    storageRootPath = Environment.getExternalStorageDirectory().absolutePath,
                    viewModel = viewModel,
                    onRequestStoragePermission = ::requestStoragePermission,
                    onOpenLocalFile = ::openLocalFileWithSystemApp,
                    onOpenVaultFileExternal = { entry ->
                        viewModel.prepareVaultFileForExternalUse(entry) { file, effectiveMime ->
                            launchExternalFile(
                                file = file,
                                mimeType = effectiveMime,
                                displayName = entry.name,
                                fromVault = true
                            )
                        }
                    },
                    onShareLocalFiles = ::shareLocalFiles,
                    onShareVaultEntries = { entries ->
                        viewModel.prepareVaultEntriesForShare(entries) { staged ->
                            shareFilesWithMime(staged, fromVault = true)
                        }
                    },
                    onViewerWindowModeChange = ::applyViewerWindowMode,
                    onSetPreferredOrientation = ::setPreferredOrientation,
                    onRequestBiometric = ::launchBiometricPrompt
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStoragePermissionState()
    }

    override fun onDestroy() {
        revokeActiveGrantedUris()
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appLifecycleObserver)
        super.onDestroy()
    }

    private fun revokeActiveGrantedUris() {
        activeGrantedUris.forEach { uri ->
            runCatching {
                revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        activeGrantedUris.clear()
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val read = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val write = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            read && write
        }
    }

    private fun refreshStoragePermissionState() {
        viewModel.updateStoragePermission(hasStoragePermission())
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            runCatching { manageAllFilesLauncher.launch(intent) }
                .onFailure { manageAllFilesLauncher.launch(fallback) }
        } else {
            legacyStoragePermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    private fun launchBiometricPrompt() {
        if (!BiometricHelper.canUseBiometrics(this)) {
            viewModel.onBiometricError("Biometria não configurada neste aparelho. Use seu PIN/senha.")
            return
        }
        BiometricHelper.authenticate(
            activity = this,
            onSuccess = { viewModel.onBiometricAuthenticated() },
            onUsePinFallback = { /* User prefers typing PIN/password */ },
            onError = { msg -> viewModel.onBiometricError(msg) }
        )
    }

    private fun openLocalFileWithSystemApp(item: LocalFileItem) {
        launchExternalFile(
            file = item.file,
            mimeType = item.mimeType,
            displayName = item.name,
            fromVault = false
        )
    }

    private fun launchApkInstaller(apkFile: File, fromVault: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            pendingApkInstall = PendingApkInstall(file = apkFile, fromVault = fromVault)
            if (fromVault) viewModel.beginExternalVaultAction()
            viewModel.postMessage("Autorize \"Instalar apps desconhecidos\" para continuar a instalação.")
            runCatching {
                val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:$packageName")
                }
                unknownSourcesLauncher.launch(settingsIntent)
            }.onFailure {
                pendingApkInstall = null
                if (fromVault) viewModel.cancelExternalVaultAction()
                viewModel.postMessage("Não foi possível abrir a permissão de instalação de APKs.")
            }
            return
        }

        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
        }.getOrElse {
            viewModel.postMessage("Erro ao preparar o arquivo APK para instalação.")
            return
        }

        if (fromVault) {
            activeGrantedUris += uri
            viewModel.beginExternalVaultAction()
        }

        val viewInstallIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MimeTypes.APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(apkFile.name, uri)
        }

        try {
            startActivity(viewInstallIntent)
        } catch (_: ActivityNotFoundException) {
            @Suppress("DEPRECATION")
            val fallbackInstallIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            }
            runCatching {
                startActivity(fallbackInstallIntent)
            }.onFailure {
                if (fromVault) viewModel.cancelExternalVaultAction()
                viewModel.postMessage("Nenhum instalador de APK encontrado neste aparelho.")
            }
        } catch (t: Throwable) {
            if (fromVault) viewModel.cancelExternalVaultAction()
            viewModel.postMessage(t.message ?: "Não foi possível iniciar o instalador de APK.")
        }
    }

    private fun launchExternalFile(
        file: File,
        mimeType: String,
        displayName: String,
        fromVault: Boolean
    ) {
        if (MimeTypes.isApk(mimeType, displayName)) {
            launchApkInstaller(file, fromVault)
            return
        }

        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        }.getOrElse {
            viewModel.postMessage("Erro ao preparar \"$displayName\" para abertura.")
            return
        }

        if (fromVault) {
            activeGrantedUris += uri
            viewModel.beginExternalVaultAction()
        }

        val launchMime = if (mimeType == MimeTypes.OCTET_STREAM || mimeType.isBlank()) "*/*" else mimeType

        fun buildChooser(targetMime: String): Intent {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, targetMime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newRawUri(displayName, uri)
            }
            return Intent.createChooser(viewIntent, "Abrir $displayName").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        try {
            startActivity(buildChooser(launchMime))
        } catch (_: ActivityNotFoundException) {
            if (launchMime != "*/*") {
                try {
                    startActivity(buildChooser("*/*"))
                } catch (_: ActivityNotFoundException) {
                    if (fromVault) viewModel.cancelExternalVaultAction()
                    viewModel.postMessage("Nenhum aplicativo encontrado para abrir \"$displayName\"")
                }
            } else {
                if (fromVault) viewModel.cancelExternalVaultAction()
                viewModel.postMessage("Nenhum aplicativo encontrado para abrir \"$displayName\"")
            }
        } catch (t: Throwable) {
            if (fromVault) viewModel.cancelExternalVaultAction()
            viewModel.postMessage(t.message ?: "Erro ao abrir \"$displayName\"")
        }
    }

    private fun applyViewerWindowMode(
        edgeToEdge: Boolean,
        hideSystemBars: Boolean,
        keepScreenOn: Boolean
    ) {
        WindowCompat.setDecorFitsSystemWindows(window, !edgeToEdge)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val params = window.attributes
            val targetCutout = if (edgeToEdge) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            }
            if (params.layoutInDisplayCutoutMode != targetCutout) {
                params.layoutInDisplayCutoutMode = targetCutout
                window.attributes = params
            }
        }
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        if (hideSystemBars) {
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun setPreferredOrientation(landscape: Boolean?) {
        requestedOrientation = when (landscape) {
            true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            false -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun shareLocalFiles(files: List<File>) {
        val regularFiles = files.filter { it.exists() && !it.isDirectory }
        if (regularFiles.isEmpty()) {
            viewModel.postMessage("Selecione arquivos para compartilhar (pastas não podem ser compartilhadas diretamente).")
            return
        }
        viewModel.clearExplorerSelection()
        val withMime = regularFiles.map { file -> file to MimeTypes.fromFileName(file.name) }
        shareFilesWithMime(withMime, fromVault = false)
    }

    private fun shareFilesWithMime(filesWithMime: List<Pair<File, String>>, fromVault: Boolean) {
        if (filesWithMime.isEmpty()) return

        val uris = ArrayList<Uri>(filesWithMime.size)
        val mimes = mutableListOf<String>()

        for ((file, mime) in filesWithMime) {
            val uri = runCatching {
                FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            }.getOrNull() ?: continue
            uris += uri
            mimes += if (mime == MimeTypes.OCTET_STREAM || mime.isBlank()) "*/*" else mime
        }

        if (uris.isEmpty()) {
            viewModel.postMessage("Não foi possível preparar os arquivos para compartilhar.")
            return
        }

        if (fromVault) {
            activeGrantedUris.addAll(uris)
            viewModel.beginExternalVaultAction()
        }

        val commonMime = computeCommonShareMimeType(mimes)
        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = commonMime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = ClipData.newRawUri(filesWithMime.first().first.name, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val clip = ClipData.newRawUri("Arquivos", uris.first()).apply {
                for (i in 1 until uris.size) {
                    addItem(ClipData.Item(uris[i]))
                }
            }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = commonMime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val title = if (uris.size == 1) {
            "Compartilhar ${filesWithMime.first().first.name}"
        } else {
            "Compartilhar ${uris.size} arquivos"
        }

        runCatching {
            val chooser = Intent.createChooser(shareIntent, title).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(chooser)
        }.onFailure {
            if (fromVault) viewModel.cancelExternalVaultAction()
            viewModel.postMessage("Nenhum aplicativo encontrado para compartilhar.")
        }
    }

    private fun computeCommonShareMimeType(mimes: List<String>): String {
        val distinct = mimes.distinct()
        if (distinct.size == 1) return distinct.first()
        val prefixes = distinct.map { it.substringBefore('/') }.distinct()
        return if (prefixes.size == 1 && prefixes.first() != "*") "${prefixes.first()}/*" else "*/*"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CofreExplorerApp(
    state: MainUiState,
    storageRootPath: String,
    viewModel: MainViewModel,
    onRequestStoragePermission: () -> Unit,
    onOpenLocalFile: (LocalFileItem) -> Unit,
    onOpenVaultFileExternal: (com.cofre.explorer.vault.VaultEntry) -> Unit,
    onShareLocalFiles: (List<File>) -> Unit,
    onShareVaultEntries: (List<com.cofre.explorer.vault.VaultEntry>) -> Unit,
    onViewerWindowModeChange: (edgeToEdge: Boolean, hideSystemBars: Boolean, keepScreenOn: Boolean) -> Unit,
    onSetPreferredOrientation: (Boolean?) -> Unit,
    onRequestBiometric: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettingsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    // Hardware back button handles preview -> selection -> subfolder -> root cleanly
    BackHandler(
        enabled = state.previewEntry != null ||
            (state.activeTab == AppTab.EXPLORER && state.selectedExplorerPaths.isNotEmpty()) ||
            (state.activeTab == AppTab.EXPLORER && state.currentDirectoryPath != storageRootPath) ||
            (state.activeTab == AppTab.VAULT && state.isVaultUnlocked && state.selectedVaultIds.isNotEmpty()) ||
            (state.activeTab == AppTab.VAULT && state.isVaultUnlocked && state.vaultPathStack.isNotEmpty())
    ) {
        when {
            state.previewEntry != null -> viewModel.closePreview()
            state.activeTab == AppTab.EXPLORER && state.selectedExplorerPaths.isNotEmpty() ->
                viewModel.clearExplorerSelection()
            state.activeTab == AppTab.EXPLORER -> viewModel.navigateExplorerUp()
            state.activeTab == AppTab.VAULT && state.selectedVaultIds.isNotEmpty() ->
                viewModel.clearVaultSelection()
            state.activeTab == AppTab.VAULT -> viewModel.navigateVaultUp()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (state.activeTab == AppTab.VAULT) Icons.Default.Shield else Icons.Default.Folder,
                                contentDescription = null,
                                tint = if (state.activeTab == AppTab.VAULT) VaultEmerald else MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (state.activeTab == AppTab.VAULT) "Cofre Privado" else "Cofre Explorer",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    actions = {
                        // Direct 1-tap Vault toggle button in the top bar for effortless access
                        IconButton(
                            onClick = {
                                if (state.activeTab == AppTab.VAULT && state.isVaultUnlocked) {
                                    viewModel.lockVault(switchToExplorer = true)
                                } else {
                                    viewModel.selectTab(AppTab.VAULT)
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (state.isVaultUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = if (state.isVaultUnlocked) "Trancar Cofre" else "Abrir Cofre",
                                tint = VaultEmerald
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = state.activeTab == AppTab.EXPLORER,
                        onClick = { viewModel.selectTab(AppTab.EXPLORER) },
                        icon = { Icon(Icons.Default.Folder, contentDescription = "Explorador") },
                        label = { Text("Explorador") }
                    )
                    NavigationBarItem(
                        selected = state.activeTab == AppTab.VAULT,
                        onClick = { viewModel.selectTab(AppTab.VAULT) },
                        icon = {
                            Icon(
                                imageVector = if (state.isVaultUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = "Cofre",
                                tint = if (state.activeTab == AppTab.VAULT) VaultEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        label = { Text("Cofre") }
                    )
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (state.activeTab) {
                    AppTab.EXPLORER -> {
                        ExplorerScreen(
                            state = state,
                            storageRootPath = storageRootPath,
                            thumbnailLoader = viewModel.thumbnailLoader,
                            onRequestPermission = onRequestStoragePermission,
                            onOpenDirectory = viewModel::loadDirectory,
                            onOpenLocalFile = onOpenLocalFile,
                            onHideItems = { files -> viewModel.hideFilesIntoVault(files) },
                            onCopyFiles = viewModel::copyExplorerItems,
                            onCutFiles = viewModel::cutExplorerItems,
                            onShareFiles = onShareLocalFiles,
                            onPasteHere = viewModel::pasteIntoCurrentExplorerDir,
                            onClearClipboard = viewModel::clearClipboard,
                            onSearchChange = viewModel::setExplorerSearchQuery,
                            onSelectSortField = viewModel::selectExplorerSortField,
                            onToggleGridView = viewModel::toggleExplorerGridView,
                            onToggleSelection = viewModel::toggleExplorerSelection,
                            onClearSelection = viewModel::clearExplorerSelection,
                            onCreateFolder = viewModel::createLocalFolder,
                            onRenameFile = viewModel::renameLocalFile,
                            onDeleteFiles = viewModel::deleteLocalFiles,
                            onQuickOpenVault = { viewModel.selectTab(AppTab.VAULT) }
                        )
                    }

                    AppTab.VAULT -> {
                        if (!state.isVaultUnlocked) {
                            VaultLockScreen(
                                state = state,
                                onSetupPin = viewModel::setupPin,
                                onVerifyPin = viewModel::verifyPin,
                                onRequestBiometric = onRequestBiometric
                            )
                        } else {
                            VaultScreen(
                                state = state,
                                thumbnailLoader = viewModel.thumbnailLoader,
                                onOpenFolder = viewModel::openVaultFolder,
                                onOpenFilePreview = viewModel::openVaultPreview,
                                onOpenFileExternally = onOpenVaultFileExternal,
                                onCopyEntries = viewModel::copyVaultEntries,
                                onCutEntries = viewModel::cutVaultEntries,
                                onShareEntries = onShareVaultEntries,
                                onPasteHere = viewModel::pasteIntoCurrentVaultDir,
                                onClearClipboard = viewModel::clearClipboard,
                                onToggleSelection = viewModel::toggleVaultSelection,
                                onClearSelection = viewModel::clearVaultSelection,
                                onNavigateStackIndex = viewModel::navigateVaultToStackIndex,
                                onSearchChange = viewModel::setVaultSearchQuery,
                                onSelectSortField = viewModel::selectVaultSortField,
                                onToggleGridView = viewModel::toggleVaultGridView,
                                onCreateVaultFolder = viewModel::createVaultFolder,
                                onRenameEntry = viewModel::renameVaultEntry,
                                onRestoreEntries = viewModel::restoreVaultEntries,
                                onDeletePermanently = viewModel::deleteVaultEntriesPermanently,
                                onLockNow = { viewModel.lockVault(switchToExplorer = false) },
                                onOpenSettings = { showSettingsDialog = true }
                            )
                        }
                    }
                }
            }
        }

        // Full-screen in-memory secure media viewer overlay
        state.previewEntry?.let { entry ->
            SecureVaultViewer(
                entry = entry,
                siblings = state.previewSiblings,
                readBytesInMemory = viewModel::readVaultBytesInMemory,
                openRandomAccess = viewModel::openVaultRandomAccess,
                onSelectEntry = viewModel::openVaultPreview,
                onOpenExternal = onOpenVaultFileExternal,
                onShare = { onShareVaultEntries(listOf(it)) },
                onWindowModeChange = onViewerWindowModeChange,
                onSetPreferredOrientation = onSetPreferredOrientation,
                onRestore = {
                    viewModel.closePreview()
                    viewModel.restoreVaultEntry(it)
                },
                onClose = viewModel::closePreview
            )
        }

        // Busy encryption / decryption progress overlay
        state.busyTitle?.let { title ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val progress = state.busyProgress
                        if (progress != null && progress.totalFiles > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (progress.processedFiles.toFloat() / progress.totalFiles.toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                color = VaultEmerald
                            )
                            Text(
                                text = "${progress.processedFiles}/${progress.totalFiles} • ${progress.currentName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = VaultEmerald
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                }
            }
        }

        if (showSettingsDialog) {
            VaultSettingsDialog(
                state = state,
                onDismiss = { showSettingsDialog = false },
                onToggleBiometric = viewModel::setBiometricEnabled,
                onToggleAutoLock = viewModel::setAutoLockEnabled,
                onChangePin = viewModel::changePin
            )
        }
    }
}
