# 06 · 电影级写实 PBR 美术方向与 3D 建模执行总提示词（以 `docs/references/` 为基准）

> **适用对象**：Codex / GPT-6.3 Astra 与所有后续 3D 资产构建/精修任务。
> **优先级声明**：本规范综合原 `code (2).md`（全视野无遮挡穹顶座舱覆盖指令）、`code (4).md`（照片级写实 PBR 与 Cycles 烘焙自检红线）以及最新产品决策（**砍掉舱内步行，登船直入驾驶座、退出直接下船**），并以 **`docs/references/`** 中的 25 张概念图为唯一视觉基准，优先级高于早期文档中的“Low-Poly 卡通 / 木质走廊船舱”描述。

---

## 一、核心美术方向与写实红线（绝不可违背）

1. **电影级写实微缩模型 PBR 质感（Photorealistic Film-Miniature Look Dev）**
   - **彻底拒绝玩具感、塑料感与 Low-Poly 卡通色块**。参考《星际拓荒》与实拍电影微缩模型的物理质感，在移动端 PICO OS 6 可稳定 60fps 的面数与显存预算内，依靠高质量法线贴图（Normal）、粗糙度贴图（Roughness）、金属度贴图（Metallic）与环境光遮蔽（AO）承载高精度微细节，而非盲目堆砌百万三角面。
   - **强制物理微瑕疵与材质表现**：
     - **飞船与座舱**：做旧拉丝深灰航天铝合金/铸铁、铆钉与焊缝边缘磨损（edge wear / abrasion）、氧化铜锈与拉丝黄铜管路/拨片、缝线磨损的干邑棕旧皮革扶手、哑光防眩光仪表金属漆面，避免死黑阴影（avoid crushed shadows）。
     - **星球与地貌**：风化砂岩、沙丘细风纹、赤陶玄武岩微孔与裂纹、陨石坑边缘扬尘、深槽 AO、冰川裂谷次表面青蓝透光、自然风吹麦浪，杜绝“过于干净的假 CGI 色块”。
2. **全视野无遮挡全景气泡座舱（>88%–90% 纯净视野）与彻底废弃实体飞行操纵杆**
   - 严格对标 `docs/references/02_spaceship_and_cockpit/02_cockpit_fpv_space_flight.jpg` 与 `03_cockpit_fpv_b612_landing.jpg` 的空间构图与材质质感，并**强制执行 `code (3).md` 无杆交互红线**。
   - **彻底废弃虚拟实体飞行操纵杆（高优先级覆盖概念图局部细节）**：即使概念图 `02_cockpit_fpv_space_flight.jpg` 扶手旁画有小拨杆，**严禁在 `Sahara.glb` 座舱内建模任何 3D 虚拟油门推杆、升降拨杆、飞行摇杆或滚转拨片**！左右扶手与侧台保持做旧皮革与平齐暗铁/铜管饰面，为无杆裸手“随处捏合即原点（Dynamic Air-Anchor）”留出零视觉干扰、零穿模冲突的纯粹操作空间。
   - **彻底移除粗壮木质舷窗框架、A 柱与舱内步行走廊**；仅在视野最外圈保留一条纤细的深铁气泡穹顶外框（正前方玻璃区域保持完全镂空，严禁放置半透明挡风面片遮挡深空与星空粒子）。
   - **实体控制台压低至腰部以下**（顶部位于视平线 `-26°` 以下）：
     - 顶部正中：极窄倾斜暗色 OLED 状态屏（`LOCK: B-612 | DIST | RADIAL`）；
     - 仪表台正中凹槽：内嵌发光橙金色 3D 六向推力十字指示器；
     - 两侧斜切金属面板：做旧航天铝/暗铁面板、微弱琥珀指示灯、黄铜拨动开关装饰排、铜质管路与做旧干邑棕皮革扶手（**无凸起操纵杆**）；
     - 驾驶员脚下正中：大直径圆形金属镶边**透明船底着陆观察窗**（中间完全镂空透视下方星球地表与起落架滑橇，用于 VR 防晕手动降落）。
   - **极简 HUD + 折叠式交互**：飞行时无常驻左右大玻璃浮窗；仅保留目标锁定细线青色断口圆环、OLED 条、捏合时临时显现的动态锚点细矢量线，以及按需呼出的左手掌心微菜单 / 默认折叠的原生 PICO `Subwindow`。
