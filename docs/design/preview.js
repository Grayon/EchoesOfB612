// Scenario snapshots exercise the controls without touching an Android save.
const byId = id => document.getElementById(id)
const show = (id, on) => { byId(id).hidden = !on }
const text = (id, value) => { byId(id).textContent = value }
const label = (id, value) => byId(id).querySelector('sui-text').setAttribute('text', value)
const enabled = (id, value) => byId(id).toggleAttribute('disabled', !value)
const cards = [
  ['SAHARA', '启航星火', '发动机重新轰鸣的那一刻，沙漠的风又吹向了群星。', '#ffc481', '泊位罗盘'],
  ['B-612', '玫瑰星露', '有些花朵之所以独一无二，只因为有人曾为她耗费过时间。', '#ff8979', '玻璃罩玫瑰'],
  ['AST-329', '黄昏灯芯', '忠于一盏灯的人，其实一直在替整片宇宙守夜。', '#ffbe56', '山巅路灯'],
  ['RING-04', '星尘韵律', '星星不属于任何账本，它们只属于仰望夜空的人。', '#ffdea3', '黄铜星秤'],
  ['WELL-05', '狐狸星铃', '沙漠之所以美丽，是因为它在某个角落里藏着一口井。', '#a1e0cc', '水镜留声机'],
  ['RIDGE-06', '远航坐标', '所有永恒的地图，最终都指向那片会笑的星空。', '#99d6ff', '青铜浑天仪'],
  ['SUN-44', '第 44 次日落', '把椅子挪近一点，今天的日落还能再听一次。', '#ff9b52', '露台留声机'],
  ['B-613', '星海里的围巾', '黑暗里有一小截金色，在替远行的人指路。', '#93c9ff', '金色围巾']
]
const gold = '#ffcc83', cyan = '#8be7e6'
let state, track, beforeDemo
function reset(scene) {
  beforeDemo=null
  const flight = scene === 'flight'
  const finished = scene === 'finale' || scene === 'album'
  state = {
    scene, page: scene === 'album' ? 'album' : 'radar', location: finished ? 5 : 1,
    j: finished ? 5 : 0, known: new Set(finished ? [0,1,2,3,4,5] : [0]),
    locked: flight, auto: flight, matched: false, nearby: !flight, lamp: false, mixed: false,
    smooth: false, snap: true, palm: false, opened: scene !== 'finale',
    phase: flight ? 'flight' : scene === 'surface' ? 'surface' : scene === 'finale' ? 'docked' : 'landing',
    demo: scene === 'album', finale: scene === 'finale'
  }
  byId('right').querySelector('.pane').scrollTop=0
  render()
}
function reading(id, t) {
  const ctx = byId(id).getContext('2d')
  ctx.setTransform(1,0,0,1,0,0)
  ctx.clearRect(0,0,ctx.canvas.width,ctx.canvas.height)
  ctx.translate(ctx.canvas.width / 2, ctx.canvas.height / 2)
  ctx.scale(t,t)
  ctx.lineCap = 'round'
  return ctx
}
function line(ctx,x,y,endX,endY,width=1.4) {
  ctx.lineWidth = width
  ctx.beginPath()
  ctx.moveTo(x,y)
  ctx.lineTo(endX,endY)
  ctx.stroke()
}
function dial(speed, drift, alignment) {
  const clock = reading('gauge',2)
  clock.strokeStyle = '#88d8dc38'
  for (const r of [62,80]) {
    clock.beginPath()
    clock.arc(0,0,r,0,Math.PI*2)
    clock.stroke()
  }
  for(let i=0;i<72;i++) {
    clock.strokeStyle = i < speed * .45 ? gold : '#c1d2d959'
    line(clock,0,-80,0,i%6 ? -72 : -66,2)
    clock.rotate(Math.PI/36)
  }
  if (drift) {
    clock.fillStyle = gold
    clock.beginPath()
    clock.arc(72,35,5,0,Math.PI*2)
    clock.fill()
  }
  const wave = reading('spectrum',2)
  wave.strokeStyle = alignment > .8 ? gold : '#c1d2d9'
  for(let i=0;i<55;i++) {
    const u=i/54, h=1.5+Math.sin(Math.PI*u)*(.65+.3*Math.sin(42*u+4.3))*alignment*33
    line(wave,u*302-151,-h,u*302-151,h,2)
  }
}
function sketch(index,color) {
  const ctx=reading('ink',2.36)
  ctx.strokeStyle=ctx.fillStyle=color
  const l=(...args)=>line(ctx,...args)
  function oval(x,y,w,h,half=false) {
    ctx.beginPath()
    ctx.ellipse(x,y,w,h,0,half ? Math.PI : 0,Math.PI*2)
    ctx.stroke()
  }
  for(let i=0;i<65;i++) {
    const x=(i*57)%217-108, y=(i*53)%83-41
    if (x*x+y*y>1550) ctx.fillRect(x,y,1,1)
  }
  switch(index) {
    case 0:
      oval(0,0,30,30)
      oval(0,0,25,25)
      l(-12,17,1,4); l(-12,17,-3,-3); l(1,4,12,-17,3); l(-3,-3,12,-17)
      break
    case 1:
      oval(0,29,26,3.5)
      oval(0,-13,22,22,true)
      for(const x of [-22,22]) l(x,-13,x,28)
      l(0,27,-2,-2); l(0,15,10,8); l(-1,11,-10,4)
      for(let i=0;i<5;i++) oval(-4+i*2,-11+i,7.5,6)
      break
    case 2:
      l(0,-2,0,30,3); l(-10,32,10,32,3); l(-13,-22,13,-22,2)
      for(const s of [-1,1]) {
        l(12*s,-22,7*s,-3); l(12*s,-22,0,-33); l(0,-3,7*s,-3); l(20*s,-14,30*s,-16)
      }
      oval(0,-12,4,4)
      break
    case 3:
      oval(0,0,24,24); oval(0,0,45,10); oval(0,0,40,7); oval(32,8,3,3)
      break
    case 4:
      oval(0,13,23,6); oval(0,28,23,6)
      for(const s of [-1,1]) { l(19*s,11,19*s,-18,2); l(19*s,-18,0,-35); l(23*s,12,23*s,27) }
      l(-27,-17,27,-17,2); l(0,-15,0,12)
      break
    case 5:
      oval(0,0,28,28); oval(0,0,10,28); oval(0,0,28,8)
      l(-24,25,24,-25,2); l(-13,32,13,32,2)
      break
    case 6:
      oval(0,5,31,31,true)
      for(let i=0;i<8;i++) l(-42+4*i,5+3*i,42-4*i,5+3*i)
      break
    case 7:
      for(let i=-39;i<39;i++) for(const y of [-5,5]) l(i,y+11*Math.sin(i*.11),i+1,y+11*Math.sin((i+1)*.11))
      break
    default:
      for (let i=-5;i<=5;i++) { const h=2+(5-Math.abs(i))*3; l(i*5,-h,i*5,h) }
  }
}
function silence() {
  if (track) track.pause()
  track=null
  label('solo','试听旋律')
}
function album() {
  const j=state.j, known=state.known.has(j)
  const [world,title,note,tint,landmark]=cards[j]
  const ink=known ? tint : '#c1d2d9'
  text('planet',world)
  text('index',(j+1)+' / '+(state.secrets ? 8 : 6))
  text('title',known ? title : '未收录的旋律')
  text('note',known ? note : '寻找'+landmark+'，或在星球附近悬停采集。')
  for(const id of ['title','index']) byId(id).style.color=ink
  byId('solo').setAttribute('container-color',ink)
  show('solo',known && j<6)
  sketch(known ? j : -1,ink)
}

