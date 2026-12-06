# FFmpeg 常用指令集（Android）

> 适用环境：FFmpeg 9.1 静态版（aarch64 musl，Android 本机）
> HTML 版（每条命令一个「复制」按钮，可离线打开）：见 [v3.1 Release 附件](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.1) 中的 `docs.zip`（解压即 `《FFmpeg 常用指令集》.html`）

每条命令都是独立代码块，GitHub 网页上每块右上角自带「复制」按钮；
手机 / 本地打开 Markdown 时没有这个按钮（纯文本格式不含按钮），手机上要逐条复制请用上面的 HTML 版。

> 环境说明：本手册针对本机已装好的 **FFmpeg 9.1 静态版**（aarch64 musl，11MB 单文件）
> 位置：`/data/adb/ksu/bin/ffmpeg`（root PATH 内）+ `/data/local/tmp/ffmpeg`（绝对路径备用）
> 精简集：h264/hevc/vp8/vp9 解码、libx264 编码、aac/mp3/flac/opus/vorbis、mp4/mkv/webm 等封装、27 个常用滤镜、http/https 协议

## 0. 前置：怎么调用

**方式 A：切 root 后用短命令**（推荐，一次切好一直用）

```sh
su
ffmpeg -version
```

**方式 B：每条命令单独交给 root**

```sh
su -c 'ffmpeg -version'
```

**方式 C：绝对路径**（已验证 root shell 可执行）

```sh
/data/local/tmp/ffmpeg -version
```

> ⚠️ 普通用户终端（`[sdcard]$`）跑不了，会报 `inaccessible or not found`——ffmpeg 在 root 专属目录。必须 `su`。
> 💡 B 站缓存路径通常在 `/sdcard/Android/data/tv.danmaku.bili/download/`，普通终端进不去，root 终端可以。
> 💡 路径含空格或中文时，**必须用双引号包住**。
> 💡 加 `-y` 可以覆盖同名输出文件（否则会问你是否覆盖）；日常建议都带上。

## 1. 查看信息

### 版本与编译参数

```sh
ffmpeg -version
```

### 查看文件/流的详细信息（时长、码率、编码、分辨率）

```sh
ffmpeg -hide_banner -i "输入.mp4"
```

### 精简版裸看（不输出文件，快速读出所有轨道信息）

```sh
ffprobe -hide_banner "输入.mp4"      # 注：本机未装 ffprobe，用上面那条代替
```

### 查看支持的所有编码器

```sh
ffmpeg -hide_banner -encoders
```

> 本机**未安装 ffprobe**，`-i 文件` 看信息就行（会以 "At least one output file must be specified" 结束，信息在前面的 Input 段）。

## 2. B 站缓存合成（m4s + aac → mp4）★常用

### 最常用：视频 + 音频 流复制合成，秒级完成，零损失

```sh
su -c 'ffmpeg -y -i "video.m4s" -i "audio.m4s" -c copy "output.mp4"'
```

### 指定编码顺序（视频在前音频在后）

```sh
su -c 'ffmpeg -y -i "video.m4s" -i "audio.m4s" -map 0:v -map 1:a -c copy "output.mp4"'
```

### 转成兼容性最好的 H.264 版（全平台可播，需重新编码，1080p 约 5~15 分钟）

```sh
su -c 'ffmpeg -y -i "output.mp4" -c:v libx264 -crf 23 -preset medium -c:a copy "output_h264.mp4"'
```

### 只提音频（不合成视频，直接出 mp3）

```sh
su -c 'ffmpeg -y -i "audio.m4s" -vn -c:a libmp3lame -b:a 128k "音频.mp3"'
```

> 💡 `-c copy` 是「流复制」：不重新编码，2 小时视频也能 3 秒完成，画质音质零损失。
> 💡 AV1 视频转 H.264 需要真正编码，慢但兼容性最好。

## 3. 格式转换

### 视频转 MP4（H.264，兼容性最佳）

```sh
ffmpeg -y -i "输入.mkv" -c:v libx264 -crf 23 -c:a aac -b:a 128k "输出.mp4"
```

### 视频转 MKV（换容器，流复制）

```sh
ffmpeg -y -i "输入.mp4" -c copy "输出.mkv"
```

### 视频转 WebM

```sh
ffmpeg -y -i "输入.mp4" -c:v libvpx-vp9 -crf 32 -b:v 0 -c:a libopus "输出.webm"
```