3. **精简登船/离船结构与零座椅视野遮挡（已砍掉 `IN_CABIN` 舱内步行）**
   - 飞船外型全面升级为新版「沙漠号 (THE DESERT)」短圆紧凑球形舱体 + 前半球巨型全景气泡玻璃穹顶（严格对齐 `01_spaceship_exterior_sun_b612.jpg` 与 `04_spaceship_three_view_the_desert.jpg` 三视图）。
   - **彻底解决登船时座椅挡住视野问题**：严禁登船路径从高背实心座椅正后方升起再穿模穿过靠背。底部圆形滑门（`PortDoor` / `StarDoor`）应与紧凑座舱地板直接衔接；登船/离船期间 `Pilot` 座椅节点自动向后下方收折滑移（并保持低背流线轮廓、无遮挡头枕高塔），让玩家沿牵引光束垂直升入开放全景气泡穹顶时眼前 100% 开阔无遮挡，落座 `(0, 0, 0)` 后座椅从后下方平滑归位。

---

## 二、Blender 自动化建模与 GLB 烘焙红线（防止引擎内发灰）

1. **模块化无头构建**：每个资产使用独立 Blender Python (`bpy`) 脚本构建，终端以 `/Applications/Blender.app/Contents/MacOS/Blender -b -t 5 --python-exit-code 1 --python <script>` 运行，同时保存可编辑 `.blend` 源文件与导出 `.glb`。
2. **禁止未烘焙程序化节点直出 GLB**：所有 Blender 程序化着色器节点导出 `.glb` 前，必须完成干净 UV 展开并将 `BaseColor / Roughness / Metallic / Normal / Emissive` **完整烘焙为标准图像纹理**（或通过无缝 3D 球面算法直接烘焙无接缝 1K–2K 纹理）并打包进 `.glb`；法线与 ORM 贴图必须保持无损 PNG，避免 JPEG 压缩破坏法线。
3. **统一坐标系与运行时命名契约**（glTF 导出 `export_yup=True`，即 Blender `(x, y, z)` → PICO SDK `(x, z, -y)`，Y-Up、`-Z` 朝前、1 单位 = 1 米）：
   - **飞船 `app/src/main/assets/sahara/Sahara.glb`**：
     - 驾驶员眼点精准位于 `(0, 0, 0)`；起落架脚底与独立子节点 `Harbor` 木质平台甲板精准位于 glTF `y = -4.20m`（Blender `z = -4.20m`）。
     - 必需保留的具名节点：`Hull`、`Cabin`、`Rail`、`Pilot`、`PortDoor`、`StarDoor`、`Harbor`（运行时由 `CockpitBuilder` 拆离 `Harbor` 锚定到母星表面，并驱动 `PortDoor`/`StarDoor` 沿局部 X 轴 `±1.12m` 滑移）。
   - **全星系 8 个天体 `app/src/main/assets/worlds/*.glb`**：
     - 全部按**单位半径 `R = 1.0`** 构建（运行时由 `SolarSystemScene` 按 `SolarSystemConfig` 半径缩放），核心地标置于北极 `+Z`（glTF `+Y`）或指定纬度，避免与相邻星体/着陆点穿模。
     - B-612 玫瑰星猴面包树根拱门净空须 `≥ 0.55` 单位半径（缩放 ×22m 后 `≥ 12m`）。
     - 撒哈拉母星北极停机台地须在主停机位保持平整微凹（`r ≈ 0.996`），确保与 `Harbor` 无 Z-fighting。

