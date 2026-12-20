package com.inor.blockblastesp

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var store: CalibrationStore
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvOverlayPermStatus: TextView
    private lateinit var btnOverlayPerm: Button
    private lateinit var btnStartEsp: Button
    private lateinit var btnStopEsp: Button
    private lateinit var swAutoScan: Switch
    private lateinit var swShowOrder: Switch
    private lateinit var swStepMode: Switch
    private lateinit var tvStrokeLabel: TextView
    private lateinit var sbStroke: SeekBar
    private lateinit var tvSensitivityLabel: TextView
    private lateinit var sbSensitivity: SeekBar
    private lateinit var btnResetCal: Button

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(this, EspOverlayService::class.java).apply {
                action = EspOverlayService.ACTION_START
                putExtra(EspOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(EspOverlayService.EXTRA_DATA_INTENT, result.data)
            }
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, "ESP aktif! Buka Block Blast lalu tekan KAL.", Toast.LENGTH_SHORT).show()
            updateStatusUi()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Izin berbagi layar dibatalkan.", Toast.LENGTH_SHORT).show()
        }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestScreenCapture()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = CalibrationStore(this)

        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvOverlayPermStatus = findViewById(R.id.tvOverlayPermStatus)
        btnOverlayPerm = findViewById(R.id.btnOverlayPerm)
        btnStartEsp = findViewById(R.id.btnStartEsp)
        btnStopEsp = findViewById(R.id.btnStopEsp)
        swAutoScan = findViewById(R.id.swAutoScan)
        swShowOrder = findViewById(R.id.swShowOrder)
        swStepMode = findViewById(R.id.swStepMode)
        tvStrokeLabel = findViewById(R.id.tvStrokeLabel)
        sbStroke = findViewById(R.id.sbStroke)
        tvSensitivityLabel = findViewById(R.id.tvSensitivityLabel)
        sbSensitivity = findViewById(R.id.sbSensitivity)
        btnResetCal = findViewById(R.id.btnResetCal)

        setupControls()
    }

    override fun onResume() {
        super.onResume()
        updateStatusUi()
    }

    private fun setupControls() {
        btnOverlayPerm.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Izin overlay sudah aktif!", Toast.LENGTH_SHORT).show()
            }
        }

        btnStartEsp.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan Izin Overlay dulu ya.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                requestScreenCapture()
            }
        }

        btnStopEsp.setOnClickListener {
            val intent = Intent(this, EspOverlayService::class.java).apply {
                action = EspOverlayService.ACTION_STOP
            }
            startService(intent)
            tvStatusBadge.postDelayed({ updateStatusUi() }, 200L)
        }

        swAutoScan.isChecked = store.autoScan
        swAutoScan.setOnCheckedChangeListener { _, checked -> store.autoScan = checked }

        swShowOrder.isChecked = store.showOrderNumbers
        swShowOrder.setOnCheckedChangeListener { _, checked -> store.showOrderNumbers = checked }

        swStepMode.isChecked = store.stepMode
        swStepMode.setOnCheckedChangeListener { _, checked -> store.stepMode = checked }

        val strokeProgress = ((store.strokeWidthDp - 1.2f) * 10f).toInt().coerceIn(0, 40)
        sbStroke.progress = strokeProgress
        tvStrokeLabel.text = "Tebal garis ESP: %.1f dp".format(store.strokeWidthDp)
        sbStroke.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = 1.2f + progress / 10f
                store.strokeWidthDp = value
                tvStrokeLabel.text = "Tebal garis ESP: %.1f dp".format(value)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        sbSensitivity.progress = (store.sensitivity - 15).coerceIn(0, 70)
        tvSensitivityLabel.text = "Ambang warna papan: ${store.sensitivity}"
        sbSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = 15 + progress
                store.sensitivity = value
                tvSensitivityLabel.text = "Ambang warna papan: $value"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnResetCal.setOnClickListener {
            store.resetCalibration()
            Toast.makeText(this, "Kalibrasi dikembalikan ke default.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestScreenCapture() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun updateStatusUi() {
        val canDraw = Settings.canDrawOverlays(this)
        tvOverlayPermStatus.text = if (canDraw) "Overlay: AKTIF ✓" else "Overlay: BELUM DIIZINKAN"
        tvOverlayPermStatus.setTextColor(
            ContextCompat.getColor(this, if (canDraw) R.color.accent_green else R.color.accent_yellow)
        )
        btnOverlayPerm.text = if (canDraw) "Izin Overlay Sudah Aktif" else "Aktifkan Izin Overlay"

        val running = EspOverlayService.isRunning
        tvStatusBadge.text = if (running) "AKTIF" else "OFF"
        tvStatusBadge.setBackgroundResource(if (running) R.drawable.bg_chip_active else R.drawable.bg_chip)
        tvStatusBadge.setTextColor(
            ContextCompat.getColor(this, if (running) R.color.accent_cyan else R.color.text_muted)
        )
    }
}
