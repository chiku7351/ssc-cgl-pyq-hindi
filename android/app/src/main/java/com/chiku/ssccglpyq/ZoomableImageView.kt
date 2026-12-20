package com.chiku.ssccglpyq

import android.content.Context
import android.graphics.Matrix
import android.graphics.PointF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val matrixValues = FloatArray(9)
    private val imgMatrix = Matrix()
    private var currentScale = 1f
    private val minScale = 1f
    private val maxScale = 4f
    private val lastTouch = PointF()
    private var isDragging = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val prevScale = currentScale
            val target = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
            val factor = target / prevScale
            currentScale = target
            imgMatrix.postScale(factor, factor, detector.focusX, detector.focusY)
            fixBounds()
            imageMatrix = imgMatrix
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (currentScale > 1.2f) {
                resetZoom()
            } else {
                val factor = 2.2f / currentScale
                currentScale = 2.2f
                imgMatrix.postScale(factor, factor, e.x, e.y)
                fixBounds()
                imageMatrix = imgMatrix
            }
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
    }

    fun resetZoom() {
        currentScale = 1f
        fitImage()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = drawable
        if (d != null && d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = (w.toFloat() * d.intrinsicHeight.toFloat() / d.intrinsicWidth.toFloat()).toInt().coerceAtLeast(1)
            setMeasuredDimension(w, h)
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitImage()
    }

    override fun setImageBitmap(bm: android.graphics.Bitmap?) {
        super.setImageBitmap(bm)
        currentScale = 1f
        fitImage()
    }

    private fun fitImage() {
        val d = drawable ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f || d.intrinsicWidth <= 0) return
        val scale = vw / d.intrinsicWidth.toFloat()
        imgMatrix.reset()
        imgMatrix.postScale(scale, scale)
        imageMatrix = imgMatrix
    }

    private fun fixBounds() {
        val d = drawable ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        imgMatrix.getValues(matrixValues)
        val baseScale = vw / d.intrinsicWidth.toFloat()
        val totalScale = baseScale * currentScale
        val contentW = d.intrinsicWidth * totalScale
        val contentH = d.intrinsicHeight * totalScale

        var tx = matrixValues[Matrix.MTRANS_X]
        var ty = matrixValues[Matrix.MTRANS_Y]

        tx = if (contentW <= vw) (vw - contentW) / 2f else tx.coerceIn(vw - contentW, 0f)
        ty = if (contentH <= vh) 0f else ty.coerceIn(vh - contentH, 0f)

        matrixValues[Matrix.MTRANS_X] = tx
        matrixValues[Matrix.MTRANS_Y] = ty
        imgMatrix.setValues(matrixValues)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        if (currentScale > 1.03f || event.pointerCount > 1) {
            parent?.requestDisallowInterceptTouchEvent(true)
        } else {
            parent?.requestDisallowInterceptTouchEvent(false)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouch.set(event.x, event.y)
                isDragging = currentScale > 1.03f
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && !scaleDetector.isInProgress && currentScale > 1.03f) {
                    val dx = event.x - lastTouch.x
                    val dy = event.y - lastTouch.y
                    imgMatrix.postTranslate(dx, dy)
                    fixBounds()
                    imageMatrix = imgMatrix
                    lastTouch.set(event.x, event.y)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                if (currentScale <= 1.03f) {
                    currentScale = 1f
                    fitImage()
                }
            }
        }
        return true
    }
}
