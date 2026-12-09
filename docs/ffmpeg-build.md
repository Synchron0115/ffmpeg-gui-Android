# FFmpeg 静态单文件构建信息（Android aarch64 / musl）

构建日期：2026-12-06
产物用途：Android 手机（aarch64，已 root）在 root 终端（如 `/data/local/tmp`）直接执行

> 这份是**构建记录**（当初为什么这么配、每个值怎么来的）。
> 想动手重新编一个，看 [ffmpeg-build-guide.md](ffmpeg-build-guide.md) —— 那份是照着敲就能出产物的操作手册。

---

## 0. 从哪里拿到这个二进制（新贡献者先看这里）

`app/src/main/assets/ffmpeg` **不入库**（`.gitignore` 明确排除，13 MB 二进制不适合进 git 历史）。
所以 `git clone` 之后源码里没有它，直接构建会失败。按以下顺序取：

### 方式 A：直接下载 Release 里的独立资产（推荐，最省事）

二进制**不随 APK 版本变化**，所以作为独立资产挂在 Release 上，文件名带内容哈希前缀，
一眼能看出是不是同一个文件：

```bash
cd app/src/main/assets
BASE=https://github.com/Synchron0115/ffmpeg-gui-Android/releases/download/v3.9

# 方式一：拉压缩版（6,377,332 字节，下载快）
curl -LO $BASE/ffmpeg-9.1-aarch64-musl-05f6a6117c6a.gz
gunzip -c ffmpeg-9.1-aarch64-musl-05f6a6117c6a.gz > ffmpeg
rm ffmpeg-9.1-aarch64-musl-05f6a6117c6a.gz

# 方式二：拉未压缩版（13,309,280 字节，省一步）
# curl -LO $BASE/ffmpeg-9.1-aarch64-musl-05f6a6117c6a
# mv ffmpeg-9.1-aarch64-musl-05f6a6117c6a ffmpeg
# （文件名会变成 hash 名，要 git 忽略的是 app/src/main/assets/ffmpeg 这个名字，
#  所以必须改成 ffmpeg）

chmod +x ffmpeg
sha256sum ffmpeg
# 05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9
```

### 方式 A2：从任意 APK 里取

APK 内的 `assets/ffmpeg.gz` 就是它（gzip 压缩后嵌入）：

```bash
curl -LO https://github.com/Synchron0115/ffmpeg-gui-Android/releases/download/v3.9/ffmpeg-gui-v3.9.apk

python3 - <<'PY'
import zipfile
zipfile.ZipFile("ffmpeg-gui-v3.9.apk").extract("assets/ffmpeg.gz", ".")
PY
gunzip -c assets/ffmpeg.gz > app/src/main/assets/ffmpeg
chmod +x app/src/main/assets/ffmpeg
sha256sum app/src/main/assets/ffmpeg
```

A2 与 A 拿到的是**同一个字节流**（`ffmpeg.gz` 的 SHA256 为
`9766397f008d90c2532f67c4e93624f069ee651e44bfbc87b40acb8d53986e3f`，v3.6 起未变），
与 App 实际运行、实际校验的文件完全一致，都可以放心用于构建。

### 方式 B：自己交叉编译

按本文第 3~5 节的配置（Alpine 容器 + musl-cross 工具链 + FFmpeg 9.1）自行构建。
注意 `ffmpeg / ffprobe` 的配置项要与 §2 一致，否则输出能力可能与预期不符。
自编的二进制字节不同，需同步修改 `MainActivity.java` 里的 `FFMPEG_SHA256` / `FFMPEG_SIZE`，
否则 App 启动时会判定文件损坏并反复重新解压。

### 方式 C：向维护者索取

