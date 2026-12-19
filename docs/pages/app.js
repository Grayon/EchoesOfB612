(() => {
  "use strict";

  /* =========================================================================
     1. Authentic Game Data (SolarSystemConfig.kt · Signals.kt · score.py)
     ========================================================================= */
  const PLANETS = [
    {
      id: "planet_home",
      index: 0,
      code: "SAHARA",
      name: "撒哈拉母星",
      freq: 310.0,
      orbit: 310,
      radius: 55,
      soi: 135,
      gravity: "9.8 m/s² (1.0g)",
      period: 240,
      spin: 150,
      phase: 0.0,
      color: "#ffc481",
      signal: "启航星火",
      landmark: "泊位罗盘",
      instrument: "弦乐 · Strings Pad",
      note: "发动机重新轰鸣的那一刻，沙漠的风又吹向了群星。",
      summary: "金黄沙丘、篝火与木石起飞栈桥所在之处。步入船底金色牵引光束，一键落座「沙漠号」全景驾驶位。",
      renderImg: "./references/03_planets_full_sphere/01_planet_home_sahara_sphere.jpg",
      captureImg: "./design/assets/pier.jpg",
      hidden: false,
      harmonics: [1, 1.5, 2.0, 3.0],
      waveSpeed: 1.2
    },
    {
      id: "planet_rose",
      index: 1,
      code: "B-612",
      name: "B-612 玫瑰星",
      freq: 420.0,
      orbit: 420,
      radius: 22,
      soi: 65,
      gravity: "3.9 m/s² (0.4g)",
      period: 300,
      spin: 150,
      phase: 1.45,
      color: "#ff8979",
      signal: "玫瑰星露",
      landmark: "玻璃罩玫瑰",
      instrument: "八音盒 · Celesta",
      note: "有些花朵之所以独一无二，只因为有人曾为她耗费过时间。",
      summary: "赤陶色微型小行星，三座齐膝小火山、净空 ≥ 12 m 的猴面包树根拱门，以及山巅玻璃罩下独一无二的红玫瑰。",
      renderImg: "./references/03_planets_full_sphere/02_planet_rose_b612_sphere.jpg",
      captureImg: "./design/assets/rose.jpg",
      hidden: false,
      harmonics: [1, 2.0, 2.756, 4.0],
      waveSpeed: 1.65
    },
    {
      id: "planet_twilight",
      index: 2,
      code: "AST-329",
      name: "329 号点灯人星",
      freq: 510.0,
      orbit: 510,
      radius: 15,
      soi: 48,
      gravity: "2.5 m/s² (0.25g)",
      period: 340,
      spin: 25,
      phase: 1.68,
      color: "#ffbe56",
      signal: "黄昏灯芯",
      landmark: "山巅路灯",
      instrument: "口琴 · Reed Harmonica",
      note: "忠于一盏灯的人，其实一直在替整片宇宙守夜。",
      summary: "全星系最小天体，每 25 秒完成一次极速自转；暖金暮光与深蓝星夜瞬息交替，山巅铸铁路灯向太空投出琥珀光柱。",
      renderImg: "./references/03_planets_full_sphere/03_planet_twilight_329_sphere.jpg",
      captureImg: "./design/assets/cruise.jpg",
      hidden: false,
      harmonics: [1, 1.33, 2.0, 2.5],
      waveSpeed: 2.1
    },
    {
      id: "planet_ring",
      index: 3,
      code: "RING-04",
      name: "328 号碎星环",
      freq: 620.0,
      orbit: 620,
      radius: 28,
      soi: 78,
      gravity: "4.9 m/s² (0.5g)",
      period: 400,
      spin: 110,
      phase: 1.26,
      color: "#ffdea3",
      signal: "星尘韵律",
      landmark: "黄铜星秤",
      instrument: "竖琴 · Harp Arpeggio",
      note: "星星不属于任何账本，它们只属于仰望夜空的人。",
      summary: "倾角 25° 的岩石星球被含金脉陨石环带环绕，地表散落商人的巨型黄铜星秤与发光星晶，穿环飞行极具空间失重感。",
      renderImg: "./references/03_planets_full_sphere/04_planet_ring_328_sphere.jpg",
      captureImg: "./design/assets/brake.jpg",
      hidden: false,
      harmonics: [1, 1.25, 1.5, 2.0, 3.0],
      waveSpeed: 1.9
    },
    {
      id: "planet_well",
      index: 4,
      code: "WELL-05",
      name: "麦田深井星",
      freq: 740.0,
      orbit: 740,
      radius: 40,
      soi: 105,
      gravity: "6.8 m/s² (0.7g)",
      period: 460,
      spin: 185,
      phase: 2.05,
      color: "#a1e0cc",
      signal: "狐狸星铃",
      landmark: "水镜留声机",
      instrument: "尼龙吉他 · Nylon Guitar",
      note: "沙漠之所以美丽，是因为它在某个角落里藏着一口井。",
      summary: "金黄麦浪与沙丘交错，宽阔古井直通星光水镜洞窟，井壁刻着发光的绵羊涂鸦，井底回荡着黄铜留声机与尼龙弦音。",
      renderImg: "./references/03_planets_full_sphere/05_planet_well_wheat_sphere.jpg",
      captureImg: "./design/assets/well.jpg",
      hidden: false,
      harmonics: [1, 1.5, 2.0, 2.5],
      waveSpeed: 1.45
    },
    {
      id: "planet_ridge",
      index: 5,
      code: "RIDGE-06",
      name: "330 号苍蓝观测星",
      freq: 880.0,
      orbit: 880,
      radius: 48,
      soi: 120,
      gravity: "8.8 m/s² (0.9g)",
      period: 540,
      spin: 240,
      phase: 2.48,
      color: "#99d6ff",
      signal: "远航坐标",
      landmark: "青铜浑天仪",
      instrument: "大提琴 · Cello Bass",
      note: "所有永恒的地图，最终都指向那片会笑的星空。",
      summary: "星系最外侧的冰川雪脊世界，锈铜天文台与青铜浑天仪矗立山巅，主指针无声指向巨阳与背后本影中的隐秘天体。",
      renderImg: "./references/03_planets_full_sphere/06_planet_ridge_330_sphere.jpg",
      captureImg: "./design/assets/cockpit.jpg",
      hidden: false,
      harmonics: [0.5, 1.0, 1.5, 2.0],
      waveSpeed: 1.05
    },
    {
      id: "station_sun",
      index: 6,
      code: "SUN-44",
      name: "第 44 次日落站",
      freq: 178.0,
      orbit: 178,
      radius: 6.2,
      soi: 0,
      gravity: "0g · 人工重力露台",
      period: 95,
      spin: 0,
      phase: -2.35,
      color: "#ff9b52",
      signal: "第 44 次日落",
      landmark: "露台留声机",
      instrument: "六轨星海合奏 · Gramophone",
      note: "把椅子挪近一点，今天的日落还能再听一次。",
      summary: "极近轨木石黄铜悬空露台，距太阳耀斑层仅 38 m、公转周期仅 95 秒；露台中央孤椅旁循环播放着完整的六声部合奏。",
      warning: "强太阳磁场干扰 · 自动驾驶不可用（仅支持手动切向速度匹配靠泊）",
      renderImg: "./references/06_easter_eggs/01_station_sun_44th_sunset.jpg",
      captureImg: "./design/assets/station.jpg",
      hidden: true,
      harmonics: [0.5, 1, 1.25, 1.5, 2.0, 3.0],
      waveSpeed: 2.3
    },
    {
      id: "planet_shadow",
      index: 7,
      code: "B-613",
      name: "B-613 暗影星",
      freq: 990.0,
      orbit: 990,
      radius: 12,
      soi: 30,
      gravity: "2.0 m/s² (0.2g)",
      period: 540,
      spin: 100,
      phase: 2.48,
      color: "#93c9ff",
      signal: "星海里的围巾",
      landmark: "金色围巾",
      instrument: "深空风铃 · Shadow Chimes",
      note: "黑暗里有一小截金色，在替远行的人指路。",
      summary: "与 330 号外星同步公转，永恒潜藏在本影圆锥深处。驶入阴影并点亮飞船大灯，蛇吞象山脊、旧双翼机与飘动围巾骤然现身。",
      warning: "外星本影隐藏频段 · 需手动近距探测并开启飞船大灯显形",
      renderImg: "./references/06_easter_eggs/02_hidden_asteroid_boa_fox.jpg",
      captureImg: "./design/assets/shadow.jpg",
      hidden: true,
      harmonics: [1, 1.414, 2.0, 2.828],
      waveSpeed: 1.35
    }
  ];

  const PRIMARY_PLANETS = PLANETS.filter((p) => !p.hidden);
  const FREQ_MIN = 170.0;
  const FREQ_MAX = 1000.0;
  const LOCK_WINDOW = 16.0; // kHz capture radius
  const SNAP_LOCK = 7.5;

  /* =========================================================================
     2. Authentic Postcard Ink Studies (Ported directly from SignalAlbum.kt)
     ========================================================================= */
  function buildPostcardSVG(index, ink) {
    const els = [];
    const tx = (x) => (50 + x * 0.44).toFixed(1);
    const ty = (y) => (50 + y * 0.92).toFixed(1);
    const line = (x1, y1, x2, y2, w = 1.6) =>
      els.push(`<line x1="${tx(x1)}" y1="${ty(y1)}" x2="${tx(x2)}" y2="${ty(y2)}" stroke="${ink}" stroke-width="${w}" stroke-linecap="round"/>`);
    const oval = (x, y, w, h, sw = 1.5) => {
      const cx = (50 + (x + w / 2) * 0.44).toFixed(1);
      const cy = (50 + (y + h / 2) * 0.92).toFixed(1);
      const rx = ((w / 2) * 0.44).toFixed(1);
      const ry = ((h / 2) * 0.92).toFixed(1);
      els.push(`<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" fill="none" stroke="${ink}" stroke-width="${sw}"/>`);
    };
    const dot = (x, y, r = 2.4) =>
      els.push(`<circle cx="${tx(x)}" cy="${ty(y)}" r="${r}" fill="${ink}"/>`);

    // Subtle star dust specks
    let seed = 612 + index * 37;
    const rand = () => {
      seed = (seed * 16807) % 2147483647;
      return (seed - 1) / 2147483646;
    };
    for (let i = 0; i < 14; i++) {
      const sx = (rand() * 2 - 1) * 95;
      const sy = (rand() * 2 - 1) * 40;
      if (sx * sx * 0.35 + sy * sy > 1100) {
        els.push(`<circle cx="${tx(sx)}" cy="${ty(sy)}" r="${(0.8 + rand() * 0.9).toFixed(1)}" fill="${ink}" opacity="0.55"/>`);
      }
    }

    if (index === 0) {
      // Compass (SAHARA)
      oval(-30, -30, 60, 60);
      oval(-23, -23, 46, 46, 1.1);
      for (let i = 0; i < 8; i++) {
        const a = (i * Math.PI) / 4;
        line(Math.cos(a) * 26, Math.sin(a) * 26, Math.cos(a) * 33, Math.sin(a) * 33, 1.2);
      }
      line(-12, 17, 1, 4, 1.5);
      line(-12, 17, -3, -3, 1.5);
      line(1, 4, 12, -17, 2.5);
      line(-3, -3, 12, -17, 1.4);
    } else if (index === 1) {
      // Glass dome Rose (B-612)
      oval(-26, 25, 52, 8);
      els.push(`<path d="M ${tx(-22)} ${ty(27)} L ${tx(-22)} ${ty(-12)} A 10 20 0 0 1 ${tx(22)} ${ty(-12)} L ${tx(22)} ${ty(27)}" fill="none" stroke="${ink}" stroke-width="1.6"/>`);
      line(0, 26, -2, -2, 1.6);
      line(0, 15, 11, 8, 1.4);
      line(-1, 11, -11, 4, 1.4);
      oval(-10, -16, 20, 14, 1.6);
      oval(-6, -13, 12, 9, 1.2);
    } else if (index === 2) {
      // Lamplighter streetlamp (AST-329)
      line(0, -2, 0, 31, 2.4);
      line(-12, 32, 12, 32, 2.4);
      line(-14, -22, 14, -22, 2.0);
      for (const s of [-1, 1]) {
        line(13 * s, -22, 8 * s, -3, 1.5);
        line(13 * s, -22, 0, -33, 1.5);
        line(0, -3, 8 * s, -3, 1.5);
        line(22 * s, -14, 34 * s, -17, 1.3);
      }
      dot(0, -12, 3.6);
    } else if (index === 3) {
      // Ringed planet (RING-04)
      oval(-24, -24, 48, 48, 1.7);
      oval(-48, -10, 96, 20, 1.5);
      oval(-41, -7, 82, 14, 1.1);
      dot(34, 8, 2.8);
    } else if (index === 4) {
      // Ancient Well (WELL-05)
      oval(-24, 6, 48, 13);
      oval(-24, 21, 48, 13);
      for (const x of [-19, 19]) {
        line(x, 11, x, -18, 2.1);
        line(x, -18, 0, -34, 1.7);
      }
      line(-28, -17, 28, -17, 1.8);
      line(0, -15, 0, 12, 1.4);
      for (const x of [-24, 24]) line(x, 12, x, 27, 1.6);
    } else if (index === 5) {
      // Bronze Armillary Sphere (RIDGE-06)
      oval(-28, -28, 56, 56, 1.7);
      oval(-11, -28, 22, 56, 1.3);
      oval(-28, -8, 56, 16, 1.3);
      line(-24, 25, 24, -25, 2.0);
      line(-14, 32, 14, 32, 2.0);
    } else if (index === 6) {
      // 44th Sunset (SUN-44)
      els.push(`<path d="M ${tx(-32)} ${ty(6)} A 14 28 0 0 1 ${tx(32)} ${ty(6)}" fill="none" stroke="${ink}" stroke-width="2"/>`);
      for (let i = 0; i <= 6; i++) {
        const a = (Math.PI * i) / 6;
        line(36 * Math.cos(a), 6 - 30 * Math.sin(a), 44 * Math.cos(a), 6 - 36 * Math.sin(a), 1.3);
      }
      for (let i = 0; i < 4; i++) {
        line(-38 + i * 7, 13 + i * 6, 38 - i * 7, 13 + i * 6, 1.4);
      }
    } else {
      // Flowing Golden Scarf (B-613)
      let d1 = "";
      let d2 = "";
      for (let i = -38; i <= 38; i += 4) {
        const y1 = -6 + 11 * Math.sin(i * 0.11);
        const y2 = 6 + 11 * Math.sin(i * 0.11);
        d1 += (i === -38 ? "M " : "L ") + `${tx(i)} ${ty(y1)} `;
        d2 += (i === -38 ? "M " : "L ") + `${tx(i)} ${ty(y2)} `;
      }
      els.push(`<path d="${d1}" fill="none" stroke="${ink}" stroke-width="1.8" stroke-linecap="round"/>`);
      els.push(`<path d="${d2}" fill="none" stroke="${ink}" stroke-width="1.8" stroke-linecap="round"/>`);
    }

    return `<svg viewBox="0 0 100 100" aria-hidden="true">${els.join("")}</svg>`;
  }

  /* =========================================================================
     3. Authentic 90 BPM / 24-Beat Score Synthesizer (Web Audio API, Muted by default)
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
      this.beatSec = 60 / 90; // 90 BPM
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

      // Warm vintage deep-space radio static
      const bufferSize = ctx.sampleRate * 2;
      const noiseBuf = ctx.createBuffer(1, bufferSize, ctx.sampleRate);
      const data = noiseBuf.getChannelData(0);
      let b0 = 0, b1 = 0, b2 = 0;
      for (let i = 0; i < bufferSize; i++) {
        const w = Math.random() * 2 - 1;
        b0 = 0.997 * b0 + w * 0.029;
        b1 = 0.985 * b1 + w * 0.032;
        b2 = 0.950 * b2 + w * 0.048;
        data[i] = (b0 + b1 + b2 + w * 0.12) * 0.55;
      }
      const noise = ctx.createBufferSource();
      noise.buffer = noiseBuf;
      noise.loop = true;

      this.staticFilter = ctx.createBiquadFilter();
      this.staticFilter.type = "bandpass";
      this.staticFilter.frequency.value = 1100;
      this.staticFilter.Q.value = 1.6;

      this.staticGain = ctx.createGain();
      this.staticGain.gain.value = 0.0;

      noise.connect(this.staticFilter);
      this.staticFilter.connect(this.staticGain);
      this.staticGain.connect(this.master);
      noise.start();

      // Create per-stem buses so all 6 voices stay phase-locked on one clock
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
        this.master.gain.setTargetAtTime(0.42, this.ctx.currentTime, 0.12);
        if (!this.timer) {
          this.timer = setInterval(() => this.schedule(), 70);
        }
      } else {
        this.master.gain.setTargetAtTime(0.0001, this.ctx.currentTime, 0.1);
        if (this.timer) {
          clearInterval(this.timer);
          this.timer = null;
        }
      }
      return this.enabled;
    }

    setMix(lockPlanet, strength, chorusMode) {
      if (!this.ctx || !this.enabled) return;
      const now = this.ctx.currentTime;
      const staticLevel = chorusMode ? 0.015 : Math.max(0.018, (1 - strength) * 0.24);
      this.staticGain.gain.setTargetAtTime(staticLevel, now, 0.08);
      this.staticFilter.frequency.setTargetAtTime(700 + strength * 950, now, 0.12);

      Object.keys(this.stemGains).forEach((id) => {
        let target = 0.0;
        if (chorusMode || (lockPlanet && lockPlanet.id === "station_sun" && strength > 0.65)) {
          target = 0.56;
        } else if (lockPlanet && lockPlanet.id === "planet_shadow" && strength > 0.55) {
          target = (id === "planet_rose" || id === "planet_ring") ? 0.44 * strength : 0.12 * strength;
        } else if (lockPlanet && lockPlanet.id === id) {
          target = 0.85 * strength;
        } else if (strength > 0.72) {
          target = 0.04; // faint distant star-sea bed
        }
        this.stemGains[id].gain.setTargetAtTime(target, now, 0.12);
      });
    }

    schedule() {
      if (!this.ctx || !this.enabled) return;
      const now = this.ctx.currentTime;
      const elapsedBeats = ((now - this.startTime) / this.beatSec);
      const lookaheadBeats = 0.28;
      const fromBeat = this.lastBeat;
      const toBeat = elapsedBeats + lookaheadBeats;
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
        // Music box / Celesta bell
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, safeStart);
        const overtone = ctx.createOscillator();
        const overGain = ctx.createGain();
        overtone.type = "triangle";
        overtone.frequency.setValueAtTime(freq * 2.0, safeStart);
        overGain.gain.setValueAtTime(vel * 0.11, safeStart);
        overGain.gain.exponentialRampToValueAtTime(0.0008, safeStart + Math.min(dur, 0.55));
        overtone.connect(overGain);
        overGain.connect(bus);
        overtone.start(safeStart);
        overtone.stop(safeStart + Math.min(dur, 0.65));

        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.28, safeStart + 0.012);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + Math.max(0.45, dur * 1.15));
      } else if (id === "planet_home") {
        // Warm bowed strings pad
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, safeStart);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.value = 1150;
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.14, safeStart + 0.35);
        env.gain.setValueAtTime(vel * 0.12, safeStart + Math.max(0.4, dur - 0.3));
        env.gain.linearRampToValueAtTime(0.0001, safeStart + dur + 0.15);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.2);
        return;
      } else if (id === "planet_twilight") {
        // Soft harmonica reed with gentle glide
        osc.type = "sawtooth";
        osc.frequency.setValueAtTime(freq * 0.992, safeStart);
        osc.frequency.linearRampToValueAtTime(freq, safeStart + 0.08);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.value = 1350;
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.13, safeStart + 0.14);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur + 0.1);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.15);
        return;
      } else if (id === "planet_ring") {
        // Harp pluck
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, safeStart);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.22, safeStart + 0.015);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur * 1.05);
      } else if (id === "planet_well") {
        // Nylon guitar warm pluck
        osc.type = "triangle";
        osc.frequency.setValueAtTime(freq, safeStart);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.setValueAtTime(1900, safeStart);
        filt.frequency.exponentialRampToValueAtTime(620, safeStart + Math.min(dur, 0.7));
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.24, safeStart + 0.014);
        env.gain.exponentialRampToValueAtTime(0.0008, safeStart + dur);
        osc.start(safeStart);
        osc.stop(safeStart + dur + 0.08);
        return;
      } else {
        // Cello low bass
        osc.type = "sawtooth";
        osc.frequency.setValueAtTime(freq, safeStart);
        const filt = ctx.createBiquadFilter();
        filt.type = "lowpass";
        filt.frequency.value = 520;
        osc.connect(filt);
        filt.connect(env);
        env.connect(bus);
        env.gain.setValueAtTime(0.0001, safeStart);
        env.gain.linearRampToValueAtTime(vel * 0.24, safeStart + 0.22);
        env.gain.setValueAtTime(vel * 0.20, safeStart + Math.max(0.3, dur - 0.25));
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
     4. Full-Bleed 6DoF Inertial Bubble-Ship Starfield Canvas
     ========================================================================= */
  function initSkyCanvas(state) {
    const canvas = document.getElementById("sky-canvas");
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    let width = 0;
    let height = 0;
    let dpr = Math.min(window.devicePixelRatio || 1, 2);

    const stars = [];
    const dust = [];
    let pointerX = 0;
    let pointerY = 0;
    let driftX = 0;
    let driftY = 0;
    let velX = 0;
    let velY = 0;

    function seedField() {
      stars.length = 0;
      dust.length = 0;
      const starCount = Math.min(220, Math.floor((width * height) / 7200) + 80);
      for (let i = 0; i < starCount; i++) {
        stars.push({
          x: Math.random() * width,
          y: Math.random() * height,
          z: 0.25 + Math.random() * 1.15,
          r: 0.45 + Math.random() * 1.55,
          twinkle: Math.random() * Math.PI * 2,
          speed: 0.4 + Math.random() * 1.3,
          warm: Math.random() < 0.38
        });
      }
      for (let i = 0; i < 42; i++) {
        dust.push({
          x: Math.random() * width,
          y: Math.random() * height,
          vx: (Math.random() - 0.5) * 0.22,
          vy: -0.08 - Math.random() * 0.24,
          r: 0.9 + Math.random() * 1.8,
          phase: Math.random() * Math.PI * 2
        });
      }
    }

    function resize() {
      width = window.innerWidth;
      height = window.innerHeight;
      dpr = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.floor(width * dpr);
      canvas.height = Math.floor(height * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      seedField();
    }

    window.addEventListener("resize", resize);
    window.addEventListener("pointermove", (e) => {
      pointerX = (e.clientX / Math.max(1, width) - 0.5) * 2;
      pointerY = (e.clientY / Math.max(1, height) - 0.5) * 2;
    }, { passive: true });

    resize();

    function frame(ts) {
      const t = ts * 0.001;
      // 6DoF smooth inertial spring-damper drift
      velX = velX * 0.92 + (pointerX * 26 - driftX) * 0.015;
      velY = velY * 0.92 + (pointerY * 18 - driftY) * 0.015;
      driftX += velX;
      driftY += velY;

      ctx.clearRect(0, 0, width, height);

      // Subtle curved cockpit orbital hairlines
      ctx.save();
      ctx.strokeStyle = state.chorusMode ? "rgba(247, 216, 166, 0.11)" : "rgba(232, 184, 125, 0.055)";
      ctx.lineWidth = 1;
      const cx = width * 0.78 - driftX * 0.4;
      const cy = height * 0.18 - driftY * 0.35;
      for (let i = 1; i <= 4; i++) {
        ctx.beginPath();
        ctx.arc(cx, cy, i * Math.min(width, height) * 0.32, 0, Math.PI * 2);
        ctx.stroke();
      }
      ctx.restore();

      // Parallax stars
      for (let i = 0; i < stars.length; i++) {
        const s = stars[i];
        const sx = (s.x - driftX * s.z + width * 2) % width;
        const sy = (s.y - driftY * s.z - window.scrollY * 0.06 * s.z + height * 4) % height;
        const alpha = 0.25 + 0.58 * (0.5 + 0.5 * Math.sin(t * s.speed + s.twinkle));
        ctx.fillStyle = s.warm
          ? `rgba(247, 216, 166, ${alpha.toFixed(3)})`
          : `rgba(186, 224, 255, ${(alpha * 0.85).toFixed(3)})`;
        ctx.beginPath();
        ctx.arc(sx, sy, s.r, 0, Math.PI * 2);
        ctx.fill();
      }

      // Rose-gold drifting dust / fireflies during Star-Sea Chorus
      const dustLimit = state.chorusMode ? dust.length : 18;
      for (let i = 0; i < dustLimit; i++) {
        const d = dust[i];
        d.x = (d.x + d.vx + width) % width;
        d.y = (d.y + d.vy * (state.chorusMode ? 1.8 : 0.7) + height) % height;
        const pulse = 0.3 + 0.7 * (0.5 + 0.5 * Math.sin(t * 2.1 + d.phase));
        const px = (d.x - driftX * 0.8 + width) % width;
        const py = (d.y - driftY * 0.8 + height) % height;
        const rad = d.r * (state.chorusMode ? 1.55 : 1.0);
        const grad = ctx.createRadialGradient(px, py, 0, px, py, rad * 4.2);
        grad.addColorStop(0, `rgba(255, 222, 168, ${(pulse * (state.chorusMode ? 0.85 : 0.42)).toFixed(3)})`);
        grad.addColorStop(1, "rgba(255, 137, 121, 0)");
        ctx.fillStyle = grad;
        ctx.beginPath();
        ctx.arc(px, py, rad * 4.2, 0, Math.PI * 2);
        ctx.fill();
      }

      requestAnimationFrame(frame);
    }

    requestAnimationFrame(frame);
  }

  /* =========================================================================
     5. Interactive Solar System Orrery & Radio Tuner Controller
     ========================================================================= */
  function initRadioConsole() {
    const orreryCanvas = document.getElementById("orrery-canvas");
    const scopeCanvas = document.getElementById("scope-canvas");
    const freqSlider = document.getElementById("freq-slider");
    const freqValueEl = document.getElementById("freq-value");
    const lockBadgeEl = document.getElementById("lock-badge");
    const statusBeaconEl = document.getElementById("status-beacon");
    const signalPctEl = document.getElementById("signal-pct");
    const signalBarEl = document.getElementById("signal-bar-fill");
    const snrEl = document.getElementById("snr-value");
    const orreryHudEl = document.getElementById("orrery-hud");
    const dialEl = document.getElementById("rotary-dial");
    const dialNeedleEl = document.getElementById("dial-needle");
    const audioBtn = document.getElementById("audio-toggle");
    const headlightBtn = document.getElementById("headlight-toggle");
    const chorusBtn = document.getElementById("chorus-toggle");
    const chorusBanner = document.getElementById("chorus-banner");
    const secretPresets = document.getElementById("secret-presets");
    const presetButtons = Array.from(document.querySelectorAll(".preset-btn[data-planet-id]"));
    const collectionCountEl = document.getElementById("collection-count");
    const collectionPips = Array.from(document.querySelectorAll(".collection-pip[data-pip-id]"));

    // Lore card elements
    const loreImg = document.getElementById("lore-img");
    const loreMediaToggle = document.getElementById("lore-media-toggle");
    const loreCode = document.getElementById("lore-code");
    const loreTitle = document.getElementById("lore-title");
    const loreInk = document.getElementById("lore-ink");
    const loreQuote = document.getElementById("lore-quote");
    const loreSummary = document.getElementById("lore-summary");
    const loreStats = document.getElementById("lore-stats");
    const loreWarning = document.getElementById("lore-warning");

    const synth = new B612RadioSynth();

    const state = {
      freq: 420.0,         // Start locked onto B-612 Rose!
      targetFreq: 420.0,
      lockedPlanet: PLANETS[1],
      strength: 1.0,
      headlights: false,
      chorusMode: false,
      mediaView: "render", // "render" | "capture"
      discovered: new Set(["planet_rose"]),
      simTime: 0,
      planetScreenPos: {},
      shipPos: { x: 0, y: 0 }
    };

    initSkyCanvas(state);

    function evaluateTuning(freq) {
      let best = null;
      let bestDist = Infinity;
      for (let i = 0; i < PLANETS.length; i++) {
        const p = PLANETS[i];
        const dist = Math.abs(freq - p.freq);
        if (dist < bestDist) {
          bestDist = dist;
          best = p;
        }
      }
      if (!best || bestDist > LOCK_WINDOW) {
        return { planet: null, strength: 0, locked: false };
      }
      const norm = 1 - bestDist / LOCK_WINDOW;
      const strength = Math.pow(norm, 1.35);
      return {
        planet: best,
        strength,
        locked: bestDist <= SNAP_LOCK
      };
    }

    function updateCollectionUI() {
      const count = PRIMARY_PLANETS.filter((p) => state.discovered.has(p.id)).length;
      if (collectionCountEl) {
        collectionCountEl.textContent = `${count} / 6`;
      }
      collectionPips.forEach((pip) => {
        const id = pip.getAttribute("data-pip-id");
        const p = PLANETS.find((item) => item.id === id);
        if (state.discovered.has(id) && p) {
          pip.classList.add("is-found");
          pip.style.background = p.color;
          pip.style.color = p.color;
        }
      });
      if (count === PRIMARY_PLANETS.length && !state.chorusMode && chorusBanner) {
        chorusBanner.classList.add("is-visible");
      }
    }

    function renderLoreCard(planet, locked) {
      if (!planet || !locked) {
        document.documentElement.style.setProperty("--accent-active", "#7dd8eb");
        loreCode.textContent = "DEEP SPACE BAND · SEARCHING";
        loreTitle.textContent = "星际底噪 · 等待锁定星辰频率";
        loreInk.innerHTML = buildPostcardSVG(-1, "#7dd8eb");
        loreQuote.textContent = "转动黄铜调频旋钮、拖动频段滑杆，或在左侧星图仪上点击任意公转星球以捕获它的空间乐声。";
        loreSummary.textContent = "六颗主星分布于 310–880 kHz 轨道频段；开启「飞船大灯」可进一步扫描日冕极近轨与外星本影隐藏信号。";
        loreStats.innerHTML = `<span class="lore-chip">BAND 170–1000 kHz</span><span class="lore-chip">90 BPM · 16s LOOP</span><span class="lore-chip">C MAJOR / F LYDIAN</span>`;
        loreWarning.hidden = true;
        return;
      }

      document.documentElement.style.setProperty("--accent-active", planet.color);
      loreCode.textContent = `${planet.code} · ${planet.freq.toFixed(1)} kHz · ${planet.instrument}`;
      loreTitle.textContent = `${planet.name} · 【${planet.signal}】`;
      loreInk.innerHTML = buildPostcardSVG(planet.index, planet.color);
      loreQuote.textContent = `“${planet.note}”`;
      loreSummary.textContent = planet.summary;

      const src = state.mediaView === "capture" ? planet.captureImg : planet.renderImg;
      if (loreImg && loreImg.getAttribute("src") !== src) {
        loreImg.setAttribute("src", src);
        loreImg.setAttribute("alt", `${planet.name} — ${planet.landmark}`);
      }
      if (loreMediaToggle) {
        loreMediaToggle.textContent = state.mediaView === "capture" ? "切换星球全景" : "切换实机抓帧";
      }

      loreStats.innerHTML = [
        `轨道 ${planet.orbit} m`,
        `半径 R ${planet.radius} m`,
        `重力 ${planet.gravity}`,
        `公转 ${planet.period}s`,
        `地标 · ${planet.landmark}`
      ].map((s) => `<span class="lore-chip">${s}</span>`).join("");

      if (planet.warning) {
        loreWarning.textContent = planet.warning;
        loreWarning.hidden = false;
      } else {
        loreWarning.hidden = true;
      }
    }

    function applyFrequency(freq, fromUserDrag = false) {
      const clamped = Math.max(FREQ_MIN, Math.min(FREQ_MAX, freq));
      state.freq = clamped;
      if (fromUserDrag) state.targetFreq = clamped;

      const { planet, strength, locked } = evaluateTuning(clamped);
      const prevId = state.lockedPlanet ? state.lockedPlanet.id : null;
      state.lockedPlanet = locked ? planet : null;
      state.strength = strength;

      if (locked && planet && !state.discovered.has(planet.id)) {
        state.discovered.add(planet.id);
        updateCollectionUI();
      }

      if (freqSlider && document.activeElement !== freqSlider) {
        freqSlider.value = clamped.toFixed(1);
      }
      if (freqValueEl) {
        freqValueEl.textContent = clamped.toFixed(1);
      }
      if (dialNeedleEl) {
        const ratio = (clamped - FREQ_MIN) / (FREQ_MAX - FREQ_MIN);
        const deg = -135 + ratio * 270;
        dialNeedleEl.style.transform = `rotate(${deg.toFixed(1)}deg)`;
      }

      const pct = Math.round((state.chorusMode ? 1 : strength) * 100);
      if (signalPctEl) signalPctEl.textContent = `${pct}%`;
      if (signalBarEl) signalBarEl.style.width = `${pct}%`;
      if (snrEl) {
        const snr = state.chorusMode ? "+28.4 dB · 6/6 SYNC" : (locked ? `+${(14 + strength * 12).toFixed(1)} dB` : `${(-12 + strength * 18).toFixed(1)} dB`);
        snrEl.textContent = `SNR ${snr}`;
      }

      if (lockBadgeEl) {
        if (state.chorusMode) {
          lockBadgeEl.textContent = "FINALE · 六星合鸣 90 BPM";
          lockBadgeEl.classList.add("is-locked");
        } else if (locked && planet) {
          lockBadgeEl.textContent = `LOCKED · ${planet.code} ${planet.signal}`;
          lockBadgeEl.classList.add("is-locked");
        } else if (planet && strength > 0.2) {
          lockBadgeEl.textContent = `ACQUIRING · ${planet.code}`;
          lockBadgeEl.classList.remove("is-locked");
        } else {
          lockBadgeEl.textContent = "SCANNING · 深空频段";
          lockBadgeEl.classList.remove("is-locked");
        }
      }

      if (statusBeaconEl) {
        statusBeaconEl.classList.toggle("is-locked", Boolean(locked && !state.chorusMode));
        statusBeaconEl.classList.toggle("is-chorus", state.chorusMode);
      }

      if (orreryHudEl) {
        if (state.chorusMode) {
          orreryHudEl.textContent = "SYMPHONY: 6/6 PHASE-LOCKED | 90 BPM | RING SURROUND";
        } else if (locked && planet) {
          orreryHudEl.textContent = `LOCK: ${planet.code} | ORBIT ${planet.orbit}m | R ${planet.radius}m`;
        } else {
          orreryHudEl.textContent = `BAND ${clamped.toFixed(1)} kHz | FREE DRIFT 6DoF`;
        }
      }

      presetButtons.forEach((btn) => {
        const id = btn.getAttribute("data-planet-id");
        btn.classList.toggle("is-active", Boolean(locked && planet && planet.id === id));
      });

      const nextId = state.lockedPlanet ? state.lockedPlanet.id : null;
      if (prevId !== nextId || !loreTitle.dataset.init) {
        loreTitle.dataset.init = "1";
        renderLoreCard(planet, locked);
      }

      synth.setMix(planet, strength, state.chorusMode);
    }

    function tuneToPlanet(planetId, scrollIntoView = false) {
      const planet = PLANETS.find((p) => p.id === planetId);
      if (!planet) return;
      if (planet.hidden && !state.headlights) {
        setHeadlights(true);
      }
      state.targetFreq = planet.freq;
      if (scrollIntoView) {
        const section = document.getElementById("radio-tuner");
        if (section) section.scrollIntoView({ behavior: "smooth", block: "start" });
      }
    }

    function setHeadlights(on) {
      state.headlights = on;
      if (headlightBtn) {
        headlightBtn.classList.toggle("is-on", on);
        headlightBtn.setAttribute("aria-pressed", String(on));
        headlightBtn.textContent = on ? "✦ 飞船大灯：已开启（隐藏星可见）" : "✧ 开启飞船大灯 · 探测隐藏频段";
      }
      if (secretPresets) {
        secretPresets.classList.toggle("is-revealed", on);
      }
    }

    function setChorusMode(on) {
      state.chorusMode = on;
      if (chorusBtn) {
        chorusBtn.classList.toggle("is-on", on);
        chorusBtn.setAttribute("aria-pressed", String(on));
        chorusBtn.textContent = on ? "♫ 停止星海合鸣" : "♫ 触发 6/6 星海合鸣";
      }
      if (chorusBanner) {
        chorusBanner.classList.toggle("is-visible", on);
      }
      if (on) {
        PRIMARY_PLANETS.forEach((p) => state.discovered.add(p.id));
        updateCollectionUI();
      }
      applyFrequency(state.freq, false);
    }

    // Bind controls
    if (freqSlider) {
      freqSlider.addEventListener("input", (e) => {
        applyFrequency(parseFloat(e.target.value), true);
      });
    }

    if (dialEl) {
      let dragging = false;
      let startX = 0;
      let startY = 0;
      let startFreq = state.freq;

      dialEl.addEventListener("pointerdown", (e) => {
        dragging = true;
        startX = e.clientX;
        startY = e.clientY;
        startFreq = state.freq;
        dialEl.setPointerCapture(e.pointerId);
      });

      dialEl.addEventListener("pointermove", (e) => {
        if (!dragging) return;
        const delta = (e.clientX - startX) - (e.clientY - startY) * 0.85;
        applyFrequency(startFreq + delta * 1.65, true);
      });

      const endDrag = () => { dragging = false; };
      dialEl.addEventListener("pointerup", endDrag);
      dialEl.addEventListener("pointercancel", endDrag);
    }

    presetButtons.forEach((btn) => {
      btn.addEventListener("click", () => {
        tuneToPlanet(btn.getAttribute("data-planet-id"), false);
      });
    });

    document.querySelectorAll("[data-tune-planet]").forEach((btn) => {
      btn.addEventListener("click", () => {
        tuneToPlanet(btn.getAttribute("data-tune-planet"), true);
      });
    });

    if (loreMediaToggle) {
      loreMediaToggle.addEventListener("click", () => {
        state.mediaView = state.mediaView === "render" ? "capture" : "render";
        if (state.lockedPlanet) renderLoreCard(state.lockedPlanet, true);
      });
    }

    if (audioBtn) {
      audioBtn.addEventListener("click", () => {
        const active = synth.toggle();
        audioBtn.classList.toggle("is-on", active);
        audioBtn.setAttribute("aria-pressed", String(active));
        audioBtn.textContent = active ? "🔊 声波监听中 · 90 BPM" : "🔇 开启声波监听 · 90 BPM 合成器";
        if (active) {
          synth.setMix(state.lockedPlanet, state.strength, state.chorusMode);
        }
      });
    }

    if (headlightBtn) {
      headlightBtn.addEventListener("click", () => setHeadlights(!state.headlights));
    }

    if (chorusBtn) {
      chorusBtn.addEventListener("click", () => setChorusMode(!state.chorusMode));
    }

    // Click on Orrery Canvas to tune planet directly
    if (orreryCanvas) {
      orreryCanvas.addEventListener("click", (e) => {
        const rect = orreryCanvas.getBoundingClientRect();
        const x = e.clientX - rect.left;
        const y = e.clientY - rect.top;
        let hit = null;
        let bestD = 30;
        Object.entries(state.planetScreenPos).forEach(([id, pos]) => {
          const d = Math.hypot(x - pos.x, y - pos.y);
          if (d < bestD) {
            bestD = d;
            hit = id;
          }
        });
        if (hit) tuneToPlanet(hit, false);
      });
    }

    // Render Loop: Orrery Star Chart + Live Oscilloscope + Smooth Dial Glide
    const orreryCtx = orreryCanvas ? orreryCanvas.getContext("2d") : null;
    const scopeCtx = scopeCanvas ? scopeCanvas.getContext("2d") : null;
    let lastTs = 0;

    function drawOrrery(t) {
      if (!orreryCanvas || !orreryCtx) return;
      const rect = orreryCanvas.getBoundingClientRect();
      const w = rect.width;
      const h = rect.height;
      if (w < 10 || h < 10) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      if (orreryCanvas.width !== Math.floor(w * dpr) || orreryCanvas.height !== Math.floor(h * dpr)) {
        orreryCanvas.width = Math.floor(w * dpr);
        orreryCanvas.height = Math.floor(h * dpr);
      }
      orreryCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
      orreryCtx.clearRect(0, 0, w, h);

      const cx = w * 0.5;
      const cy = h * 0.5;
      const maxR = Math.min(w, h) * 0.445;

      // Astrolabe degree reticle rings & crosshairs
      orreryCtx.save();
      orreryCtx.strokeStyle = "rgba(232, 184, 125, 0.09)";
      orreryCtx.lineWidth = 1;
      orreryCtx.beginPath();
      orreryCtx.moveTo(cx - maxR - 8, cy);
      orreryCtx.lineTo(cx + maxR + 8, cy);
      orreryCtx.moveTo(cx, cy - maxR - 8);
      orreryCtx.lineTo(cx, cy + maxR + 8);
      orreryCtx.stroke();

      // Outer brass degree ring
      orreryCtx.strokeStyle = "rgba(232, 184, 125, 0.22)";
      orreryCtx.beginPath();
      orreryCtx.arc(cx, cy, maxR + 4, 0, Math.PI * 2);
      orreryCtx.stroke();

      for (let deg = 0; deg < 360; deg += 15) {
        const a = (deg * Math.PI) / 180;
        const inner = maxR + (deg % 45 === 0 ? -4 : 0);
        const outer = maxR + 4;
        orreryCtx.beginPath();
        orreryCtx.moveTo(cx + Math.cos(a) * inner, cy + Math.sin(a) * inner);
        orreryCtx.lineTo(cx + Math.cos(a) * outer, cy + Math.sin(a) * outer);
        orreryCtx.stroke();
      }
      orreryCtx.restore();

      const scaleOrbit = (orbitMeters) => {
        // Non-linear astrolabe spacing so 178m..990m stays crisp and balanced
        const minO = 140;
        const maxO = 1020;
        const norm = (orbitMeters - minO) / (maxO - minO);
        return maxR * (0.19 + norm * 0.81);
      };

      // Blazing Center Sun + 3 Golden Corona Rings in Chorus mode
      const sunGrad = orreryCtx.createRadialGradient(cx, cy, 2, cx, cy, maxR * 0.20);
      sunGrad.addColorStop(0, "#fff4d1");
      sunGrad.addColorStop(0.32, "#ffaa4c");
      sunGrad.addColorStop(0.68, "rgba(255, 126, 48, 0.34)");
      sunGrad.addColorStop(1, "rgba(255, 126, 48, 0)");
      orreryCtx.fillStyle = sunGrad;
      orreryCtx.beginPath();
      orreryCtx.arc(cx, cy, maxR * 0.20, 0, Math.PI * 2);
      orreryCtx.fill();

      orreryCtx.fillStyle = "#ffe5a8";
      orreryCtx.beginPath();
      orreryCtx.arc(cx, cy, Math.max(8, maxR * 0.068), 0, Math.PI * 2);
      orreryCtx.fill();

      if (state.chorusMode) {
        for (let k = 0; k < 3; k++) {
          const pulseR = maxR * (0.14 + k * 0.055) + Math.sin(t * 2.4 + k) * 3;
          orreryCtx.strokeStyle = `rgba(247, 216, 166, ${(0.55 - k * 0.14).toFixed(2)})`;
          orreryCtx.lineWidth = 1.4;
          orreryCtx.beginPath();
          orreryCtx.arc(cx, cy, pulseR, 0, Math.PI * 2);
          orreryCtx.stroke();
        }
      }

      // Compute & draw planets
      const simSpeed = 5.5; // gentle visible orbital motion preserving true relative periods
      state.planetScreenPos = {};
      let lockedPos = null;

      PLANETS.forEach((p) => {
        const isLocked = state.lockedPlanet && state.lockedPlanet.id === p.id;
        const visible = !p.hidden || state.headlights || isLocked;
        const rOrbit = scaleOrbit(p.orbit);

        if (visible) {
          orreryCtx.save();
          orreryCtx.strokeStyle = isLocked
            ? p.color
            : (p.hidden ? "rgba(147, 201, 255, 0.22)" : "rgba(232, 184, 125, 0.17)");
          orreryCtx.lineWidth = isLocked ? 1.4 : 0.9;
          if (p.hidden) orreryCtx.setLineDash([4, 4]);
          orreryCtx.beginPath();
          orreryCtx.arc(cx, cy, rOrbit, 0, Math.PI * 2);
          orreryCtx.stroke();
          orreryCtx.restore();
        }

        const omega = (Math.PI * 2) / p.period;
        const angle = p.phase + t * simSpeed * omega - Math.PI / 2;
        const px = cx + Math.cos(angle) * rOrbit;
        const py = cy + Math.sin(angle) * rOrbit;

        if (!visible) return;

        state.planetScreenPos[p.id] = { x: px, y: py };

        // Umbra cone behind RIDGE-06 when headlights active
        if (p.id === "planet_ridge" && state.headlights) {
          orreryCtx.save();
          const dirX = Math.cos(angle);
          const dirY = Math.sin(angle);
          const grad = orreryCtx.createLinearGradient(px, py, px + dirX * 52, py + dirY * 52);
          grad.addColorStop(0, "rgba(147, 201, 255, 0.22)");
          grad.addColorStop(1, "rgba(147, 201, 255, 0)");
          orreryCtx.strokeStyle = grad;
          orreryCtx.lineWidth = 10;
          orreryCtx.beginPath();
          orreryCtx.moveTo(px, py);
          orreryCtx.lineTo(px + dirX * 48, py + dirY * 48);
          orreryCtx.stroke();
          orreryCtx.restore();
        }

        // Expanding golden radio wave ripples when locked or in chorus mode
        if (isLocked || (state.chorusMode && !p.hidden)) {
          for (let wv = 0; wv < 2; wv++) {
            const phase = ((t * 0.9 + wv * 0.5) % 1);
            const rr = 8 + phase * 24;
            orreryCtx.strokeStyle = p.color;
            orreryCtx.globalAlpha = (1 - phase) * 0.65;
            orreryCtx.lineWidth = 1.2;
            orreryCtx.beginPath();
            orreryCtx.arc(px, py, rr, 0, Math.PI * 2);
            orreryCtx.stroke();
          }
          orreryCtx.globalAlpha = 1;
        }

        // Planet node
        const dotR = p.hidden ? 4.4 : (4.8 + (p.radius / 55) * 3.8);
        orreryCtx.fillStyle = p.color;
        orreryCtx.shadowColor = p.color;
        orreryCtx.shadowBlur = isLocked ? 14 : 6;
        orreryCtx.beginPath();
        orreryCtx.arc(px, py, dotR, 0, Math.PI * 2);
        orreryCtx.fill();
        orreryCtx.shadowBlur = 0;

        // Ring ornament for RING-04
        if (p.id === "planet_ring") {
          orreryCtx.strokeStyle = "rgba(255, 222, 163, 0.75)";
          orreryCtx.lineWidth = 1.2;
          orreryCtx.beginPath();
          orreryCtx.ellipse(px, py, dotR * 1.9, dotR * 0.72, -0.35, 0, Math.PI * 2);
          orreryCtx.stroke();
        }

        // Cyan lock reticle around locked planet
        if (isLocked) {
          lockedPos = { x: px, y: py, planet: p };
          orreryCtx.strokeStyle = "#7dd8eb";
          orreryCtx.lineWidth = 1.5;
          const lr = dotR + 8;
          for (let q = 0; q < 4; q++) {
            const a0 = q * (Math.PI / 2) + 0.28 + t * 0.4;
            orreryCtx.beginPath();
            orreryCtx.arc(px, py, lr, a0, a0 + Math.PI / 2 - 0.56);
            orreryCtx.stroke();
          }
        }

        // Code label
        orreryCtx.fillStyle = isLocked ? "#ffffff" : "rgba(232, 224, 210, 0.72)";
        orreryCtx.font = `${isLocked ? "600 " : ""}10px "SF Mono", ui-monospace, monospace`;
        orreryCtx.fillText(p.code, px + dotR + 6, py + 3);
      });

      // Bubble Ship "The Desert" marker smoothly tracking near locked planet or SAHARA
      const anchor = lockedPos || state.planetScreenPos.planet_home || { x: cx + 60, y: cy };
      const goalX = anchor.x - 16 * Math.cos(t * 0.9);
      const goalY = anchor.y - 16 * Math.sin(t * 0.9);
      if (state.shipPos.x === 0 && state.shipPos.y === 0) {
        state.shipPos.x = goalX;
        state.shipPos.y = goalY;
      } else {
        state.shipPos.x += (goalX - state.shipPos.x) * 0.055;
        state.shipPos.y += (goalY - state.shipPos.y) * 0.055;
      }

      // Draw trajectory line from ship to locked target
      if (lockedPos) {
        orreryCtx.save();
        orreryCtx.strokeStyle = "rgba(125, 216, 235, 0.35)";
        orreryCtx.setLineDash([3, 4]);
        orreryCtx.beginPath();
        orreryCtx.moveTo(state.shipPos.x, state.shipPos.y);
        orreryCtx.lineTo(lockedPos.x, lockedPos.y);
        orreryCtx.stroke();
        orreryCtx.restore();
      }

      // Ship diamond icon
      orreryCtx.save();
      orreryCtx.translate(state.shipPos.x, state.shipPos.y);
      orreryCtx.fillStyle = "#ffffff";
      orreryCtx.strokeStyle = "#7dd8eb";
      orreryCtx.lineWidth = 1.3;
      orreryCtx.beginPath();
      orreryCtx.moveTo(0, -5);
      orreryCtx.lineTo(4, 0);
      orreryCtx.lineTo(0, 5);
      orreryCtx.lineTo(-4, 0);
      orreryCtx.closePath();
      orreryCtx.fill();
      orreryCtx.stroke();
      orreryCtx.restore();
    }

    function drawScope(t) {
      if (!scopeCanvas || !scopeCtx) return;
      const rect = scopeCanvas.getBoundingClientRect();
      const w = rect.width;
      const h = rect.height;
      if (w < 10 || h < 10) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      if (scopeCanvas.width !== Math.floor(w * dpr) || scopeCanvas.height !== Math.floor(h * dpr)) {
        scopeCanvas.width = Math.floor(w * dpr);
        scopeCanvas.height = Math.floor(h * dpr);
      }
      scopeCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
      scopeCtx.clearRect(0, 0, w, h);

      // Subtle oscilloscope grid
      scopeCtx.strokeStyle = "rgba(232, 184, 125, 0.08)";
      scopeCtx.lineWidth = 1;
      for (let gx = 1; gx < 8; gx++) {
        const x = (w / 8) * gx;
        scopeCtx.beginPath();
        scopeCtx.moveTo(x, 0);
        scopeCtx.lineTo(x, h);
        scopeCtx.stroke();
      }
      scopeCtx.beginPath();
      scopeCtx.moveTo(0, h * 0.5);
      scopeCtx.lineTo(w, h * 0.5);
      scopeCtx.stroke();

      const midY = h * 0.5;
      const beatPulse = 0.85 + 0.15 * Math.sin(t * Math.PI * 3); // 90 BPM = 1.5 Hz

      if (state.chorusMode) {
        // 6-voice golden polyphonic chorus wave
        PRIMARY_PLANETS.forEach((p, idx) => {
          scopeCtx.beginPath();
          scopeCtx.strokeStyle = p.color;
          scopeCtx.globalAlpha = 0.62;
          scopeCtx.lineWidth = 1.5;
          for (let x = 0; x <= w; x += 3) {
            const nx = x / w;
            const env = Math.sin(nx * Math.PI);
            const y = midY +
              Math.sin(nx * Math.PI * (4 + idx * 1.4) + t * (2.2 + idx * 0.45)) *
              (h * 0.24) * env * beatPulse;
            if (x === 0) scopeCtx.moveTo(x, y);
            else scopeCtx.lineTo(x, y);
          }
          scopeCtx.stroke();
        });
        scopeCtx.globalAlpha = 1;
        return;
      }

      const strength = state.strength;
      const planet = state.lockedPlanet;
      const noiseAmt = (1 - strength) * (h * 0.24);
      const color = planet ? planet.color : "#7dd8eb";
      const harmonics = planet ? planet.harmonics : [1, 2.3];
      const spd = planet ? planet.waveSpeed : 1.5;

      // Secondary ghost harmonic trace
      scopeCtx.beginPath();
      scopeCtx.strokeStyle = color;
      scopeCtx.globalAlpha = 0.25;
      scopeCtx.lineWidth = 1.2;
      for (let x = 0; x <= w; x += 3) {
        const nx = x / w;
        const env = Math.sin(nx * Math.PI);
        const y = midY + Math.sin(nx * Math.PI * 8 - t * spd * 2.1) * (h * 0.19) * strength * env;
        if (x === 0) scopeCtx.moveTo(x, y);
        else scopeCtx.lineTo(x, y);
      }
      scopeCtx.stroke();
      scopeCtx.globalAlpha = 1;

      // Primary glowing waveform
      scopeCtx.beginPath();
      scopeCtx.strokeStyle = color;
      scopeCtx.shadowColor = color;
      scopeCtx.shadowBlur = strength > 0.6 ? 12 : 4;
      scopeCtx.lineWidth = 2.0;

      for (let x = 0; x <= w; x += 2.5) {
        const nx = x / w;
        const env = Math.pow(Math.sin(nx * Math.PI), 0.75);
        let harmonicSum = 0;
        for (let k = 0; k < harmonics.length; k++) {
          const mult = harmonics[k];
          harmonicSum += Math.sin(nx * Math.PI * 5 * mult + t * spd * (1.8 + k * 0.7)) / (k + 1);
        }
        const jitter = (Math.sin(x * 0.73 + t * 37) * Math.cos(x * 0.29 - t * 23)) * noiseAmt;
        const y = midY + harmonicSum * (h * 0.25) * strength * env * beatPulse + jitter * (0.4 + env * 0.6);
        if (x === 0) scopeCtx.moveTo(x, y);
        else scopeCtx.lineTo(x, y);
      }
      scopeCtx.stroke();
      scopeCtx.shadowBlur = 0;
    }

    function tick(ts) {
      if (!lastTs) lastTs = ts;
      const dt = Math.min(0.05, (ts - lastTs) * 0.001);
      lastTs = ts;
      state.simTime += dt;

      // Smooth dial glide when clicking presets / planets, snapping cleanly to exact target
      const diff = state.targetFreq - state.freq;
      if (Math.abs(diff) > 0.12) {
        const next = state.freq + diff * Math.min(1, dt * 13);
        applyFrequency(next, false);
      } else if (Math.abs(diff) > 0.001) {
        applyFrequency(state.targetFreq, false);
      }

      drawOrrery(state.simTime);
      drawScope(state.simTime);
      requestAnimationFrame(tick);
    }

    // Initialize default locked state on B-612 Rose
    updateCollectionUI();
    applyFrequency(420.0, false);
    requestAnimationFrame(tick);
  }

  /* =========================================================================
     6. Flight Manual Card Deck Tabs (Hand / Controller / Keyboard)
     ========================================================================= */
  const MANUAL_DECKS = {
    hand: [
      {
        badge: "LEFT HAND · 6DoF THRUST",
        title: "左手捏合 · 动态空中锚点",
        trigger: "空中任意位置捏合 + 3D 拖动，松手惯性滑行",
        detail: "捏合瞬间记录原点 anchorPos，上下前后左右位移映射为 6 向推进力，彻底告别遮挡视野的虚拟操纵杆。",
        param: "DEADZONE 2.0 cm · FULL 12.0 cm · CURVE x^1.8"
      },
      {
        badge: "LEFT FIST · MATCH VELOCITY",
        title: "左手握拳 · 一键匹配速度",
        trigger: "持续握紧左拳，反推火箭自动抵消相对速度",
        detail: "进入星球轨道或准备降落时的救命手势：物理反推自动对齐目标天体公转速度，归零瞬间触发轻柔刹停反馈。",
        param: "FIST < 5.5 cm · DWELL 0.08 s · a_max 22.0 m/s²"
      },
      {
        badge: "RIGHT HAND · ATTITUDE + ROLL",
        title: "右手捏合 · 俯仰偏航与拧腕滚转",
        trigger: "平面拖动控制 Pitch / Yaw，同步拧转手腕控制 Roll",
        detail: "利用指关节轴实时解算有符号手腕扭转角，单手完成完整三轴星际姿态调校；追踪丢失 > 0.20s 自动归零护航。",
        param: "ROLL DEADZONE ±20° · FULL ±65° · STALE 0.20 s"
      },
      {
        badge: "GAZE + PINCH · LOCK & AUTO",
        title: "注视轻捏 · 锁定与三阶段自动驾驶",
        trigger: "轻捏一次锁定目标；0.4s 内连捏两次启动自动驾驶",
        detail: "自动驾驶全程由物理推进器驱动（姿态对齐 → 加速巡航 → 反推制动），随时手动捏合立即无痛接管。",
        param: "LOCK CONE 18° · TAP < 0.28 s · STANDOFF +22 m"
      },
      {
        badge: "LEFT PALM FLIP · MICRO MENU",
        title: "翻起左掌 · 随身微菜单与折叠三窗",
        trigger: "翻转左手面向双眼超过 0.25s 呼出掌心微菜单",
        detail: "零常驻遮挡：按需一键开关降落辅助、飞船大灯、进出舱门，或展开 520×600 dp 原生 SpatialUI 三窗与信号画册。",
        param: "PALM DOT > 0.72 · HOLD 0.25 s · +6 cm FLOAT"
      },
      {
        badge: "SURFACE · SPHERICAL TELEPORT",
        title: "星球地表 · 球面选点闪现与共鸣",
        trigger: "右手捏住投射金色抛物线落点，松开瞬移并自动对齐法线",
        detail: "踏上微缩星球后默认球面选点闪现 + 0.15s 舒适暗场，杜绝微型球体行走眩晕；可在设置切换 3.5 m/s 平滑漫步。",
        param: "MAX RANGE 10.0 m · BLINK 0.15 s · COLLECT ≤ 3.6 m"
      }
    ],
    controller: [
      {
        badge: "LEFT STICK & TRIGGERS",
        title: "6DoF 平移与垂直升降",
        trigger: "左摇杆水平推进 · 右扳机上升 / 左扳机下降",
        detail: "即插即用原生 PICO 双手柄映射，与裸手共享统一 UnifiedFlightInput 状态层，保持纯牛顿无阻力滑行手感。",
        param: "UNIFIED 6DoF · MAX SPEED 160 m/s"
      },
      {
        badge: "RIGHT STICK & GRIP",
        title: "三轴姿态与滚转切换",
        trigger: "右摇杆俯仰偏航 · 短按握把切滚转 / 长按临时滚转",
        detail: "短按握把（< 0.35s）锁定横轴滚转模式，长按（≥ 0.35s）松手即复原；左右握把均可组合功能快捷键。",
        param: "TURN RATE 1.1 rad/s · DAMPING 0.90/frame"
      },
      {
        badge: "MATCH & AUTOPILOT",
        title: "目标锁定、匹配速度与自动驾驶",
        trigger: "握把+右摇杆按下锁定 · 按住右 A 匹配速度 · 右摇杆按下自动驾驶",
        detail: "飞行中望向星球即可锁定，极细青色锁环实时提示径向速度与切向漂移箭头，按住右 A 瞬间稳稳悬停。",
        param: "BRAKE MARGIN 0.75 · SOLAR VETO ACTIVE"
      },
      {
        badge: "LANDING & BOARDING",
        title: "进出舱与脚下圆窗降落模式",
        trigger: "左 X 登船/下船或飞行中开启降落辅助",
        detail: "开启降落辅助不切视角，自动对齐星球重力法线并点亮脚下透明圆形观察窗，稳稳将四组减震滑橇落在微缩地表。",
        param: "SAFE TOUCHDOWN ≤ 7.5 m/s · 4 SKID RIG"
      },
      {
        badge: "SYSTEM PANEL & HEADLIGHTS",
        title: "按需展开三窗与座舱大灯",
        trigger: "按下左摇杆展开/收起系统三窗 · 握把+左摇杆按下切换大灯",
        detail: "左窗控制 MR 透视与辅助开关，中窗检视姿态仪表，右窗切换声波雷达、信号画册与探索设置。",
        param: "WINDOW 520×600 dp · SUBWINDOW ±360 dp"
      },
      {
        badge: "ON-FOOT LOCOMOTION",
        title: "微缩星球漫步与低重力跳跃",
        trigger: "左摇杆前推松开选点闪现 · 平滑模式下右扳机跳跃",
        detail: "在 0.25g 的点灯人星与 1.0g 的撒哈拉母星之间体验截然不同的抛物线跃起滞空，靠近地标自动收录信号。",
        param: "WALK 3.5 m/s · SNAP 30° / SMOOTH"
      }
    ],
    keyboard: [
      {
        badge: "EMULATOR · TRANSLATION",
        title: "键盘六向推力与升空",
        trigger: "W / A / S / D 水平推力 · E 上升 · Q 下降",
        detail: "在 PICO OS 6 模拟器无头显环境下实现 100% 等效的 120 Hz 物理飞行体验，按住 E 即可从母星栈桥垂直离地。",
        param: "120 Hz FIXED SUBSTEP · SEMI-IMPLICIT EULER"
      },
      {
        badge: "EMULATOR · ATTITUDE",
        title: "方向键旋转与滚转模式",
        trigger: "方向键 ↑↓←→ 俯仰偏航 · R 切换滚转横轴",
        detail: "与头显姿态追踪自然叠加，方便开发调试与星际轨道微调。",
        param: "HEAD POSE + KEYBOARD FUSION"
      },
      {
        badge: "EMULATOR · GUIDANCE",
        title: "锁定、自动驾驶与匹配速度",
        trigger: "Tab 锁定/解锁 · P 启停自动驾驶 · 按住 Space 匹配速度",
        detail: "完美复现三阶段物理巡航与反推制动，进入近地 35 m 且相对速度 < 5 m/s 时也可按 H 发射共鸣采集光束。",
        param: "H RESONANCE BEAM · N FINALE SYMPHONY"
      },
      {
        badge: "EMULATOR · HATCH & LAND",
        title: "牵引光束登船与降落辅助",
        trigger: "F / Enter 登船与下船（G 亦可下船） · L 降落辅助模式",
        detail: "从栈桥走进光束或按 F 经 1.6s 顺滑升入座舱，降落停稳后再按 F 打开底舱门落出船外。",
        param: "BOARD 1.60 s · DISEMBARK 1.55 s"
      },
      {
        badge: "EMULATOR · WINDOWS & MR",
        title: "系统三窗、画册与 MR 透视",
        trigger: "M 展开三窗 · O 直达信号画册 · Y 切换 MR 透视 · C 开关大灯",
        detail: "按 X 可随时安全返回撒哈拉母星木栈桥泊位，且完整保留已收集的信号画册进度。",
        param: "V MOVE MODE · B SNAP TURN · X RETURN PAD"
      },
      {
        badge: "EMULATOR · DEMO TELEPORT",
        title: "演示模式快捷航点（1–8 / 0）",
        trigger: "演示模式下按 1–6 直达主星 · 7–8 探访彩蛋 · 0 恢复原存档",
        detail: "演示状态与正式本地存档完全隔离，支持 ./tools/emulator.sh launch <模式> 一键直达任意天体或终章合奏。",
        param: "ISOLATED DEMO STATE · 96 JUNIT TESTS"
      }
    ]
  };

  function initManualDeck() {
    const deckEl = document.getElementById("gesture-deck");
    const tabs = Array.from(document.querySelectorAll(".manual-tab[data-manual]"));
    if (!deckEl || !tabs.length) return;

    function render(key) {
      const items = MANUAL_DECKS[key] || MANUAL_DECKS.hand;
      deckEl.innerHTML = items.map((item, idx) => `
        <article class="gesture-card">
          <div class="gesture-head">
            <span class="gesture-badge">${item.badge}</span>
            <span class="gesture-hand-icon" aria-hidden="true">0${idx + 1}</span>
          </div>
          <h3>${item.title}</h3>
          <div class="gesture-trigger">${item.trigger}</div>
          <p class="gesture-detail">${item.detail}</p>
          <div class="gesture-param">${item.param}</div>
        </article>
      `).join("");
    }

    tabs.forEach((tab) => {
      tab.addEventListener("click", () => {
        const key = tab.getAttribute("data-manual");
        tabs.forEach((t) => {
          const active = t === tab;
          t.classList.toggle("is-active", active);
          t.setAttribute("aria-selected", String(active));
        });
        render(key);
      });
    });

    render("hand");
  }

  /* =========================================================================
     7. Filterable Gallery & Keyboard-Accessible Lightbox
     ========================================================================= */
  function initGalleryAndLightbox() {
    const filterBtns = Array.from(document.querySelectorAll(".filter-btn[data-filter]"));
    const items = Array.from(document.querySelectorAll(".gallery-item[data-category]"));
    const lightbox = document.getElementById("lightbox");
    const lbImg = document.getElementById("lightbox-img");
    const lbTitle = document.getElementById("lightbox-title");
    const lbSub = document.getElementById("lightbox-sub");
    const lbClose = document.getElementById("lightbox-close");
    const lbPrev = document.getElementById("lightbox-prev");
    const lbNext = document.getElementById("lightbox-next");

    let activeList = items;
    let currentIndex = 0;

    filterBtns.forEach((btn) => {
      btn.addEventListener("click", () => {
        const cat = btn.getAttribute("data-filter");
        filterBtns.forEach((b) => b.classList.toggle("is-active", b === btn));
        items.forEach((item) => {
          const match = cat === "all" || item.getAttribute("data-category") === cat;
          item.classList.toggle("is-hidden", !match);
        });
        activeList = items.filter((item) => !item.classList.contains("is-hidden"));
      });
    });

    function showLightboxAt(idx) {
      if (!activeList.length || !lightbox) return;
      currentIndex = (idx + activeList.length) % activeList.length;
      const el = activeList[currentIndex];
      const img = el.querySelector("img");
      lbImg.setAttribute("src", el.getAttribute("data-full") || img.getAttribute("src"));
      lbImg.setAttribute("alt", img.getAttribute("alt") || "");
      lbTitle.textContent = el.getAttribute("data-title") || "";
      lbSub.textContent = `${el.getAttribute("data-sub") || ""}  ·  ${currentIndex + 1} / ${activeList.length}`;
      lightbox.classList.add("is-open");
      lightbox.setAttribute("aria-hidden", "false");
    }

    function closeLightbox() {
      if (!lightbox) return;
      lightbox.classList.remove("is-open");
      lightbox.setAttribute("aria-hidden", "true");
    }

    items.forEach((item) => {
      item.addEventListener("click", () => {
        activeList = items.filter((it) => !it.classList.contains("is-hidden"));
        const idx = activeList.indexOf(item);
        showLightboxAt(idx >= 0 ? idx : 0);
      });
    });

    if (lbClose) lbClose.addEventListener("click", closeLightbox);
    if (lbPrev) lbPrev.addEventListener("click", () => showLightboxAt(currentIndex - 1));
    if (lbNext) lbNext.addEventListener("click", () => showLightboxAt(currentIndex + 1));

    if (lightbox) {
      lightbox.addEventListener("click", (e) => {
        if (e.target === lightbox) closeLightbox();
      });
    }

    window.addEventListener("keydown", (e) => {
      if (!lightbox || !lightbox.classList.contains("is-open")) return;
      if (e.key === "Escape") closeLightbox();
      else if (e.key === "ArrowLeft") showLightboxAt(currentIndex - 1);
      else if (e.key === "ArrowRight") showLightboxAt(currentIndex + 1);
    });
  }

  /* =========================================================================
     8. Boot
     ========================================================================= */
  document.addEventListener("DOMContentLoaded", () => {
    initRadioConsole();
    initManualDeck();
    initGalleryAndLightbox();
  });
})();
