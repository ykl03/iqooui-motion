# 开发说明

## 目录结构

```
src/local/aboutmotion/neo11/     Java 源码（libxposed API 102）
assets/xposed/META-INF/xposed/   模块元数据：module.prop、scope.list、java_init.list
res/                             资源（图标、xposedscope 数组）
tools/SignApk.java               内置签名工具（apksig）
repack_apk.py                    重新打包并对齐 resources.arsc
build.ps1                        一键构建 + 签名 + 校验
```

## 关键类

| 文件 | 作用 |
| --- | --- |
| `ModernEntry` | 模块入口，按包名分发 |
| `AboutHook` | 各页面注入点、视图查找、背景挂载 |
| `ExternalSettings` | 厂商设置页面白名单与进程白名单 |
| `HeroVideo` | 顶部卡片与页面背景的 TextureView 播放层 |
| `HardwareLoop` | MediaCodec 硬件解码 + PTS 调度 + 循环 |
| `VideoImport` | 无损重封装 MP4（保留视频轨与可封装音轨） |
| `PageCanvas` / `BatteryBackdrop` | 清理页面根容器的不透明画布 |
| `ImageStore` | 只读 ContentProvider，向受信进程提供私有多媒体 |
| `PickerActivity` | 设置界面 |

## 构建依赖

把下列文件放进 `-Toolchain` 指定的目录（默认 `./toolchain`，已被 `.gitignore` 忽略）：

```
android-all-15.jar              Android 15 平台桩（编译与 aapt2 link 用）
libxposed-api-102.jar           libxposed API 102
apksig.jar                      Google apksig（可选；也可用 build-tools 的 apksigner）
aapt2-bin/aapt2(.exe)           AAPT2
android-sdk/cmdline-tools/latest/bin/d8   D8（也可用 ANDROID_HOME 里的）
```

`android-all-15.jar` 可用 `android.jar` 代替（`-Toolchain` 里的优先）。

## 签名

仓库不包含密钥。自建：

```bash
keytool -genkeypair -v -keystore aboutmotion.keystore -alias aboutmotion \
  -keyalg RSA -keysize 2048 -validity 10000
```

构建时通过 `-Keystore` / `-KeystoreAlias` / `-KeystorePassword` 传入，或用环境变量
`ABOUTMOTION_KEYSTORE`、`ABOUTMOTION_KEYSTORE_ALIAS`。签名后会自动用 apksig 校验 v2/v3。

## 调试

```bash
adb shell su -c "ls -t /data/adb/lspd/log/verbose_*.log | head -1"   # LSPosed 日志
adb logcat -s AboutMotion                                            # 模块自身日志
```

模块日志前缀：`hero video`、`hero attach`、`background installed`、`ext page`。

## 设计取舍

- 视频走 TextureView + MediaCodec，不依赖 MediaPlayer 渲染画面，便于控制末帧与循环。
- 原声用独立 MediaPlayer 只出声，与画面并行解码；由此带来毫秒级不同步的可能。
- 页面背景位于控件之下（`translationZ = -1`），顶部卡片位于原图之上（`z = 4`）。
- 单次播放结束后保留纹理上的最后一帧，不再切换到截图，避免缩放跳变。## 常见问题

- PowerShell 提示「禁止运行脚本」：用 `powershell -ExecutionPolicy Bypass -File build.ps1 ...`。
- 构建中间产物在 `about-motion/build/<guid>/`，构建结束自动清理。
- 若 `javac` 报 `could not create parent directories`，说明工作目录不可写，请确认仓库目录有写权限。


## 应用标识

包名 `dev.iqooui.motion`，Provider `dev.iqooui.motion.images`。若 fork 后要改包名，需同步修改：
`AndroidManifest.xml`、`assets/xposed/META-INF/xposed/java_init.list`、`ImageStore.AUTH`。

## CI

`.github/workflows/build.yml` 在 Ubuntu 上自动完成：

1. 安装 JDK 17、Android SDK platform 35 与 build-tools 35；
2. 从 Maven Central 下载 `io.github.libxposed:api:102.0.0`；
3. 用 `build-tools/35.0.0/aapt2` 与 `apksigner` 构建签名（临时 CI 密钥）；
4. 上传 `AboutMotion-ci.apk` 作为构建产物。

CI 产物只用于验证能构建；正式发布请用你自己的 keystore 本地构建。
