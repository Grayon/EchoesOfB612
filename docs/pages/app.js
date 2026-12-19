(() => {
  "use strict";

  /* =========================================================================
     1. Authentic Worlds & Darkroom Palette Registry
        (SolarSystemConfig.kt · Signals.kt · SignalAlbum.kt · score.py)
     ========================================================================= */
  const WORLDS = [
    {
      id: "planet_home",
      index: 0,
      roman: "I",
      code: "SAHARA",
      name: "撒哈拉母星",
      frTitle: "Le Désert Natal · 弦乐 · 启航星火",
      freq: 310.0,
      orbit: 310,
      radius: 55,
      gravity: "9.8 m/s² (1.0g)",
      period: 240,
      spin: 150,
      landmark: "泊位罗盘与木栈桥",
      note: "发动机重新轰鸣的那一刻，沙漠的风又吹向了群星。",
      prose: "温暖金黄沙丘、篝火与木石起飞栈桥。自转（150s）快于公转（240s），巨阳自沙海地平线缓缓升落；步入船底金色牵引光束，1.6 秒直入全景气泡座舱。",
      panoramaImg: "./references/05_planets_wide_panorama/01_planet_home_sahara_panorama.jpg",
      captureImg: "./design/assets/pier.jpg",
      bgHex: [22, 16, 11],
      auraRgba: [194, 132, 68, 0.22],
      inkColor: "#d8aa72",
      harmonics: [1, 1.5, 2.0, 3.0],
      waveSpeed: 1.15,
      hidden: false
    },
    {
      id: "planet_rose",
      index: 1,
      roman: "II",
      code: "B-612",
      name: "B-612 玫瑰星",
      frTitle: "La Rose sous Globe · 八音盒 · 玫瑰星露",
      freq: 420.0,
      orbit: 420,
      radius: 22,
      gravity: "3.9 m/s² (0.4g)",
      period: 300,
      spin: 150,
      landmark: "玻璃罩红玫瑰与猴面包树拱门",
      note: "有些花朵之所以独一无二，只因为有人曾为她耗费过时间。",
      prose: "赤陶色微型小行星，三座冒烟的齐膝小火山与净空逾 12 米的天然猴面包树根拱门，山巅微裂玻璃罩下盛放着独一无二的红玫瑰。",
      panoramaImg: "./references/05_planets_wide_panorama/02_planet_rose_b612_panorama.jpg",
      captureImg: "./design/assets/rose.jpg",
      bgHex: [25, 14, 16],
      auraRgba: [184, 102, 102, 0.24],
      inkColor: "#c97b78",
      harmonics: [1, 2.0, 2.75, 4.0],
      waveSpeed: 1.6,
      hidden: false
    },
    {
      id: "planet_twilight",
      index: 2,
      roman: "III",
      code: "AST-329",
      name: "329 号点灯人星",
      frTitle: "L’Allumeur de Réverbères · 口琴 · 黄昏灯芯",
      freq: 510.0,
      orbit: 510,
      radius: 15,
      gravity: "2.5 m/s² (0.25g)",
      period: 340,
      spin: 25,
      landmark: "极速自转山巅铸铁路灯",
      note: "忠于一盏灯的人，其实一直在替整片宇宙守夜。",
      prose: "全星系最小天体，每 25 秒便完成一轮白昼与星夜的交替；山巅复古铸铁路灯向深空投出温暖琥珀光柱，赤道外围悬浮三道星光细环。",
      panoramaImg: "./references/05_planets_wide_panorama/03_planet_twilight_329_panorama.jpg",
      captureImg: "./design/assets/cruise.jpg",
      bgHex: [21, 17, 13],
      auraRgba: [198, 142, 74, 0.21],
      inkColor: "#d6a463",
      harmonics: [1, 1.33, 2.0, 2.5],
      waveSpeed: 2.0,
      hidden: false
    },
    {
      id: "planet_ring",
      index: 3,
      roman: "IV",
      code: "RING-04",
      name: "328 号碎星环",
      frTitle: "L’Anneau d’Or · 竖琴 · 星尘韵律",
      freq: 620.0,
      orbit: 620,
      radius: 28,
      gravity: "4.9 m/s² (0.5g)",
      period: 400,
      spin: 110,
      landmark: "金脉陨石环带与黄铜星秤",
      note: "星星不属于任何账本，它们只属于仰望夜空的人。",
      prose: "倾角 25° 的岩质小行星被高速旋转的金色碎石环带环抱，地表散落着商人的巨型黄铜秤砣与微光星晶，穿环掠过时尽显无重力失重美学。",
      panoramaImg: "./references/05_planets_wide_panorama/04_planet_ring_328_panorama.jpg",
      captureImg: "./design/assets/brake.jpg",
      bgHex: [20, 18, 15],
      auraRgba: [206, 174, 124, 0.19],
      inkColor: "#dec08e",
      harmonics: [1, 1.25, 1.5, 2.0, 3.0],
      waveSpeed: 1.85,
      hidden: false
    },
    {
      id: "planet_well",
      index: 4,
      roman: "V",
      code: "WELL-05",
      name: "麦田深井星",
      frTitle: "Le Puits dans les Blés · 尼龙吉他 · 狐狸星铃",
      freq: 740.0,
      orbit: 740,
      radius: 40,
      gravity: "6.8 m/s² (0.7g)",
      period: 460,
      spin: 185,
      landmark: "金色麦浪与古井水镜留声机",
      note: "沙漠之所以美丽，是因为它在某个角落里藏着一口井。",
      prose: "风吹金黄麦浪与沙丘交错，直径 14 米的石砌古井直通星光水镜洞窟；井壁留有箱中绵羊手绘痕迹，井底黄铜留声机低吟着温暖木吉他。",
      panoramaImg: "./references/05_planets_wide_panorama/05_planet_well_wheat_panorama.jpg",
      captureImg: "./design/assets/well.jpg",
      bgHex: [19, 17, 12],
      auraRgba: [182, 148, 84, 0.21],
      inkColor: "#cdb078",
      harmonics: [1, 1.5, 2.0, 2.5],
      waveSpeed: 1.4,
      hidden: false
    },
    {
      id: "planet_ridge",
      index: 5,
      roman: "VI",
      code: "RIDGE-06",
      name: "330 号苍蓝观测星",
      frTitle: "L’Observatoire Lointain · 大提琴 · 远航坐标",
      freq: 880.0,
      orbit: 880,
      radius: 48,
      gravity: "8.8 m/s² (0.9g)",
      period: 540,
      spin: 240,
      landmark: "冰川高脊与青铜浑天仪",
      note: "所有永恒的地图，最终都指向那片会笑的星空。",
      prose: "星系最外缘的静谧雪脊世界，锈铜天文台与巨型青铜浑天仪伫立山巅；主指针无声指向炽热巨阳，也暗示着背阳本影里的隐秘坐标。",
      panoramaImg: "./references/05_planets_wide_panorama/06_planet_ridge_330_panorama.jpg",
      captureImg: "./design/assets/cockpit.jpg",
      bgHex: [15, 15, 20],
      auraRgba: [142, 136, 158, 0.18],
      inkColor: "#bfB6a8",
      harmonics: [0.5, 1.0, 1.5, 2.0],
      waveSpeed: 1.05,
      hidden: false
    },
    {
      id: "station_sun",
      index: 6,
      roman: "44",
      code: "SUN-44",
      name: "第 44 次日落站",
      frTitle: "Le Quarante-Quatrième Coucher · 六轨留声机秘境",
      freq: 178.0,
      orbit: 178,
      radius: 6.2,
      gravity: "人工重力木石甲板",
      period: 95,
      spin: 0,
      landmark: "极近轨日冕悬空露台与独椅",
      note: "把椅子挪近一点，今天的日落还能再听一次。",
      prose: "距太阳表面耀斑层仅 38 米、95 秒极速公转的木石黄铜悬空露台。踏上甲板，翻滚烈日填满整片视野，孤椅旁循环流淌着完整的六声部合奏。",
      notice: "隐藏频段 178.0 kHz · 强太阳磁场干扰：自动驾驶禁用，仅支持纯手动切向靠泊",
      panoramaImg: "./references/06_easter_eggs/01_station_sun_44th_sunset.jpg",
      captureImg: "./design/assets/station.jpg",
      bgHex: [27, 16, 10],
      auraRgba: [214, 124, 58, 0.26],
      inkColor: "#dfa068",
      harmonics: [0.5, 1, 1.25, 1.5, 2.0, 3.0],
      waveSpeed: 2.2,
      hidden: true
    },
    {
      id: "planet_shadow",
      index: 7,
      roman: "613",
      code: "B-613",
      name: "B-613 暗影星",
      frTitle: "L’Écharpe dans l’Ombre · 外星本影秘境",
      freq: 990.0,
      orbit: 990,
      radius: 12,
      gravity: "2.0 m/s² (0.2g)",
      period: 540,
      spin: 100,
      landmark: "蛇吞象小行星、双翼机与金色围巾",
      note: "黑暗里有一小截金色，在替远行的人指路。",
      prose: "与 330 号外星保持同步角速度，永恒潜伏在背阳本影圆锥深处。唯有驶入黑暗并开启座舱大灯，方能照亮蓝星草地上的旧双翼机与飘动围巾。",
      notice: "隐藏频段 990.0 kHz · 外星本影遮蔽：需开启飞船大灯近距探测显形",
      panoramaImg: "./references/06_easter_eggs/02_hidden_asteroid_boa_fox.jpg",
      captureImg: "./design/assets/shadow.jpg",
      bgHex: [13, 13, 16],
      auraRgba: [164, 146, 118, 0.17],
      inkColor: "#c9b38c",
      harmonics: [1, 1.414, 2.0, 2.828],
      waveSpeed: 1.3,
      hidden: true
    }
  ];

  const PRIMARY_WORLDS = WORLDS.slice(0, 6);
  const FREQ_MIN = 178.0;
  const FREQ_MAX = 990.0;

  /* =========================================================================
     2. Authentic Postcard Ink Studies (Ported directly from SignalAlbum.kt)
     ========================================================================= */
  function buildPostcardSVG(index, ink) {
    const els = [];
    const tx = (x) => (50 + x * 0.44).toFixed(1);
    const ty = (y) => (50 + y * 0.92).toFixed(1);
    const line = (x1, y1, x2, y2, w = 1.25) =>
      els.push(`<line x1="${tx(x1)}" y1="${ty(y1)}" x2="${tx(x2)}" y2="${ty(y2)}" stroke="${ink}" stroke-width="${w}" stroke-linecap="round"/>`);
    const oval = (x, y, w, h, sw = 1.2) => {
      const cx = (50 + (x + w / 2) * 0.44).toFixed(1);
      const cy = (50 + (y + h / 2) * 0.92).toFixed(1);
      const rx = ((w / 2) * 0.44).toFixed(1);
      const ry = ((h / 2) * 0.92).toFixed(1);
      els.push(`<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" fill="none" stroke="${ink}" stroke-width="${sw}"/>`);
    };
    const dot = (x, y, r = 2.2) =>
      els.push(`<circle cx="${tx(x)}" cy="${ty(y)}" r="${r}" fill="${ink}"/>`);

    if (index === 0) {
      oval(-30, -30, 60, 60);
      oval(-23, -23, 46, 46, 0.9);
      for (let i = 0; i < 8; i++) {
        const a = (i * Math.PI) / 4;
        line(Math.cos(a) * 26, Math.sin(a) * 26, Math.cos(a) * 33, Math.sin(a) * 33, 1.0);
      }
      line(-12, 17, 1, 4, 1.3);
      line(-12, 17, -3, -3, 1.3);
      line(1, 4, 12, -17, 2.0);
      line(-3, -3, 12, -17, 1.2);
    } else if (index === 1) {
      oval(-26, 25, 52, 8);
      els.push(`<path d="M ${tx(-22)} ${ty(27)} L ${tx(-22)} ${ty(-12)} A 10 20 0 0 1 ${tx(22)} ${ty(-12)} L ${tx(22)} ${ty(27)}" fill="none" stroke="${ink}" stroke-width="1.3"/>`);
      line(0, 26, -2, -2, 1.3);
      line(0, 15, 11, 8, 1.2);
      line(-1, 11, -11, 4, 1.2);
      oval(-10, -16, 20, 14, 1.3);
      oval(-6, -13, 12, 9, 1.0);
    } else if (index === 2) {
      line(0, -2, 0, 31, 1.9);
      line(-12, 32, 12, 32, 1.9);
      line(-14, -22, 14, -22, 1.6);
      for (const s of [-1, 1]) {
        line(13 * s, -22, 8 * s, -3, 1.2);
        line(13 * s, -22, 0, -33, 1.2);
        line(0, -3, 8 * s, -3, 1.2);
        line(22 * s, -14, 34 * s, -17, 1.0);
      }
      dot(0, -12, 3.0);
    } else if (index === 3) {
      oval(-24, -24, 48, 48, 1.35);
      oval(-48, -10, 96, 20, 1.2);
      oval(-41, -7, 82, 14, 0.9);
      dot(34, 8, 2.3);
    } else if (index === 4) {
      oval(-24, 6, 48, 13);
      oval(-24, 21, 48, 13);
      for (const x of [-19, 19]) {
        line(x, 11, x, -18, 1.6);
        line(x, -18, 0, -34, 1.3);
      }
      line(-28, -17, 28, -17, 1.4);
      line(0, -15, 0, 12, 1.1);
      for (const x of [-24, 24]) line(x, 12, x, 27, 1.3);
    } else if (index === 5) {
      oval(-28, -28, 56, 56, 1.35);
      oval(-11, -28, 22, 56, 1.05);
      oval(-28, -8, 56, 16, 1.05);
      line(-24, 25, 24, -25, 1.6);
      line(-14, 32, 14, 32, 1.6);
    } else if (index === 6) {
      els.push(`<path d="M ${tx(-32)} ${ty(6)} A 14 28 0 0 1 ${tx(32)} ${ty(6)}" fill="none" stroke="${ink}" stroke-width="1.6"/>`);
      for (let i = 0; i <= 6; i++) {
        const a = (Math.PI * i) / 6;
        line(36 * Math.cos(a), 6 - 30 * Math.sin(a), 44 * Math.cos(a), 6 - 36 * Math.sin(a), 1.1);
      }
      for (let i = 0; i < 4; i++) {
        line(-38 + i * 7, 13 + i * 6, 38 - i * 7, 13 + i * 6, 1.1);
      }
    } else {
      let d1 = "";
      let d2 = "";
      for (let i = -38; i <= 38; i += 4) {
        const y1 = -6 + 11 * Math.sin(i * 0.11);
        const y2 = 6 + 11 * Math.sin(i * 0.11);
        d1 += (i === -38 ? "M " : "L ") + `${tx(i)} ${ty(y1)} `;
        d2 += (i === -38 ? "M " : "L ") + `${tx(i)} ${ty(y2)} `;
      }
      els.push(`<path d="${d1}" fill="none" stroke="${ink}" stroke-width="1.4" stroke-linecap="round"/>`);
      els.push(`<path d="${d2}" fill="none" stroke="${ink}" stroke-width="1.4" stroke-linecap="round"/>`);
    }

    return `<svg viewBox="0 0 100 100" aria-hidden="true">${els.join("")}</svg>`;
  }

  /* =========================================================================
     3. 90 BPM / 24-Beat Score Synthesizer (Web Audio API, Muted by default)
        Transcribed directly from tools/music/score.py
     ========================================================================= */
  const SCORE = {
    planet_rose: [
      [0.035, 1.32, 76, 0.86], [1.495, 0.49, 79, 0.64], [2.034, 1.68, 81, 0.93],
      [4.035, 1.18, 79, 0.80], [5.445, 0.47, 76, 0.62], [6.021, 1.22, 74, 0.74],
      [7.607, 0.28, 71, 0.43], [8.042, 1.35, 76, 0.77], [9.538, 0.43, 74, 0.59],
      [10.049, 0.82, 71, 0.71], [11.484, 0.46, 74, 0.47], [12.025, 1.48, 72, 0.85],
      [13.507, 0.46, 71, 0.50], [14.03, 1.35, 69, 0.66], [15.477, 0.42, 72, 0.46],
      [16.016, 1.12, 76, 0.83], [17.251, 0.19, 79, 0.49], [17.508, 0.45, 81, 0.70],
      [18.037, 1.08, 84, 0.92], [19.5, 0.45, 83, 0.51], [20.04, 1.32, 81, 0.80],
      [21.5, 0.46, 79, 0.64], [22.037, 1.56, 74, 0.72]
    ],
    planet_home: [
      [0.0, 4.0, 53, 0.62], [0.0, 4.0, 60, 0.56], [0.0, 4.0, 64, 0.60],
      [4.0, 4.0, 55, 0.58], [4.0, 4.0, 62, 0.55], [4.0, 2.0, 64, 0.52], [6.0, 2.0, 67, 0.56],
      [8.0, 4.0, 52, 0.56], [8.0, 4.0, 59, 0.58], [8.0, 2.0, 67, 0.52], [10.0, 2.0, 62, 0.54],
      [12.0, 4.0, 57, 0.58], [12.0, 4.0, 60, 0.64], [12.0, 4.0, 64, 0.54],
      [16.0, 4.0, 53, 0.68], [16.0, 2.1, 60, 0.56], [18.0, 2.0, 64, 0.60], [16.0, 4.0, 69, 0.68],
      [20.0, 4.0, 55, 0.58], [20.0, 2.0, 60, 0.54], [22.0, 2.0, 59, 0.48], [20.0, 4.0, 67, 0.54]
    ],
    planet_twilight: [
      [0.93, 1.33, 60, 0.54], [2.39, 1.42, 64, 0.69], [4.88, 0.70, 62, 0.45],
      [5.58, 1.66, 59, 0.67], [7.97, 1.35, 55, 0.53], [9.27, 0.55, 59, 0.60],
      [9.82, 1.70, 62, 0.69], [11.94, 1.11, 64, 0.70], [13.03, 0.84, 67, 0.71],
      [13.9, 1.35, 64, 0.63], [16.49, 0.59, 60, 0.41], [17.05, 1.39, 64, 0.66],
      [18.44, 1.17, 67, 0.73], [19.94, 1.81, 62, 0.65], [21.8, 1.47, 59, 0.53]
    ],
    planet_ring: [
      [0.49, 1.3, 60, 0.53], [1.02, 1.4, 64, 0.57], [1.74, 1.1, 69, 0.42],
      [2.82, 1.3, 72, 0.52], [3.21, 1.4, 76, 0.65], [3.49, 1.3, 79, 0.45],
      [4.57, 1.5, 62, 0.52], [5.01, 1.5, 67, 0.57], [5.82, 1.3, 71, 0.45],
      [6.55, 1.4, 67, 0.50], [7.01, 1.6, 71, 0.55], [7.36, 1.4, 76, 0.59],
      [8.49, 1.5, 59, 0.56], [9.01, 1.5, 62, 0.52], [9.74, 1.5, 67, 0.48],
      [10.51, 1.3, 71, 0.53], [10.83, 1.5, 74, 0.60], [11.18, 1.5, 79, 0.55],
      [12.51, 1.4, 64, 0.55], [13.01, 1.8, 69, 0.61], [14.48, 1.3, 67, 0.51],
      [15.07, 1.1, 60, 0.42], [15.45, 1.2, 69, 0.50], [15.84, 1.6, 79, 0.68],
      [16.58, 1.4, 72, 0.53], [17.04, 1.9, 76, 0.56], [18.48, 1.5, 81, 0.54],
      [18.82, 1.7, 79, 0.52], [19.2, 1.4, 76, 0.56], [20.52, 1.6, 62, 0.59],
      [21.03, 1.7, 67, 0.55], [22.52, 1.2, 71, 0.56], [23.01, 1.6, 67, 0.50]
    ],
    planet_well: [
      [0.0, 1.34, 53, 0.72], [0.54, 1.2, 60, 0.52], [1.0, 0.73, 64, 0.60], [2.04, 0.81, 53, 0.56], [3.03, 0.78, 64, 0.62],
      [4.0, 1.7, 50, 0.75], [4.47, 0.92, 55, 0.48], [4.99, 1.04, 59, 0.58], [6.48, 1.12, 50, 0.66], [7.02, 0.64, 59, 0.54],
      [8.0, 1.51, 52, 0.74], [8.51, 1.15, 59, 0.55], [9.04, 0.74, 62, 0.52], [10.02, 1.32, 52, 0.64], [10.55, 0.84, 59, 0.55],
      [12.0, 1.77, 45, 0.75], [12.48, 1.35, 52, 0.50], [12.98, 1.33, 60, 0.58], [14.53, 1.13, 45, 0.64], [15.04, 0.86, 60, 0.54],
      [16.0, 1.77, 53, 0.78], [16.48, 1.11, 57, 0.54], [17.02, 1.04, 60, 0.58], [18.04, 1.43, 53, 0.70], [19.04, 0.84, 64, 0.64],
      [20.0, 1.8, 50, 0.76], [20.49, 1.34, 55, 0.56], [21.01, 0.94, 60, 0.60], [22.04, 1.52, 50, 0.64], [22.56, 1.13, 55, 0.54]
    ],
    planet_ridge: [
      [0.0, 3.3, 41, 0.85], [3.34, 0.58, 48, 0.45], [3.94, 3.0, 43, 0.82],
      [6.93, 1.0, 47, 0.58], [7.91, 3.47, 40, 0.84], [11.34, 0.61, 43, 0.52],
      [11.91, 3.27, 45, 0.88], [15.16, 0.77, 43, 0.55], [15.92, 3.17, 41, 0.90],
      [19.07, 0.86, 45, 0.60], [19.9, 2.07, 43, 0.88], [21.93, 1.73, 50, 0.64]
    ]
  };

  function midiToFreq(m) {
    return 440 * Math.pow(2, (m - 69) / 12);
  }

  class B612RadioSynth {
    constructor() {
      this.ctx = null;
      this.enabled = false;
      this.master = null;
      this.staticGain = null;
      this.staticFilter = null;
      this.stemGains = {};
      this.timer = null;
      this.beatSec = 60 / 90;
      this.loopBeats = 24;
      this.startTime = 0;
      this.lastBeat = -0.05;
    }

    init() {
      if (this.ctx) return;
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      this.ctx = ctx;

      this.master = ctx.createGain();
      this.master.gain.value = 0.0001;
      this.master.connect(ctx.destination);

      const bufferSize = ctx.sampleRate * 2;
      const noiseBuf = ctx.createBuffer(1, bufferSize, ctx.sampleRate);
      const data = noiseBuf.getChannelData(0);
      let b0 = 0, b1 = 0, b2 = 0;
      for (let i = 0; i < bufferSize; i++) {
        const w = Math.random() * 2 - 1;
        b0 = 0.997 * b0 + w * 0.029;
        b1 = 0.985 * b1 + w * 0.032;
        b2 = 0.950 * b2 + w * 0.048;
        data[i] = (b0 + b1 + b2 + w * 0.10) * 0.48;
      }
      const noise = ctx.createBufferSource();
      noise.buffer = noiseBuf;
      noise.loop = true;

      this.staticFilter = ctx.createBiquadFilter();
      this.staticFilter.type = "bandpass";
      this.staticFilter.frequency.value = 950;
      this.staticFilter.Q.value = 1.5;

      this.staticGain = ctx.createGain();
      this.staticGain.gain.value = 0.0;

      noise.connect(this.staticFilter);
      this.staticFilter.connect(this.staticGain);
      this.staticGain.connect(this.master);
      noise.start();

      Object.keys(SCORE).forEach((id) => {
        const g = ctx.createGain();
        g.gain.value = 0.0;
        g.connect(this.master);
        this.stemGains[id] = g;
      });

      this.startTime = ctx.currentTime + 0.06;
      this.lastBeat = -0.02;
    }

    toggle() {
      if (!this.ctx) this.init();
      if (!this.ctx) return false;
      this.enabled = !this.enabled;
      if (this.enabled) {
        if (this.ctx.state === "suspended") this.ctx.resume();
        this.master.gain.setTargetAtTime(0.38, this.ctx.currentTime, 0.14);
        if (!this.timer) {
          this.timer = setInterval(() => this.schedule(), 70);
        }
      } else {
        this.master.gain.setTargetAtTime(0.0001, this.ctx.currentTime, 0.12);
        if (this.timer) {
          clearInterval(this.timer);
          this.timer = null;
        }
      }
      return this.enabled;
    }

    setMix(activeWorld, strength, chorusMode) {
      if (!this.ctx || !this.enabled) return;
      const now = this.ctx.currentTime;
      const staticLevel = chorusMode ? 0.012 : Math.max(0.015, (1 - strength) * 0.20);
      this.staticGain.gain.setTargetAtTime(staticLevel, now, 0.09);
      this.staticFilter.frequency.setTargetAtTime(680 + strength * 860, now, 0.14);

      Object.keys(this.stemGains).forEach((id) => {
        let target = 0.0;
        if (chorusMode || (activeWorld && activeWorld.id === "station_sun" && strength > 0.6)) {
          target = 0.54;
        } else if (activeWorld && activeWorld.id === "planet_shadow" && strength > 0.5) {
          target = (id === "planet_rose" || id === "planet_ring") ? 0.42 * strength : 0.10 * strength;
        } else if (activeWorld && activeWorld.id === id) {
          target = 0.85 * strength;
        } else if (strength > 0.7) {
          target = 0.035;
        }
        this.stemGains[id].gain.setTargetAtTime(target, now, 0.14);
      });
    }

    schedule() {
      if (!this.ctx || !this.enabled) return;
      const now = this.ctx.currentTime;
      const elapsedBeats = (now - this.startTime) / this.beatSec;
      const fromBeat = this.lastBeat;
      const toBeat = elapsedBeats + 0.28;
      if (toBeat <= fromBeat) return;

      const loopLen = this.loopBeats;
      const startLoop = Math.floor(fromBeat / loopLen);
      const endLoop = Math.floor(toBeat / loopLen);

      Object.entries(SCORE).forEach(([id, notes]) => {
        const bus = this.stemGains[id];
        if (!bus) return;
        for (let lp = startLoop; lp <= endLoop; lp++) {
          for (let i = 0; i < notes.length; i++) {
            const [beat, len, midi, vel] = notes[i];
            const absBeat = lp * loopLen + beat;
            if (absBeat > fromBeat && absBeat <= toBeat) {
              const t = this.startTime + absBeat * this.beatSec;
              this.triggerVoice(id, bus, t, len * this.beatSec, midiToFreq(midi), vel);
            }
          }
        }
      });

      this.lastBeat = toBeat;
    }

    triggerVoice(id, bus, start, dur, freq, vel) {
      const ctx = this.ctx;
      const osc = ctx.createOscillator();
      const env = ctx.createGain();
      const safeStart = Math.max(ctx.currentTime + 0.005, start);

      if (id === "planet_rose") {
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, safeStart);
        const overtone = ctx.createOscillator();
        const overGain = ctx.createGain();
        overtone.type = "triangle";
        overtone.frequency.setValueAtTime(freq * 2.0, safeStart);
        overGain.gain.setValueAtTime(vel * 0.1, safeStart);
        overGain.gain.exponentialRampToValueAtTime(0.0008, safeStart + Math.min(dur, 0.52));
        overtone.connect(overGain);
        overGain.connect(bus);
        overtone.start(safeStart);
        overtone.stop(safeStart + Math.min(dur, 0.62));

        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.26, safeStart + 0.012);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + Math.max(0.45, dur * 1.15));
      } else if (id === "planet_home") {
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, safeStart);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.value = 1100;
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.13, safeStart + 0.35);
        env.gain.setValueAtTime(vel * 0.11, safeStart + Math.max(0.4, dur - 0.3));
        env.gain.linearRampToValueAtTime(0.0001, safeStart + dur + 0.15);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.2);
        return;
      } else if (id === "planet_twilight") {
        osc.type = "sawtooth";
        osc.frequency.setValueAtTime(freq * 0.992, safeStart);
        osc.frequency.linearRampToValueAtTime(freq, safeStart + 0.08);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.value = 1300;
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.12, safeStart + 0.14);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur + 0.1);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.15);
        return;
      } else if (id === "planet_ring") {
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, safeStart);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.2, safeStart + 0.015);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur * 1.05);
      } else if (id === "planet_well") {
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, safeStart);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.setValueAtTime(1800, safeStart);
        filt.frequency.exponentialRampToValueAtTime(600, safeStart + Math.min(dur, 0.7));
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.22, safeStart + 0.014);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.08);
        return;
      } else {
        osc.type = "sawtooth";
        osc.frequency.setValueAtTime(freq, safeStart);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.value = 500;
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.22, safeStart + 0.22);
        env.gain.setValueAtTime(vel * 0.18, safeStart + Math.max(0.3, dur - 0.25));
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur + 0.12);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.18);
        return;
      }

      osc.connect(env);
      env.connect(bus);
      osc.start(safeStart);
      osc.stop(safeStart + Math.max(0.5, dur * 1.2));
    }
  }

  /* =========================================================================
     4. Sahara Gold Dust & Antique Meridian Canvas (Zero Blue Glows!)
     ========================================================================= */
  function initDustCanvas(appState) {
    const canvas = document.getElementById("dust-canvas");
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    let w = 0;
    let h = 0;
    let dpr = Math.min(window.devicePixelRatio || 1, 2);

    const motes = [];
    let ptrX = 0;
    let ptrY = 0;
    let driftX = 0;
    let driftY = 0;

    function seed() {
      motes.length = 0;
      const count = Math.min(130, Math.floor((w * h) / 13000) + 52);
      for (let i = 0; i < count; i++) {
        motes.push({
          x: Math.random() * w,
          y: Math.random() * h,
          z: 0.3 + Math.random() * 1.1,
          r: 0.45 + Math.random() * 1.35,
          vx: (Math.random() - 0.5) * 0.14,
          vy: -0.05 - Math.random() * 0.16,
          phase: Math.random() * Math.PI * 2,
          roseTint: Math.random() < 0.28
        });
      }
    }

    function resize() {
      w = window.innerWidth;
      h = window.innerHeight;
      dpr = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.floor(w * dpr);
      canvas.height = Math.floor(h * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      seed();
    }

    window.addEventListener("resize", resize);
    window.addEventListener("pointermove", (e) => {
      ptrX = (e.clientX / Math.max(1, w) - 0.5) * 2;
      ptrY = (e.clientY / Math.max(1, h) - 0.5) * 2;
    }, { passive: true });

    resize();

    function render(ts) {
      const t = ts * 0.001;
      driftX += (ptrX * 20 - driftX) * 0.025;
      driftY += (ptrY * 14 - driftY) * 0.025;

      ctx.clearRect(0, 0, w, h);

      // Whisper-fine 0.5px antique brass celestial meridian arcs
      ctx.save();
      ctx.strokeStyle = appState.chorusMode
        ? "rgba(218, 174, 114, 0.12)"
        : "rgba(201, 157, 102, 0.055)";
      ctx.lineWidth = 0.6;
      const cx = w * 0.72 - driftX * 0.35;
      const cy = h * 0.42 - driftY * 0.3;
      for (let i = 1; i <= 3; i++) {
        ctx.beginPath();
        ctx.arc(cx, cy, i * Math.min(w, h) * 0.34, 0, Math.PI * 2);
        ctx.stroke();
      }
      ctx.restore();

      const boost = appState.chorusMode ? 1.5 : 1.0;
      for (let i = 0; i < motes.length; i++) {
        const m = motes[i];
        m.x = (m.x + m.vx + w) % w;
        m.y = (m.y + m.vy * boost + h) % h;
        const sx = (m.x - driftX * m.z + w * 2) % w;
        const sy = (m.y - driftY * m.z - window.scrollY * 0.04 * m.z + h * 8) % h;
        const twinkle = 0.22 + 0.65 * (0.5 + 0.5 * Math.sin(t * 1.3 + m.phase));
        const alpha = Math.min(0.9, twinkle * (appState.chorusMode ? 0.92 : 0.58));

        ctx.fillStyle = m.roseTint
          ? `rgba(208, 146, 134, ${alpha.toFixed(3)})`
          : `rgba(232, 198, 146, ${alpha.toFixed(3)})`;
        ctx.beginPath();
        ctx.arc(sx, sy, m.r * (appState.chorusMode ? 1.25 : 1.0), 0, Math.PI * 2);
        ctx.fill();
      }

      requestAnimationFrame(render);
    }

    requestAnimationFrame(render);
  }

  /* =========================================================================
     5. Helpers: Smoothstep & Color Interpolation
     ========================================================================= */
  const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
  const lerp = (a, b, t) => a + (b - a) * t;
  const smoothstep = (e0, e1, x) => {
    const t = clamp((x - e0) / (e1 - e0), 0, 1);
    return t * t * (3 - 2 * t);
  };

  /* =========================================================================
     6. Scrollytelling Engine:
        - Act I 2.35:1 Cinema Letterbox Opening
        - Act II Sticky 6-Planet Radial Iris Drift & Antique Brass Arc Dial
        - Live 90 BPM Single-Thread Sine Wave Oscilloscope
     ========================================================================= */
  function initCinemaVoyage() {
    const actOpening = document.getElementById("act-opening");
    const letterboxMask = document.getElementById("letterbox-mask");
    const openingImgPrimary = document.getElementById("opening-img-primary");
    const openingImgSecondary = document.getElementById("opening-img-secondary");
    const hairlineTop = document.getElementById("aperture-hairline-top");
    const hairlineBottom = document.getElementById("aperture-hairline-bottom");
    const openingTitleGroup = document.getElementById("opening-title-group");
    const openingEpigraph = document.getElementById("opening-epigraph");
    const openingBottom = document.getElementById("opening-bottom");

    const actVoyage = document.getElementById("act-voyage");
    const astrolabeRing = document.getElementById("astrolabe-ring");
    const irisLayers = Array.from(document.querySelectorAll(".iris-layer[data-world-id]"));
    const editorialBlock = document.getElementById("voyage-editorial");
    const romanEl = document.getElementById("planet-roman");
    const inkSealEl = document.getElementById("planet-ink-seal");
    const coordsEl = document.getElementById("planet-coords");
    const titleCnEl = document.getElementById("planet-title-cn");
    const subtitleFrEl = document.getElementById("planet-subtitle-fr");
    const quoteEl = document.getElementById("planet-quote");
    const proseEl = document.getElementById("planet-prose");
    const noticeEl = document.getElementById("planet-notice");
    const degreeCaptionEl = document.getElementById("plate-degree-caption");
    const captureToggleBtn = document.getElementById("toggle-capture-view");

    // Corner & Brass Arc Tuner elements
    const cornerChapterBtn = document.getElementById("corner-chapter-btn");
    const cornerAudioBtn = document.getElementById("corner-audio-btn");
    const whisperAudioBtn = document.getElementById("whisper-audio-btn");
    const whisperChorusBtn = document.getElementById("whisper-chorus-btn");
    const secretBtns = Array.from(document.querySelectorAll("[data-secret-tune]"));
    const chorusEpigraphBar = document.getElementById("chorus-epigraph-bar");
    const freqReadoutInline = document.getElementById("tuner-freq-inline");

    const arcWrap = document.getElementById("arc-dial-wrap");
    const arcNeedleGroup = document.getElementById("arc-needle-group");
    const arcTickGroups = Array.from(document.querySelectorAll(".arc-tick-group[data-world-id]"));
    const sineCanvas = document.getElementById("sine-thread-canvas");
    const sineCtx = sineCanvas ? sineCanvas.getContext("2d") : null;

    const synth = new B612RadioSynth();

    const appState = {
      chorusMode: false,
      showCapture: false,
      displayedWorldId: null,
      freq: 310.0,
      strength: 1.0,
      activeWorld: WORLDS[0],
      manualOverride: false,
      manualTargetFreq: 310.0,
      manualAnchorScrollY: 0,
      bgCurr: [17, 14, 12],
      auraCurr: [168, 112, 62, 0.16]
    };

    initDustCanvas(appState);

    // Geometry of the antique brass arc in SVG viewBox (0 0 860 72)
    // Gentle upward celestial arc from x=50..810
    function arcPointForRatio(r) {
      const u = clamp(r, 0, 1);
      const x = 54 + u * 752;
      const dx = u - 0.5;
      const y = 20 + dx * dx * 88; // subtle convex horizon curve
      const slope = (dx * 176) / 752;
      const angleDeg = (Math.atan(slope) * 180) / Math.PI;
      return { x, y, angleDeg };
    }

    function freqToRatio(freq) {
      return clamp((freq - FREQ_MIN) / (FREQ_MAX - FREQ_MIN), 0, 1);
    }

    function ratioToFreq(r) {
      return FREQ_MIN + clamp(r, 0, 1) * (FREQ_MAX - FREQ_MIN);
    }

    // Position tick marks along the brass arc SVG
    arcTickGroups.forEach((g) => {
      const id = g.getAttribute("data-world-id");
      const wObj = WORLDS.find((item) => item.id === id);
      if (!wObj) return;
      const pt = arcPointForRatio(freqToRatio(wObj.freq));
      g.setAttribute("transform", `translate(${pt.x.toFixed(1)}, ${pt.y.toFixed(1)})`);
    });

    function evaluateFrequency(freq) {
      let nearest = WORLDS[0];
      let minDist = Infinity;
      for (let i = 0; i < WORLDS.length; i++) {
        const d = Math.abs(freq - WORLDS[i].freq);
        if (d < minDist) {
          minDist = d;
          nearest = WORLDS[i];
        }
      }
      const strength = clamp(1 - minDist / 26, 0, 1);
      return { nearest, strength, locked: minDist <= 14 };
    }

    function populateEditorial(world) {
      if (!world) return;
      const refreshMediaOnly = appState.displayedWorldId === world.id;
      appState.displayedWorldId = world.id;

      if (!refreshMediaOnly) {
        if (romanEl) romanEl.textContent = world.roman;
        if (inkSealEl) inkSealEl.innerHTML = buildPostcardSVG(world.index, world.inkColor);
        if (coordsEl) {
          coordsEl.textContent = `${world.freq.toFixed(1)} KHZ · ORBIT ${world.orbit} M · R ${world.radius} M · ${world.gravity}`;
        }
        if (titleCnEl) titleCnEl.textContent = world.name;
        if (subtitleFrEl) subtitleFrEl.textContent = world.frTitle;
        if (quoteEl) quoteEl.textContent = `“${world.note}”`;
        if (proseEl) proseEl.textContent = world.prose;
        if (noticeEl) {
          if (world.notice) {
            noticeEl.textContent = world.notice;
            noticeEl.hidden = false;
          } else {
            noticeEl.hidden = true;
          }
        }
        if (degreeCaptionEl) {
          degreeCaptionEl.textContent = `${world.code} · ${world.landmark} · 公转 ${world.period}s`;
        }
      }

      // Sync panorama vs PICO simulator capture inside iris layers
      irisLayers.forEach((layer) => {
        const lid = layer.getAttribute("data-world-id");
        const wObj = WORLDS.find((w) => w.id === lid);
        if (!wObj) return;
        const img = layer.querySelector("img");
        const desired = appState.showCapture ? wObj.captureImg : wObj.panoramaImg;
        if (img && img.getAttribute("src") !== desired) {
          img.setAttribute("src", desired);
        }
      });

      if (captureToggleBtn) {
        captureToggleBtn.textContent = appState.showCapture ? "切换 2.35:1 星球全景底片" : "切换 PICO OS 6 实机画面";
      }
    }

    function scrollToPrimaryPlanet(primaryIndex) {
      if (!actVoyage) return;
      const track = actVoyage.offsetHeight - window.innerHeight;
      if (track <= 0) return;
      const targetProgress = clamp(primaryIndex / 5, 0, 1);
      const targetY = actVoyage.offsetTop + targetProgress * track;
      appState.manualOverride = false;
      window.scrollTo({ top: targetY, behavior: "smooth" });
    }

    function engageManualFrequency(freq, jumpIntoVoyage = false) {
      appState.manualOverride = true;
      appState.manualTargetFreq = clamp(freq, FREQ_MIN, FREQ_MAX);
      appState.manualAnchorScrollY = window.scrollY;
      if (jumpIntoVoyage && actVoyage) {
        const voyageTop = actVoyage.offsetTop;
        const voyageEnd = voyageTop + actVoyage.offsetHeight - window.innerHeight;
        if (window.scrollY < voyageTop || window.scrollY > voyageEnd) {
          window.scrollTo({ top: voyageTop + 40, behavior: "smooth" });
          appState.manualAnchorScrollY = voyageTop + 40;
        }
      }
    }

    // Toggle Audio (synchronized between top-right corner & bottom arc whisper)
    function handleAudioToggle() {
      const on = synth.toggle();
      const labelCorner = on ? "声波 · 90 BPM" : "声波 · 静音";
      const labelWhisper = on ? "声波监听中 · 90 BPM 合奏时钟" : "开启 90 BPM 声波监听";
      if (cornerAudioBtn) {
        cornerAudioBtn.textContent = labelCorner;
        cornerAudioBtn.classList.toggle("is-active", on);
      }
      if (whisperAudioBtn) {
        whisperAudioBtn.textContent = labelWhisper;
        whisperAudioBtn.classList.toggle("is-active", on);
      }
      if (on) synth.setMix(appState.activeWorld, appState.strength, appState.chorusMode);
    }

    if (cornerAudioBtn) cornerAudioBtn.addEventListener("click", handleAudioToggle);
    if (whisperAudioBtn) whisperAudioBtn.addEventListener("click", handleAudioToggle);

    if (whisperChorusBtn) {
      whisperChorusBtn.addEventListener("click", () => {
        appState.chorusMode = !appState.chorusMode;
        whisperChorusBtn.classList.toggle("is-active", appState.chorusMode);
        whisperChorusBtn.textContent = appState.chorusMode ? "星海合鸣已唤醒 · 6/6" : "唤醒六星合鸣";
        if (chorusEpigraphBar) {
          chorusEpigraphBar.classList.toggle("is-visible", appState.chorusMode);
        }
        synth.setMix(appState.activeWorld, appState.strength, appState.chorusMode);
      });
    }

    if (captureToggleBtn) {
      captureToggleBtn.addEventListener("click", () => {
        appState.showCapture = !appState.showCapture;
        populateEditorial(appState.activeWorld);
      });
    }

    secretBtns.forEach((btn) => {
      btn.addEventListener("click", () => {
        const id = btn.getAttribute("data-secret-tune");
        const target = WORLDS.find((w) => w.id === id);
        if (target) engageManualFrequency(target.freq, true);
      });
    });

    arcTickGroups.forEach((g) => {
      g.addEventListener("click", (e) => {
        e.stopPropagation();
        const id = g.getAttribute("data-world-id");
        const wObj = WORLDS.find((w) => w.id === id);
        if (!wObj) return;
        if (!wObj.hidden) {
          scrollToPrimaryPlanet(wObj.index);
        } else {
          engageManualFrequency(wObj.freq, false);
        }
      });
    });

    // Pointer drag along the Antique Brass Arc Dial
    if (arcWrap) {
      let draggingArc = false;
      const updateFromPointer = (clientX) => {
        const rect = arcWrap.getBoundingClientRect();
        const pad = rect.width * (54 / 860);
        const usable = Math.max(1, rect.width - pad * 2);
        const ratio = clamp((clientX - rect.left - pad) / usable, 0, 1);
        engageManualFrequency(ratioToFreq(ratio), false);
      };

      arcWrap.addEventListener("pointerdown", (e) => {
        if (e.target.closest(".arc-tick-group")) return;
        draggingArc = true;
        arcWrap.setPointerCapture(e.pointerId);
        updateFromPointer(e.clientX);
      });

      arcWrap.addEventListener("pointermove", (e) => {
        if (!draggingArc) return;
        updateFromPointer(e.clientX);
      });

      const stopArc = () => { draggingArc = false; };
      arcWrap.addEventListener("pointerup", stopArc);
      arcWrap.addEventListener("pointercancel", stopArc);
    }

    // Drawer jump links to specific planets
    document.querySelectorAll("[data-jump-planet]").forEach((link) => {
      link.addEventListener("click", (e) => {
        e.preventDefault();
        const idx = parseInt(link.getAttribute("data-jump-planet"), 10);
        closeDrawer();
        if (!Number.isNaN(idx)) scrollToPrimaryPlanet(idx);
      });
    });

    function drawSineThread(t) {
      if (!sineCanvas || !sineCtx) return;
      const rect = sineCanvas.getBoundingClientRect();
      const w = rect.width;
      const h = rect.height;
      if (w < 10 || h < 6) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      if (sineCanvas.width !== Math.floor(w * dpr) || sineCanvas.height !== Math.floor(h * dpr)) {
        sineCanvas.width = Math.floor(w * dpr);
        sineCanvas.height = Math.floor(h * dpr);
      }
      sineCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
      sineCtx.clearRect(0, 0, w, h);

      const mid = h * 0.5;
      // Whisper-thin baseline
      sineCtx.strokeStyle = "rgba(201, 157, 102, 0.16)";
      sineCtx.lineWidth = 0.5;
      sineCtx.beginPath();
      sineCtx.moveTo(0, mid);
      sineCtx.lineTo(w, mid);
      sineCtx.stroke();

      const pulse = 0.84 + 0.16 * Math.sin(t * Math.PI * 3); // 90 BPM

      if (appState.chorusMode) {
        for (let v = 0; v < 4; v++) {
          sineCtx.beginPath();
          sineCtx.strokeStyle = v % 2 === 0 ? "rgba(218, 174, 114, 0.65)" : "rgba(184, 107, 107, 0.55)";
          sineCtx.lineWidth = 1.0;
          for (let x = 0; x <= w; x += 3) {
            const nx = x / w;
            const env = Math.sin(nx * Math.PI);
            const y = mid + Math.sin(nx * Math.PI * (5 + v * 2.1) + t * (2.0 + v * 0.55)) * (h * 0.36) * env * pulse;
            if (x === 0) sineCtx.moveTo(x, y);
            else sineCtx.lineTo(x, y);
          }
          sineCtx.stroke();
        }
        return;
      }

      const world = appState.activeWorld || WORLDS[0];
      const strength = appState.strength;
      const harmonics = world.harmonics;

      sineCtx.beginPath();
      sineCtx.strokeStyle = world.inkColor || "#c99d66";
      sineCtx.lineWidth = 1.15;
      for (let x = 0; x <= w; x += 2.5) {
        const nx = x / w;
        const env = Math.pow(Math.sin(nx * Math.PI), 1.1);
        let sum = 0;
        for (let k = 0; k < harmonics.length; k++) {
          sum += Math.sin(nx * Math.PI * 5 * harmonics[k] + t * world.waveSpeed * (1.7 + k * 0.5)) / (k + 1.2);
        }
        const grain = Math.sin(x * 0.8 + t * 31) * (1 - strength) * (h * 0.22);
        const y = mid + sum * (h * 0.32) * (0.2 + 0.8 * strength) * env * pulse + grain * env;
        if (x === 0) sineCtx.moveTo(x, y);
        else sineCtx.lineTo(x, y);
      }
      sineCtx.stroke();
    }

    // Main 60fps Cinema Scrollytelling Loop
    function frame(ts) {
      const t = ts * 0.001;
      const scrollY = window.scrollY;
      const vh = Math.max(1, window.innerHeight);
      const isMobile = window.innerWidth <= 640;

      // Release manual dial override once the viewer intentionally scrolls > 36px
      if (appState.manualOverride && Math.abs(scrollY - appState.manualAnchorScrollY) > 36) {
        appState.manualOverride = false;
      }

      /* -------------------------------------------------------------------
         A. Movement I — 2.35:1 Cinema Letterbox Opening
         ------------------------------------------------------------------- */
      if (actOpening && letterboxMask) {
        const openSpan = Math.max(1, actOpening.offsetHeight - vh);
        const pOpen = clamp((scrollY - actOpening.offsetTop) / openSpan, 0, 1);
        const expand = smoothstep(0.0, 0.62, pOpen);
        const dissolveOut = smoothstep(0.76, 1.0, pOpen);

        const baseV = isMobile ? 28 : 23;
        const baseH = isMobile ? 5 : 10;
        const vInset = lerp(baseV, 0, expand);
        const hInset = lerp(baseH, 0, expand);
        letterboxMask.style.clipPath = `inset(${vInset.toFixed(2)}% ${hInset.toFixed(2)}% ${vInset.toFixed(2)}% ${hInset.toFixed(2)}%)`;
        letterboxMask.style.opacity = (1 - dissolveOut * 0.82).toFixed(3);

        if (hairlineTop && hairlineBottom) {
          const lineOp = clamp(1 - expand * 1.45, 0, 1);
          hairlineTop.style.top = `${vInset.toFixed(2)}%`;
          hairlineBottom.style.bottom = `${vInset.toFixed(2)}%`;
          hairlineTop.style.opacity = lineOp.toFixed(3);
          hairlineBottom.style.opacity = lineOp.toFixed(3);
        }

        if (openingImgPrimary) {
          const sc1 = lerp(1.04, 1.0, expand);
          const posY = lerp(84, 64, expand);
          openingImgPrimary.style.transform = `scale(${sc1.toFixed(4)})`;
          openingImgPrimary.style.objectPosition = `center ${posY.toFixed(1)}%`;
        }
        if (openingImgSecondary) {
          const cross = smoothstep(0.16, 0.66, pOpen);
          const sc2 = lerp(1.10, 1.0, cross);
          openingImgSecondary.style.opacity = (cross * 0.94).toFixed(3);
          openingImgSecondary.style.transform = `scale(${sc2.toFixed(4)})`;
        }

        if (openingTitleGroup) {
          const titleFade = 1 - smoothstep(0.06, 0.42, pOpen);
          openingTitleGroup.style.opacity = titleFade.toFixed(3);
          openingTitleGroup.style.transform = `translate3d(0, ${(-pOpen * 42).toFixed(1)}px, 0)`;
        }
        if (openingBottom) {
          const botFade = 1 - smoothstep(0.04, 0.34, pOpen);
          openingBottom.style.opacity = botFade.toFixed(3);
          openingBottom.style.transform = `translate3d(0, ${(pOpen * 26).toFixed(1)}px, 0)`;
        }
        if (openingEpigraph) {
          const epiIn = smoothstep(0.24, 0.54, pOpen) * (1 - smoothstep(0.78, 0.98, pOpen));
          const epiY = lerp(-36, -50, smoothstep(0.24, 0.62, pOpen));
          openingEpigraph.style.opacity = epiIn.toFixed(3);
          openingEpigraph.style.transform = `translate3d(-50%, ${epiY.toFixed(1)}%, 0)`;
        }
      }

      /* -------------------------------------------------------------------
         B. Movement II — Sticky 6-Planet Radial Iris Drift & Ambient Tint
         ------------------------------------------------------------------- */
      let targetBg = [17, 14, 12];
      let targetAura = [168, 112, 62, 0.15];

      if (actVoyage) {
        const vTop = actVoyage.offsetTop;
        const vSpan = Math.max(1, actVoyage.offsetHeight - vh);
        const rawVoyage = (scrollY - vTop) / vSpan;
        const inVoyageBand = scrollY >= vTop - vh * 0.45 && scrollY <= vTop + actVoyage.offsetHeight + vh * 0.25;
        const pVoyage = clamp(rawVoyage, 0, 1);

        if (appState.manualOverride) {
          // Smoothly glide frequency toward manual target
          const diff = appState.manualTargetFreq - appState.freq;
          appState.freq = Math.abs(diff) > 0.12 ? appState.freq + diff * 0.16 : appState.manualTargetFreq;

          const { nearest, strength } = evaluateFrequency(appState.freq);
          appState.activeWorld = nearest;
          appState.strength = strength;
          populateEditorial(nearest);

          // Open radial iris on the manually tuned world
          irisLayers.forEach((layer) => {
            const lid = layer.getAttribute("data-world-id");
            const img = layer.querySelector("img");
            if (lid === nearest.id) {
              layer.style.zIndex = "3";
              layer.style.clipPath = "circle(72% at 50% 50%)";
              if (img) img.style.transform = "scale(1.01)";
            } else {
              layer.style.zIndex = "1";
              layer.style.clipPath = "circle(0% at 50% 50%)";
            }
          });

          if (editorialBlock) {
            editorialBlock.style.opacity = "1";
            editorialBlock.style.transform = "translate3d(0, 0, 0)";
          }
          if (inVoyageBand) {
            targetBg = nearest.bgHex;
            targetAura = nearest.auraRgba;
          }
        } else {
          // Continuous scroll-driven flight across the 6 primary worlds
          const stageFloat = pVoyage * 5; // 0..5
          const baseIdx = Math.min(4, Math.floor(stageFloat));
          const nextIdx = baseIdx + 1;
          const frac = stageFloat - baseIdx;

          const wA = PRIMARY_WORLDS[baseIdx];
          const wB = PRIMARY_WORLDS[nextIdx];
          const irisProgress = smoothstep(0.14, 0.86, frac);

          appState.freq = lerp(wA.freq, wB.freq, irisProgress);
          const activeWorld = frac < 0.5 ? wA : wB;
          appState.activeWorld = activeWorld;
          // Subtle natural radio static valley between orbital bands, locking cleanly at each planet
          const distFromCenter = Math.min(frac, 1 - frac) * 2; // 0 at planet, 1 at midpoint
          appState.strength = 1 - 0.55 * Math.pow(distFromCenter, 1.4);

          populateEditorial(activeWorld);

          // Radial Iris clip-path + soft parallax scale on planet plates
          irisLayers.forEach((layer) => {
            const lid = layer.getAttribute("data-world-id");
            const img = layer.querySelector("img");
            if (lid === wA.id) {
              layer.style.zIndex = "2";
              layer.style.clipPath = "circle(72% at 50% 50%)";
              if (img) {
                const scA = 1.0 + irisProgress * 0.06;
                img.style.transform = `scale(${scA.toFixed(4)}) translate3d(0, ${(-irisProgress * 10).toFixed(1)}px, 0)`;
              }
            } else if (lid === wB.id) {
              layer.style.zIndex = "3";
              const rad = irisProgress * 72;
              layer.style.clipPath = `circle(${rad.toFixed(2)}% at 50% 50%)`;
              if (img) {
                const scB = 1.12 - irisProgress * 0.12;
                img.style.transform = `scale(${scB.toFixed(4)}) translate3d(0, ${((1 - irisProgress) * 14).toFixed(1)}px, 0)`;
              }
            } else {
              layer.style.zIndex = "1";
              layer.style.clipPath = "circle(0% at 50% 50%)";
            }
          });

          // Gentle literary breath across midpoint crossover
          if (editorialBlock) {
            const crossoverDip = 1 - 0.38 * Math.exp(-Math.pow((frac - 0.5) / 0.14, 2));
            const driftY = frac < 0.5 ? -frac * 14 : (1 - frac) * 14;
            editorialBlock.style.opacity = crossoverDip.toFixed(3);
            editorialBlock.style.transform = `translate3d(0, ${driftY.toFixed(1)}px, 0)`;
          }

          if (astrolabeRing) {
            const deg = pVoyage * 210 + t * 1.8;
            astrolabeRing.style.transform = `rotate(${deg.toFixed(2)}deg)`;
          }

          if (inVoyageBand) {
            const voyageWeight = smoothstep(vTop - vh * 0.4, vTop + vh * 0.1, scrollY) *
              (1 - smoothstep(vTop + vSpan - vh * 0.1, vTop + vSpan + vh * 0.5, scrollY));
            const mixedBg = [
              lerp(wA.bgHex[0], wB.bgHex[0], irisProgress),
              lerp(wA.bgHex[1], wB.bgHex[1], irisProgress),
              lerp(wA.bgHex[2], wB.bgHex[2], irisProgress)
            ];
            const mixedAura = [
              lerp(wA.auraRgba[0], wB.auraRgba[0], irisProgress),
              lerp(wA.auraRgba[1], wB.auraRgba[1], irisProgress),
              lerp(wA.auraRgba[2], wB.auraRgba[2], irisProgress),
              lerp(wA.auraRgba[3], wB.auraRgba[3], irisProgress)
            ];
            targetBg = [
              lerp(17, mixedBg[0], voyageWeight),
              lerp(14, mixedBg[1], voyageWeight),
              lerp(12, mixedBg[2], voyageWeight)
            ];
            targetAura = [
              lerp(168, mixedAura[0], voyageWeight),
              lerp(112, mixedAura[1], voyageWeight),
              lerp(62, mixedAura[2], voyageWeight),
              lerp(0.15, mixedAura[3], voyageWeight)
            ];
          }
        }

        // Update Brass Arc Needle, Active Tick, Corner Index & Audio Mix
        const needlePt = arcPointForRatio(freqToRatio(appState.freq));
        if (arcNeedleGroup) {
          arcNeedleGroup.setAttribute(
            "transform",
            `translate(${needlePt.x.toFixed(1)}, ${needlePt.y.toFixed(1)}) rotate(${needlePt.angleDeg.toFixed(1)})`
          );
        }

        const activeId = appState.activeWorld ? appState.activeWorld.id : null;
        arcTickGroups.forEach((g) => {
          g.classList.toggle("is-active", g.getAttribute("data-world-id") === activeId);
        });

        if (freqReadoutInline && appState.activeWorld) {
          freqReadoutInline.textContent = `${appState.freq.toFixed(1)} kHz · ${appState.activeWorld.code}`;
        }

        if (cornerChapterBtn && appState.activeWorld) {
          const w = appState.activeWorld;
          cornerChapterBtn.textContent = w.hidden
            ? `秘境 · ${w.code}`
            : `0${w.index + 1} / 06 · 调频`;
        }

        synth.setMix(appState.activeWorld, appState.strength, appState.chorusMode);
      }

      // Smoothly lerp CSS custom properties for seamless ambient room transitions
      for (let c = 0; c < 3; c++) {
        appState.bgCurr[c] += (targetBg[c] - appState.bgCurr[c]) * 0.09;
        appState.auraCurr[c] += (targetAura[c] - appState.auraCurr[c]) * 0.09;
      }
      appState.auraCurr[3] += (targetAura[3] - appState.auraCurr[3]) * 0.09;

      const rootStyle = document.documentElement.style;
      rootStyle.setProperty(
        "--bg",
        `rgb(${Math.round(appState.bgCurr[0])}, ${Math.round(appState.bgCurr[1])}, ${Math.round(appState.bgCurr[2])})`
      );
      rootStyle.setProperty(
        "--aura",
        `rgba(${Math.round(appState.auraCurr[0])}, ${Math.round(appState.auraCurr[1])}, ${Math.round(appState.auraCurr[2])}, ${appState.auraCurr[3].toFixed(3)})`
      );

      drawSineThread(t);
      requestAnimationFrame(frame);
    }

    populateEditorial(WORLDS[0]);
    requestAnimationFrame(frame);
  }

  /* =========================================================================
     7. Slide-Over Trilogy Drawer
     ========================================================================= */
  const drawer = document.getElementById("trilogy-drawer");
  const drawerBackdrop = document.getElementById("drawer-backdrop");
  const openDrawerBtn = document.getElementById("open-drawer-btn");
  const closeDrawerBtn = document.getElementById("close-drawer-btn");

  function openDrawer() {
    if (!drawer || !drawerBackdrop) return;
    drawer.classList.add("is-open");
    drawerBackdrop.classList.add("is-open");
    drawer.setAttribute("aria-hidden", "false");
  }

  function closeDrawer() {
    if (!drawer || !drawerBackdrop) return;
    drawer.classList.remove("is-open");
    drawerBackdrop.classList.remove("is-open");
    drawer.setAttribute("aria-hidden", "true");
  }

  function initDrawer() {
    if (openDrawerBtn) openDrawerBtn.addEventListener("click", openDrawer);
    if (closeDrawerBtn) closeDrawerBtn.addEventListener("click", closeDrawer);
    if (drawerBackdrop) drawerBackdrop.addEventListener("click", closeDrawer);
    window.addEventListener("keydown", (e) => {
      if (e.key === "Escape" && drawer && drawer.classList.contains("is-open")) {
        closeDrawer();
      }
    });
  }

  /* =========================================================================
     8. Bare-Hand Poetic Monograph Ledger Switcher
     ========================================================================= */
  const LEDGERS = {
    hand: [
      {
        num: "01",
        title: "左手捏合 · 动态空中锚点",
        gesture: "L’Ancre d’Air — 随处一捏即原点，松手即牛顿滑行",
        body: "双手自然垂放于膝上或扶手旁，无需抬臂寻找任何虚拟推杆。左手任意位置捏合即刻锚定三维空间原点，轻轻拖动施加六向推进力；松开手指，飞船在无阻力真空里安静滑向群星。",
        spec: "DEADZONE 2.0 CM · FULL TRAVEL 12.0 CM · CURVE X^1.8 · 120 HZ EULER"
      },
      {
        num: "02",
        title: "左手握拳 · 速度匹配悬停",
        gesture: "Match Velocity — 反推火箭抹平星际相对速度",
        body: "掠过高速公转的微缩星球时，只需持续握紧左拳，推进器便沿相对速度反方向全力制动，直至与目标天体同步悬停于璀璨日光之下。",
        spec: "FIST < 5.5 CM · DWELL 0.08 S · A_MAX 22.0 M/S²"
      },
      {
        num: "03",
        title: "右手捏合拧腕 · 三轴姿态与自动驾驶",
        gesture: "Attitude & Autopilot — 俯仰、偏航与手腕滚转",
        body: "右手捏合平面拖动调校机头俯仰与偏航，同步旋转手腕即可细腻控制机身滚转；望向星球轻捏一次锁定目标，0.4 秒内连捏两次开启「对齐—加速—反推」三阶段物理巡航。",
        spec: "WRIST ROLL ±20°–65° · GAZE CONE 18° · SOLAR INTERCEPT VETO"
      },
      {
        num: "04",
        title: "翻掌微菜单与球面闪现漫步",
        gesture: "La Paume & La Marche — 零常驻遮挡的空间界面",
        body: "翻转左掌朝向双眼 0.25 秒，微菜单轻盈浮现于掌心上方 6 厘米，按需展开折叠三窗、脚下圆窗降落辅助或 MR 现实透视；踏上星球后右手捏住拉出金色弧线，松手闪现并自动贴合球面重力法线。",
        spec: "PALM DOT > 0.72 · SPHERICAL TELEPORT ≤ 10 M · COMFORT BLINK 0.15 S"
      }
    ],
    controller: [
      {
        num: "01",
        title: "左摇杆与双扳机 · 六自由度推进",
        gesture: "Translation — 水平推进与垂直升降",
        body: "左摇杆负责前后左右平移推力，右扳机点火上升、左扳机柔和缓降，与裸手手势共用同一套 UnifiedFlightInput 物理积分管线。",
        spec: "MAX SPEED 160 M/S · ZERO ATMOSPHERIC DRAG"
      },
      {
        num: "02",
        title: "右摇杆与侧握把 · 姿态与滚转切换",
        gesture: "Rotation — 短按切滚转，长按临时横滚",
        body: "右摇杆控制俯仰与偏航；短按任意握把（< 0.35s）切换横轴滚转模式，长按（≥ 0.35s）实现松手即复原的灵巧侧倾。",
        spec: "TURN RATE 1.1 RAD/S · ANGULAR DAMPING 0.90"
      },
      {
        num: "03",
        title: "锁定、匹配速度与三阶段巡航",
        gesture: "Guidance — 握把+右摇杆锁定 · 右 A 匹配 · 右摇杆巡航",
        body: "按住右 A 键持续抵消相对速度；按下右摇杆交由三阶段物理自动驾驶接管，推拉任意摇杆即可瞬间无痛重掌舵权。",
        spec: "STANDOFF +22 M · BRAKE RESERVE 0.75"
      },
      {
        num: "04",
        title: "脚下透明圆窗着陆与低重力跳跃",
        gesture: "Landing & Surface — 左 X 降落辅助 · 左摇杆按下展开三窗",
        body: "飞行中按左 X 开启球面法线扶正与脚下观察窗，将四组油气减震滑橇稳稳落在微缩地表；下船后支持选点闪现或带低重力跳跃的平滑行走。",
        spec: "SAFE TOUCHDOWN ≤ 7.5 M/S · 0.25G TO 1.0G"
      }
    ],
    keyboard: [
      {
        num: "01",
        title: "W A S D 与 E / Q · 模拟器六向推力",
        gesture: "Emulator Thrusters — 无头显全物理飞行",
        body: "在 PICO OS 6 模拟器中按住 E 即可从撒哈拉木栈桥垂直升空，W A S D 施加水平推力，松键后忠实保留深空牛顿漂移。",
        spec: "1/120 S FIXED SUBSTEP · PICO_EMULATOR_6_3"
      },
      {
        num: "02",
        title: "方向键、Tab、P 与 Space · 导航全闭环",
        gesture: "Navigation — Tab 锁定 · P 自动驾驶 · Space 匹配速度",
        body: "方向键控制姿态，R 切换滚转；近地 35 米内且相对速度低于 5 m/s 时按 H 即可发射星辰共鸣光束采集信号。",
        spec: "H RESONANCE COLLECT · N STAR-SEA FINALE"
      },
      {
        num: "03",
        title: "F 牵引光束进出舱与 L 降落辅助",
        gesture: "Boarding & Touchdown — 保持全程第一人称",
        body: "按 F 经船底牵引光束升入座舱或开舱落回地表；接近星球按 L 自动水平扶正，透过脚下圆窗按 Q 缓降触地。",
        spec: "BOARD 1.60 S · DISEMBARK 1.55 S"
      },
      {
        num: "04",
        title: "M 三窗、Y 混合现实与 1–8 隔离演示航点",
        gesture: "Windows & Tour — 演示状态与真实存档完全隔离",
        body: "M 展开 SpatialUI 三窗，O 直达信号画册，Y 切换 MR 透视，C 开关座舱大灯；演示模式下按 1–6 直达六星、7–8 探访秘境、0 恢复原存档。",
        spec: "96/96 JUNIT TESTS · ISOLATED DEMO TOUR"
      }
    ]
  };

  function initMonographLedger() {
    const container = document.getElementById("poetic-ledger");
    const tabs = Array.from(document.querySelectorAll(".mode-link[data-ledger]"));
    if (!container || !tabs.length) return;

    function render(mode) {
      const list = LEDGERS[mode] || LEDGERS.hand;
      container.innerHTML = list.map((row) => `
        <article class="ledger-row">
          <div class="ledger-num">${row.num}</div>
          <div class="ledger-body">
            <h3>${row.title}</h3>
            <div class="ledger-gesture">${row.gesture}</div>
            <p>${row.body}</p>
            <div class="ledger-spec">${row.spec}</div>
          </div>
        </article>
      `).join("");
    }

    tabs.forEach((btn) => {
      btn.addEventListener("click", () => {
        const key = btn.getAttribute("data-ledger");
        tabs.forEach((b) => {
          const active = b === btn;
          b.classList.toggle("is-active", active);
          b.setAttribute("aria-selected", String(active));
        });
        render(key);
      });
    });

    render("hand");
  }

  /* =========================================================================
     9. Museum Prints & 35mm Contact Filmstrip Lightbox
     ========================================================================= */
  function initFilmstripAndLightbox() {
    const filters = Array.from(document.querySelectorAll(".strip-filter[data-strip-filter]"));
    const stripFrames = Array.from(document.querySelectorAll(".film-frame[data-strip-cat]"));
    const allZoomables = Array.from(document.querySelectorAll("[data-lightbox-src]"));

    const lightbox = document.getElementById("lightbox");
    const lbImg = document.getElementById("lightbox-img");
    const lbCounter = document.getElementById("lightbox-counter");
    const lbTitle = document.getElementById("lightbox-title");
    const lbSub = document.getElementById("lightbox-sub");
    const lbPrev = document.getElementById("lightbox-prev");
    const lbNext = document.getElementById("lightbox-next");
    const lbClose = document.getElementById("lightbox-close");

    let activePool = allZoomables;
    let currentIdx = 0;

    filters.forEach((btn) => {
      btn.addEventListener("click", () => {
        const cat = btn.getAttribute("data-strip-filter");
        filters.forEach((f) => f.classList.toggle("is-active", f === btn));
        stripFrames.forEach((frame) => {
          const match = cat === "all" || frame.getAttribute("data-strip-cat") === cat;
          frame.classList.toggle("is-hidden", !match);
        });
      });
    });

    function openAt(index) {
      activePool = allZoomables.filter((el) => !el.classList.contains("is-hidden"));
      if (!activePool.length || !lightbox) return;
      currentIdx = (index + activePool.length) % activePool.length;
      const item = activePool[currentIdx];
      const src = item.getAttribute("data-lightbox-src");
      const title = item.getAttribute("data-lightbox-title") || "";
      const sub = item.getAttribute("data-lightbox-sub") || "";
      lbImg.setAttribute("src", src);
      lbImg.setAttribute("alt", title);
      if (lbCounter) lbCounter.textContent = `PLATE ${String(currentIdx + 1).padStart(2, "0")} / ${String(activePool.length).padStart(2, "0")}`;
      if (lbTitle) lbTitle.textContent = title;
      if (lbSub) lbSub.textContent = sub;
      lightbox.classList.add("is-open");
      lightbox.setAttribute("aria-hidden", "false");
    }

    function closeLb() {
      if (!lightbox) return;
      lightbox.classList.remove("is-open");
      lightbox.setAttribute("aria-hidden", "true");
    }

    allZoomables.forEach((el) => {
      el.addEventListener("click", () => {
        activePool = allZoomables.filter((node) => !node.classList.contains("is-hidden"));
        const idx = activePool.indexOf(el);
        openAt(idx >= 0 ? idx : 0);
      });
    });

    if (lbClose) lbClose.addEventListener("click", closeLb);
    if (lbPrev) lbPrev.addEventListener("click", () => openAt(currentIdx - 1));
    if (lbNext) lbNext.addEventListener("click", () => openAt(currentIdx + 1));
    if (lightbox) {
      lightbox.addEventListener("click", (e) => {
        if (e.target === lightbox || e.target.classList.contains("lightbox-stage")) {
          closeLb();
        }
      });
    }

    window.addEventListener("keydown", (e) => {
      if (!lightbox || !lightbox.classList.contains("is-open")) return;
      if (e.key === "Escape") closeLb();
      else if (e.key === "ArrowLeft") openAt(currentIdx - 1);
      else if (e.key === "ArrowRight") openAt(currentIdx + 1);
    });
  }

  /* =========================================================================
     10. Boot
     ========================================================================= */
  document.addEventListener("DOMContentLoaded", () => {
    initDrawer();
    initCinemaVoyage();
    initMonographLedger();
    initFilmstripAndLightbox();
  });
})();
