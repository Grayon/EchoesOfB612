# 《B-612 信号》互动 Showcase

直接在浏览器打开[便携版](../../docs/showcase/B612.html)。单个文件包含起落架模型展示、64 秒短片、六个实录章节、六张地表近景、六轨播放器和 82 秒主题曲《归航》。离线使用时也可以拖动播放进度，或用左右方向键切换航行章节和地表大图。便携版使用 720p 视频，保留高清版原有的音轨和图片。

## 沙漠号

选择「沙漠号」，拖动滑块查看四只滑橇的收放，点「减震筒特写」观察套筒和轴销。两端的按钮直接切换到落地或巡航状态。[渲染脚本](undercarriage.py)从游戏 GLB 重新载入船体，用[起落架模型](../ship/gear.py)的位移函数逐帧摆放八个活动部件。两个机位各拍摄 17 个等行程位置，标注安装座到轴心的垂直距离。滑块不模拟碰地回弹或实际飞行时间。

## 试听

在「星球电台」点「逐轨加入」。前 16 秒每小节加入一个声部，后 16 秒听全曲。点任意一轨切到独奏，再点「六星合奏」能在同一拍听到其余声部。六轨的素材来自 [生成脚本](../generate_stems.py) 产出的 44.1 kHz 单声道 WAV。和声顺序为 Fmaj9 → G6 → Em7 → Am9 → Fmaj9 → Gsus4 → G。

点「听主题曲《归航》」进入[独立编曲](album.py)。按 00:00、00:16、00:32、00:48 和 01:04 跳转到钢琴引子、八音盒与吉他、口琴与弦乐对答、六星合奏和钢琴尾声。听主题曲时，六轨播放器自动暂停。配乐的采样来源见[乐谱说明](../music/README.md)。

游戏里是玩家的朝向、距离和收集进度在改变音量，详见 [SignalMix.kt](../../app/src/main/java/com/b612/echoes/audio/SignalMix.kt)。网页与短片采用立体声试听混音。头显中声源的方向和跟踪效果需要在设备上体验。

## 从已有素材重制

在项目根目录使用 macOS、Blender 5.3、带 NumPy 的 Python 3、Swift 编译器、Node、ImageMagick 7 和带 libx264、libmp3lame 的 FFmpeg。可设置 `FFMPEG` 指定可执行文件。整个过程只读取现有游戏素材，不构建 Android 应用。

- `app/src/main/assets/` 下的游戏 GLB 和 `app/src/main/res/raw/` 下的分轨、环境声、音效均需就绪。缺失时按[资产与声音](../../README.md#资产与声音)生成。
- `app/build/lookdev/worlds/` 下需有 `Planet{Home,Rose,Twilight,Ring,Ridge,Shadow}_surface.png` 和 `PlanetWell_cave.png`。可用对应的星球脚本加 `-- --review` 从 GLB 重渲染。
- `app/build/validation/` 下需有剪辑对应的 PICO Emulator 录屏 `b612-boarding.mp4`、`b612-landing.mp4`、`b612-journey-final.mp4`，以及 `b612-pier.png`、`m1-cockpit.png`、`m3-journey-brake.png`、`m4-b612.png`、`accepted-album.png`、`m4-full1.png`、`m4-sun44.png`。本地验收素材不随 Git 分发。重新录制后请按实际时间调整 [plates.sh](plates.sh) 的起点和 [mix.py](mix.py) 的音效位置。

```bash
BLENDER=/Applications/Blender.app/Contents/MacOS/Blender
BPY=/Applications/Blender.app/Contents/Resources/5.3/python/bin/python3.13
export FFMPEG="${FFMPEG:-ffmpeg}"
"$BLENDER" -b -t 5 --python-exit-code 1 --python tools/showcase/render_cover.py
"$BLENDER" -b -t 5 --python-exit-code 1 --python tools/showcase/portraits.py
"$BLENDER" -b -t 5 --python-exit-code 1 --python tools/showcase/undercarriage.py
"$BPY" tools/showcase/album.py
"$BPY" tools/showcase/mix.py
bash tools/showcase/plates.sh
bash tools/showcase/film.sh
node tools/showcase/assemble.mjs --portable
```

每颗星的镜头以 30 fps 渲染 80 帧，正好占 90 BPM 的一个四拍小节。短片第 32 秒开始，每个声部对齐一颗星的镜头。登船、飞行、着陆取自本轮录屏，接近段为 2 倍速，降落段为 1.5 倍速。53.33–58.67 秒保留了上一轮 `tour` 中的结尾字幕。详见[演示与证据](../../docs/verification.md#演示与证据)。

[film.sh](film.sh) 合成并完整解码检查 1,920 帧，随后自动执行 [assemble.mjs](assemble.mjs) 打包高清版。`app/build/showcase/` 包括独立 HTML、1080p MP4、封面 JPG、32 秒试听与 82 秒《归航》的 WAV 和 MP3。中间帧位于 `app/build/showcase-work/`。运行构建清理前，先保留需要的高清文件和验收录屏。

最后一条带 `--portable` 的命令将高清影片压缩为 720p，检查总帧数，生成 `docs/showcase/B612.html`。仅改页面时，保留素材和已渲染的镜头，分别运行 `node tools/showcase/assemble.mjs` 和 `node tools/showcase/assemble.mjs --portable` 即可更新两个版本。
