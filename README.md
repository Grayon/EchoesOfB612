# B-612 信号 · Echoes of B-612

在撒哈拉母星的木栈桥登上「沙漠号」，驾驶飞船追上六颗公转中的小星球。每颗主星藏着一段旋律。集齐六段之后，回到太阳附近，让整片星海同时响起。

PICO OS 6 原生空间应用，使用 Kotlin 2.1.20、Jetpack Compose 和 PICO Spatial SDK 6.3.4。包名 `com.b612.echoes`，Android API 35，`arm64-v8a`。

| 起点 | 气泡穹顶驾驶位 | 接近 B-612 | 地表探索 |
| --- | --- | --- | --- |
| ![木栈桥和飞船](docs/design/assets/pier.jpg) | ![低位控制台与太阳](docs/design/assets/cockpit.jpg) | ![目标锁定与制动](docs/design/assets/brake.jpg) | ![玻璃罩里的玫瑰](docs/design/assets/rose.jpg) |

以上画面取自 PICO Emulator。[查看验收记录](docs/verification.md) · [浏览空间界面和画册](docs/design/README.md) · [查看规格与里程碑](docs/specs/05_milestones_and_verification.md)

用浏览器打开[离线 Showcase](docs/showcase/B612.html)，点「沙漠号」拖动起落架，切换整船和减震筒特写。点「播放短片」回看 64 秒航程。「星球电台」支持单轨独奏、逐轨加入和 82 秒的钢琴主题曲《归航》。视频、图片和音乐都在同一个文件里。[高清版制作说明](tools/showcase/README.md)

## 第一次飞行

1. 在木栈桥按 **F**，或走近船底牵引光束。底舱门打开，光束把你送到驾驶位。按住 **E** 升空，松开后飞船会继续滑行。
2. 转向一颗星球，按 **Tab** 确认锁定。细环显示目标、距表面高度和径向速度。青色表示接近，橙红表示远离，外圈箭头指示侧漂。
3. 按 **P** 让飞船校准轨道、加速、反推制动。再次按 P 或手动施加推力、转向即可接管。按住**空格**匹配目标速度，留意 OLED 提示。
4. 靠近地表后按 **L** 开启降落模式。等待船身扶正，低头从脚下圆窗看地面。用 WASD 微调位置，按住 **Q** 缓降，松开悬停。停稳后按 F 开舱下船。
5. 按住 **T** 看落点，松开闪现。按信标方向靠近地标，或回到船底光束再登船。**M** 打开按需显示的三窗，**O** 直达画册，**X** 可随时回母星泊位并保留发现记录。

## 操作对照

| 动作 | 裸手 | PICO 手柄 | 模拟器键盘 |
| --- | --- | --- | --- |
| 登船 / 下船 | 轻捏右手或选掌心指令 | 左 X | F / Enter，G 也可下船 |
| 平移与升降 | 左手在任意位置捏合并拖动，松手收推力 | 左摇杆，右扳机上升、左扳机下降 | WASD，E / Q |
| 俯仰、偏航、滚转 | 右手捏合拖动并拧腕 | 右摇杆，短按握把切换滚转，长按临时滚转 | 方向键，R 切换横轴 |
| 飞行时锁定 / 解锁 | 朝向目标，轻捏右手一次 | 按住握把，再按右摇杆 | Tab |
| 开始 / 中止自动驾驶 | 注视已锁定目标，右手在 0.4 秒内连捏两次 | 按下右摇杆 | P |
| 匹配速度 | 持续握紧左拳 | 按住右 A | 按住空格 |
| 降落模式 | 掌心「降落模式」 | 飞行中按左 X | L |
| 大灯 | 掌心「大灯」 | 按住握把，再按左摇杆 | C |
| 打开 / 收起三窗 | 翻掌后点「系统面板」打开，点中央「收起面板」关闭 | 按下左摇杆 | M |
| 地表选点闪现 | 右手捏住指向地表，松开 | 左摇杆前推选点，松开 | 按住 T，松开向前约 5 m |
| 地表平滑移动和跳跃 | 切到平滑后左手捏合拖动，上提跳跃 | 左摇杆移动，右扳机跳跃 | WASD，J 跳跃 |

左右握把都可以配合摇杆按键使用，松开组合键不会切换滚转。单独按握把时，短于 0.35 秒松开可切换滚转模式，按住满 0.35 秒可临时滚转。部分系统会将手柄 B 和 Y 作为返回键处理。应用收到这两个键时仍兼容右 B 锁定、左 Y 开灯。

