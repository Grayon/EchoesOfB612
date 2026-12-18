# Contributing & Secondary Development · 贡献与二次开发指南

欢迎基于 **《B-612 信号（Echoes of B-612）》** 进行学习、Fork、扩展新星球与乐器声部、改造飞船或空间物理系统，以及提交 Issue 与 Pull Request。

## 1. 快速开始（任意本机环境）

无需特殊的远端构建机，任意已安装以下环境的 macOS / Linux / Windows 开发机均可直接运行单测并构建 APK：

- **JDK 17**（满足 Android Gradle Plugin 8.13.2 运行需求；项目字节码目标为 JVM 11）
- **Android SDK Platform 35** 与 **Android SDK Build-Tools 35.x**（设置 `ANDROID_HOME`，或在仓库根目录创建 `local.properties` 写入 `sdk.dir=/path/to/android-sdk`）
- 可访问 [`settings.gradle.kts`](settings.gradle.kts) 中的公开 Maven 仓库（Google、Maven Central、Gradle Plugin Portal、Volcengine PICO Maven）

```bash
# 1. 运行全部 96 项 JVM 单元测试（覆盖物理、自动驾驶、手势/手柄输入、高度图、音频与全通关流程）
./gradlew :app:testDebugUnitTest

# 2. 构建 Debug APK（仅 arm64-v8a，目标 PICO OS 6 / API 35）
./gradlew :app:assembleDebug

# 3. 安装并启动到已连接的 PICO 设备或模拟器（需已安装 @picoxr/pico-cli）
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace --grant-permissions
pico-cli app launch com.b612.echoes
```

