# WoTB Radar V0.2

Android 用户端开发版，Kotlin + Jetpack Compose。

## 本版改动
- 战斗识别页：请求 Android MediaProjection 授权，并启动前台屏幕捕获服务。
- OCR：集成 ML Kit 中文文字识别，检测包含至少 14 行候选文本的画面。
- 玩家列表：固定 14 个位置，未获得数据时显示灰色占位。
- 服务端请求：识别结果 POST 到配置服务器的 `/api/v1/battles/players`，请求字段为 `source` 和 `players`。
- Replay：保留 Android 系统文件选择器。
- Shizuku：加入 Binder 检测和权限请求入口。

## 当前限制
- 14 行 OCR 候选文本只是基础触发规则，尚未针对真实国服加载界面截图校准；不能保证当前版本准确区分玩家昵称、队伍和顺序。
- 服务端接口路径与 JSON 协议是暂定约定，必须与服务端实现保持一致；未配置服务器时不会上传。
- 当前尚未解析服务器响应并填充 14 个玩家卡片，也未实现可靠的离线重试队列和战斗 ID 去重。
- Shizuku 已接入服务检测/授权 API，但尚无 Shizuku UserService，因此不能自动读取游戏私有 Replay 目录。
- MediaProjection 必须由用户通过 Android 系统弹窗授权；系统可能在应用重启或会话结束后要求重新授权。

## 构建
GitHub Actions 在 push main 后构建 Debug APK，成功后从 workflow run 的 Artifacts 下载。
