# 手把手：从零构建内置 FFmpeg（aarch64 静态）

> 这份是**操作手册**，照着命令敲就能出二进制。
> 想要「当初为什么这么配」的记录，看 [ffmpeg-build.md](ffmpeg-build.md)。

适用场景：想改 `--enable-*` 能力、升级 FFmpeg 版本、换编译器优化。
只想让项目跑起来，**不需要自己编译** —— 直接按 [ffmpeg-build.md §0](ffmpeg-build.md) 下载现成的。

---

## 0. 准备

### 需要什么

| 项目 | 说明 |
|---|---|
| 机器 | 任意 Linux（x86_64 或 aarch64 都行）；Windows 用 WSL2 |
| 磁盘 | ≥ 4 GB 空闲 |
| 网络 | 能访问 ffmpeg.org、musl.cc、github.com |
| 时间 | 首次全量约 20~60 分钟（看机器） |

> **在 Android 手机上构建也可以**（本项目的作者就这么干过），
> 但工具链是 i686 的，需要 qemu 透明转发，见本文 §6。

### 第一步：装基础工具

```bash
# Debian / Ubuntu
sudo apt-get update
sudo apt-get install -y build-essential pkg-config nasm yasm \
                        curl xz-utils bzip2 meson ninja-build python3
```

> `nasm`/`yasm` 是 x264 和 FFmpeg 的汇编优化用的。**没有也能编**，
> 但要加 `--disable-asm` / `--disable-x86asm`，产物会慢 20~40%。建议装上。

### 第二步：定一个工作目录

```bash
export BUILD=$HOME/ffbuild
mkdir -p $BUILD/{dl,src,logs}
cd $BUILD
```

下面所有命令都假设在 `$BUILD` 下执行。

---

## 1. 下载交叉工具链

用 musl.cc 预编译的 aarch64-linux-musl 工具链（tar 包自带静态 libc，解压即用）：

```bash
cd $BUILD
curl -LO https://musl.cc/aarch64-linux-musl-cross.tgz

# 校验（与 ffmpeg-build.md §3 记录的值一致）
sha256sum aarch64-linux-musl-cross.tgz
# 期望：c909817856d6ceda86aa510894fa3527eac7989f0ef6e87b5721c58737a06c38

tar xzf aarch64-linux-musl-cross.tgz
export TC=$BUILD/aarch64-linux-musl-cross
export PATH=$TC/bin:$PATH
export PREFIX=$TC/aarch64-linux-musl
export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig
export PKG_CONFIG_PATH=$PREFIX/lib/pkgconfig
```

验证：

```bash
aarch64-linux-musl-gcc --version
# aarch64-linux-musl-gcc (GCC) 11.2.1 20211120
```

> ⚠️ 这个工具链里的可执行文件是 **ELF 32-bit i686**，不是 x86_64。
> 普通 x86_64 Linux 靠内核 binfmt 自动跑起来，不用管；
> 在 arm64 手机上跑会失败，见 §6。

**把上面那段 `export` 存成文件**，后面每一步都要 sourcing：

```bash
cat > $BUILD/env.sh <<'EOF'
export TC=$HOME/ffbuild/aarch64-linux-musl-cross
export PATH=$TC/bin:$PATH
export PREFIX=$TC/aarch64-linux-musl
export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig
export PKG_CONFIG_PATH=$PREFIX/lib/pkgconfig
export LD_LIBRARY_PATH=$PREFIX/lib
EOF
echo 'source $HOME/ffbuild/env.sh' >> ~/.bashrc
```

---

## 2. 下载源码

