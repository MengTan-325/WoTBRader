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
import androidx.compose.foundation.lazy.LazyColumn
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
        LazyColumn(
            Modifier.fillMaxSize().background(Page),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("WoTB RADAR", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("战斗加载界面 · 14 名玩家昵称识别", color = Muted, fontSize = 13.sp)
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Screenshot, null, tint = Accent)
                        Spacer(Modifier.width(8.dp))
                        Text("屏幕捕获与识别", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    Text(
                        "请在进入战斗前启动。授权后保持服务运行；检测到战斗加载名单时会自动识别左右两队昵称。",
                        color = Muted, fontSize = 13.sp
                    )
                    Button(onClick = onStartCapture, modifier = Modifier.fillMaxWidth()) {
                        Text("授权并开始自动识别")
                    }
                    OutlinedButton(onClick = onStopCapture, modifier = Modifier.fillMaxWidth()) {
                        Text("停止捕获")
                    }
                    Text(status, color = Accent, fontSize = 12.sp)
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Groups, null, tint = Accent)
                    Spacer(Modifier.width(8.dp))
                    Text("本场玩家昵称", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.weight(1f))
                    Text("${roster.count { it.isNotBlank() }}/14 已识别", color = Muted, fontSize = 12.sp)
                }
            }
            items(14) { index ->
                PlayerSlot(index + 1, if (index < 7) "己方" else "敌方", roster.getOrNull(index).orEmpty())
            }
            item {
                Text(
                    "当前版本只负责截屏与昵称 OCR。Replay 自动读取、玩家数据查询和服务器接口暂不启用。",
                    color = Muted, fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun PlayerSlot(number: Int, side: String, nickname: String) {
    Row(
        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(number.toString().padStart(2, '0'), color = Muted, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(12.dp))
        Text(side, color = Muted, fontSize = 12.sp)
        Spacer(Modifier.width(12.dp))
        Text(
            nickname.ifBlank { "未识别" },
            color = if (nickname.isBlank()) Color(0xFF9AA0AA) else Ink,
            fontWeight = FontWeight.Medium
        )
    }
}
