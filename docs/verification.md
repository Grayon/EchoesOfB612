# 《B-612 信号》验收记录

2026-12-18 · PICO OS 6 · Spatial SDK 6.3.4 · `com.b612.echoes` 1.0 (1)

## 验收范围

在远程 devbox 完成 Android 构建、JUnit 和签名校验。在本机用 Blender 5.3.1 复查资产，用 `pico-cli` 1.0.0 向 `Pico_Emulator_6_3` 安装测试签名的 Release。画面与输入检查覆盖模拟器键盘。裸手、控制器和空间声音的真实感受仍需使用头显确认。

| 阶段 | 已核对的行为 |
| --- | --- |
| 1　惯性驾驶 | 从母星木栈桥进入驾驶位、点火、脱离地表、松手滑行，确认穹顶前部视野、低位推力指示和喷口反馈 |
| 2　导航 | 目标选择和锁定、校准、加速、反推、按住匹配速度、打断及展开和收起面板。隐藏目标只能手动靠泊 |
| 3　地表 | 辅助扶正、缓降、着陆、开门离船、选点闪现、切换平滑移动，重新进入牵引光束并回座 |
| 4　信号 | 六段主旋律、信号画册、两处额外地标、透视切换、星海合鸣和自由漫游。演示结束后确认常规进度恢复 |

## 远端构建与单元测试

`./tools/devbox.sh release` 在独立远程目录执行 `testDebugUnitTest assembleDebug assembleRelease`。保留未签名产物后，再以 `-Pb612.localRelease=true` 打包供本机安装的 Release。两份 Release 均经 `zipalign -c 4` 检查。测试签名 Release 与 Debug 通过 `apksigner verify`。本机取回后比对三份 APK 和六份 JUnit 报告的 SHA-256。

| 测试类 | 通过 | 重点 |
| --- | ---: | --- |
| [ShipPhysicsAndAutopilotTest](../app/src/test/java/com/b612/echoes/ShipPhysicsAndAutopilotTest.kt) | 20 | SOI、惯性、推力、锁定、相对速度与三段导航 |
| [FlightInputTest](../app/src/test/java/com/b612/echoes/FlightInputTest.kt) | 9 | 手势锚点、跟踪丢失、握把短按、长按、摇杆组合与按键释放 |
| [SurfaceLocomotionAndAudioTest](../app/src/test/java/com/b612/echoes/SurfaceLocomotionAndAudioTest.kt) | 17 | 真实高度图、八处地标、起降、球面移动、方向增益、音频时钟、接缝与混音余量、不同更新频率下的连续航程 |
| [SignalsTest](../app/src/test/java/com/b612/echoes/SignalsTest.kt) | 6 | 采集条件、彩蛋、进度隔离与合奏退出 |
| [PilotGuidanceTest](../app/src/test/java/com/b612/echoes/PilotGuidanceTest.kt) | 4 | 提示和当前可用命令同步，超出范围或过渡中禁用对应操作 |
| [SaharaRigTest](../app/src/test/java/com/b612/echoes/SaharaRigTest.kt) | 3 | 四组伸缩机构的命名、收起时的轴心位置、触地与离地行程 |
| **合计** | **59** | **0 跳过，0 失败，0 错误** |

本轮结果可用下表核对。重新构建可能因时间戳或签名环境变化产生不同摘要。

| APK | SHA-256 |
| --- | --- |
| `app-debug.apk` | `8cf62d2eaa02f78e5128977b815a404893dd5d6ef845502c27e9b185d6688468` |
| `app-release-local.apk` | `ed9fa93ec47572fdb9f28538499cc9f1dfbd329f381fc580a59f8700ef4396de` |
| `app-release-unsigned.apk` | `7bf4ce122179c043d414a859c854d02133b1312954ec8876e1aad412ba3e184c` |

三份 APK 解包后，9 个 GLB 和 1 份高度图均与源文件逐字节一致。Release 会缩短资源名，因此对 16 个 WAV 比较 SHA-256 和各摘要的出现次数，三份包均匹配。模拟器安装的 `base.apk` 与 `app-release-local.apk` 摘要一致。这个包使用 devbox 的测试密钥，正式发布需要使用发行密钥签名。

