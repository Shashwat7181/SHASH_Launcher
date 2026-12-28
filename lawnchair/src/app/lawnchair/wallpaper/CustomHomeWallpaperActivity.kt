/*
 * Copyright 2026, Lawnchair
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

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import app.lawnchair.views.CustomWallpaperImageView
import coil.load
import coil.size.Precision
import com.android.launcher3.R

class CustomHomeWallpaperActivity : ComponentActivity() {

    private lateinit var cropView: CustomWallpaperImageView
    private lateinit var saveButton: Button
    private var selectedUri: Uri? = null

    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            if (selectedUri == null) finish()
        } else {
            showImage(uri, resetCrop = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.setStatusBarColor(android.graphics.Color.TRANSPARENT)
        window.setNavigationBarColor(android.graphics.Color.TRANSPARENT)
        createContent()

        selectedUri = savedInstanceState?.getString(STATE_URI)?.let(Uri::parse)
        if (selectedUri != null) {
            cropView.setCropTransform(
                CustomHomeWallpaper.CropTransform(
                    zoom = savedInstanceState?.getFloat(STATE_ZOOM) ?: 1f,
                    offsetX = savedInstanceState?.getFloat(STATE_OFFSET_X) ?: 0f,
                    offsetY = savedInstanceState?.getFloat(STATE_OFFSET_Y) ?: 0f,
                ),
            )
            showImage(requireNotNull(selectedUri), resetCrop = false)
        } else {
            cropView.post { imagePicker.launch(arrayOf("image/*")) }
        }
    }

    private fun createContent() {
        val padding = (16 * resources.displayMetrics.density).toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val instructions = TextView(this).apply {
            setText(R.string.custom_wallpaper_crop_instructions)
            setTextColor(android.graphics.Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(padding, padding + padding * 2, padding, padding)
            setBackgroundColor(0x99000000.toInt())
        }
        root.addView(
            instructions,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )

        cropView = CustomWallpaperImageView(this).apply {
            setCropMode(true)
            setBackgroundColor(android.graphics.Color.BLACK)
            contentDescription = getString(R.string.custom_home_wallpaper)
        }
        root.addView(
            cropView,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(padding / 2, padding / 2, padding / 2, padding + padding * 2)
            setBackgroundColor(0x99000000.toInt())
        }
        val cancelButton = Button(this).apply {
            setText(android.R.string.cancel)
            setOnClickListener { finish() }
        }
        val changeButton = Button(this).apply {
            setText(R.string.custom_wallpaper_change_image)
            setOnClickListener { imagePicker.launch(arrayOf("image/*")) }
        }
        saveButton = Button(this).apply {
            setText(R.string.custom_wallpaper_use_image)
            isEnabled = false
            setOnClickListener { saveWallpaper() }
        }
        listOf(cancelButton, changeButton, saveButton).forEach { button ->
            buttons.addView(
                button,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        root.addView(
            buttons,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        setContentView(root)
    }

    private fun showImage(uri: Uri, resetCrop: Boolean) {
        selectedUri = uri
        saveButton.isEnabled = false
        if (resetCrop) {
            cropView.setCropTransform(CustomHomeWallpaper.CropTransform())
        }
        cropView.load(uri) {
            crossfade(false)
            precision(Precision.EXACT)
            listener(
                onSuccess = { _, _ -> saveButton.isEnabled = true },
                onError = { _, _ ->
                    Toast.makeText(
                        this@CustomHomeWallpaperActivity,
                        R.string.custom_wallpaper_load_error,
                        Toast.LENGTH_LONG,
                    ).show()
                },
            )
        }
    }

    private fun saveWallpaper() {
        val uri = selectedUri ?: return
        try {
            CustomHomeWallpaper.save(this, uri)
            CustomHomeWallpaper.saveCropTransform(this, cropView.getCropTransform())
            setResult(RESULT_OK)
            finish()
        } catch (exception: SecurityException) {
            Toast.makeText(
                this,
                R.string.custom_wallpaper_permission_error,
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        selectedUri?.let { outState.putString(STATE_URI, it.toString()) }
        val transform = cropView.getCropTransform()
        outState.putFloat(STATE_ZOOM, transform.zoom)
        outState.putFloat(STATE_OFFSET_X, transform.offsetX)
        outState.putFloat(STATE_OFFSET_Y, transform.offsetY)
        super.onSaveInstanceState(outState)
    }

    private companion object {
        const val STATE_URI = "selected_wallpaper_uri"
        const val STATE_ZOOM = "crop_zoom"
        const val STATE_OFFSET_X = "crop_offset_x"
        const val STATE_OFFSET_Y = "crop_offset_y"
    }
}
