# 02 · 飞行物理、三阶段自动驾驶、手动着陆与下船移动规格

## 1. 五阶段无缝状态机（砍掉舱内步行，无黑屏、无场景重载）

全局状态枚举 `GamePhase`：

1. **`ON_FOOT_SURFACE`（星球地表探索状态）**
   - 初始出生在 `planet_home` 起飞平台旁，面向飞船。
   - 默认移动方式为**球面选点闪现**，设置内可切换为**球面切平面平滑移动**。
   - HUD 显示方向信标：**`宇宙飞船 · XX m`**。
2. **`BOARDING_BEAM`（底部牵引光束直入驾驶座过渡，约 1.4s）**
   - 当飞船着陆停稳且底部舱门开启时，飞船正下方投影暖金色牵引光束圆柱。
   - 玩家步行/闪现进入光束圆柱或触发交互后自动启动：平滑取消地表重力，沿飞船局部 `+Y` 轴升入气泡座舱并直接平滑落座到驾驶位眼点 `(0, 0, 0)`，同步关闭底部舱门，**直接切入 `LANDED_IDLE`（就绪可起飞）**，彻底取消 `IN_CABIN` 舱内步行步骤。
3. **`LANDED_IDLE`（着陆停靠 / 就座待命状态）**
   - 登船完成或起落架触地压缩且相对地表速度 `< 0.5 m/s` 时处于停靠锁定（飞船随星球公转与自转同步运动，不滑动）。
   - 玩家可随时推起油门升空进入 `COCKPIT_FLIGHT`，或触发**「退出下船」**（轻捏/按键 `F` 或 `G`/掌心微菜单）直接进入 `DISEMBARKING`。
4. **`COCKPIT_FLIGHT`（第一人称 6DoF 驾驶与自动驾驶状态）**
   - 操作权完全交给飞船物理推进器；包含子状态 `FlightSubMode`：`MANUAL`（纯手动）、`MATCHING_VELOCITY`（按住匹配速度）、`AUTOPILOT_ALIGN` / `AUTOPILOT_ACCEL` / `AUTOPILOT_BRAKE`（三阶段物理自动驾驶）、`LANDING_ASSIST`（脚下透明圆窗与法线扶正开启）。
5. **`DISEMBARKING`（直接开舱离船过渡，约 1.3s）**
   - 在 `LANDED_IDLE` 状态下触发「退出下船」，底部圆形舱门立即向两侧滑开并点亮牵引光束，玩家沿飞船局部 `-Y` 轴顺重力平滑落出船外至地表起降平台，落地后无缝切回 `ON_FOOT_SURFACE`。

---

## 2. 球形重力场与天体公转物理 (`SphericalGravityField`)

- **天体运动**：每个天体 $i$ 沿自身轨道角速度 $\omega_i = \frac{2\pi}{T_i}$ 实时更新世界坐标 $\mathbf{P}_i(t)$ 与瞬时公转线速度 $\mathbf{V}_i(t)$。
- **主影响域判定（SOI）**：每帧计算飞船/玩家到所有天体球心的距离 $d_i = \|\mathbf{P} - \mathbf{P}_i\|$，在所有满足 $d_i \le R_{\text{SOI}, i}$ 的天体中选取半径最小的局部天体作为主参考系（否则参考系为 `sun` 或深空惯性系）。
- **重力加速度公式**：
  $$\mathbf{g}(\mathbf{P}) = -g_i \cdot \left(\frac{R_i}{\max(d_i, R_i)}\right)^2 \cdot \frac{\mathbf{P} - \mathbf{P}_i}{d_i}$$
  当 $d_i > R_{\text{SOI}, i}$ 时，该天体局部引力平滑衰减归零，进入纯牛顿惯性深空。

---

## 3. 牛顿 6DoF 惯性驾驶 (`ShipFlightPhysics`)

- **纯牛顿平移积分（无空气阻力，保留太空方向迷失感）**：
  - 局部六向推力输入 $\mathbf{u} = (u_x, u_y, u_z) \in [-1, 1]^3$（横向 $\sqrt{u_x^2 + u_z^2} > 1$ 时归一化）。
  - 世界系推力加速度：$\mathbf{a}_{\text{thrust}} = \mathbf{R}_{\text{ship}} \cdot (u_x a_{\max}, u_y a_{\max}, -u_z a_{\max})$，建议 $a_{\max} = 22.0\,\text{m/s}^2$（前向主推可设为 $28.0\,\text{m/s}^2$）。
  - 速度与位置更新（半隐式欧拉积分）：
    $$\mathbf{v}_{t+\Delta t} = \mathbf{v}_t + (\mathbf{a}_{\text{thrust}} + \mathbf{g}) \Delta t$$
    $$\mathbf{P}_{t+\Delta t} = \mathbf{P}_t + \mathbf{v}_{t+\Delta t} \Delta t$$
  - 深空无阻力，松开油门后飞船保持 $\mathbf{v}$ 持续漂移（安全速度上限设为 `160 m/s`）。
