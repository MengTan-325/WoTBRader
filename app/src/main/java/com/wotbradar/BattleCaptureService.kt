package com.wotbradar

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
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
import androidx.core.app.NotificationCompat
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

class BattleCaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_SERVER_URL = "server_url"
        const val ACTION_ROSTER_UPDATED = "com.wotbradar.ROSTER_UPDATED"
        const val EXTRA_ROSTER_JSON = "roster_json"
        const val EXTRA_CAPTURE_STATUS = "capture_status"
        private const val CHANNEL = "radar_capture"
        private const val NOTIFICATION_ID = 24

        // Ratios calibrated against the supplied 1536 x 691 loading-screen sample.
        private val ROW_CENTERS = floatArrayOf(0.318f, 0.382f, 0.447f, 0.511f, 0.575f, 0.640f, 0.704f)
        private const val ROW_HALF_HEIGHT = 0.027f
        private const val LEFT_X1 = 0.170f
        private const val LEFT_X2 = 0.330f
        private const val RIGHT_X1 = 0.600f
        private const val RIGHT_X2 = 0.885f
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastUploadKey = ""
    private var lastCaptureAt = 0L
    private var serverUrl = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("WoTB Radar 正在识别")
            .setContentText("等待战场加载界面")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, notification)

        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        serverUrl = intent?.getStringExtra(EXTRA_SERVER_URL).orEmpty()
        if (data != null && projection == null) beginCapture(code, data)
        return START_NOT_STICKY
    }

    private fun beginCapture(code: Int, data: Intent) {
        sendBroadcast(Intent(ACTION_ROSTER_UPDATED).setPackage(packageName).putExtra(EXTRA_CAPTURE_STATUS, "屏幕捕获已启动，正在等待战斗加载名单…"))
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(code, data)
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi
        thread = HandlerThread("radar-ocr").also { it.start() }
        val handler = Handler(thread!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ source ->
            val now = System.currentTimeMillis()
            if (now - lastCaptureAt < 2500L) {
                source.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            lastCaptureAt = now
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * width
                val padded = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                val bitmap = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                recognizeRoster(bitmap)
            } finally {
                image.close()
            }
        }, handler)
        display = projection?.createVirtualDisplay(
            "WoTBRadarCapture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, handler
        )
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
    }

    private data class NameLine(val text: String, val centerX: Float, val centerY: Float)

    private fun recognizeRoster(frame: Bitmap) {
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        recognizer.process(InputImage.fromBitmap(frame, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        val box = line.boundingBox ?: return@mapNotNull null
                        val text = line.text.trim()
                        if (text.isBlank()) return@mapNotNull null
                        NameLine(
                            text = text,
                            centerX = (box.left + box.right) / 2f / frame.width,
                            centerY = (box.top + box.bottom) / 2f / frame.height
                        )
                    }
                }

                // Full-frame OCR: select text by relative screen zones, then infer
                // the seven row positions from the detected text rather than fixed pixels.
                val verticalCandidates = lines.filter { it.centerY in 0.20f..0.80f }
                val allies = selectSevenNames(
                    verticalCandidates.filter { it.centerX in 0.12f..0.39f }
                )
                val enemies = selectSevenNames(
                    verticalCandidates.filter { it.centerX in 0.57f..0.94f }
                )

                val roster = JSONArray()
                val allNames = ArrayList<String>(14)
                for (index in 0 until 14) {
                    val line = if (index < 7) allies.getOrNull(index) else enemies.getOrNull(index - 7)
                    val name = line?.text.orEmpty()
                    allNames.add(name)
                    roster.put(JSONObject()
                        .put("slot", index + 1)
                        .put("team", if (index < 7) "ally" else "enemy")
                        .put("team_position", if (index < 7) index + 1 else index - 6)
                        .put("nickname", name)
                        .put("recognized", name.isNotBlank()))
                }

                val recognizedCount = allNames.count { it.isNotBlank() }
                sendBroadcast(Intent(ACTION_ROSTER_UPDATED).setPackage(packageName).putExtra(EXTRA_ROSTER_JSON, roster.toString()).putExtra(EXTRA_CAPTURE_STATUS, "OCR 已运行：识别到 $recognizedCount/14 个候选昵称"))

                // Avoid uploading partial/loading frames; preserve empty slots in a valid roster.
                if (allNames.count { it.isNotBlank() } >= 10) {
                    val key = allNames.joinToString("|")
                    if (key != lastUploadKey) {
                        lastUploadKey = key
                        uploadRoster(roster)
                    }
                }
            }
            .addOnCompleteListener {
                if (!frame.isRecycled) frame.recycle()
                recognizer.close()
            }
    }

    private fun selectSevenNames(input: List<NameLine>): List<NameLine> {
        if (input.isEmpty()) return emptyList()
        val sorted = input.sortedBy { it.centerY }
        val rows = ArrayList<MutableList<NameLine>>()
        for (line in sorted) {
            val current = rows.lastOrNull()
            if (current == null || kotlin.math.abs(current.map { it.centerY }.average().toFloat() - line.centerY) > 0.040f) {
                rows.add(mutableListOf(line))
            } else {
                current.add(line)
            }
        }
        return rows.map { row ->
            // If OCR splits a row into multiple pieces, prefer the longest plausible text segment.
            row.maxByOrNull { it.text.length }!!
        }.take(7)
    }

    private fun uploadRoster(players: JSONArray) {
        if (serverUrl.isBlank()) return
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val root = serverUrl.trimEnd('/')
                connection = (URL("$root/api/v1/battles/players").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                val payload = JSONObject()
                    .put("source", "android_screen_ocr")
                    .put("layout", "loading_screen_7v7")
                    .put("players", players)
                    .toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                if (status in 200..299) connection.inputStream.close() else connection.errorStream?.close()
            } catch (_: Exception) {
                // A durable retry queue will be connected when the backend API contract is finalized.
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Radar 屏幕识别", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onDestroy() {
        display?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()
        super.onDestroy()
    }
}
