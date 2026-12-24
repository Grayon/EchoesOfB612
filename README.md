<div align="center">

<img src="docs/showcase/media/icon.jpg" width="104" alt="B-612 信号 · Echoes of B-612 图标" />

# B-612 信号 · Echoes of B-612

**登全景飞船，赴六星之约，听整片星海为你合奏。**  
*Board a 360° panoramic ship, visit six miniature worlds, and wake a spatial symphony — built natively for PICO OS 6.*

[![Live Website · GitHub Pages](https://img.shields.io/badge/Live_Site-Echoes_of_B--612_Online-E8B87D?style=for-the-badge&logo=githubpages&logoColor=160E08)](https://grayon.github.io/EchoesOfB612/)

![PICO Space Program 2026](https://img.shields.io/badge/PICO_Space_Program-2026-F59E0B)
![PICO Spatial SDK 6.3.4](https://img.shields.io/badge/PICO_Spatial_SDK-6.3.4-0EA5E9)
![Kotlin 2.1.20](https://img.shields.io/badge/Kotlin-2.1.20-7F52FF)
![Android API 35](https://img.shields.io/badge/Android-API_35_(arm64--v8a)-3DDC84)
![Unit Tests: 195 Passing](https://img.shields.io/badge/JUnit_Tests-195_Passing-10B981)
![License: MIT](https://img.shields.io/badge/License-MIT-22C55E)

[**🌐 在线交互式展厅 & 深空调频台**](https://grayon.github.io/EchoesOfB612/) · [演示视频](#demo) · [精选视觉与实机画面](#screenshots) · [第一次飞行](#first-flight) · [星球与结局](#worlds) · [构建运行](#build) · [架构与二次开发](#architecture) · [验收记录](docs/verification.md)

<br />

![B-612 信号主视觉：全景气泡飞船「沙漠号」航行于炽热巨阳与微缩星球之间](docs/showcase/media/cover.jpg)

</div>

> **夜晚，当你仰望星空，既然我住在其中一颗上，对你来说，就好像所有的星星都在笑。**

《B-612 信号（Echoes of B-612）》是 **PICO Space Program 2026** 参赛开源作品，一款原生运行于 PICO OS 6 的空间计算星际探索游戏。在金黄的撒哈拉母星木栈桥旁，走入船底金色牵引光束，直入 360° 无遮挡气泡穹顶飞船「沙漠号」。点火起飞直面炽热巨阳，以纯牛顿 6DoF 惯性穿梭于公转中的六颗小王子风格写实微缩星球与两处隐藏秘境，循着 3D 空间旋律着陆漫步，最终唤醒整片星海的浪漫合奏。

### 核心亮点 · Highlights

- **纯牛顿 6DoF 惯性飞行 + VR 舒适着陆**：告别轨道播片，亲历失重滑行与反推制动；望向目标即可锁定，开启「对齐—加速—反推制动」三阶段物理自动驾驶与按住匹配速度；降落时保持纯第一人称不切视角，低头透过脚下圆形透明观察窗稳稳着陆。
- **全景气泡穹顶飞船「沙漠号」**：铆接氧化铜铁机身、无框透明玻璃穹顶、腰部以下低矮 OLED 控制台与 3D 六向推力十字架、四组带油气减震筒的伸缩滑橇起落架，舱内无遮挡、无实体操纵杆、无冗余走廊步行。
- **PICO OS 6 原生空间手势 + 双模 3D 悬浮六向推力球 + 正前方坐姿操控栏**：对齐 PICO Spatial SDK `6.3.4` 官方 `detectSpatialTapGesture` / `detectSpatialDragGesture`（眼手注视捏合 `GazePinch`、手部射线 `RayBasedPinch`、近场直捏 `DirectPinch`）与硬件融合 `HandPinch`：正前方偏下常驻快捷操控栏（一键左转/前进/右转/登船、垂直起飞/锁定/巡航/刹停/校准坐姿/开舱下船），**左手自然握拳向上提起飞升降、前后推拉加减速**，**右手自然握拳上下俯仰、左右转向**，或通过**视线/伸手直接拖动右侧 3D 悬浮六向推力球**全向 6 轴飞行；搭配正中 **3D 半透明线框手势动画分阶段教学**，完整兼容 PICO 双手柄与模拟器键盘。
- **6 颗写实 PBR 微缩星球 + 2 处隐藏彩蛋**：撒哈拉母星、B-612 玫瑰星、329 号点灯人星、328 号碎星环、麦田深井星、330 号苍蓝观测星，以及需手动靠泊探索的极近轨《第 44 次日落太阳站》与外星本影《B-613 暗影星》。
- **六声部同相位 3D 空间星海合鸣**：90 BPM / 16 秒等长同相 6 轨原生空间音频（八音盒、弦乐、口琴、竖琴、尼龙吉他、大提琴）持续同步演奏，随朝向对齐与距离自然浮现；集齐六段信号回到日冕附近即可触发 25 秒环绕合奏终章。
- **一键 MR 透视 & 100% 离线开源管线**：支持在左翼面板一键切换混合现实透视，让太阳系悬浮于真实客厅；无任何云端 API Key 或联网依赖，全套 Blender 写实 PBR 建模脚本、碰撞高度图烘焙与多轨音频合成管线均随仓库完整开源。

---

<a id="demo"></a>

## 🎬 演示视频 · 56s Video Demo

<div align="center">

[![B-612 信号 56 秒宣传片动图预览（点击观看或下载 2K 完整有声版）](docs/showcase/media/demo_preview.gif)](https://github.com/Grayon/EchoesOfB612/releases/download/v1.0.0/EchoesOfB612_Demo_56s_2K.mp4)

**▶ [观看 / 下载 56 秒 2560×1440 2K 完整演示视频（含六声部立体声混音 · MP4）](https://github.com/Grayon/EchoesOfB612/releases/download/v1.0.0/EchoesOfB612_Demo_56s_2K.mp4)**  
*（上方为 56 秒宣传片压缩动图预览，点击动图或链接可直达 GitHub Release `v1.0.0` 中的 2K 原版有声视频）*

</div>

> **交互式离线展厅**：你也可以用浏览器直接打开仓库内置的单文件 [离线 Showcase（`docs/showcase/B612.html`）](docs/showcase/B612.html)，交互拖动「沙漠号」起落架伸缩行程、播放 64 秒航程短片，并在「星球电台」中独奏或逐轨叠加六颗星的旋律与 82 秒钢琴主题曲《归航》（[制作说明](tools/showcase/README.md)）。

---

<a id="screenshots"></a>

## 📸 精选视觉与实机画面 · Gallery & Screenshots

### 沉浸体验视觉 · Key Visuals

| 撒哈拉启航 · Board *The Desert* | 自由漫游 · Explore the Miniature Solar System |
| :---: | :---: |
| ![撒哈拉母星木栈桥与金色牵引光束](docs/showcase/media/plate_01_sahara.jpg) | ![全景气泡座舱飞越太阳与六颗公转微缩星球](docs/showcase/media/plate_02_solar_system.jpg) |
| **金色牵引光束一键登船**：从撒哈拉木栈桥直入驾驶位，点火升空直面沸腾巨阳 | **360° 全景无遮挡驾驶**：纯牛顿 6DoF 惯性、青色目标锁定环与三阶段物理巡航 |

| 星球漫步 · Walk on B-612 | 星海合鸣与秘境 · The 44th Sunset |
| :---: | :---: |
| ![B-612 玫瑰星地表玻璃罩红玫瑰与猴面包树拱门](docs/showcase/media/plate_03_b612_surface.jpg) | ![极近轨第 44 次日落太阳站与巨型太阳日冕](docs/showcase/media/plate_04_sunset_station.jpg) |
| **亲脚踏上微缩童话地表**：开舱下船闪现或平滑漫步，走近玻璃罩红玫瑰收录八音盒旋律 | **星海合奏与隐藏彩蛋**：探访日冕边缘的《第 44 次日落站》与暗影星《B-613》 |

<div align="center">

![一键开启 MR 混合现实透视，将太阳系搬进真实客厅](docs/showcase/media/plate_05_mr_livingroom.jpg)

**混合现实（MR）透视模式 · Mixed Reality Living Room**：在左翼主控面板一键切换透视，让炽热巨阳与公转星球融入你身边的真实房间。

</div>

### PICO OS 6 模拟器实机截图 · Emulator Captures

以下画面均直接采集自 PICO OS 6 模拟器（`Pico_Emulator_6_3`）：

| 母星木栈桥起点 | 气泡穹顶驾驶位 | 目标锁定与反推制动 | B-612 玫瑰星地表 |
| :---: | :---: | :---: | :---: |
| ![木栈桥和飞船](docs/design/assets/pier.jpg) | ![低位控制台与太阳](docs/design/assets/cockpit.jpg) | ![目标锁定与制动](docs/design/assets/brake.jpg) | ![玻璃罩里的玫瑰](docs/design/assets/rose.jpg) |

| 第 44 次日落太阳站 | B-613 暗影星彩蛋 | MR 透视实机画面 | 按需展开三窗与信号画册 |
| :---: | :---: | :---: | :---: |
| ![太阳站实机](docs/design/assets/station.jpg) | ![暗影星实机](docs/design/assets/shadow.jpg) | ![透视模式实机](docs/design/assets/mixed.jpg) | ![信号画册实机](docs/design/assets/album.jpg) |

<details>
<summary>🔍 展开查看 Blender PBR 模型 LookDev 复检图与自动化通关验证实证</summary>

<br />

| 「沙漠号」13 机位复检 + 实机对照 | 起落架油气减震改造前后对照 |
| :---: | :---: |
| ![飞船 13 机位复检](docs/verification/optics-contact.jpg) | ![起落架改造前后对比](docs/verification/gear-before-after.jpg) |

| 内环三星 PBR 球景/地表复检 | 外环三星 PBR 球景/地表复检 |
| :---: | :---: |
| ![内环三星复检](docs/verification/art-check-inner.jpg) | ![外环三星复检](docs/verification/art-check-outer.jpg) |

| 两处隐藏彩蛋天体复检 | 64 秒全流程自动化航程分镜验证 |
| :---: | :---: |
| ![隐藏天体复检](docs/verification/art-check-secrets.jpg) | ![全航程分镜验证](docs/verification/b612-journey-final-check.jpg) |

完整测试与 LookDev 验收数据详见 [验收记录 (`docs/verification.md`)](docs/verification.md) · [空间界面设计稿 (`docs/design/README.md`)](docs/design/README.md)。

</details>

---

<a id="first-flight"></a>

## 🚀 第一次飞行与操作 · First Flight & Controls

### 5 步上手流程

1. **牵引光束登船与垂直起飞**：出生在第三轨道撒哈拉母星木栈桥（完整 154 秒昼夜东升西落），点正前方快捷栏 **「✦ 乘光束登船」**（或轻点船底光束 / 按 **F**）直入驾驶位。**左手握拳向上提**（或点「▲ 垂直起飞」/ 向上拖动右侧悬浮六向球 / 按住 **E**）即可垂直升空，松手惯性滑行。
2. **直点星球或一键选星锁定目标**：直接注视/射线轻点天上任意主星，或点正前方快捷栏 **「选星球」** 在 6 星快选条中一键锁定（即使星球在身后也能直接锁定），极细青色锁环与距离标签立即点亮。
3. **三阶段柔和自动巡航与一键刹停稳姿**：锁定后点亮金色 **「自动巡航」**（或按 **P**）即以 VR 防晕柔和角速度自动对准并平滑飞抵目的地；双手放低休息不误触飞行且彻底禁用裸手滚转，任何时候点 **「刹停稳姿」** 立即停转并匹配目标速度。
4. **脚下圆窗 VR 舒适着陆**：接近星球表面后点 **「降落」**（或按 **L**），飞船自动水平扶正；低头透过脚下圆形透明观察窗观察地形，向下压右侧悬浮六向球（或左手握拳下压 / 按住 **Q**）缓降、松手即悬停。停稳后点 **「开舱下船」**（或按 **F**）探索地表。
5. **免转体坐姿地表探索**：正前方快捷栏随时提供 **「⟲ 左转 / ▲ 前进 / 右转 ⟳ / ✦ 乘光束登船（或 ↩ 回船登船）」**，也可用左手握拳前后推拉行走、右手握拳左右拨动转向（无需转动座椅或身体），靠近地标即可收录旋律。

### 裸手 / PICO 手柄 / 模拟器键盘对照

教学分为两套独立阶段，与 **3D 半透明线框手势动画**及**正前方快捷操控栏**统一置于视野正前方偏下（`x = 0`，直视点「校准坐姿」即按当前面朝方向与高度精准对齐，无任何侧向偏航漂移；侧窗「设置」校准自带 `1.2s` 回正倒计时）：徒步时仅展示**《陆地移动与登船教学》**；入座驾驶舱后自动切换为**《飞船驾驶操作教学》**（`1 飞行` / `2 巡航` / `3 降落`），右侧空间完整留给支持**眼手注视拖拽 + 射线拖拽 + 实体手近场抓握**的 **3D 悬浮六向推力球**。

| 动作 | PICO 裸手 & 眼手空间交互 | PICO 手柄 | 模拟器键盘 |
| :--- | :--- | :--- | :--- |
| **登船 / 开舱下船** | 点正前方快捷栏「乘光束登船 / 回船登船」或「开舱下船」（零误触下船） | 左 `X` | `F` / `Enter`（`G` 也可下船） |
| **垂直起飞与升降 + 前后油门** | 抬至胸前左手自然握拳（放低休息不误触）：**上提柔和起飞/上升、下压下降、前推加速、后拉减速** | 左摇杆前后，右扳机上升 / 左扳机下降 | `W` / `S`，`E` / `Q` |
| **全向 6DoF 悬浮六向推力球** | 点「悬浮六向球」浮出右侧，**视线注视/射线或伸手抓住中心金球**向任意 6 轴柔和拖动 | 左摇杆平移，右扳机上升 / 左扳机下降 | `W A S D`，`E` / `Q` |
| **俯仰、偏航（防晕零滚转）** | 抬至胸前右手自然握拳轻移：**左右转向、上下俯仰（峰值约 20°/s，零裸手滚转，松手即停）** | 右摇杆，短按握把切滚转 / 长按临时滚转 | 方向键，`R` 切换横轴 |
| **飞行时锁定 / 切换星球** | **直接点击天上任意星球**，或点正前方常亮 **「选星球 / 换星球」** 6 星快选条一键锁定 | 按住握把 + 按下右摇杆 | `Tab` |
| **启动 / 中止自动驾驶** | 锁定后点正前方金色 **「自动巡航 / 停巡航」**（自动柔和转向并平滑飞抵） | 按下右摇杆 | `P` |
| **一键刹停稳姿（停转+定速）** | 点正前方珊瑚色 **「刹停稳姿」** 立刻消除全部自转并匹配轨道速度 | 按住右 `A` | 按住 `Space` |
| **降落辅助模式** | 接近地表时点正前方快捷栏「降落」（下压悬浮球或左拳下压缓降） | 飞行中按左 `X` | `L` |
| **坐姿水平校准** | 直视正前方点「校准坐姿」即时对齐当前朝向与高度（侧窗校准带 1.2s 回正提示） | 系统重置 / 设置面板 | 面板点击 |
| **展开 / 收起系统面板** | 点正前方快捷栏「面板」（或翻起左手掌心微菜单） | 按下左摇杆 | `M` |
| **地表免转体移动与转向** | 点正前方「⟲ 左转 / ▲ 前进 / 右转 ⟳」，或左手握拳前后走、右手握拳左右转 | 左摇杆移动/闪现，右摇杆转向，右扳机跳跃 | `T` 闪现 / `W A S D`，方向键转向，`J` 跳跃 |

> 左右握把均可配合摇杆按键组合使用；单独短按握把（< 0.35s）切换滚转模式，长按（≥ 0.35s）临时滚转。右窗「设置」支持随时切换**选点闪现 / 平滑移动（`V`）**、**30° 分段 / 连续转向（`B`）**与内置**演示航点**（与正式存档隔离）；左窗可一键开关 **MR 透视（`Y`）**。

---

<a id="worlds"></a>

## 🪐 六颗主星、两处彩蛋与星海结局 · Worlds & Symphony

| 天体 | 代码名 | 轨道 / 半径 | 地标意象 | 空间声部与画册信号 |
| :--- | :--- | :---: | :--- | :--- |
| **撒哈拉母星** | `SAHARA` | 540 m / R 55 m | 第三轨道，栈桥上约每 154 秒迎来一次日出 | 弦乐 · **启航星火** |
| **B-612 玫瑰星** | `B-612` | 415 m / R 22 m | 猴面包树拱门、三座小火山与玻璃罩红玫瑰 | 八音盒 · **玫瑰星露** |
| **329 号点灯人星** | `AST-329` | 300 m / R 15 m | 极速自转（25s/圈）迷你岩星与山巅铸铁路灯 | 口琴 · **黄昏灯芯** |
| **328 号碎星环** | `RING-04` | 785 m / R 28 m | 含金脉陨石环带与商人的黄铜星秤 | 竖琴 · **星尘韵律** |
| **麦田深井星** | `WELL-05` | 665 m / R 40 m | 金色麦浪、古井水镜留声机与木质风车 | 尼龙吉他 · **狐狸星铃** |
| **330 号苍蓝观测星** | `RIDGE-06` | 910 m / R 48 m | 冰川雪脊、锈铜天文台与青铜浑天仪 | 大提琴 · **远航坐标** |
| **第 44 次日落站** *(彩蛋)* | `SUN-44` | 178 m / R 6.2 m | 极近轨日冕木石悬空露台、望远镜与独椅 | 仅支持手动靠泊，不占主线名额 |
| **B-613 暗影星** *(彩蛋)* | `B-613` | 1020 m / R 12 m | 外星本影中的「蛇吞象」小行星、双翼机与小狐狸 | 仅支持手动靠泊，不占主线名额 |

- **收录方式**：下船靠近主星地标约 3.6 m 自动收录；或停稳 / 距名义表面 35 m 内且相对速度 < 5 m/s 时按 **H** 触发「共鸣采集」。两处隐藏彩蛋需手动靠泊并下船接近实物。
- **星海合鸣终章**：集齐 6 段主星信号后，飞入距太阳中心 215 m 内区域（或按 **N** / 面板触发「星海合鸣」），六个空间声源环绕奏响约 25 秒后无缝进入自由漫游，全程保持第一人称。

---

<a id="build"></a>

## 🛠️ 构建与运行 · Build & Run

项目基于 **PICO Spatial SDK 6.3.4**、**Kotlin 2.1.20**、**Android Gradle Plugin 8.13.2** 与 **Gradle Wrapper 8.13**。包名 `com.b612.echoes`，仅打包 `arm64-v8a`，`compileSdk` / `minSdk` / `targetSdk` 均为 **35**。应用 **100% 离线运行**，无云端 API Key 或外部下载依赖。

### 标准本地构建 · Standard Local Build（推荐开源二次开发使用）

在任意已安装 **JDK 17** 与 **Android SDK 35**（Platform 35 + Build-Tools 35.x）的 macOS / Linux / Windows 开发机上，均可直接使用 Gradle Wrapper 完成单测与打包：

```bash
# 1. 配置本机 Android SDK 路径（如已设置 ANDROID_HOME 可跳过）
printf "sdk.dir=%s\n" "${ANDROID_HOME}" > local.properties

# 2. 运行全部 195 项 JVM 单元测试（11 个测试套件，含 0/6→6/6 全流程与 30/30 主星转移）
./gradlew :app:testDebugUnitTest

# 3. 构建 Debug APK（产物位于 app/build/outputs/apk/debug/app-debug.apk）
./gradlew :app:assembleDebug

# 4. 安装并启动到已连接的 PICO 真机或模拟器
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace --grant-permissions
pico-cli app launch com.b612.echoes
```

> Release 打包（`./gradlew :app:assembleRelease`）默认产出未签名包 `app-release-unsigned.apk`（`ENABLE_DEMO_EXTRAS=false`，零 `ui-tooling` 调试类）；若需本地安装 Release 冒烟包，可追加 `-Pb612.localRelease=true` 使用 Debug 证书签名测试。

### 可选：远端 DevBox 构建与 PICO 模拟器自动化验收（作者工作流）

若本机未安装 Android SDK，可配合 SSH 远端 Linux 构建机与本机 `pico-cli` 运行仓库附带的自动化脚本（`B612_DEVBOX` 默认 SSH 别名 `devbox`，`B612_AVD` 默认 `Pico_Emulator_6_3`，`B612_DEVICE` 可固定序列号）：

```bash
# 在远端独立目录完成单测与构建，取回校验 SHA-256，并在本机模拟器启动就绪
./tools/devbox.sh run
./tools/devbox.sh run journey      # 直接演示登船、巡航、着陆、地表闪现与返航

# 仅远端测试、构建并取回 Debug / Release 产物与 JUnit 报告
./tools/devbox.sh build
./tools/devbox.sh release

# 安装测试签名 Release 并运行自动化端到端验收（journey + finale 25 秒合奏）
./tools/emulator.sh verify
./tools/emulator.sh launch landing # 直接跳转指定演示模式（省略参数则启动常规游戏）
```

<details>
<summary>🧭 展开查看演示启动模式（<code>./tools/emulator.sh launch &lt;模式&gt;</code>）与排障命令</summary>

<br />

| 模式 | 起点与用途 |
| :--- | :--- |
| `journey` / `reel` | 用实时物理与真实输入自动飞向 B-612 玫瑰星（`reel` 等待按 `F` 开始，手动操作可随时接管） |
| `boarding` / `cockpit` / `tour` | 牵引光束途中 / 母星驾驶位 / 全星系巡礼 |
| `autopilot` / `landing` | 带切向侧漂的三阶段自动驾驶起点 / 玫瑰星脚下圆窗降落辅助 |
| `rose`、`twilight`、`ring`、`well`、`ridge` | 对应主星近轨接近视角 |
| `station` / `sun_station` / `berth` / `shadow` | 第 44 次日落太阳站外景、靠泊点或 B-613 暗影星 |
| `finale` | 预置 6/6 信号的近太阳星海合鸣演示 |

进入演示模式后，按数字键 **1–6** 可直达六颗主星，**7 / 8** 前往两处隐藏彩蛋，**0** 结束演示并恢复原存档。模拟器默认以键盘模式启动并保留头显姿态跟踪。Debug 和测试签名 Release（`app-release-local.apk`）支持 `demo_mode` 和 `--ez keyboard_only false`。检查首次启动的裸手教程时请省略 `demo_mode`。正式未签名 Release 忽略这两项参数。

```bash
pico-cli emulator list --format json
pico-cli emulator status --adb-device emulator-5554 --format json
pico-cli app logcat --device emulator-5554 --package com.b612.echoes --lines 250
```

[自动验收脚本 (`tools/verify_demo.py`)](tools/verify_demo.py) 会校验已安装 APK 摘要，并按事件时序验证登船、三阶段巡航、速度匹配归零、安全触地速度、两次地表闪现、返舱以及 6/6 声源 25 秒合奏。

</details>

---

<a id="architecture"></a>

## 🏗️ 架构总览与二次开发 · Architecture & Secondary Dev

```text
app/src/
├── main/
│   ├── AndroidManifest.xml                   Mixed DefaultStage、HAND_TRACKING 权限与 3D/SDF 图标配置
│   ├── java/com/b612/echoes/
│   │   ├── Main.kt                           SpatialAppScope：主 3D Stage 与按需 Planar 系统面板
│   │   ├── platform/                         LaunchActivity、SpatialApplication、ProgressStore（本地存档）
│   │   ├── content/                          HomeStage、GestureGuideCard（陆地/驾驶双轨裸手教学）
│   │   ├── model/                            SolarSystemConfig、Signals、GameState
│   │   ├── physics/                          ShipFlightPhysics、AutopilotController、LandingController、
│   │   │                                     PlayerSurfaceLocomotion、SeatedOriginCalibrator、SphericalGravityField、SurfaceGeometry、SaharaRig
│   │   ├── input/                            HandGestureFlight（横拳油门/竖拇指摇杆/悬浮六向球）、UnifiedFlightInput、FlightDemonstration
│   │   ├── scene/                            FlightScene、CockpitBuilder、WireframeHandDemo、WireframeHandAnimator、
│   │   │                                     SolarSystemScene、LandingGearAndHatch、ResonanceScene、SurfaceGuidance、Geometry
│   │   ├── audio/                            SpatialSymphonyEngine、SignalMix、CockpitAudio
│   │   └── ui/                               SystemPanel、AvionicsLeftSubwindow、RadarSettingsRightSubwindow、SignalAlbum
│   ├── assets/                               sahara/（飞船/天空盒/太阳）、worlds/（8 个天体 GLB + surfaces.bin）
│   └── res/                                  raw/（16 条 WAV 音乐/环境/音效）与分层空间图标
└── test/java/com/b612/echoes/                11 个 JVM 测试套件（共 195 项单测，含 FullPlaythroughTest）
tools/
├── ship/ & worlds/                           Blender Python PBR 建模、烘焙、碰撞高度图与 LookDev 校验
├── music/ & generate_stems.py                六声部 90 BPM 同相乐谱渲染与离线混音预览
├── showcase/                                 交互式离线展厅（B612.html）与影片合成脚本
└── devbox.sh / emulator.sh / verify_demo.py  远端构建、模拟器调度与端到端自动验收
docs/
├── specs/                                    6 份拆分设计规格书（世界观/物理/UI/音频/里程碑/美术规范）
├── references/                               写实微缩美术参考图库与资产清单
├── design/                                   PICO SpatialUI 离线交互预览稿与截图
├── showcase/                                 离线展厅 B612.html 与 README 展示素材
└── verification.md                           构建摘要、单元测试与模型/实机验收记录
```

| 架构层 | 核心入口与职责 |
| :--- | :--- |
| **空间容器与 UI** | [`Main.kt`](app/src/main/java/com/b612/echoes/Main.kt) 注册 Mixed `DefaultStage` 与按需展开的 `WindowContainer`（520 × 600 dp）；[`SystemPanel.kt`](app/src/main/java/com/b612/echoes/ui/SystemPanel.kt) 汇总主控、雷达/设置与 [`SignalAlbum.kt`](app/src/main/java/com/b612/echoes/ui/SignalAlbum.kt)，100% 基于 SpatialUI + `PicoTheme` |
| **太阳系与进度** | [`SolarSystemConfig.kt`](app/src/main/java/com/b612/echoes/model/SolarSystemConfig.kt) 与 [`Signals.kt`](app/src/main/java/com/b612/echoes/model/Signals.kt) 声明 1 太阳 + 6 主星 + 2 彩蛋的轨道与收集规则；演示状态与常规本地存档完全隔离 |
| **牛顿物理与导航** | [`ShipFlightPhysics.kt`](app/src/main/java/com/b612/echoes/physics/ShipFlightPhysics.kt)、[`AutopilotController.kt`](app/src/main/java/com/b612/echoes/physics/AutopilotController.kt) 与 [`LandingController.kt`](app/src/main/java/com/b612/echoes/physics/LandingController.kt) 实现多天体 SOI 重力、三阶段物理自动驾驶、防擦日安全绕行与多滑橇坡度着陆 |
| **地表移动与输入** | [`PlayerSurfaceLocomotion.kt`](app/src/main/java/com/b612/echoes/physics/PlayerSurfaceLocomotion.kt) 实现球面选点闪现与切平面平滑行走；[`HandGestureFlight.kt`](app/src/main/java/com/b612/echoes/input/HandGestureFlight.kt) 与 [`UnifiedFlightInput.kt`](app/src/main/java/com/b612/echoes/input/UnifiedFlightInput.kt) 统一融合裸手、手柄与模拟器键盘 |
| **空间场景与音频** | [`FlightScene.kt`](app/src/main/java/com/b612/echoes/scene/FlightScene.kt)、[`CockpitBuilder.kt`](app/src/main/java/com/b612/echoes/scene/CockpitBuilder.kt) 与 [`SolarSystemScene.kt`](app/src/main/java/com/b612/echoes/scene/SolarSystemScene.kt) 驱动 9 个 PBR 模型与 HUD 锁环；[`SpatialSymphonyEngine.kt`](app/src/main/java/com/b612/echoes/audio/SpatialSymphonyEngine.kt) 驱动 9 声源并行预加载与同相位空间音乐混音 |

更多扩展指南与 PR 检查清单见 **[贡献与二次开发指南 (`CONTRIBUTING.md`)](CONTRIBUTING.md)**。

---

<a id="assets"></a>

## 🎨 3D 模型、碰撞高度图与六声部配乐 · Assets & Audio Pipeline

所有 3D 资产均已随仓库预构建提交，直接构建 APK 无需安装 Blender。如需二次创作或修改模型与配乐，可在仓库根目录使用本地 Blender 与 Python 离线重建（所有脚本均以 [参考图库](docs/references/ASSETS_MANIFEST.md) 与 [美术规范](docs/specs/06_art_and_modeling_prompt.md) 为基准，并在导出后自动导入空白场景输出 Cycles LookDev 检查图）：

```bash
# 重建「沙漠号」飞船、8 个天体 PBR GLB 与 518,784 采样点碰撞高度图（macOS Blender）
BLENDER=/Applications/Blender.app/Contents/MacOS/Blender
"$BLENDER" -b --python-exit-code 1 --python tools/ship/build.py
for body in planet_home planet_rose planet_twilight planet_ring planet_well planet_ridge station_sun planet_shadow
do
  "$BLENDER" -b --python-exit-code 1 --python "tools/worlds/$body.py" || exit 1
done
"$BLENDER" -b --python-exit-code 1 --python tools/worlds/surface_atlas.py

# 离线重建 6 条 90 BPM / 16s 同相空间音乐分轨与 10 条环境/座舱音效，并输出立体声耳机试听混音
python3 tools/generate_stems.py
python3 tools/preview_symphony.py
```

- **仅复查现有 GLB**：在飞船或天体脚本后追加 `-- --review`；实验性修改可设 `B612_WORLD_LOOKDEV_ONLY=1` 写入 `app/build/lookdev/staging/` 而不覆盖游戏内模型。
- **「沙漠号」起落架运动学**：四组油气减震筒与滑橇沿斜轴收放，落地时安装座到滑橇轴心垂直距离从 2.95 m 压缩至 1.43 m，离地 7–22 m 收拢至 0.172 m，模型脚本见 [`tools/ship/gear.py`](tools/ship/gear.py)，运动参数见 [`SaharaRig.kt`](app/src/main/java/com/b612/echoes/physics/SaharaRig.kt)。
- **六声部音乐与 CC0 采样**：乐谱与声部编排详见 [`tools/music/README.md`](tools/music/README.md)，只重建音乐可运行 `python3 tools/generate_stems.py --music-only`。弦乐、竖琴、钟琴与钢琴单音来自公有领域 [VSCO 2 CE（CC0 1.0）](tools/music/VSCO-2-CE-LICENSE.txt)。

---

## 📄 许可 · License

Copyright (c) 2026 Grayon. Released under the [MIT License](LICENSE).  
第三方依赖、上游 CC0 音频采样与设计预览运行时说明详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，二次开发与贡献规范详见 [CONTRIBUTING.md](CONTRIBUTING.md)。