原作者在 `F:\DHS\Workspace\Expand\ffmpeg-build\` 下有私有构建产物（见 §1），
但那是本地路径，外部无法访问；如有需要请在 Issue 里说明用途索取。

> 构建脚本会检查 `assets/ffmpeg` 是否存在，并校验其 SHA256 与大小；缺文件或哈希不符会直接报错退出，
> 不会产出"看起来构建成功、实际没有内置 ffmpeg"的包。

### 资产维护约定

这个二进制**变一次就重新挂一次，不变就不重复挂**。判断依据是内容哈希，不是版本号：

- 重新构建了 ffmpeg（改了 `--enable-*` 配置、升级版本、换工具链）→ 哈希变 → 
  在**当次 Release** 上传新的 `ffmpeg-<ver>-<arch>-musl-<sha12>[.gz]`，并同步改
  `MainActivity.java` 的 `FFMPEG_SHA256` / `FFMPEG_SIZE` 与本文 §1。
- 只改了 Java/资源/文档 → 哈希不变 → **不需要**再传一份；新人按本文 §0 继续用旧地址即可。

实测 v3.6 / v3.7 / v3.8 / v3.9 四个版本的 `assets/ffmpeg.gz` 字节完全相同
（SHA256 `9766397f…`），说明二进制确实独立于 App 版本演进——
所以它不该跟着每个 APK 重复打包，也不该在每个 Release 重复上传。

---

## 1. 产物

| 项目 | 值 |
|---|---|
| 文件名 | `ffmpeg` |
| 仓库位置 | `app/src/main/assets/ffmpeg`（**不入库**，见 §0 获取方式） |
| 打包形式 | 构建时自动 gzip 为 `assets/ffmpeg.gz`（6,377,332 字节）嵌入 APK |
| 大小 | **13,309,280 字节**（约 12.7 MiB） |
| SHA256 | **`05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9`** |
| 格式 | ELF 64-bit LSB executable, AArch64, **静态链接**，已 strip |
| FFmpeg 版本 | **9.1** |
| 附带产物 | `ffprobe`（同一套配置，未随附但可从构建目录取得） |

> 早期版本（v3.6 之前）内置的是 11,154,832 字节、SHA256 `096a799c…` 的二进制，
> 后来为支持 AV1（libdav1d）等能力重新构建，体积增大到 13,309,280 字节。
> 现在 App 内 `FFMPEG_SHA256` / `FFMPEG_SIZE` 校验的是**新版**；若你手上的文件哈希是 `096a799c…`，
> 说明拿到的是旧版，构建出来的 App 会在启动时判定损坏并重新解压失败。

### 校验结果

```
$ file ffmpeg
ffmpeg: ELF 64-bit LSB executable, ARM aarch64, version 1 (SYSV), statically linked, stripped

