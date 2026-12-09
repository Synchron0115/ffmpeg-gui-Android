# FFmpeg 指令集大全

> **占位符规范（全项目统一）**
>
> | 占位符 | 含义 | 在 App 里的行为 |
> |---|---|---|
> | `{输入}` | 单个输入文件 | 指令集页点「选文件」后自动替换为绝对路径 |
> | `{输入1}` / `{输入2}` | 两个输入文件（分别） | 对应「选视频」/「选音频」按钮 |
> | `{输出}` | 输出文件 | 自动替换为输出目录 `Download/ffmpeg-gui/` 下的路径 |
>
> 没选文件时占位符保持原样，按钮显示「填入」；点它会回到主界面把命令放进「完整命令」框，
> 选好文件后占位符会自动替换成实际路径。shell 的 `${f%.mp4}` 之类是**参数展开**，不属占位符。

> 13 个分组 · 43 条指令 · 输出目录 `/sdcard/Download/ffmpeg-gui/`
> HTML 版（带搜索与「复制」按钮，可离线打开）：见 [v3.1 Release 附件](https://github.com/Synchron0115/ffmpeg-gui-Android/releases/tag/v3.1) 中的 `docs.zip`（解压即 `《FFmpeg 指令集大全》.html`）

每条命令都是独立代码块，GitHub 网页上每块右上角自带「复制」按钮；
手机 / 本地打开 Markdown 时没有这个按钮（纯文本格式不含按钮），手机上要逐条复制请用上面的 HTML 版。

## 查看信息

### 全部属性信息

完整列出时长/码率/编解码/分辨率/元数据

```sh
ffmpeg -hide_banner -i {输入}
```

### 支持的编码器

列出本机 ffmpeg 可用的所有编码器

```sh
ffmpeg -hide_banner -encoders
```

## B 站缓存合成

### m4s 视频 + 音频合成 MP4

把视频轨和音频轨合成为完整视频，秒级完成

```sh
ffmpeg -y -i {输入1} -i {输入2} -c copy /sdcard/Download/ffmpeg-gui/B站合成.mp4
```

> 两个输入分别对应指令集页的「选视频 / 选音频」两个按钮，选完会自动替换 `{输入1}` / `{输入2}`。
> 手工执行时把它们换成实际路径；工作目录是输出目录 `/sdcard/Download/ffmpeg-gui/`。

### 只提音频 MP3

从 m4s 音频文件直接转 mp3

```sh
ffmpeg -y -i {输入} -vn -c:a libmp3lame -b:a 128k /sdcard/Download/ffmpeg-gui/音频.mp3
```

## 格式转换

### MP4 → MKV

换容器不重编码，秒级完成

```sh
ffmpeg -y -i {输入} -c copy /sdcard/Download/ffmpeg-gui/output.mkv
```

### MKV → MP4

重编码为 H.264，兼容性最好

```sh
ffmpeg -y -i {输入} -c:v libx264 -crf 23 -c:a aac -b:a 128k /sdcard/Download/ffmpeg-gui/output.mp4
```

### 转 WebM

VP9 + Opus 编码

```sh
ffmpeg -y -i {输入} -c:v libvpx-vp9 -crf 32 -b:v 0 -c:a libopus /sdcard/Download/ffmpeg-gui/output.webm
```

### AV1 转 H.264

B 站 AV1 视频转兼容性最好的 H.264

```sh
ffmpeg -y -i {输入} -c:v libx264 -crf 23 -preset medium -c:a copy /sdcard/Download/ffmpeg-gui/output_h264.mp4
```

## 提取音频

### 提 MP3（192k）

```sh
ffmpeg -y -i {输入} -vn -c:a libmp3lame -b:a 192k /sdcard/Download/ffmpeg-gui/audio.mp3
```

### 提 AAC（无损复制）

不重编码，秒级完成

```sh
ffmpeg -y -i {输入} -vn -c:a copy /sdcard/Download/ffmpeg-gui/audio.m4a
```

### 提 FLAC（无损）

```sh
ffmpeg -y -i {输入} -vn -c:a flac /sdcard/Download/ffmpeg-gui/audio.flac
```

### 提 OGG（Vorbis）

```sh
ffmpeg -y -i {输入} -vn -c:a libvorbis -q:a 5 /sdcard/Download/ffmpeg-gui/audio.ogg
```

## 压缩视频

### 均衡压缩（CRF 28）

压缩率与画质平衡

```sh
ffmpeg -y -i {输入} -c:v libx264 -crf 28 -preset fast -c:a aac -b:a 96k /sdcard/Download/ffmpeg-gui/compress.mp4
```

### 压到 720p

缩小分辨率省流量

```sh
ffmpeg -y -i {输入} -vf scale=-2:720 -c:v libx264 -crf 28 -c:a aac -b:a 96k /sdcard/Download/ffmpeg-gui/720p.mp4
```

### 压到 480p

大幅减小体积

```sh
ffmpeg -y -i {输入} -vf scale=-2:480 -c:v libx264 -crf 30 -c:a aac -b:a 64k /sdcard/Download/ffmpeg-gui/480p.mp4
```

## 剪辑截取

### 快速截取（从 0:10 截 30 秒）

流复制，秒级完成

```sh
ffmpeg -y -ss 00:00:10 -i {输入} -t 30 -c copy /sdcard/Download/ffmpeg-gui/clip.mp4
```

### 精确截取（重编码）

时间点精确，画质略有损失

```sh
ffmpeg -y -i {输入} -ss 00:00:10 -t 30 -c:v libx264 -crf 23 -c:a aac /sdcard/Download/ffmpeg-gui/clip.mp4
```

## 截图 / 图片

### 截取第 5 秒画面

```sh
ffmpeg -y -ss 5 -i {输入} -frames:v 1 /sdcard/Download/ffmpeg-gui/snap.jpg
```

### 每秒截一帧

输出 图001.jpg 图002.jpg …

```sh
ffmpeg -y -i {输入} -vf fps=1 图%03d.jpg
```

### 图片缩放

```sh
ffmpeg -y -i {输入} -vf scale=1080:-2 -q:v 3 /sdcard/Download/ffmpeg-gui/small.jpg
```

### 图片转 PNG

```sh
ffmpeg -y -i {输入} /sdcard/Download/ffmpeg-gui/photo.png
```

## 动图 GIF

### 视频转 GIF（高质量）

调色板优化，画质好体积小

```sh
ffmpeg -y -i {输入} -vf fps=12,scale=480:-1:flags=lanczos,split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse /sdcard/Download/ffmpeg-gui/anim.gif
```

### GIF 转 MP4

```sh
ffmpeg -y -i {输入} -movflags faststart -pix_fmt yuv420p /sdcard/Download/ffmpeg-gui/anim.mp4
```

## 音频处理

### 音量放大 2 倍

```sh
ffmpeg -y -i {输入} -af volume=2.0 /sdcard/Download/ffmpeg-gui/loud.mp3
```

### 变速 1.5 倍（音调会变）

```sh
ffmpeg -y -i {输入} -af atempo=1.5 /sdcard/Download/ffmpeg-gui/fast.mp3
```

### 音量标准化（播客）

响度统一到 -16 LUFS

```sh
ffmpeg -y -i {输入} -af loudnorm=I=-16:TP=-1.5:LRA=11 /sdcard/Download/ffmpeg-gui/norm.mp3
```

### 截取音频前 30 秒

```sh
ffmpeg -y -i {输入} -t 30 -c copy /sdcard/Download/ffmpeg-gui/clip.mp3
```

## 拼接 / 合成

### 多视频拼接

同编码同分辨率才能用 -c copy；GUI 视频拼接按钮更方便

```sh
printf "file 'v1.mp4'\nfile 'v2.mp4'\n" > list.txt && ffmpeg -y -f concat -safe 0 -i list.txt -c copy 拼接.mp4
```

### 给视频加背景音（替换原音轨）

```sh
ffmpeg -y -i {输入} -i 音乐.mp3 -map 0:v -map 1:a -shortest -c:v copy -c:a aac /sdcard/Download/ffmpeg-gui/配乐.mp4
```

### 混音（原声+背景音乐）

背景音乐音量压到 0.3

```sh
ffmpeg -y -i {输入} -i 音乐.mp3 -filter_complex "[0:a]volume=1.0[a0];[1:a]volume=0.3[a1];[a0][a1]amix=inputs=2:duration=first" -map 0:v -map "[a]" -c:v copy -c:a aac /sdcard/Download/ffmpeg-gui/混音.mp4
```

### 音频延迟 2 秒

```sh
ffmpeg -y -i {输入} -itsoffset 2 -i {输入} -map 0:v -map 1:a -c copy /sdcard/Download/ffmpeg-gui/延迟.mp4
```

## 画面处理

### 缩放（宽 1280）

```sh
ffmpeg -y -i {输入} -vf scale=1280:-2 /sdcard/Download/ffmpeg-gui/scale.mp4
```

### 裁剪（100,50 起 640x480）

```sh
ffmpeg -y -i {输入} -vf crop=640:480:100:50 /sdcard/Download/ffmpeg-gui/crop.mp4
```

### 旋转 90 度

transpose=1 顺时针，2 逆时针

```sh
ffmpeg -y -i {输入} -vf transpose=1 /sdcard/Download/ffmpeg-gui/rot.mp4
```

### 左右镜像

```sh
ffmpeg -y -i {输入} -vf hflip /sdcard/Download/ffmpeg-gui/flip.mp4
```

### 帧率改为 30

```sh
ffmpeg -y -i {输入} -r 30 /sdcard/Download/ffmpeg-gui/30fps.mp4
```

### 加黑边到 1080x1920 竖屏

```sh
ffmpeg -y -i {输入} -vf pad=1080:1920:(ow-iw)/2:(oh-ih)/2:black /sdcard/Download/ffmpeg-gui/pad.mp4
```

## 批量处理（sh 循环）

### 批量转 MP3

把某文件夹里的 mp4 全部转 mp3，改路径即可

```sh
for f in /sdcard/XXX/*.mp4; do ffmpeg -y -i "$f" -vn -c:a libmp3lame -b:a 192k "${f%.mp4}.mp3"; done
```

### 批量压缩

把某文件夹里的视频全部压缩

```sh
for f in /sdcard/XXX/*.mp4; do ffmpeg -y -i "$f" -c:v libx264 -crf 28 -preset fast -c:a aac -b:a 96k "/sdcard/Download/ffmpeg-gui/small_$(basename "$f")"; done
```

## 实用技巧

### 网络优化（faststart）

把索引挪到文件头，网页秒开

```sh
ffmpeg -y -i {输入} -c copy -movflags +faststart /sdcard/Download/ffmpeg-gui/web.mp4
```

### 只出视频不要音频

```sh
ffmpeg -y -i {输入} -an -c:v copy /sdcard/Download/ffmpeg-gui/video_only.mp4
```

### 只出音频不要视频

```sh
ffmpeg -y -i {输入} -vn -c:a copy /sdcard/Download/ffmpeg-gui/audio_only.m4a
```

### 试转前 10 秒

验证参数，避免白转大文件

```sh
ffmpeg -y -ss 0 -t 10 -i {输入} -c:v libx264 -crf 28 /sdcard/Download/ffmpeg-gui/test10.mp4
```
