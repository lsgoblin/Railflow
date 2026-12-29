import {loadRoute,clamp} from './route.js';
import {renderer} from './render.js';
import {buildScene} from './scenery.js';
import {Drive} from './drive.js';

const $=s=>document.querySelector(s);
const world=$('#world'), display=$('#status'), dialog=$('dialog');
const ctx=$('#instruments').getContext('2d');
const buttons=[...document.querySelectorAll('[data-power]')];
function gauge(x,y,r,max,step,value,label,unit) {
  ctx.save();
  ctx.translate(x,y);
  const fill=ctx.createRadialGradient(0,20,r*.13,0,0,r);
  fill.addColorStop(0,'#3c3b35');fill.addColorStop(.88,'#272725');fill.addColorStop(1,'#141615');
  ctx.fillStyle=fill;
  ctx.beginPath();ctx.arc(0,0,r,0,7);ctx.fill();
  ctx.textAlign='center';ctx.textBaseline='middle';
  ctx.fillStyle='#eeeadd';ctx.strokeStyle='#e2dbc9';
  const angle=t=>Math.PI*(.76+1.48*t);
  for(let k=0;k<=max/step*5;k++){
    const a=angle(k*step/max/5),c=Math.cos(a),s=Math.sin(a),big=k%5===0;
    ctx.lineWidth=big?2:1;
    ctx.beginPath();ctx.moveTo(c*r*.93,s*r*.93);ctx.lineTo(c*r*(big?.82:.88),s*r*(big?.82:.88));ctx.stroke();
    if(big){
      ctx.font='bold '+r*.17+'px sans-serif';
      ctx.fillText(String(+(k*step/5).toFixed(1)),c*r*.69,s*r*.69);
    }
  }
  ctx.font='bold '+r*.16+'px sans-serif';ctx.fillText(label,0,.33*r);
  ctx.font=r*.13+'px sans-serif';ctx.fillText(unit,0,.53*r);
  ctx.rotate(angle(clamp(value/max)));
  ctx.shadowColor='#000';ctx.shadowBlur=4;ctx.shadowOffsetY=3;
  ctx.fillStyle='#ef7748';ctx.beginPath();ctx.moveTo(-12,-3);ctx.lineTo(r*.85,0);ctx.lineTo(-12,3);ctx.fill();
  ctx.fillStyle='#181a18';ctx.beginPath();ctx.arc(0,0,6,0,7);ctx.fill();ctx.restore();
}

function instruments(d) {
  const v=d.speed*3.6;
  ctx.clearRect(0,660,1672,281);
  gauge(444,766,74,1000,200,Math.max(d.force,0)*710,'主变电流','A');
  gauge(623,765,73,30,5,25-Math.max(d.force,0)*1.2,'网压','kV');
  gauge(795,786,100,120,20,v,'速度','km/h');
  gauge(1001,765,76,1,.2,.5+Math.min(0,d.force)*.3,'制动管压','MPa');
  const name=d.ended?'到达':d.paused?'暂停':d.notch>0?'牵引 '+d.notch:d.notch<0?'制动 '+(-d.notch):v?'惰行':'停车';
  $('#reading').textContent=v.toFixed(1)+' km/h\n'+name;
  for(const b of buttons) b.classList.toggle('on',+b.dataset.power===Math.sign(d.notch));
}

// Local wheel rumble and traction hum. No network, music or recorded samples.
function motor() {
  const audio=new AudioContext(),osc=audio.createOscillator(),hum=audio.createGain();
  const noise=audio.createBuffer(1,audio.sampleRate*2,audio.sampleRate);
  const samples=noise.getChannelData(0);
  for(let i=0;i<samples.length;i++) samples[i]=Math.random()*2-1;
  const wheels=audio.createBufferSource(),filter=audio.createBiquadFilter(),level=audio.createGain();
  wheels.buffer=noise;wheels.loop=true;
  filter.type='lowpass';filter.frequency.value=430;
  wheels.connect(filter).connect(level).connect(audio.destination);
  osc.connect(hum).connect(audio.destination);
  hum.gain.value=level.gain.value=0;
  osc.start();wheels.start();
  return (d,inside,on)=>{
    const t=audio.currentTime,run=on&&!d.paused&&!d.ended;
    const roll=run?d.speed/22:0;
    osc.frequency.setTargetAtTime(54+roll*145,t,.08);
    hum.gain.setTargetAtTime(run?Math.abs(d.force)*.04:0,t,.06);
    level.gain.setTargetAtTime(roll*(.26+.18*inside),t,.06);
    filter.frequency.setTargetAtTime(250+roll*500+inside*250,t,.1);
  };
}