ELF Header : Type = EXEC (Executable file)   Machine = AArch64
PT_INTERP  : ABSENT
DT_NEEDED  : NONE
```

无 `PT_INTERP`、无 `DT_NEEDED` ⇒ 不依赖任何动态库（含 `libc.so`），可在 Android root shell 直接运行，
无需 `termux`、`ld-musl-aarch64.so.1` 或任何 `/system/lib64` 依赖。

### 运行验证（QEMU 用户态模拟，在构建机内执行）

```
$ qemu-aarch64 ./ffmpeg -hide_banner -version
ffmpeg version 9.1 Copyright (c) 2000-2026 the FFmpeg developers
built with gcc 11.2.1 (GCC) 20211120
```

并用真实媒体文件做了端到端转码测试，全部通过：

| 测试 | 结果 |
|---|---|
| PNG → H.264 / MP4（libx264） | ✅ 2240 B |
| MP4 → MKV（解码 h264 + hflip + scale 重编码） | ✅ 1846 B |
| WAV → MP3（libmp3lame） | ✅ 16971 B |
| WAV → AAC / M4A（ipod muxer） | ✅ 17848 B |
| WAV → FLAC | ✅ 32646 B |
| WAV → OGG (libvorbis) | ✅ 7204 B |
| WAV → OGG (opus) | ✅ 12530 B |
| MP3 → WAV (pcm_s16le) | ✅ 176478 B |
| PNG → GIF | ✅ 33336 B |
| MP4 → MPEG-TS（h264_mp4toannexb BSF） | ✅ 2256 B |
| WAV → ADTS AAC | ✅ 17184 B |
| atrim + adelay + amix + aresample | ✅ 288078 B |
| overlay + pad + rotate | ✅ 62656 B |
| loudnorm | ✅ 768102 B |
| `ffprobe` 读取 MP4 | ✅ stream,h264,320,240 |

---

## 2. 组件版本与源码校验

| 组件 | 版本 | 源码文件 | SHA256 |
|---|---|---|---|
| FFmpeg | **9.1** | `ffmpeg-9.1.tar.xz`（ffmpeg.org/releases） | `1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433` |
| zlib | **1.3.1** | `zlib-1.3.1.tar.gz`（zlib.net/fossils） | `9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23` |
| x264 | **stable 分支 0.164.x**（commit `31e19f92f00c7003fa115047ce50978bc98c3a0d`，2023-10-01，X264_BUILD=164） | `x264-stable.tar.gz`（GitHub mirror/x264） | `89839fc39379998a17ebec0b3f01635f6a94bf492d1078b1c75372d16c89c572` |
| lame | **3.100** | `lame-3.100.tar.gz`（Debian pool: lame_3.100.orig.tar.gz） | `ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e` |
| mbedtls | **3.6.2** | `mbedtls-3.6.2.tar.bz2`（GitHub Mbed-TLS releases） | `8b54fb9bcf4d5a7078028e0520acddefb7900b3e66fec7f7175bb5b7d85ccdca` |
| libogg | **1.3.5** | `libogg-1.3.5.tar.xz`（Debian pool） | `c4d91be36fc8e54deae7575241e03f4211eb102afb3fc0775fbbc1b740016705` |
| libvorbis | **1.3.7** | `libvorbis-1.3.7.tar.gz`（Debian pool） | `0e982409a9c3fc82ee06e08205b1355e5c6aa4c36bca58146ef399621b0ce5ab` |

> 说明：libogg/libvorbis 是为了让「vorbis 编码」真正可用而额外加入的（FFmpeg 本身没有原生 vorbis 编码器）。
> mbedtls 3.x 为 Apache-2.0，FFmpeg 要求 `--enable-version3`，因此本产物许可证为 **GPL v3**。

---

## 3. 交叉工具链

| 项目 | 值 |
|---|---|
| 工具链包 | `aarch64-linux-musl-cross.tgz`（<https://musl.cc/aarch64-linux-musl-cross.tgz>，2021-11-23 构建） |
| 工具链 SHA256 | `c909817856d6ceda86aa510894fa3527eac7989f0ef6e87b5721c58737a06c38` |
| GCC | `aarch64-linux-musl-gcc (GCC) 11.2.1 20211120`，目标 `aarch64-linux-musl` |
| binutils | GNU ld / as **2.37** |
| libc | musl（工具链自带静态 libc.a） |
| 安装位置（构建机内） | `~/musl-cross/`，前缀 `~/musl-cross/aarch64-linux-musl` |

工具链为 statically-linked 的 **ELF 32-bit i686** Linux 可执行文件（实测 `file` 输出
`ELF 32-bit LSB executable, Intel 80386, statically linked`），
可在任意 x86 平台 Linux（含 musl 发行版）上运行 —— x86_64 内核会通过 binfmt 兼容执行 32 位程序。

> 注意：它是 **i686 而不是 x86_64**。在 x86_64 桌面/服务器上无需关心，
> 但在 arm64 设备（如 Android 手机）上必须用 `qemu-i386` 转发，且要包装 cc1/collect2/ld 等
> 所有子程序，只用 `qemu-x86_64` 会报 `Invalid ELF image for this architecture`。
> 具体做法见 [ffmpeg-build-guide.md §6](ffmpeg-build-guide.md)。

---

## 4. 最终生效的 configure 命令行

```bash
export HOME=/root
PREFIX=$HOME/musl-cross/aarch64-linux-musl
export PATH=$HOME/musl-cross/bin:$PATH
export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig
export PKG_CONFIG_PATH=$PREFIX/lib/pkgconfig

cd $HOME/src/ffmpeg-9.1
./configure \
  --cc=aarch64-linux-musl-gcc \
  --enable-static --disable-shared \
  --enable-gpl --enable-version3 \
  --enable-cross-compile --arch=aarch64 --target-os=linux \
  --enable-ffmpeg --enable-ffprobe --disable-ffplay \
  --disable-doc --disable-debug \
  --disable-everything \
  --enable-swscale --enable-swresample \
  --enable-protocol=file,pipe,http,https,crypto,data \
  --enable-libx264 --enable-libmp3lame --enable-zlib --enable-mbedtls --enable-libvorbis \
  --enable-demuxer=mov,matroska,avi,flv,mpegts,mp3,aac,flac,ogg,wav,image2,image2pipe,concat,gif,h264,hevc,pcm_s16le,pcm_s24le,srt \
  --enable-decoder=h264,hevc,vp8,vp9,mpeg4,mpeg2video,mjpeg,png,gif,aac,mp3,flac,opus,vorbis,pcm_s16le,pcm_s24le,subrip,movtext \
  --enable-encoder=libx264,aac,libmp3lame,libvorbis,flac,opus,pcm_s16le,png,mjpeg,gif \
  --enable-muxer=mp4,ipod,matroska,webm,mov,mpegts,adts,mp3,flac,ogg,wav,gif,image2,null,h264,hevc \
  --enable-parser=h264,hevc,aac,mpegaudio,vp8,vp9,mpeg4video,mjpeg,flac,opus,vorbis,png \
  --enable-filter=scale,crop,trim,atrim,concat,fps,format,aformat,volume,loudnorm,pad,rotate,hflip,vflip,transpose,setpts,asetpts,atempo,amix,adelay,apad,overlay,aresample,anull,null,split \
  --enable-bsf=h264_mp4toannexb,hevc_mp4toannexb,aac_adtstoasc,vp9_superframe,extract_extradata,null \
  --extra-cflags="-I$PREFIX/include" \
  --extra-ldflags="-L$PREFIX/lib -static -no-pie" \
  --pkg-config-flags="--static" \
  --logfile=$HOME/logs/ff-conf.log

