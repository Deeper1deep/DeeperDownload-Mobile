package com.deeper.download.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.deeper.download.MainActivity
import com.deeper.download.core.BubbleState

/** True when the user allowed this app to draw over other apps. */
fun canShowBubble(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

/** The system screen where the user turns "Display over other apps" on for this app. */
fun overlayPermissionIntent(context: Context): Intent =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/**
 * A small round bubble over other apps that shows the overall download progress. Drag it
 * anywhere; tap it to open the app. It is shown only while downloads run and the app is in the
 * background, and only when the user allowed drawing over other apps.
 */
class FloatingBubble(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: BubbleView? = null
    private var params: WindowManager.LayoutParams? = null

    /** Shows or updates the bubble for [state]; a null state, or a missing permission, removes it. */
    fun render(state: BubbleState?) {
        if (state == null || !canShowBubble(context)) {
            hide()
            return
        }
        val existing = view
        if (existing != null) {
            existing.state = state
            return
        }
        val size = (BUBBLE_DP * context.resources.displayMetrics.density).toInt()
        val lp = WindowManager.LayoutParams(
            size,
            size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = context.resources.displayMetrics.widthPixels - size - size / 4
            y = size * 3
        }
        val bubble = BubbleView(context, lp).also { it.state = state }
        try {
            windowManager.addView(bubble, lp)
            view = bubble
            params = lp
        } catch (e: Exception) {
            // The system refused the overlay (permission revoked in the meantime): no bubble, downloads go on.
            view = null
            params = null
        }
    }

    fun hide() {
        val v = view ?: return
        view = null
        params = null
        runCatching { windowManager.removeView(v) }
    }

    @SuppressLint("ViewConstructor")
    private inner class BubbleView(context: Context, private val lp: WindowManager.LayoutParams) : View(context) {
        var state: BubbleState = BubbleState(0, null)
            set(value) {
                field = value
                invalidate()
            }

        private val density = context.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E6202733") }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4 * density
            color = Color.parseColor("#44FFFFFF")
        }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4 * density
            strokeCap = Paint.Cap.ROUND
            color = Color.parseColor("#4FC3F7")
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = 15 * density
        }
        private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CCFFFFFF")
            textAlign = Paint.Align.CENTER
            textSize = 10 * density
        }
        private val box = RectF()
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            canvas.drawCircle(cx, cy, width / 2f, fill)
            val inset = track.strokeWidth
            box.set(inset, inset, width - inset, height - inset)
            canvas.drawArc(box, 0f, 360f, false, track)
            val percent = state.percent
            if (percent != null) canvas.drawArc(box, -90f, 360f * percent / 100f, false, arc)
            val label = if (percent != null) "$percent%" else "…"
            canvas.drawText(label, cx, cy + 2 * density, text)
            if (state.count > 1) canvas.drawText("×${state.count}", cx, cy + 16 * density, small)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (dx * dx + dy * dy) > slop * slop) dragging = true
                    if (dragging) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        runCatching { windowManager.updateViewLayout(this, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        performClick()
                        runCatching {
                            context.startActivity(
                                Intent(context, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                            )
                        }
                    }
                }
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()
    }

    private companion object {
        const val BUBBLE_DP = 56
    }
}