```bash
cd $BUILD/dl

# FFmpeg 9.1
curl -LO https://ffmpeg.org/releases/ffmpeg-9.1.tar.xz
# 1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433

# zlib 1.3.1
curl -LO https://zlib.net/fossils/zlib-1.3.1.tar.gz
# 9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23

# x264 stable（H.264 编码）
curl -LO https://code.videolan.org/videolan/x264/-/archive/stable/x264-stable.tar.gz

# lame 3.100（MP3 编码）
curl -LO https://deb.debian.org/debian/pool/main/l/lame/lame_3.100.orig.tar.gz
# ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e

# mbedtls 3.6.2（https / TLS）
curl -LO https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-3.6.2/mbedtls-3.6.2.tar.bz2
# 8b54fb9bcf4d5a7078028e0520acddefb7900b3e66fec7f7175bb5b7d85ccdca

# libogg 1.3.5 + libvorbis 1.3.7（vorbis 编码）
curl -LO https://deb.debian.org/debian/pool/main/libo/libogg/libogg_1.3.5.orig.tar.xz
curl -LO https://deb.debian.org/debian/pool/main/libv/libvorbis/libvorbis_1.3.7.orig.tar.gz

# dav1d 1.5.0（AV1 解码，B站大量用 AV1）
curl -L -o dav1d-1.5.0.tar.gz \
  "https://code.videolan.org/videolan/dav1d/-/archive/1.5.0/dav1d-1.5.0.tar.gz"

# 逐个核对
sha256sum -c <<'SUMS'
1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433  ffmpeg-9.1.tar.xz
9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23  zlib-1.3.1.tar.gz
ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e  lame_3.100.tar.gz
8b54fb9bcf4d5a7078028e0520acddefb7900b3e66fec7f7175bb5b7d85ccdca  mbedtls-3.6.2.tar.bz2
c4d91be36fc8e54deae7575241e03f4211eb102afb3fc0775fbbc1b740016705  libogg-1.3.5.tar.xz
0e982409a9c3fc82ee06e08205b1355e5c6aa4c36bca58146ef399621b0ce5ab  libvorbis-1.3.7.tar.gz
SUMS
```

> `x264-stable.tar.gz` 和 `dav1d-1.5.0.tar.gz` 是滚动 tag，字节可能随上游更新而变化，
> 因此不列入校验。要可复现就把 `stable` 换成 commit
> `31e19f92f00c7003fa115047ce50978bc98c3a0d`（见 ffmpeg-build.md §2）。

---

## 3. 编译依赖库

顺序有讲究：`libvorbis` 依赖 `libogg`，必须先编 ogg。

```bash
source $BUILD/env.sh
cd $BUILD/src
```

### 3.1 zlib

```bash
tar xzf ../dl/zlib-1.3.1.tar.gz
cd zlib-1.3.1
CC=aarch64-linux-musl-gcc ./configure --prefix=$PREFIX --static
make -j$(nproc) && make install
cd ..
```

### 3.2 x264

```bash
tar xzf ../dl/x264-stable.tar.gz
cd x264-stable
./configure --host=aarch64-linux-musl \
            --cross-prefix=aarch64-linux-musl- \
            --prefix=$PREFIX \
            --enable-static --disable-cli --disable-opencl
make -j$(nproc) && make install
cd ..
```

> **编不过怎么办**：x264 的 ARM 汇编在部分工具链下会报错。
> 加 `--disable-asm` 跳过汇编（纯 C，慢一点但稳）。
> 本文档的产物就是 `--disable-asm` 编的。

### 3.3 lame（MP3）

```bash
tar xzf ../dl/lame_3.100.tar.gz
cd lame-3.100
./configure --host=aarch64-linux-musl --prefix=$PREFIX \
            --enable-static --disable-shared \
            --disable-frontend --disable-decoder
make -j$(nproc) && make install
cd ..
```

### 3.4 libogg → libvorbis

```bash
tar xf ../dl/libogg-1.3.5.tar.xz
cd libogg-1.3.5
./configure --host=aarch64-linux-musl --prefix=$PREFIX \
            --enable-static --disable-shared
make -j$(nproc) && make install
cd ..

tar xzf ../dl/libvorbis-1.3.7.tar.gz
cd libvorbis-1.3.7
./configure --host=aarch64-linux-musl --prefix=$PREFIX \
            --enable-static --disable-shared
make -j$(nproc) && make install
cd ..
```

### 3.5 mbedtls（TLS）

mbedtls 用自己的 Makefile，不走 autotools：

```bash
tar xjf ../dl/mbedtls-3.6.2.tar.bz2
cd mbedtls-3.6.2
make -j$(nproc) lib \
  CC=aarch64-linux-musl-gcc \
  AR=aarch64-linux-musl-ar \
  CFLAGS="-O2 -fPIC -DMBEDTLS_FS_IO"

# 手动安装（它默认装到 /usr/local，会污染宿主机）
mkdir -p $PREFIX/lib $PREFIX/include/mbedtls $PREFIX/include/psa
cp library/*.a $PREFIX/lib/
cp -r include/mbedtls/* $PREFIX/include/mbedtls/
cp -r include/psa/* $PREFIX/include/psa/
cd ..
```

### 3.6 dav1d（AV1 解码）

dav1d 用 meson，需要交叉描述文件：