function render() {
  silence()
  const s=state, fly=s.phase==='flight', land=s.phase==='landing', foot=s.phase==='surface'
  const moving=fly||land, count=[...s.known].filter(i=>i<6).length, complete=count===6
  const near=land||s.phase==='docked'||(fly && s.nearby && !s.auto)
  const world=cards[s.location][0]
  const locked=s.locked && moving
  const align=locked ? .96 : 0
  const v=fly && !s.matched ? 50 : (land ? 10 : 7)
  const h=fly ? (near ? 22 : 78) : land ? 12 : 0
  const relative=locked ? (s.matched ? '0.0 m/s' : '43.6 m/s') : '—'
  const photo=s.mixed ? 'mixed' : foot ? (s.location===0 ? 'pier' : 'surface') :
    fly ? (locked && s.location===1 ? 'flight' : 'cruise') : 'landing'
  for(const img of document.querySelectorAll('#space img')) img.hidden=img.id!==photo+'Photo'
  for(const btn of document.querySelectorAll('[data-scene]')) btn.setAttribute('aria-pressed',btn.dataset.scene===s.scene)
  for(const btn of document.querySelectorAll('[data-page]')) {
    const active=btn.dataset.page===s.page
    btn.setAttribute('aria-pressed',active)
    show(btn.dataset.page, active)
  }
  byId('stage').classList.toggle('clear', !s.opened)
  for(const id of ['instruments','SaharaInstruments','left','right']) show(id,s.opened)
  text('show',s.opened ? 'M · 收起面板' : 'M · 展开面板')
  show('fixtures',!s.opened)
  show('palm_micro_menu',s.palm)
  show('target_label',locked && !s.palm)
  show('oled_binnacle',!foot && !s.palm)
  show('diegetic_prompt',foot && !s.palm)
  show('closing_line',s.finale && !s.palm)
  show('lamp',!foot)
  text('primary',foot ? '登船' : !moving ? '下船' : land ? '退出降落' : '降落模式')
  enabled('primary',!moving || near)
  byId('primary').title=moving && !near ? '靠近地表后可开启降落模式' : ''
  text('lamp', s.lamp ? '关灯' : '大灯')
  const status=s.finale ? '星海合鸣' : foot ? '地表探索' : land ? '降落模式' : !fly ?
    '停泊就绪' : s.matched ? '速度已匹配' : s.auto ? '第3阶段 · 发射反推火箭' : '手动驾驶'
  text('phase',status)
  byId('oled_binnacle').firstElementChild.textContent=(s.auto?'反推制动':status)+'　 ALT '+h+'m　 '+v+' m/s'
  byId('target_label').firstElementChild.textContent=world+'　'+h+' m　'+relative
  byId('diegetic_prompt').firstElementChild.textContent=s.location===0?'船底牵引光束 · 轻捏 / F 登船':'↑ 信标 9 m · ↓ 飞船 1 m'
  text('bookTitle',(s.demo ? '演示 · ' : '')+'信号画册')
  text('total',count+' / 6')
  text('signalHeader','02　 SIGNAL　'+count+'/6')
  text('name',locked ? world : '航速')
  text('speed',v)
  text('height',h+' m')
  text('velocity',relative)
  const receive=near && s.location<6 && !s.known.has(s.location)
  show('brakeAt',locked && !complete && !receive)
  show('site',!moving && !receive && !complete)
  text('siteTitle',world)
  show('collect',receive)
  show('play',complete && !s.finale)
  text('target',locked || fly ? world : '未锁定')
  for(const id of ['lock','auto','match','down']) show(id,moving)
  label('lock',locked ? '取消锁定' : '锁定目标')
  enabled('lock',locked || fly)
  label('auto',s.auto ? '中止自动驾驶' : '自动驾驶')
  byId('auto').setAttribute('container-color',s.auto ? '#ff9b78' : gold)
  enabled('auto',locked && s.location<6)
  label('match',s.matched ? '速度已匹配' : '按住匹配速度')
  label('down',land ? '退出降落模式' : '开启降落模式')
  enabled('down',near)
  show('enter',!moving)
  show('distance',foot)
  label('enter',foot ? '牵引登船' : '开舱下船')
  label('light',s.lamp ? '关闭大灯' : '开启大灯')
  label('mr',s.mixed ? '返回深空' : '开启 MR 透视')
  text('section',({radar:'声波雷达',album:'信号画册',settings:'探索设置'})[s.page])
  show('completed',complete)
  text('completed',s.finale?'自由漫游 · 星海合奏中':'六段星辰旋律已集齐。驶向星系中央，或按下「星海合鸣」唤醒整片夜空。')
  text('cosine',Math.round(align*100)+' %')
  text('range',locked ? h+' m' : '—')
  text('radial',relative)
  text('drift',locked ? s.matched ? '0.0 m/s' : '1.2 m/s' : '—')
  show('bearing',foot && s.location===1)
  const hint=foot?'靠近地标即可收录信号。靠近船底光束后轻捏右手或按 F 登船。':
    !moving?'左手捏合上提或按 E 起飞。轻捏右手或按 F 下船。':
    land?'按住 Q 缓降，松开悬停。按 L 退出降落模式。':
    s.auto?'按 P 中止自动驾驶。手动施加推力或转向即可接管。':
    near?'按 L 开启降落模式，待船身扶正后按住 Q 缓降。':
    locked?'注视目标，右手连捏两次或按 P 开始自动驾驶。':
    '让星球进入机头前方，轻捏右手或按 Tab 锁定。'
  text('hint',(receive?'按 H 采集附近的旋律。':'')+hint)
  label('smooth',s.smooth ? '移动 · 平滑' : '移动 · 选点闪现')
  label('snap',s.snap ? '转向 · 30° 分段' : '转向 · 连续')
  text('move',s.smooth ? '左手捏合拖动行走，上提跳跃。右手捏合横移转向。' :
    '捏住右手或按住 T 选择落点，松开闪现。J 跳跃，V 切换移动方式。')
  show('end',s.demo)
  dial(v,locked && !s.matched,align)
  album()
}
function act(id) {
  const s=state
  const toggle=key=>{ s[key]=!s[key] }
  switch(id) {
    case 'show': case 'hide': case 'open': toggle('opened'); s.palm=false; break
    case 'palm': toggle('palm'); s.opened=false; break
    case 'lock': toggle('locked'); s.auto=false; break
    case 'auto': toggle('auto'); s.matched=false; break
    case 'match': s.auto=false; s.nearby=s.matched=true; break
    case 'primary':
      s.palm=false
      if(s.phase==='flight'||s.phase==='landing') return act('down')
      return act('enter')
    case 'down':
      s.phase=s.phase==='landing' ? 'flight' : 'landing'
      s.auto=s.locked=false
      break
    case 'enter': s.phase=s.phase==='surface' ? 'docked' : 'surface'; s.opened=false; break
    case 'light': case 'lamp': toggle('lamp'); break
    case 'mr': toggle('mixed'); break
    case 'return': case 'home': s.phase='surface'; s.location=0; s.nearby=true; s.palm=s.opened=s.auto=s.locked=false; break
    case 'collect': s.known.add(s.location); s.j=s.location; break
    case 'play': s.opened=false; s.finale=true; break
    case 'smooth': case 'snap': toggle(id); break
    case 'end':
      if(!beforeDemo) return reset('flight')
      state=beforeDemo
      beforeDemo=null
      state.opened=false
      break
    case 'turn': case 'prev': case 'next': {
      const n=s.secrets ? 8 : 6
      s.j=(s.j+(id==='prev'?n-1:1))%n
      break
    }
    case 'solo':
      if(track) return silence()
      track=document.querySelectorAll('audio')[s.j]
      track.currentTime=0
      track.volume=.38
      const pending=track
      pending.play().then(()=>{ if(track===pending) label('solo','停止试听') })
        .catch(()=>{ if(track===pending) silence() })
      return
    default:
      if(!id.startsWith('visit')) return
      if(!s.demo) beforeDemo={...s,known:new Set(s.known)}
      s.location=Number(id.slice(5))
      s.nearby=s.demo=true
      s.auto=s.matched=s.locked=false
      s.phase=s.location===0 ? 'docked' : 'landing'
      s.page='radar'
      byId('right').querySelector('.pane').scrollTop=0
      s.finale=false
  }
  render()
}
document.querySelectorAll('sui-button').forEach(b=>b.addEventListener('click-action',()=>act(b.id)))
document.querySelectorAll('button').forEach(b=>b.addEventListener('click',()=>{
  if(b.dataset.scene) return reset(b.dataset.scene)
  if(b.dataset.page) {
    state.page=b.dataset.page
    byId('right').querySelector('.pane').scrollTop=0
    return render()
  }
  act(b.id)
}))
document.addEventListener('keydown',e=>{
  if(e.repeat || e.ctrlKey || e.metaKey || e.altKey) return
  const key=e.key.toLowerCase()
  if(key==='o') {
    state.page='album'; state.palm=false; state.opened=true
    byId('right').querySelector('.pane').scrollTop=0
    render(); return
  }
  const id=({m:'show',p:'auto',l:'down',f:'enter',v:'smooth',y:'mr',h:'collect',n:'play'})[key]
  if(id && !byId(id).hidden && !byId(id).hasAttribute('disabled')) act(id)
})
function resize() {
  const stage=byId('stage')
  const k=Math.min(1,(stage.clientWidth-32)/1288,(stage.clientHeight-34)/600)
  document.documentElement.style.setProperty('--ratio',k)
}
window.addEventListener('resize',resize)
window.addEventListener('pagehide',silence)
function openPage() {
  const view=location.hash.replace(/^#(view=)?/,'')
  const scene=['surface','landing','album','finale'].includes(view) ? view : 'flight'
  reset(scene)
  if(view==='settings') { state.page='settings'; render() }
  if(view==='secrets') {
    reset('album')
    state.secrets=true
    state.known.add(6)
    state.known.add(7)
    state.j=7
    render()
  }
  if(view==='palm') act('palm')
  if(view==='closed') act('hide')
  if(view==='unlocked') { act('lock'); act('hide') }
  if(view==='collected') { reset('landing'); act('collect') }
  if(view==='ready') { act('match'); act('palm') }
}
window.addEventListener('hashchange',openPage)
resize()
openPage()