## 模拟器复测

| 环节 | 复测结果 |
| --- | --- |
| `./tools/emulator.sh verify` · `journey` | 飞船、8 个天体和 9 个空间音源均已加载。自动驾驶在玫瑰星地表上方 22.38 m 完成相对速度匹配，读数为 0.00 m/s。降落接触速度 3.80 m/s。离船后两次闪现，第 45.0 秒回到驾驶位。 |
| `verify` · `finale` | 预置 6/6 段信号，9 个音源在同一帧启动。合奏至自由漫游相隔 24.925 秒，随后重启常规游戏，确认 `demoMode=null`。 |
| 上一轮 `tour` 演示 | 用演示键 1–6 分别抵达六颗主星并按 H 采集，按 O 查看[六段信号画册](verification/accepted-album-preview.jpg)。收起画册，返回母星附近按 N，模拟时间从 15.33 秒到 40.33 秒播放合奏，随后进入自由漫游。 |
| 上一轮退出和冷启动 | 按 0 后日志记录 `demo=false` 和 `0/6`。再运行 `./tools/emulator.sh launch`，确认 `demoMode=null`，回到母星栈桥。 |

新版 Release 在录屏前的自动验收中，合奏阶段每次采样都显示 6/6 声部在播放。启动后和进入下一轮循环时，解码器分别报告过 164 ms 和 222 ms 的瞬时游标差，后续读数回落到 5 ms 和 7 ms。三份 APK 均包含同一套六轨 PCM，单轨 705,600 帧。时钟使用最近三次相位差的中位数来抑制孤立读数。游标只能反映解码器报告的时间，实际输出的同步程度仍需在头显上听测。

检查本轮应用进程的 Logcat，未发现崩溃、ANR、模型切线错误或控制器启动失败。模拟器仍有系统组件与编解码器诊断信息。PICO 性能工具在模拟器上返回 `SKIPPED`，没有采集应用和系统 FPS。真机待核对手势与手柄组合键、头部转动时的声源定位、眩晕舒适度和持续帧率。

### 重跑自动验收

执行 `./tools/emulator.sh verify` 会安装测试签名 Release，核对摘要，再运行 `journey` 和 `finale`。前者包含降落和回船，后者直接提供六段信号，单独检验合奏。这条命令不覆盖上表中逐个收集和手动退出的步骤。多个模拟器同时运行时请按 [README](../README.md) 指定设备。

[日志检查程序](../tools/verify_demo.py)逐条检查飞行事件的先后顺序。结局在首帧可能先触发剧情，再启动音源，因此分别检查这两项。剧情日志在帧末写入，单帧最多推进 0.1 秒，两个事件的时间戳之差允许在 24.9 至 25.1 秒之间。使用实测日志构造了 12 个飞行异常样例和 4 个结局异常样例，均被拒绝。其中包括不完整的二次启动、缺失反推、着陆超速、第二次闪现缺失、音轨不足和提前结束。

### 演示与证据

[新版栈桥](verification/accepted-pier-preview.jpg)与[改造前后对照](verification/gear-before-after.jpg)取自 PICO Emulator。左右两帧均从各版本的默认栈桥起点观察。为容纳更大的船体，起点后退了 0.84 m 并右移 0.23 m。图中比例不能直接当作尺寸，实际数值以 GLB 安装座和轴心的坐标为准。

[64 秒短片分镜](verification/b612-journey-final-check.jpg)可在[离线 Showcase](showcase/B612.html)播放。2.67–26.67 秒的登船、起飞、接近、降落和地表移动来自本轮测试签名 Release 的两次录屏。接近和降落分别为 2 倍速和 1.5 倍速。53.33–58.67 秒的合奏字幕沿用上一轮 `tour` 片段。封面、玫瑰和星球转场使用模型渲染，隐藏地点与部分章节静帧取自此前的模拟器验收。游戏分轨和音效在后期混成立体声。原片见本机 `app/build/validation/` 中的 `b612-boarding.mp4`、`b612-landing.mp4` 和 `b612-journey-final.mp4`。

