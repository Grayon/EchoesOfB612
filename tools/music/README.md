# 《B-612 信号》六声部配乐

在仓库根目录运行 `python3 tools/generate_stems.py`，会离线重建六条音乐和原有的十条游戏音效、环境声。只改配乐时用 `python3 tools/generate_stems.py --music-only`。需要 NumPy，脚本会优先用当前 Python，也支持 `BLENDER_PYTHON` 和 macOS 上 Blender 随附的 Python。合成时不需要联网。

## 一起演奏

[乐谱](score.py)以四分音符为一拍。六小节共 24 拍，90 BPM，每拍 29,400 个采样点。单轨恰好 705,600 个采样点，按 44,100 Hz、16 位单声道 PCM 输出。所有声部共享时间线，玩家改变的是声源增益。听一颗星时，另外五颗仍在同步向前走。

| 声部 | 乐器和听点 |
| --- | --- |
| 玫瑰星 | 八音盒的 E5、G5、A5 在第五小节扩展到 C6。金属琴片的敲击声叠着钟琴和低八度钢琴。 |
| 撒哈拉母星 | 两个中提琴声部和小提琴交替换弓，和弦的内声部跨小节延续。 |
| 点灯人星 | 一对音高微差的合成簧片，起音有气流和轻微滑音，在旋律空隙里应答。 |
| 碎星环 | 竖琴分散和弦。第四小节末的上行扫弦引出第二次主题。 |
| 麦田星 | 尼龙弦吉他按指板位置模拟泛音、琴体共鸣和制音，拇指低音和高音错开。 |
| 苍蓝星 | 大提琴在 F、G、E、A、F、G 的低音骨架之间加入短过渡音。 |

[演奏](players.py)保留固定种子的触键、起弓和呼吸差异。[混音](render.py)把越过小节的音符、提前进入的弱起和混响放回同一条环形时间线。末尾不做全轨淡出，切回开头时仍能听见上一个音的尾韵。各声部独立均衡和定级，六轨合起来为推进器、舱门和环境声预留空间。

`python3 tools/preview_symphony.py` 生成按游戏方位排列的 16 秒耳机参考。展示用的[立体声版](../showcase/mix.py)另设声像、共用房间和母带响度。游戏依然由 PICO 的六个空间声源分别定位。

## 《归航》演奏版

[演奏版乐谱](../showcase/album.py)沿用六颗星的音色，把开头 E–G–A 的动机发展成三十小节，另留两秒尾响。前六小节由钢琴引入。第七小节八音盒与尼龙弦吉他加入。第十三小节移入 Dm9，口琴接过旋律，竖琴和弦乐跟进。第十九小节带回游戏里的六条分轨，钢琴铺上分解和弦。最后六小节把旋律交还给钢琴，在 C6/9 上收束。

同一分轨跨越小节线时保持原有弓弦声，换谱时用下一段的弱起交叠。六个声部和钢琴共用一次立体声房间混响发送，保留不同的直达声位置。[母带脚本](../showcase/master.py)用双声道联动压缩、响度和真峰值检测输出 44.1 kHz WAV。[生成及试听方法](../showcase/README.md)。

## 采样来源

乐谱和编排见本目录源文件。弦乐、竖琴、钟琴和钢琴演奏使用 [Versilian Studios Chamber Orchestra 2 Community Edition](https://versilian-studios.com/vsco-community/) 中的 29 个独立录音，来源固定在 [VSCO 2 CE 4403009](https://github.com/sgossner/VSCO-2-CE/tree/440300901dfe9275fd84e0b7763af1f8443ae62e)。随附[上游 CC0 1.0 原文](VSCO-2-CE-LICENSE.txt)。

[`sources.tsv`](sources.tsv) 记录每个原文件的相对路径、裁切起点、保留时长和实际 MIDI 音高。[`prepare_bank.py`](prepare_bank.py) 将选中录音转成 24 kHz 单声道 PCM，保留约 4.5 MiB 的离线乐器库。只有重做单音库时才需要 FFmpeg 和对应上游文件。运行 `python3 tools/music/prepare_bank.py <VSCO-2-CE目录>`，可通过 `FFMPEG` 指定命令。APK 只包含渲染完成的 WAV 分轨。
