'use strict';
const $ = sel => document.querySelector(sel);
const hero=$('.hero'),orbit=$('.orbit'),sky=$('.sky'),phone=$('.phone');
const menu=$('.menu'), nav=$('nav');
function showNav(open){
  menu.setAttribute('aria-expanded',String(open));
  nav.classList.toggle('on',open);
}
menu.onclick=()=>showNav(!nav.classList.contains('on'));
document.addEventListener('click',e=>{if(!menu.contains(e.target))showNav(false)});
document.addEventListener('keydown',e=>{if(e.key==='Escape'&&nav.classList.contains('on')){showNav(false);menu.focus()}});
const reduce=matchMedia('(prefers-reduced-motion: reduce)');
if('IntersectionObserver' in window){
  const observer=new IntersectionObserver(entries=>{
    for(const entry of entries)if(entry.isIntersecting){
      entry.target.classList.remove('wait');observer.unobserve(entry.target);
    }
  },{rootMargin:'0px 0px 7% 0px'});
  document.querySelectorAll('.reveal').forEach(el=>{
    if(el.getBoundingClientRect().top>innerHeight)el.classList.add('wait');
    observer.observe(el)
  });
  document.addEventListener('focusin',e=>e.target.closest('.reveal')?.classList.remove('wait'));
}
const canvas=$('canvas'),ctx=canvas.getContext('2d');
let w,h,frame=0,visible=true,last=0;
const stars=Array.from({length:86},()=>[Math.random(),Math.random(),Math.random()*6.28,Math.random()+.3]);
function resize(){
  w=hero.clientWidth;h=hero.clientHeight;
  const d=Math.min(1.5,devicePixelRatio);
  canvas.width=w*d;canvas.height=h*d;ctx?.setTransform(d,0,0,d,0,0);
  scrollScene()
}
function draw(time){
  frame=0;
  if(!ctx||!visible||document.hidden||reduce.matches)return;
  if(time-last>31){
    last=time;
    ctx.clearRect(0,0,w,h);
    for(const [x,y,phase,r] of stars){
      const py=(y*h-time*.003*r%h+h)%h;
      if(w<=820?py>h*.42:(x<.53&&py<h*.67))continue;
      ctx.fillStyle='rgba(180,224,255,'+(.44+.4*Math.sin(time*.0015+phase))+')';
      ctx.beginPath();ctx.arc(x*w+8*Math.sin(time*.00042+phase),py,r,0,Math.PI*2);ctx.fill()
    }
    if(w>820){
      for(let line=0;line<6;line++){
        ctx.beginPath();
        for(let i=0;i<=120;i++){
          const x=i/120;
          const y=.79-.17*x+.07*Math.sin(7*x+time*.00046+line*.23)+.022*Math.sin(14*x-time*.0006)-.14*x**7;
          ctx.lineTo(w*x,h*y);
        }
        ctx.strokeStyle='rgba(91,184,255,'+(.16-.018*line)+')';ctx.stroke()
      }
    }
  }
  frame=requestAnimationFrame(draw)
}
function resume(){cancelAnimationFrame(frame);if(reduce.matches){ctx?.clearRect(0,0,w,h);orbit.removeAttribute('style');scrollScene()}else frame=requestAnimationFrame(draw)}
if('IntersectionObserver'in window)new IntersectionObserver(([e])=>{visible=e.isIntersecting;resume()}).observe(hero);
document.addEventListener('visibilitychange',resume);
reduce.addEventListener('change',resume);
hero.addEventListener('pointermove',e=>{
  if(reduce.matches||e.pointerType!=='mouse')return;
  orbit.style.setProperty('--x',((e.clientX/w-.5)*42)+'px');
  orbit.style.setProperty('--y',((e.clientY/h-.5)*32)+'px');
},{passive:true});
hero.addEventListener('pointerleave',()=>orbit.removeAttribute('style'));
let queued=false;
function scrollScene(){
  queued=false;const y=reduce.matches?0:Math.min(scrollY,h);
  sky.style.setProperty('--scroll',y*.17+'px');
  phone.style.setProperty('--tilt',reduce.matches?'0deg':Math.max(-15,Math.min(15,(h-y-innerHeight*.45)/38))+'deg')
}
addEventListener('scroll',()=>{if(!queued){queued=true;requestAnimationFrame(scrollScene)}},{passive:true});
addEventListener('resize',resize);resize();resume();
const examples=[
  [$('q').textContent,$('#answer').textContent,'Riya · WhatsApp','Main 10 minute mein aa raha hoon.'],
  ['Open the camera and switch to selfie mode.','Dot opens your camera via native intents, matches the flip lens button and takes photos on request.','Camera','Front camera selected'],
  ['Aman ko call karo.','Dot looks up Aman locally on your phone and places the call directly in English, Hindi or Hinglish—then toggles speakerphone on request.','Phone','Calling Aman…'],
  ['24 × 8 calculate karo.','Dot Studio runs calculations, timers, torch, volume and notes completely offline—no API key needed.','Dot Studio · Offline','192'],
  ['Next track on my laptop.','Dot Connect turns your phone into a Bluetooth HID media remote for your paired computer—no desktop app required.','Dot Connect · Bluetooth','Next track sent']
];
let selected=0,timer;
const buttons=[...document.querySelectorAll('.options button')];
const start=$('.start'),playback=$('.playback'),hint=$('.screen small');
function play(){
  clearTimeout(timer);
  const [,,title,result]=examples[selected];
  start.hidden=true;playback.hidden=false;hint.textContent=title;
  const label=playback.querySelector('strong');
  let pos=0;
  function type(){
    pos=reduce.matches?result.length:pos+1;label.textContent=result.slice(0,pos);
    if(pos<result.length)timer=setTimeout(type,39)
  }
  type();
}
buttons.forEach((button,i)=>button.onclick=()=>{
  selected=i;buttons.forEach((b,j)=>b.setAttribute('aria-pressed',String(j===i)));
  $('q').textContent=examples[i][0];$('#answer').textContent=examples[i][1];play()
});
start.onclick=()=>{play();$('.playback button').focus({preventScroll:true})};
$('.playback button').onclick=play;
