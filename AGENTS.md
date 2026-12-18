# AGENTS.md — 《B-612 信号》（Echoes of B-612）可执行开发总纲

> **给 Codex / GPT 6.3 Astra 的执行指令**：本仓库是参加 **PICO Space Program 2026**（PICO Spatial 空间应用创作赛道）的原生空间计算探索游戏。请严格按照本文件与 `docs/specs/` 下的拆分子规格书，配合 `pico-cli` 工具链分里程碑推进开发、建模与自动化验证。

---

## 1. 项目核心定位与不可违背的设计铁律

- **作品名称**：《B-612 信号》（Echoes of B-612）
- **核心体验闭环**：
  **底部牵引光束登船（直入驾驶位） → 无遮挡全景气泡穹顶座舱点火起飞直面巨型太阳 → 纯牛顿 6DoF 惯性驾驶与太空方向迷失 → 目标锁定与三阶段物理自动驾驶 → 速度匹配与 VR 防晕手动着陆（船底透明观察窗） → 一键退出直接开舱下船（默认球面选点闪现 / 设置可切平滑移动）探索 6 颗写实微缩星球与 2 处隐藏彩蛋 → 收集信号并触发星海合奏结局**。
- **核心玩法取舍（严格执行）**：
  1. **保留**：底部牵引光束登船（直接进入驾驶模式）、一键退出直接下船、牛顿 6DoF 惯性、三阶段物理推力自动驾驶、按住匹配速度、VR 友好手动着陆（脚下圆窗俯视）、下船地表探索（默认球面选点闪现，设置支持平滑移动）、微型太阳系（1 巨大太阳 + 6 颗公转星球 + 2 处隐藏彩蛋）、3D 空间音频、无遮挡全景气泡座舱 + 默认折叠副窗。
  2. **彻底砍掉**：**舱内虚拟 3D 油门推杆/升降拨杆/飞行摇杆/滚转拨片（全面改用无杆裸手“随处捏合即原点”动态空中锚点手势）**、**舱内步行/走廊走动（`IN_CABIN`）**、上方粗壮木质舷窗框架/A柱、飞行时常驻大尺寸左右悬浮玻璃窗、时间循环倒计时、知识锁、宇航服穿脱、船舱补给柜、航行日志、星系大地图、飞船结构损伤线框图、下船后手动发射探测器、主相机强制切视角/改 FOV。
- **技术栈与工具链**：
  - **平台与语言**：PICO OS 6，Android Kotlin + Jetpack Compose + PICO Spatial SDK（`SpatialUI` / `Spatial ECS` / `Spatial Audio`）。
  - **终端工具链**：`pico-cli`（用于工程检测、PICO Emulator 启停、APK 安装、Logcat 监控与场景检查）。
  - **构建与调试环境分工（严格执行）**：
    - **远程 devbox**：负责 Gradle 编译构建与单元测试（如 `./gradlew testDebugUnitTest assembleDebug`、`assembleRelease`）并产出 APK；**不要在本机直接执行 Android Gradle 编译构建**。
    - **本机（macOS）**：负责编写代码、使用 Blender 构建与自检 3D 资产，并通过 `pico-cli` 启动本机 PICO Emulator，安装远程 devbox 构建产出的 APK 进行运行、交互验证与 Logcat/场景调试。
  - **API 准确度红线**：编写任何 PICO Spatial SDK 代码前，必须先查阅本地项目配置与 `pico-cli` 安装的官方 SDK 文档与 Samples，严禁编造类、组件或函数签名。
  - **3D 建模与写实美术策略（强制以 `docs/references/` 为唯一视觉基准）**：
    - **彻底拒绝 Low-Poly 卡通与塑料玩具感**：全面对标电影级写实微缩模型 PBR 质感（详见 `docs/specs/06_art_and_modeling_prompt.md` 与 `docs/references/ASSETS_MANIFEST.md`）。
    - **全景气泡穹顶飞船**：铆接做旧深灰航天铁/氧化黄铜圆筒机身、无遮挡全景气泡玻璃罩（第一人称前方镂空禁止放实心玻璃片）、腰部以下低矮金属皮革控制台（正中嵌入式橙金 3D 六向推力十字架、窄条 OLED 状态屏、脚下圆形透明着陆观察窗）、4 条带弹簧滑橇起落架与底部圆舱门牵引光束。
    - **Cycles PBR 烘焙与强制视觉自检闭环**：所有资产由模块化 Blender Python 脚本生成，导出 `.glb` 前必须完成 UV 展开与贴图烘焙（BaseColor / Roughness / Metallic / Normal / Emissive），禁止未烘焙节点直出导致发灰；导出的 `.glb` 必须重新导入空白 Blender 渲染校验图——星球必须对比 `docs/references/03_planets_full_sphere/`（球形全景）和 `04_planets_surface_closeup/`（地表近景），飞船必须渲染 4+ 机位并对比 `02_spaceship_and_cockpit/` 三张概念图。