在右窗「设置」中可切换选点闪现或平滑移动（**V**）、30° 分段或连续转向（**B**）。左窗可以开关 MR 透视（**Y**）。默认收起所有控制窗。掌心微菜单随左手出现，飞行中没有实体操纵杆，也无需在舱内走动。

## 收集和结局

| 主星 | 地标 | 画册信号 |
| --- | --- | --- |
| SAHARA | 母星泊位罗盘 | 启航星火 |
| B-612 | 玻璃罩玫瑰 | 玫瑰星露 |
| AST-329 | 山巅路灯 | 黄昏灯芯 |
| RING-04 | 黄铜星秤 | 星尘韵律 |
| WELL-05 | 井底水镜留声机 | 狐狸星铃 |
| RIDGE-06 | 青铜浑天仪 | 远航坐标 |

- **地表**靠近主星地标约 3.6 m 即可收录。**飞船**停稳或在距主星名义表面 35 m 内且相对公转中心或地表速度低于 5 m/s 时，可按 **H** 或点「共鸣采集」。画册可以逐页试听已收集的主旋律。
- 两个隐藏地点需要手动靠泊、下船并接近实物。它们不占主线六个名额，也不会被普通自动驾驶选中。线索分别在太阳附近和外星的本影里。
- 集齐六段后，飞入距太阳中心 215 m 以内的区域，或按 **N** / 点「星海合鸣」。六个声源环绕合奏，约 25 秒后进入自由漫游。全程保留第一人称视角。
- 常规存档保存发现、漫游解锁和舒适度设置。重启回母星栈桥。演示进度与常规存档隔离。

## 构建与安装

本机准备好 `pico-cli`、PICO Emulator、Python 3、SSH 和 rsync。远程 `devbox` 需要项目适用的 JDK、Android SDK 35、Build Tools 35.0.0 和可访问的依赖仓库。远端从 `ANDROID_HOME` 或 `$HOME/android-sdk` 读取 SDK。

```bash
# 在仓库根目录执行。先在 devbox 测试和构建，再用本机 pico-cli 安装、启动并等待场景就绪
./tools/devbox.sh run

# 同一条流程，直接从栈桥演示登船、飞行、着陆、下船与返回
./tools/devbox.sh run journey

# 仅远端测试、构建、校验和取回产物
./tools/devbox.sh build
./tools/devbox.sh release

# 直接安装已取回的测试签名 Release，或重新启动已安装的应用
./tools/emulator.sh release
./tools/emulator.sh launch landing

# 对已取回的测试签名 Release 运行自动验收
./tools/emulator.sh verify
```

本机不运行 Android Gradle。脚本在远端独立目录执行 `testDebugUnitTest assembleDebug`，Release 还会执行 `assembleRelease`。取回后逐项核对本次 APK 和 JUnit XML 的 SHA-256。可用 `B612_DEVBOX` 指定 SSH 主机，`B612_AVD` 指定模拟器（默认 `Pico_Emulator_6_3`），`B612_DEVICE` 固定序列号。脚本核对 AVD 与启动状态，安装使用覆盖模式，不清除存档。

| 本地产物 | 用途 |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | 调试 |
| `app/build/outputs/apk/release/app-release-local.apk` | 使用 devbox 测试密钥签名的 Release，供模拟器安装 |
| `app/build/outputs/apk/release/app-release-unsigned.apk` | 未签名 Release，正式分发前需发行方签名 |
| `app/build/test-results/testDebugUnitTest/` | 本次报告清单 `results.sha256` 和 JUnit XML |

### 演示与排障

自动验收先比对模拟器已安装 APK 与本地文件的 SHA-256，再依次运行 `journey` 和 `finale`。[验收脚本](tools/verify_demo.py)按顺序核查登船、三阶段飞行、速度匹配、着陆、两次地表闪现和回船，以及预置六段信号后的 25 秒合奏。通过后会重启常规游戏。每次运行的日志和校验值单独保存在 `app/build/validation-flight.*` 目录。全程无需按键，演示期间手动接管可能中断验收。

若有多个模拟器，先用下方 `emulator status` 核对目标。以 `Pico_Emulator_6_3` 在 `emulator-5554` 上运行为例，可执行 `B612_DEVICE=emulator-5554 ./tools/emulator.sh verify`。脚本在设备与 AVD 名称不符时停止。

`./tools/emulator.sh launch <模式>` 会重启本应用。省略模式即进入常规游戏。脚本也支持用 `debug` 或 `release` 代替 `launch`，先安装对应 APK。

