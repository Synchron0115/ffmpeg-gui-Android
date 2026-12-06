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
| zlib | 与 FFmpeg 9.1 配套 | Zlib | 压缩支持 | https://zlib.net/ |
| Mbed TLS | 与 FFmpeg 9.1 配套 | Apache-2.0 | TLS（https 协议支持） | https://www.trustedfirmware.org/projects/mbed-tls/ |
| musl libc | 与 FFmpeg 9.1 配套 | MIT | 静态 C 运行库 | https://musl.libc.org/ |
| AndroidX / 系统组件 | 平台提供 | 各自许可证 | 系统 API 调用 | — |

App 自身的 Java 源码（`app/src/main/java/com/gui_ffmpeg/synchron/`）、布局与图标资源
同样按 GPL-3.0 授权，版权归项目作者所有。

## GPL 合规说明（FFmpeg 部分）

- **对应源码**：本项目源码见 <https://github.com/Synchron0115/ffmpeg-gui-Android>；
  FFmpeg 源码可从 <https://ffmpeg.org/download.html> 获取，建议使用与本项目构建一致的 9.1 版本。
- **构建配置**：随 App 分发的静态二进制的完整 `configure` 参数、工具链与校验值记录在
  [docs/ffmpeg-build.md](docs/ffmpeg-build.md)。
- **可复现**：`app/src/main/assets/ffmpeg` 不入库（11MB），按其构建说明即可得到同等二进制；
  也可在运行中的 App 内用「帮助与反馈 → 开源许可」查看本声明。
- **许可证全文**：GPL-3.0 全文见 [LICENSE](LICENSE)；其它组件许可证全文见 `licenses/` 目录。

## 修改与分发

- 你可以自由修改、再分发本项目，但需保留本声明与 GPL-3.0 许可，并以相同许可证公开修改后的源码。
- App 通过系统 `ContentProvider` 分享文件、不含任何统计/广告/遥测 SDK，不向第三方发送用户数据。