- **三轴姿态旋转与滚转模式**：
  - 默认模式：右摇杆输入 `(yaw, pitch)` 分别驱动绕飞船局部 `Y` 轴与 `X` 轴的角速度。
  - 滚转模式（`isRollMode == true`）：`yaw` 输入转为绕飞船局部 `Z` 轴的滚转（Roll）。
  - 施加适度角阻尼（如每帧衰减系数 `0.90`），防止失去角速度参考时无限高速自旋。

---

## 4. 目标锁定与相对速度 HUD (`AutopilotController`)

在屏幕前方（挡风玻璃空间层）沿飞船 `-Z` 视锥（夹角 `< 18°`）搜索距离最近的可锁定天体（排除 `station_sun` 与 `planet_shadow`），按下**「锁定目标」**后在目标外围渲染环形锁定框：

- **相对位置与相对速度**：
  $$\Delta \mathbf{P} = \mathbf{P}_{\text{target}} - \mathbf{P}_{\text{ship}}, \quad d = \|\Delta \mathbf{P}\| - R_{\text{target}}, \quad \hat{\mathbf{r}} = \frac{\Delta \mathbf{P}}{\|\Delta \mathbf{P}\|}$$
  $$\mathbf{v}_{\text{rel}} = \mathbf{v}_{\text{ship}} - \mathbf{v}_{\text{target}}$$
- **径向速度（显示数字 + 颜色编码）**：
  $$v_{\text{radial}} = \mathbf{v}_{\text{rel}} \cdot \hat{\mathbf{r}}$$
  - $v_{\text{radial}} > +0.5\,\text{m/s}$（正在靠近）：显示 **青蓝色**（如 `+18.4 m/s`）；
  - $v_{\text{radial}} < -0.5\,\text{m/s}$（正在远离）：显示 **橙红色**（如 `-12.1 m/s`）。
- **横向漂移速度与外圈箭头**：
  $$\mathbf{v}_{\text{tangent}} = \mathbf{v}_{\text{rel}} - v_{\text{radial}} \hat{\mathbf{r}}$$
  将 $\mathbf{v}_{\text{tangent}}$ 投影到飞船驾驶舱平面 `(Right, Up)`，当 $\|\mathbf{v}_{\text{tangent}}\| > 0.8\,\text{m/s}$ 时，在锁定框外圈对应方向渲染发光漂移指示箭头，长度随切向速率缩放。

---

## 5. 按住匹配速度 & 三阶段物理自动驾驶

### 5.1 核心救命键：按住匹配速度 (`Match Velocity`)
- 当锁定任一天体且持续按住**「匹配速度」**时，每帧计算期望速度变化 $\Delta \mathbf{v} = -\mathbf{v}_{\text{rel}}$。
- 推进器沿 $\Delta \mathbf{v}$ 方向施加最大反推加速度 $a_{\max}$：
  - 若 $\|\Delta \mathbf{v}\| \le a_{\max} \Delta t$，直接令 $\mathbf{v}_{\text{ship}} = \mathbf{v}_{\text{target}}$，触发短促刹停音效，中央屏显示**「速度已匹配」**。

### 5.2 三阶段物理自动驾驶 (`3-Stage Autopilot`)
锁定目标后点击**「自动驾驶」**开启，任意时刻点击**「中止自动驾驶」**或手动推拉摇杆/油门立即交还控制权。严禁瞬移，全程由推进器物理驱动，中央文字屏实时播报当前阶段：

1. **阶段 1：`第1阶段：校准飞行轨道`**
   - 姿态控制器平滑将飞船 `-Z` 机头对准 $\hat{\mathbf{r}}$；
   - 平移推进器反向抵消横向切向速度 $\mathbf{v}_{\text{tangent}}$，直至夹角 `< 3°` 且 $\|\mathbf{v}_{\text{tangent}}\| < 1.0\,\text{m/s}$。
