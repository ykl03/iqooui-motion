# iqooui动图 (iqooui-motion)

给 vivo / iQOO（OriginOS、FuntouchOS）的「设置」与「关于手机」页面加动图背景的 LSPosed 模块：
顶部卡片、设置主页、二级页面、拨号器等都可以换成 GIF / 动态 WebP / 静音或带原声的 MP4。

只改运行时显示，**不写系统分区、不改主题包、不改设备信息**。

<p align="center">
  <img src="docs/screenshot-1.jpg" width="320" alt="设置界面">
  <img src="docs/screenshot-2.jpg" width="320" alt="页面背景开关">
</p>

## 功能

### 当前版本 2.3.6

- 修复从“关于手机”切到后台后，MP4 原声或独立音频仍继续播放的问题，并在窗口失去焦点时立即停止播放。

- 顶部卡片：GIF / WebP / MP4，可关闭循环（播放一次停在最后一帧）
- 进入「关于手机」时是否自动播放
- 顶部卡片可播放 MP4 原声，也可选择独立音频替换原声，音量 0–100%。点「恢复原声」清除替换，重新进入「关于本机」生效，不修改原 MP4。
- 自定义音频与卡片媒体相互独立：不受 MP4 时长限制，播完为止（开启循环则持续循环）；卡片是静态图片、GIF 或 WebP 时同样播放。离开「关于本机」立即停止。页面背景始终静音。
- 页面背景：设置主页、关于手机、二级及更深页面、拨号器，均可单独开关
- 「视频背景续播」默认关闭。开启后，同一进程内的设置页面共享 MP4 / mpkg 背景进度，离开时暂停，返回时继续。进程重启后从头播放；顶部卡片不受影响。
- 覆盖的厂商页面：通知与状态栏插件、电池各页、游戏魔盒、分屏 / 小窗、健康使用设备、
  原子通知、双卡与移动网络、音质音效、投屏、导航、快捷功能等
- 退出页面立即停止播放

## 游戏直驱供电（2.2.0）

默认关闭。启用 LSPosed 的「游戏魔盒」作用域后，可在模块内打开联动。已插有线电源进入游戏，或在游戏前台插线时，如果电池健康且电量至少 20%，模块可向原厂请求开启直驱。退后台、退出游戏或熄屏时，只请求关闭本次联动开启的直驱，不影响进游戏前已开启的直驱。保留原厂确认及温控，强制结束游戏魔盒时不能保证收到退出回调。已在 iQOO Neo11 验证，其他设备的兼容性未验证。

## 环境要求

- Android 13 及以上（视频硬件解码需 API 29+，模块最低 API 28）
- LSPosed（Zygisk 或 KernelSU 版本），模块 API 102
- 目标系统：vivo / iQOO 的 OriginOS 或 FuntouchOS（设置应用为 `com.android.settings`）

在其它 ROM 上模块不会生效，也不会导致系统应用崩溃：所有注入点都按包名与类名匹配，
匹配不到就跳过。

## 从旧包名迁移

新包名为 `io.github.ykl03.iqoo_motion`，可与旧包 `dev.iqooui.motion` 并存，不能覆盖升级。