```bash
tar xzf ../dl/dav1d-1.5.0.tar.gz
cd dav1d-1.5.0

cat > cross.txt <<EOF
[binaries]
c = 'aarch64-linux-musl-gcc'
ar = 'aarch64-linux-musl-ar'
strip = 'aarch64-linux-musl-strip'
pkgconfig = 'pkg-config'

[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
EOF

meson setup build --cross-file cross.txt \
  --prefix=$PREFIX --default-library=static \
  -Denable_tools=false -Denable_tests=false
ninja -C build && ninja -C build install
cd ..
```

### 检查依赖是否齐全

```bash
ls $PREFIX/lib/*.a
```

应该至少有这些：

```
libz.a  libx264.a  libmp3lame.a  libogg.a
libvorbis.a  libvorbisenc.a  libvorbisfile.a
libmbedtls.a  libmbedcrypto.a  libmbedx509.a
libdav1d.a
```

少哪个就回头重编哪个。**FFmpeg configure 会检查，缺了直接报错**，不会静默降级。

---

## 4. 编译 FFmpeg

```bash
source $BUILD/env.sh
cd $BUILD/src
tar xf ../dl/ffmpeg-9.1.tar.xz
cd ffmpeg-9.1
```

### 4.1 configure

这条命令很长，但每一项都有理由（见 ffmpeg-build.md §4 的调整说明表）：

```bash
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
  --enable-libx264 --enable-libmp3lame --enable-zlib \
  --enable-mbedtls --enable-libvorbis \
  --enable-libdav1d --enable-decoder=libdav1d --enable-parser=av1 \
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
  --logfile=$BUILD/logs/ff-conf.log
```

`configure=0` 后**一定要往上翻，确认这几行**：

```
Enabled protocols:  crypto http tcp data https tls file pipe
License: GPL version 3 or later
```

如果 `https` 或 `tls` 不在列表里 → mbedtls 没找到，回 §3.5。
如果 `libdav1d` 相关编解码不在 `Enabled decoders` 里 → dav1d 没找到，回 §3.6。

### 4.2 make

```bash
make -j$(nproc)
```

在普通 x86_64 机器上 8 核约 **5~8 分钟**。
在 arm64 手机上用 qemu 模拟实测 **约 50 分钟**（8 核，见 §6）。

产出 `./ffmpeg` 和 `./ffprobe`。

---

## 5. 验证产物

这一步别跳过 —— 编出「能生成但跑不起来」的二进制是常见坑。

```bash
cd $BUILD/src/ffmpeg-9.1

# 1) 文件格式：必须是 ELF64 / AArch64 / 静态链接
file ffmpeg
# ffmpeg: ELF 64-bit LSB executable, ARM aarch64, ... statically linked, stripped

# 2) 不能有动态依赖
readelf -l ffmpeg | grep -i interp        # 应该没有任何输出
readelf -d ffmpeg | grep NEEDED           # 应该没有任何输出

# 3) 版本与许可
readelf -h ffmpeg | grep -E "Type|Machine"
# Type: EXEC（不是 DYN，说明 -no-pie 生效）
# Machine: AArch64

# 4) 真能跑（有 qemu-aarch64 的话）
qemu-aarch64-static ./ffmpeg -hide_banner -version
qemu-aarch64-static ./ffmpeg -hide_banner -decoders | grep dav1d
qemu-aarch64-static ./ffmpeg -hide_banner -encoders | grep -E "libx264|mp3lame|vorbis"

# 5) 哈希
sha256sum ffmpeg
```

> 第 4 步在 x86 机器上需要 `sudo apt install qemu-user-static`。
> 跑不起来也没关系，只要 1~3、5 都对，拿到手机上一定能用。

---

## 6. 在 Android 手机上构建（可选，作者用的方式）

手机是 arm64，而 musl.cc 工具链里的编译器是 **i686**，CPU 不认识，直接执行会报
`cannot execute: required file not found`。两种解法：

### 解法一：binfmt_misc（有真 root 时最省事）

```bash
# 需要内核支持 binfmt_misc
sudo apt-get install -y qemu-user-static binfmt-support
sudo update-binfmts --enable qemu-i386
```

配好后工具链就能直接跑，后续步骤与 §3、§4 完全相同。

### 解法二：wrapper 脚本（proot 环境，没有真 root）

`binfmt_misc` 在 proot 里挂不上，得手动把每个 i686 可执行文件换成调 qemu 的脚本：

