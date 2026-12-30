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

package app.lawnchair.views

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import app.lawnchair.wallpaper.CustomHomeWallpaper
import kotlin.math.max

class CustomWallpaperImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ImageView(context, attrs) {

    private val imageMatrixValues = Matrix()
    private var cropTransform = CustomHomeWallpaper.CropTransform()
    private var cropMode = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var appliedDrawable: Drawable? = null
    private var appliedWidth = 0
    private var appliedHeight = 0
    private var scaleDetector: ScaleGestureDetector? = null
    var onCropTransformChanged: ((CustomHomeWallpaper.CropTransform) -> Unit)? = null

    init {
        scaleType = ScaleType.MATRIX
        applySavedCrop()
    }

    fun setCropMode(enabled: Boolean) {
        cropMode = enabled
        if (enabled && scaleDetector == null) {
            scaleDetector = ScaleGestureDetector(
                context,
                object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean {
                        setCropTransform(
                            cropTransform.copy(zoom = cropTransform.zoom * detector.scaleFactor),
                        )
                        return true
                    }
                },
            )
        }
    }

    fun applySavedCrop() {
        setCropTransform(CustomHomeWallpaper.getCropTransform(context))
    }

    fun setCropTransform(transform: CustomHomeWallpaper.CropTransform) {
        cropTransform = CustomHomeWallpaper.CropTransform(
            zoom = transform.zoom.coerceIn(1f, MAX_ZOOM),
            offsetX = transform.offsetX.coerceIn(-1f, 1f),
            offsetY = transform.offsetY.coerceIn(-1f, 1f),
        )
        appliedDrawable = null
        onCropTransformChanged?.invoke(cropTransform)
        invalidate()
    }

    fun getCropTransform() = cropTransform

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        appliedWidth = 0
        appliedHeight = 0
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val image = drawable
        if (image != null &&
            (image !== appliedDrawable || width != appliedWidth || height != appliedHeight)
        ) {
            updateImageMatrix(image)
        }
        super.onDraw(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!cropMode || drawable == null) return false
        scaleDetector?.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                lastTouchX = event.getX(0)
                lastTouchY = event.getY(0)
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && scaleDetector?.isInProgress != true) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    val horizontalOverflow = imageWidth() - width
                    val verticalOverflow = imageHeight() - height
                    setCropTransform(
                        cropTransform.copy(
                            offsetX = if (horizontalOverflow > 0) {
                                cropTransform.offsetX + dx * 2f / horizontalOverflow
                            } else {
                                0f
                            },
                            offsetY = if (verticalOverflow > 0) {
                                cropTransform.offsetY + dy * 2f / verticalOverflow
                            } else {
                                0f
                            },
                        ),
                    )
                    lastTouchX = event.x
                    lastTouchY = event.y
                } else {
                    lastTouchX = event.getX(0)
                    lastTouchY = event.getY(0)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateImageMatrix(image: Drawable) {
        val imageWidth = image.intrinsicWidth.toFloat()
        val imageHeight = image.intrinsicHeight.toFloat()
        if (imageWidth <= 0f || imageHeight <= 0f || width <= 0 || height <= 0) return

        val scale = max(width / imageWidth, height / imageHeight) * cropTransform.zoom
        val scaledWidth = imageWidth * scale
        val scaledHeight = imageHeight * scale
        val left = (width - scaledWidth) / 2f +
            cropTransform.offsetX * (scaledWidth - width) / 2f
        val top = (height - scaledHeight) / 2f +
            cropTransform.offsetY * (scaledHeight - height) / 2f
        imageMatrixValues.setScale(scale, scale)
        imageMatrixValues.postTranslate(left, top)
        imageMatrix = imageMatrixValues
        appliedDrawable = image
        appliedWidth = width
        appliedHeight = height
    }

    private fun imageWidth(): Float {
        val image = drawable ?: return 0f
        val imageWidth = image.intrinsicWidth.toFloat()
        val imageHeight = image.intrinsicHeight.toFloat()
        if (imageWidth <= 0f || imageHeight <= 0f) return 0f
        return imageWidth * max(width / imageWidth, height / imageHeight) * cropTransform.zoom
    }

    private fun imageHeight(): Float {
        val image = drawable ?: return 0f
        val imageWidth = image.intrinsicWidth.toFloat()
        val imageHeight = image.intrinsicHeight.toFloat()
        if (imageWidth <= 0f || imageHeight <= 0f) return 0f
        return imageHeight * max(width / imageWidth, height / imageHeight) * cropTransform.zoom
    }

    private companion object {
        const val MAX_ZOOM = 4f
    }
}
