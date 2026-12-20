package com.inor.blockblastesp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class ShapePickerOverlayView(
    context: Context,
    slotIndex: Int,
    private val onPicked: (BlockShape?) -> Unit,
    private val onDismiss: () -> Unit
) : LinearLayout(context) {

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.argb(180, 5, 9, 22))
        gravity = Gravity.CENTER
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        setOnClickListener { onDismiss() }

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_panel_float)
            setPadding(pad, pad, pad, pad)
            isClickable = true
        }

        val title = TextView(context).apply {
            text = "Pilih Bentuk Slot ${slotIndex + 1}"
            setTextColor(Color.parseColor("#FF00E5FF"))
            textSize = 15f
            paint.isFakeBoldText = true
        }
        card.addView(title)

        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * resources.displayMetrics.density).toInt()
            }
        }

        val btnEmpty = Button(context).apply {
            text = "Kosongkan Slot"
            isAllCaps = false
            setTextColor(Color.parseColor("#FFFF4D6A"))
            setBackgroundResource(R.drawable.bg_chip)
            layoutParams = LayoutParams(0, (38 * resources.displayMetrics.density).toInt(), 1f).apply {
                marginEnd = (6 * resources.displayMetrics.density).toInt()
            }
            setOnClickListener { onPicked(null) }
        }
        val btnClose = Button(context).apply {
            text = "Tutup"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_chip)
            layoutParams = LayoutParams(0, (38 * resources.displayMetrics.density).toInt(), 1f)
            setOnClickListener { onDismiss() }
        }
        topRow.addView(btnEmpty)
        topRow.addView(btnClose)
        card.addView(topRow)

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                (330 * resources.displayMetrics.density).toInt()
            ).apply {
                topMargin = (10 * resources.displayMetrics.density).toInt()
            }
        }

        val grid = GridLayout(context).apply {
            columnCount = 5
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        val cellSize = (54 * resources.displayMetrics.density).toInt()
        val margin = (4 * resources.displayMetrics.density).toInt()

        for (shape in ShapeCatalog.ALL) {
            val item = MiniShapeView(context, shape, Color.parseColor("#FF00E5FF")).apply {
                setBackgroundResource(R.drawable.bg_chip)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = cellSize
                    height = cellSize
                    setMargins(margin, margin, margin, margin)
                }
                setOnClickListener { onPicked(shape) }
            }
            grid.addView(item)
        }

        scroll.addView(grid)
        card.addView(scroll)

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}

class MiniShapeView(
    context: Context,
    var shape: BlockShape? = null,
    var accentColor: Int = Color.parseColor("#FF00E5FF")
) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF6878A8")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val tmpRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = shape
        if (s == null) {
            dashPaint.textSize = height * 0.42f
            val base = height / 2f - (dashPaint.descent() + dashPaint.ascent()) / 2f
            canvas.drawText("–", width / 2f, base, dashPaint)
            return
        }

        val pad = minOf(width, height) * 0.16f
        val availW = width - pad * 2f
        val availH = height - pad * 2f
        val cellSize = minOf(availW / s.width.toFloat(), availH / s.height.toFloat())
        val startX = (width - cellSize * s.width) / 2f
        val startY = (height - cellSize * s.height) / 2f
        val gap = (cellSize * 0.11f).coerceAtLeast(1f)

        fillPaint.color = accentColor
        for (cell in s.cells) {
            tmpRect.set(
                startX + cell.c * cellSize + gap,
                startY + cell.r * cellSize + gap,
                startX + (cell.c + 1) * cellSize - gap,
                startY + (cell.r + 1) * cellSize - gap
            )
            canvas.drawRoundRect(tmpRect, gap * 1.4f, gap * 1.4f, fillPaint)
        }
    }
}
