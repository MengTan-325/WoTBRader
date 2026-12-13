package com.wotbradar

import rikka.shizuku.Shizuku

object ShizukuBridge {
    fun isAvailable(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }
    fun requestAccess(context: android.content.Context): String {
        if (!isAvailable()) return "未检测到 Shizuku 服务，请先启动 Shizuku"
        return try {
            when {
                Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED -> "已获得 Shizuku 授权；文件访问服务尚未接入"
                Shizuku.shouldShowRequestPermissionRationale() -> "需要在 Shizuku 中重新授权"
                else -> {
                    Shizuku.requestPermission(1001)
                    "已发出授权请求；授权后仍需完成 Replay 目录适配"
                }
            }
        } catch (e: Throwable) { "Shizuku 状态读取失败：${e.message ?: "未知错误"}" }
    }
}
