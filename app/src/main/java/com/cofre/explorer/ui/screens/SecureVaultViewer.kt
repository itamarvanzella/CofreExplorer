package com.cofre.explorer.ui.screens

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cofre.explorer.R
import com.cofre.explorer.explorer.Formatters
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.security.VaultRandomAccessReader
import com.cofre.explorer.ui.theme.VaultEmerald
import com.cofre.explorer.vault.VaultEntry
import com.cofre.explorer.vault.VaultExoDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import kotlin.math.abs

private const val MAX_IMAGE_DIMENSION_PX = 2048
private const val CONTROLS_AUTO_HIDE_MS = 3_000L
private const val BRIEF_SEEK_BAR_MS = 1_200L

object VideoSwipeSeekMath {
    const val MAX_FULL_WIDTH_SPAN_MS = 120_000L

    /**
     * Converts horizontal finger drag distance on the video surface into a clamped seek position.
     * Full-width drag spans the full video length for clips under 2 minutes, or up to 2 minutes
     * for longer videos, keeping both short clips and long movies smooth and predictable.
     */
    fun computeTargetPositionMs(
        startPositionMs: Long,
        durationMs: Long,
        dragDeltaPx: Float,
        viewportWidthPx: Float
    ): Long {
        if (durationMs <= 0L || viewportWidthPx <= 0f) return startPositionMs.coerceAtLeast(0L)
        val fullWidthSpanMs = minOf(durationMs, MAX_FULL_WIDTH_SPAN_MS)
        val deltaMs = ((dragDeltaPx / viewportWidthPx) * fullWidthSpanMs).toLong()
        return (startPositionMs + deltaMs).coerceIn(0L, durationMs)
    }