## 4. 提取音频

### 提 MP3

```sh
ffmpeg -y -i "视频.mp4" -vn -c:a libmp3lame -b:a 192k "音频.mp3"
```

### 提 AAC（原样复制，无损无转码）

```sh
ffmpeg -y -i "视频.mp4" -vn -c:a copy "音频.m4a"
```

### 提 FLAC（无损）

```sh
ffmpeg -y -i "视频.mp4" -vn -c:a flac "音频.flac"
```

### 提 OGG (Vorbis)

```sh
ffmpeg -y -i "视频.mp4" -vn -c:a libvorbis -q:a 5 "音频.ogg"
```

> `-vn` = 去掉视频流，只留音频。

## 5. 压缩视频（减小体积）

### 按质量压缩：CRF 越小画质越好体积越大（18~28 常用，23 均衡）

```sh
ffmpeg -y -i "输入.mp4" -c:v libx264 -crf 28 -preset fast -c:a aac -b:a 96k "压缩.mp4"
```

### 按分辨率压缩：缩到 720p

```sh
ffmpeg -y -i "输入.mp4" -vf "scale=-2:720" -c:v libx264 -crf 28 -c:a aac -b:a 96k "720p.mp4"
```

### 按分辨率压缩：缩到 480p（省流量）

```sh
ffmpeg -y -i "输入.mp4" -vf "scale=-2:480" -c:v libx264 -crf 30 -c:a aac -b:a 64k "480p.mp4"
```

### 按目标码率压缩（1Mbps）

```sh
ffmpeg -y -i "输入.mp4" -b:v 1M -c:v libx264 -c:a aac -b:a 128k "小体积.mp4"
```

> `scale=-2:720` 里的 `-2` 表示宽度自动计算（保证是偶数，H.264 要求）。
> `-preset` 越慢压缩率越高：`ultrafast < fast < medium < slow`。

## 6. 剪辑与截取

### 从第 10 秒开始，截取 30 秒（流复制，秒级，推荐）

```sh
ffmpeg -y -ss 00:00:10 -i "输入.mp4" -t 30 -c copy "片段.mp4"
```

### 截取 1:00 到 3:00 之间

```sh
ffmpeg -y -ss 00:01:00 -to 00:03:00 -i "输入.mp4" -c copy "片段.mp4"
```

### 精确剪辑（重新编码，画质略损失但时间点精确）

```sh
ffmpeg -y -i "输入.mp4" -ss 00:00:10 -t 30 -c:v libx264 -crf 23 -c:a aac "精确片段.mp4"
```

### 截取音频片段

```sh
ffmpeg -y -ss 00:01:30 -t 60 -i "音频.mp3" -c copy "片段.mp3"
```

> `-ss` 放在 `-i` **前面**是快速定位（关键帧级，快）；放在后面是精确解码定位（慢但准）。

## 7. 截图 / 图片

### 截取第 5 秒的画面为 JPG

```sh
ffmpeg -y -ss 5 -i "视频.mp4" -frames:v 1 "截图.jpg"
```

### 每秒截一张图（输出 图001.jpg 图002.jpg…）

```sh
ffmpeg -y -i "视频.mp4" -vf fps=1 "图%03d.jpg"
```

### 图片转视频（每张 2 秒）

```sh
ffmpeg -y -framerate 1/2 -i "图%03d.jpg" -c:v libx264 -pix_fmt yuv420p "幻灯片.mp4"
```

### 单张图压缩/缩放

```sh
ffmpeg -y -i "照片.jpg" -vf "scale=1080:-2" -q:v 3 "缩小.jpg"
```

### 图片转 PNG

```sh
ffmpeg -y -i "照片.jpg" "照片.png"
```

## 8. 动图 GIF

### 视频转 GIF（480 宽，12fps，循环）

```sh
ffmpeg -y -i "视频.mp4" -vf "fps=12,scale=480:-1:flags=lanczos" -loop 0 "动图.gif"
```

### 高质量 GIF ① 生成调色板

```sh
ffmpeg -y -i "视频.mp4" -vf "fps=12,scale=480:-1:flags=lanczos,palettegen" -frames:v 1 "palette.png"
```

### 高质量 GIF ② 用调色板生成动图

```sh
ffmpeg -y -i "视频.mp4" -i "palette.png" -vf "fps=12,scale=480:-1:flags=lanczos,paletteuse" "动图.gif"
```