make -j8          # 产物 ./ffmpeg ./ffprobe
```

### 相比你给的骨架做的调整（均为必需或增强，未削减功能）

| 调整 | 原因 |
|---|---|
| `+ --enable-version3` | mbedtls 3.x 是 Apache-2.0，configure 强制要求 |
| `+ --enable-cross-compile --arch=aarch64 --target-os=linux` | 交叉编译显式声明 |
| `+ --enable-swscale --enable-swresample` | scale / aresample 所需库 |
| `- --pkg-config=false` → `+ --pkg-config-flags="--static"` | x264/vorbis 用 pkg-config 探测，且静态链接必须带 `--static` |
| demuxer 去掉 `mp4,m4a,webm` | FFmpeg 无这些独立 demuxer（由 `mov,mp4,m4a` 与 `matroska,webm` 承担） |
| `+ avi,flv` demuxer | 骨架里有但原列表遗漏；补入以匹配「常见格式转码」 |
| `+ ipod` muxer | 让 `.m4a` 直接可用（否则需 `-f mp4`） |
| `+ libvorbis`（编码器/库） | 让 vorbis 编码可用（FFmpeg 无原生 vorbis 编码器） |
| `+ -no-pie` 与 `-static` | 产出 `ET_EXEC` 静态可执行文件（而非 static-PIE），兼容性最好、`file` 输出为 statically linked |

---

## 5. 构建环境说明（重要）

本机为 **Windows 10 19045**，但：

- 未安装任何 WSL 发行版，且当前会话无管理员权限 ⇒ **无法按原计划在 WSL2 中构建**；
- MSYS2/MinGW 无法运行 Linux 版 musl.cc 工具链（其为 Linux ELF，i686）。

因此改用 **VMware Workstation（免管理员，VT-x 原生加速）** 运行真实 Linux：

| 项目 | 值 |
|---|---|
| 虚拟机 | `F:\DHS\Workspace\Expand\ffbuild\vm\alpine.vmx` |
| 系统 | Alpine Linux **3.20.3** x86_64（live 模式，内核 6.6.49-0-virt） |
| 资源 | 8 vCPU / 8 GB RAM / 30 GB 数据盘（`work.vmdk`） |
| 网络 | VMware NAT，IP `192.168.111.129`，root SSH（密钥 `ffbuild\ssh\dsh_key`） |
| 持久化目录 | 30 GB 磁盘已格式化为 ext4，挂载点 `/mnt/disk`，内含 `env/`（源码、工具链、构建树、日志） |

> 构建机与宿主机之间通过 SSH + 反向 netcat 传输文件（Windows 防火墙默认拦截宿主机入站，故不使用宿主机 HTTP 推送）。

### 重启构建环境（日后补编译时）

```powershell
# 1. 启动虚拟机（Windows 侧，无需管理员）
& 'C:\Program Files (x86)\VMware\VMware Workstation\vmrun.exe' start F:\DHS\Workspace\Expand\ffbuild\vm\alpine.vmx nogui

# 2. 等 20 秒后登录（root 无密码，密钥已授权）
ssh -i F:\DHS\Workspace\Expand\ffbuild\ssh\dsh_key root@<虚拟机IP>