```bash
export QEMU_LD_PREFIX=/usr/x86_64-linux-gnu
TC=$HOME/ffbuild/aarch64-linux-musl-cross

while IFS= read -r f; do
  hdr=$(head -c 20 "$f" 2>/dev/null | od -An -tx1 | tr -d ' \n')
  case "$hdr" in
    7f454c460101*)   # ELF32 LSB
      mv "$f" "$f.real"
      printf '#!/bin/bash\nexec /usr/bin/qemu-i386-static "%s.real" "$@"\n' "$f" > "$f"
      chmod +x "$f"
      ;;
  esac
done < <(find "$TC" -type f -perm -u+x)
```

之后 `aarch64-linux-musl-gcc` 就能正常调用 `cc1`、`collect2`、`ld` 等子程序。
本文档这套产物就是这么编出来的。

> **性能**：全是 qemu 软件模拟，x264 和 FFmpeg 本体都极慢。
> 8 核手机实测：x264 约 15 分钟，FFmpeg 约 50 分钟。
> 并发太高反而更容易触发 qemu 的 fork 问题（偶发 `compilation terminated`），
> 遇到就重跑那一条 make，不是配置错。

---

## 7. 接进项目

编好后把二进制放到仓库：

```bash
cp $BUILD/src/ffmpeg-9.1/ffmpeg  <repo>/app/src/main/assets/ffmpeg

# 必须可执行，构建脚本会检查
chmod +x <repo>/app/src/main/assets/ffmpeg

# 算新哈希
sha256sum <repo>/app/src/main/assets/ffmpeg
stat -c%s <repo>/app/src/main/assets/ffmpeg
```

**然后必须改代码里的校验常量**，否则 App 启动时会判定文件损坏并不停重新解压：

```java
// app/src/main/java/com/gui_ffmpeg/synchron/MainActivity.java
private static final String FFMPEG_SHA256 =
        "把上面 sha256sum 的结果填进来";
private static final long FFMPEG_SIZE = 13309280L;   // 换成新的字节数
```

最后同步文档：`docs/ffmpeg-build.md` §1 的大小与 SHA256、以及 Readme 的「内置二进制说明」。

构建脚本会自检这两个常量与真实文件是否一致，不一致会直接失败：

```bash
cd <repo> && ./build_apk.sh .
```

### 发布新的二进制资产

二进制变了就要在当次 Release 挂一份新的独立资产（命名带哈希前缀，见 ffmpeg-build.md §0「资产维护约定」）：

```bash
gzip -9 -n -c app/src/main/assets/ffmpeg > /tmp/ffmpeg.gz
H=$(sha256sum app/src/main/assets/ffmpeg | cut -c1-12)
cp /tmp/ffmpeg.gz  ffmpeg-9.1-aarch64-musl-$H.gz
cp app/src/main/assets/ffmpeg  ffmpeg-9.1-aarch64-musl-$H
# 然后在 GitHub Release 页面上传这两个文件
```

---

## 7.5 验证清单（编完照着跑一遍）

下面这些在本文档的产物上都实测通过，可以当回归基准：

```bash
FF="qemu-aarch64-static ./ffmpeg"    # 手机/arm 上跑用 qemu；x86 用 qemu-aarch64
```

| 检查 | 命令 | 期望 |
|---|---|---|
| 版本 | `$FF -version` | `ffmpeg version 9.1`，`License: GPL version 3` |
| AV1 解码 | `$FF -decoders \| grep dav1d` | `V..... libdav1d  dav1d AV1 decoder by VideoLAN` |
| x264 | `$FF -encoders \| grep libx264` | 存在 |
| MP3 | `$FF -encoders \| grep libmp3lame` | 存在 |
| https | `$FF -protocols \| grep https` | 存在（mbedtls 生效） |
| 视频转码 | `$FF -i in.mp4 -c:v libx264 -c:a aac out.mp4` | 成功出片 |
| 抽关键帧 | `$FF -skip_frame nokey -i in.mp4 -fps_mode vfr -vf scale=480:-2 out.gif` | 成功（App 预览用这条） |
| 音频编码 | `$FF -i in.wav -c:a libmp3lame out.mp3` | 成功 |

本仓库实测（Redmi K70，qemu-aarch64 模拟）：

- `-version` / `-decoders` / `-protocols` 全部正确
- HEVC 540x960 → H.264+AAC，5 秒片段正常出片
- PNG 序列 → libx264 MP4，再 `-fps_mode vfr` 转 GIF，GIF 再转回 H.264，链路通畅
- WAV → MP3（libmp3lame）、WAV → AAC、音视频混流均正常

