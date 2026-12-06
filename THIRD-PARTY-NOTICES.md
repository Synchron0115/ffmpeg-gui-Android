# 第三方组件与开源许可声明

本仓库（FFmpeg GUI for Android）以 **GPL-3.0** 发布（见 [LICENSE](LICENSE)）。
原因是随 App 分发的 FFmpeg 采用 `--enable-gpl --enable-version3` 构建，整体构成 GPLv3 衍生作品，
因此本项目源码同样以 GPLv3 提供，供任何人获取、修改与再分发。

## 随 APK 分发的组件

| 组件 | 版本 | 许可证 | 用途 | 来源 |
|---|---|---|---|---|
| FFmpeg（`ffmpeg` 静态二进制，含 `ffprobe` 能力） | 9.1 | GPL-3.0-or-later（构建时启用 `--enable-gpl --enable-version3`） | 全部音视频处理 | https://ffmpeg.org/ |
| libx264 | 与 FFmpeg 9.1 配套 | GPL-2.0-or-later | H.264 编码 | https://www.videolan.org/developers/x264.html |
| LAME（libmp3lame） | 与 FFmpeg 9.1 配套 | LGPL-2.0-or-later | MP3 编码 | https://lame.sourceforge.io/ |
| libvorbis | 与 FFmpeg 9.1 配套 | BSD-3-Clause | Vorbis 音频编码 | https://xiph.org/vorbis/ |
| libdav1d（dav1d） | 1.5.0 | BSD-2-Clause | AV1 视频解码（B站 AV1 缓存转 H.264 需要） | https://code.videolan.org/videolan/dav1d |
| zlib | 与 FFmpeg 9.1 配套 | Zlib | 压缩支持 | https://zlib.net/ |
| Mbed TLS | 与 FFmpeg 9.1 配套 | Apache-2.0 | TLS（https 协议支持） | https://www.trustedfirmware.org/projects/mbed-tls/ |
| musl libc | 与 FFmpeg 9.1 配套 | MIT | 静态 C 运行库 | https://musl.libc.org/ |
| Shizuku API / Provider | 13.1.5 | Apache-2.0 | 无 root 时以 shell 身份读取 B站缓存（可选，未安装不影响使用） | https://github.com/RikkaApps/Shizuku |
| libadb-android（源码引入，已去 BouncyCastle 依赖） | 3.1.1 | GPL-3.0-or-later 或 Apache-2.0 | App 内无线调试：adb 协议、认证与配对 | https://github.com/MuntashirAkon/libadb-android |
| spake2-java（源码引入） | 2.2.1 | LGPL-3.0 | 无线调试配对用的 SPAKE2（与 BoringSSL 兼容） | https://github.com/muntashirakon/spake2-java |
| AndroidX annotation | 编译期注解 | Apache-2.0 | 仅编译期使用，不随 APK 分发 | https://developer.android.com/jetpack |
| AndroidX / 系统组件 | 平台提供 | 各自许可证 | 系统 API 调用 | — |

App 自身的 Java 源码（`app/src/main/java/com/gui_ffmpeg/synchron/`）、布局与图标资源
同样按 GPL-3.0 授权，版权归项目作者所有。

## 关于无线调试实现（libadb-android / spake2-java）

「B站缓存」的 adb 方式在 App 内直接完成无线调试：配对、认证与执行 shell 命令。
实现基于以下两个 Apache-2.0 / LGPL-3.0 项目的源码，均为**源码引入并做了依赖精简**：

- **libadb-android**（`io.github.muntashirakon.adb.*`，双许可 GPL-3.0-or-later 或 Apache-2.0）
  项目地址 <https://github.com/MuntashirAkon/libadb-android>
  - 本项目改动：移除 BouncyCastle 依赖，Base64 改用 Android 平台 API，
    AES-GCM 改用 `javax.crypto.Cipher`，HKDF 改为本地实现；新增自签证书生成（`AdbCert.java`）。
- **spake2-java**（`io.github.muntashirakon.crypto.*`，LGPL-3.0，全文见 `crypto/LICENSE-spake2-java.txt`）
  项目地址 <https://github.com/muntashirakon/spake2-java>
  - 原样引入，未修改。
- 两者仅用于「用户主动开启无线调试并配对」的调试通道，不使用 root，不利用系统漏洞；
  未连接时不影响 App 其他功能。

## 关于 Shizuku（可选依赖）

「B站缓存」功能在无 root 设备上可以借 Shizuku 读取 `Android/data`。Shizuku 由 RikkaApps 开发，
以 **Apache-2.0** 许可发布，本项目仅将其官方 `api` 与 `provider` 两个构建产物作为依赖打包，
未修改其源码：

- 项目地址：<https://github.com/RikkaApps/Shizuku>
- 许可证全文：<https://www.apache.org/licenses/LICENSE-2.0>
- 版权声明：Copyright (C) RikkaApps 及 Shizuku 贡献者

Shizuku 的作用等价于「用户授权的 adb 调试通道」：用户手动开启无线调试并配对后，
Shizuku 在 shell uid 下常驻一个小服务，App 通过 binder 调用读取文件，
不使用 root、不利用系统漏洞。若设备未安装 Shizuku，App 自动回落到 root 或手动复制方式，功能不受影响。

## GPL 合规说明（FFmpeg 部分）

- **对应源码**：本项目源码见 <https://github.com/Synchron0115/ffmpeg-gui-Android>；
  FFmpeg 源码可从 <https://ffmpeg.org/download.html> 获取，建议使用与本项目构建一致的 9.1 版本。
- **构建配置**：随 App 分发的静态二进制的完整 `configure` 参数、工具链与校验值记录在
  [docs/ffmpeg-build.md](docs/ffmpeg-build.md)。
- **可复现**：`app/src/main/assets/ffmpeg` 不入库（约 12.7MB），按其构建说明即可得到同等二进制；
  也可在运行中的 App 内用「帮助与反馈 → 开源许可」查看本声明。
- **许可证全文**：GPL-3.0 全文见 [LICENSE](LICENSE)；其它组件许可证全文见 `licenses/` 目录。

## 修改与分发

- 你可以自由修改、再分发本项目，但需保留本声明与 GPL-3.0 许可，并以相同许可证公开修改后的源码。
- App 通过系统 `ContentProvider` 分享文件、不含任何统计/广告/遥测 SDK，不向第三方发送用户数据。
