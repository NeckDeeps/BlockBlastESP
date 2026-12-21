package com.inor.blockblastesp

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

data class DetectionResult(
    val boardMask: Long,
    val trayShapes: List<BlockShape?>,
    val occupiedCount: Int,
    val traySignature: Int
) {
    /** Kunci untuk membandingkan dua hasil scan (dipakai untuk cek kestabilan frame). */
    fun stateKey(): String =
        "$boardMask|" + trayShapes.joinToString(",") { it?.id?.toString() ?: "-" }
}

object BoardDetector {

    const val TRAY_SLOTS = 3
    const val TRAY_GRID_SIZE = 5

    // Ukuran 1 petak di tray dibanding 1 petak papan (di game ini ~0.45). Dipelajari otomatis.
    private const val DEFAULT_TRAY_RATIO = 0.45f

    @Volatile
    private var learnedTrayRatio = DEFAULT_TRAY_RATIO

    // Warna petak kosong terakhir yang terbaca valid (dipakai saat papan hampir penuh)
    @Volatile
    private var lastEmptyRef: IntArray? = null
    private val DEFAULT_EMPTY = intArrayOf(32, 38, 82)

    private val SHAPE_BY_KEY: Map<String, BlockShape> by lazy {
        ShapeCatalog.ALL.associateBy { shapeKey(it.matrix) }
    }

    private fun shapeKey(m: Array<BooleanArray>): String {
        val sb = StringBuilder()
        sb.append(m.size).append('x').append(m[0].size).append(':')
        for (row in m) for (v in row) sb.append(if (v) '1' else '0')
        return sb.toString()
    }

    // ------------------------------------------------------------------
    // Signature tray (untuk deteksi perubahan). Kuantisasi lebih kasar
    // supaya tidak "goyang" karena animasi kecil.
    // ------------------------------------------------------------------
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
                val rq = Color.red(px) / 40
                val gq = Color.green(px) / 40
                val bq = Color.blue(px) / 40
                hash = hash * 31 + (rq * 64 + gq * 8 + bq)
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