---

## 2. 子规格文档索引（实施前按模块必读）

详细数学公式、空间坐标、状态机与 UI/音频细节已拆分为以下 5 份独立规格文档：

1. **`docs/specs/01_story_world_and_planets.md`**
   - 完整故事背景、6 颗小王子风格星球 + 巨大中心太阳 + 2 处隐藏彩蛋（极近轨太阳站《第 44 次日落站》、外星本影暗影星《B-613》）的轨道参数、重力 SOI、建模意象与信号收集/结局文案。
2. **`docs/specs/02_physics_flight_and_locomotion.md`**
   - 6 阶段无缝状态机、牛顿 6DoF 惯性方程、目标锁定与切向漂移箭头算法、三阶段物理自动驾驶（含 $d_{\text{brake}}$ 公式）、按住匹配速度、VR 防晕船底着陆视窗、起落架缓冲、开舱离船以及默认球面选点闪现 / 可切换平滑移动算法。
3. **`docs/specs/03_spatial_ui_and_hand_tracking.md`**
   - 极简无遮挡空间容器架构（主 3D `Stage` + 极细青色目标锁定环 + 掌心微菜单 + 默认折叠的原生 PICO `Subwindow`）、**彻底废弃实体 3D 操纵杆**的裸手“随处捏合即原点（Dynamic Air-Anchor）”手势操控规范、手柄兼容及 Emulator 键盘/`demo_mode` 规范。
4. **`docs/specs/04_spatial_audio_and_modeling.md`**
   - PICO Spatial SDK 原生 3D 空间音频引擎（`SpatialSymphonyEngine` 同相位多轨音乐同步 + 0.8 方向对齐混音 + 星球局部环境音 + 座舱物理音效）与 3D 模型空间净空规范。可运行 `python3 tools/generate_stems.py` 一键生成无版权等长同 BPM 音频分轨。
5. **`docs/specs/05_milestones_and_verification.md`**
   - 4 个渐进式开发里程碑、JUnit 4 单元测试矩阵、`pico-cli` 构建与 Emulator 验收命令清单。
6. **`docs/specs/06_art_and_modeling_prompt.md`**（**美术与 3D 建模最高权威提示词，优先级高于旧规格中的低多边形/木质走廊描述**）
   - 基于 `docs/references/` 全部 25 张概念图与 `ASSETS_MANIFEST.md` 编写的电影级写实 PBR 建模总规范、飞船重构规格、全星系 8 个天体的双图自检标准、当前占位状态与 Codex / GPT-6.3 Astra 精修接手清单。

---

## 3. 全局代码目录结构约定

