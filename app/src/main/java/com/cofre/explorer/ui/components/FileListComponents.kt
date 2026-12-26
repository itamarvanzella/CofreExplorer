package com.cofre.explorer.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cofre.explorer.explorer.SortDirection
import com.cofre.explorer.explorer.SortField
import com.cofre.explorer.explorer.SortOption

@Composable
fun SortFilterBar(
    sortOption: SortOption,
    isGridView: Boolean,
    accentColor: Color,
    onSelectSortField: (SortField) -> Unit,
    onToggleGridView: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SortField.entries.forEach { field ->
                val selected = sortOption.field == field
                FilterChip(
                    selected = selected,
                    onClick = { onSelectSortField(field) },
                    label = { Text(field.label, style = MaterialTheme.typography.labelMedium) },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = if (sortOption.direction == SortDirection.ASCENDING) {
                                    Icons.Default.ArrowUpward
                                } else {
                                    Icons.Default.ArrowDownward
                                },
                                contentDescription = if (sortOption.direction == SortDirection.ASCENDING) {
                                    "Crescente"
                                } else {
                                    "Decrescente"
                                },
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accentColor.copy(alpha = 0.18f),
                        selectedLabelColor = accentColor,
                        selectedTrailingIconColor = accentColor
                    )
                )
            }
        }

        IconButton(onClick = onToggleGridView) {
            Icon(
                imageVector = if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                contentDescription = if (isGridView) "Exibir em lista" else "Exibir em grade",
                tint = accentColor
            )
        }
    }
}

@Composable
fun FileThumbnailBox(
    cacheKey: String,
    initialBitmap: Bitmap?,
    loadBitmap: suspend () -> Bitmap?,
    fallbackIcon: ImageVector,
    fallbackTint: Color,
    containerColor: Color,
    isVideo: Boolean,
    cornerRadius: Dp = 12.dp,
    iconSize: Dp = 26.dp,
    playBadgeSize: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(cacheKey) { mutableStateOf(initialBitmap) }

    LaunchedEffect(cacheKey) {
        if (bitmap == null) {
            bitmap = loadBitmap()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        val current = bitmap
        if (current != null && !current.isRecycled) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isVideo) {
                Box(
                    modifier = Modifier
                        .size(playBadgeSize)
                        .clip(CircleShape)
                        .background(Color(0xAA000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(playBadgeSize * 0.72f)
                    )
                }
            }
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = fallbackTint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}
