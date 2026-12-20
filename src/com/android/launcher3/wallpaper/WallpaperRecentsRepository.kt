/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.wallpaper

import android.app.WallpaperInfo
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.service.wallpaper.WallpaperService
import com.android.launcher3.util.Executors
import java.io.IOException

internal class WallpaperRecentsRepository(private val context: Context) {

    data class Wallpaper(
        val id: String,
        val placeholderColor: Int,
        val title: String?,
        val component: String?,
    )

    fun loadRecentWallpapers(callback: (List<Wallpaper>) -> Unit) {
        Executors.UI_HELPER_EXECUTOR.execute {
            val wallpapers = try {
                context.contentResolver.query(
                    LIST_URI.buildUpon().appendPath(HOME_SCREEN).build(),
                    COLUMNS,
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    buildList {
                        val idColumn = cursor.getColumnIndex(COLUMN_ID)
                        val colorColumn = cursor.getColumnIndex(COLUMN_PLACEHOLDER_COLOR)
                        val titleColumn = cursor.getColumnIndex(COLUMN_TITLE)
                        val componentColumn = cursor.getColumnIndex(COLUMN_COMPONENT)
                        while (cursor.moveToNext()) {
                            if (idColumn < 0) continue
                            add(
                                Wallpaper(
                                    id = cursor.getString(idColumn),
                                    placeholderColor =
                                        if (colorColumn >= 0) cursor.getInt(colorColumn) else 0,
                                    title = if (titleColumn >= 0) cursor.getString(titleColumn)
                                        else null,
                                    component =
                                        if (componentColumn >= 0) cursor.getString(componentColumn)
                                        else null,
                                )
                            )
                        }
                    }
                } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            Executors.MAIN_EXECUTOR.execute { callback(wallpapers) }
        }
    }

    fun loadThumbnail(wallpaper: Wallpaper, callback: (Bitmap?) -> Unit) {
        Executors.UI_HELPER_EXECUTOR.execute {
            val bitmap = try {
                val uri = THUMBNAIL_URI.buildUpon()
                    .appendPath(wallpaper.id)
                    .appendQueryParameter(DESTINATION, HOME_SCREEN)
                    .build()
                context.contentResolver.openFile(uri, "r", null)?.use { descriptor ->
                    BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor)
                }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } ?: loadLiveWallpaperThumbnail(wallpaper.component)
            Executors.MAIN_EXECUTOR.execute { callback(bitmap) }
        }
    }

    private fun loadLiveWallpaperThumbnail(componentString: String?): Bitmap? {
        if (componentString.isNullOrEmpty()) return null
        val component = ComponentName.unflattenFromString(componentString) ?: return null
        return try {
            val pm = context.packageManager
            val intent = Intent(WallpaperService.SERVICE_INTERFACE).setComponent(component)
            val resolveInfo =
                pm.queryIntentServices(intent, PackageManager.GET_META_DATA).firstOrNull()
                    ?: return null
            val info = WallpaperInfo(context, resolveInfo)
            val drawable = info.loadThumbnail(pm) ?: info.loadIcon(pm) ?: return null
            drawableToBitmap(drawable)
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 512
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 512
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    fun apply(wallpaper: Wallpaper, callback: (Boolean) -> Unit) {
        Executors.UI_HELPER_EXECUTOR.execute {
            val values = ContentValues().apply {
                put(COLUMN_ID, wallpaper.id)
                put(COLUMN_SCREEN, HOME_SCREEN)
                put(COLUMN_ENTRY_POINT, ENTRY_POINT_QUICK_SWITCHER)
            }
            val success = try {
                context.contentResolver.update(SET_URI, values, null, null) > 0
            } catch (_: Exception) {
                false
            }
            Executors.MAIN_EXECUTOR.execute { callback(success) }
        }
    }

    companion object {
        private const val AUTHORITY = "com.google.android.apps.wallpaper.recents"
        private const val HOME_SCREEN = "home_screen"
        private const val DESTINATION = "destination"
        private const val COLUMN_ID = "id"
        private const val COLUMN_PLACEHOLDER_COLOR = "placeholder_color"
        private const val COLUMN_TITLE = "title"
        private const val COLUMN_COMPONENT = "component"
        private const val COLUMN_SCREEN = "screen"
        private const val COLUMN_ENTRY_POINT = "set_wallpaper_entry_point"
        private const val ENTRY_POINT_QUICK_SWITCHER = 3
        private val BASE_URI = Uri.parse("content://$AUTHORITY")
        private val LIST_URI = BASE_URI.buildUpon().appendPath("list_recent").build()
        private val THUMBNAIL_URI = BASE_URI.buildUpon().appendPath("thumb").build()
        private val SET_URI = BASE_URI.buildUpon().appendPath("set_recent_wallpaper").build()
        private val COLUMNS = arrayOf(COLUMN_ID, COLUMN_PLACEHOLDER_COLOR, COLUMN_TITLE, COLUMN_COMPONENT)

        @JvmStatic
        fun isAvailable(context: Context): Boolean = try {
            context.packageManager.resolveContentProvider(AUTHORITY, 0) != null
        } catch (_: Exception) {
            false
        }
    }
}