> 注意：`--disable-everything` 下没有 `lavfi` 输入设备，
> 用 `-f lavfi -i testsrc` 会报 `Unknown input format: 'lavfi'`，这是**预期行为**。
> 要测编码用真实文件或 PNG 序列，别用 lavfi。
> 另：`-f null -` 是输出 muxer（`--enable-muxer=null`），可用来做纯解码校验，
> 但它**不是**输入设备，不能当作输入源。

---

## 8. 常见问题

| 现象 | 原因 | 解决 |
|---|---|---|
| `cannot execute: required file not found` | 在 arm64 上直接跑 i686 工具链 | §6 |
| `cc1: execv: No such file or directory` | 同上，只包装了 gcc 没包装 cc1 | 用 §6 的 `find` 循环全部包装 |
| x264 `compilation terminated` | qemu 并发 fork 偶发失败 | 重跑 `make`；或 `make -j2` |
| configure 报 `ERROR: libdav1d not found` | dav1d 没装或 pkgconfig 路径没设 | `export PKG_CONFIG_PATH=$PREFIX/lib/pkgconfig` |
| configure 报 `ERROR: mbedtls not found` | mbedtls 没有 .pc 文件 | FFmpeg 直接探测头文件，确认 `$PREFIX/include/mbedtls/` 存在 |
| 产物有 `PT_INTERP` | 漏了 `-static -no-pie` | 检查 `--extra-ldflags` |
| 产物是 `Type: DYN` | 同上 | `-no-pie` 必须带 |
| App 装了但提示「内置组件损坏」 | `FFMPEG_SHA256` 没更新 | §7 |
| 构建脚本报「缺少 assets/ffmpeg」 | 文件没放对位置 | §7 |

---

## 9. 完整可执行脚本

把 §1~§5 串成一个脚本（在 **x86_64 Linux** 上可直接跑）。
注意脚本里 x264 用了 `--disable-asm`（与本文档产物一致，兼容性最好）；
若你的机器装了 nasm 且想要汇编优化，把那一行去掉即可。