2. **阶段 2：`第2阶段：加速冲向目的地`**
   - 持续对准目标方向并施加前向加速，实时计算安全停靠距离 $d_{\text{safe}} = R_{\text{target}} + 22.0\,\text{m}$ 与当前刹车所需距离（保留 `0.75` 推力安全余量）：
     $$d_{\text{brake}} = \frac{v_{\text{radial}}^2}{2 \cdot (0.75 \cdot a_{\max})} + d_{\text{safe}}$$
   - 当剩余球心距 $\|\Delta \mathbf{P}\| \le d_{\text{brake}}$ 时，自动切入第 3 阶段。
3. **阶段 3：`第3阶段：发射反推火箭`**
   - 全功率反向推进抵消 $\mathbf{v}_{\text{rel}}$（同步点亮窗边橙红色反推火焰粒子与低频轰鸣音效），直至 $\|\Delta \mathbf{P}\| \le d_{\text{safe}} + 3.0\,\text{m}$ 且 $\|\mathbf{v}_{\text{rel}}\| < 0.8\,\text{m/s}$。
4. **完成：`自动驾驶完成`**
   - 吸附匹配目标轨道速度，中央屏显示**「自动驾驶完成」** 2 秒后自动退出自动驾驶，交还手动控制。

---

## 6. VR 防晕手动着陆与起落架物理

- **VR 防晕着陆辅助（不切主相机视角）**：
  - 当飞船进入星球近地高度（$d < R_{\text{target}} \times 0.8$）时，HUD 提示开启**「降落模式」**。
  - 开启后：**保持玩家第一人称座舱主视角完全不变**，同时（1）点亮驾驶舱脚下中央的**船底实时俯视观察窗**；（2）开启**球面重力法线自动扶正**，平滑旋转飞船姿态使飞船底部 `-Y` 轴始终指向当前星球球心（玩家仍可自由控制水平平移、偏航和柔和下降速度）。
- **起落架与触地判定**：
  - 飞船底部配置 4 条带弹簧阻尼的起落架。
  - 触地瞬间检测垂直撞击速率 $v_{\text{impact}} = |\mathbf{v}_{\text{rel}} \cdot \hat{\mathbf{r}}|$：
    - $v_{\text{impact}} \le 7.5\,\text{m/s}$：**平稳着陆**，起落架压缩吸能、飞船局部 `-Y` 对齐地表法线并切入 `LANDED_IDLE`。
    - $v_{\text{impact}} > 7.5\,\text{m/s}$：**硬着陆反弹**，沿地表法线反弹并触发金属木框震动音效与火花特效，不强制死亡或重置，保持沉浸流畅。

---

## 7. 下船地表探索：球面选点闪现（默认）与平滑移动（可选）

### 7.1 默认模式：球面选点闪现 (`SphericalTeleport`)
- **交互触发**：
  - **无手柄手势**：抬起手掌并指尖捏合（`detectSpatialDragGesture`）从手部向前投射一条金色抛物线落点弧线，地面显示圆形落点光环，松开捏合即瞬移。
  - **手柄 / 模拟器**：前推左摇杆（或按住右键）显示抛物线落点光环，松开即瞬移。
- **球面防晕姿态对齐**：
  - 落点射线命中星球表面点 $\mathbf{P}_{\text{hit}}$ 时，计算新地表单位法线 $\hat{\mathbf{n}} = \text{normalize}(\mathbf{P}_{\text{hit}} - \mathbf{P}_{\text{planet}})$。
  - 执行 `0.15s` 柔和边缘暗场过渡（Comfort Blink），将玩家脚底坐标更新至 $\mathbf{P}_{\text{hit}}$，并将玩家身体局部上方向 `Up` 平滑对齐至 $\hat{\mathbf{n}}$（保留玩家水平朝向连续性），彻底杜绝微型球体行走眩晕。

### 7.2 设置可选：球面平滑移动 (`SphericalSmoothLocomotion`)
- 在右翼副窗**「探索移动设置」**中将移动模式切换为**「平滑移动」**后生效：
  - 二维移动输入 `(moveX, moveZ)` 投影到当前脚底切平面（垂直于 $\hat{\mathbf{n}}$），按行走速度 `3.5 m/s` 移动，每帧重新贴合星球表面高度并实时平滑插值对齐新的局部法线 $\hat{\mathbf{n}}$。
  - 同步提供**低重力跳跃**（沿 $\hat{\mathbf{n}}$ 方向施加起跳冲量，感受 0.25g 与 1.0g 的明显滞空差异）及**分段转向（30° Snap Turn）/ 连续转向**开关。