    fun formatTimeMs(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatSignedDeltaMs(deltaMs: Long): String {
        val sign = if (deltaMs >= 0L) "+" else "-"
        return "$sign${formatTimeMs(abs(deltaMs))}"
    }
}

@Composable
fun SecureVaultViewer(
    entry: VaultEntry,
    siblings: List<VaultEntry>,
    readBytesInMemory: suspend (VaultEntry) -> ByteArray,
    openRandomAccess: (VaultEntry) -> VaultRandomAccessReader,
    onSelectEntry: (VaultEntry) -> Unit,
    onOpenExternal: (VaultEntry) -> Unit,
    onShare: (VaultEntry) -> Unit,
    onWindowModeChange: (edgeToEdge: Boolean, hideSystemBars: Boolean, keepScreenOn: Boolean) -> Unit,
    onSetPreferredOrientation: (Boolean?) -> Unit,
    onRestore: (VaultEntry) -> Unit,
    onClose: () -> Unit
) {
    val currentIndex = remember(entry.id, siblings) { siblings.indexOfFirst { it.id == entry.id } }
    val hasPrev = currentIndex > 0
    val hasNext = currentIndex in 0 until siblings.lastIndex
    val onPrev: () -> Unit = { if (hasPrev) onSelectEntry(siblings[currentIndex - 1]) }
    val onNext: () -> Unit = { if (hasNext) onSelectEntry(siblings[currentIndex + 1]) }

    val effectiveMime = remember(entry.id, entry.name, entry.mimeType) {
        MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
    }
    val isVideo = MimeTypes.isVideo(effectiveMime)
    val isAudio = MimeTypes.isAudio(effectiveMime)
    val isImage = MimeTypes.isImage(effectiveMime)
    val isText = MimeTypes.isText(effectiveMime)
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Restore window bars and orientation cleanly whenever SecureVaultViewer leaves composition.
    DisposableEffect(Unit) {
        onDispose {
            onWindowModeChange(false, false, false)
            onSetPreferredOrientation(null)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black
    ) {
        when {
            isVideo -> {
                FullscreenVideoViewer(
                    entry = entry,
                    effectiveMimeType = effectiveMime,
                    isLandscape = isLandscape,
                    hasPrev = hasPrev,
                    hasNext = hasNext,
                    onPrev = onPrev,
                    onNext = onNext,
                    openRandomAccess = openRandomAccess,
                    onOpenExternal = { onOpenExternal(entry) },
                    onShare = { onShare(entry) },
                    onRestore = { onRestore(entry) },
                    onClose = onClose,
                    onWindowModeChange = onWindowModeChange,
                    onSetPreferredOrientation = onSetPreferredOrientation
                )
            }

            isAudio -> {
                LaunchedEffect(Unit) {
                    onWindowModeChange(false, false, true)
                }
                AudioVaultViewer(
                    entry = entry,
                    effectiveMimeType = effectiveMime,
                    hasPrev = hasPrev,
                    hasNext = hasNext,
                    onPrev = onPrev,
                    onNext = onNext,
                    openRandomAccess = openRandomAccess,
                    onOpenExternal = { onOpenExternal(entry) },
                    onShare = { onShare(entry) },
                    onRestore = { onRestore(entry) },
                    onClose = onClose
                )
            }

            isImage -> {
                ImageVaultViewer(
                    entry = entry,
                    isLandscape = isLandscape,
                    hasPrev = hasPrev,
                    hasNext = hasNext,
                    onPrev = onPrev,
                    onNext = onNext,
                    readBytesInMemory = readBytesInMemory,
                    onOpenExternal = { onOpenExternal(entry) },
                    onShare = { onShare(entry) },
                    onRestore = { onRestore(entry) },
                    onClose = onClose,
                    onWindowModeChange = onWindowModeChange
                )
            }

            else -> {
                LaunchedEffect(Unit) {
                    onWindowModeChange(false, false, false)
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF060A14))
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    ViewerTopBar(
                        title = entry.name,
                        subtitle = "Cofre seguro • ${Formatters.formatSize(entry.sizeBytes)}",
                        onClose = onClose,
                        onShare = { onShare(entry) },
                        onOpenExternal = { onOpenExternal(entry) },
                        onRestore = { onRestore(entry) },
                        modifier = Modifier.background(Color(0xCC0F172A))
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isText) {
                            EncryptedTextPreview(
                                entry = entry,
                                readBytesInMemory = readBytesInMemory,
                                onOpenExternal = { onOpenExternal(entry) }
                            )
                        } else {
                            UnsupportedPreviewCard(
                                entry = entry,
                                effectiveMimeType = effectiveMime,
                                onOpenExternal = { onOpenExternal(entry) },
                                onRestore = { onRestore(entry) }
                            )
                        }
                        if (hasPrev) {
                            SideNavArrow(
                                isPrevious = true,
                                onClick = onPrev,
                                modifier = Modifier.align(Alignment.CenterStart)
                            )
                        }
                        if (hasNext) {
                            SideNavArrow(
                                isPrevious = false,
                                onClick = onNext,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerTopBar(
    title: String,
    subtitle: String,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Fechar",
                tint = Color.White
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = VaultEmerald,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onShare) {
            Icon(
                imageVector = Icons.Default.Share,
                contentDescription = "Compartilhar",
                tint = Color.White
            )
        }
        IconButton(onClick = onOpenExternal) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Abrir com outro app",
                tint = Color.White
            )
        }
        IconButton(onClick = onRestore) {
            Icon(
                imageVector = Icons.Default.Visibility,
                contentDescription = "Desocultar",
                tint = Color.White
            )
        }
    }
}

@Composable
private fun SideNavArrow(
    isPrevious: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .padding(8.dp)
            .clip(CircleShape)
            .background(Color(0x88000000))
    ) {
        Icon(
            imageVector = if (isPrevious) {
                Icons.AutoMirrored.Filled.KeyboardArrowLeft
            } else {
                Icons.AutoMirrored.Filled.KeyboardArrowRight
            },
            contentDescription = if (isPrevious) "Anterior" else "Próximo",
            tint = Color.White
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenVideoViewer(
    entry: VaultEntry,
    effectiveMimeType: String,
    isLandscape: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    openRandomAccess: (VaultEntry) -> VaultRandomAccessReader,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    onWindowModeChange: (edgeToEdge: Boolean, hideSystemBars: Boolean, keepScreenOn: Boolean) -> Unit,
    onSetPreferredOrientation: (Boolean?) -> Unit
) {
    val context = LocalContext.current

    var controlsVisible by remember(entry.id) { mutableStateOf(!isLandscape) }
    var interactionTick by remember(entry.id) { mutableLongStateOf(0L) }
    var isZoomFill by remember { mutableStateOf(false) }

    var errorMsg by remember(entry.id) { mutableStateOf<String?>(null) }
    var isPlaying by remember(entry.id) { mutableStateOf(true) }
    var isBuffering by remember(entry.id) { mutableStateOf(true) }
    var playbackEnded by remember(entry.id) { mutableStateOf(false) }
    var playbackPositionMs by remember(entry.id) { mutableLongStateOf(0L) }
    var durationMs by remember(entry.id) { mutableLongStateOf(0L) }

    // Inline bottom-bar scrubbing state (NO center popup!)
    var isDraggingSeek by remember(entry.id) { mutableStateOf(false) }
    var isSliderDragging by remember(entry.id) { mutableStateOf(false) }
    var scrubPositionMs by remember(entry.id) { mutableLongStateOf(0L) }
    var scrubDeltaMs by remember(entry.id) { mutableLongStateOf(0L) }
    var briefDeltaMs by remember(entry.id) { mutableStateOf<Long?>(null) }
    var showBarBriefly by remember(entry.id) { mutableStateOf(false) }
    var showBarBrieflyTick by remember(entry.id) { mutableLongStateOf(0L) }

    // Automatically hide controls & title when rotating into landscape for true fullscreen video.
    LaunchedEffect(isLandscape) {
        if (isLandscape) {
            controlsVisible = false
        }
    }

    // Keep decorFitsSystemWindows=false stably while video viewer is open to prevent layout jitter.
    LaunchedEffect(isLandscape, controlsVisible) {
        onWindowModeChange(
            true,
            isLandscape || !controlsVisible,
            true
        )
    }

    // Auto-hide controls after 3s of playback without interaction.
    LaunchedEffect(controlsVisible, isPlaying, playbackEnded, isDraggingSeek, isSliderDragging, interactionTick) {
        if (controlsVisible && isPlaying && !playbackEnded && !isDraggingSeek && !isSliderDragging) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    // Hide the brief bottom seek bar ~1.2s after drag end or double-tap ±10s.
    LaunchedEffect(showBarBrieflyTick) {
        if (showBarBrieflyTick > 0L) {
            showBarBriefly = true
            delay(BRIEF_SEEK_BAR_MS)
            showBarBriefly = false
            briefDeltaMs = null
        }
    }

    val exoPlayer = remember(entry.id) {
        ExoPlayer.Builder(context).build().apply {
            val dataSourceFactory = DataSource.Factory {
                VaultExoDataSource { openRandomAccess(entry) }
            }
            val uri = Uri.parse("vault://entry/${entry.id}/${Uri.encode(entry.name)}")
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .setMimeType(effectiveMimeType)
                .build()
            val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItem)
            setMediaSource(mediaSource)
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                playbackEnded = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                if (playbackEnded) {
                    controlsVisible = true
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorMsg = "Este formato ou codec não pôde ser reproduzido no player interno (${error.errorCodeName})."
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.stop() }
            runCatching { exoPlayer.release() }
        }
    }

    // Periodically sync playback position while active and not scrubbing.
    LaunchedEffect(exoPlayer, isDraggingSeek, isSliderDragging) {
        while (true) {
            if (!isDraggingSeek && !isSliderDragging) {
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                if (dur > 0L) durationMs = dur
                playbackPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            delay(200L)
        }
    }

    if (errorMsg != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            ViewerTopBar(
                title = entry.name,
                subtitle = Formatters.formatSize(entry.sizeBytes),
                onClose = onClose,
                onShare = onShare,
                onOpenExternal = onOpenExternal,
                onRestore = onRestore,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .background(Color(0xCC0F172A))
            )
            PreviewFallbackColumn(
                message = errorMsg!!,
                actionLabel = "Abrir com outro player",
                onAction = onOpenExternal,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        return
    }

    val displayedPosMs = when {
        isDraggingSeek || isSliderDragging -> scrubPositionMs
        else -> playbackPositionMs
    }.coerceIn(0L, durationMs.coerceAtLeast(0L))
    val safeDurationMs = durationMs.coerceAtLeast(1L)
    val showBottomBar = controlsVisible || isDraggingSeek || isSliderDragging || showBarBriefly
    val showCenterAndTop = controlsVisible && !isDraggingSeek

    // Z-ORDER: 1) Video surface -> 2) Gesture layer -> 3) Buffering spinner -> 4) Top bar -> 5) Center transport -> 6) Bottom bar
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Pure video surface (no XML controller)
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.view_vault_player, null, false) as PlayerView).apply {
                    player = exoPlayer
                    resizeMode = if (isZoomFill) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                val targetMode = if (isZoomFill) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                if (view.resizeMode != targetMode) {
                    view.resizeMode = targetMode
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Full-screen gesture capture layer (beneath Compose controls so buttons always work!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(entry.id, exoPlayer) {
                    detectTapGestures(
                        onTap = {
                            controlsVisible = !controlsVisible
                            if (controlsVisible) interactionTick++
                        },
                        onDoubleTap = { tapOffset ->
                            val dur = exoPlayer.duration.coerceAtLeast(0L)
                            if (dur > 0L) {
                                val delta = if (tapOffset.x >= size.width / 2f) 10_000L else -10_000L
                                val nextPos = (exoPlayer.currentPosition + delta).coerceIn(0L, dur)
                                exoPlayer.seekTo(nextPos)
                                durationMs = dur
                                playbackPositionMs = nextPos
                                briefDeltaMs = delta
                                showBarBrieflyTick++
                            }
                        }
                    )
                }
                .pointerInput(entry.id, exoPlayer) {
                    var dragStartPosMs = 0L
                    var totalDragPx = 0f
                    var wasPlaying = false
                    var lastLiveSeekAt = 0L

                    detectHorizontalDragGestures(
                        onDragStart = {
                            val dur = exoPlayer.duration.coerceAtLeast(0L)
                            if (dur <= 0L) return@detectHorizontalDragGestures
                            dragStartPosMs = exoPlayer.currentPosition.coerceIn(0L, dur)
                            durationMs = dur
                            scrubPositionMs = dragStartPosMs
                            scrubDeltaMs = 0L
                            briefDeltaMs = null
                            totalDragPx = 0f
                            wasPlaying = exoPlayer.isPlaying
                            lastLiveSeekAt = 0L
                            isDraggingSeek = true
                            if (wasPlaying) exoPlayer.pause()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!isDraggingSeek || durationMs <= 0L) return@detectHorizontalDragGestures
                            change.consume()
                            totalDragPx += dragAmount
                            val target = VideoSwipeSeekMath.computeTargetPositionMs(
                                startPositionMs = dragStartPosMs,
                                durationMs = durationMs,
                                dragDeltaPx = totalDragPx,
                                viewportWidthPx = size.width.toFloat()
                            )
                            scrubPositionMs = target
                            scrubDeltaMs = target - dragStartPosMs

                            val now = System.currentTimeMillis()
                            if (now - lastLiveSeekAt >= 80L) {
                                exoPlayer.seekTo(target)
                                lastLiveSeekAt = now
                            }
                        },
                        onDragEnd = {
                            if (!isDraggingSeek) return@detectHorizontalDragGestures
                            exoPlayer.seekTo(scrubPositionMs)
                            playbackPositionMs = scrubPositionMs
                            briefDeltaMs = scrubDeltaMs
                            if (wasPlaying) exoPlayer.play()
                            isDraggingSeek = false
                            if (!controlsVisible) {
                                showBarBrieflyTick++
                            } else {
                                interactionTick++
                            }
                        },
                        onDragCancel = {
                            if (!isDraggingSeek) return@detectHorizontalDragGestures
                            if (wasPlaying) exoPlayer.play()
                            isDraggingSeek = false
                            briefDeltaMs = null
                        }
                    )
                }
        )

        // 3. Discreet buffering indicator
        if (isBuffering && !isDraggingSeek) {
            CircularProgressIndicator(
                color = VaultEmerald,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 4. Top Bar Overlay (hidden automatically in landscape / while playing / while dragging seek)
        if (showCenterAndTop) {
            ViewerTopBar(
                title = entry.name,
                subtitle = "Arraste o dedo para avançar/voltar • ${Formatters.formatSize(entry.sizeBytes)}",
                onClose = onClose,
                onShare = onShare,
                onOpenExternal = onOpenExternal,
                onRestore = onRestore,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xD9000000), Color.Transparent)
                        )
                    )
                    .let { mod ->
                        if (isLandscape) mod.displayCutoutPadding() else mod.statusBarsPadding()
                    }
            )
        }

        // 5. Unified Center Transport Buttons (ABOVE gesture layer — never swallowed!)
        if (showCenterAndTop) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        interactionTick++
                        if (hasPrev) {
                            onPrev()
                        } else if (playbackPositionMs > 3_000L) {
                            exoPlayer.seekTo(0L)
                            playbackPositionMs = 0L
                        }
                    },
                    enabled = hasPrev || playbackPositionMs > 3_000L,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Vídeo anterior",
                        tint = if (hasPrev || playbackPositionMs > 3_000L) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(32.dp)
                    )
                }

                IconButton(
                    onClick = {
                        interactionTick++
                        if (playbackEnded) {
                            exoPlayer.seekTo(0L)
                            playbackPositionMs = 0L
                            playbackEnded = false
                            exoPlayer.play()
                        } else if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        } else {
                            exoPlayer.play()
                        }
                    },
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(Color(0xB3000000))
                ) {
                    Icon(
                        imageVector = when {
                            playbackEnded -> Icons.Default.Replay
                            isPlaying -> Icons.Default.Pause
                            else -> Icons.Default.PlayArrow
                        },
                        contentDescription = when {
                            playbackEnded -> "Repetir"
                            isPlaying -> "Pausar"
                            else -> "Reproduzir"
                        },
                        tint = VaultEmerald,
                        modifier = Modifier.size(42.dp)
                    )
                }

