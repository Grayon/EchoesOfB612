// Six files, one audio clock. Selecting a voice changes gains without restarting any buffer.
function makePlayer(files, draw, report) {
  const names = ["rose","home","twilight","ring","well","ridge"];
  // Match the stereo seating in master.py. Each solo is calibrated against
  // its own integrated loudness so a quiet reply is easy to audition.
  const positions = [-.08,-.28,.29,.54,-.50,.035];
  const levels = [.98,.95,1.03,.94,.91,.92];
  const soloLevels = [1.56,1.38,2.15,2.00,1.90,1.34];
  const bar = 16/6;
  let ctx, data, bus, nodes = [], origin = 0, offset = 0;
  let mode = "build", playing = false, waiting = false, token = 0, timer, raf;
  const span = () => mode === "build" ? 32 : 16;
  const now = () => playing ? Math.max(0, ctx.currentTime - origin) : offset;
  const step = t => Math.min(5, Math.floor(Math.max(0,t)/bar));
  function snapshot() {
    const t = Math.min(now(),span());
    const count = mode === "all" ? 6 : mode === "build" ? step(t)+1 : 1;
    return {mode, playing, waiting, t, span:span(), count,
      index: mode === "build" ? step(t) : names.indexOf(mode),
      active: names.map((n,i)=> mode === "build" ? i<count : mode === "all" || n === mode)};
  }
  function render() { draw(snapshot()); }
  function silence() {
    cancelAnimationFrame(raf); clearTimeout(timer);
    if (!nodes.length) return;
    const end=ctx.currentTime+.035;
    for (const {src, gain} of nodes) {
      gain.gain.cancelScheduledValues(ctx.currentTime);
      gain.gain.setTargetAtTime(0,ctx.currentTime,.006);
      src.stop(end);
    }
    nodes=[];
    // Close the output after the short release, without racing a new play request.
    timer=setTimeout(()=>{ if(!playing && !waiting) ctx.suspend().catch(()=>{}); },85);
  }
  function pause(reset=false) {
    token++;
    offset = reset ? 0 : Math.min(now(),span());
    playing = waiting = false;
    silence();
    render();
  }
  function tick() {
    if (!playing) return;
    if(now() >= span()){ pause(true); return; }
    render();
    raf=requestAnimationFrame(tick);
  }
  function schedule(at) {
    const t = Math.max(0,at-origin);
    nodes.forEach(({gain,pan},i)=>{
      const isSolo = names.includes(mode);
      const on = mode==="build" ? i*bar : mode==="all" || mode===names[i] ? 0 : Infinity;
      const level = isSolo ? soloLevels[i] : levels[i];
      const g = gain.gain;
      g.cancelScheduledValues(at);
      g.setTargetAtTime(t>=on ? level : 0, at,.014);
      if (on>t && on<span()) g.setTargetAtTime(level,origin+on,.012);
      if(pan) pan.pan.setTargetAtTime(isSolo ? 0 : positions[i],at,.07);
      const end = origin+span();
      if(end>at+.35) g.setTargetAtTime(0,end-.28,.06);
    });
  }
  function wire(buffers) {
    const when=ctx.currentTime+.035;
    origin=when-offset;
    nodes=buffers.map(buffer=>{
      const src=ctx.createBufferSource(),gain=ctx.createGain();
      src.buffer=buffer;
      src.loop=true;
      src.loopStart=0;
      src.loopEnd=Math.min(16,buffer.duration);
      gain.gain.value=0;
      src.connect(gain);
      const pan=ctx.createStereoPanner ? ctx.createStereoPanner():null;
      if(pan) gain.connect(pan).connect(bus); else gain.connect(bus);
      return {src,gain,pan};
    });
    schedule(when);
    for (const {src} of nodes) src.start(when,offset%16);
    playing=true;
    tick();
  }
  async function play() {
    if(playing || waiting) return;
    clearTimeout(timer);
    const generation=++token;
    waiting=true;
    report("");
    render();
    try {
      if(!ctx) {
        ctx=new (window.AudioContext||window.webkitAudioContext)();
        bus=ctx.createDynamicsCompressor();
        bus.threshold.value=-6;
        bus.knee.value=4;
        bus.ratio.value=2.25;
        bus.attack.value=.007;
        bus.release.value=.21;
        bus.connect(ctx.destination);
      }
      const ready=ctx.resume();
      data ||= Promise.all(names.map(n=>{
        const bytes=Uint8Array.from(atob(files[n]),c=>c.charCodeAt(0));
        return ctx.decodeAudioData(bytes.buffer);
      }));
      const [buffers]=await Promise.all([data,ready]);
      if(generation!==token) return;
      waiting=false;
      if(offset>=span()-.04) offset=0;
      wire(buffers);
    } catch (err) {
      if(generation!==token) return;
      data=undefined;
      pause();
      report("浏览器未能播放音频，请重试或使用独立试听文件。");
    }
  }
  function select(next, autoplay=true) {
    if(![...names,"build","all"].includes(next)) return;
    const t=now();
    const restart = next==="build" || !autoplay;
    if (restart) pause(true);
    mode=next;
    offset=restart ? 0 : t%16;
    if (playing) {
      origin=ctx.currentTime-offset;
      schedule(ctx.currentTime);
    } else if (autoplay) play();
    render();
  }
  function seek(x) {
    const active=playing;
    pause();
    offset=Math.min(span()-.05,Math.max(0,x));
    if(active) play();
    render();
  }
  return {play,pause,select,seek,render,snapshot,toggle(){ if(playing||waiting) pause(); else play(); }};
}
