/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.wallpaper

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import com.android.launcher3.R
import com.android.launcher3.popup.ui.PopupMenuItemDimens.popupMenuItemWidth

internal object WallpaperCarouselDimens {
    val headerTopPadding = 14.dp
    val headerBottomPadding = 6.dp
    val headerHorizontalPadding = 14.dp
    val cardHeight = 108.dp
    val cardCornerRadius = 18.dp
    val preferredHeroWidth = 140.dp
    val minSmallItemWidth = 40.dp
    val maxSmallItemWidth = 56.dp
    val itemSpacing = 8.dp
    val checkBadgeSize = 44.dp
    val totalHeaderHeight = headerTopPadding + cardHeight + headerBottomPadding
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WallpaperCarouselHeader(onWallpaperApplied: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { WallpaperRecentsRepository(context) }
    var wallpapers by remember { mutableStateOf<List<WallpaperRecentsRepository.Wallpaper>?>(null) }
    var applying by remember { mutableStateOf(false) }
    val thumbnails = remember { mutableStateMapOf<String, Bitmap?>() }

    LaunchedEffect(repository) {
        repository.loadRecentWallpapers { loaded ->
            wallpapers = loaded
            loaded.forEach { wp ->
                repository.loadThumbnail(wp) { bitmap ->
                    thumbnails[wp.id] = bitmap
                }
            }
        }
    }

    val list = wallpapers
    if (list != null && list.isEmpty()) {
        return
    }

    Box(
        modifier =
            Modifier.width(popupMenuItemWidth)
                .padding(
                    top = WallpaperCarouselDimens.headerTopPadding,
                    bottom = WallpaperCarouselDimens.headerBottomPadding,
                )
    ) {
        if (list == null) {
            Box(
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = WallpaperCarouselDimens.headerHorizontalPadding)
                        .height(WallpaperCarouselDimens.cardHeight)
                        .clip(RoundedCornerShape(WallpaperCarouselDimens.cardCornerRadius))
                        .background(
                            colorResource(R.color.materialColorSurfaceVariant).copy(alpha = 0.5f)
                        )
            )
        } else if (list.size == 1) {
            val wp = list[0]
            WallpaperPreviewCard(
                wallpaper = wp,
                thumbnail = thumbnails[wp.id],
                selected = true,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = WallpaperCarouselDimens.headerHorizontalPadding)
                        .height(WallpaperCarouselDimens.cardHeight)
                        .clip(RoundedCornerShape(WallpaperCarouselDimens.cardCornerRadius)),
                onClick = {},
            )
        } else {
            val carouselState = rememberCarouselState { list.size }
            HorizontalMultiBrowseCarousel(
                state = carouselState,
                preferredItemWidth = WallpaperCarouselDimens.preferredHeroWidth,
                modifier =
                    Modifier.fillMaxWidth().height(WallpaperCarouselDimens.cardHeight),
                itemSpacing = WallpaperCarouselDimens.itemSpacing,
                minSmallItemWidth = WallpaperCarouselDimens.minSmallItemWidth,
                maxSmallItemWidth = WallpaperCarouselDimens.maxSmallItemWidth,
                contentPadding =
                    PaddingValues(horizontal = WallpaperCarouselDimens.headerHorizontalPadding),
            ) { index ->
                val wp = list[index]
                val isSelected = index == 0
                WallpaperPreviewCard(
                    wallpaper = wp,
                    thumbnail = thumbnails[wp.id],
                    selected = isSelected,
                    modifier =
                        Modifier.fillMaxSize()
                            .maskClip(RoundedCornerShape(WallpaperCarouselDimens.cardCornerRadius)),
                    onClick = {
                        if (isSelected || applying) return@WallpaperPreviewCard
                        applying = true
                        repository.apply(wp) { success ->
                            if (success) {
                                onWallpaperApplied()
                            } else {
                                applying = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun WallpaperPreviewCard(
    wallpaper: WallpaperRecentsRepository.Wallpaper,
    thumbnail: Bitmap?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val placeholderColor =
        if (wallpaper.placeholderColor != 0) Color(wallpaper.placeholderColor)
        else colorResource(R.color.materialColorSurfaceVariant)
    val badgeBg = colorResource(R.color.materialColorPrimary)
    val badgeFg = colorResource(R.color.materialColorOnPrimary)

    Box(
        modifier =
            modifier
                .background(placeholderColor)
                .clickable(enabled = !selected, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail.asImageBitmap(),
                contentDescription = wallpaper.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (selected) {
            Box(
                modifier =
                    Modifier.size(WallpaperCarouselDimens.checkBadgeSize)
                        .clip(CircleShape)
                        .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