---

## 三、强制视觉自检闭环（执行纪律）

1. **导出后重新导入校验（严禁只看未导出 `.blend`）**：每次导出 `.glb` 后，必须在空白 Blender 场景中 `import_scene.gltf` 重新加载实际交付的 `.glb`，打标准太阳暖主光 + 深空冷蓝轮廓光渲染 Cycles 预览图，确保颜色、金属度、粗糙度、透明与自发光与引擎内一致、无发灰或贴图丢失。
2. **资产检查机位要求**：
   - **飞船 `Sahara.glb`（至少 4 个固定机位）**：
     1. `Exterior`（外景 3/4 视角，对照 `02_spaceship_and_cockpit/01_spaceship_exterior_sun_b612.jpg`）
     2. `BridgeFPV`（眼点 `(0,0,0)` 第一人称平视，验证 >90% 无遮挡全景视野与低位控制台，对照 `02_cockpit_fpv_space_flight.jpg`）
     3. `LandingView`（眼点微俯视控制台与脚下圆形着陆观察窗，对照 `03_cockpit_fpv_b612_landing.jpg`）
     4. `ConsoleDetail` / `Underside`（仪表台材质磨损特写 + 底部圆舱门与 4 条弹簧滑橇起落架）
   - **每颗主星（双图对照）**：
     1. `<Planet>_sphere.png` → 逐项对比 `docs/references/03_planets_full_sphere/<id>_sphere.jpg`（整体球体轮廓、配色、地标比例、光影层次）
     2. `<Planet>_surface.png` → 逐项对比 `docs/references/04_planets_surface_closeup/<id>_surface.jpg`（近景道具结构、PBR 磨损质感、是否穿模/浮空/塑料感）
   - **两大彩蛋（双机位对照）**：
     - 分别对比 `docs/references/06_easter_eggs/01_station_sun_44th_sunset.jpg` 与 `02_hidden_asteroid_boa_fox.jpg`。
3. **诚实挑刺与迭代**：每次审图必须写明具体缺陷（塑料感、比例失调、贴图拉伸、穿模、遮挡视野等）并立即修复，质量优先于速度。

---

## 四、全资产概念图索引、当前状态与 Codex / GPT-6.3 Astra 精修清单

