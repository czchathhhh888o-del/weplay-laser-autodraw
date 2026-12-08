package com.weplay.laserdraw

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var panelView: FrameLayout
    private lateinit var expandedContent: LinearLayout
    private lateinit var orbView: TextView
    private lateinit var boxContainer: FrameLayout
    private lateinit var boxBorder: View
    private lateinit var resizeGrip: TextView
    private lateinit var penPinView: TextView
    private lateinit var palettePinView: TextView
    private lateinit var blackPinView: TextView
    private lateinit var clearPinView: TextView
    private lateinit var statusLabel: TextView
    private lateinit var drawBtn: Button
    private lateinit var pauseBtn: Button
    private lateinit var lockBtn: Button
    private lateinit var pinsBtn: Button

    private lateinit var boxParams: WindowManager.LayoutParams
    private lateinit var penPinParams: WindowManager.LayoutParams
    private lateinit var palettePinParams: WindowManager.LayoutParams
    private lateinit var blackPinParams: WindowManager.LayoutParams
    private lateinit var clearPinParams: WindowManager.LayoutParams

    private var isCalibratingBox = true
    private var showPins = true
    private var isMinimized = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startOverlayForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val prefs = getSharedPreferences("weplay_laser_prefs", Context.MODE_PRIVATE)
        val dm = resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels

        val savedBoxX = prefs.getInt("box_x", (sw * 0.04f).toInt())
        val savedBoxY = prefs.getInt("box_y", (sh * 0.18f).toInt())
        val savedBoxW = prefs.getInt("box_w", (sw * 0.92f).toInt())
        val savedBoxH = prefs.getInt("box_h", (sw * 0.92f).toInt())

        val overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        // 1. Draggable & Resizable WePlay Canvas Target Box
        boxParams = WindowManager.LayoutParams(
            savedBoxW,
            savedBoxH,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedBoxX
            y = savedBoxY
        }

        boxContainer = FrameLayout(this)
        boxBorder = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#142563EB"))
                setStroke(6, Color.parseColor("#2563EB"))
            }
        }
        val boxTag = TextView(this).apply {
            text = "WEPLAY CANVAS (DRAG)"
            textSize = 10f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC1D4ED8"))
            setPadding(12, 4, 12, 4)
        }
        resizeGrip = TextView(this).apply {
            text = "RESIZE"
            textSize = 10f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#E62563EB"))
            setPadding(14, 10, 14, 10)
        }

        boxContainer.addView(boxBorder, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        boxContainer.addView(boxTag, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ))
        boxContainer.addView(resizeGrip, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        ))

        attachBoxDragAndResize(prefs)
        windowManager.addView(boxContainer, boxParams)

        // 2. Draggable WePlay Tool Pins (Pen, Palette, Black Swatch, Eraser/Clear)
        penPinParams = makePinParams(overlayType, prefs.getInt("pen_x", (sw * 0.08f).toInt()), prefs.getInt("pen_y", (sh * 0.58f).toInt()))
        penPinView = makePinBadge("WEPLAY PEN", "#F59E0B", "#0F172A")
        attachPinDrag(penPinView, penPinParams, prefs, "pen_x", "pen_y")
        windowManager.addView(penPinView, penPinParams)

        palettePinParams = makePinParams(overlayType, prefs.getInt("pal_x", (sw * 0.22f).toInt()), prefs.getInt("pal_y", (sh * 0.58f).toInt()))
        palettePinView = makePinBadge("COLOR", "#7C3AED", "#FFFFFF")
        attachPinDrag(palettePinView, palettePinParams, prefs, "pal_x", "pal_y")
        windowManager.addView(palettePinView, palettePinParams)

        blackPinParams = makePinParams(overlayType, prefs.getInt("blk_x", (sw * 0.14f).toInt()), prefs.getInt("blk_y", (sh * 0.50f).toInt()))
        blackPinView = makePinBadge("BLACK", "#111827", "#FFFFFF")
        attachPinDrag(blackPinView, blackPinParams, prefs, "blk_x", "blk_y")
        windowManager.addView(blackPinView, blackPinParams)

        clearPinParams = makePinParams(overlayType, prefs.getInt("clr_x", (sw * 0.34f).toInt()), prefs.getInt("clr_y", (sh * 0.58f).toInt()))
        clearPinView = makePinBadge("CLEAR", "#475569", "#FFFFFF")
        attachPinDrag(clearPinView, clearPinParams, prefs, "clr_x", "clr_y")
        windowManager.addView(clearPinView, clearPinParams)

        // 3. Draggable & Collapsible Screen-Recorder Control Capsule
        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 110
        }

        panelView = FrameLayout(this)

        expandedContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EB0F172A"))
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#334155"))
            }
            setPadding(14, 10, 14, 10)
        }

        statusLabel = TextView(this).apply {
            text = "WEPLAY LASER  |  ALIGN & LOCK"
            textSize = 10.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(4, 0, 8, 6)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        drawBtn = Button(this).apply {
            text = "DRAW"
            textSize = 10.5f
            setBackgroundColor(Color.parseColor("#DC2626"))
            setTextColor(Color.WHITE)
            setOnClickListener { triggerDraw(prefs) }
        }

        pauseBtn = Button(this).apply {
            text = "PAUSE"
            textSize = 10.5f
            visibility = View.GONE
            setOnClickListener {
                val paused = AutoDrawAccessibilityService.instance?.togglePause() ?: false
                text = if (paused) "GO" else "PAUSE"
                statusLabel.text = if (paused) "PAUSED (WEPLAY PEN)" else "WEPLAY PEN RESUMED"
            }
        }

        lockBtn = Button(this).apply {
            text = "LOCK"
            textSize = 10.5f
            setOnClickListener { setCalibrateMode(!isCalibratingBox) }
        }

        pinsBtn = Button(this).apply {
            text = "PINS"
            textSize = 10.5f
            setOnClickListener {
                showPins = !showPins
                val vis = if (showPins) View.VISIBLE else View.GONE
                penPinView.visibility = vis
                palettePinView.visibility = vis
                blackPinView.visibility = vis
                clearPinView.visibility = vis
            }
        }

        val minBtn = Button(this).apply {
            text = "ORB"
            textSize = 10.5f
            setOnClickListener { toggleMinimized(true) }
        }

        val closeBtn = Button(this).apply {
            text = "X"
            textSize = 10.5f
            setOnClickListener {
                AutoDrawAccessibilityService.instance?.stopDrawing()
                stopSelf()
            }
        }

        topRow.addView(drawBtn)
        topRow.addView(pauseBtn)
        topRow.addView(lockBtn)
        topRow.addView(pinsBtn)
        topRow.addView(minBtn)
        topRow.addView(closeBtn)

        expandedContent.addView(statusLabel)
        expandedContent.addView(topRow)

        orbView = TextView(this).apply {
            text = "LASER"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E6DC2626"))
                setStroke(4, Color.WHITE)
            }
        }

        panelView.addView(expandedContent)
        panelView.addView(orbView)

        var pStartX = 0
        var pStartY = 0
        var pTouchX = 0f
        var pTouchY = 0f
        var moved = false

        val dragListener = View.OnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    pStartX = panelParams.x
                    pStartY = panelParams.y
                    pTouchX = ev.rawX
                    pTouchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - pTouchX
                    val dy = ev.rawY - pTouchY
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    panelParams.x = pStartX + dx.toInt()
                    panelParams.y = pStartY + dy.toInt()
                    windowManager.updateViewLayout(panelView, panelParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && isMinimized) {
                        toggleMinimized(false)
                    }
                    true
                }
                else -> false
            }
        }
        panelView.setOnTouchListener(dragListener)
        orbView.setOnTouchListener(dragListener)

        windowManager.addView(panelView, panelParams)
    }

    private fun toggleMinimized(minimize: Boolean) {
        isMinimized = minimize
        if (minimize) {
            expandedContent.visibility = View.GONE
            orbView.visibility = View.VISIBLE
        } else {
            orbView.visibility = View.GONE
            expandedContent.visibility = View.VISIBLE
        }
    }

    private fun startOverlayForeground() {
        val channelId = "weplay_laser_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "WePlay Laser Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("WePlay Laser AutoDraw Active")
            .setContentText("Align box & Pen Pin over WePlay, then tap DRAW.")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(101, notification)
        }
    }

    private fun makePinParams(overlayType: Int, px: Int, py: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = px
            y = py
        }
    }

    private fun makePinBadge(label: String, bgHex: String, fgHex: String): TextView {
        return TextView(this).apply {
            text = "+ " + label
            textSize = 10f
            setTextColor(Color.parseColor(fgHex))
            setPadding(16, 10, 16, 10)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = 99f
                setStroke(3, Color.WHITE)
            }
        }
    }

    private fun attachPinDrag(
        view: View,
        params: WindowManager.LayoutParams,
        prefs: android.content.SharedPreferences,
        keyX: String,
        keyY: String
    ) {
        var sx = 0
        var sy = 0
        var tx = 0f
        var ty = 0f
        view.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = params.x; sy = params.y; tx = ev.rawX; ty = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = sx + (ev.rawX - tx).toInt()
                    params.y = sy + (ev.rawY - ty).toInt()
                    windowManager.updateViewLayout(view, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt(keyX, params.x).putInt(keyY, params.y).apply()
                    true
                }
                else -> false
            }
        }
    }

    private fun attachBoxDragAndResize(prefs: android.content.SharedPreferences) {
        var sx = 0; var sy = 0; var sw = 0; var sh = 0; var tx = 0f; var ty = 0f

        boxContainer.setOnTouchListener { _, ev ->
            if (!isCalibratingBox) return@setOnTouchListener false
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = boxParams.x; sy = boxParams.y; tx = ev.rawX; ty = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    boxParams.x = (sx + (ev.rawX - tx).toInt()).coerceAtLeast(0)
                    boxParams.y = (sy + (ev.rawY - ty).toInt()).coerceAtLeast(0)
                    windowManager.updateViewLayout(boxContainer, boxParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt("box_x", boxParams.x).putInt("box_y", boxParams.y).apply()
                    true
                }
                else -> false
            }
        }

        resizeGrip.setOnTouchListener { _, ev ->
            if (!isCalibratingBox) return@setOnTouchListener false
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    sw = boxParams.width; sh = boxParams.height; tx = ev.rawX; ty = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    boxParams.width = (sw + (ev.rawX - tx).toInt()).coerceAtLeast(180)
                    boxParams.height = (sh + (ev.rawY - ty).toInt()).coerceAtLeast(180)
                    windowManager.updateViewLayout(boxContainer, boxParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt("box_w", boxParams.width).putInt("box_h", boxParams.height).apply()
                    true
                }
                else -> false
            }
        }
    }

    private fun setCalibrateMode(calibrate: Boolean) {
        isCalibratingBox = calibrate
        if (calibrate) {
            boxParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            boxContainer.visibility = View.VISIBLE
            resizeGrip.visibility = View.VISIBLE
            lockBtn.text = "LOCK"
            statusLabel.text = "DRAG BOX & PEN PIN, THEN LOCK"
        } else {
            boxParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            resizeGrip.visibility = View.GONE
            lockBtn.text = "BOX"
            statusLabel.text = "LOCKED (TOUCH SAFE) - READY"
        }
        windowManager.updateViewLayout(boxContainer, boxParams)
    }

    private fun triggerDraw(prefs: android.content.SharedPreferences) {
        val svc = AutoDrawAccessibilityService.instance
        if (svc == null) {
            Toast.makeText(this, "Enable Accessibility Touch Service first", Toast.LENGTH_SHORT).show()
            return
        }
        setCalibrateMode(false)
        boxContainer.visibility = View.GONE
        penPinView.visibility = View.GONE
        palettePinView.visibility = View.GONE
        blackPinView.visibility = View.GONE
        clearPinView.visibility = View.GONE

        val speedSec = prefs.getFloat("laser_speed_sec", 3.0f)
        val autoTapPen = prefs.getBoolean("auto_tap_pen", true)
        val autoTapColor = prefs.getBoolean("auto_tap_color", true)
        val autoTapClear = prefs.getBoolean("auto_tap_clear", false)

        val penCenterX = penPinParams.x + (penPinView.width.coerceAtLeast(48) / 2f)
        val penCenterY = penPinParams.y + (penPinView.height.coerceAtLeast(48) / 2f)
        val palCenterX = palettePinParams.x + (palettePinView.width.coerceAtLeast(48) / 2f)
        val palCenterY = palettePinParams.y + (palettePinView.height.coerceAtLeast(48) / 2f)
        val blkCenterX = blackPinParams.x + (blackPinView.width.coerceAtLeast(48) / 2f)
        val blkCenterY = blackPinParams.y + (blackPinView.height.coerceAtLeast(48) / 2f)
        val clrCenterX = clearPinParams.x + (clearPinView.width.coerceAtLeast(48) / 2f)
        val clrCenterY = clearPinParams.y + (clearPinView.height.coerceAtLeast(48) / 2f)

        drawBtn.isEnabled = false
        pauseBtn.visibility = View.VISIBLE
        pauseBtn.text = "PAUSE"
        statusLabel.text = "USING WEPLAY PEN: 0%"

        svc.startCalibratedDraw(
            boxX = boxParams.x,
            boxY = boxParams.y,
            boxW = boxParams.width,
            boxH = boxParams.height,
            penX = penCenterX,
            penY = penCenterY,
            paletteX = palCenterX,
            paletteY = palCenterY,
            blackX = blkCenterX,
            blackY = blkCenterY,
            clearX = clrCenterX,
            clearY = clrCenterY,
            autoTapPen = autoTapPen,
            autoTapColor = autoTapColor,
            autoTapClear = autoTapClear,
            durationSec = speedSec,
            onProgress = { done, total ->
                val pct = ((done.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100)
                statusLabel.text = "WEPLAY PEN DRAWING: " + pct + "%"
                orbView.text = pct.toString() + "%"
            },
            onFinished = {
                drawBtn.isEnabled = true
                pauseBtn.visibility = View.GONE
                orbView.text = "LASER"
                statusLabel.text = "COMPLETED WITH WEPLAY PEN"
                boxContainer.visibility = View.VISIBLE
                if (showPins) {
                    penPinView.visibility = View.VISIBLE
                    palettePinView.visibility = View.VISIBLE
                    blackPinView.visibility = View.VISIBLE
                    clearPinView.visibility = View.VISIBLE
                }
            }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::panelView.isInitialized) windowManager.removeView(panelView)
        if (::boxContainer.isInitialized) windowManager.removeView(boxContainer)
        if (::penPinView.isInitialized) windowManager.removeView(penPinView)
        if (::palettePinView.isInitialized) windowManager.removeView(palettePinView)
        if (::blackPinView.isInitialized) windowManager.removeView(blackPinView)
        if (::clearPinView.isInitialized) windowManager.removeView(clearPinView)
    }
}
