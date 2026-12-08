package com.weplay.laserdraw

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var artInfo: TextView
    private lateinit var previewImg: ImageView

    companion object {
        private const val REQ_PICK_IMAGE = 9001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("weplay_laser_prefs", Context.MODE_PRIVATE)
        val savedAutoPen = prefs.getBoolean("auto_tap_pen", true)
        val savedAutoColor = prefs.getBoolean("auto_tap_color", true)
        val savedAutoClear = prefs.getBoolean("auto_tap_clear", false)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F8FAFC"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 48, 44, 64)
        }

        val title = TextView(this).apply {
            text = "WePlay Laser AutoDraw"
            textSize = 22f
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, 0, 0, 12)
        }

        val artCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 24, 28, 24)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#E2E8F0"))
            }
        }

        previewImg = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(420, 420)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        artInfo = TextView(this).apply {
            textSize = 13.5f
            setTextColor(Color.parseColor("#1E293B"))
            setPadding(0, 14, 0, 6)
        }

        statusText = TextView(this).apply {
            textSize = 12.5f
        }

        val galleryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 0)
        }

        @Suppress("DEPRECATION")
        val btnPickPhoto = Button(this).apply {
            text = "Pick Gallery Photo"
            textSize = 12f
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                startActivityForResult(intent, REQ_PICK_IMAGE)
            }
        }

        val btnResetArt = Button(this).apply {
            text = "Use Studio Art"
            textSize = 12f
            setOnClickListener {
                AndroidBitmapTracer.resetToDefaultArtwork(this@MainActivity)
                refreshArtworkPreview()
                Toast.makeText(this@MainActivity, "Switched back to Studio calibrated artwork", Toast.LENGTH_SHORT).show()
            }
        }

        galleryRow.addView(btnPickPhoto)
        galleryRow.addView(btnResetArt)

        artCard.addView(previewImg)
        artCard.addView(artInfo)
        artCard.addView(statusText)
        artCard.addView(galleryRow)

        val initialJson = AndroidBitmapTracer.loadActiveArtworkJson(this)
        val defaultSpeed = initialJson.optDouble("durationSeconds", 2.5).toFloat()
        val savedSpeed = prefs.getFloat("laser_speed_sec", defaultSpeed)

        val speedLabel = TextView(this).apply {
            text = "Laser Speed: " + String.format("%.1fs", savedSpeed)
            textSize = 14f
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, 28, 0, 8)
        }
        val speedSeek = SeekBar(this).apply {
            max = 190
            progress = ((savedSpeed - 1.0f) * 10f).toInt().coerceIn(0, 190)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val sec = 1.0f + (p / 10.0f)
                    speedLabel.text = "Laser Speed: " + String.format("%.1fs", sec)
                    prefs.edit().putFloat("laser_speed_sec", sec).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val chkAutoPen = CheckBox(this).apply {
            text = "Auto-Tap WePlay Pen Tool before drawing (Recommended)"
            isChecked = savedAutoPen
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(8, 16, 8, 6)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("auto_tap_pen", checked).apply()
            }
        }

        val chkAutoColor = CheckBox(this).apply {
            text = "Auto-Tap WePlay Palette & Black Swatch before drawing"
            isChecked = savedAutoColor
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(8, 6, 8, 6)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("auto_tap_color", checked).apply()
            }
        }

        val chkAutoClear = CheckBox(this).apply {
            text = "Auto-Tap WePlay Eraser/Clear Pin before drawing"
            isChecked = savedAutoClear
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(8, 6, 8, 20)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("auto_tap_clear", checked).apply()
            }
        }

        val btnOverlay = Button(this).apply {
            text = "1. Grant Floating Overlay Permission"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } else {
                    Toast.makeText(this@MainActivity, "Overlay permission already granted", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val btnAccess = Button(this).apply {
            text = "2. Enable Accessibility Touch Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnLaunch = Button(this).apply {
            text = "3. Launch Floating Overlay Over WePlay"
            setBackgroundColor(Color.parseColor("#DC2626"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant Overlay permission first", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val svcIntent = Intent(this@MainActivity, FloatingOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svcIntent)
                } else {
                    startService(svcIntent)
                }
                Toast.makeText(
                    this@MainActivity,
                    "Floating bar active! Open WePlay Drawing, align box & pins, tap LOCK then DRAW.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        root.addView(title)
        root.addView(artCard)
        root.addView(speedLabel)
        root.addView(speedSeek)
        root.addView(chkAutoPen)
        root.addView(chkAutoColor)
        root.addView(chkAutoClear)
        root.addView(btnOverlay)
        root.addView(btnAccess)
        root.addView(btnLaunch)
        scroll.addView(root)
        setContentView(scroll)

        refreshArtworkPreview()
    }

    private fun refreshArtworkPreview() {
        val json = AndroidBitmapTracer.loadActiveArtworkJson(this)
        val title = json.optString("title", "Calibrated Artwork")
        val count = json.optJSONArray("strokes")?.length() ?: 0
        artInfo.text = "Active: " + title + " (" + count + " black strokes)"
        previewImg.setImageBitmap(AndroidBitmapTracer.renderPreviewBitmap(this, 420))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            Toast.makeText(this, "Tracing gallery photo to black-pen strokes...", Toast.LENGTH_SHORT).show()
            Thread {
                val count = AndroidBitmapTracer.traceGalleryUriToArtwork(this, uri, "Gallery Photo")
                runOnUiThread {
                    refreshArtworkPreview()
                    Toast.makeText(this, "Ready! " + count + " black-pen strokes traced.", Toast.LENGTH_SHORT).show()
                }
            }.start()
        }
    }

    override fun onResume() {
        super.onResume()
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAccess = AutoDrawAccessibilityService.instance != null
        val overlayStr = if (hasOverlay) "OK" else "Missing"
        val accessStr = if (hasAccess) "ACTIVE" else "OFF"
        statusText.text = "Overlay: " + overlayStr + "   |   Touch Service: " + accessStr
        statusText.setTextColor(
            if (hasOverlay && hasAccess) Color.parseColor("#059669") else Color.parseColor("#B45309")
        )
    }
}
