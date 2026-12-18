const $ = id=>document.getElementById(id);
const q = s=>Array.from(document.querySelectorAll(s));
const icon = name=>'<svg aria-hidden="true"><use href="#'+name+'"/></svg>';
const number = n=>String(n).padStart(2,'0');
const clock = t=>number(Math.floor(t/60))+':'+number(Math.floor(t%60));
const channels = [
  ["rose","玫瑰星","八音盒","玫瑰星露","B-612","树根拱门之上，玻璃罩里传来清脆的主旋律。","玻璃罩里的玫瑰","#ff9c85"],
  ["home","母星","弦乐","启航星火","SAHARA","沙丘边的泊位罗盘，托住整首曲子的和弦。","撒哈拉母星 · 飞行基地","#ffcb88"],
  ["twilight","点灯人星","口琴","黄昏灯芯","AST-329","山顶只亮着一盏灯，口琴在八音盒的停顿里回答。","点灯人星 · 山巅路灯","#ffbd5d"],
  ["ring","碎星环","竖琴","星尘韵律","RING-04","黄铜星秤旁，和弦被拆成一连串向上跳动的音符。","碎星环 · 黄铜星秤","#fce2ad"],
  ["well","麦田星","木吉他","狐狸星铃","WELL-05","顺着古井往下找。留声机的拨弦藏在水面下。","麦田星 · 水镜留声机","#a4e4cd"],
  ["ridge","苍蓝星","大提琴","远航坐标","RIDGE-06","青铜浑天仪下，一条低音线把六个声部连在一起。","苍蓝星 · 青铜浑天仪","#9bd8ff"]
];
const chapters = [
  ["登船","母星泊位","从栈桥出发","走进船底的牵引光束，舱门打开，你直接来到沙漠号的驾驶位。","F","进入驾驶位","pier",80/30],
  ["起飞","全景座舱","面向太阳起飞","左手在空中捏合，向上拖动。松手时推力消失，飞船仍会沿原来的方向滑行。","E","上升，松开后滑行","cockpit",8],
  ["接近","轨道交会","追上玫瑰星","先抵消侧漂，再加速接近。飞船会算好反推时机，在地表上方与目标星球同步。","Tab · P","锁定目标，开始自动驾驶","brake",400/30],
  ["降落","地表探索","在玫瑰旁着陆","开启降落辅助，低头从脚下的圆窗看落点。停稳后开舱，向玫瑰的方向选点闪现。","L · Q · F · T","扶正、缓降、下船、闪现","rose",640/30],
  ["寻声","信号画册","收集六段旋律","每颗星都有一件发声的物品。只收集到一段时，试着转头听远处的乐器，它会为你指路。","O","打开信号画册","album",32],
  ["合鸣","太阳近旁","合奏之后","带着六段信号飞回太阳附近。声源在四周展开，合奏过后你仍可以继续探索两处隐藏的航点。","N","信号集齐后触发合奏","finale",1600/30]
];
const buildButtons = (id,items,fn) => items.map((item,i)=>{
  const b=document.createElement('button'); b.type="button"; fn(b,item,i);
  $(id).appendChild(b); return b;
});
const warn = message=>{ $('error').textContent=message; $('error').hidden=!message; };
let chapter=0,page='prologue',detail=0,previousTrack="",currentKey="",lastFrame=-1;
const film=$('film');
function go(next){
  if(next===page)return;
  if(page==='concert')player.pause();
  page=next;
  q('main>section').forEach(p=>p.hidden=p.id!==next);
  q('nav button').forEach(b=>{if(b.dataset.jump===page)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current')});
  if (page==='concert') {lastFrame=-1;player.render()}
  if (page==='journey') setChapter(chapter);
  window.scrollTo({top:0,behavior:'instant'});
}
q('[data-jump]').forEach(b=>b.addEventListener('click',()=>go(b.dataset.jump)));
function overlay(id){ const d=$(id); d.showModal(); d.scrollTop=0 }
q('dialog').forEach(d=>{
  d.querySelector('.escape').addEventListener('click',()=>d.close());
  d.addEventListener('click',e=>{
    if(e.target!==d)return;
    const r=d.getBoundingClientRect();
    if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)d.close();
  });
});
$('about-button').onclick=()=>overlay('project');
$('how').onclick=()=>overlay('notes');
const stroke=$('stroke');
let view='ship';
function showStroke(step){
  stroke.value=step;
  const gap=(1.43*(1-.88*step/16)).toFixed(2);
  $('gap').textContent=gap+' m';
  stroke.setAttribute('aria-valuetext','垂直距离 '+gap+' 米');
  $('rig-frame').src=media.rig[view][step];
  for(const [id,at] of [['land',0],['stow',16]]){
    if(step===at)$(id).setAttribute('aria-current','true');
    else $(id).removeAttribute('aria-current');
  }
}
function rigAngle(angle){
  view=angle;
  const wide=view==='ship';
  $('ship-side').setAttribute('aria-pressed',String(wide));
  $('ship-detail').setAttribute('aria-pressed',String(!wide));
  $('rig-frame').alt=wide?'沙漠号的四组起落架':'弹簧、滑橇与减震筒的连接处';
  $('rig-description').textContent=wide?'离地 7 米后，四只滑橇向内收拢。到 22 米时，滑橇就贴在船腹下方。':'拖动滑块，观察滑橇和减震筒。它们沿同一条斜轴滑动，套筒走过的距离约为滑橇的六成。';
  showStroke(+stroke.value);
}
$('peek-ship').onclick=()=>{player.pause();rigAngle(view);overlay('hardware')};
$('ship-side').onclick=()=>rigAngle('ship');
$('ship-detail').onclick=()=>rigAngle('oleo');
$('stow').onclick=()=>showStroke(16);
$('land').onclick=()=>showStroke(0);
stroke.oninput=()=>showStroke(+stroke.value);
const fullscreen=$('fullscreen');
fullscreen.hidden=!document.fullscreenEnabled;
fullscreen.onclick=async()=>{
  try{if(document.fullscreenElement)await document.exitFullscreen(); else await document.documentElement.requestFullscreen()}
  catch{fullscreen.hidden=true}
};
document.addEventListener('fullscreenchange',()=>{
  const inFull=Boolean(document.fullscreenElement);
  fullscreen.innerHTML=icon(inFull?'reduce':'expand');
  fullscreen.setAttribute("aria-label",inFull?'退出全屏':'进入全屏');
});
for(let i=0;i<52;i++){
  const p=document.createElement('i');
  p.style.cssText='left:'+(i*7.8334%85)+'%;top:'+(i*i*.7153%94)+'%;animation-delay:-'+i*.63+'s';
  document.querySelector('.starlight').appendChild(p);
}
const shots=buildButtons('shots',chapters,(b,c,i)=>{
  b.className='shot';
  b.innerHTML='<small>'+number(i+1)+'</small>'+c[0];
  b.addEventListener('click',()=>setChapter(i));
});
function setChapter(n){
  chapter=(n+chapters.length)%chapters.length;
  const c=chapters[chapter];
  $('flight-image').src=media.stills[c[6]];
  $('flight-image').alt=c[1]+'，PICO 模拟器画面';
  $('log-index').textContent=number(chapter+1)+'   /   '+c[1];
  $('log-title').textContent=c[2]; $('log-note').textContent=c[3];
  $('keyline').innerHTML='模拟器 <kbd>'+c[4]+'</kbd> '+c[5];
  $('watch-from').querySelector('small').textContent=clock(c[7]);
  shots.forEach((b,i)=>b.setAttribute('aria-pressed',String(i===chapter)));
}
$('watch-from').onclick=()=>movie(chapters[chapter][7]);
$('back').onclick=()=>setChapter(chapter-1);
$('next').onclick=()=>setChapter(chapter+1);
$('cinema').onclick=()=>movie(0);
$('listen').onclick=()=>tune('all');
const cues=buildButtons('cue-nav',chapters,(b,c)=>{
  b.innerHTML='<small>'+clock(c[7])+'</small>'+c[0];b.onclick=()=>movie(c[7]);
});
function movie(t){
  player.pause();
  warn('');
  if(!$('theater').open)overlay('theater');
  if(!film.hasAttribute('src'))film.src=media.movie;
  film.currentTime=t;
  film.play().catch(e=>{
    if(e.name!=='AbortError' && $('theater').open) warn('请点击视频播放控件，或直接打开独立短片。');
  });
}
$('theater').addEventListener('close',()=>{film.pause();warn('')});
film.addEventListener('timeupdate',()=>cues.forEach((b,i)=>{
  if(film.currentTime>=chapters[i][7] && (!chapters[i+1] || film.currentTime<chapters[i+1][7]))b.setAttribute('aria-current','time');
  else b.removeAttribute('aria-current');
}));
function tune(mode) {
  go('concert'); player.select(mode);
}
buildButtons('channels',channels,(b,ch,i)=>{
  b.className='channel';b.setAttribute("aria-label","听"+ch[1]+ch[2]+"独奏");
  b.innerHTML='<img alt="" src="'+media.globe[ch[0]]+'"><span>'+ch[1]+'<small>'+ch[2]+'</small></span>';
  b.onclick=()=>tune(ch[0]);
  const im=new Image(); im.src=media.globe[ch[0]]; im.alt=''; $('system').append(im);
});
const stems=buildButtons('stems',channels,(b,ch,i)=>{
  b.className='stem'; b.style.setProperty('--color',ch[7]);
  b.innerHTML='<small>'+number(i+1)+'</small><span class="place">'+ch[1]+'</span><canvas aria-hidden="true"></canvas><span class="timbre">'+ch[2]+'</span>';
  b.setAttribute('aria-label','独奏'+ch[1]+'的'+ch[2]);
  b.onclick=()=>player.select(ch[0]);
});
const waves=stems.map(b=>b.querySelector('canvas'));
const chords=['Fmaj9','G6','Em7','Am9','Fmaj9','Gsus4→G'].map(chord=>{
  const s=document.createElement('span');s.textContent=chord;$('chords').appendChild(s);return s;
});
let dragging=false;
function paint(s){
  if(page!=='concert')return;
  const full=s.mode==='all'||(s.mode==='build' && s.t>=16);
  const selected=full ? 'all' : channels[s.index][0];
  if(selected!==previousTrack){
    $('planet').hidden=full;$('inspect').hidden=full;$('system').hidden=!full;
    if (!full) {
      const c=channels[s.index];
      $('planet').src=media.globe[c[0]];$('planet').alt=c[1]+'的游戏模型渲染';
      $('frequency').textContent=number(s.index+1)+'  /  '+c[4];
      $('tune-name').textContent=c[3]; $('tune-desc').textContent=c[5];
      $('concert').style.setProperty('--tone',c[7]);
    } else {
      $('frequency').textContent='06  /  FULL ENSEMBLE';
      $('tune-name').textContent='星海合鸣';$('tune-desc').textContent='出发时的那段旋律，现在有了五个伙伴。';
      $('concert').style.setProperty('--tone','#f7c684');
    }
    previousTrack=selected;
  }
  const k=[s.playing,s.waiting,s.mode,s.count].join('/');
  if(currentKey!==k) {
    $('transport').innerHTML=icon(s.playing||s.waiting?'pause':'play');
    $('transport').setAttribute('aria-label',s.playing||s.waiting?'暂停':s.t>0?'继续':'播放');
    $('add').setAttribute('aria-pressed',String(s.mode==='build'));
    $('ensemble').setAttribute('aria-pressed',String(s.mode==='all'));
    stems.forEach((b,i)=>{
      b.classList.toggle('hot',s.active[i]);
      b.setAttribute('aria-pressed',String(s.mode===channels[i][0]));
    });
    $('voices').textContent=s.waiting?'准备中':number(s.count)+' / 06';
    $('duration').textContent=clock(s.span);$('scrub').max=s.span;
    currentKey=k;lastFrame=-1;
  }
  const tick=Math.floor(s.t*30);
  if(lastFrame===tick)return;
  lastFrame=tick;
  const phase=(s.t%16)/16;
  $('album').style.setProperty('--phase',(360*phase)+'deg');
  if (!dragging) {
    $('time').textContent=clock(s.t);
    $('scrub').value=s.t;
    $('scrub').style.setProperty('--pos',s.t/s.span*100+'%');
  }
  chords.forEach((x,i)=>x.classList.toggle("on",i===Math.floor(phase*6)));
  waves.forEach((c,i)=>{
    const size=c.getBoundingClientRect();
    if(!size.width)return;
    const dpr=Math.min(2,window.devicePixelRatio||1);
    const w=Math.round(size.width*dpr),h=Math.round(size.height*dpr);
    if(c.width!==w||c.height!==h){c.width=w;c.height=h}
    const ctx=c.getContext("2d"), values=media.peaks[channels[i][0]];
    const n=Math.min(192,Math.floor(size.width/2.8)),dx=w/n;
    ctx.clearRect(0,0,w,h);
    ctx.fillStyle=s.active[i]?channels[i][7]:'#9ca8ba';
    for(let j=0;j<n;j++){
      const a=Math.floor(j/n*192), b=Math.floor((j+1)/n*192);
      const v=Math.max(...values.slice(a,b))/255;
      ctx.globalAlpha=s.active[i] ? (j/n<phase||s.t===0 ? 1:.56):.47;
      const dy=h*(.075+v*.89);
      ctx.fillRect(j*dx,(h-dy)/2,dx*.62,dy);
    }
    if(s.t>0){ctx.globalAlpha=.85;ctx.fillStyle='#fff3dd';ctx.fillRect(w*phase,0,1.2*dpr,h)}
  });
}
const player=makePlayer(media.stems,paint,warn);
const song=$('homeward');
const movements=buildButtons('movements',['钢琴引子','八音盒与吉他','口琴与弦乐对答','六星合奏','钢琴尾声'],(b,name,i)=>{
  b.innerHTML='<small>'+clock(i*16)+'</small>'+name;
  b.onclick=()=>playTheme(i*16);
});
function playTheme(t){
  player.pause();
  warn('');
  if(!$('theme').open)overlay('theme');
  if(!song.hasAttribute('src'))song.src=media.homeward;
  if(t!==undefined)song.currentTime=t;
  song.play().catch(e=>{
    if(e.name!=='AbortError'&&$('theme').open)$('theme').querySelector('.credit').textContent='请使用上方播放器开始试听。';
  });
}
$('play-theme').onclick=()=>playTheme(song.ended?0:undefined);
song.addEventListener('timeupdate',()=>movements.forEach((b,i)=>{
  if(i===Math.min(4,Math.floor(song.currentTime/16)))b.setAttribute('aria-current','true');
  else b.removeAttribute('aria-current');
}));
$('theme').addEventListener('close',()=>song.pause());
$('add').onclick=()=>player.select('build');
$('ensemble').onclick=()=>player.select('all');
$('transport').onclick=()=>player.toggle();
$('scrub').addEventListener('input',e=>{
  dragging=true; $('time').textContent=clock(+e.target.value);
  e.target.style.setProperty('--pos',100*e.target.value/e.target.max+'%');
});
$('scrub').addEventListener('change',e=>{dragging=false;player.seek(+e.target.value)});
$('scrub').addEventListener('pointercancel',()=>{dragging=false});
function surface(index){
  detail=(index+6)%6;
  const ch=channels[detail];
  $('loc').src=media.surfaces[ch[0]];
  $('loc-name').textContent=ch[6];$('loc').alt=ch[6];
  if(!$('surface').open)overlay('surface');
}
$('inspect').onclick=()=>surface(Math.max(0,player.snapshot().index));
$('loc-next').onclick=()=>surface(detail+1);
$('loc-prev').onclick=()=>surface(detail-1);
window.addEventListener('keydown',e=>{
  if(e.altKey||e.metaKey||e.ctrlKey||e.target.tagName==='INPUT')return;
  if(e.key!=='ArrowRight'&&e.key!=='ArrowLeft')return;
  const d=e.key==='ArrowRight'?1:-1;
  if($('surface').open)surface(detail+d);
  else if(page==='journey'&&!document.querySelector('dialog[open]'))setChapter(chapter+d);
});
window.addEventListener('resize',()=>{lastFrame=-1;player.render()});
document.addEventListener('visibilitychange',()=>{if(document.hidden){player.pause();film.pause();song.pause()}});
window.addEventListener('pagehide',()=>{player.pause(true);film.pause();song.pause()});
setChapter(0);
