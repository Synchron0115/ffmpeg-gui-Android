# FFmpeg GUI（Android）

[![Release](https://img.shields.io/github/v/release/Synchron0115/ffmpeg-gui-Android?label=release)](https://github.com/Synchron0115/ffmpeg-gui-Android/releases)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B%20(arm64)-green)](#注意)

## 做数码小白也能用的小工具

这个项目就是为了让**不打命令、不看参数**的人也能用上 FFmpeg：装上 App 点几下就能转码、压缩、提取音频，
不用开电脑，不用 root，不认识的按钮先点「属性信息」看看文件是什么再决定。

### 四步上手

1. **装**：下载 [Releases](https://github.com/Synchron0115/ffmpeg-gui-Android/releases) 里最新的 `ffmpeg-gui-vX.Y.apk`，
   点安装（首次会问「允许安装未知来源应用」，同意即可）；打开后允许存储权限。
2. **选**：点「选择文件」，在系统文件选择器里挑一个视频或音频（相册、下载、U 盘都行）。
3. **点**：想要什么点什么——
   - 「提取音频」→ 直接出 MP3
   - 「压缩视频」→ 文件变小，画质够看
   - 「转GIF」「截图」→ 做表情包、封面
   - 「试转10秒」→ 先剪 10 秒看看效果，不浪费时间
   - 「B站缓存」→ 直接列出 B站 已下载的缓存（Shizuku / root / adb 三种直读方式），点封面预览后一键合成；
     没有这些权限时会提示直接选 `video.m4s` + `audio.m4s` 合成
   - 「视频拼接」→ 一次多选几个片段，按选择顺序拼成一条
   - 「加背景音」→ 先选视频（成品时长以视频为准），再选音乐，音乐不够长会自动循环
   - 「批量处理」→ 先点「选择文件夹」，一个文件夹里的文件一次转完
4. **拿**：转完会弹提示，点「分享文件」发给别人，或点「打开输出文件夹」直接进目录。

成品统一在 `/storage/emulated/0/Download/ffmpeg-gui/`，用手机自带的「文件管理 → 下载」也能找到。

### 不会用 / 出问题的时候

- **先看属性信息**：文件格式、时长、码率一目了然，再决定怎么转。
- **想自己写命令**：点底部「FFmpeg常用指令集」，里面有常用的示例，复制过来改改就能跑。
- **出错要反馈**：更多 → 日志与反馈 → 采集调试信息 → 复现一次问题 → 结束采集 → 打包并反馈，
  把生成的 zip 分享出来就行（文件名和路径已自动译成英文，方便排查）。
- 免费、无广告、离线可用（只有分享和下载更新需要联网）。
- **换外观**：点「更多 → 外观」，可选浅色（默认）/ 深色 / 跟随系统。
- **界面**：「更多」和它的二级页面与首页同一套圆角面板样式，底部统一是「返回」，操作完回到上一级。
  按钮按对比度分两档（「执行」那种实心高对比 /「属性信息」那种低对比），点按有 0.2s 闪变动画；
  「返回」只闪文字不加底色，「取消」是红底白字换成白底红字再换回；指令集页面里的按钮也用这同一套对换动画；`docs.zip` 里两份 HTML 的「复制」按钮同样是对换动画。
- **反馈问题**：点「更多 → 日志与反馈 → 打包并反馈」，打包完成后点「直接反馈」，
  作者邮箱 `Synchron0115@qq.com` 会自动复制到剪切板、调试包作为附件交给邮件应用，
  在「收件人」处粘贴后发送即可；也可以直接发邮件到 `Synchron0115@qq.com`。
- **检查更新**：点「更多 → 检查更新」，与 GitHub 最新版本比对，有新版可直接下载 APK。

## 上游引用与鸣谢

本项目不是从零写的，大量能力建立在这些上游项目之上。下面把所有**引用、修改、移植**的地方逐条列清楚，
方便核对来源、也方便上游作者知道成果被用在了哪里。

### 运行时随包分发

| 上游项目 | 许可 | 引用方式 | 在本项目中的修改 |
|---|---|---|---|
| [FFmpeg](https://ffmpeg.org/) 9.1 | GPL-3.0-or-later（`--enable-gpl --enable-version3`） | 静态二进制 `assets/ffmpeg.gz`（v3.6 起 gzip 存放，首次启动解压） | 裁剪式 `configure`：只启用 App 用到的协议/解封装/解码/编码/滤镜/BSF（清单见 [docs/ffmpeg-build.md](docs/ffmpeg-build.md)），并加入 libdav1d 以支持 AV1 解码 |
| [libx264](https://www.videolan.org/developers/x264.html) | GPL-2.0-or-later | 编译进上面的 ffmpeg | 无修改 |
| [LAME](https://lame.sourceforge.io/) | LGPL-2.0-or-later | 同上 | 无修改 |
| [libvorbis](https://xiph.org/vorbis/) | BSD-3-Clause | 同上 | 无修改 |
| [dav1d](https://code.videolan.org/videolan/dav1d) 1.5.0 | BSD-2-Clause | 同上 | 无修改 |
| [Mbed TLS](https://www.trustedfirmware.org/projects/mbed-tls/) | Apache-2.0 | 同上 | 无修改 |
| [musl libc](https://musl.libc.org/) | MIT | 静态链接进 ffmpeg | 无修改 |
| [zlib](https://zlib.net/) | Zlib | 同上 | 无修改 |
| [Shizuku](https://github.com/RikkaApps/Shizuku) API/Provider 13.1.5 | Apache-2.0 | `libs/shizuku-*.jar` | 调用其 API 以 shell 身份读 B 站缓存目录；`ShizukuProvider` 的自动 Sui 初始化在 `App.java` 里被禁用（部分 ROM 会崩） |

### 源码引入（改过的）

| 上游项目 | 许可 | 引入了什么 | 修改内容 |
|---|---|---|---|
| [libadb-android](https://github.com/MuntashirAkon/libadb-android) 3.1.1 | GPL-3.0-or-later 或 Apache-2.0 | `app/src/main/java/io/github/muntashirakon/adb/`：adb 协议、TLS 连接、配对（SPAKE2）、mDNS 发现 | ① 去掉 BouncyCastle 依赖，换成自带的 ed25519/x25519 实现；② `pair()` 递归 bug 修复（子类 `BiliAdb.pair` 必须调 `super.pair`）；③ 连接超时从 `Long.MAX_VALUE` 改为可配置（App 侧设 15s）；④ 新增 `connectAuto()` 记录实际端口，供界面回填 |
| [spake2-java](https://github.com/muntashirakon/spake2-java) 2.2.1 | LGPL-3.0 | `io/github/muntashirakon/crypto/spake2/` | 随 libadb 一起引入，为了与 BoringSSL 兼容的配对实现；未改算法逻辑 |
| [ed25519-java](https://github.com/str4d/ed25519-java)（经 libadb 引入） | CC0-1.0 | `io/github/muntashirakon/crypto/ed25519/` | 无修改 |

### 设计与思路参考

| 来源 | 借鉴内容 |
|---|---|
| [Shizuku](https://github.com/RikkaApps/Shizuku) 官方文档 | 无 root 以 shell 身份执行命令的整套用法 |
| [libadb-android](https://github.com/MuntashirAkon/libadb-android) 的 `AbsAdbConnectionManager` | App 内完成「配对 → 连接 → openStream」的状态划分，本项目在此基础上补了超时与端口记忆 |
| B 站缓存目录结构（`entry.json` / `video.m4s` / `audio.m4s` / `cover.jpg`） | 直读、残损识别、预览的判据均来自社区长期整理的公开资料 |

### 本项目自己的部分

App 的全部 Java 业务代码（`app/src/main/java/com/gui_ffmpeg/synchron/`）、布局、图标、指令集页面
（`assets/commands.html`）、文档均原创，按 GPL-3.0 授权，版权归项目作者所有。

> 若你是上述任一项的作者，发现引用方式或署名有误，请开 issue 指出，会及时更正。

## 项目简介

手机本地 FFmpeg 图形工具。内置 **FFmpeg 9.1 静态版**（aarch64 musl，单文件、无动态依赖），
App 自身无需 root，转码由内置二进制在应用私有目录执行。

- 输出目录：`/storage/emulated/0/Download/ffmpeg-gui/`
- 属性信息：`/storage/emulated/0/Download/ffmpeg-gui/属性信息/`
- 执行日志：`/storage/emulated/0/Download/ffmpeg-gui/Log/`
- 调试包（帮助与反馈 → 打包）：`/storage/emulated/0/Download/ffmpeg-gui/反馈/`

## 下载

各版本 APK、源码包与 SHA256 校验文件见 [Releases](https://github.com/Synchron0115/ffmpeg-gui-Android/releases)，
最新版：[v3.9.1](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.9.1)（见 [CHANGELOG](CHANGELOG.md)）。旧版本（v1.0–v2.3）已合并为 [legacy-v1.0-v2.3](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/legacy-v1.0-v2.3)，**早期版本，不推荐使用**。

## 版本历史

完整变更见 [CHANGELOG.md](CHANGELOG.md)。

| 版本 | 日期 | 内容 |
|---|---|---|
| [v3.9.1](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.9.1) | 2026-12-26 | 两处日志/提示文案修正：`biliLogTitle` 不再把「有 entry 但标题不可读」误标为「无 entry.json」，预览 0 帧且 `PREVIEW_RC=0` 时提示「未抽到关键帧」而非「未知错误」；构建脚本 `javac` 加 `-encoding UTF-8`。**签名变更**（`CN=Synchron`），需卸载旧版再装 |
| [v3.9](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.9) | 2026-12-09 | 修「准备 shell 端 ffmpeg」长时间卡死（进程内记忆已落位版本、落位前先比对哈希不重复拷 13MB、60 秒预算）、su 通道读流阻塞导致超时失效、预览 `-vsync`→`-fps_mode`（FFmpeg 9.1 已移除）、关键帧稀疏时扩大取样窗口；B站缓存缺失标注改为中性合并文案并移出封面框、缺 entry 时优先显示目录名；修纯提示弹窗点「知道了」闪退、「访问方式」返回回到上一级 |
| [v3.8](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.8) | 2026-12-09 | v3.7 回归修复：时长探测改到主进程启动前并加 3 秒超时（修「同一命令时好时坏」）、`running` 复位移入 finally（修「永远已有任务在运行」）、失败提示按 stderr 翻译、存储面板补换行 |
| [v3.7](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.7) | 2026-12-09 | 控制台滚底状态机重写（过度滚底/手势打断）、剩余时长预估、Shizuku 通道 ffmpeg 落位修复、指令集「填入」一键带回首页、占位符全项目统一、日志去噪、封面占位文案拆分、大文件预览只解关键帧提速；README 新增上游引用与鸣谢 |
| [v3.6](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.6) | 2026-12-08 | 体验修复与瘦身：刷新不再打断用户、大文件预览白屏、属性信息分享可用了、adb 配对/连接二合一；**APK 13.0MB → 6.4MB**（内置 ffmpeg 改 gzip 打包）；去掉 13MB shell 中转副本；去掉输出目录「属性信息」的自动删除 |
| [v3.5](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.5) | 2026-12-08 | 安全修复：Intent 注入、shell 端 ffmpeg 哈希校验、自动更新校验、红队审计 14 项问题；「更多」新增「存储与缓存」面板；封面缓存压缩存储并兼容 PNG；残损缓存识别（红色「源文件缺失！」角标、缺 entry 占位、60 秒预览播放）；「双开版」角标 |
| [v3.4](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.4) | 2026-12-07 | 修复 Shizuku 通道读不到封面（base64 输出被尾部标记污染）；通道自检新增「封面读取」；B站缓存列表窗口加高，一页 6 个不用滚动 |
| v3.3 | 2026-12-06 | 「B站合成」升级为「B站缓存」：读 entry.json/cover.jpg 双栏分页浏览缓存，预览页选 -c 流合并或转 H.264；缓存访问支持 自动 / Shizuku / root / adb / 传统 五种方式（Shizuku 用于无 root 设备） |
| [v3.2](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.2) | 2026-12-06 | 检查更新（比对 GitHub 最新 Release 并下载）、反馈一步直达邮件、采集状态误报修复、日志移到 `Log/self-test.log`、「更多」与二级页面统一圆角 UI + 点按动画、按钮高/低对比度、指令集模板改占位符与工作目录修复、控制台自动跟随修复、修复分享整目录 |
| v3.1 | 2026-12-06 | 「更多」三级菜单、深色/浅色/跟随系统外观、关于页（开源许可/邮箱/GitHub）、打包后「直接反馈」邮件、修复 Markdown 表格链接渲染、浅色抽象新图标、指令集（Markdown 入仓 / HTML 进 Release） |
| v3.0（内部版） | 2026-12-06 | 现代深色 + 青色高光全新 UI（固定深色）、新图标、包名改为 com.gui_ffmpeg.synchron、控制台不再强制滚底、「加背景音」以视频为基底、GPL-3.0 开源合规 |
| [v2.3](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/legacy-v1.0-v2.3) | 2026-12-06 | 「帮助与反馈」（日志分级 / 调试采集 / 一键打包 / 文件分享）、修复打开输出文件夹、属性失败诊断、控制台补刷 |
| [v2.2](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/legacy-v1.0-v2.3) | 2026-12-06 | 深浅色实时响应、属性信息详细中文化、输出提示 + 打开文件夹、命令框加高、Log/属性信息分类 |
| [v2.1](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/legacy-v1.0-v2.3) | 2026-12-06 | 深浅色主题、属性信息 Markdown + 内置阅读器 |
| [v2.0](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/legacy-v1.0-v2.3) | 2026-12-06 | 系统文件选择器、属性信息、B 站合成、拼接/配乐、批量处理、指令集大全 |
| [v1.0](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/legacy-v1.0-v2.3) | 2026-12-06 | 初版：内置 FFmpeg + 6 项预设 + 完整命令 |

## 目录结构

```
ffmpeg-gui/
├── README.md / CHANGELOG.md
├── LICENSE / THIRD-PARTY-NOTICES.md   # GPL-3.0 与第三方组件声明
├── licenses/                  # 各第三方组件许可证全文
├── docs/ffmpeg-build.md       # 内置 FFmpeg 的构建配置与源码校验值（记录）
├── docs/ffmpeg-build-guide.md # 手把手从零构建内置 FFmpeg（操作手册）
├── docs/ffmpeg-cheatsheet.md  # FFmpeg 常用指令集（Markdown 版，每命令一代码块）
├── docs/ffmpeg-commands.md    # FFmpeg 指令集大全（Markdown 版，每命令一代码块）
├── checksums/                 # 各版本 APK 与源码包的 SHA256
├── settings.gradle / build.gradle / gradle.properties
└── app/
    ├── build.gradle
    └── src/main/
        ├── AndroidManifest.xml
        ├── assets/ffmpeg          # 内置静态二进制（未入库，见下方说明）
        ├── assets/commands.html   # 指令集大全（WebView）
        ├── java/com/gui_ffmpeg/synchron/
        │   ├── MainActivity.java  # 主界面
        │   ├── WebActivity.java   # 指令集 WebView
        │   ├── MdActivity.java    # Markdown 阅读器（v2.1+）
        │   ├── ThemeUtil.java     # 深色 / 浅色 / 跟随系统（v3.1+）
        │   └── ShareProvider.java # 只读文件分享 Provider（v2.3+）
        └── assets/licenses/     # APK 内自带的许可证与第三方声明（v3.0+）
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

`app/src/main/assets/ffmpeg` 为 **FFmpeg 9.1 aarch64 静态构建**（musl 工具链，**13,309,280 字节**），
SHA256：`05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9`

**这个文件不入库**（`.gitignore` 排除，13 MB 二进制不适合进 git 历史），
所以 `git clone` 之后直接构建会因缺少它而失败。获取方式：

### 直接下载 Release 里的独立资产（推荐）

二进制不随 APK 版本变化，因此作为独立资产挂在 Release 上，文件名带内容哈希前缀：

```sh
cd app/src/main/assets
BASE=https://github.com/Synchron0115/ffmpeg-gui-Android/releases/download/v3.9

curl -LO $BASE/ffmpeg-9.1-aarch64-musl-05f6a6117c6a.gz
gunzip -c ffmpeg-9.1-aarch64-musl-05f6a6117c6a.gz > ffmpeg
rm ffmpeg-9.1-aarch64-musl-05f6a6117c6a.gz
chmod +x ffmpeg

sha256sum ffmpeg
# 应为 05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9
```

也可以从任意 APK 里解（`assets/ffmpeg.gz` 就是同一个字节流）：

```sh
curl -LO https://github.com/Synchron0115/ffmpeg-gui-Android/releases/download/v3.9/ffmpeg-gui-v3.9.apk
python3 -c "import zipfile;zipfile.ZipFile('ffmpeg-gui-v3.9.apk').extract('assets/ffmpeg.gz','.')"
gunzip -c assets/ffmpeg.gz > app/src/main/assets/ffmpeg
```

两条路拿到的文件与 App 运行时实际校验的完全一致，可放心用于构建。

### 自己交叉编译

构建配置（musl.cc 工具链 + libx264/libmp3lame/libvorbis/zlib/mbedtls/libdav1d 静态链接）
见 [docs/ffmpeg-build-guide.md](docs/ffmpeg-build-guide.md)（手把手步骤）
与 [docs/ffmpeg-build.md](docs/ffmpeg-build.md)（配置记录）。注意用自编二进制时要同步改
`MainActivity.java` 里的 `FFMPEG_SHA256` / `FFMPEG_SIZE`，否则 App 会判定文件损坏而不停重新解压。

## 反馈与联系

- **作者邮箱**：`Synchron0115@qq.com`（[点击发邮件](mailto:Synchron0115@qq.com)）
- **App 内反馈**：「更多 → 日志与反馈 → 采集调试信息 → 打包并反馈 → 直接反馈」，
  会在设备上只有一个邮件应用时一步直达其写信页（不弹系统分享面板；装了多个邮件应用则弹出选择器让你挑），
  自动填好主题、正文模板与设备信息、
  把调试包 zip 作为附件，并把作者邮箱复制到剪切板，在「收件人」处粘贴后发送即可。
  （网易邮箱大师等应用无法在一次调用中同时填入收件人与附件，故收件人改用复制粘贴。）
- **GitHub Issues**：<https://github.com/Synchron0115/ffmpeg-gui-Android/issues>
- 反馈时请尽量说明：机型与系统版本、操作步骤、期望结果与实际结果；有调试包更好。

## 指令集（Markdown / HTML）

仓库内提供 Markdown 版（GitHub 网页直接预览；每命令一个代码块，网页上每块自带「复制」按钮）：

- [FFmpeg 常用指令集](docs/ffmpeg-cheatsheet.md)：常用场景与命令。
- [FFmpeg 指令集大全](docs/ffmpeg-commands.md)：按场景分组的完整命令清单。

Markdown 是纯文本格式，本身不含按钮；手机 / 本地打开时没有「复制」按钮（按钮由 GitHub 网页渲染）。
要逐条复制，请用 Release 附件的 `docs.zip`（解压后是两个 HTML，离线浏览器打开，每条命令一个「复制」按钮，
指令集大全还带搜索；GitHub 附件名不支持中文，所以统一打包成 `docs.zip`）：

- [v3.2 Release](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.2)：`docs.zip` 内含
  `《FFmpeg 常用指令集》.html` 与 `《FFmpeg 指令集大全》.html`。

## 校验

每个 Release 均附带 `ffmpeg-gui-vX.Y.SHA256SUMS`（内容同时收录在仓库 `checksums/` 目录）：

```sh
sha256sum -c ffmpeg-gui-v2.3.SHA256SUMS
```

## 许可证

本项目以 **GPL-3.0** 发布：随 App 分发的 FFmpeg 采用 `--enable-gpl --enable-version3` 构建，
整体构成 GPLv3 衍生作品，因此源码同样以 GPLv3 提供。

- 许可证全文：[LICENSE](LICENSE)
- 第三方组件与源码获取方式：[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)
- 手把手构建内置 FFmpeg（照着敲就能编出来）：[docs/ffmpeg-build-guide.md](docs/ffmpeg-build-guide.md)
- 内置 FFmpeg 的构建配置与源码校验值：[docs/ffmpeg-build.md](docs/ffmpeg-build.md)
- App 内也可离线查看：「更多 → 关于 → 开源许可与第三方声明」

## 注意

- **包名**：v3.0 起为 `com.gui_ffmpeg.synchron`，与 2.x（`com.dsh.ffmpegui`）是两个应用，
  可以并存安装；升级到 3.0 后旧版可卸载（设置与日志级别不继承）。
- `targetSdk = 28`：Android 10+ 要求 targetSdk < 29 的应用才能执行私有目录中的二进制；同时获得传统存储权限，便于直接读写 `/sdcard`。
- 应用内执行 ffmpeg 不需要 root；如需在 MT 管理器/终端里使用，用 root 运行 `/data/local/tmp/ffmpeg` 或 KernelSU 的 `/data/adb/ksu/bin/ffmpeg`。