> 若你的本机不安装 Android SDK，也可使用仓库附带的远端 Linux 构建机脚本 `./tools/devbox.sh build|release|run`（详见 [README.md — 构建与运行](README.md#build)）。

## 2. 二次开发扩展入口

项目将「轨道与信号配置」「6DoF 物理引擎」「裸手/手柄输入」「空间场景渲染」「多轨空间音频」「SpatialUI 面板」清晰解耦，最常见的 5 类二次开发入口如下：

1. **新增星球、轨道天体或隐藏彩蛋**：
   - 在 [`app/src/main/java/com/b612/echoes/model/SolarSystemConfig.kt`](app/src/main/java/com/b612/echoes/model/SolarSystemConfig.kt) 中添加新的 `Body` 定义（半径、重力影响半径 SOI、表面重力、公转轨道与周期、倾角、自转周期以及是否允许自动锁定 `lockable`）；
   - 在 [`app/src/main/java/com/b612/echoes/model/Signals.kt`](app/src/main/java/com/b612/echoes/model/Signals.kt) 中补充地标描述、收集提示与画册文案；
   - 在 [`tools/worlds/`](tools/worlds/) 下新增对应 Blender PBR 脚本并导出 `.glb` 至 `app/src/main/assets/worlds/`，随后运行 `tools/worlds/surface_atlas.py` 同步重建碰撞高度图 `app/src/main/assets/worlds/surfaces.bin`（单测会自动校验 GLB 与高度图的来源哈希）。
2. **定制飞船模型、起落架与驾驶手感**：
   - 飞船 3D 资产与减震行程：[`tools/ship/`](tools/ship/) 与 [`app/src/main/java/com/b612/echoes/physics/SaharaRig.kt`](app/src/main/java/com/b612/echoes/physics/SaharaRig.kt)；
   - 牛顿 6DoF 惯性与推力：[`app/src/main/java/com/b612/echoes/physics/ShipFlightPhysics.kt`](app/src/main/java/com/b612/echoes/physics/ShipFlightPhysics.kt)；
   - 目标锁定、速度匹配与三阶段物理自动驾驶：[`app/src/main/java/com/b612/echoes/physics/AutopilotController.kt`](app/src/main/java/com/b612/echoes/physics/AutopilotController.kt)；
   - 降落扶正、多滑橇坡度着陆与地表闪现/平滑移动：[`LandingController.kt`](app/src/main/java/com/b612/echoes/physics/LandingController.kt)、[`SurfaceGeometry.kt`](app/src/main/java/com/b612/echoes/physics/SurfaceGeometry.kt) 与 [`PlayerSurfaceLocomotion.kt`](app/src/main/java/com/b612/echoes/physics/PlayerSurfaceLocomotion.kt)。
3. **扩展裸手手势与手柄映射**：
   - 无杆裸手「动态空中锚点」识别：[`app/src/main/java/com/b612/echoes/input/HandGestureFlight.kt`](app/src/main/java/com/b612/echoes/input/HandGestureFlight.kt)；
   - 裸手 / PICO 手柄 / 模拟器键盘统一融合与防误触：[`app/src/main/java/com/b612/echoes/input/UnifiedFlightInput.kt`](app/src/main/java/com/b612/echoes/input/UnifiedFlightInput.kt)。
4. **定制按需展开的 SpatialUI 空间面板**：
   - 容器注册：[`app/src/main/java/com/b612/echoes/Main.kt`](app/src/main/java/com/b612/echoes/Main.kt)（主 3D `DefaultStage` + 按需 Planar `WindowContainer`）；
   - 面板页面：[`SystemPanel.kt`](app/src/main/java/com/b612/echoes/ui/SystemPanel.kt)、[`AvionicsLeftSubwindow.kt`](app/src/main/java/com/b612/echoes/ui/AvionicsLeftSubwindow.kt)（飞船主控 / MR 透视）、[`RadarSettingsRightSubwindow.kt`](app/src/main/java/com/b612/echoes/ui/RadarSettingsRightSubwindow.kt)（声波雷达 / 舒适度设置 / 演示航点）、[`SignalAlbum.kt`](app/src/main/java/com/b612/echoes/ui/SignalAlbum.kt)（星海信号画册）。
5. **重编六声部空间音乐与音效**：
   - 修改 [`tools/music/score.py`](tools/music/score.py) / `players.py` / `render.py` 后运行 `python3 tools/generate_stems.py --music-only` 重建 6 条等长同相位（90 BPM / 16 秒 / 44.1 kHz 单声道 PCM）分轨，并可用 `python3 tools/preview_symphony.py` 生成耳机试听混音；
   - 运行时空间声场与 0.8 方向对齐混音逻辑见 [`SpatialSymphonyEngine.kt`](app/src/main/java/com/b612/echoes/audio/SpatialSymphonyEngine.kt)、[`SignalMix.kt`](app/src/main/java/com/b612/echoes/audio/SignalMix.kt) 与 [`CockpitAudio.kt`](app/src/main/java/com/b612/echoes/audio/CockpitAudio.kt)。

## 3. 工程规范与 PR 检查清单

提交 Pull Request 前请确认满足以下约束：

- **100% SpatialUI**：全部 2D 面板界面使用 `com.pico.spatial.ui.design.*` 与 `PicoTheme`，禁止引入 `androidx.compose.material*`。
- **保持 VR 舒适度与全景视野铁律**：全程保持第一人称视角，禁止强制切换相机视角或修改 FOV；不要在气泡穹顶前方放置遮挡视野的实体框柱或舱内实体操纵杆。
- **资产一致性**：重建任何天体 `.glb` 后务必同步重建 `surfaces.bin`；保持 `glb` 与 `png` 位于 [`app/build.gradle.kts`](app/build.gradle.kts) 的 `androidResources.noCompress` 中。
- **零隐私与零密钥提交**：禁止提交 `local.properties`、签名密钥库（`*.jks` / `*.keystore`）、本机绝对路径、私网 IP、个人邮箱或任何 API Key。
- **全量单元测试通过**：提交前请确保 `./gradlew :app:testDebugUnitTest` 全部通过（当前共 7 个测试套件、96 项测试，含端到端通关与 30/30 主星航线覆盖 [`FullPlaythroughTest.kt`](app/src/test/java/com/b612/echoes/FullPlaythroughTest.kt)），并在新增第三方素材时同步更新 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。
