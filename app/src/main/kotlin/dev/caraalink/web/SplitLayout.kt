package dev.caraalink.web

import android.content.Context
import android.view.ViewGroup

/**
 * Left pane (Android Auto), a fixed divider, right pane (the web view).
 *
 * Hand-laid-out rather than a weighted `LinearLayout` on purpose. Dragging the divider changes
 * one float and asks for a single layout pass; a weighted LinearLayout re-measures both
 * children -- including the AA `TextureView` inside the left pane -- on every move event, which
 * is exactly the per-frame work that turns a video pane into a stuttering one.
 *
 * Children are positional and exactly three, so a slot can be swapped without the divider
 * changing index: 0 = AA pane, 1 = divider, 2 = web host.
 */
class SplitLayout(context: Context) : ViewGroup(context) {

    /** Share of the usable width given to the AA pane. 0 = web full screen, 1 = AA full. */
    var fraction: Float = 0.55f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (clamped != field) {
                field = clamped
                requestLayout()
            }
        }

    var webVisible: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (childCount >= 3) {
                val v = if (value) VISIBLE else GONE
                getChildAt(1).visibility = v
                getChildAt(2).visibility = v
            }
            requestLayout()
        }

    /** Which side the web pane takes. Android Auto keeps the other side. */
    var webFirst: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** True when web is full-screen and Android Auto floats as a mini PiP corner window. */
    val isPipMode: Boolean
        get() = webVisible && fraction <= 0.001f

    private val dividerWidth: Int
    private val pipMargin: Int
    private val pipBorderPx: Int
    private val pipElevationPx: Float
    private val pipMinW: Int
    private val pipMaxW: Int
    private val pipMinH: Int
    private val pipMaxH: Int

    init {
        isChildrenDrawingOrderEnabled = true
        val density = resources.displayMetrics.density
        dividerWidth = (DIVIDER_DP * density).toInt().coerceAtLeast(1)
        pipMargin = (12 * density).toInt()
        pipBorderPx = (2 * density).toInt().coerceAtLeast(1)
        pipElevationPx = 8 * density
        pipMinW = (160 * density).toInt()
        pipMaxW = (360 * density).toInt()
        pipMinH = (110 * density).toInt()
        pipMaxH = (220 * density).toInt()
    }

    override fun getChildDrawingOrder(childCount: Int, drawingPosition: Int): Int {
        if (isPipMode && childCount >= 3) {
            // Draw web (2) underneath, divider (1), then AA mini-PiP (0) on top.
            return when (drawingPosition) {
                0 -> 2
                1 -> 1
                2 -> 0
                else -> drawingPosition
            }
        }
        return drawingPosition
    }

    private fun styleAaForPip(aa: android.view.View, pip: Boolean) {
        if (pip) {
            if (aa.elevation != pipElevationPx) {
                aa.elevation = pipElevationPx
                aa.setPadding(pipBorderPx, pipBorderPx, pipBorderPx, pipBorderPx)
                aa.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.BLACK)
                    setStroke(pipBorderPx, android.graphics.Color.parseColor("#CC8FD3D0"))
                }
            }
        } else if (aa.elevation != 0f) {
            aa.elevation = 0f
            aa.setPadding(0, 0, 0, 0)
            aa.background = null
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val aa = getChildAt(0)
        val divider = getChildAt(1)
        val web = getChildAt(2)
        val splitting = webVisible && web != null && fraction > 0.001f && fraction < 0.999f
        when {
            splitting -> {
                styleAaForPip(aa, false)
                val usable = (w - dividerWidth).coerceAtLeast(2)
                val aaW = (usable * fraction).toInt().coerceIn(1, usable - 1)
                val webW = usable - aaW
                aa.measure(exactly(aaW), exactly(h))
                divider?.measure(exactly(dividerWidth), exactly(h))
                web?.measure(exactly(webW), exactly(h))
            }
            isPipMode -> {
                // Full web with Android Auto / Maps floating as a 16:9 Mini PiP window in the top-left corner.
                styleAaForPip(aa, true)
                val maxW = (w - pipMargin * 2).coerceAtLeast(1)
                val maxH = (h - pipMargin * 2).coerceAtLeast(1)
                var pipW = (w * 0.34f).toInt().coerceIn(pipMinW, pipMaxW).coerceAtMost(maxW)
                var pipH = (pipW * 9) / 16
                if (pipH > maxH) {
                    pipH = maxH
                    pipW = ((pipH * 16) / 9).coerceAtMost(maxW)
                }
                aa.measure(exactly(pipW), exactly(pipH))
                divider?.measure(exactly(0), exactly(0))
                web?.measure(exactly(w), exactly(h))
            }
            else -> {
                styleAaForPip(aa, false)
                aa.measure(exactly(w), exactly(h))
                divider?.measure(exactly(0), exactly(h))
                web?.measure(exactly(0), exactly(h))
            }
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = b - t
        val w = r - l
        val aa = getChildAt(0)
        val divider = getChildAt(1)
        val web = getChildAt(2)
        val splitting = webVisible && web != null && fraction > 0.001f && fraction < 0.999f
        when {
            splitting -> {
                val aaW = aa.measuredWidth
                val webW = web?.measuredWidth ?: 0
                if (webFirst) {
                    web?.layout(0, 0, webW, h)
                    divider?.layout(webW, 0, webW + dividerWidth, h)
                    val aaX = webW + dividerWidth
                    aa.layout(aaX, 0, aaX + aaW, h)
                } else {
                    aa.layout(0, 0, aaW, h)
                    divider?.layout(aaW, 0, aaW + dividerWidth, h)
                    val webX = aaW + dividerWidth
                    web?.layout(webX, 0, webX + webW, h)
                }
            }
            isPipMode -> {
                web?.layout(0, 0, w, h)
                divider?.layout(0, 0, 0, 0)
                val pipW = aa.measuredWidth
                val pipH = aa.measuredHeight
                aa.layout(pipMargin, pipMargin, pipMargin + pipW, pipMargin + pipH)
            }
            else -> {
                aa.layout(0, 0, w, h)
                divider?.layout(0, 0, 0, 0)
                web?.layout(0, 0, 0, 0)
            }
        }
    }

    private fun exactly(size: Int) =
        MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.EXACTLY)

    companion object {
        const val DIVIDER_DP = 14
    }
}
