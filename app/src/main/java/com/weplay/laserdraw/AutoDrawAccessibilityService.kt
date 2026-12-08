package com.weplay.laserdraw

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class AutoDrawAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AutoDrawAccessibilityService? = null
    }

    @Volatile
    private var isDrawing = false

    @Volatile
    private var isPaused = false

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        isDrawing = false
        isPaused = false
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun stopDrawing() {
        isDrawing = false
        isPaused = false
    }

    fun togglePause(): Boolean {
        if (!isDrawing) return false
        isPaused = !isPaused
        return isPaused
    }

    private fun dispatchGestureSync(path: Path, durationMs: Long): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        mainHandler.post {
            val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    ok = true
                    latch.countDown()
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    ok = false
                    latch.countDown()
                }
            }, null)
            if (!accepted) {
                latch.countDown()
            }
        }
        latch.await(durationMs + 250L, TimeUnit.MILLISECONDS)
        return ok
    }

    private fun tapScreenPoint(x: Float, y: Float, holdMs: Long = 45L) {
        val p = Path()
        p.moveTo(x, y)
        p.lineTo(x + 1f, y + 1f)
        dispatchGestureSync(p, holdMs)
    }

    fun startCalibratedDraw(
        boxX: Int,
        boxY: Int,
        boxW: Int,
        boxH: Int,
        penX: Float,
        penY: Float,
        paletteX: Float,
        paletteY: Float,
        blackX: Float,
        blackY: Float,
        clearX: Float,
        clearY: Float,
        autoTapPen: Boolean,
        autoTapColor: Boolean,
        autoTapClear: Boolean,
        durationSec: Float,
        onProgress: (Int, Int) -> Unit,
        onFinished: () -> Unit
    ) {
        if (isDrawing) return
        isDrawing = true
        isPaused = false

        Thread {
            try {
                // Step 1: Optional WePlay Eraser/Clear + WePlay Pen + WePlay Black Ink
                if (autoTapClear && isDrawing) {
                    tapScreenPoint(clearX, clearY, 50L)
                    Thread.sleep(130L)
                }
                if (autoTapColor && isDrawing) {
                    tapScreenPoint(paletteX, paletteY, 50L)
                    Thread.sleep(140L)
                    tapScreenPoint(blackX, blackY, 50L)
                    Thread.sleep(100L)
                }
                if (autoTapPen && isDrawing) {
                    tapScreenPoint(penX, penY, 45L)
                    Thread.sleep(90L)
                }

                val root = AndroidBitmapTracer.loadActiveArtworkJson(this)
                val strokesJson = root.getJSONArray("strokes")
                val artAspect = root.optDouble("aspectRatio", 1.0).toFloat().coerceIn(0.2f, 5.0f)

                val boxAspect = boxW.toFloat() / max(1, boxH).toFloat()
                var drawW = boxW.toFloat()
                var drawH = boxH.toFloat()
                if (artAspect > boxAspect) {
                    drawH = boxW.toFloat() / artAspect
                } else {
                    drawW = boxH.toFloat() * artAspect
                }
                val originX = boxX + (boxW - drawW) / 2f
                val originY = boxY + (boxH - drawH) / 2f

                val rawPolys = ArrayList<MutableList<Pair<Float, Float>>>()
                for (i in 0 until strokesJson.length()) {
                    val pts = strokesJson.getJSONObject(i).getJSONArray("pts")
                    if (pts.length() < 2) continue
                    val poly = ArrayList<Pair<Float, Float>>(pts.length())
                    for (j in 0 until pts.length()) {
                        val pt = pts.getJSONArray(j)
                        val sx = originX + pt.getDouble(0).toFloat() * drawW
                        val sy = originY + pt.getDouble(1).toFloat() * drawH
                        poly.add(Pair(sx, sy))
                    }
                    rawPolys.add(poly)
                }

                val mergedPolys = ArrayList<MutableList<Pair<Float, Float>>>()
                for (poly in rawPolys) {
                    if (mergedPolys.isNotEmpty()) {
                        val prev = mergedPolys.last()
                        val prevEnd = prev.last()
                        val curStart = poly.first()
                        val gap = hypot((prevEnd.first - curStart.first).toDouble(), (prevEnd.second - curStart.second).toDouble())
                        if (gap < 9.0 && prev.size + poly.size <= 24) {
                            for (k in 1 until poly.size) prev.add(poly[k])
                            continue
                        }
                    }
                    var idx = 0
                    while (idx < poly.size - 1) {
                        val end = min(poly.size, idx + 24)
                        mergedPolys.add(poly.subList(idx, end).toMutableList())
                        if (end >= poly.size) break
                        idx = end - 1
                    }
                }

                val total = mergedPolys.size
                if (total == 0) {
                    mainHandler.post { onFinished() }
                    return@Thread
                }

                val targetTotalMs = max(600f, durationSec * 1000f)
                val baseMsPerGesture = max(22f, targetTotalMs / total.toFloat())

                for (i in 0 until total) {
                    while (isPaused && isDrawing) {
                        Thread.sleep(60L)
                    }
                    if (!isDrawing) break
                    val poly = mergedPolys[i]
                    if (poly.size < 2) continue

                    val path = Path()
                    val p0 = poly[0]
                    path.moveTo(p0.first, p0.second)

                    var arcPx = 0.0
                    var prevPt = p0
                    for (j in 1 until poly.size) {
                        val pt = poly[j]
                        arcPx += hypot((pt.first - prevPt.first).toDouble(), (pt.second - prevPt.second).toDouble())
                        path.lineTo(pt.first, pt.second)
                        prevPt = pt
                    }

                    if (arcPx < 2.5) {
                        path.lineTo(prevPt.first + 2.2f, prevPt.second + 1.2f)
                    }

                    val gestureMs = max(22L, min(140L, (baseMsPerGesture * (0.7f + (arcPx.toFloat() / 90f))).toLong()))
                    dispatchGestureSync(path, gestureMs)

                    if (i % 6 == 0 || i == total - 1) {
                        val doneCount = i + 1
                        mainHandler.post { onProgress(doneCount, total) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                isDrawing = false
                isPaused = false
                mainHandler.post { onFinished() }
            }
        }.start()
    }
}
