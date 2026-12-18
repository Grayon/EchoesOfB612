# 《B-612 信号》空间界面

本页对应预览版本 R2。[打开交互预览](preview.html)　[查看区域索引](preview-regions.json)　[项目玩法](../../README.md)

## 布局依据

玩家飞行时，视线中央用于看星球和极细的锁定环，底缘留给真实座舱 OLED。主舞台默认收起控制窗。左掌翻向自己先呼出微菜单，点击「系统面板」后展开三窗。三窗打开后，掌心飞行手势暂停，点中央「收起面板」即可关闭。按下左摇杆或按 M 也能直接开关三窗。预览从展开的反推阶段开始，便于核对读数。顶部的场景选择条和底部键位图例只服务于浏览器预览。

| 区域 | 归属、尺寸和任务 | 源码 |
| --- | --- | --- |
| 中央 | `SaharaInstruments` 平面主窗，520 × 600 dp。第一眼看飞行阶段，接着看速度盘外圈的侧漂指示、已收集数量、高度和相对速度。满足条件时在主窗采集或开启合鸣。 | [Main](../../app/src/main/java/com/b612/echoes/Main.kt) · [SystemPanel](../../app/src/main/java/com/b612/echoes/ui/SystemPanel.kt) |
| 左侧 | 360 dp 的左副窗，间距 24 dp，高度随主窗。飞行中锁定、中止、按住匹配、打开降落模式。停泊或下船后改为当前可用的进出动作。 | [飞船主控](../../app/src/main/java/com/b612/echoes/ui/AvionicsLeftSubwindow.kt) |
| 右侧 | 360 dp 的右副窗，间距 24 dp。雷达用波形和数值确认方向。画册按发现状态显示插画、手记与试听。探索设置向下滚动可查看全部演示入口。 | [雷达与设置](../../app/src/main/java/com/b612/echoes/ui/RadarSettingsRightSubwindow.kt) · [信号画册](../../app/src/main/java/com/b612/echoes/ui/SignalAlbum.kt) |
| 舞台 | `oled_binnacle` 在驾驶台，`target_label` 贴随锁定环，`diegetic_prompt` 提示地表方向和登船，`palm_micro_menu` 跟随左掌，`closing_line` 随合奏淡入淡出。 | [HomeStage](../../app/src/main/java/com/b612/echoes/content/HomeStage.kt) · [FlightScene](../../app/src/main/java/com/b612/echoes/scene/FlightScene.kt) |

三窗各自拥有一层深蓝内容底色。主体读数为暖白，青色表示可跟踪目标或接近，琥珀色用于收集、降落与反推，珊瑚色提示中止和远离。位置与视角来自[交互规格](../specs/03_spatial_ui_and_hand_tracking.md)，飞船造型与地表构图依照[原始概念图索引](../references/ASSETS_MANIFEST.md)。

## 交互与边界

在浏览器内切换场景后，可点击按钮、切换页签、翻阅画册和试听已收集的原始 WAV。M 展开或收起面板，O 打开画册，Y 切换模拟的透视背景。各场景使用独立示例数据。浏览器用一次点击示意按住匹配后的状态，驾驶、头显追踪、球面移动、演示传送和演出时序在 Android 端执行。切页或收起时停止网页试听。原生播放保留六条轨道的时钟，只切换音量。

星球、透视和飞船图像取自模拟器静帧。浏览器中这些图像只提供背景，面板按可用空间等比例缩放。真实视距、太阳高光下的阅读、透视、手势和空间声场以设备体验为准。演示存档与真实存档隔离。预览不会连接设备或写入应用进度。

掌心指令、雷达页签、手绘卡片和翻页沿用原生自定义控件，以适配窄副窗和掌心的可用宽度。当前页签用青色标记，翻页和卡片在悬停或按下时加亮。掌心和左窗共享登船、离船和降落条件，超出范围时按钮变灰。预览中点击「按住匹配速度」会直接切换到近地示例，便于继续查看降落操作。原生匹配只调整相对速度，仍需飞到地表附近。

## R2 检查视图

使用本机无头 Chrome 在独立临时配置中打开 `preview.html#view=场景名`，窗口为 1440 × 900。以下为预览截图。运行时对照见下方。

| 主要状态 | 画册与偏好 | 舞台附件 |
| --- | --- | --- |
| [飞行与反推](screenshots/flight.png) | [六段信号](screenshots/album.png) | [默认收窗](screenshots/closed.png) |
| [降落与采集](screenshots/landing.png) | [可选彩蛋](screenshots/secrets.png) | [掌心菜单](screenshots/palm.png) |
| [地表与登船](screenshots/surface.png) | [探索设置](screenshots/settings.png) | [演出结语](screenshots/finale.png) |

操作后的对照图包括[解除锁定](screenshots/unlocked.png)、[近地掌心菜单](screenshots/ready.png)和[降落中采集完成](screenshots/collected.png)。

[栈桥](assets/pier.jpg) · [气泡座舱](assets/cockpit.jpg) · [锁定环](assets/brake.jpg) · [解锁巡航](assets/cruise.jpg) · [模拟器透视](assets/mixed.jpg) · [三窗与画册](assets/album.jpg) · [玫瑰](assets/rose.jpg) · [井底](assets/well.jpg) · [太阳站](assets/station.jpg) · [暗影星](assets/shadow.jpg)

预览使用本项目 PICO 插件中的 [SpatialUI 预览运行库](runtime/UPSTREAM-NOTICE.md)。未使用网络图片或外部音频。


## 复核记录

R1 独立审查发现自动驾驶与采集提示滞后、操作说明有误、掌心降落条件和解锁背景与当前状态不一致。R2 已逐项修复。独立复核查看了全部 12 张 R2 截图、未锁定背景、交互源码、区域索引和原生对应实现，结论为通过。复核范围为界面和交接说明，实机视距、追踪、声场和帧率仍需在头显确认。

另在 1100 × 700 浏览器窗口测试 25 项交互，覆盖三个窗口的边界、开关、锁定、接管、降落、采集、试听、翻页停播、设置、演示恢复、进出舱和合鸣。使用浏览器实时音频解码，浏览器静音。预览不采集麦克风或相机输入。