# 3. 挂载持久化磁盘并恢复环境（首次需先加载 ext4 模块）
mkdir -p /mnt/disk
modprobe ext4
mount -t ext4 /dev/sda /mnt/disk
mkdir -p /root/src /root/musl-cross
cp -a /mnt/disk/env/src/. /root/src/
cp -a /mnt/disk/env/musl-cross/. /root/musl-cross/
```

> 虚拟机 IP 可用 `ip -4 a` 查看；若 DHCP 变化，用画面/VNC 或 `vmrun` 确认。

---

## 6. 已验证启用的功能清单

- **协议**：`file` `pipe` `http` `https` `crypto` `data`（https 依赖 mbedtls；tcp/tls 为 https 的内部依赖）
- **解封装**：`aac avi concat flac flv gif h264 hevc image2 image2pipe matroska,webm mov,mp4,m4a,3gp,3g2,mj2 mp3 mpegts ogg s16le s24le srt wav`
- **封装**：`adts flac gif h264 hevc image2 ipod latm matroska mov mp3 mp4 mpegts null ogg wav webm`
- **解码**：`h264 hevc vp8 vp9 mpeg4 mpeg2video mjpeg png gif aac mp3 flac opus vorbis pcm_s16le pcm_s24le subrip mov_text`（+ h263）
- **编码**：`libx264 aac libmp3lame libvorbis flac opus pcm_s16le png mjpeg gif`
- **滤镜**：`scale crop trim atrim concat fps format aformat volume loudnorm pad rotate hflip vflip transpose setpts asetpts atempo amix adelay apad overlay aresample anull null split`（+ alphamerge）
- **比特流滤镜**：`h264_mp4toannexb hevc_mp4toannexb aac_adtstoasc vp9_superframe extract_extradata null`
- **输入/输出设备**：全部禁用（`Enabled indevs:` 与 `Enabled outdevs:` 均为空），符合「不需要任何设备」的要求
- **ffplay**：未构建

---

## 7. 使用注意

1. **AAC / 原生 opus 编码器在 FFmpeg 中标记为 experimental**，因此必须加 `-strict -2`（或 `-strict experimental`）：
   ```sh
   ffmpeg -i in.wav -c:a aac -strict -2 out.m4a
   ffmpeg -i in.wav -c:a opus -strict -2 out.opus.ogg
   ```
   想要「不带 -strict」的 AAC/Opus，需要改用 `libfdk_aac` / `libopus`（需要额外源码，见第 8 节）。
2. 由于 `--disable-everything`，**未列出的封装/编码器不可用**；遇到 `Unknown input/output format` 时，按第 8 节把对应组件加回列表重编。
3. 输出 `.m4a` 已支持（`ipod` muxer）；`.mp4`/`.mov`/`.mkv`/`.webm` 均可用。
4. 二进制为 `ET_EXEC`（非 PIE），无动态加载器，Android 5.0–15 的 root shell 均可直接 `chmod +x` 后运行。
5. 建议部署：
   ```sh
   adb push ffmpeg /data/local/tmp/ && adb shell "chmod 755 /data/local/tmp/ffmpeg && /data/local/tmp/ffmpeg -version"
   ```

---

## 8. 日后补编解码器 / 滤镜的方法

1. 按第 5 节启动虚拟机、挂载 `/mnt/disk` 并恢复 `/root/src`、`/root/musl-cross`。
2. 修改 `/root/src/ffmpeg-9.1/ffbuild/config.mak` 对应项更快的方式是：直接编辑 `/root/stage2c.sh` 中的 `--enable-xxx` 列表。
3. 若需要新的外部库（例如 `libopus`、`libfdk_aac`、`libass`、`libwebp`）：
   ```sh
   export PREFIX=$HOME/musl-cross/aarch64-linux-musl
   export PATH=$HOME/musl-cross/bin:$PATH
   cd $HOME/src && tar xf <lib>.tar.gz && cd <lib>
   ./configure --host=aarch64-linux-musl --prefix=$PREFIX --enable-static --disable-shared
   make -j8 && make install
   ```
   然后在 FFmpeg 的 configure 中加 `--enable-<lib>` 与相应 `--enable-encoder/decoder`。
4. 重跑 `sh /root/stage2c.sh`（其中已含完整 configure + make），产物在 `$HOME/src/ffmpeg-9.1/ffmpeg`。
5. 校验：`file ffmpeg`、`readelf -l ffmpeg | grep -i interp`（应为空）、`sha256sum ffmpeg`。

### 构建脚本位置

| 脚本 | 作用 |
|---|---|
| `/root/stage1.sh` | 解压工具链 + 编译 zlib / x264 / lame / mbedtls |
| `/root/stage4.sh` | 编译 libogg / libvorbis |
| `/root/stage2c.sh` | **最终版** configure + make（含 libvorbis、ipod、no-pie、pkg-config --static） |
| `/root/stage2.sh`, `/root/stage2b.sh` | 历史中间版本（保留备查） |
| `/root/finaltest.sh` | 端到端功能测试脚本 |
| `/root/verify.sh`, `/root/verify2.sh` | ELF / 静态链接校验 |
| `/root/logs/` | 各步骤完整日志（configure、make、每个库） |

---

## 9. 归档文件清单

| 位置 | 内容 |
|---|---|
| `F:\DHS\Workspace\Expand\ffmpeg-build\ffmpeg` | 最终二进制（交付物） |
| `F:\DHS\Workspace\Expand\ffmpeg-build\BUILD_INFO.md` | 本文件 |
| `F:\DHS\Workspace\Expand\ffbuild\dl\` | 全部源码 tarball + musl 工具链 + Alpine ISO |
| `F:\DHS\Workspace\Expand\ffbuild\vm\` | 虚拟机配置（`alpine.vmx`）与 30 GB 数据盘（`work.vmdk`，含持久化的源码/工具链/构建树/日志） |
| `F:\DHS\Workspace\Expand\ffbuild\ssh\dsh_key` | 登录构建虚拟机的私钥 |
| 构建机 `/root/ffmpeg-build/` | 二进制副本 + 本文件副本 |
| 构建机 `/mnt/disk/env/` | 持久化的 `src/`（含 ffmpeg-9.1 构建树）、`musl-cross/`、`logs/` |

---

## 10. v3.3 重新构建：加入 AV1 解码（libdav1d）

B站 缓存里大量是 AV1 编码（实测 21 条里 7 条），旧二进制没编 AV1 解码器，无法「转 H.264」。
v3.3 用同一套 configure 能力重编了一版，**只新增 AV1 解码能力**：

| 项目 | 值 |
|---|---|
| 大小 | 13,309,280 字节（约 12.7 MiB） |
| SHA256 | `05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9` |
| 格式 | ELF 64-bit AArch64，`ET_EXEC`，静态链接、已 strip，无 PT_INTERP / DT_NEEDED |
| 工具链 | 本机原生 `musl-gcc 13.3`（aarch64-linux-musl，静态 ABI 与旧版一致） |
| FFmpeg | 9.1 |
| 新增依赖 | libdav1d 1.5.0（BSD-2-Clause） |

### 相对旧配置的增量

```
--enable-libdav1d --enable-decoder=libdav1d --enable-parser=av1
```

其余 `--enable-*` 能力清单（协议/解封装/解码/编码/滤镜/BSF 七组）与 v3.1/v3.2 的
11,154,832 字节版本逐项对齐，无删减。

### 验证

- `ffmpeg -decoders` 出现 `V..... libdav1d  dav1d AV1 decoder by VideoLAN (codec av1)`
- AV1/MP4、AV1/WebM → H.264 实测转码成功；10 秒全片 1.4 s 出片
- 真机（Redmi K70 / Android 16）实测：B站 AV1 缓存 10 秒片段转 H.264 用时 6.3 s，产物 3.49 MB
- 静态依赖检查：`PT_INTERP` / `DT_NEEDED` 均不存在，可直接在 Android shell 执行

## 11. v3.6：内置二进制改为 gzip 存放（仅打包方式变化，二进制未变）

v3.6 起 `assets/ffmpeg` 不再直接放原始 ELF，而是放 `assets/ffmpeg.gz`（APK 从 13.0MB 降到 6.4MB）。
**二进制本身与第 8 节完全相同**，SHA256 仍是
`05f6a6117c6a21d82a7cecc967b2756b73bc8121d7cf47540960bf040e116ac9`。

| 项目 | 值 |
|---|---|
| 原始二进制 | 13,309,280 字节 |
| gzip -9 -n 后 | 6,377,332 字节（约 −52%） |
| 解压时机 | 首次启动，解压到 `files/ffmpeg`（长度/哈希不符时自动重解压） |
| 校验基准 | `MainActivity.FFMPEG_SHA256` / `FFMPEG_SIZE` 两个常量（构建脚本会校验它们与真实二进制一致） |

构建脚本 `build_apk.sh` 第 5 步会自动 `gzip -9 -n` 并删除原始二进制；若你手工打包，
务必保持 `-n`（去掉文件名与时间戳），否则每次构建的 `ffmpeg.gz` 哈希都会变。