### GIF 转 MP4

```sh
ffmpeg -y -i "动图.gif" -movflags faststart -pix_fmt yuv420p "动图.mp4"
```

## 9. 音频处理

### 调整音量（放大到 2 倍）

```sh
ffmpeg -y -i "音频.mp3" -af "volume=2.0" "大声.mp3"
```

### 调整速度（1.5 倍速，音调会变高）

```sh
ffmpeg -y -i "音频.mp3" -af "atempo=1.5" "加速.mp3"
```

### 调整速度但保持音调（不改音色）

```sh
ffmpeg -y -i "音频.mp3" -af "atempo=1.25,atempo=1.2" "1.5倍速保调.mp3"
```

### 音量标准化（响度统一，适合播客）

```sh
ffmpeg -y -i "音频.mp3" -af "loudnorm=I=-16:TP=-1.5:LRA=11" "标准化.mp3"
```

### 音频拼接 ① 先统一转成 WAV

```sh
for f in a.mp3 b.mp3 c.mp3; do ffmpeg -y -i "$f" -ar 44100 -ac 2 "p_${f%.*}.wav"; done
```

### 音频拼接 ② 写拼接列表

```sh
printf "file \'p_a.wav\'\nfile \'p_b.wav\'\nfile \'p_c.wav\'\n" > list.txt
```

### 音频拼接 ③ 按列表拼接

```sh
ffmpeg -y -f concat -safe 0 -i list.txt -c:a libmp3lame "合并.mp3"
```

### 截取音频的开头 30 秒

```sh
ffmpeg -y -i "音频.mp3" -t 30 -c copy "前30秒.mp3"
```

### 音频淡入淡出

```sh
ffmpeg -y -i "音频.mp3" -af "afade=t=in:st=0:d=3,afade=t=out:st=27:d=3" "淡入淡出.mp3"
```

> 注：`afade` 不在本机精简集内，若报 "No such filter"，改用 `volume` 手动处理或重新编译。

## 10. 视频拼接与合成

### 拼接多个视频 ① 写列表文件

```sh
printf "file \'v1.mp4\'\nfile \'v2.mp4\'\nfile \'v3.mp4\'\n" > list.txt
```

### 拼接多个视频 ② 按列表拼接

```sh
ffmpeg -y -f concat -safe 0 -i list.txt -c copy "合并.mp4"
```

### 不同规格视频先统一参数再拼接

```sh
ffmpeg -y -i "v1.mkv" -vf "scale=1280:720,fps=30" -c:v libx264 -c:a aac "v1_n.mp4"
```

### 给视频加背景音（替换原音轨）

```sh
ffmpeg -y -i "视频.mp4" -i "音乐.mp3" -map 0:v -map 1:a -shortest -c:v copy -c:a aac "配乐.mp4"
```

### 音视频混合（保留原声 + 叠加背景音乐）

```sh
ffmpeg -y -i "视频.mp4" -i "音乐.mp3" -filter_complex "[0:a]volume=1.0[a0];[1:a]volume=0.3[a1];[a0][a1]amix=inputs=2:duration=first" -map 0:v -map "[a]" -c:v copy -c:a aac "混音.mp4"
```

### 延时/提前音频（音频延迟 2 秒）

```sh
ffmpeg -y -i "视频.mp4" -itsoffset 2 -i "视频.mp4" -map 0:v -map 1:a -c copy "延迟.mp4"
```

## 11. 画面处理

### 缩放（保持比例）

```sh
ffmpeg -y -i "输入.mp4" -vf "scale=1280:-2" "缩放.mp4"
```

### 裁剪（从 (100,50) 开始裁 640x480）

```sh
ffmpeg -y -i "输入.mp4" -vf "crop=640:480:100:50" "裁剪.mp4"
```

### 旋转 90°（顺时针）

```sh
ffmpeg -y -i "输入.mp4" -vf "transpose=1" "旋转.mp4"
```

### 旋转 90°（逆时针）

```sh
ffmpeg -y -i "输入.mp4" -vf "transpose=2" "旋转.mp4"
```

### 镜像（左右翻）

```sh
ffmpeg -y -i "输入.mp4" -vf "hflip" "左右翻.mp4"
```

### 镜像（上下翻）

```sh
ffmpeg -y -i "输入.mp4" -vf "vflip" "上下翻.mp4"
```

