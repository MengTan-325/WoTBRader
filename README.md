# WoTB Radar V0.1

原生 Android / Kotlin / Jetpack Compose 用户端原型。

## 当前实现
- 玩家昵称或 ID 输入与本地演示资料展示
- 回放文件选择（Android 系统文件选择器）
- 查询、回放上传、数据中心三个页面

## 当前未实现
- 未连接中国服数据源
- 未上传回放到服务器
- 未解析 Replay 文件
- 未采集真实玩家生涯数据
- 页面中的玩家统计为虚构演示数据

## GitHub Actions 云端编译
仓库包含 `.github/workflows/android-build.yml`。向 main 分支推送代码后，GitHub Actions 会自动编译 Debug APK。成功后可在对应 workflow run 的 Artifacts 下载 `WoTBRadar-V0.1-debug`。

构建环境：JDK 17、Gradle 8.9、Android SDK 35。
