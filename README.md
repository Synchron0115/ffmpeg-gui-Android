# FFmpeg GUI（Android）

手机本地 FFmpeg 图形工具。内置 **FFmpeg 9.1 静态版**（aarch64 musl，单文件、无动态依赖），
App 自身无需 root，转码由内置二进制在应用私有目录执行。

- 输出目录：`/storage/emulated/0/Download/ffmpeg-gui/`
- 属性信息：`/storage/emulated/0/Download/ffmpeg-gui/属性信息/`
- 执行日志：`/storage/emulated/0/Download/ffmpeg-gui/Log/`
- 调试包（帮助与反馈 → 打包）：`/storage/emulated/0/Download/ffmpeg-gui/反馈/`

## 版本历史

| 版本 | 内容 |
|---|---|
| v1.0 | 初版：内置 FFmpeg + 6 项预设（转MP4/压缩/提MP3/转GIF/截图/试转）+ 完整命令 |
| v2.0 | 系统文件选择器（SAF）、属性信息、B站合成、视频拼接、加背景音、批量处理、WebView 指令集大全 |
| v2.1 | 深/浅色主题适配、属性信息输出 Markdown 并内置阅读器、交付目录 |
| v2.2 | 深浅色实时响应、属性信息详细中文化、输出提示框 + 打开文件夹、命令框加高、Log/属性信息子目录 |
| v2.3 | 修复「打开输出文件夹」在国产 ROM 上弹选择器/失败（显式 DocumentsUI 直达目录）；「帮助与反馈」面板：日志分级、调试采集（采集期间锁定“调试”级）、一键打包调试包（中文名译回英文）、文件分享（只读 ContentProvider）；属性失败诊断与退出码日志；控制台补刷去延迟 |

## 目录结构

```
ffmpeg-gui/
├── settings.gradle / build.gradle / gradle.properties
└── app/
    ├── build.gradle
    └── src/main/
        ├── AndroidManifest.xml
        ├── assets/ffmpeg          # 内置静态二进制（未入库，见下方说明）
        ├── assets/commands.html   # 指令集大全（WebView）
        ├── java/com/dsh/ffmpegui/
        │   ├── MainActivity.java  # 主界面
        │   ├── WebActivity.java   # 指令集 WebView
        │   ├── MdActivity.java    # Markdown 阅读器（v2.1+）
        │   └── ShareProvider.java # 只读文件分享 Provider（v2.3+）
        └── res/                   # 布局 / 颜色 / 主题 / drawable
```

## 构建

### 方式一：手机本地（build_apk.sh）
依赖：JDK 17、Android build-tools 34、platform-34、qemu-x86_64-static（用于在 arm64 手机上跑 x86_64 构建工具）。

```sh
./build_apk.sh /path/to/ffmpeg-gui
# 产物：app/build/ffmpeg-gui.apk（debug 签名）
```

### 方式二：电脑（Gradle）
依赖：JDK 17、Android SDK 34、Gradle 8.9。

```sh
cd ffmpeg-gui
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
gradle assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

## 内置二进制说明

`app/src/main/assets/ffmpeg` 为 **FFmpeg 9.1 aarch64 静态构建**（musl 工具链，11,154,832 字节），
SHA256：`096a799c61bfab505009a0c1e97e23cadfb70adc504d20cbc30042fed4f535a7`

构建方法见 `BUILD_INFO.md`（musl.cc 交叉工具链 + libx264/libmp3lame/libvorbis/zlib/mbedtls 静态链接）。

## 注意

- `targetSdk = 28`：Android 10+ 要求 targetSdk < 29 的应用才能执行私有目录中的二进制；同时获得传统存储权限，便于直接读写 `/sdcard`。
- 应用内执行 ffmpeg 不需要 root；如需在 MT 管理器/终端里使用，用 root 运行 `/data/local/tmp/ffmpeg` 或 KernelSU 的 `/data/adb/ksu/bin/ffmpeg`。
