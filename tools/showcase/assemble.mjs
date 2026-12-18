// Package a single, self-contained exhibition. No remote images, fonts, or media.
import {readFileSync as read, writeFileSync, existsSync, mkdirSync, statSync, renameSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {join} from 'node:path';
import {execFileSync} from 'node:child_process';
const base=fileURLToPath(new URL('.',import.meta.url));
const root=join(base,'../..');
const work=join(root,'app/build/showcase-work');
const out=join(root,'app/build/showcase');
const deck=join(work,'deck');
const portable=process.argv.includes('--portable');
const mode=portable?'portable':'master';
const path=portable?join(root,'docs/showcase'):out;
const master=join(out,'B612-showcase.mp4');
const movie=portable?join(work,'portable-720p.mp4'):master;
mkdirSync(path,{recursive:true});
mkdirSync(deck,{recursive:true});
const ff=process.env.FFMPEG||"ffmpeg";
const names=["Home","Rose","Twilight","Ring","Well","Ridge"];
const encode=f=>read(f).toString('base64');
function convert(input,output,size,quality){
  const dst=join(deck,output+'.webp');
  if(!existsSync(dst)||statSync(input).mtimeMs>statSync(dst).mtimeMs){
    execFileSync('magick',[input,'-resize',size,'-strip','-quality',String(quality),dst]);
  }
  return 'data:image/webp;base64,'+encode(dst)
}
const from=name=>read(join(base,name),'utf8');
const info={globe:{},stills:{},surfaces:{},stems:{},peaks:JSON.parse(read(join(work,'peaks.json')))};
const src=join(root,'app/src/main/res/raw');
for (const n of names) {
  const k=n.toLowerCase();
  const main=join(work,'portraits',n,'0040.jpg');
  info.globe[k]=convert(main,'globe-'+n+'-ready','860x860>',88);
  const picture=n==='Well'?'PlanetWell_cave.png':'Planet'+n+'_surface.png';
  info.surfaces[k]=convert(join(root,'app/build/lookdev/worlds',picture),'surface-'+n,'1450x1000>',87);
  const file=join(deck,k+'.mp3'),original=join(src,'stem_'+k+'.wav');
  if(!existsSync(file)||statSync(original).mtimeMs>statSync(file).mtimeMs){
    execFileSync(ff,['-nostdin','-v','error','-y','-i',original,'-map_metadata','-1','-ar','44100','-ac','1','-b:a','112k',file]);
  }
  info.stems[k]=encode(file);
}
const log={pier:'b612-pier',cockpit:'m1-cockpit',brake:'m3-journey-brake',rose:'m4-b612',album:'accepted-album',finale:'m4-full1'};
for (const [k,f] of Object.entries(log)) {
  info.stills[k]=convert(join(root,'app/build/validation',f+'.png'),'still-'+k,'1400x1400>',89);
}
info.rig={};
for(const view of ['ship','oleo']){
  info.rig[view]=Array.from({length:17},(_,i)=>{
    const name=view+'-'+String(i).padStart(2,'0');
    return convert(join(work,'rig',name+'.png'),name,'1120x840>',87);
  });
}
// Preserve the mix and the 30 fps edit. Spend the smaller bit budget on motion.
if(portable && (!existsSync(movie)||statSync(master).mtimeMs>statSync(movie).mtimeMs)){
  const temporary=join(work,'portable-new.mp4');
  const common=['-nostdin','-v','error','-y','-i',master,'-map','0:v:0',
    '-vf','scale=1280:720:flags=lanczos','-pix_fmt','yuv420p','-c:v','libx264',
    '-b:v','1080k','-maxrate','2850k','-bufsize','5400k','-g','60','-preset','slow',
    '-threads','4','-passlogfile',join(work,'portable-pass')];
  execFileSync(ff,[...common,'-pass','1','-an','-f','null','-']);
  execFileSync(ff,[...common,'-pass','2','-map','0:a:0','-c:a','copy','-movflags','+faststart',temporary]);
  const result=execFileSync(ff,['-xerror','-v','error','-i',temporary,'-map','0:v','-map','0:a',
    '-f','null','-','-progress','pipe:1'],{encoding:'utf8'});
  if(!/^frame=1920$/m.test(result)||!result.includes('progress=end'))throw new Error('Incomplete portable video');
  renameSync(temporary,movie);
}
info.homeward="data:audio/mpeg;base64,"+encode(join(out,'B612-homeward.mp3'));
info.movie="data:video/mp4;base64,"+encode(movie);
const sections={
 CSS:from('exhibition.css'), MIXER:from('mixer.js'), APP:from('exhibition.js'),
 COVER:convert(join(work,'cover.png'),'cover','2400x',91),
 POSTER:convert(join(work,'proof-0048.jpg'),'poster','1440x',88),
 DATA:JSON.stringify(info)
};
const html=from('exhibition.html').replace(/@@([A-Z]+)@@/g,(_,k)=>sections[k]);
if(html.includes('@@')||html.includes('/Users/')||html.includes('http://127.0.0.1'))throw new Error('Unresolved local reference');
const file=join(path,'B612.html');
writeFileSync(file,html);
console.log(mode,file,(statSync(file).size/1048576).toFixed(2)+' MiB');
