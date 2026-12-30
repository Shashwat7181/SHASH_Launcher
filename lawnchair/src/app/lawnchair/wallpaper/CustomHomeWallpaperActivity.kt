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
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.cardview.widget.CardView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.lawnchair.views.CustomWallpaperImageView
import coil.load
import coil.size.Precision
import com.android.launcher3.R

class CustomHomeWallpaperActivity : ComponentActivity() {

    private lateinit var cropView: CustomWallpaperImageView
    private lateinit var zoomSlider: SeekBar
    private lateinit var zoomValue: TextView
    private lateinit var saveButton: TextView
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
        val density = resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }

        cropView = CustomWallpaperImageView(this).apply {
            setCropMode(true)
            setBackgroundColor(android.graphics.Color.BLACK)
            contentDescription = getString(R.string.custom_home_wallpaper)
        }
        root.addView(
            cropView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(
            CropGridView(this),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val cancelButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setColorFilter(android.graphics.Color.WHITE)
            background = roundedBackground(0x66000000)
            contentDescription = getString(android.R.string.cancel)
            setOnClickListener { finish() }
        }
        toolbar.addView(cancelButton, LinearLayout.LayoutParams(dp(44), dp(44)))
        toolbar.addView(
            TextView(this).apply {
                text = getString(R.string.custom_home_wallpaper)
                setTextColor(android.graphics.Color.WHITE)
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        toolbar.addView(View(this), LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(
            toolbar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(60),
                Gravity.TOP,
            ).apply { topMargin = dp(8) },
        )

        val controls = CardView(this).apply {
            radius = dp(28).toFloat()
            cardElevation = dp(10).toFloat()
            setCardBackgroundColor(0xF21B1B1B.toInt())
        }
        val controlsContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
        }
        controlsContent.addView(
            TextView(this).apply {
                setText(R.string.custom_wallpaper_crop_instructions)
                setTextColor(0xCCFFFFFF.toInt())
                textSize = 13f
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        val zoomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(6))
        }
        zoomRow.addView(
            TextView(this).apply {
                setText(R.string.custom_wallpaper_zoom)
                setTextColor(android.graphics.Color.WHITE)
                textSize = 13f
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        zoomValue = TextView(this).apply {
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 13f
            text = "100%"
        }
        zoomRow.addView(zoomValue)
        controlsContent.addView(zoomRow)

        zoomSlider = SeekBar(this).apply {
            max = 300
            progress = 0
            setPadding(dp(2), dp(8), dp(2), dp(10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val zoom = 1f + progress / 300f * 3f
                    zoomValue.text = "${(zoom * 100).toInt()}%"
                    if (fromUser) {
                        cropView.setCropTransform(cropView.getCropTransform().copy(zoom = zoom))
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        controlsContent.addView(zoomSlider)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        val resetButton = createPillButton(R.string.custom_wallpaper_reset, 0x33FFFFFF)
        resetButton.setOnClickListener {
            cropView.setCropTransform(app.lawnchair.wallpaper.CustomHomeWallpaper.CropTransform())
            zoomSlider.progress = 0
        }
        val changeButton = createPillButton(R.string.custom_wallpaper_change_image, 0x33FFFFFF)
        changeButton.setOnClickListener { imagePicker.launch(arrayOf("image/*")) }
        saveButton = createPillButton(R.string.custom_wallpaper_use_image, 0xFF6C63FF.toInt())
        saveButton.setOnClickListener { saveWallpaper() }
        setSaveEnabled(false)

        listOf(resetButton, changeButton, saveButton).forEachIndexed { index, button ->
            actions.addView(
                button,
                LinearLayout.LayoutParams(
                    0,
                    dp(48),
                    if (index == 2) 1.25f else 1f,
                ).apply {
                    if (index > 0) marginStart = dp(8)
                },
            )
        }
        controlsContent.addView(actions)
        controls.addView(controlsContent)
        root.addView(
            controls,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply {
                marginStart = dp(12)
                marginEnd = dp(12)
                bottomMargin = dp(12)
            },
        )

        cropView.onCropTransformChanged = { transform ->
            val progress = ((transform.zoom - 1f) / 3f * 300f).toInt().coerceIn(0, 300)
            if (zoomSlider.progress != progress) zoomSlider.progress = progress
            zoomValue.text = "${(transform.zoom * 100).toInt()}%"
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            toolbar.translationY = bars.top.toFloat()
            controls.translationY = -bars.bottom.toFloat()
            insets
        }
        setContentView(root)
    }

    private fun roundedBackground(color: Int) = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        cornerRadius = 100f * resources.displayMetrics.density
        setColor(color)
    }

    private fun createPillButton(textRes: Int, color: Int): TextView {
        return TextView(this).apply {
            setText(textRes)
            setTextColor(android.graphics.Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBackground(color)
            isClickable = true
            isFocusable = true
        }
    }

    private class CropGridView(context: android.content.Context) : View(context) {
        private val paint = android.graphics.Paint().apply {
            color = 0x66FFFFFF
            strokeWidth = 1f * context.resources.displayMetrics.density
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            for (i in 1..2) {
                val x = width * i / 3f
                canvas.drawLine(x, 0f, x, height.toFloat(), paint)
                val y = height * i / 3f
                canvas.drawLine(0f, y, width.toFloat(), y, paint)
            }
        }
    }

    private fun showImage(uri: Uri, resetCrop: Boolean) {
        selectedUri = uri
        setSaveEnabled(false)
        if (resetCrop) {
            cropView.setCropTransform(CustomHomeWallpaper.CropTransform())
        }
        cropView.load(uri) {
            crossfade(false)
            precision(Precision.EXACT)
            listener(
                onSuccess = { _, _ -> setSaveEnabled(true) },
                onError = { _, _ ->
                    setSaveEnabled(false)
                    Toast.makeText(
                        this@CustomHomeWallpaperActivity,
                        R.string.custom_wallpaper_load_error,
                        Toast.LENGTH_LONG,
                    ).show()
                },
            )
        }
    }

    private fun setSaveEnabled(enabled: Boolean) {
        saveButton.isEnabled = enabled
        saveButton.isClickable = enabled
        saveButton.alpha = if (enabled) 1f else 0.5f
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