async function start(){
  const [route,scene]=await Promise.all([loadRoute(),renderer(world)]);
  const drive=new Drive(route.length);
  display.textContent='正在铺设轨道与接触网…';
  await buildScene(route,scene.upload);
  let sound,enabled=false,last=performance.now(),dirty=true,held,wasPaused=false;
  function power(n) {
    if(dialog.open) return;
    drive.setNotch(n===0 ? 0 : n+ (drive.notch*n>0?drive.notch:0));
    dirty=true;
  }
  function reset(s=0) {
    drive.reset();drive.distance=s;dirty=true;
  }
  function pause(flag=!drive.paused) {
    drive.paused=flag;
    dirty=true;
    if(flag && sound) sound(drive,0,false);
  }
  function fullscreen() {
    if(document.fullscreenElement) document.exitFullscreen();
    else document.documentElement.requestFullscreen?.();
  }
  $('#pause').onclick=()=>pause();
  $('#reset').onclick=()=>reset();
  $('#full').onclick=fullscreen;
  document.onfullscreenchange=()=>$('#full').textContent=document.fullscreenElement?'退出全屏':'全屏';
  $('#sound').onclick=()=>{
    sound ||= motor(); enabled=!enabled;
    $('#sound').textContent=enabled?'声音开':'声音关';
    $('#sound').setAttribute('aria-pressed',enabled);
    dirty=true;
  };
  $('#help').onclick=()=>{
    wasPaused=drive.paused;
    pause(true);dialog.showModal();
  };
  $('#close').onclick=()=>dialog.close();
  dialog.onclose=()=>pause(wasPaused);
  for(const [name,s] of [['起点',0],['第一座桥',route.sections[1].start+30],['18 号隧道',route.tunnels[0].start-85],['永定河',route.sections[3].start+45],['山谷',route.tunnels[6].end+80],['末段大桥',route.sections.at(-2).start+5]]) {
    const b=document.createElement('button');
    b.textContent=name;
    b.onclick=()=>{reset(s);wasPaused=false;dialog.close();};
    $('#chapters').append(b);
  }
  const release=()=>{clearInterval(held);held=null;};
  for(const button of buttons) {
    const n=+button.dataset.power;
    button.onpointerdown=e=>{
      if (e.button!==0) return;
      release();button.setPointerCapture(e.pointerId);
      power(n);
      if(n) held=setInterval(()=>power(n),280);
    };
    button.onlostpointercapture=release;
    button.onclick=e=>{if(!e.detail) power(n);};
  }
  const controls={KeyW:1,ArrowUp:1,KeyS:-1,ArrowDown:-1,Space:0};
  document.addEventListener('keydown',e=>{
    if(dialog.open || e.altKey || e.ctrlKey || e.metaKey) return;
    if(e.code in controls) {
      e.preventDefault();power(controls[e.code]);
    } else if(!e.repeat) {
      if(e.code==='KeyP') pause();
      if(e.code==='KeyR') reset();
      if(e.code==='KeyF') fullscreen();
    }
  });
  window.addEventListener('resize',()=>dirty=true);
  window.addEventListener('blur',release);
  document.addEventListener('visibilitychange',()=>{if(document.hidden && drive.speed>0)pause(true);});
  world.addEventListener('webglcontextlost',()=>{pause(true);display.textContent='图形上下文中断，请刷新页面重新载入';});
  function tick(now) {
    if (scene.lost()) return;
    const dt=clamp((now-last)/1000,0,.25);last=now;
    if(dirty || (!drive.paused && (drive.speed>0 || Math.abs(drive.force-drive.notch/5)>.0001))){
      dirty=false;
      drive.advance(dt);
      const s=drive.distance,w=route.section(s);
      const fade=w.type==='tunnel'?clamp(Math.min(s-w.start,w.end-s)/12):0;
      const entrance=route.tunnels.find(t=>t.start>=s && t.start-s<130);
      scene.draw(route.frame(s),fade,w.type==='tunnel'?w.end-s:0,entrance?entrance.start-s:-1);
      $('#shade').style.opacity=String(fade*.52);
      $('#km').textContent=(s/1000).toFixed(2)+' km';
      $('#place').textContent=w.name || (w.type==='bridge'?'桥梁':'永定河谷');
      $('#pause').textContent=drive.paused?'继续':'暂停';
      display.textContent=drive.ended?'本段行驶结束，按 R 返回起点':drive.paused?'已暂停，按 P 继续':'';
      instruments(drive);
      sound?.(drive,fade,enabled);
    }
    requestAnimationFrame(tick);
  }
  requestAnimationFrame(tick);
}
start().catch(e=>{display.textContent='加载失败 · '+e.message;console.error(e);});