1. 从 [2.2.2 发布页](https://github.com/ykl03/iqooui-motion/releases/tag/v2.2.2) 下载 [旧包名迁移版](https://github.com/ykl03/iqooui-motion/releases/download/v2.2.2/AboutMotion-2.2.2-legacy-migration.apk)，覆盖安装旧应用。在「素材与设置迁移」导出 ZIP。
2. 安装[新包正式版](https://github.com/ykl03/iqooui-motion/releases/latest)，从同一位置导入刚才的 ZIP。**导入会替换新包内的卡片、背景、音频、音量和显示开关；备份里没有的素材会被清除。** 不会改动旧包数据，也不会迁移直驱联动、更新偏好或 LSPosed 作用域。
3. 在 LSPosed 停用旧模块、启用新模块并重新勾选作用域。确认新包的素材与功能正常前，不要卸载旧包或删除备份。

迁移完成后，可在 [LSPosed 模块索引](https://modules.lsposed.org/module/io.github.ykl03.iqoo_motion/) 查找同包名的后续版本；索引可能晚于 GitHub 发布。

## 安装

1. 在 [GitHub Releases](https://github.com/ykl03/iqooui-motion/releases) 的 Assets 中下载 `AboutMotion-*.apk` 并安装（桌面名「iqooui动图」），无需自行构建。
2. 在 LSPosed 中启用模块，勾选作用域（建议全勾，见下）。
3. 重新打开对应应用；常驻进程（电话、电池、原子通知等）需要重启手机才会加载模块。

作用域列表：

```
com.android.settings, com.android.phone, com.android.contacts, com.android.incallui,
com.vivo.systemuiplugin, com.vivo.upslide, com.vivo.SmartKey, com.vivo.upnpserver,
com.iqoopowersaving, com.vivo.smartmultiwindow, com.vivo.gamecube,
com.vivo.familycare.local, com.vivo.assistant, com.vivo.connbase, com.vivo.audiofx
```

## 应用更新

打开模块应用时默认自动检查 GitHub 最新正式版，最多每 24 小时发起一次自动检查，不在后台轮询。发现新版本后，可勾选「不再提醒此版本」；后续正式版仍会提示。也可以关闭「自动检查更新」，或随时手动检查。应用只查询公开版本信息，通过浏览器打开发布页，不自动下载或安装 APK。

## 素材建议

| 位置 | 推荐尺寸 | 说明 |
| --- | --- | --- |
| 顶部卡片 | 1248 × 699 以上（约 16:9） | 居中裁切填满，构图尽量居中 |
| 页面背景 | 1440 × 3168（与屏幕同比例） | 全屏竖图，底部控件区别放重要内容 |
| MP4 | 不限制时长，长边 ≤ 3840，≤ 500 MB | 保留原音轨（封装器支持的编码）；导入需要约两倍文件大小的可用空间 |
| mpkg | 同上 | 壁纸引擎导出的 PKGM 容器；只提取其中第一个内嵌 MP4，preview.gif 与 project.json 不导入 |

## 已知限制

- **连接中心**：页面运行在 `com.vivo.handoff` 共享进程，不是独立包，LSPosed 按包注入无法命中。
- 跳转到其它应用的入口不在范围：互传、打印、智能车载、移动KTV、空间音频、主题、文件管理、安全中心。
- 原生 Jetpack Compose 页面（如「使用情况访问」）背景由 Compose 绘制，不显示动图。
- 画面与声音分别解码，长循环下可能有毫秒级不同步。
- 不同 ROM 版本的页面结构可能变化，匹配不到时该页面保持原样。

## 构建

Windows 用 `build.ps1`，Linux / macOS 用 `build.sh`；CI 见 `.github/workflows/build.yml`。

见 [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md)。简述：

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-17+"
powershell -ExecutionPolicy Bypass -File build.ps1 -KeystorePassword <口令> -Toolchain <工具目录> -Output AboutMotion.apk
```

```bash
ABOUTMOTION_KEYSTORE_PASSWORD=<口令> ./build.sh -t <工具目录> -k <keystore> -o AboutMotion.apk
```

仓库内不含签名密钥，请自备 keystore，并保证它不进版本库（`.gitignore` 已忽略）。
CI 会自动从 Maven Central 取 libxposed API 并构建，见 `.github/workflows/build.yml`。

## 致谢与来源

- 本项目由 [ykl03](https://github.com/ykl03) 维护。版权和再分发署名要求见 [版权与署名声明](NOTICE.md)。
- 使用 [libxposed API 102](https://github.com/libxposed/api)。

## 许可

本项目自有代码按 [GPL-3.0-only](LICENSE) 发布，并适用 [署名声明](NOTICE.md) 中的 GPL 第 7(b) 条署名要求。

- **发布二开版**时须保留本项目名称、版权声明和仓库链接，注明修改及日期，并按 GPL-3.0 提供所发布版本的**完整对应源码**，包括修改后的源码和必要的构建脚本。发布 APK 时，可在同一发布页附上免费的对应源码链接；只给 APK、补丁或未修改的上游源码不够。
- 仅私下修改而未分发，不要求公开。第三方材料仍按各自原许可；此前已经按 MIT 授权的副本不受本次变更影响。

修改系统应用行为有风险，使用前请自行备份并确认可回滚。
