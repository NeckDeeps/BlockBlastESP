package com.inor.blockblastesp

import android.content.Context
import android.graphics.Color
import android.graphics.RectF

class CalibrationStore(context: Context) {
    private val prefs = context.getSharedPreferences("blockblast_esp_prefs", Context.MODE_PRIVATE)

    companion object {
        val PIECE_COLORS = intArrayOf(
            Color.parseColor("#FF00F0FF"),
            Color.parseColor("#FFFF55D8"),
            Color.parseColor("#FFFFE655")
        )
    }

    var autoScan: Boolean
        get() = prefs.getBoolean("auto_scan", true)
        set(value) = prefs.edit().putBoolean("auto_scan", value).apply()

    var showOrderNumbers: Boolean
        get() = prefs.getBoolean("show_order_numbers", true)
        set(value) = prefs.edit().putBoolean("show_order_numbers", value).apply()

    var stepMode: Boolean
        get() = prefs.getBoolean("step_mode", false)
        set(value) = prefs.edit().putBoolean("step_mode", value).apply()

    var strokeWidthDp: Float
        get() = prefs.getFloat("stroke_width_dp", 2.8f).coerceIn(1.2f, 6.0f)
        set(value) = prefs.edit().putFloat("stroke_width_dp", value.coerceIn(1.2f, 6.0f)).apply()

    var sensitivity: Int
        get() = prefs.getInt("sensitivity", 34).coerceIn(15, 85)
        set(value) = prefs.edit().putInt("sensitivity", value.coerceIn(15, 85)).apply()

    fun hasCustomCalibration(): Boolean = prefs.getBoolean("has_cal", false)

    fun getBoardRectPx(screenW: Int, screenH: Int): RectF {
        if (!hasCustomCalibration()) {
            val side = screenW * 0.90f
            val left = (screenW - side) / 2f
            val top = screenH * 0.255f
            return RectF(left, top, left + side, top + side)
        }
        return RectF(
            prefs.getFloat("board_l", 0.05f) * screenW,
            prefs.getFloat("board_t", 0.255f) * screenH,
            prefs.getFloat("board_r", 0.95f) * screenW,
            prefs.getFloat("board_b", 0.665f) * screenH
        )
    }

    fun getTrayRectPx(screenW: Int, screenH: Int): RectF {
        if (!hasCustomCalibration()) {
            val board = getBoardRectPx(screenW, screenH)
            val trayTop = (board.bottom + screenH * 0.032f).coerceAtMost(screenH * 0.78f)
            val trayBottom = (trayTop + screenH * 0.165f).coerceAtMost(screenH * 0.94f)
            return RectF(screenW * 0.04f, trayTop, screenW * 0.96f, trayBottom)
        }
        return RectF(
            prefs.getFloat("tray_l", 0.04f) * screenW,
            prefs.getFloat("tray_t", 0.70f) * screenH,
            prefs.getFloat("tray_r", 0.96f) * screenW,
            prefs.getFloat("tray_b", 0.87f) * screenH
        )
    }

    fun saveRects(boardPx: RectF, trayPx: RectF, screenW: Int, screenH: Int) {
        val w = screenW.coerceAtLeast(1).toFloat()
        val h = screenH.coerceAtLeast(1).toFloat()
        prefs.edit()
            .putBoolean("has_cal", true)
            .putFloat("board_l", (boardPx.left / w).coerceIn(0f, 0.95f))
            .putFloat("board_t", (boardPx.top / h).coerceIn(0f, 0.95f))
            .putFloat("board_r", (boardPx.right / w).coerceIn(0.05f, 1f))
            .putFloat("board_b", (boardPx.bottom / h).coerceIn(0.05f, 1f))
            .putFloat("tray_l", (trayPx.left / w).coerceIn(0f, 0.95f))
            .putFloat("tray_t", (trayPx.top / h).coerceIn(0f, 0.95f))
            .putFloat("tray_r", (trayPx.right / w).coerceIn(0.05f, 1f))
            .putFloat("tray_b", (trayPx.bottom / h).coerceIn(0.05f, 1f))
            .apply()
    }

    fun resetCalibration() {
        prefs.edit()
            .putBoolean("has_cal", false)
            .remove("board_l").remove("board_t").remove("board_r").remove("board_b")
            .remove("tray_l").remove("tray_t").remove("tray_r").remove("tray_b")
            .apply()
    }
}
