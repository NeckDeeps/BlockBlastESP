package com.inor.blockblastesp

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class FloatingControlView(
    context: Context,
    private val onMoveBy: (dx: Int, dy: Int) -> Unit,
    private val onScanClick: () -> Unit,
    private val onAutoToggle: () -> Unit,
    private val onStepToggle: () -> Unit,
    private val onNextStep: () -> Unit,
    private val onCalibrateClick: () -> Unit,
    private val onEyeToggle: () -> Unit,
    private val onSlotClick: (slotIdx: Int) -> Unit,
    private val onCloseClick: () -> Unit
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val bubbleView: TextView
    private val panelView: LinearLayout
    private val tvStatus: TextView
    private val btnAuto: TextView
    private val btnStep: TextView
    private val btnNext: TextView
    private val btnEye: TextView
    private val slotViews = ArrayList<MiniShapeView>(3)

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    init {
        orientation = VERTICAL

        // Tombol bubble saat mode Hide
        bubbleView = TextView(context).apply {
            text = "ESP"
            textSize = 11f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FF00F0FF"))
            setBackgroundResource(R.drawable.bg_bubble)
            val size = (48 * dp).toInt()
            layoutParams = LayoutParams(size, size)
            visibility = View.GONE
        }
        attachDragAndTap(bubbleView) { setExpanded(true) }
        addView(bubbleView)

        // Kunci lebar panel agar selalu konsisten & tidak berubah-ubah
        val fixedPanelW = (312 * dp).toInt()
        panelView = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_panel_float)
            val pH = (8 * dp).toInt()
            val pV = (7 * dp).toInt()
            setPadding(pH, pV, pH, pV)
            layoutParams = LayoutParams(fixedPanelW, LayoutParams.WRAP_CONTENT)
        }

        val row1 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (30 * dp).toInt())
        }

        val handle = TextView(context).apply {
            text = "⋮⋮"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FF7A8CC2"))
            layoutParams = LayoutParams((18 * dp).toInt(), LayoutParams.MATCH_PARENT).apply {
                marginEnd = (3 * dp).toInt()
            }
        }
        attachDragAndTap(handle) {}
        row1.addView(handle)

        row1.addView(chip("SCAN", active = true) { onScanClick() })
        btnAuto = chip("AUTO", active = true) { onAutoToggle() }
        row1.addView(btnAuto)
        btnStep = chip("ALL", active = false) { onStepToggle() }
        row1.addView(btnStep)
        btnNext = chip("▶", active = false, minW = 24) { onNextStep() }.apply { visibility = View.GONE }
        row1.addView(btnNext)
        row1.addView(chip("KAL", active = false) { onCalibrateClick() })
        btnEye = chip("◉", active = true, minW = 26) { onEyeToggle() }
        row1.addView(btnEye)

        // Spacer agar tombol Hide (-) dan Close (x) selalu rata kanan & tidak terjepit
        val spacer = View(context).apply {
            layoutParams = LayoutParams(0, 1, 1f)
        }
        row1.addView(spacer)

        row1.addView(chip("–", active = false, minW = 26) { setExpanded(false) })
        row1.addView(chip("×", active = false, color = "#FFFF4D6A", minW = 26, endMargin = 0) { onCloseClick() })
        panelView.addView(row1)

        val row2 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * dp).toInt()
            }
        }

        val miniSize = (32 * dp).toInt()
        for (i in 0 until 3) {
            val mv = MiniShapeView(context, null, CalibrationStore.PIECE_COLORS[i]).apply {
                setBackgroundResource(R.drawable.bg_chip)
                layoutParams = LayoutParams(miniSize, miniSize).apply {
                    marginEnd = (5 * dp).toInt()
                }
                setOnClickListener { onSlotClick(i) }
            }
            slotViews.add(mv)
            row2.addView(mv)
        }

        // Gunakan weight=1f supaya teks status tidak pernah mengubah ukuran panel
        tvStatus = TextView(context).apply {
            text = "Siap • tekan KAL"
            textSize = 11f
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setTextColor(Color.parseColor("#FFB5C5F0"))
            setPadding((6 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            layoutParams = LayoutParams(0, miniSize, 1f)
        }
        attachDragAndTap(tvStatus) {}
        row2.addView(tvStatus)
        panelView.addView(row2)

        addView(panelView)
    }

    private fun chip(
        label: String,
        active: Boolean,
        color: String = "#FFE8F2FF",
        minW: Int = 0,
        endMargin: Int = 4,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 10f
            isSingleLine = true
            maxLines = 1
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(color))
            setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
            if (minW > 0) {
                minWidth = (minW * dp).toInt()
                setPadding((5 * dp).toInt(), 0, (5 * dp).toInt(), 0)
            } else {
                setPadding((7 * dp).toInt(), 0, (7 * dp).toInt(), 0)
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, (26 * dp).toInt()).apply {
                marginEnd = (endMargin * dp).toInt()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun setExpanded(expand: Boolean) {
        bubbleView.visibility = if (expand) View.GONE else View.VISIBLE
        panelView.visibility = if (expand) View.VISIBLE else View.GONE
    }

    fun updateState(
        autoEnabled: Boolean,
        stepMode: Boolean,
        stepIndex: Int,
        totalSteps: Int,
        showLines: Boolean,
        shapes: List<BlockShape?>,
        moveOrderColors: Map<Int, Int>,
        statusText: String
    ) {
        btnAuto.setBackgroundResource(if (autoEnabled) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnAuto.setTextColor(if (autoEnabled) Color.parseColor("#FF00E5FF") else Color.parseColor("#FF94A3C8"))

        btnStep.text = if (stepMode) "S${(stepIndex + 1).coerceAtMost(totalSteps.coerceAtLeast(1))}" else "ALL"
        btnStep.setBackgroundResource(if (stepMode) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btnNext.visibility = if (stepMode && totalSteps > 1) View.VISIBLE else View.GONE

        btnEye.text = if (showLines) "◉" else "○"
        btnEye.setBackgroundResource(if (showLines) R.drawable.bg_chip_active else R.drawable.bg_chip)

        for (i in 0 until 3) {
            slotViews[i].shape = shapes.getOrNull(i)
            slotViews[i].accentColor = moveOrderColors[i] ?: Color.parseColor("#FF8DA0D0")
            slotViews[i].invalidate()
        }
        tvStatus.text = statusText
    }

    private fun attachDragAndTap(target: View, onTap: () -> Unit) {
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - lastRawX
                    val dy = event.rawY - lastRawY
                    if (abs(event.rawX - downRawX) > 6 * dp || abs(event.rawY - downRawY) > 6 * dp) {
                        dragging = true
                    }
                    if (dragging) onMoveBy(dx.toInt(), dy.toInt())
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) onTap()
                    true
                }
                else -> false
            }
        }
    }
}
