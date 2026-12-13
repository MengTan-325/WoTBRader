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
import com.google.mlkit.vision.common.InputImage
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

        // Compact crop around the 14-player roster, based on the supplied loading-screen sample.
        // Calibrated from the user's 1536x691 battle loading screenshot.
        // Keep the nickname columns and exclude the central tank-name columns.
        private const val CROP_LEFT = 0.12f
        private const val CROP_TOP = 0.25f
        private const val CROP_RIGHT = 0.90f
        private const val CROP_BOTTOM = 0.75f
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastUploadKey = ""
    private var lastCaptureAt = 0L
    private var frameProcessing = false
    private var rosterScreenDetected = false
    private var missedRosterFrames = 0
    private var textRecognizerInstance: com.google.mlkit.vision.text.TextRecognizer? = null
    private fun getTextRecognizer(): com.google.mlkit.vision.text.TextRecognizer {
        return textRecognizerInstance ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).also { textRecognizerInstance = it }
    }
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
            // Sample at a modest rate; skip frames while ML Kit is still processing the previous one.
            if (now - lastCaptureAt < 700L || frameProcessing) {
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
                frameProcessing = true
                detectRosterScreen(bitmap)
            } catch (error: Exception) {
                frameProcessing = false
                sendCaptureStatus("截图处理失败：${error.localizedMessage ?: error.javaClass.simpleName}")
            } finally {
                image.close()
            }
        }, handler)
        // Android 14+ requires a MediaProjection callback before creating the virtual display.
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                sendBroadcast(Intent(ACTION_ROSTER_UPDATED).setPackage(packageName)
                    .putExtra(EXTRA_CAPTURE_STATUS, "系统已停止屏幕捕获"))
                stopSelf()
            }
        }, handler)
        display = projection?.createVirtualDisplay(
            "WoTBRadarCapture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, handler
        )
    }

    private data class NameLine(val text: String, val centerX: Float, val centerY: Float)

    // First OCR only the small header strip. "友军" + "敌军" are stable anchors
    // on the supplied loading screen and avoid running full roster OCR in battle.
    private fun detectRosterScreen(frame: Bitmap) {
        val left = (frame.width * 0.10f).toInt().coerceIn(0, frame.width - 1)
        val top = (frame.height * 0.18f).toInt().coerceIn(0, frame.height - 1)
        val right = (frame.width * 0.92f).toInt().coerceIn(left + 1, frame.width)
        val bottom = (frame.height * 0.29f).toInt().coerceIn(top + 1, frame.height)
        val header = Bitmap.createBitmap(frame, left, top, right - left, bottom - top)
        getTextRecognizer().process(InputImage.fromBitmap(header, 0))
            .addOnSuccessListener { result ->
                val headerText = result.text.replace(Regex("\\s+"), "")
                val matched = headerText.contains("友军") && headerText.contains("敌军")
                if (matched) {
                    missedRosterFrames = 0
                    if (!rosterScreenDetected) {
                        rosterScreenDetected = true
                        sendCaptureStatus("检测到战斗名单界面，正在快速提取 14 名昵称…")
                        recognizeRoster(frame)
                    } else {
                        frame.recycle()
                        frameProcessing = false
                    }
                } else {
                    missedRosterFrames++
                    if (missedRosterFrames >= 2) rosterScreenDetected = false
                    frame.recycle()
                    frameProcessing = false
                    if (!rosterScreenDetected) sendCaptureStatus("正在检测战斗名单界面…")
                }
            }
            .addOnFailureListener { error ->
                frame.recycle()
                frameProcessing = false
                sendCaptureStatus("界面检测失败：${error.localizedMessage ?: error.javaClass.simpleName}")
            }
            .addOnCompleteListener {
                if (!header.isRecycled) header.recycle()
            }
    }

    private fun sendCaptureStatus(status: String) {
        sendBroadcast(Intent(ACTION_ROSTER_UPDATED).setPackage(packageName)
            .putExtra(EXTRA_CAPTURE_STATUS, status))
    }

    private fun recognizeRoster(frame: Bitmap) {
        val left = (frame.width * CROP_LEFT).toInt().coerceIn(0, frame.width - 1)
        val top = (frame.height * CROP_TOP).toInt().coerceIn(0, frame.height - 1)
        val right = (frame.width * CROP_RIGHT).toInt().coerceIn(left + 1, frame.width)
        val bottom = (frame.height * CROP_BOTTOM).toInt().coerceIn(top + 1, frame.height)
        val cropped = Bitmap.createBitmap(frame, left, top, right - left, bottom - top)
        getTextRecognizer().process(InputImage.fromBitmap(cropped, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        val box = line.boundingBox ?: return@mapNotNull null
                        val text = line.text.trim()
                        if (text.isBlank()) return@mapNotNull null
                        NameLine(text, (box.left + box.right) / 2f / cropped.width, (box.top + box.bottom) / 2f / cropped.height)
                    }
                }
                val verticalCandidates = lines.filter { it.centerY in 0.02f..0.98f }
                // Nickname columns only: exclude tank labels and vehicle icons in the center.
                val allies = selectSevenNames(verticalCandidates.filter { it.centerX in 0.04f..0.35f })
                val enemies = selectSevenNames(verticalCandidates.filter { it.centerX in 0.68f..0.99f })
                val roster = JSONArray()
                val allNames = ArrayList<String>(14)
                for (index in 0 until 14) {
                    val line = if (index < 7) allies.getOrNull(index) else enemies.getOrNull(index - 7)
                    val name = line?.text.orEmpty()
                    allNames.add(name)
                    roster.put(JSONObject().put("slot", index + 1).put("team", if (index < 7) "ally" else "enemy").put("team_position", if (index < 7) index + 1 else index - 6).put("nickname", name).put("recognized", name.isNotBlank()))
                }
                val recognizedCount = allNames.count { it.isNotBlank() }
                sendBroadcast(Intent(ACTION_ROSTER_UPDATED).setPackage(packageName).putExtra(EXTRA_ROSTER_JSON, roster.toString()).putExtra(EXTRA_CAPTURE_STATUS, "已提取 $recognizedCount/14 个候选昵称"))
                if (recognizedCount >= 10) {
                    val key = allNames.joinToString("|")
                    if (key != lastUploadKey) { lastUploadKey = key; uploadRoster(roster) }
                }
            }
            .addOnFailureListener { error ->
                sendCaptureStatus("昵称提取失败：${error.localizedMessage ?: error.javaClass.simpleName}")
            }
            .addOnCompleteListener {
                if (!cropped.isRecycled) cropped.recycle()
                if (!frame.isRecycled) frame.recycle()
                frameProcessing = false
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
        textRecognizerInstance?.close()
        textRecognizerInstance = null
        super.onDestroy()
    }
}
