# AboutMotion：实现与验证记录

## 用户确认的当前范围

- AboutMotion 只负责图片选择与动图替换；不整合 AboutSpoof 的型号/名称/品牌/硬件信息修改功能。
- AboutSpoof 原 ZIP 和设备信息脚本保持原状，用户可单独使用；不要让两个模块同时控制同一主题图片。
- 顶部卡片沿用 Settings 原始 View/LayoutParams/文字排版；不强行设置 ImageView 宽高。

## 图片实现

- 私有文件槽 hero/bg 使用固定只读 ContentProvider URI；输入 GIF/动态 WebP/PNG/JPEG，单文件 16 MiB、最大 16 MP。
- 顶部卡片实际 View 证据（本地 Settings.apk 与手机 system/priv-app/Settings/Settings.apk SHA-256 完全一致 D046980A1135950BEC625085A424B73F01B4E7FCE08B204B28DB23FB2AE8DE72）：VivoAboutPhoneFragment.onViewCreated 创建的 origin_logo_image ImageView ID 0x7f0a09a0，位于 origin_logo_image_grid_layout 容器 ID 0x7f0a09a2；系统图是 drawable about_phone_origin_os_img (0x7f080418)。另有 origin_logo_image_bg (0x7f0a09a1) 装饰层。
- 曾尝试改 Hero ImageView 高度，实机截图确认文字布局因此跑位。按用户最新意见删除尺寸调整；当前实现把 AnimatedImageDrawable 作为原始 origin_logo_image_grid_layout 的背景，不改任何原始 ImageView/LayoutParams，保留 Neo11/设备名称控件的原位置。
- GIF 动画由 AnimatedImageDrawable 播放；挂接/可见时启动，隐藏或脱离窗口时暂停。
- 图片缺失、Provider拒绝或解码异常时应保留系统图片；清除/卸载只影响本模块私有数据和 Hook。

## AboutSpoof 与安全边界

- AboutMotion 无设备信息覆写界面、Hook、Provider 配置接口或系统设置写入；用户要求设备信息仍由独立 AboutSpoof 管理。
- Provider 仅服务图片读取；只读 mode、白名单系统调用包/UID、固定 slot 验证。
- 不触碰 boot/system/vendor/vbmeta/AVB、活动主题 ZIP、Settings APK；不自动重启。

## 验证记录

- 目标 Settings APK 与设备 APK 哈希一致；反汇编 DEX/布局证据定位 Fragment、Hero ID 和容器。
- 设备曾实际记录 AboutMotion hero replaced via origin_logo_image；选图 GIF 导出确认为 170×170、200 帧、loop=0。
- 直接改 ImageView 高度曾产生文字重排；整卡容器背景方案的用户截图确认 Hero 图回到原卡片位置，Neo11/设备名称排版恢复。
- v18 从源码删除设备信息覆写后，Java 编译、DEX/APK 重打包和 v3 验证通过；此确切产物尚未在设备安装/回归。曾因 PackageIntercept 流程未完成一次更新测试，当前设备实际包仍为早期版本。安装回归前先核对原 APK 备份和恢复路径。
- 最新代码构建需要 javac + D8 + resources.arsc STORED 4 字节对齐 + apksig v3/ApkVerifier。修改是 Java only，复用既有 AAPT2 链接资源；若改清单或 res/ 必须重新链接。
