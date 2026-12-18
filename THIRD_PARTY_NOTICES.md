# Third-Party Notices · 第三方依赖与资产声明

《B-612 信号（Echoes of B-612）》的原创 Kotlin 源代码、物理与音频逻辑、Blender 建模与渲染脚本、乐谱编排及展示文档均依据仓库根目录的 [MIT License](LICENSE) 开源。以下列出本仓库的原创资产、上游 CC0 音频采样、设计预览运行时及第三方构建/平台依赖说明，方便开发者合规复现与二次开发。

## 1. 原创程序化 3D 与媒体资产

以下游戏核心模型、高度图、音效与展示素材均由仓库内脚本离线生成，随仓库提供并按 MIT License 开源：

| 资产路径 | 生成脚本 / 来源 | 说明 | 授权 |
| :--- | :--- | :--- | :--- |
| `app/src/main/assets/sahara/Sahara.glb`、`skybox.jpg`、`sol.png` | `tools/ship/*.py`、`tools/render_universe.py` | 「沙漠号」全景气泡飞船（79,679 三角形，Cycles PBR 烘焙）、星空穹顶与巨型太阳贴图 | MIT（原创生成） |
| `app/src/main/assets/worlds/*.glb`、`surfaces.bin` | `tools/worlds/*.py`、`tools/worlds/surface_atlas.py` | 6 颗公转主星 + 2 处隐藏天体（共 8 个 PBR `.glb`）与 518,784 采样点碰撞高度图 | MIT（原创生成） |
| `app/src/main/res/raw/*.wav` | `tools/generate_stems.py`、`tools/music/` | 6 条 90 BPM / 16 秒同相位空间音乐分轨、3 条星球环境音、7 条座舱与起落架音效 | MIT（编曲与合成脚本原创；弦乐/竖琴/钟琴/钢琴单音基于下方 CC0 采样） |
| `app/src/main/res/mipmap-*/`、`docs/showcase/media/`、`docs/showcase/B612.html` | 本项目原创制作与 `tools/showcase/` | 分层空间启动图标、商店与展示视觉、动图与离线交互展示页 | MIT（原创制作） |

## 2. 上游开放采样与参考资源声明

| 资源 / 目录 | 上游来源 | 用途与打包说明 | 许可协议 |
| :--- | :--- | :--- | :--- |
| **`tools/music/tones/`**（29 个单音 `.wav`） | [Versilian Studios Chamber Orchestra 2 Community Edition (VSCO 2 CE)](https://versilian-studios.com/vsco-community/)，锁定上游提交 [`4403009`](https://github.com/sgossner/VSCO-2-CE/tree/440300901dfe9275fd84e0b7763af1f8443ae62e) | 供 `tools/music/` 离线渲染六声部乐器分轨；原文件与裁切记录见 [`tools/music/sources.tsv`](tools/music/sources.tsv)，完整上游协议副本见 [`tools/music/VSCO-2-CE-LICENSE.txt`](tools/music/VSCO-2-CE-LICENSE.txt)。APK 仅包含渲染完成的最终分轨 WAV。 | **CC0 1.0 Universal**（公有领域贡献） |
| **`docs/design/runtime/`** | PICO Spatial UI 离线设计预览参考运行时 | 仅用于仓库内 `docs/design/preview.html` 离线浏览 UI 设计稿，**不会被打包进 Android APK**；其设计令牌与参考图标说明详见 [`docs/design/runtime/UPSTREAM-NOTICE.md`](docs/design/runtime/UPSTREAM-NOTICE.md)。 | 详见 `UPSTREAM-NOTICE.md` |
| **`app/src/main/assets/box.usdz`** | PICO Spatial 工程初始化脚手架默认占位模型 | 工程脚手架自带占位文件，运行时代码未引用。 | PICO Spatial SDK Template |

## 3. 第三方构建与运行时依赖

以下依赖在构建时由 Gradle 从 [`settings.gradle.kts`](settings.gradle.kts) 配置的公开 Maven 仓库（Google Maven、Maven Central、Gradle Plugin Portal、Volcengine PICO Maven）自动拉取，未将二进制 SDK 提交至本仓库，各自受其上游许可协议约束：

| 组件 / 依赖 | 版本 | 用途 | 许可协议 / 归属 |
| :--- | :--- | :--- | :--- |
| **PICO Spatial SDK BOM** (`com.pico.spatial:bom` 及 `core` / `ui:platform` / `ui:foundation` / `ui:design` / `sense` / `tracking`) | `6.3.4` | PICO OS 6 空间容器、SpatialUI、Spatial ECS、手势/手柄追踪与空间音频 | PICO Developer SDK Terms / Proprietary（字节跳动 PICO） |
| **Kotlin & Compose Compiler Plugin** | `2.1.20` | 编程语言与 Jetpack Compose 编译器插件 | Apache License 2.0（JetBrains） |
| **Android Gradle Plugin (AGP)** | `8.13.2` | Android 应用构建插件 | Apache License 2.0（Google） |
| **Gradle Wrapper** | `8.13` | 构建工具封装 | Apache License 2.0（Gradle Inc.） |
| **AndroidX Core KTX** (`androidx.core:core-ktx`) | `1.13.0` | Android Kotlin 扩展库 | Apache License 2.0（Google） |
| **AndroidX AppCompat** (`androidx.appcompat:appcompat`) | `1.6.1` | Android Activity 兼容支持 | Apache License 2.0（Google） |
| **AndroidX Annotation** (`androidx.annotation:annotation`) | `1.7.0` | 线程与空安全注解 | Apache License 2.0（Google） |
| **Compose UI Tooling** (`androidx.compose.ui:ui-tooling` / `ui-tooling-preview`) | 由 BOM 管理（仅 `debugImplementation`） | 仅用于 Debug 预览调试，不会打包进入 Release APK | Apache License 2.0（Google） |
| **JUnit 4** (`junit:junit`) | `4.13.2` | JVM 单元测试框架（7 个测试套件，96 项单元测试） | Eclipse Public License 1.0 |
| **AndroidX Test JUnit & Espresso** (`androidx.test.ext:junit`, `espresso-core`) | `1.3.0` / `3.7.0` | Android 仪器化测试支持 | Apache License 2.0（Google） |

> 本项目为 **100% 离线单机空间应用**，无联网依赖、无云端 API Key、无第三方广告与分析 SDK；严格遵循 PICO OS 6 SpatialUI 规范，**不包含** `androidx.compose.material` / `material3` 依赖，并已在 [`app/build.gradle.kts`](app/build.gradle.kts) 中显式排除冲突的 `androidx.compose.ui` / `foundation` 传递依赖。