| 资产路径 | 概念图基准（`docs/references/`） | 脚本路径 | 当前状态 | 后续 Codex / GPT-6.3 Astra 电影级精修重点 |
| :--- | :--- | :--- | :--- | :--- |
| `assets/sahara/Sahara.glb` | `02_spaceship_and_cockpit/01..04.jpg` | `tools/ship/` | **待按新版「沙漠号」三视图全面重塑** | 严格对齐 `01_spaceship_exterior_sun_b612.jpg` 与 `04_spaceship_three_view_the_desert.jpg`（短圆紧凑氧化铜铁球形舱体、前半球巨型无遮挡全景气泡穹顶、后掠短翼与翼尖荚舱、4 联侧置铜铁推进筒 + 1 中央尾喷、垂直铜铁尾翼、4 条暴露弹簧滑橇起落架、精细低位皮革金属控制台/3D推力十字/脚下圆窗、可收折低背座椅零视野遮挡，PICO 预算 ≤80K 三角面） |
| `assets/worlds/PlanetHome.glb` | `03/01_..._sphere.jpg`, `04/01_..._surface.jpg`, `05/01_..._panorama.jpg` | `tools/worlds/planet_home.py` | **高保真可玩占位**（风蚀沙丘 + 铁皮维修棚/雷达锅/三塔/风向袋） | 更写实层理砂岩悬崖雕刻、铁皮棚内部工作台与破损铁皮细节、真实沙丘锐利背风坡阴影与精细车辙 |
| `assets/worlds/PlanetRose.glb` | `03/02_..._sphere.jpg`, `04/02_..._surface.jpg`, `05/02_..._panorama.jpg` | `tools/worlds/planet_rose.py` | **高保真可玩占位**（赤陶岩 + 盘绕猴面包树根拱门 + 干砌石墙 + 铁铲 + 3熔岩火山 + 玻璃罩红玫瑰） | 高精度雕塑感老树皮裂纹与青苔过渡、更自然的多瓣丝绒红玫瑰、高通透玻璃罩边缘高光、细腻火山灰与碎石过渡 |
| `assets/worlds/PlanetTwilight.glb` | `03/03_..._sphere.jpg`, `04/03_..._surface.jpg`, `05/03_..._panorama.jpg` | `tools/worlds/planet_twilight.py` | **接近终版**（深陨石坑玄武岩 + 维多利亚铸铁路灯 + 木屋 + 木梯 + 石凳 + 铁火盆） | 铸铁卷草雕花精细化、木屋瓦楞铁锈渍与木板缝隙深化、玄武岩碎石层次与暖光泛光烘托 |
| `assets/worlds/PlanetRing.glb` | `03/04_..._sphere.jpg`, `04/04_..._surface.jpg`, `05/04_..._panorama.jpg` | `tools/worlds/planet_ring.py` | **接近终版**（金脉岩星 + 羽化闪烁星尘环/齿轮/账页/金矿 + 黄铜天平/望远镜/木箱/六分仪） | 天平微雕花纹与真实链节、古旧账页手写墨迹贴图、星尘环多层次深度感与金矿晶面微高光 |
| `assets/worlds/PlanetWell.glb` | `03/05_..._sphere.jpg`, `04/05_..._surface.jpg`, `05/05_..._panorama.jpg` | `tools/worlds/planet_well.py` | **高保真可玩占位**（Alpha-Mask 金黄麦球 + 石砌古井/绞盘木桶 + 石矮墙 + 帆布风车） | 实机发现 Filament 强逆光剪影下矩形麦穗卡边会显露方形外廓：精修时改用锥形细麦簇网格或紧贴麦穗轮廓的裁边多边形，并深化风车木瓦与井水倒影 |
| `assets/worlds/PlanetRidge.glb` | `03/06_..._sphere.jpg`, `04/06_..._surface.jpg`, `05/06_..._panorama.jpg` | `tools/worlds/planet_ridge.py` | **高保真可玩占位**（雪山冰川裂谷 + 锈铜穹顶天文台/黄铜望远镜 + 巨型青铜日晷 + 两座风向哨塔 + 地图桌） | 冰川透蓝冰棱锐利雕刻与冰裂纹次表面感、锈铜穹顶铆钉片与铜绿渐变、青铜日晷罗马数字浮雕、跨裂谷木桥与铁栏杆细节 |
| `assets/worlds/StationSun.glb` | `06_easter_eggs/01_station_sun_44th_sunset.jpg` | `tools/worlds/station_sun.py` | **高保真可玩占位**（焦黑浮岩 + 木板悬空露台/锈铁护板/绳栏 + 停机坪 + 独椅/望远镜/落地钟/咖啡杯/黄铜留声机/天线） | 落地钟玻璃表盘与雕花木柜、黄铜留声机弯曲大喇叭精细造型、木板做旧缝隙与焦岩烤痕细节 |
| `assets/worlds/PlanetShadow.glb` | `06_easter_eggs/02_hidden_asteroid_boa_fox.jpg` | `tools/worlds/planet_shadow.py` | **高保真可玩占位**（蛇吞象轮廓小行星 + 复古双翼机 + 守望小狐狸 + 暖光提灯 + 短波电台 + 玻璃罩灯 + 速写本） | 蛇吞象岩壁大象耳/象牙浮雕精雕、复古双翼机帆布肋骨与星形发动机细节、毛绒写实感小狐狸雕塑与草丛微细节 |