    // ------------------------------------------------------------------
    // PAPAN 8x8
    // ------------------------------------------------------------------
    private fun detectBoard(bitmap: Bitmap, rect: RectF, sensitivity: Int): Long {
        val cellW = rect.width() / 8f
        val cellH = rect.height() / 8f
        if (cellW < 2f || cellH < 2f) return 0L

        val rr = IntArray(64)
        val gg = IntArray(64)
        val bb = IntArray(64)

        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val idx = r * 8 + c
                val cx = rect.left + (c + 0.5f) * cellW
                val cy = rect.top + (r + 0.5f) * cellH
                // Median 5x5 -> tahan terhadap ikon bintang/permata di tengah petak
                val med = medianColor(bitmap, cx, cy, cellW * 0.22f, cellH * 0.22f)
                rr[idx] = med[0]
                gg[idx] = med[1]
                bb[idx] = med[2]
            }
        }

        val ref = chooseEmptyRef(rr, gg, bb)

        val threshold = max(28.0, sensitivity * 1.15)
        var mask = 0L
        for (idx in 0 until 64) {
            val dist = rgbDistance(rr[idx], gg[idx], bb[idx], ref[0], ref[1], ref[2])
            if (dist > threshold) mask = mask or (1L shl idx)
        }
        return mask
    }

    /**
     * Cari warna petak kosong TANPA mengandalkan tema/skin tertentu.
     * Petak kosong = kelompok warna yang sama persis di banyak petak, dan paling gelap.
     */
    private fun chooseEmptyRef(rr: IntArray, gg: IntArray, bb: IntArray): IntArray {
        val tol2 = 16.0 * 16.0
        fun d2(i: Int, r: Int, g: Int, b: Int): Double {
            val dr = rr[i] - r
            val dg = gg[i] - g
            val db = bb[i] - b
            return (dr * dr + dg * dg + db * db).toDouble()
        }

        // 1) Skin tidak berubah: pakai referensi terakhir jika masih cocok dengan >= 2 petak
        val last = lastEmptyRef
        if (last != null) {
            val members = (0 until 64).filter { d2(it, last[0], last[1], last[2]) < tol2 }
            if (members.size >= 2) {
                val res = intArrayOf(
                    median(members.map { rr[it] }),
                    median(members.map { gg[it] }),
                    median(members.map { bb[it] })
                )
                lastEmptyRef = res
                return res
            }
        }

        // 2) Cari kelompok warna terbesar; pilih yang paling gelap di antara yang cukup besar
        val cnt = IntArray(64)
        for (i in 0 until 64) {
            for (j in 0 until 64) {
                if (d2(j, rr[i], gg[i], bb[i]) < tol2) cnt[i]++
            }
        }
        val maxCnt = cnt.maxOrNull() ?: 0
        if (maxCnt < 3) return last ?: DEFAULT_EMPTY

        val minCnt = max(3, (maxCnt * 0.3f).toInt())
        var center = -1
        var centerLum = Double.MAX_VALUE
        for (i in 0 until 64) {
            if (cnt[i] < minCnt) continue
            val lum = 0.299 * rr[i] + 0.587 * gg[i] + 0.114 * bb[i]
            if (lum < centerLum) {
                centerLum = lum
                center = i
            }
        }
        if (center < 0) return last ?: DEFAULT_EMPTY

        val members = (0 until 64).filter { d2(it, rr[center], gg[center], bb[center]) < tol2 }
        val res = intArrayOf(
            median(members.map { rr[it] }),
            median(members.map { gg[it] }),
            median(members.map { bb[it] })
        )
        if (members.size >= 6) lastEmptyRef = res
        return res
    }

    private fun medianColor(bitmap: Bitmap, cx: Float, cy: Float, dx: Float, dy: Float): IntArray {
        val rs = IntArray(25)
        val gs = IntArray(25)
        val bs = IntArray(25)
        var k = 0
        for (j in -2..2) {
            for (i in -2..2) {
                val x = (cx + i * dx / 2f).toInt().coerceIn(0, bitmap.width - 1)
                val y = (cy + j * dy / 2f).toInt().coerceIn(0, bitmap.height - 1)
                val p = bitmap.getPixel(x, y)
                rs[k] = Color.red(p)
                gs[k] = Color.green(p)
                bs[k] = Color.blue(p)
                k++
            }
        }
        rs.sort(); gs.sort(); bs.sort()
        return intArrayOf(rs[12], gs[12], bs[12])
    }

    // ------------------------------------------------------------------
    // TRAY: baca grid petak langsung, lalu cocokkan persis ke katalog
    // ------------------------------------------------------------------
    private class Blob(
        val mask: BooleanArray,
        val sw: Int,
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val step: Int
    )

    private class ShapeRead(val shape: BlockShape, val unit: Float, val cost: Float)

    private fun detectTray(
        bitmap: Bitmap,
        trayRect: RectF,
        boardCellPx: Float,
        sensitivity: Int
    ): List<BlockShape?> {
        if (trayRect.width() < 24f || trayRect.height() < 16f) return listOf(null, null, null)

        val bg = estimateTrayBg(bitmap, trayRect)
        val bgDot = (bg[0] * bg[0] + bg[1] * bg[1] + bg[2] * bg[2]).toDouble()

        val prior = boardCellPx * learnedTrayRatio
        val threshold = max(26.0, sensitivity * 1.05)
        val slotW = trayRect.width() / TRAY_SLOTS.toFloat()
        val step = max(1, (prior / 9f).toInt())

        val results = arrayOfNulls<BlockShape>(TRAY_SLOTS)
        val ratios = ArrayList<Float>()

        for (slot in 0 until TRAY_SLOTS) {
            val left = (trayRect.left + slot * slotW).toInt().coerceIn(0, bitmap.width - 2)
            val right = (trayRect.left + (slot + 1) * slotW).toInt().coerceIn(left + 2, bitmap.width)
            val top = trayRect.top.toInt().coerceIn(0, bitmap.height - 2)
            val bottom = trayRect.bottom.toInt().coerceIn(top + 2, bitmap.height)

            val blob = extractBlob(bitmap, left, top, right, bottom, bg, bgDot, threshold, step)
                ?: continue
            val read = readShape(blob, prior) ?: continue
            results[slot] = read.shape
            if (read.cost < 0.10f) ratios.add(read.unit / boardCellPx)
        }

        // Belajar skala tray secara perlahan (stabil, dibatasi 0.38..0.52)
        if (ratios.isNotEmpty()) {
            val sorted = ratios.sorted()
            val med = sorted[sorted.size / 2]
            if (med in 0.38f..0.52f) {
                learnedTrayRatio = (learnedTrayRatio * 0.7f + med * 0.3f).coerceIn(0.38f, 0.52f)
            }
        }
        return results.toList()
    }

    private fun estimateTrayBg(bitmap: Bitmap, rect: RectF): IntArray {
        val rs = ArrayList<Int>()
        val gs = ArrayList<Int>()
        val bs = ArrayList<Int>()
        val nx = 32
        val ny = 12
        for (j in 0 until ny) {
            for (i in 0 until nx) {
                val x = (rect.left + (i + 0.5f) / nx * rect.width()).toInt().coerceIn(0, bitmap.width - 1)
                val y = (rect.top + (j + 0.5f) / ny * rect.height()).toInt().coerceIn(0, bitmap.height - 1)
                val p = bitmap.getPixel(x, y)
                rs.add(Color.red(p)); gs.add(Color.green(p)); bs.add(Color.blue(p))
            }
        }
        // Balok menempati area kecil, jadi median = warna latar tray
        return intArrayOf(median(rs), median(gs), median(bs))
    }

    /**
     * Bayangan balok = warna latar yang sekadar digelapkan (searah dengan warna latar).
     * Balok asli (hijau di latar krem, biru di latar biru, dst.) tidak searah dengan latar.
     */
    private fun isShadow(r: Int, g: Int, b: Int, bg: IntArray, bgDot: Double): Boolean {
        if (bgDot <= 0.0) return false
        val k = (r * bg[0] + g * bg[1] + b * bg[2]) / bgDot
        if (k < 0.45 || k > 0.99) return false
        val dr = r - k * bg[0]
        val dg = g - k * bg[1]
        val db = b - k * bg[2]
        return sqrt(dr * dr + dg * dg + db * db) < 14.0
    }

    private fun extractBlob(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        bg: IntArray,
        bgDot: Double,
        threshold: Double,
        step: Int
    ): Blob? {
        val sw = (right - left) / step
        val sh = (bottom - top) / step
        if (sw < 6 || sh < 6) return null

        val mask = BooleanArray(sw * sh)
        var fg = 0

        for (y in 0 until sh) {
            val py = (top + y * step).coerceIn(0, bitmap.height - 1)
            for (x in 0 until sw) {
                val px = (left + x * step).coerceIn(0, bitmap.width - 1)
                val c = bitmap.getPixel(px, py)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                if (rgbDistance(r, g, b, bg[0], bg[1], bg[2]) > threshold &&
                    !isShadow(r, g, b, bg, bgDot)
                ) {
                    mask[y * sw + x] = true
                    fg++
                }
            }
        }
        if (fg < 12) return null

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
        // Abaikan baris/kolom noise (kurang dari 15% dari yang terpadat)
        val colMin = max(2, ((colCount.maxOrNull() ?: 0) * 0.15f).toInt())
        val rowMin = max(2, ((rowCount.maxOrNull() ?: 0) * 0.15f).toInt())
        val minX = colCount.indexOfFirst { it >= colMin }
        val maxX = colCount.indexOfLast { it >= colMin }
        val minY = rowCount.indexOfFirst { it >= rowMin }
        val maxY = rowCount.indexOfLast { it >= rowMin }
        if (minX < 0 || maxX <= minX || minY < 0 || maxY <= minY) return null

        return Blob(mask, sw, minX, maxX, minY, maxY, step)
    }

    /**
     * 1) Tentukan jumlah kolom (nw) & baris (nh) petak: petak harus persegi
     *    dan ukurannya mendekati ukuran yang diharapkan (prior).
     * 2) Baca setiap petak (terisi / kosong) di bagian tengahnya.
     * 3) Cocokkan matriks hasil bacaan persis ke katalog bentuk.
     */
    private fun readShape(blob: Blob, prior: Float): ShapeRead? {
        val step = blob.step
        val w = (blob.maxX - blob.minX + 1) * step.toFloat()
        val h = (blob.maxY - blob.minY + 1) * step.toFloat()

        var bestNw = 1
        var bestNh = 1
        var bestCost = Float.MAX_VALUE
        for (nh in 1..TRAY_GRID_SIZE) {
            for (nw in 1..TRAY_GRID_SIZE) {
                val uw = w / nw
                val uh = h / nh
                val u = (uw + uh) / 2f
                val cost = abs(uw - uh) / u * 2f + abs(ln(u / prior))
                if (cost < bestCost) {
                    bestCost = cost
                    bestNw = nw
                    bestNh = nh
                }
            }
        }
        if (bestCost > 0.9f) return null

        val cwS = w / bestNw / step   // lebar petak dalam satuan sampel
        val chS = h / bestNh / step
        val m = Array(bestNh) { BooleanArray(bestNw) }

        for (r in 0 until bestNh) {
            for (c in 0 until bestNw) {
                val x0 = (blob.minX + (c + 0.25f) * cwS).toInt().coerceIn(0, blob.sw - 1)
                val x1 = (blob.minX + (c + 0.75f) * cwS).toInt().coerceIn(x0 + 1, blob.sw)
                val sh = blob.mask.size / blob.sw
                val y0 = (blob.minY + (r + 0.25f) * chS).toInt().coerceIn(0, sh - 1)
                val y1 = (blob.minY + (r + 0.75f) * chS).toInt().coerceIn(y0 + 1, sh)
                var fg = 0
                var tot = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        if (blob.mask[y * blob.sw + x]) fg++
                        tot++
                    }
                }
                m[r][c] = tot > 0 && fg.toFloat() / tot > 0.5f
            }
        }

        val unit = (w / bestNw + h / bestNh) / 2f
        SHAPE_BY_KEY[shapeKey(m)]?.let { return ShapeRead(it, unit, bestCost) }

        // Cadangan: bentuk dengan ukuran sama dan selisih maksimal 1 petak
        var cand: BlockShape? = null
        var bestHam = Int.MAX_VALUE
        for (s in ShapeCatalog.ALL) {
            if (s.width != bestNw || s.height != bestNh) continue
            var ham = 0
            for (r in 0 until bestNh) for (c in 0 until bestNw) {
                if (s.matrix[r][c] != m[r][c]) ham++
            }
            if (ham < bestHam) {
                bestHam = ham
                cand = s
            }
        }
        return if (cand != null && bestHam <= 1) ShapeRead(cand, unit, bestCost + 0.2f) else null
    }

    // ------------------------------------------------------------------
    private fun median(list: List<Int>): Int {
        val s = list.sorted()
        return s[s.size / 2]
    }

    private fun rgbDistance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Double {
        val dr = r1 - r2
        val dg = g1 - g2
        val db = b1 - b2
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }
}
