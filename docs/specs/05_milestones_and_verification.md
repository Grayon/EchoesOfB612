# 05 · 四阶段开发里程碑、测试矩阵与 pico-cli 验证清单

请严格按以下 4 个里程碑渐进式实现，每个里程碑结束前必须通过编译与自检：

---

## 里程碑 1：微型太阳系物理骨架与牛顿 6DoF 驾驶
- **实现目标**：
  1. 构建中心巨型太阳 + 6 颗真实公转星球 + 太阳站 + 暗影星的基础天体实体与球形重力影响域（SOI）。
  2. 实现零空气阻力牛顿 6DoF 惯性飞行、起飞脱离大气层后直面巨大太阳的强光照与压迫感。
  3. 搭建无遮挡全景气泡穹顶飞船（彻底废弃实体 3D 油门推杆/摇杆，改用无杆裸手动态空中锚点手势操控）、嵌入式 3D 六向推力十字指示器、脚下透明着陆观察窗与喷口粒子反馈。
- **验收标准**：`./gradlew testDebugUnitTest assembleDebug` 通过；模拟器中起飞后能感受到纯牛顿惯性滑行与空间方向感。

## 里程碑 2：目标锁定、按住匹配速度与三阶段物理自动驾驶
- **实现目标**：
  1. 实现视野锥体目标锁定框，实时渲染目标名、距表面高度、青蓝/橙红径向速度与外圈切向漂移箭头。
  2. 实现按住**「匹配速度」**至相对速度归零（中央屏播报“速度已匹配”）。
  3. 实现严格按 $d_{\text{brake}}$ 公式驱动的**三阶段物理自动驾驶**（校准轨道 → 加速冲向目的地 → 发射反推火箭 → 自动驾驶完成）及随时一键中止；确保 `station_sun` 禁用自动驾驶。
  4. 搭建默认折叠的原生 PICO `Subwindow`（由左手掌心微菜单或 `M` 键按需呼出，零常驻视野遮挡）。
- **验收标准**：锁定公转中的星球开启自动驾驶，飞船能自主转向、消除侧漂、精准反推刹停在目标安全轨道高度。

## 里程碑 3：VR 防晕手动着陆、登船/离船仪式与球面闪现探索
- **实现目标**：
  1. 实现**降落模式**（保持第一人称座舱主视角不变，点亮船底俯视观察窗 + 重力法线自动扶正）与 4 条起落架弹簧缓冲着陆判定。
  2. 打通精简无缝物理闭环：**底部牵引光束登船直入驾驶位（砍掉舱内走廊步行） → 停稳后一键退出直接开舱落出船外**。
  3. 实现下船后的**球面选点闪现（默认，自动对齐球面法线 + Comfort Blink）**与设置面板可切换的**切平面平滑移动**、低重力跳跃及飞船距离信标。
- **验收标准**：在母星完成登船起飞，飞抵任意星球手动着陆并开舱下船闪现漫步，再走回船底牵引光束重新登船。

## 里程碑 4：小王子星域精修、3D 空间音频与大赛最终交付
- **实现目标**：
  1. 精细化 6 颗星球地标（猴面包树拱门与玻璃罩玫瑰、329 号星快转昼夜与路灯、碎星环、麦田深井岩洞与留声机狐狸、苍蓝外星青铜浑天仪）、太阳站露台木椅与暗影星蓝星草。
  2. 运行 `python3 tools/generate_stems.py` 并接入 `SpatialSymphonyEngine`（6 轨同相位空间音乐 + 0.8 声波测向混音 + 局部环境音 + 座舱物理音效）。
  3. 完成 6 颗主星信号收集、2 处隐藏彩蛋交互与集齐 6 段信号后的**星海合鸣终局演出**，以及 MR 透视模式切换。
- **验收标准**：完成全部 JUnit 4 单元测试；通过 `pico-cli` 在 PICO Emulator 全流程试玩并录制演示视频，输出 Release APK 与完整 `README.md`。

---

## 必须编写的 JUnit 4 单元测试清单
1. `ShipPhysicsAndAutopilotTest`：
   - 验证多天体 SOI 切换与重力平方反比衰减；
   - 验证牛顿惯性无阻力漂移与横向推力归一化；
   - 验证 `MatchVelocity` 在有限帧内将相对速度收敛至 `0`；
   - 验证三阶段自动驾驶的制动距离 $d_{\text{brake}}$ 阈值与阶段跃迁顺序。
2. `SurfaceLocomotionAndAudioTest`：
   - 验证球面选点闪现后身体 `Up` 向量与球心到落点法线严格一致；
   - 验证切平面平滑移动不偏离星球表面高度；
   - 验证声波测向夹角余弦与 `0.80` 混音增益阈值触发逻辑。

---

## 常用 `pico-cli` 与构建参考命令
```bash
# 1. 生成三轨/六轨同相位空间音频与音效
python3 tools/generate_stems.py

# 2. 仅在远程 devbox 运行单元测试并构建 Debug APK
./gradlew testDebugUnitTest assembleDebug

# 3. 将 APK 取回本机后，查看可用模拟器并安装启动
pico-cli emulator list
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.b612.echoes

# 4. 快捷演示模式启动（后续里程碑实现后可用）
adb shell am start -n com.b612.echoes/.platform.LaunchActivity --es demo_mode rose
adb shell am start -n com.b612.echoes/.platform.LaunchActivity --es demo_mode well
adb shell am start -n com.b612.echoes/.platform.LaunchActivity --es demo_mode sun_station
adb shell am start -n com.b612.echoes/.platform.LaunchActivity --es demo_mode finale
```
