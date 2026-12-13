package com.wotbradar

import android.net.Uri
import android.os.Bundle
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timeline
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
private val CanvasColor = Color(0xFFF4F6FA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RadarApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarApp() {
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var replayName by remember { mutableStateOf("尚未选择回放文件") }
    var showDemo by remember { mutableStateOf(false) }
    val replayPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) replayName = uri.lastPathSegment ?: "已选择回放文件"
    }
    MaterialTheme(colorScheme = lightColorScheme(primary = Accent, background = CanvasColor, surface = Color.White, onBackground = Ink, onSurface = Ink)) {
        Scaffold(containerColor = CanvasColor, bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Search, null) }, label = { Text("查询") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.CloudUpload, null) }, label = { Text("回放上传") })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.Timeline, null) }, label = { Text("数据") })
            }
        }) { padding ->
            when (selectedTab) {
                0 -> SearchScreen(Modifier.padding(padding), query, { query = it }, showDemo) { showDemo = query.isNotBlank() }
                1 -> UploadScreen(Modifier.padding(padding), replayName) { replayPicker.launch(arrayOf("*/*")) }
                else -> DataScreen(Modifier.padding(padding))
            }
        }
    }
}

@Composable
fun SearchScreen(modifier: Modifier, query: String, onQueryChange: (String) -> Unit, showDemo: Boolean, onSearch: () -> Unit) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WoTB RADAR", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("坦克世界闪击战 · 中国服", color = Muted, fontSize = 13.sp)
                }
                Surface(color = Color(0xFFEAF0FF), shape = RoundedCornerShape(20.dp)) {
                    Text("V0.1 原型", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), color = Accent, fontSize = 12.sp)
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("玩家战绩查询", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = query, onValueChange = onQueryChange, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("输入玩家昵称或玩家 ID") }, leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(14.dp))
                Button(onClick = onSearch, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("查询玩家") }
                Text("提示：当前为本地演示数据，尚未连接服务器。", color = Muted, fontSize = 12.sp)
            }
        }
        if (showDemo) item { PlayerCard(query.trim().ifBlank { "示例玩家" }) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("功能概览", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FeatureTile("玩家资料", "胜率 / 场次", Modifier.weight(1f))
                    FeatureTile("战斗回放", "上传 / 解析", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FeatureTile("数据趋势", "历史快照", Modifier.weight(1f))
                    FeatureTile("队伍分析", "14 人统计", Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun PlayerCard(name: String) {
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("玩家资料 · 演示数据", color = Muted, fontSize = 12.sp)
            }
            Surface(color = Color(0xFFEAF7EF), shape = RoundedCornerShape(12.dp)) {
                Text("演示", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = Color(0xFF23834B), fontSize = 12.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCell("总场次", "12,580", Modifier.weight(1f))
            StatCell("胜率", "58.6%", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCell("场均伤害", "1,865", Modifier.weight(1f))
            StatCell("场均击毁", "1.42", Modifier.weight(1f))
        }
        Text("数据更新时间：演示数据", color = Muted, fontSize = 11.sp)
    }
}

@Composable
fun StatCell(label: String, value: String, modifier: Modifier) {
    Column(modifier.background(Color(0xFFF5F7FB), RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(label, color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(5.dp))
        Text(value, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun FeatureTile(title: String, subtitle: String, modifier: Modifier) {
    Column(modifier.background(Color.White, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = Muted, fontSize = 12.sp)
    }
}

@Composable
fun UploadScreen(modifier: Modifier, replayName: String, onPick: () -> Unit) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("回放上传", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("选择设备中的战斗回放文件，后续版本将上传至服务器解析。", color = Muted)
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Default.CloudUpload, null, tint = Accent, modifier = Modifier.size(36.dp))
            Text("选择 Replay 文件", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(replayName, color = Muted, fontSize = 13.sp)
            Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text("从手机选择文件") }
            Text("当前版本只完成文件选择，不会上传或解析文件。", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun DataScreen(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("数据中心", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("当前为 V0.1 原型，服务器尚未接入。", color = Muted)
        FeatureTile("已查询玩家", "本地演示：暂未统计", Modifier.fillMaxWidth())
        FeatureTile("已上传回放", "本地演示：0 个文件", Modifier.fillMaxWidth())
        FeatureTile("服务器连接", "尚未配置", Modifier.fillMaxWidth())
    }
}
