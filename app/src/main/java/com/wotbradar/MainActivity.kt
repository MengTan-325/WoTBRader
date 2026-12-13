package com.wotbradar

import android.content.BroadcastReceiver
import android.content.IntentFilter
import org.json.JSONArray
import androidx.core.content.ContextCompat
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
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
    private val rosterReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val raw = intent?.getStringExtra(BattleCaptureService.EXTRA_ROSTER_JSON) ?: return
            try {
                val data = JSONArray(raw)
                for (i in 0 until 14) liveRoster[i] = data.optJSONObject(i)?.optString("nickname", "").orEmpty()
            } catch (_: Exception) { }
        }
    }
    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val service = Intent(this, BattleCaptureService::class.java).apply {
                putExtra(BattleCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(BattleCaptureService.EXTRA_RESULT_DATA, result.data)
                putExtra(BattleCaptureService.EXTRA_SERVER_URL, getSharedPreferences("radar", MODE_PRIVATE).getString("server", "") ?: "")
            }
            startForegroundService(service)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(this, rosterReceiver, IntentFilter(BattleCaptureService.ACTION_ROSTER_UPDATED), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent { RadarApp(liveRoster,
            onStartCapture = {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(manager.createScreenCaptureIntent())
            },
            onStopCapture = { stopService(Intent(this, BattleCaptureService::class.java)) },
            onServerChanged = { getSharedPreferences("radar", MODE_PRIVATE).edit().putString("server", it).apply() }
        ) }
    }
    override fun onDestroy() { unregisterReceiver(rosterReceiver); super.onDestroy() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RadarApp(roster: List<String>, onStartCapture: () -> Unit, onStopCapture: () -> Unit, onServerChanged: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var server by remember { mutableStateOf("") }
    var replay by remember { mutableStateOf("尚未选择 Replay 文件") }
    var shizukuState by remember { mutableStateOf("未检测（当前版本提供适配入口）") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) replay = queryDisplayName(context, uri)
    }
    LaunchedEffect(Unit) {
        server = context.getSharedPreferences("radar", Context.MODE_PRIVATE).getString("server", "") ?: ""
        shizukuState = if (ShizukuBridge.isAvailable()) "已检测到 Shizuku" else "未检测到 Shizuku"
    }
    MaterialTheme(colorScheme = lightColorScheme(primary = Accent, background = Page, surface = Color.White, onSurface = Ink)) {
        Scaffold(containerColor = Page, bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Default.Screenshot, null) }, label = { Text("战斗识别") })
                NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Default.CloudUpload, null) }, label = { Text("Replay") })
                NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("设置") })
            }
        }) { padding ->
            when (tab) {
                0 -> BattleScreen(Modifier.padding(padding), roster, onStartCapture, onStopCapture)
                1 -> ReplayScreen(Modifier.padding(padding), replay) { picker.launch(arrayOf("*/*")) }
                else -> SettingsScreen(Modifier.padding(padding), server, { server = it; onServerChanged(it) }, shizukuState) {
                    shizukuState = ShizukuBridge.requestAccess(context) { result -> shizukuState = result }
                }
            }
        }
    }
}

// Kept as a small helper so the Shizuku action can be invoked from Compose.
@Composable
private fun BattleScreen(modifier: Modifier, roster: List<String>, start: () -> Unit, stop: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("尚未开始屏幕捕获") }
    val slots = remember { List(14) { it + 1 } }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("WoTB RADAR", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("战场加载界面 · 14 人自动识别", color = Muted, fontSize = 13.sp)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("屏幕捕获", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.weight(1f))
                    Surface(color = if (running) Color(0xFFE8F6ED) else Color(0xFFF0F2F5), shape = RoundedCornerShape(20.dp)) {
                        Text(if (running) "运行中" else "未启动", Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = if (running) Color(0xFF23834B) else Muted, fontSize = 12.sp)
                    }
                }
                Text("进入游戏前启动捕获。Android 会弹出系统授权窗口；授权后应用分析屏幕帧，尝试识别战场加载名单。", color = Muted, fontSize = 13.sp)
                Button(onClick = { start(); running = true; status = "等待战场加载名单出现" }, modifier = Modifier.fillMaxWidth()) { Text("授权并开始自动识别") }
                OutlinedButton(onClick = { stop(); running = false; status = "已停止" }, modifier = Modifier.fillMaxWidth()) { Text("停止捕获") }
                Text(status, color = Muted, fontSize = 12.sp)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Groups, null, tint = Accent)
                Spacer(Modifier.width(8.dp))
                Text("本场玩家数据", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Text("${roster.count { it.isNotBlank() }}/14 已识别", color = Muted, fontSize = 12.sp)
            }
        }
        for (index in 0 until 14) {
            item { PlayerSlot(index + 1, if (index < 7) "己方" else "敌方", roster.getOrNull(index).orEmpty()) }
        }
        item { Text("说明：灰色栏表示尚无查询结果。当前需要配置兼容的服务器 API 后才能显示真实玩家数据。", color = Muted, fontSize = 12.sp) }
    }
}

@Composable
private fun PlayerSlot(number: Int, side: String, nickname: String) {
    Row(Modifier.fillMaxWidth().background(Color(0xFFE7E9ED), RoundedCornerShape(12.dp)).padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(number.toString().padStart(2, '0'), color = Color(0xFF818895), fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(nickname.ifBlank { "未识别" }, color = Color(0xFF858B95), fontWeight = FontWeight.Medium)
            Text(" ", fontSize = 11.sp)
        }
        Text("—", color = Color(0xFF9AA0AA))
    }
}

@Composable
private fun ReplayScreen(modifier: Modifier, replay: String, choose: () -> Unit) {
    Column(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Replay 管理", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("普通文件选择可直接使用；Shizuku 自动发现功能需要后续针对国服 Replay 实际目录完成适配。", color = Muted)
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("手动选择回放", fontWeight = FontWeight.Bold)
            Text(replay, color = Muted, fontSize = 13.sp)
            Button(onClick = choose, modifier = Modifier.fillMaxWidth()) { Text("选择 Replay 文件") }
            Text("当前版本仅取得文件访问 URI，尚未上传或解析。", color = Muted, fontSize = 12.sp)
        }
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Shizuku 适配", fontWeight = FontWeight.Bold)
            Text("设置页可检测 Shizuku 服务。真正读取受限目录还需要配套用户服务及设备权限验证。", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier, server: String, onServer: (String) -> Unit, shizuku: String, onShizuku: () -> Unit) {
    Column(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("设置", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("服务器地址", fontWeight = FontWeight.Bold)
            OutlinedTextField(server, onServer, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("https://example.com") })
            Text("服务端接口协议尚未确定。配置地址后，当前版本仍不会假定接口格式。", color = Muted, fontSize = 12.sp)
        }
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Shizuku 状态", fontWeight = FontWeight.Bold)
            Text(shizuku, color = Muted, fontSize = 13.sp)
            OutlinedButton(onClick = onShizuku, modifier = Modifier.fillMaxWidth()) { Text("检测 / 请求 Shizuku 授权") }
        }
        Text("版本 V0.2 · 战斗画面捕获与 OCR 基础框架", color = Muted, fontSize = 12.sp)
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment ?: "已选择文件"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) name = it.getString(0) ?: name
    }
    return name
}