```text
app/src/main/java/com/b612/echoes/
├── Main.kt                              # SpatialAppScope 入口：主 3D Stage 与左右双 Subwindow 编排
├── model/
│   ├── SolarSystemConfig.kt             # 太阳、6 颗星球、太阳站、暗影星轨道与重力参数表
│   └── GameState.kt                     # 6 阶段状态机、信号收集进度、设置项（闪现/平滑移动/MR透视）
├── physics/
│   ├── SphericalGravityField.kt         # 多天体球形重力场（SOI）与局部行星坐标系计算
│   ├── ShipFlightPhysics.kt             # 牛顿 6DoF 推力积分、阻尼、球面碰撞与起落架缓冲
│   ├── AutopilotController.kt           # 目标锁定、切向速度分解、MatchVelocity 与三阶段物理自动驾驶
│   └── PlayerSurfaceLocomotion.kt       # 登船牵引光束、开舱下落、球面选点闪现与切平面平滑移动
├── input/
│   ├── HandGestureFlight.kt             # 无杆裸手“动态空中锚点”手势识别（捏合推力/姿态、拧腕滚转、握拳刹停、翻掌微菜单）
│   └── UnifiedFlightInput.kt            # 统一输入抽象（无杆裸手追踪 + PICO 手柄 + 模拟器键盘）
├── scene/
│   ├── CockpitBuilder.kt                # 全景气泡穹顶写实飞船（无实体操纵杆）、3D 六向推力十字架、脚下透明着陆观察窗、动态锚点矢量线
│   ├── SolarSystemScene.kt              # 巨型太阳、6 颗写实 PBR 星球、太阳站、蛇吞象隐藏星实体树、公转自转与目标锁定环
│   └── LandingGearAndHatch.kt           # 起落架伸缩缓冲动画与底部圆形玻璃舱门/牵引光束交互
├── audio/
│   └── SpatialSymphonyEngine.kt         # PICO Spatial SDK 原生 3D 空间音频控制器与多轨混音
└── ui/
    ├── AvionicsLeftSubwindow.kt         # 左翼副窗《飞船主控》：速度/高度、匹配速度、自动驾驶、大灯、MR切换
    └── RadarSettingsRightSubwindow.kt   # 右翼副窗《声波雷达 & 设置》：定向波形、信号画册、闪现/平滑移动开关
app/src/test/java/com/b612/echoes/
├── ShipPhysicsAndAutopilotTest.kt       # 6DoF 惯性、刹车距离公式、MatchVelocity 归零与相对速度测试
└── SurfaceLocomotionAndAudioTest.kt     # 球面闪现法线对齐、切平面平滑移动与声波夹角阈值测试
```

---

## 4. 执行工作流与自检纪律

1. **先读后写**：在实现每个里程碑前，先阅读对应的 `docs/specs/0x_*.md` 规格书。
2. **先生成音频资源**：在进入里程碑 4（或任何需要加载音频资源的阶段）前，执行 `python3 tools/generate_stems.py` 生成标准 WAV 分轨至 `app/src/main/res/raw/`。
3. **增量构建与单测门禁**：每个里程碑完成后必须执行：
   - **远程 devbox 构建与单测**：将代码同步至远程 devbox 执行 `./gradlew testDebugUnitTest assembleDebug`，确保编译零错误、单元测试全绿并产出 Debug APK；
   - **本机模拟器调试验收**：在本机获取远程 devbox 产出的 APK，使用 `pico-cli` 安装到本机 PICO Emulator 启动运行，检查 Logcat 无崩溃异常，确认帧率与交互流畅后再进入下一里程碑。
4. **开源与文档交付**：保持代码结构清晰、注释完备，同步更新根目录 `README.md`（含玩法说明、操作方式与 `pico-cli` 一键构建安装命令）。

<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

### Spatial Accessibility Runtime Fast Path

For gameplay or a business goal, load the `spatial-accessibility` Skill directly.
Reject requests requiring real-time reactions before code, device queries or dispatch.
Unknown scenes fail closed. A supplied source-proven static initial state uses one goal
call without an extra setup query; cosmetic NPC movement alone does not reject the task.

For a clear single action, when project instructions already declare the CLI entry, device,
package, target and action arguments, use this fast path:
- execute exactly one declared `interact act` command, one `interact route` command for a
  Contract-declared cross-surface target, or one `interact batch` command for multiple
  ordered actions;
- do not read additional plugin context, invoke a Skill, inspect source, query first, call
  `--help`, or repeat a performed mutation;
- use `--action <string-key>` and `--arguments '<json-object>'`; never use `--args`,
  `--key`, or put JSON after `--action`;
- append `--refresh never --compact --format json` for local transform actions;
- return dispatch results separately from application goal completion; `performed` is not
  completion evidence.

Exact single-action shape:

```bash
pico-cli interact act --device <serial> --package <package> \
  --semantic-id <semantic-id> --action <string-key> \
  --arguments '<json-object>' --refresh never --compact --format json
```

Exact cross-surface shape:

```bash
pico-cli interact route --device <serial> --project <app-project> \
  --component <contract-id> --action <string-key> \
  --arguments '<json-object>' --compact --format json
```

For development, authoring, audit, unknown targets or arguments, ambiguity, or runtime failure, read `./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for the full PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->