```bash
#!/bin/bash
set -e
export BUILD=$HOME/ffbuild
export TC=$BUILD/aarch64-linux-musl-cross
export PATH=$TC/bin:$PATH
export PREFIX=$TC/aarch64-linux-musl
export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig
export PKG_CONFIG_PATH=$PREFIX/lib/pkgconfig
mkdir -p $BUILD/{dl,src,logs} && cd $BUILD

[ -d $TC ] || { curl -LO https://musl.cc/aarch64-linux-musl-cross.tgz
                tar xzf aarch64-linux-musl-cross.tgz; }

cd $BUILD/dl
curl -LO https://ffmpeg.org/releases/ffmpeg-9.1.tar.xz
curl -LO https://zlib.net/fossils/zlib-1.3.1.tar.gz
curl -LO https://code.videolan.org/videolan/x264/-/archive/stable/x264-stable.tar.gz
curl -LO https://deb.debian.org/debian/pool/main/l/lame/lame_3.100.orig.tar.gz
curl -LO https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-3.6.2/mbedtls-3.6.2.tar.bz2
curl -LO https://deb.debian.org/debian/pool/main/libo/libogg/libogg_1.3.5.orig.tar.xz
curl -LO https://deb.debian.org/debian/pool/main/libv/libvorbis/libvorbis_1.3.7.orig.tar.gz
curl -L -o dav1d-1.5.0.tar.gz \
  "https://code.videolan.org/videolan/dav1d/-/archive/1.5.0/dav1d-1.5.0.tar.gz"

cd $BUILD/src
# zlib
tar xzf ../dl/zlib-1.3.1.tar.gz && cd zlib-1.3.1
CC=aarch64-linux-musl-gcc ./configure --prefix=$PREFIX --static
make -j$(nproc) && make install; cd ..
# x264
tar xzf ../dl/x264-stable.tar.gz && cd x264-stable
./configure --host=aarch64-linux-musl --cross-prefix=aarch64-linux-musl- \
  --prefix=$PREFIX --enable-static --disable-cli --disable-opencl --disable-asm
make -j$(nproc) && make install; cd ..
# lame
tar xzf ../dl/lame_3.100.tar.gz && cd lame-3.100
./configure --host=aarch64-linux-musl --prefix=$PREFIX --enable-static \
  --disable-shared --disable-frontend --disable-decoder
make -j$(nproc) && make install; cd ..
# ogg / vorbis
tar xf ../dl/libogg-1.3.5.tar.xz && cd libogg-1.3.5
./configure --host=aarch64-linux-musl --prefix=$PREFIX --enable-static --disable-shared
make -j$(nproc) && make install; cd ..
tar xzf ../dl/libvorbis-1.3.7.tar.gz && cd libvorbis-1.3.7
./configure --host=aarch64-linux-musl --prefix=$PREFIX --enable-static --disable-shared
make -j$(nproc) && make install; cd ..
# mbedtls
tar xjf ../dl/mbedtls-3.6.2.tar.bz2 && cd mbedtls-3.6.2
make -j$(nproc) lib CC=aarch64-linux-musl-gcc AR=aarch64-linux-musl-ar \
  CFLAGS="-O2 -fPIC -DMBEDTLS_FS_IO"
mkdir -p $PREFIX/lib $PREFIX/include/mbedtls $PREFIX/include/psa
cp library/*.a $PREFIX/lib/
cp -r include/mbedtls/* $PREFIX/include/mbedtls/
cp -r include/psa/* $PREFIX/include/psa/; cd ..
# dav1d
tar xzf ../dl/dav1d-1.5.0.tar.gz
cd dav1d-1.5.0
printf "[binaries]\nc='aarch64-linux-musl-gcc'\nar='aarch64-linux-musl-ar'\nstrip='aarch64-linux-musl-strip'\npkgconfig='pkg-config'\n\n[host_machine]\nsystem='linux'\ncpu_family='aarch64'\ncpu='aarch64'\nendian='little'\n" > cross.txt
meson setup build --cross-file cross.txt --prefix=$PREFIX \
  --default-library=static -Denable_tools=false -Denable_tests=false
ninja -C build && ninja -C build install; cd ..

# FFmpeg
tar xf ../dl/ffmpeg-9.1.tar.xz && cd ffmpeg-9.1
./configure \
  --cc=aarch64-linux-musl-gcc --enable-static --disable-shared \
  --enable-gpl --enable-version3 \
  --enable-cross-compile --arch=aarch64 --target-os=linux \
  --enable-ffmpeg --enable-ffprobe --disable-ffplay \
  --disable-doc --disable-debug --disable-everything \
  --enable-swscale --enable-swresample \
  --enable-protocol=file,pipe,http,https,crypto,data \
  --enable-libx264 --enable-libmp3lame --enable-zlib \
  --enable-mbedtls --enable-libvorbis \
  --enable-libdav1d --enable-decoder=libdav1d --enable-parser=av1 \
  --enable-demuxer=mov,matroska,avi,flv,mpegts,mp3,aac,flac,ogg,wav,image2,image2pipe,concat,gif,h264,hevc,pcm_s16le,pcm_s24le,srt \
  --enable-decoder=h264,hevc,vp8,vp9,mpeg4,mpeg2video,mjpeg,png,gif,aac,mp3,flac,opus,vorbis,pcm_s16le,pcm_s24le,subrip,movtext \
  --enable-encoder=libx264,aac,libmp3lame,libvorbis,flac,opus,pcm_s16le,png,mjpeg,gif \
  --enable-muxer=mp4,ipod,matroska,webm,mov,mpegts,adts,mp3,flac,ogg,wav,gif,image2,null,h264,hevc \
  --enable-parser=h264,hevc,aac,mpegaudio,vp8,vp9,mpeg4video,mjpeg,flac,opus,vorbis,png \
  --enable-filter=scale,crop,trim,atrim,concat,fps,format,aformat,volume,loudnorm,pad,rotate,hflip,vflip,transpose,setpts,asetpts,atempo,amix,adelay,apad,overlay,aresample,anull,null,split \
  --enable-bsf=h264_mp4toannexb,hevc_mp4toannexb,aac_adtstoasc,vp9_superframe,extract_extradata,null \
  --extra-cflags="-I$PREFIX/include" \
  --extra-ldflags="-L$PREFIX/lib -static -no-pie" \
  --pkg-config-flags="--static"
make -j$(nproc)

echo "=== 产物 ==="
file ffmpeg && sha256sum ffmpeg && stat -c%s ffmpeg
readelf -l ffmpeg | grep -i interp || echo "OK: 无 PT_INTERP（纯静态）"
```
