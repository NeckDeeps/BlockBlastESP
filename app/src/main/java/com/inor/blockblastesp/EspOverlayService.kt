package com.inor.blockblastesp

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat

class EspOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.inor.blockblastesp.ACTION_START"
        const val ACTION_STOP = "com.inor.blockblastesp.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_DATA_INTENT = "extra_data_intent"
        const val NOTIF_CHANNEL_ID = "blockblast_esp_channel"
        const val NOTIF_ID = 4102

        @Volatile
        var isRunning: Boolean = false
    }

    private lateinit var windowManager: WindowManager
    private lateinit var store: CalibrationStore
    private lateinit var mainHandler: Handler
    private lateinit var workerThread: HandlerThread
    private lateinit var workerHandler: Handler

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenW = 1080
    private var screenH = 2400
    private var screenDpi = 420

    private var espView: EspOverlayView? = null
    private var controlView: FloatingControlView? = null
    private var controlParams: WindowManager.LayoutParams? = null
    private var calibrationView: CalibrationOverlayView? = null
    private var pickerView: ShapePickerOverlayView? = null

    private var showLines = true
    private var currentStepIdx = 0
    private var lastBoardMask = 0L
    private var lastTrayShapes: List<BlockShape?> = listOf(null, null, null)
    private var lastTraySignature = 0
    private var lastMoves: List<PlacedMove> = emptyList()
    // Papan & tray saat rencana (lastMoves) dibuat -> dipakai agar rencana tetap konsisten
    private var planBoard = 0L
    private var planShapes: List<BlockShape?> = listOf(null, null, null)
    private var isScanning = false
    private var cachedFrame: Bitmap? = null
    private var statusText = "Siap • tekan KAL"

    private val autoScanRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            if (store.autoScan && calibrationView == null && pickerView == null && !isScanning) {
                checkTrayChangeAndAutoScan()
            }
            workerHandler.postDelayed(this, 1400L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        store = CalibrationStore(this)
        mainHandler = Handler(Looper.getMainLooper())
        workerThread = HandlerThread("EspSolverWorker").apply { start() }
        workerHandler = Handler(workerThread.looper)

        readScreenMetrics()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA_INTENT)
                }

                startForegroundCompat()

                if (resultCode != Activity.RESULT_OK || dataIntent == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (!isRunning) {
                    isRunning = true
                    setupMediaProjection(resultCode, dataIntent)
                    setupOverlays()
                    workerHandler.postDelayed(autoScanRunnable, 1200L)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_desc))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setContentIntent(pending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            NOTIF_CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(ch)
    }

    private fun readScreenMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenW = bounds.width()
            screenH = bounds.height()
            screenDpi = resources.displayMetrics.densityDpi
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels
            screenH = dm.heightPixels
            screenDpi = dm.densityDpi
        }
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(resultCode, data) ?: run {
            stopSelf()
            return
        }

        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post { stopSelf() }
            }
        }, mainHandler)

        val reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        val vd = mp.createVirtualDisplay(
            "BlockBlastEspCapture",
            screenW,
            screenH,
            screenDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            workerHandler
        )

        mediaProjection = mp
        imageReader = reader
        virtualDisplay = vd
    }

    private fun setupOverlays() {
        val espParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val esp = EspOverlayView(this)
        windowManager.addView(esp, espParams)
        espView = esp

        val ctrlParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * resources.displayMetrics.density).toInt()
            y = (58 * resources.displayMetrics.density).toInt()
        }
        controlParams = ctrlParams

        val ctrl = FloatingControlView(
            context = this,
            onMoveBy = { dx, dy -> moveControlPanel(dx, dy) },
            onScanClick = { triggerCleanScan() },
            onAutoToggle = {
                store.autoScan = !store.autoScan
                refreshUi()
            },
            onStepToggle = {
                store.stepMode = !store.stepMode
                currentStepIdx = 0
                refreshUi()
            },
            onNextStep = {
                if (lastMoves.isNotEmpty()) {
                    currentStepIdx = (currentStepIdx + 1) % lastMoves.size
                    refreshUi()
                }
            },
            onCalibrateClick = { openCalibration() },
            onEyeToggle = {
                showLines = !showLines
                refreshUi()
            },
            onSlotClick = { slotIdx -> openShapePicker(slotIdx) },
            onCloseClick = { stopSelf() }
        )
        windowManager.addView(ctrl, ctrlParams)
        controlView = ctrl
        refreshUi()
    }

    private fun moveControlPanel(dx: Int, dy: Int) {
        val cp = controlParams ?: return
        val cv = controlView ?: return
        cp.x = (cp.x + dx).coerceIn(0, (screenW - 80).coerceAtLeast(0))
        cp.y = (cp.y + dy).coerceIn(0, (screenH - 80).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(cv, cp)
        } catch (_: Exception) {
        }
    }

    private fun openCalibration() {
        if (calibrationView != null) return
        espView?.visibility = View.INVISIBLE
        controlView?.visibility = View.INVISIBLE

        val calParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val cv = CalibrationOverlayView(
            context = this,
            initialBoard = store.getBoardRectPx(screenW, screenH),
            initialTray = store.getTrayRectPx(screenW, screenH),
            onSave = { newBoard, newTray ->
                store.saveRects(newBoard, newTray, screenW, screenH)
                closeCalibration()
                triggerCleanScan()
            },
            onReset = {
                store.resetCalibration()
                Pair(store.getBoardRectPx(screenW, screenH), store.getTrayRectPx(screenW, screenH))
            },
            onCancel = {
                closeCalibration()
            }
        )
        windowManager.addView(cv, calParams)
        calibrationView = cv
    }

    private fun closeCalibration() {
        calibrationView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        calibrationView = null
        espView?.visibility = View.VISIBLE
        controlView?.visibility = View.VISIBLE
    }

    private fun openShapePicker(slotIdx: Int) {
        if (pickerView != null) return
        val pp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        val pv = ShapePickerOverlayView(
            context = this,
            slotIndex = slotIdx,
            onPicked = { picked ->
                val mutable = lastTrayShapes.toMutableList()
                while (mutable.size < 3) mutable.add(null)
                mutable[slotIdx] = picked
                lastTrayShapes = mutable
                closeShapePicker()
                solveCurrentState()
            },
            onDismiss = { closeShapePicker() }
        )
        windowManager.addView(pv, pp)
        pickerView = pv
    }

    private fun closeShapePicker() {
        pickerView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        pickerView = null
    }

    private fun checkTrayChangeAndAutoScan() {
        val bmp = grabBitmap() ?: return
        val trayRect = store.getTrayRectPx(screenW, screenH)
        val sig = BoardDetector.computeTraySignature(bmp, trayRect)
        if (sig != lastTraySignature) {
            lastTraySignature = sig
            workerHandler.postDelayed({ triggerCleanScan(false) }, 650L)
        }
    }

    private fun triggerCleanScan(force: Boolean = true) {
        if (isScanning || !isRunning) return
        isScanning = true
        mainHandler.post { espView?.visibility = View.INVISIBLE }

        workerHandler.postDelayed({
            try {
                val boardRect = store.getBoardRectPx(screenW, screenH)
                val trayRect = store.getTrayRectPx(screenW, screenH)
                val readings = ArrayList<DetectionResult>()
                var chosen: DetectionResult? = null

                // Ambil beberapa frame; hasil dipakai hanya jika 2 frame berturut-turut sama
                // (menghindari salah baca saat animasi clear / skor / balok jatuh).
                for (attempt in 0 until 6) {
                    val bmp = grabBitmap()
                    if (bmp != null) {
                        val d = BoardDetector.detect(bmp, boardRect, trayRect, store.sensitivity)
                        val prev = readings.lastOrNull()
                        readings.add(d)
                        if (prev != null && prev.stateKey() == d.stateKey()) {
                            chosen = d
                            break
                        }
                    }
                    try { Thread.sleep(170L) } catch (_: InterruptedException) {}
                }
                if (chosen == null && readings.isNotEmpty()) {
                    chosen = readings.groupBy { it.stateKey() }.values
                        .maxByOrNull { it.size }?.last()
                }

                if (chosen == null) {
                    statusText = "Frame belum siap"
                } else {
                    lastBoardMask = chosen.boardMask
                    lastTrayShapes = chosen.trayShapes
                    lastTraySignature = chosen.traySignature
                    solveCurrentStateInternal(force)
                }
            } finally {
                isScanning = false
                mainHandler.post {
                    espView?.visibility = View.VISIBLE
                    refreshUi()
                }
            }
        }, 180L)
    }

    private fun solveCurrentState() {
        workerHandler.post {
            solveCurrentStateInternal()
            mainHandler.post { refreshUi() }
        }
    }

    /**
     * Pertahankan rencana lama selama pemain mengikutinya. Tanpa ini, setiap kali satu balok
     * diseret/dipasang, auto-scan menghitung ulang dan rencananya bisa berubah di tengah jalan.
     */
    private fun tryKeepPlan(): Boolean {
        if (lastMoves.isEmpty()) return false
        val newShapes = lastTrayShapes
        val disappeared = ArrayList<Int>()
        for (i in 0 until BoardDetector.TRAY_SLOTS) {
            val o = planShapes.getOrNull(i)
            val n = newShapes.getOrNull(i)
            if (n == null) {
                if (o != null) disappeared.add(i)
            } else if (o == null || o.id != n.id) {
                return false   // tray berubah (balok baru) -> hitung ulang
            }
        }

        // Papan belum berubah: belum ada balok dipasang (atau sedang diseret)
        if (lastBoardMask == planBoard) return true
        if (disappeared.isEmpty()) return false

        var expected = planBoard
        val remaining = ArrayList<PlacedMove>()
        for (m in lastMoves) {
            if (m.slotIndex in disappeared) {
                expected = BeamSearchSolver.applyMove(expected, m) ?: return false
            } else {
                remaining.add(m)
            }
        }
        if (expected != lastBoardMask || remaining.isEmpty()) return false

        var b = lastBoardMask
        for (m in remaining) b = BeamSearchSolver.applyMove(b, m) ?: return false

        lastMoves = remaining.mapIndexed { i, m ->
            m.copy(order = i + 1, color = CalibrationStore.PIECE_COLORS[i % CalibrationStore.PIECE_COLORS.size])
        }
        planBoard = lastBoardMask
        planShapes = newShapes
        currentStepIdx = 0
        statusText = "Lanjut rencana • ${remaining.size} balok"
        return true
    }

    private fun solveCurrentStateInternal(force: Boolean = true) {
        if (!force && tryKeepPlan()) return

        val activeCount = lastTrayShapes.count { it != null }
        if (activeCount == 0) {
            lastMoves = emptyList()
            currentStepIdx = 0
            statusText = "Tray kosong / cek KAL"
            return
        }
        val result = BeamSearchSolver.solve(lastBoardMask, lastTrayShapes)
        if (result == null) {
            lastMoves = emptyList()
            currentStepIdx = 0
            statusText = "Tidak ada balok yang muat"
        } else {
            lastMoves = result.moves
            planBoard = lastBoardMask
            planShapes = lastTrayShapes
            currentStepIdx = 0
            val lineInfo = if (result.totalLinesCleared > 0) " • ${result.totalLinesCleared} line!" else ""
            statusText = if (result.moves.size < activeCount) {
                "Sebagian • ${result.moves.size}/$activeCount balok$lineInfo"
            } else {
                "OK • ${result.moves.size} balok$lineInfo"
            }
        }
    }

    /**
     * Mengembalikan frame terbaru. Jika layar statis (tidak ada frame baru),
     * frame terakhir dari cache dipakai. JANGAN recycle bitmap hasilnya.
     */
    private fun grabBitmap(): Bitmap? {
        val reader = imageReader ?: return cachedFrame
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return cachedFrame

        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            buffer.rewind()
            val pixelStride = plane.pixelStride.coerceAtLeast(1)
            val rowStride = plane.rowStride
            val rowPadding = (rowStride - pixelStride * image.width).coerceAtLeast(0)
            val fullW = image.width + rowPadding / pixelStride
            val temp = Bitmap.createBitmap(fullW, image.height, Bitmap.Config.ARGB_8888)
            temp.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(temp, 0, 0, image.width, image.height)
            if (cropped != temp) temp.recycle()
            val old = cachedFrame
            cachedFrame = cropped
            if (old != null && old !== cropped && !old.isRecycled) old.recycle()
            cropped
        } catch (_: Exception) {
            cachedFrame
        } finally {
            image.close()
        }
    }

    private fun refreshUi() {
        val boardRect = store.getBoardRectPx(screenW, screenH)
        espView?.update(
            board = boardRect,
            solutionMoves = lastMoves,
            showNumbers = store.showOrderNumbers,
            useStepMode = store.stepMode,
            stepIdx = currentStepIdx,
            strokeDp = store.strokeWidthDp,
            visibleLines = showLines
        )

        val slotColorMap = HashMap<Int, Int>()
        lastMoves.forEach { slotColorMap[it.slotIndex] = it.color }

        controlView?.updateState(
            autoEnabled = store.autoScan,
            stepMode = store.stepMode,
            stepIndex = currentStepIdx,
            totalSteps = lastMoves.size,
            showLines = showLines,
            shapes = lastTrayShapes,
            moveOrderColors = slotColorMap,
            statusText = statusText
        )
    }

    override fun onDestroy() {
        isRunning = false
        workerHandler.removeCallbacks(autoScanRunnable)

        listOf(espView, controlView, calibrationView, pickerView).forEach { v ->
            if (v != null) {
                try { windowManager.removeView(v) } catch (_: Exception) {}
            }
        }
        espView = null
        controlView = null
        calibrationView = null
        pickerView = null

        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { mediaProjection?.stop() } catch (_: Exception) {}
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        try { cachedFrame?.recycle() } catch (_: Exception) {}
        cachedFrame = null

        workerThread.quitSafely()
        super.onDestroy()
    }
}