                IconButton(
                    onClick = {
                        interactionTick++
                        onNext()
                    },
                    enabled = hasNext,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Próximo vídeo",
                        tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        // 6. Bottom Progress Bar (also appears alone when scrubbing or double-tapping ±10s)
        if (showBottomBar) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xD9000000))
                        )
                    )
                    .let { mod ->
                        if (isLandscape) {
                            mod.displayCutoutPadding()
                        } else {
                            mod.navigationBarsPadding()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = VideoSwipeSeekMath.formatTimeMs(displayedPosMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val inlineDelta = when {
                        isDraggingSeek -> scrubDeltaMs
                        showBarBriefly -> briefDeltaMs
                        else -> null
                    }
                    if (inlineDelta != null && inlineDelta != 0L) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "(${VideoSwipeSeekMath.formatSignedDeltaMs(inlineDelta)})",
                            color = VaultEmerald,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = VideoSwipeSeekMath.formatTimeMs(durationMs),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium
                    )
                    if (showCenterAndTop) {
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = {
                                interactionTick++
                                isZoomFill = !isZoomFill
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (isZoomFill) Icons.Default.FitScreen else Icons.Default.AspectRatio,
                                contentDescription = if (isZoomFill) "Ajustar vídeo" else "Preencher tela",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                interactionTick++
                                onSetPreferredOrientation(!isLandscape)
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = if (isLandscape) "Sair da tela cheia" else "Tela cheia",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Slider(
                    value = displayedPosMs.toFloat().coerceIn(0f, safeDurationMs.toFloat()),
                    onValueChange = { newVal ->
                        if (durationMs > 0L) {
                            if (!isSliderDragging) {
                                isSliderDragging = true
                                scrubDeltaMs = 0L
                            }
                            scrubPositionMs = newVal.toLong().coerceIn(0L, durationMs)
                            exoPlayer.seekTo(scrubPositionMs)
                        }
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            exoPlayer.seekTo(scrubPositionMs)
                            playbackPositionMs = scrubPositionMs
                        }
                        isSliderDragging = false
                        interactionTick++
                    },
                    valueRange = 0f..safeDurationMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = VaultEmerald,
                        activeTrackColor = VaultEmerald,
                        inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AudioVaultViewer(
    entry: VaultEntry,
    effectiveMimeType: String,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    openRandomAccess: (VaultEntry) -> VaultRandomAccessReader,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var errorMsg by remember(entry.id) { mutableStateOf<String?>(null) }
    var isPlaying by remember(entry.id) { mutableStateOf(true) }
    var playbackEnded by remember(entry.id) { mutableStateOf(false) }
    var playbackPositionMs by remember(entry.id) { mutableLongStateOf(0L) }
    var durationMs by remember(entry.id) { mutableLongStateOf(0L) }
    var isSliderDragging by remember(entry.id) { mutableStateOf(false) }
    var sliderPositionMs by remember(entry.id) { mutableLongStateOf(0L) }

    val exoPlayer = remember(entry.id) {
        ExoPlayer.Builder(context).build().apply {
            val dataSourceFactory = DataSource.Factory {
                VaultExoDataSource { openRandomAccess(entry) }
            }
            val uri = Uri.parse("vault://entry/${entry.id}/${Uri.encode(entry.name)}")
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .setMimeType(effectiveMimeType)
                .build()
            val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItem)
            setMediaSource(mediaSource)
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                playbackEnded = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                errorMsg = "Este áudio não pôde ser reproduzido internamente (${error.errorCodeName})."
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.stop() }
            runCatching { exoPlayer.release() }
        }
    }

    LaunchedEffect(exoPlayer, isSliderDragging) {
        while (true) {
            if (!isSliderDragging) {
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                if (dur > 0L) durationMs = dur
                playbackPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            delay(250L)
        }
    }

    val displayedPosMs = (if (isSliderDragging) sliderPositionMs else playbackPositionMs)
        .coerceIn(0L, durationMs.coerceAtLeast(0L))
    val safeDurationMs = durationMs.coerceAtLeast(1L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060A14))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        ViewerTopBar(
            title = entry.name,
            subtitle = "Áudio no Cofre • ${Formatters.formatSize(entry.sizeBytes)}",
            onClose = onClose,
            onShare = onShare,
            onOpenExternal = onOpenExternal,
            onRestore = onRestore,
            modifier = Modifier.background(Color(0xCC0F172A))
        )

        if (errorMsg != null) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                PreviewFallbackColumn(
                    message = errorMsg!!,
                    actionLabel = "Abrir com outro player",
                    onAction = onOpenExternal
                )
            }
            return@Column
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .clip(CircleShape)
                    .background(VaultEmerald.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AudioFile,
                    contentDescription = null,
                    modifier = Modifier.size(74.dp),
                    tint = VaultEmerald
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xCC0F172A))
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Slider(
                value = displayedPosMs.toFloat().coerceIn(0f, safeDurationMs.toFloat()),
                onValueChange = { value ->
                    if (durationMs > 0L) {
                        isSliderDragging = true
                        sliderPositionMs = value.toLong().coerceIn(0L, durationMs)
                    }
                },
                onValueChangeFinished = {
                    if (durationMs > 0L) {
                        exoPlayer.seekTo(sliderPositionMs)
                        playbackPositionMs = sliderPositionMs
                    }
                    isSliderDragging = false
                },
                valueRange = 0f..safeDurationMs.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = VaultEmerald,
                    activeTrackColor = VaultEmerald,
                    inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = VideoSwipeSeekMath.formatTimeMs(displayedPosMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = VideoSwipeSeekMath.formatTimeMs(durationMs),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        if (hasPrev) onPrev() else {
                            exoPlayer.seekTo(0L)
                            playbackPositionMs = 0L
                        }
                    },
                    enabled = hasPrev || playbackPositionMs > 3_000L
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Anterior",
                        tint = if (hasPrev || playbackPositionMs > 3_000L) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(
                    onClick = {
                        if (playbackEnded) {
                            exoPlayer.seekTo(0L)
                            playbackPositionMs = 0L
                            playbackEnded = false
                            exoPlayer.play()
                        } else if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        } else {
                            exoPlayer.play()
                        }
                    },
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(VaultEmerald.copy(alpha = 0.2f))
                ) {
                    Icon(
                        imageVector = when {
                            playbackEnded -> Icons.Default.Replay
                            isPlaying -> Icons.Default.Pause
                            else -> Icons.Default.PlayArrow
                        },
                        contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                        tint = VaultEmerald,
                        modifier = Modifier.size(38.dp)
                    )
                }
                IconButton(
                    onClick = onNext,
                    enabled = hasNext
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Próximo",
                        tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageVaultViewer(
    entry: VaultEntry,
    isLandscape: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    readBytesInMemory: suspend (VaultEntry) -> ByteArray,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    onWindowModeChange: (edgeToEdge: Boolean, hideSystemBars: Boolean, keepScreenOn: Boolean) -> Unit
) {
    var controlsVisible by remember { mutableStateOf(true) }

    LaunchedEffect(isLandscape, controlsVisible) {
        onWindowModeChange(
            true,
            isLandscape || !controlsVisible,
            false
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        EncryptedImagePreview(
            entry = entry,
            readBytesInMemory = readBytesInMemory,
            onToggleControls = { controlsVisible = !controlsVisible },
            onOpenExternal = onOpenExternal
        )

        if (controlsVisible) {
            ViewerTopBar(
                title = entry.name,
                subtitle = "Cofre seguro • ${Formatters.formatSize(entry.sizeBytes)}",
                onClose = onClose,
                onShare = onShare,
                onOpenExternal = onOpenExternal,
                onRestore = onRestore,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xD9000000), Color.Transparent)
                        )
                    )
                    .let { mod ->
                        if (isLandscape) mod.displayCutoutPadding() else mod.statusBarsPadding()
                    }
            )

            if (hasPrev) {
                SideNavArrow(
                    isPrevious = true,
                    onClick = onPrev,
                    modifier = Modifier.align(Alignment.CenterStart)
                )
            }
            if (hasNext) {
                SideNavArrow(
                    isPrevious = false,
                    onClick = onNext,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}

@Composable
private fun EncryptedImagePreview(
    entry: VaultEntry,
    readBytesInMemory: suspend (VaultEntry) -> ByteArray,
    onToggleControls: () -> Unit,
    onOpenExternal: () -> Unit
) {
    var bitmap by remember(entry.id) { mutableStateOf<Bitmap?>(null) }
    var error by remember(entry.id) { mutableStateOf<String?>(null) }
    var scale by remember(entry.id) { mutableFloatStateOf(1f) }
    var offset by remember(entry.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(entry.id) {
        bitmap = null
        error = null
        scale = 1f
        offset = Offset.Zero
        runCatching {
            val bytes = readBytesInMemory(entry)
            withContext(Dispatchers.Default) {
                decodeBitmapSafelyWithExif(bytes)
            }
        }.onSuccess { decoded ->
            if (decoded != null) bitmap = decoded
            else error = "Não foi possível exibir esta imagem internamente."
        }.onFailure { err ->
            error = err.message ?: "Erro ao descriptografar imagem."
        }
    }

    DisposableEffect(entry.id) {
        onDispose {
            bitmap?.recycle()
            bitmap = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(entry.id) {
                detectTapGestures(onTap = { onToggleControls() })
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            error != null -> {
                PreviewFallbackColumn(
                    message = error!!,
                    actionLabel = "Abrir com outro app",
                    onAction = onOpenExternal
                )
            }
            bitmap == null -> {
                CircularProgressIndicator(color = VaultEmerald)
            }
            else -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(entry.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale > 1f) {
                                    Offset(offset.x + pan.x, offset.y + pan.y)
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }
        }
    }
}

private fun decodeBitmapSafelyWithExif(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    while (largest / sampleSize > MAX_IMAGE_DIMENSION_PX) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val rawBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return null

    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return rawBitmap
    }

    return runCatching {
        val transformed = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (transformed !== rawBitmap) rawBitmap.recycle()
        transformed
    }.getOrDefault(rawBitmap)
}

@Composable
private fun EncryptedTextPreview(
    entry: VaultEntry,
    readBytesInMemory: suspend (VaultEntry) -> ByteArray,
    onOpenExternal: () -> Unit
) {
    var content by remember(entry.id) { mutableStateOf<String?>(null) }
    var error by remember(entry.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.id) {
        runCatching {
            val bytes = readBytesInMemory(entry)
            bytes.toString(Charsets.UTF_8)
        }.onSuccess { content = it }
            .onFailure { error = it.message ?: "Erro ao ler arquivo." }
    }

    when {
        error != null -> {
            PreviewFallbackColumn(
                message = error!!,
                actionLabel = "Abrir com outro app",
                onAction = onOpenExternal
            )
        }
        content == null -> CircularProgressIndicator(color = VaultEmerald)
        else -> {
            Text(
                text = content!!,
                color = Color(0xFFE2E8F0),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            )
        }
    }
}

@Composable
private fun PreviewFallbackColumn(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = VaultEmerald,
            modifier = Modifier.size(48.dp)
        )
        Text(
            text = message,
            color = Color(0xFFE2E8F0),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Button(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = VaultEmerald)
        ) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(actionLabel, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun UnsupportedPreviewCard(
    entry: VaultEntry,
    effectiveMimeType: String,
    onOpenExternal: () -> Unit,
    onRestore: () -> Unit
) {
    val isApk = MimeTypes.isApk(effectiveMimeType, entry.name)
    Column(
        modifier = Modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Shield,
            contentDescription = null,
            tint = VaultEmerald,
            modifier = Modifier.size(56.dp)
        )
        Text(
            text = entry.name,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Este arquivo pode ser ${if (isApk) "instalado" else "aberto"} diretamente usando uma cópia temporária privada, sem sair do Cofre. Ela é apagada assim que o Cofre é trancado.",
            color = Color(0xFF94A3B8),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = onOpenExternal,
            colors = ButtonDefaults.buttonColors(containerColor = VaultEmerald)
        ) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (isApk) "Instalar agora" else "Abrir agora", fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onRestore) {
            Icon(Icons.Default.Visibility, contentDescription = null, tint = Color.White)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Desocultar", color = Color.White)
        }
    }
}