两版短片均完整解码为 1,920 帧，1080p 和 720p 版的 AAC 数据一致。离线播放器内嵌的六条音轨分别解码出 705,600 个采样点。重新渲染的六条 PCM 逐字节匹配游戏资源。对齐后以 0.62 倍相加，六轨的单声道峰值为 −5.28 dBFS。逐采样分别累加正值与负值，任意 0–1 增益组合的峰值上界为 −5.08 dBFS。此项只覆盖六轨音乐，未计入机舱音效或设备的空间滤波。

两份 HTML 各自内嵌 34 张收放图，逐帧比对与渲染导出的 WebP 一致。在浏览器中把起落架拖至行程中点，切换整船和特写均显示 0.80 m。确认切换独奏和合奏时进度继续、打开《归航》时分轨暂停、乐段按钮可定位到对应位置，并复查了 320 和 393 像素宽的封面。

《归航》为 82 秒立体声独立编曲。WAV 母带为 −16.0 LUFS、6.3 LU 响度范围、−2.4 dBTP 真峰值，左右声道取平均后的 RMS 下降约 0.20 dB。游戏中的六轨仍然各自循环 16 秒。

## 模型检查

使用 [Blender 生成脚本](../tools/worlds/common.py) 检查最终交付文件。飞船和 8 个天体共 72 个材质，所有网格均有 UV、切线和法线。每种材质内嵌底色、切线空间法线和共用的 AO / 粗糙度 / 金属度贴图，法线和 ORM 均为 PNG。带自发光的材质另有发光贴图。导出后重新载入 GLB，分机位用 Cycles 出图检查。

| 模型 | 三角形数 | 材质数 | 图像数 |
| --- | ---: | ---: | ---: |
| Sahara | 79,679 | 5 | 7 |
| PlanetHome | 34,004 | 8 | 25 |
| PlanetRose | 37,969 | 8 | 27 |
| PlanetTwilight | 32,202 | 8 | 26 |
| PlanetRing | 35,390 | 8 | 25 |
| PlanetWell | 39,413 | 10 | 34 |
| PlanetRidge | 37,688 | 8 | 26 |
| StationSun | 25,525 | 8 | 24 |
| PlanetShadow | 32,053 | 9 | 29 |

检查图包括[飞船十三个视角与一帧模拟器对照](verification/optics-contact.jpg)、[母星、玫瑰星和黄昏星](verification/art-check-inner.jpg)、[环星、井星和山脊星](verification/art-check-outer.jpg)与[两处隐藏地点](verification/art-check-secrets.jpg)。飞船最后一行分别是栈桥渲染和模拟器截图。主星每行依次是球体参考、球体渲染、地表参考和地表渲染。隐藏地点每行依次是参考、全景和近景。母星、井星和太阳站已修复退化切线或 UV，重新导出并复查了全部模型。

- 飞船的四条滑橇与停机坪甲板位于 glTF 高度 −4.20 m。驾驶台开口采样为 97.062%，圆舱口净半径约 0.401 m。登船路径最小净空半径为 0.161 m，座椅收放通过 41 个位置检查。四套油气减震筒和滑橇各自沿斜轴平移，每条腿取 17 个位置检查套筒重叠、轴向行程与舱口净空。[整船与减震筒特写](verification/rig-travel.jpg)从左到右分别为落地、行程中点和巡航。轴心和安装座的垂直间距分别为 1.43 m、0.8008 m 和 0.1716 m。这是模型几何检查，实际头显视野还取决于佩戴位置。
- [碰撞高度图](../tools/worlds/surface_atlas.py) 从七颗可步行天体的网格采样，共 518,784 个半径。最后一轮贴图更新前后逐点一致，已更新 GLB 来源哈希。栈桥和太阳站甲板使用独立解析边界。高度图不表达所有悬垂面，树枝、装饰物和碎石未逐件建立碰撞体。
- [空间界面](design/README.md) 的 12 个预览状态通过独立复核，离线浏览器另完成 25 项交互检查。实际运行画面可对照[三窗](design/assets/album.jpg)、[透视背景](design/assets/mixed.jpg)、[井底](design/assets/well.jpg)、[太阳站](design/assets/station.jpg)和[暗影星](design/assets/shadow.jpg)。
