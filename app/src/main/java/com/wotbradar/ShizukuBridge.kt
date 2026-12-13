package com.wotbradar

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuBridge {
    private const val REQUEST_CODE = 1001
    @Volatile private var listenerInstalled = false

    fun status(): String = try {
        if (!Shizuku.pingBinder()) "未检测到 Shizuku 服务：请先启动 Shizuku"
        else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) "Shizuku 已连接且已授权"
        else "已连接 Shizuku，但 WoTB Radar 尚未获得授权"
    } catch (e: Throwable) {
        "检测 Shizuku 失败：${e.message ?: e.javaClass.simpleName}"
    }

    fun requestAccess(onResult: (String) -> Unit): String {
        return try {
            if (!Shizuku.pingBinder()) {
                "未检测到 Shizuku 服务。请先启动 Shizuku，再返回此处点击检测。"
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                "已获得 Shizuku 授权；Replay 自动读取服务尚未接入。"
            } else {
                if (!listenerInstalled) {
                    Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
                        if (requestCode == REQUEST_CODE) {
                            onResult(if (grantResult == PackageManager.PERMISSION_GRANTED) {
                                "Shizuku 授权成功；Replay 自动读取服务尚未接入。"
                            } else {
                                "Shizuku 授权未通过，请在 Shizuku 应用中允许 WoTB Radar。"
                            })
                        }
                    }
                    listenerInstalled = true
                }
                Shizuku.requestPermission(REQUEST_CODE)
                "已向 Shizuku 发出授权请求，请查看 Shizuku 弹出的授权窗口。"
            }
        } catch (e: Throwable) {
            "Shizuku 请求失败：${e.message ?: e.javaClass.simpleName}"
        }
    }
}
