/*
 * Copyright (c) 2026 Shashwat Mishra. All rights reserved.
 * Custom modules & administration engine for Shashwat Launcher.
 */

/*
 * Copyright 2026, Shashwat Launcher
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.lawnchair.wallpaper

import android.content.Context
import android.content.Intent
import android.net.Uri

object CustomHomeWallpaper {
    private const val PREFERENCES_NAME = "custom_home_wallpaper"
    private const val URI_KEY = "custom_home_wallpaper_uri"
    private const val CROP_ZOOM_KEY = "crop_zoom"
    private const val CROP_OFFSET_X_KEY = "crop_offset_x"
    private const val CROP_OFFSET_Y_KEY = "crop_offset_y"

    data class CropTransform(
        val zoom: Float = 1f,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
    )

    fun getUri(context: Context): Uri? {
        return context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getString(URI_KEY, null)
            ?.let { Uri.parse(it) }
    }

    fun save(context: Context, uri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val editor = preferences.edit().putString(URI_KEY, uri.toString())
        if (preferences.getString(URI_KEY, null) != uri.toString()) {
            editor.remove(CROP_ZOOM_KEY)
                .remove(CROP_OFFSET_X_KEY)
                .remove(CROP_OFFSET_Y_KEY)
        }
        editor.apply()
    }

    fun getCropTransform(context: Context): CropTransform {
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        return CropTransform(
            zoom = preferences.getFloat(CROP_ZOOM_KEY, 1f),
            offsetX = preferences.getFloat(CROP_OFFSET_X_KEY, 0f),
            offsetY = preferences.getFloat(CROP_OFFSET_Y_KEY, 0f),
        )
    }

    fun saveCropTransform(context: Context, transform: CropTransform) {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(CROP_ZOOM_KEY, transform.zoom.coerceIn(1f, MAX_CROP_ZOOM))
            .putFloat(CROP_OFFSET_X_KEY, transform.offsetX.coerceIn(-1f, 1f))
            .putFloat(CROP_OFFSET_Y_KEY, transform.offsetY.coerceIn(-1f, 1f))
            .apply()
    }

    fun clear(context: Context) {
        val uri = getUri(context)
        try {
            if (uri != null && context.contentResolver.persistedUriPermissions.any {
                    it.uri == uri && it.isReadPermission
                }
            ) {
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        } finally {
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(URI_KEY)
                .remove(CROP_ZOOM_KEY)
                .remove(CROP_OFFSET_X_KEY)
                .remove(CROP_OFFSET_Y_KEY)
                .apply()
        }
    }

    private const val MAX_CROP_ZOOM = 4f
}
