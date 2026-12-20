package com.inor.blockblastesp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max

class CalibrationOverlayView(
    context: Context,
    initialBoard: RectF,
    initialTray: RectF,
    private val onSave: (board: RectF, tray: RectF) -> Unit,
    private val onReset: () -> Pair<RectF, RectF>,
    private val onCancel: () -> Unit
) : View(context) {

    private val boardRect = RectF(initialBoard)
    private val trayRect = RectF(initialTray)

    private val density = resources.displayMetrics.density
    private val handleRadius = 24f * density

    private val btnSaveRect = RectF()
    private val btnResetRect = RectF()
    private val btnCancelRect = RectF()

    private var activeTarget = Target.NONE
    private var lastX = 0f
    private var lastY = 0f

    private enum class Target {
        NONE, BOARD_MOVE, BOARD_BR, BOARD_TL, TRAY_MOVE, TRAY_BR, TRAY_TL
    }

    private val dimPaint = Paint().apply { color = Color.argb(105, 6, 10, 24) }
    private val boardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FF00F0FF")
        strokeWidth = 2.6f * density
    }
    private val trayStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFFFE655")
        strokeWidth = 2.6f * density
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(120, 0, 240, 255)
        strokeWidth = 1f * density
    }
    private val trayGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(95, 255, 230, 85)
        strokeWidth = 0.9f * density
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(190, 255, 230, 85)
        strokeWidth = 1.6f * density
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val barStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FF00E5FF")
        strokeWidth = 1.4f * density
    }
    private val btnFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val barW = w * 0.90f
        val barH = 48f * density
        val left = (w - barW) / 2f
        val top = max(52f * density, h * 0.06f)
        val gap = 10f * density
        val bw = (barW - gap * 2) / 3f
        btnCancelRect.set(left, top, left + bw, top + barH)
        btnResetRect.set(left + bw + gap, top, left + bw * 2 + gap, top + barH)
        btnSaveRect.set(left + (bw + gap) * 2, top, left + barW, top + barH)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)

        // Papan 8x8
        canvas.drawRect(boardRect, boardStroke)
        val cw = boardRect.width() / 8f
        val ch = boardRect.height() / 8f
        for (i in 1..7) {
            canvas.drawLine(boardRect.left + i * cw, boardRect.top, boardRect.left + i * cw, boardRect.bottom, gridPaint)
            canvas.drawLine(boardRect.left, boardRect.top + i * ch, boardRect.right, boardRect.top + i * ch, gridPaint)
        }
        labelPaint.color = Color.parseColor("#FF00F0FF")
        canvas.drawText("PAPAN 8×8 (geser kotak / sudut)", boardRect.centerX(), boardRect.top - 8f * density, labelPaint)

        drawHandle(canvas, boardRect.left, boardRect.top, Color.parseColor("#FF00F0FF"))
        drawHandle(canvas, boardRect.right, boardRect.bottom, Color.parseColor("#FF00F0FF"))

        // Area 3 Balok dengan Grid 5x5 di masing-masing slot
        canvas.drawRect(trayRect, trayStroke)
        val sw = trayRect.width() / 3f
        val gridCount = 5
        val cellW = sw / gridCount.toFloat()
        val cellH = trayRect.height() / gridCount.toFloat()

        // Garis dalam grid 5x5 untuk tiap slot (Slot 1 | 2 | 3)
        for (slot in 0 until 3) {
            val slotLeft = trayRect.left + slot * sw
            for (i in 1 until gridCount) {
                val gx = slotLeft + i * cellW
                canvas.drawLine(gx, trayRect.top, gx, trayRect.bottom, trayGridPaint)
            }
        }
        for (j in 1 until gridCount) {
            val gy = trayRect.top + j * cellH
            canvas.drawLine(trayRect.left, gy, trayRect.right, gy, trayGridPaint)
        }

        // Garis pemisah putus-putus antar slot
        canvas.drawLine(trayRect.left + sw, trayRect.top, trayRect.left + sw, trayRect.bottom, dividerPaint)
        canvas.drawLine(trayRect.left + sw * 2, trayRect.top, trayRect.left + sw * 2, trayRect.bottom, dividerPaint)

        labelPaint.color = Color.parseColor("#FFFFE655")
        canvas.drawText("AREA 3 BALOK (Grid 5×5)", trayRect.centerX(), trayRect.top - 8f * density, labelPaint)

        drawHandle(canvas, trayRect.left, trayRect.top, Color.parseColor("#FFFFE655"))
        drawHandle(canvas, trayRect.right, trayRect.bottom, Color.parseColor("#FFFFE655"))

        drawButton(canvas, btnCancelRect, "BATAL", Color.parseColor("#FF331B2A"), Color.parseColor("#FFFF4D6A"))
        drawButton(canvas, btnResetRect, "RESET", Color.parseColor("#FF1F2B50"), Color.parseColor("#FFE0ECFF"))
        drawButton(canvas, btnSaveRect, "SIMPAN", Color.parseColor("#FF00C2FF"), Color.parseColor("#FF05101F"))
    }

    private fun drawHandle(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        btnFillPaint.color = color
        canvas.drawCircle(cx, cy, 11f * density, btnFillPaint)
        btnFillPaint.color = Color.parseColor("#FF0C1226")
        canvas.drawCircle(cx, cy, 5f * density, btnFillPaint)
    }

    private fun drawButton(canvas: Canvas, rect: RectF, text: String, bg: Int, fg: Int) {
        btnFillPaint.color = bg
        canvas.drawRoundRect(rect, 12f * density, 12f * density, btnFillPaint)
        barStrokePaint.color = fg
        canvas.drawRoundRect(rect, 12f * density, 12f * density, barStrokePaint)
        labelPaint.color = fg
        val base = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(text, rect.centerX(), base, labelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                when {
                    btnCancelRect.contains(x, y) -> {
                        onCancel(); return true
                    }
                    btnResetRect.contains(x, y) -> {
                        val (nb, nt) = onReset()
                        boardRect.set(nb)
                        trayRect.set(nt)
                        invalidate()
                        return true
                    }
                    btnSaveRect.contains(x, y) -> {
                        onSave(RectF(boardRect), RectF(trayRect)); return true
                    }
                }

                activeTarget = when {
                    near(x, y, boardRect.right, boardRect.bottom) -> Target.BOARD_BR
                    near(x, y, boardRect.left, boardRect.top) -> Target.BOARD_TL
                    near(x, y, trayRect.right, trayRect.bottom) -> Target.TRAY_BR
                    near(x, y, trayRect.left, trayRect.top) -> Target.TRAY_TL
                    boardRect.contains(x, y) -> Target.BOARD_MOVE
                    trayRect.contains(x, y) -> Target.TRAY_MOVE
                    else -> Target.NONE
                }
                lastX = x
                lastY = y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = x - lastX
                val dy = y - lastY
                val minBoard = 120f * density
                val minTrayW = 140f * density
                val minTrayH = 48f * density

                when (activeTarget) {
                    Target.BOARD_MOVE -> moveRect(boardRect, dx, dy)
                    Target.BOARD_BR -> {
                        boardRect.right = (boardRect.right + dx).coerceIn(boardRect.left + minBoard, width.toFloat())
                        boardRect.bottom = (boardRect.bottom + dy).coerceIn(boardRect.top + minBoard, height.toFloat())
                    }
                    Target.BOARD_TL -> {
                        boardRect.left = (boardRect.left + dx).coerceIn(0f, boardRect.right - minBoard)
                        boardRect.top = (boardRect.top + dy).coerceIn(0f, boardRect.bottom - minBoard)
                    }
                    Target.TRAY_MOVE -> moveRect(trayRect, dx, dy)
                    Target.TRAY_BR -> {
                        trayRect.right = (trayRect.right + dx).coerceIn(trayRect.left + minTrayW, width.toFloat())
                        trayRect.bottom = (trayRect.bottom + dy).coerceIn(trayRect.top + minTrayH, height.toFloat())
                    }
                    Target.TRAY_TL -> {
                        trayRect.left = (trayRect.left + dx).coerceIn(0f, trayRect.right - minTrayW)
                        trayRect.top = (trayRect.top + dy).coerceIn(0f, trayRect.bottom - minTrayH)
                    }
                    Target.NONE -> {}
                }
                lastX = x
                lastY = y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeTarget = Target.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun moveRect(rect: RectF, dx: Float, dy: Float) {
        val w = rect.width()
        val h = rect.height()
        rect.offset(dx, dy)
        if (rect.left < 0f) { rect.left = 0f; rect.right = w }
        if (rect.right > width) { rect.right = width.toFloat(); rect.left = width - w }
        if (rect.top < 0f) { rect.top = 0f; rect.bottom = h }
        if (rect.bottom > height) { rect.bottom = height.toFloat(); rect.top = height - h }
    }

    private fun near(x: Float, y: Float, tx: Float, ty: Float): Boolean =
        abs(x - tx) <= handleRadius && abs(y - ty) <= handleRadius
}
