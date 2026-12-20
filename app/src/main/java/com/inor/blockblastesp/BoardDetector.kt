package com.inor.blockblastesp

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DetectionResult(
    val boardMask: Long,
    val trayShapes: List<BlockShape?>,
    val occupiedCount: Int,
    val traySignature: Int
)

object BoardDetector {

    const val TRAY_SLOTS = 3
    const val TRAY_GRID_SIZE = 5

    fun computeTraySignature(bitmap: Bitmap, trayRect: RectF): Int {
        val left = trayRect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = trayRect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = trayRect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = trayRect.bottom.toInt().coerceIn(top + 1, bitmap.height)
        val w = right - left
        val h = bottom - top

        var hash = 17
        val cols = 24
        val rows = 8
        for (r in 0 until rows) {
            val y = (top + (r + 0.5f) / rows * h).toInt().coerceIn(0, bitmap.height - 1)
            for (c in 0 until cols) {
                val x = (left + (c + 0.5f) / cols * w).toInt().coerceIn(0, bitmap.width - 1)
                val px = bitmap.getPixel(x, y)
                val rq = Color.red(px) / 24
                val gq = Color.green(px) / 24
                val bq = Color.blue(px) / 24
                hash = hash * 31 + (rq * 144 + gq * 12 + bq)
            }
        }
        return hash
    }

    fun detect(
        bitmap: Bitmap,
        boardRect: RectF,
        trayRect: RectF,
        sensitivity: Int
    ): DetectionResult {
        val boardMask = detectBoard(bitmap, boardRect, sensitivity)
        val occupied = java.lang.Long.bitCount(boardMask)
        val boardCellPx = max(8f, boardRect.width() / 8f)
        val trayShapes = detectTray(bitmap, trayRect, boardCellPx, sensitivity)
        val traySig = computeTraySignature(bitmap, trayRect)
        return DetectionResult(boardMask, trayShapes, occupied, traySig)
    }

