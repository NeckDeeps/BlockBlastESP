package com.inor.blockblastesp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

class EspOverlayView(context: Context) : View(context) {

    private var boardRect = RectF()
    private var trayRect = RectF()
    private var moves: List<PlacedMove> = emptyList()
    private var showOrderNumbers = true
    private var stepMode = false
    private var currentStepIndex = 0
    private var strokeWidthDp = 2.8f
    private var showLines = true

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val trayBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(170, 0, 229, 255)
    }

    private val trayGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(95, 255, 255, 255)
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(215, 10, 16, 36)
    }

    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun update(
        board: RectF,
        tray: RectF,
        solutionMoves: List<PlacedMove>,
        showNumbers: Boolean,
        useStepMode: Boolean,
        stepIdx: Int,
        strokeDp: Float,
        visibleLines: Boolean
    ) {
        boardRect.set(board)
        trayRect.set(tray)
        moves = solutionMoves
        showOrderNumbers = showNumbers
        stepMode = useStepMode
        currentStepIndex = stepIdx
        strokeWidthDp = strokeDp
        showLines = visibleLines
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!showLines) return

        val density = resources.displayMetrics.density

        // Gambar grid 5x5 di dalam 3 kotak tray di bawah
        if (trayRect.width() > 24f && trayRect.height() > 16f) {
            drawTrayGrid(canvas, density)
        }

        if (moves.isEmpty() || boardRect.width() <= 10f) return

        val baseStroke = strokeWidthDp * density
        val cellW = boardRect.width() / 8f
        val cellH = boardRect.height() / 8f

        val toDraw = if (stepMode) {
            listOfNotNull(moves.getOrNull(currentStepIndex.coerceIn(0, moves.lastIndex)))
        } else {
            moves
        }

        toDraw.forEachIndexed { drawIdx, move ->
            val color = move.color
            val inset = (1.6f + drawIdx * 2.1f) * density

            fillPaint.color = Color.argb(24, Color.red(color), Color.green(color), Color.blue(color))
            for (cell in move.shape.cells) {
                val l = boardRect.left + (move.col + cell.c) * cellW + inset
                val t = boardRect.top + (move.row + cell.r) * cellH + inset
                val r = boardRect.left + (move.col + cell.c + 1) * cellW - inset
                val b = boardRect.top + (move.row + cell.r + 1) * cellH - inset
                canvas.drawRect(l, t, r, b, fillPaint)
            }

            glowPaint.color = Color.argb(72, Color.red(color), Color.green(color), Color.blue(color))
            glowPaint.strokeWidth = baseStroke * 2.3f
            linePaint.color = color
            linePaint.strokeWidth = baseStroke

            val shapeSet = move.shape.cellSet
            for (cell in move.shape.cells) {
                val x0 = boardRect.left + (move.col + cell.c) * cellW
                val x1 = boardRect.left + (move.col + cell.c + 1) * cellW
                val y0 = boardRect.top + (move.row + cell.r) * cellH
                val y1 = boardRect.top + (move.row + cell.r + 1) * cellH

                val hasTop = Cell(cell.r - 1, cell.c) in shapeSet
                val hasBottom = Cell(cell.r + 1, cell.c) in shapeSet
                val hasLeft = Cell(cell.r, cell.c - 1) in shapeSet
                val hasRight = Cell(cell.r, cell.c + 1) in shapeSet

                val l = if (hasLeft) x0 else x0 + inset
                val r = if (hasRight) x1 else x1 - inset
                val t = if (hasTop) y0 else y0 + inset
                val b = if (hasBottom) y1 else y1 - inset

                if (!hasTop) drawEdge(canvas, l, t, r, t)
                if (!hasBottom) drawEdge(canvas, l, b, r, b)
                if (!hasLeft) drawEdge(canvas, l, t, l, b)
                if (!hasRight) drawEdge(canvas, r, t, r, b)
            }

            if (showOrderNumbers) {
                val avgR = move.shape.cells.map { it.r }.average()
                val avgC = move.shape.cells.map { it.c }.average()
                val anchor = move.shape.cells.minByOrNull { cell ->
                    (cell.r - avgR) * (cell.r - avgR) + (cell.c - avgC) * (cell.c - avgC)
                } ?: move.shape.cells.first()

                val bx = boardRect.left + (move.col + anchor.c + 0.5f) * cellW
                val by = boardRect.top + (move.row + anchor.r + 0.5f) * cellH
                val radius = (minOf(cellW, cellH) * 0.25f).coerceIn(10f * density, 16f * density)

                badgeStrokePaint.color = color
                badgeStrokePaint.strokeWidth = 1.6f * density
                canvas.drawCircle(bx, by, radius, badgeBgPaint)
                canvas.drawCircle(bx, by, radius, badgeStrokePaint)

                textPaint.color = color
                textPaint.textSize = radius * 1.18f
                val baseline = by - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(move.order.toString(), bx, baseline, textPaint)
            }
        }
    }

    private fun drawTrayGrid(canvas: Canvas, density: Float) {
        val slots = BoardDetector.TRAY_SLOTS
        val gridSize = BoardDetector.TRAY_GRID_SIZE
        val slotW = trayRect.width() / slots.toFloat()

        trayBorderPaint.strokeWidth = 1.6f * density
        trayGridPaint.strokeWidth = 0.9f * density

        for (slot in 0 until slots) {
            val sLeft = trayRect.left + slot * slotW + slotW * 0.02f
            val sRight = trayRect.left + (slot + 1) * slotW - slotW * 0.02f
            val sTop = trayRect.top
            val sBottom = trayRect.bottom
            val sWidth = sRight - sLeft
            val sHeight = sBottom - sTop

            // Kotak luar masing-masing slot
            canvas.drawRect(sLeft, sTop, sRight, sBottom, trayBorderPaint)

            // Garis dalam grid 5x5
            for (i in 1 until gridSize) {
                val gx = sLeft + (sWidth * i / gridSize.toFloat())
                canvas.drawLine(gx, sTop, gx, sBottom, trayGridPaint)

                val gy = sTop + (sHeight * i / gridSize.toFloat())
                canvas.drawLine(sLeft, gy, sRight, gy, trayGridPaint)
            }
        }
    }

    private fun drawEdge(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        canvas.drawLine(x1, y1, x2, y2, glowPaint)
        canvas.drawLine(x1, y1, x2, y2, linePaint)
    }
}