### 改变帧率

```sh
ffmpeg -y -i "输入.mp4" -r 30 "30帧.mp4"
```

### 添加黑边（输出 1080x1920 竖屏）

```sh
ffmpeg -y -i "输入.mp4" -vf "pad=1080:1920:(ow-iw)/2:(oh-ih)/2:black" "竖屏.mp4"
```

## 12. 实用技巧

### 只输出视频不要音频

```sh
ffmpeg -y -i "输入.mp4" -an -c:v copy "纯视频.mp4"
```

### 只输出音频不要视频

```sh
ffmpeg -y -i "输入.mp4" -vn -c:a copy "纯音频.m4a"
```

### 保持文件大小可播放（faststart，网页加载更快）

```sh
ffmpeg -y -i "输入.mp4" -c copy -movflags +faststart "网络优化.mp4"
```

### 批量把当前目录所有 mp4 转成 mp3

```sh
for f in *.mp4; do ffmpeg -y -i "$f" -vn -c:a libmp3lame -b:a 192k "${f%.mp4}.mp3"; done
```

### 批量压缩当前目录所有视频

```sh
for f in *.mp4; do ffmpeg -y -i "$f" -c:v libx264 -crf 28 -preset fast -c:a aac -b:a 96k "small_$f"; done
```

### 只处理视频的前 10 秒（快速试转，验证参数）

```sh
ffmpeg -y -ss 0 -t 10 -i "大文件.mp4" -c:v libx264 -crf 28 "试转10秒.mp4"
```

## 13. 常见报错速查

| 报错 | 原因 | 解决 |
| --- | --- | --- |
| `ffmpeg: inaccessible or not found` | 在普通用户 shell 里执行 | 先 `su` 切 root |
| `No such file or directory` | 路径不对或没权限读 | root 下访问；路径加双引号 |
| `Permission denied` | 输出目录不可写 | 换到 `/sdcard/` 下常见目录 |
| `Unknown encoder 'xxx'` | 精简集里没有这个编码器 | 换用已支持的编码器，或重新编译 |
| `No such filter: 'xxx'` | 精简集里没有这个滤镜 | 换用已支持滤镜，或重新编译 |
| `Invalid data found` | 文件损坏或格式不识别 | 检查文件；B 站 m4s 需两路合成 |
| `height not divisible by 2` | 缩放后宽高不是偶数 | 用 `scale=-2:720`（`-2` 自动取偶数） |
| `Cannot open output file` | 输出目录不存在 | 先 `mkdir -p` 创建目录 |

## 14. 本机精简集能力清单

**支持的解码器**：h264, hevc, vp8, vp9, mpeg4, mpeg2video, mjpeg, png, gif, aac, mp3, flac, opus, vorbis, pcm_s16le, pcm_s24le, subrip, movtext

**支持的编码器**：libx264, aac, libmp3lame, libvorbis, flac, opus, pcm_s16le, png, mjpeg, gif

**支持的容器（封装）**：mp4, ipod(m4a), matroska(mkv), webm, mov, mpegts, adts, mp3, flac, ogg, wav, gif, image2, concat, h264, hevc

**支持的滤镜**：scale, crop, trim, atrim, concat, fps, format, aformat, volume, loudnorm, pad, rotate, hflip, vflip, transpose, setpts, asetpts, atempo, amix, adelay, apad, overlay, aresample, anull, null, split

**支持的协议**：file, pipe, http, https, crypto, data

> ❌ 不支持：AV1 编码、ProRes、字幕硬编码(ass/subtitles 滤镜)、`lavfi` 虚拟测试源、rtsp/rtmp 流、ffplay
> 🔧 需要补充功能？按 `Download/DSH-Go/BUILD_INFO.md` 在电脑上重编加回即可。

## 附：位置备忘

| 内容 | 路径 |
| --- | --- |
| ffmpeg 主程序（root PATH） | `/data/adb/ksu/bin/ffmpeg` |
| ffmpeg 备用 | `/data/local/tmp/ffmpeg` |
| 原始二进制备份 | `GUI-FFmpeg/legacy-worktree/app/src/main/assets/ffmpeg`（未入库） |
| 构建存档 | `/sdcard/Download/DSH-Go/BUILD_INFO.md` |
| 构建 prompt | `GUI-FFmpeg/notes/ffmpeg_build_prompt.txt` |

*生成时间：2026-12-06*
