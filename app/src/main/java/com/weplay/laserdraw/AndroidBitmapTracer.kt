package com.weplay.laserdraw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object AndroidBitmapTracer {

    private const val CUSTOM_FILE = "custom_artwork.json"

    fun loadActiveArtworkJson(context: Context): JSONObject {
        val prefs = context.getSharedPreferences("weplay_laser_prefs", Context.MODE_PRIVATE)
        val useCustom = prefs.getBoolean("use_custom_gallery", false)
        val customFile = File(context.filesDir, CUSTOM_FILE)
        if (useCustom && customFile.exists()) {
            try {
                return JSONObject(customFile.readText())
            } catch (_: Exception) {}
        }
        val raw = context.assets.open("calibrated_artwork.json").bufferedReader().use { it.readText() }
        return JSONObject(raw)
    }

    fun resetToDefaultArtwork(context: Context) {
        val prefs = context.getSharedPreferences("weplay_laser_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("use_custom_gallery", false).apply()
    }

    fun traceGalleryUriToArtwork(context: Context, uri: Uri, title: String): Int {
        val stream = context.contentResolver.openInputStream(uri) ?: return 0
        val decoded = stream.use { BitmapFactory.decodeStream(it) } ?: return 0

        val maxSide = 210
        val srcW = decoded.width.coerceAtLeast(1)
        val srcH = decoded.height.coerceAtLeast(1)
        val aspect = srcW.toFloat() / srcH.toFloat()
        val w: Int
        val h: Int
        if (srcW >= srcH) {
            w = maxSide
            h = max(48, (maxSide / aspect).toInt())
        } else {
            h = maxSide
            w = max(48, (maxSide * aspect).toInt())
        }

        val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val lum = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            lum[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }

        // Quiet white background flood-fill from image edges
        val bgMask = BooleanArray(w * h)
        val queue = ArrayDeque<Int>()
        for (x in 0 until w) {
            if (lum[x] > 0.80f) { bgMask[x] = true; queue.addLast(x) }
            val bot = (h - 1) * w + x
            if (lum[bot] > 0.80f && !bgMask[bot]) { bgMask[bot] = true; queue.addLast(bot) }
        }
        for (y in 0 until h) {
            val left = y * w
            if (lum[left] > 0.80f && !bgMask[left]) { bgMask[left] = true; queue.addLast(left) }
            val right = y * w + (w - 1)
            if (lum[right] > 0.80f && !bgMask[right]) { bgMask[right] = true; queue.addLast(right) }
        }
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val px = idx % w
            val py = idx / w
            val neighbors = intArrayOf(
                if (px > 0) idx - 1 else -1,
                if (px < w - 1) idx + 1 else -1,
                if (py > 0) idx - w else -1,
                if (py < h - 1) idx + w else -1
            )
            for (n in neighbors) {
                if (n >= 0 && !bgMask[n] && lum[n] > 0.78f) {
                    bgMask[n] = true
                    queue.addLast(n)
                }
            }
        }

        // Sobel edge magnitude for crisp structural contours
        val edgeMap = BooleanArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                if (bgMask[idx]) continue
                val tl = lum[(y - 1) * w + (x - 1)]
                val tc = lum[(y - 1) * w + x]
                val tr = lum[(y - 1) * w + (x + 1)]
                val ml = lum[y * w + (x - 1)]
                val mr = lum[y * w + (x + 1)]
                val bl = lum[(y + 1) * w + (x - 1)]
                val bc = lum[(y + 1) * w + x]
                val br = lum[(y + 1) * w + (x + 1)]

                val gx = (tr + 2f * mr + br) - (tl + 2f * ml + bl)
                val gy = (bl + 2f * bc + br) - (tl + 2f * tc + tr)
                val mag = sqrt(gx * gx + gy * gy)
                if (mag > 0.24f) {
                    edgeMap[idx] = true
                }
            }
        }

        val strokesArray = JSONArray()

        // 1. Chain connected edge pixels into clean contours
        val visited = BooleanArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val startIdx = y * w + x
                if (!edgeMap[startIdx] || visited[startIdx]) continue

                val chain = ArrayList<Pair<Float, Float>>()
                var cx = x
                var cy = y
                while (true) {
                    val cIdx = cy * w + cx
                    visited[cIdx] = true
                    chain.add(Pair(cx.toFloat() / w.toFloat(), cy.toFloat() / h.toFloat()))
                    var foundNext = false
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx
                            val ny = cy + dy
                            if (nx in 1 until w - 1 && ny in 1 until h - 1) {
                                val nIdx = ny * w + nx
                                if (edgeMap[nIdx] && !visited[nIdx]) {
                                    cx = nx
                                    cy = ny
                                    foundNext = true
                                    break
                                }
                            }
                        }
                        if (foundNext) break
                    }
                    if (!foundNext || chain.size >= 40) break
                }

                if (chain.size >= 2) {
                    val ptsArr = JSONArray()
                    for (pt in chain) {
                        val p = JSONArray()
                        p.put(pt.first.toDouble())
                        p.put(pt.second.toDouble())
                        ptsArr.put(p)
                    }
                    val strokeObj = JSONObject()
                    strokeObj.put("pts", ptsArr)
                    strokesArray.put(strokeObj)
                }
            }
        }

        // 2. Floyd-Steinberg error-diffused black shading micro-strokes for tonal realism
        val errBuf = lum.copyOf()
        for (y in 2 until h - 2 step 2) {
            for (x in 2 until w - 2 step 2) {
                val idx = y * w + x
                if (bgMask[idx] || edgeMap[idx]) continue
                val oldVal = errBuf[idx]
                val newVal = if (oldVal < 0.52f) 0f else 1f
                val quantErr = oldVal - newVal
                errBuf[idx] = newVal
                if (x + 2 < w) errBuf[idx + 2] += quantErr * 0.4375f
                if (y + 2 < h) errBuf[(y + 2) * w + x] += quantErr * 0.3125f

                if (newVal == 0f && strokesArray.length() < 3400) {
                    val nx = x.toFloat() / w.toFloat()
                    val ny = y.toFloat() / h.toFloat()
                    val tick = min(0.014f, max(0.005f, (0.65f - oldVal) * 0.02f))
                    val ptsArr = JSONArray()
                    ptsArr.put(JSONArray().apply { put(nx.toDouble()); put(ny.toDouble()) })
                    ptsArr.put(JSONArray().apply { put((nx + tick).toDouble()); put((ny + tick * 0.6f).toDouble()) })
                    strokesArray.put(JSONObject().apply { put("pts", ptsArr) })
                }
            }
        }

        val outJson = JSONObject().apply {
            put("title", title)
            put("durationSeconds", 3.5)
            put("aspectRatio", aspect.toDouble())
            put("strokes", strokesArray)
        }

        File(context.filesDir, CUSTOM_FILE).writeText(outJson.toString())
        val prefs = context.getSharedPreferences("weplay_laser_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("use_custom_gallery", true).apply()
        return strokesArray.length()
    }

    fun renderPreviewBitmap(context: Context, size: Int = 360): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val paint = Paint().apply {
            color = Color.BLACK
            strokeWidth = 2.2f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }

        try {
            val root = loadActiveArtworkJson(context)
            val aspect = root.optDouble("aspectRatio", 1.0).toFloat().coerceIn(0.2f, 5f)
            val drawW: Float
            val drawH: Float
            if (aspect >= 1f) {
                drawW = size * 0.9f
                drawH = drawW / aspect
            } else {
                drawH = size * 0.9f
                drawW = drawH * aspect
            }
            val ox = (size - drawW) / 2f
            val oy = (size - drawH) / 2f

            val strokes = root.getJSONArray("strokes")
            val limit = min(strokes.length(), 3500)
            for (i in 0 until limit) {
                val pts = strokes.getJSONObject(i).getJSONArray("pts")
                if (pts.length() < 2) continue
                for (j in 0 until pts.length() - 1) {
                    val a = pts.getJSONArray(j)
                    val b = pts.getJSONArray(j + 1)
                    canvas.drawLine(
                        ox + a.getDouble(0).toFloat() * drawW,
                        oy + a.getDouble(1).toFloat() * drawH,
                        ox + b.getDouble(0).toFloat() * drawW,
                        oy + b.getDouble(1).toFloat() * drawH,
                        paint
                    )
                }
            }
        } catch (_: Exception) {}
        return bmp
    }
}