    private fun detectBoard(bitmap: Bitmap, rect: RectF, sensitivity: Int): Long {
        val cellW = rect.width() / 8f
        val cellH = rect.height() / 8f
        if (cellW < 2f || cellH < 2f) return 0L

        val avgR = IntArray(64)
        val avgG = IntArray(64)
        val avgB = IntArray(64)
        val cellScore = FloatArray(64)
        val hsv = FloatArray(3)

        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val idx = r * 8 + c
                val cx = rect.left + (c + 0.5f) * cellW
                val cy = rect.top + (r + 0.5f) * cellH
                val patchDx = cellW * 0.14f
                val patchDy = cellH * 0.14f
                var sr = 0
                var sg = 0
                var sb = 0
                var count = 0
                for (py in -1..1) {
                    for (px in -1..1) {
                        val sx = (cx + px * patchDx).toInt().coerceIn(0, bitmap.width - 1)
                        val sy = (cy + py * patchDy).toInt().coerceIn(0, bitmap.height - 1)
                        val color = bitmap.getPixel(sx, sy)
                        sr += Color.red(color)
                        sg += Color.green(color)
                        sb += Color.blue(color)
                        count++
                    }
                }
                val mr = sr / count
                val mg = sg / count
                val mb = sb / count
                avgR[idx] = mr
                avgG[idx] = mg
                avgB[idx] = mb
                Color.RGBToHSV(mr, mg, mb, hsv)
                cellScore[idx] = hsv[2] * 165f + hsv[1] * 90f
            }
        }

        val sortedIdx = (0 until 64).sortedBy { cellScore[it] }
        val refCount = 10
        val bgR = sortedIdx.take(refCount).map { avgR[it] }.sorted()[refCount / 2]
        val bgG = sortedIdx.take(refCount).map { avgG[it] }.sorted()[refCount / 2]
        val bgB = sortedIdx.take(refCount).map { avgB[it] }.sorted()[refCount / 2]

        val bgHsv = FloatArray(3)
        Color.RGBToHSV(bgR, bgG, bgB, bgHsv)
        val useFallbackDark = bgHsv[2] > 0.52f
        val refR = if (useFallbackDark) 32 else bgR
        val refG = if (useFallbackDark) 38 else bgG
        val refB = if (useFallbackDark) 82 else bgB

        // Batas threshold diperketat agar kotak kosong tidak dianggap terisi
        val threshold = max(28.0, sensitivity * 1.15)
        var mask = 0L
        for (idx in 0 until 64) {
            val dist = rgbDistance(avgR[idx], avgG[idx], avgB[idx], refR, refG, refB)
            val lumDiff = abs(
                luminance(avgR[idx], avgG[idx], avgB[idx]) -
                    luminance(refR, refG, refB)
            )
            if (dist > threshold || lumDiff > threshold * 0.85) {
                mask = mask or (1L shl idx)
            }
        }
        return mask
    }

    private class SlotBlob(
        val mask: BooleanArray,
        val w: Int,
        val h: Int,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val step: Int,
        val unitEstX: Float,
        val unitEstY: Float
    ) {
        val boxW: Int get() = maxX - minX + 1
        val boxH: Int get() = maxY - minY + 1
    }

    private fun detectTray(
        bitmap: Bitmap,
        trayRect: RectF,
        boardCellPx: Float,
        sensitivity: Int
    ): List<BlockShape?> {
        if (trayRect.width() < 24f || trayRect.height() < 16f) return listOf(null, null, null)

        val bgColor = estimateTrayBgColor(bitmap, trayRect)
        val bgR = Color.red(bgColor)
        val bgG = Color.green(bgColor)
        val bgB = Color.blue(bgColor)

        val slotW = trayRect.width() / TRAY_SLOTS.toFloat()
        val blobs = arrayOfNulls<SlotBlob>(TRAY_SLOTS)
        val threshold = max(24.0, sensitivity * 1.05)

        for (slot in 0 until TRAY_SLOTS) {
            val left = (trayRect.left + slot * slotW + slotW * 0.02f).toInt()
                .coerceIn(0, bitmap.width - 1)
            val right = (trayRect.left + (slot + 1) * slotW - slotW * 0.02f).toInt()
                .coerceIn(left + 2, bitmap.width)
            val top = trayRect.top.toInt().coerceIn(0, bitmap.height - 1)
            val bottom = trayRect.bottom.toInt().coerceIn(top + 2, bitmap.height)

            blobs[slot] = extractSlotBlob(bitmap, left, top, right, bottom, bgR, bgG, bgB, threshold)
        }

        // Default ukuran 1 petak balok di tray ~0.46 dari 1 petak papan 8x8
        val defaultUnit = (boardCellPx * 0.46f).coerceAtLeast(12f)
        val minValidUnit = boardCellPx * 0.34f
        val maxValidUnit = boardCellPx * 0.62f

        val estimatedUnits = mutableListOf<Float>()
        blobs.forEach { blob ->
            if (blob != null) {
                if (blob.unitEstX in minValidUnit..maxValidUnit) estimatedUnits.add(blob.unitEstX)
                if (blob.unitEstY in minValidUnit..maxValidUnit) estimatedUnits.add(blob.unitEstY)
            }
        }
        val globalUnitPx = if (estimatedUnits.size >= 2) {
            val sorted = estimatedUnits.sorted()
            sorted[sorted.size / 2]
        } else {
            defaultUnit
        }

        return blobs.map { blob ->
            if (blob == null) null else matchBestShape(blob, globalUnitPx)
        }
    }

    private fun estimateTrayBgColor(bitmap: Bitmap, trayRect: RectF): Int {
        val rs = mutableListOf<Int>()
        val gs = mutableListOf<Int>()
        val bs = mutableListOf<Int>()

        val l = trayRect.left.toInt().coerceIn(0, bitmap.width - 1)
        val r = trayRect.right.toInt().coerceIn(l + 1, bitmap.width - 1)
        val t = trayRect.top.toInt().coerceIn(0, bitmap.height - 1)
        val b = trayRect.bottom.toInt().coerceIn(t + 1, bitmap.height - 1)

        val stepX = max(1, (r - l) / 20)
        for (x in l..r step stepX) {
            for (y in listOf(t + 2, b - 2)) {
                val cy = y.coerceIn(0, bitmap.height - 1)
                val px = bitmap.getPixel(x, cy)
                rs.add(Color.red(px))
                gs.add(Color.green(px))
                bs.add(Color.blue(px))
            }
        }
        val stepY = max(1, (b - t) / 10)
        for (y in t..b step stepY) {
            for (x in listOf(l + 2, r - 2)) {
                val cx = x.coerceIn(0, bitmap.width - 1)
                val px = bitmap.getPixel(cx, y)
                rs.add(Color.red(px))
                gs.add(Color.green(px))
                bs.add(Color.blue(px))
            }
        }
        rs.sort(); gs.sort(); bs.sort()
        val mid = rs.size / 2
        return Color.rgb(rs[mid], gs[mid], bs[mid])
    }

    private fun extractSlotBlob(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        bgR: Int,
        bgG: Int,
        bgB: Int,
        threshold: Double
    ): SlotBlob? {
        val step = max(1, min(right - left, bottom - top) / 68)
        val sw = (right - left) / step
        val sh = (bottom - top) / step
        if (sw < 8 || sh < 8) return null

        val mask = BooleanArray(sw * sh)
        val lum = FloatArray(sw * sh)
        var fgCount = 0

        for (y in 0 until sh) {
            val py = (top + y * step).coerceIn(0, bitmap.height - 1)
            for (x in 0 until sw) {
                val px = (left + x * step).coerceIn(0, bitmap.width - 1)
                val c = bitmap.getPixel(px, py)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val dist = rgbDistance(r, g, b, bgR, bgG, bgB)
                val idx = y * sw + x
                lum[idx] = luminance(r, g, b).toFloat()
                if (dist > threshold) {
                    mask[idx] = true
                    fgCount++
                }
            }
        }

        if (fgCount < (sw * sh * 0.02).toInt().coerceAtLeast(10)) return null

        val rowCount = IntArray(sh)
        val colCount = IntArray(sw)
        for (y in 0 until sh) {
            for (x in 0 until sw) {
                if (mask[y * sw + x]) {
                    rowCount[y]++
                    colCount[x]++
                }
            }
        }

        val minX = colCount.indexOfFirst { it >= 2 }
        val maxX = colCount.indexOfLast { it >= 2 }
        val minY = rowCount.indexOfFirst { it >= 2 }
        val maxY = rowCount.indexOfLast { it >= 2 }
        if (minX < 0 || maxX <= minX || minY < 0 || maxY <= minY) return null

        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1

        val seamCols = countInternalValleys(mask, lum, sw, sh, minX, maxX, minY, maxY, horizontal = true)
        val seamRows = countInternalValleys(mask, lum, sw, sh, minX, maxX, minY, maxY, horizontal = false)

        val estX = if (seamCols in 1 until TRAY_GRID_SIZE) (boxW * step).toFloat() / (seamCols + 1) else -1f
        val estY = if (seamRows in 1 until TRAY_GRID_SIZE) (boxH * step).toFloat() / (seamRows + 1) else -1f

        return SlotBlob(
            mask = mask,
            w = sw,
            h = sh,
            minX = minX,
            minY = minY,
            maxX = maxX,
            maxY = maxY,
            step = step,
            unitEstX = estX,
            unitEstY = estY
        )
    }

    private fun countInternalValleys(
        mask: BooleanArray,
        lum: FloatArray,
        sw: Int,
        sh: Int,
        minX: Int,
        maxX: Int,
        minY: Int,
        maxY: Int,
        horizontal: Boolean
    ): Int {
        val length = if (horizontal) (maxX - minX + 1) else (maxY - minY + 1)
        val span = if (horizontal) (maxY - minY + 1) else (maxX - minX + 1)
        if (length < 14 || span < 5) return 0

        val profile = FloatArray(length)
        for (i in 0 until length) {
            var sumLum = 0f
            var count = 0
            for (j in 0 until span) {
                val x = if (horizontal) minX + i else minX + j
                val y = if (horizontal) minY + j else minY + i
                if (x in 0 until sw && y in 0 until sh) {
                    val idx = y * sw + x
                    if (mask[idx]) {
                        sumLum += lum[idx]
                        count++
                    }
                }
            }
            profile[i] = if (count > 0) sumLum / count else 0f
        }

        val smooth = FloatArray(length)
        for (i in 0 until length) {
            val a = profile[max(0, i - 1)]
            val b = profile[i]
            val c = profile[min(length - 1, i + 1)]
            smooth[i] = (a + b * 2f + c) / 4f
        }

        val validVals = smooth.filter { it > 1f }
        if (validVals.isEmpty()) return 0
        val avg = validVals.average().toFloat()
        if (avg <= 10f) return 0

        // Lebih sensitif menangkap celah tipis di balok 1x4, 1x5, dan 3x3
        val dipThresh = avg * 0.86f
        val minSpacing = max(4, length / 7)
        val margin = max(2, length / 18)
        var lastValley = -minSpacing
        var valleys = 0
        for (i in margin until (length - margin)) {
            if (smooth[i] < dipThresh &&
                smooth[i] <= smooth[i - 1] &&
                smooth[i] <= smooth[i + 1] &&
                (i - lastValley) >= minSpacing
            ) {
                valleys++
                lastValley = i
            }
        }
        return valleys
    }

    private fun matchBestShape(blob: SlotBlob, globalUnitPx: Float): BlockShape? {
        val realBoxW = blob.boxW * blob.step
        val realBoxH = blob.boxH * blob.step
        val blobAspect = realBoxW.toFloat() / max(1, realBoxH).toFloat()

        var bestShape: BlockShape? = null
        var bestScore = -1e9

        for (shape in ShapeCatalog.ALL) {
            val shapeAspect = shape.width.toFloat() / shape.height.toFloat()
            val aspectRatio = max(blobAspect / shapeAspect, shapeAspect / blobAspect)
            if (aspectRatio > 1.52f) continue

            var tp = 0f
            var fp = 0f
            var fn = 0f
            var matchPenalty = 0f
            val cw = blob.boxW.toFloat() / shape.width.toFloat()
            val ch = blob.boxH.toFloat() / shape.height.toFloat()

            for (r in 0 until shape.height) {
                for (c in 0 until shape.width) {
                    val x0 = (blob.minX + c * cw + cw * 0.14f).toInt().coerceIn(blob.minX, blob.maxX)
                    val x1 = (blob.minX + (c + 1) * cw - cw * 0.14f).toInt().coerceIn(x0 + 1, blob.maxX + 1)
                    val y0 = (blob.minY + r * ch + ch * 0.14f).toInt().coerceIn(blob.minY, blob.maxY)
                    val y1 = (blob.minY + (r + 1) * ch - ch * 0.14f).toInt().coerceIn(y0 + 1, blob.maxY + 1)
                    var fg = 0
                    var tot = 0
                    for (y in y0 until y1) {
                        for (x in x0 until x1) {
                            if (blob.mask[y * blob.w + x]) fg++
                            tot++
                        }
                    }
                    val fill = if (tot > 0) fg.toFloat() / tot else 0f
                    val expected = shape.matrix[r][c]
                    if (expected) {
                        tp += fill
                        fn += (1f - fill)
                        if (fill < 0.35f) matchPenalty += 1.2f
                    } else {
                        fp += fill
                        if (fill > 0.45f) matchPenalty += 1.4f
                    }
                }
            }

            val iou = tp / max(0.01f, tp + fp + fn)
            val impliedUnitW = realBoxW.toFloat() / shape.width.toFloat()
            val impliedUnitH = realBoxH.toFloat() / shape.height.toFloat()
            val impliedUnit = (impliedUnitW + impliedUnitH) / 2f
            val sizeDiff = abs(impliedUnit - globalUnitPx) / max(8f, globalUnitPx)

            val isLongPiece = shape.width >= 4 || shape.height >= 4
            var seamBonus = 0f
            if (blob.unitEstX > 6f) {
                val estCols = (realBoxW / blob.unitEstX).roundToInt().coerceIn(1, TRAY_GRID_SIZE)
                if (shape.width == estCols) seamBonus += if (isLongPiece) 0.28f else 0.22f
            }
            if (blob.unitEstY > 6f) {
                val estRows = (realBoxH / blob.unitEstY).roundToInt().coerceIn(1, TRAY_GRID_SIZE)
                if (shape.height == estRows) seamBonus += if (isLongPiece) 0.28f else 0.22f
            }

            val sizePenaltyWeight = if (isLongPiece) 1.35 else 1.15
            val score = iou * 1.45 -
                (aspectRatio - 1f) * 0.45 -
                sizeDiff * sizePenaltyWeight -
                matchPenalty * 0.25 +
                seamBonus

            if (score > bestScore) {
                bestScore = score
                bestShape = shape
            }
        }

        return if (bestScore > 0.35) bestShape else null
    }

    private fun rgbDistance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Double {
        val dr = r1 - r2
        val dg = g1 - g2
        val db = b1 - b2
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun luminance(r: Int, g: Int, b: Int): Double =
        0.299 * r + 0.587 * g + 0.114 * b
}
