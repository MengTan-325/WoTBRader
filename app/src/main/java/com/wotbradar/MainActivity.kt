package com.wotbradar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import org.json.JSONArray
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF17243A)
private val Muted = Color(0xFF778398)
private val Accent = Color(0xFF356AE6)
private val Page = Color(0xFFF3F5F9)

class MainActivity : ComponentActivity() {
    private val liveRoster = mutableStateListOf<String>().apply { repeat(14) { add("") } }
    private val captureStatus = mutableStateOf("尚未开始屏幕捕获")
    private val rosterReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.getStringExtra(BattleCaptureService.EXTRA_CAPTURE_STATUS)?.let { captureStatus.value = it }
            val raw = intent?.getStringExtra(BattleCaptureService.EXTRA_ROSTER_JSON) ?: return
            try {
                val data = JSONArray(raw)
                for (i in 0 until 14) {
                    liveRoster[i] = data.optJSONObject(i)?.optString("nickname", "").orEmpty()
                }
            } catch (_: Exception) {
                captureStatus.value = "收到识别结果，但名单数据解析失败"
            }
        }
    }

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            captureStatus.value = "屏幕授权成功，正在启动识别服务…"
            val service = Intent(this, BattleCaptureService::class.java).apply {
                putExtra(BattleCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(BattleCaptureService.EXTRA_RESULT_DATA, result.data)
                putExtra(BattleCaptureService.EXTRA_SERVER_URL, getSharedPreferences("radar", MODE_PRIVATE).getString("server", "") ?: "")
            }
            try {
                startForegroundService(service)
            } catch (e: Exception) {
                captureStatus.value = "启动捕获服务失败：${e.message ?: "未知错误"}"
            }
        } else {
            captureStatus.value = "未获得屏幕捕获授权"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, rosterReceiver, IntentFilter(BattleCaptureService.ACTION_ROSTER_UPDATED), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            RadarApp(
                roster = liveRoster,
                status = captureStatus.value,
                onStartCapture = {
                    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                },
                onStopCapture = {
                    stopService(Intent(this, BattleCaptureService::class.java))
                    captureStatus.value = "已停止屏幕捕获"
                }
            )
        }
    }

    override fun onDestroy() {
        unregisterReceiver(rosterReceiver)
        super.onDestroy()
    }
}

@Composable
private fun RadarApp(
    roster: List<String>,
    status: String,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit
) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Accent, background = Page, surface = Color.White, onSurface = Ink)) {
        Column(
            Modifier.fillMaxSize().background(Page).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("WoTB RADAR", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("战斗加载界面 · 14 名玩家昵称", color = Muted, fontSize = 11.sp)
            }
            Column(
                Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(13.dp)).padding(horizontal = 11.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("屏幕捕获", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Text(status, color = Accent, fontSize = 10.sp, maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onStartCapture, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 7.dp)) {
                        Text("授权并开始识别", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onStopCapture, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 7.dp)) {
                        Text("停止捕获", fontSize = 12.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本场玩家昵称", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.weight(1f))
                Text("${roster.count { it.isNotBlank() }}/14 已识别", color = Muted, fontSize = 11.sp)
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("己方", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    for (index in 0 until 7) PlayerSlot(index + 1, roster.getOrNull(index).orEmpty())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("敌方", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    for (index in 7 until 14) PlayerSlot(index + 1, roster.getOrNull(index).orEmpty())
                }
            }
            Text("当前仅提供截屏与昵称 OCR；Replay 和 Shizuku 功能已移除。", color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun PlayerSlot(number: Int, nickname: String) {
    Row(
        Modifier.fillMaxWidth().height(34.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(number.toString().padStart(2, '0'), color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text(
            nickname.ifBlank { "未识别" },
            color = if (nickname.isBlank()) Color(0xFF9AA0AA) else Ink,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}