| 模式 | 起点 |
| --- | --- |
| `journey` / `reel` | 用实时物理和普通控制输入飞向玫瑰星。前者自动开始，后者等待 F。手动操作可接管 |
| `boarding` / `cockpit` / `tour` | 牵引途中（按 F 继续）或母星驾驶位 |
| `autopilot` / `landing` | 带侧漂的自动驾驶起点或玫瑰星降落辅助 |
| `rose`、`twilight`、`ring`、`well`、`ridge` | 对应星球的接近视角 |
| `station` / `sun_station` / `berth` / `shadow` | 太阳站外景、靠泊点或暗影星 |
| `finale` | 六段已齐的近太阳演示 |

进入演示后，数字 **1–6** 按上表主星顺序传送，**7 / 8** 前往两个隐藏地点，**0** 结束演示。常规游戏可以从右窗设置进入演示，退出时回到进入前的状态。

PICO 模拟器默认启用键盘输入并保留头部跟踪。若模拟器具备手部或控制器跟踪能力，可在启动 Activity 时传入布尔参数 `-ez keyboard_only false` 来启用对应的跟踪服务。头显默认启用这些服务。

```bash
pico-cli emulator list --format json
pico-cli emulator status --adb-device emulator-5554 --format json
# 确认上一步的 AVD 和序列号，按实际设备替换
pico-cli app logcat --device emulator-5554 --package com.b612.echoes --lines 250
```

### 缺少 PICO 插件指引时

[AGENTS.md](AGENTS.md) 会引用项目根目录的 `PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md`。这份指引和配套的本地技能由 PICO CLI 配置项目时生成，受 [Git 忽略规则](.gitignore) 管理。新检出的工作区可能只有引用。可在根目录检查并重新配置本机的 Codex 集成。

```bash
git check-ignore -v PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md
pico-cli project configure --platform spatial --project "$PWD" --agent-tool codex --yes --format json
test -s PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md && test -d .agents/skills/spatial-sdk-guideline
```

## 资产与声音

模型以[参考图库](docs/references/ASSETS_MANIFEST.md)和[美术规格](docs/specs/06_art_and_modeling_prompt.md)为准。脚本导出 GLB 后在干净场景重新导入，用 Cycles 输出校验图。飞船有十三个检查机位，每个天体至少有全景和近景。校验图保存在 `app/build/lookdev/`。重建天体后务必同步更新碰撞高度图，单元测试会检查来源哈希。

```bash
# 本机 macOS，使用 Blender 随附的 Python
BLENDER=/Applications/Blender.app/Contents/MacOS/Blender
"$BLENDER" -b --python-exit-code 1 --python tools/ship/build.py
for body in planet_home planet_rose planet_twilight planet_ring planet_well planet_ridge station_sun planet_shadow
do
  "$BLENDER" -b --python-exit-code 1 --python "tools/worlds/$body.py" || exit 1
done
"$BLENDER" -b --python-exit-code 1 --python tools/worlds/surface_atlas.py
python3 tools/generate_stems.py
python3 tools/preview_symphony.py
```

只复查现有 GLB 时，在飞船或天体脚本命令后追加 `-- --review`。试做天体时可给单次 Blender 命令设置 `B612_WORLD_LOOKDEV_ONLY=1`，模型和检查图将写入 `app/build/lookdev/staging/`，保留游戏内的原文件。

「沙漠号」的船腹由弧形金属带、内凹接缝和局部黄铜包边组成。四组起落架各有一只滑橇和一根带弹簧的套筒。落地时安装座到滑橇轴心的垂直距离从 2.95 m 缩短至 1.43 m，离地 7–22 m 期间逐步沿斜轴收入船腹，巡航时垂直间距为 0.172 m。脚下的透明圆窗、眼点、登船光束和 −4.20 m 的着地面保持原位。[模拟器改造前后对比](docs/verification/gear-before-after.jpg) · [检查机位](docs/verification/optics-contact.jpg) · [起落架模型](tools/ship/gear.py) · [运动参数](app/src/main/java/com/b612/echoes/physics/SaharaRig.kt)

[六声部乐谱与音色](tools/music/README.md)包含八音盒旋律、弦乐、口琴、竖琴、木吉他与大提琴。生成器需要 NumPy，可自动使用本机 Blender 随附的 Python。只重建音乐时运行 `python3 tools/generate_stems.py --music-only`。

六条分轨均为 90 BPM、16 秒、44.1 kHz 单声道 PCM。运行时持续播放，通过方向、距离、收集和试听状态调整各声源音量。另有三个环境声源和七个短音效或机械循环。`preview_symphony.py` 会把六声部按合奏位置离线混成立体声，输出到 `app/build/validation/b612-symphony-stereo.wav`，可戴耳机试听。头显内的方向感和跟踪延迟需另行实测。
