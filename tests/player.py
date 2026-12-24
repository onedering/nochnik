"""Run CHROME=/path/to/chromium python3 tests/player.py /path/to/server.css
Use the trusted stylesheet from the Torsher 1.12.0 web client.
Checks player controls and settings in both orientations with simulated events, without streaming video.
"""
import sys
from web_labels import localize
from pathlib import Path
import tempfile,subprocess,re,os,json,html
a=Path(__file__).resolve().parents[1] / 'app/src/main/assets'
css=re.sub(r'\[data-v-[a-z0-9]+\]','',Path(sys.argv[1]).read_text())
css=re.sub(r'@font-face\{[^}]*\}','',css)+'\n'+(a/'mobile.css').read_text()+'\n'+(a/'pixel.css').read_text()
js=localize((a/'player.js').read_text())
body="""
<main class="player">
<video class="player__video"></video>
<div class="osd osd--visible">
<div class="osd__scrim osd__scrim--top"></div><div class="osd__scrim osd__scrim--bottom"></div>
<header class="osd__top">
<div class="osd__heading"><h1 class="osd__title">Дорога к звёздам и обратно</h1><p class="osd__file">S01E03. Серия третья. Тест 1080p.mkv</p></div>
<div class="osd__status"><span class="osd__clock">21:42</span><span class="osd__pill"><span class="osd__metric">8 МБ/с</span><span class="osd__metric">01:04</span></span></div>
</header>
<div class="osd__bottom">
<div data-focus-section="player-timeline"><button data-focusable class="timeline" type="button"><span class="timeline__track">
<span class="timeline__fill timeline__fill--buffer" style="transform:scaleX(0.7)"></span><span class="timeline__fill timeline__fill--played" style="transform:scaleX(0.5)"></span></span>
<span class="timeline__marker" style="transform:translateX(50%)"><span class="timeline__thumb"></span></span></button></div>
<div class="osd__times"><span class="osd__time"><svg class="osd__state"></svg>23:45</span><span class="osd__time"><b class="osd__remaining">Осталось 31:42</b> · Конец в 22:13</span></div>
<div><div class="button-row osd__buttons"><div class="button-row__fit" data-fit="3">""" + ''.join('<button class="action action-button action-button--iconed osd__button" data-focusable data-collapsed><svg class="action-button__icon"></svg><span class="action-button__text"><span class="action-button__label">'+s+'</span></span></button>' for s in ['С начала','Аудио','Субтитры','Серии','Источник','Следующая серия','Смотреть вместе'])+"""</div>
<div class="button-row__end"><button data-focusable class="action action-button osd__button osd__button--round" aria-label="Настройки">⚙</button></div></div></div>
</div></div><div class="player__back-section player__back-section--visible"><button data-focusable class="player__back">‹<span class="player__back-label">Назад</span></button></div></main>"""
test="""
const errors=[],keys=[],check=(v,msg)=>{if(!v)errors.push(msg)};
window.addEventListener('keydown',e=>keys.push(e.keyCode),true);
setTimeout(async ()=>{
try {
 const rect=s=>document.querySelector(s).getBoundingClientRect();
 const player=document.querySelector('.player'),osd=player.querySelector('.osd');
 const clickAt=(x,y)=>{
   const hit=document.elementFromPoint(x,y);
   hit.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,clientX:x,clientY:y,detail:1}));
   return hit;
 };
 const btns=Array.from(document.querySelectorAll('.tt-transport button'));
 const back=rect('.player__back'),title=rect('.osd__title'),menu=rect('.tt-player-menu');
 check(title.top>=back.bottom || (title.left>=back.right&&title.right<=menu.left),'title overlaps buttons');
 const reachable=el=>{
   const r=el.getBoundingClientRect();
   return r.width>=44&&r.height>=44&&r.left>=-1&&r.right<=innerWidth+1&&r.top>=-1&&r.bottom<=innerHeight+1&&
     el.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2));
 };
 for(const el of document.querySelectorAll('.player__back,.tt-player-menu,.osd__button,.timeline')){
   el.scrollIntoView({block:'nearest',inline:'nearest',behavior:'instant'});
   check(reachable(el),'inaccessible '+el.className+' '+JSON.stringify(el.getBoundingClientRect()));
 }
 check(reachable(document.querySelector('.osd__button--round')),'settings moved');
 check([...document.querySelectorAll('.osd__button .action-button__label')].every(e=>e.clientWidth>0&&e.scrollWidth<=e.clientWidth+1),'clipped labels');
 check(btns.length===3,'count '+btns.length);
 const a=rect('.osd__top'),b=rect('.osd__bottom');
 btns.forEach((btn,i)=>{
   const r=btn.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2;
   check(r.top>=a.bottom&&r.bottom<=b.top,'overlap '+[a.bottom,r.top,r.bottom,b.top]);
   check(r.left>=0&&r.right<=innerWidth&&r.width>=44&&r.height>=44,'size');
   check(Math.abs(y-innerHeight/2)<2&&(i!==1||Math.abs(x-innerWidth/2)<2),'center '+[x,y]);
   const hit=clickAt(x,y);
   check(btn.contains(hit),'hit '+hit.className);
 });
 check(keys.join(',')==='227,179,228','keys '+keys);
 const show=visible=>{
   osd.classList.toggle('osd--visible',visible);
   player.querySelector('.player__back-section').classList.toggle('player__back-section--visible',visible);
 };
 let pauses=0,exits=0;
 // Match Torsher 1.11 onPointer/backAction, including tap-to-pause on blank video.
 player.addEventListener('click',e=>{if(!e.target.closest('[data-focusable]')) pauses++;});
 player.addEventListener('mousemove',()=>show(true));
 window.addEventListener('keydown',e=>{
   if(e.keyCode===461){
     if(!osd.classList.contains('osd--visible')) exits++;
     show(false);
   }
 });
 const tap=f=>clickAt(innerWidth*f,innerHeight*.3);
 check(window.ttPlayerCanAdjust(innerWidth*.5,innerHeight*.3),'empty video rejects adjustments');
 check(!window.ttPlayerCanAdjust(innerWidth*.5,innerHeight*.5),'play accepts adjustments');
 const positions=btns.map(btn=>btn.getBoundingClientRect());
 const checkControls=visible=>{
   btns.forEach((btn,i)=>{
     const r=btn.getBoundingClientRect(),initial=positions[i];
     check(r.x===initial.x&&r.y===initial.y,'transport moved '+i+' '+[r.x,r.y]);
   });
   for(const el of player.querySelectorAll('.player__back,.osd button')){
     const r=el.getBoundingClientRect(),x=r.x+r.width/2,y=r.y+r.height/2;
     if(x<0||x>=innerWidth) continue;
     if(!visible) check(!el.contains(document.elementFromPoint(x,y)),'hidden hit '+el.className);
     else if(!el.closest('.button-row__fit')) check(reachable(el),'unreachable '+el.className);
   }
 };
 const fade=visible=>{
   const transition=osd.getAnimations().find(a=>a.transitionProperty==='opacity');
   check(transition,'no fade');
   if(transition){
     transition.currentTime=transition.effect.getTiming().duration/2;
     const opacity=+getComputedStyle(osd).opacity;
     check(opacity>0&&opacity<1,'mid-fade opacity '+opacity);
     checkControls(visible);
     transition.finish();
   }
   check(+getComputedStyle(osd).opacity===Number(visible),'final opacity');
   checkControls(visible);
 };
 keys.length=0;
 tap(.5);
 check(!osd.classList.contains('osd--visible'),'tap hides');
 fade(false);
 clickAt(innerWidth/2,innerHeight/2);
 check(osd.classList.contains('osd--visible'),'tap shows');
 fade(true);
 tap(.12); tap(.13);
 show(false);
 tap(.91); tap(.91);
 check(keys.join(',')==='461,227,228','double taps '+keys);
 tap(.15);
 await new Promise(resolve=>setTimeout(resolve,330));
 check(osd.classList.contains('osd--visible'),'single side tap');
 check(!pauses&&!exits&&!keys.includes(179),'blank tap paused or closed player');
 keys.length=0;
 // PlayerTimeline maps click coordinates across the entire button. The marker
 // translates by its own width while the played fill scales from the left.
 const timeline=player.querySelector('button.timeline'),bar=rect('.timeline');
 check(!window.ttPlayerCanAdjust(innerWidth*.5,bar.top+bar.height/2),'timeline accepts adjustments');
 const marker=timeline.querySelector('.timeline__marker'),played=timeline.querySelector('.timeline__fill--played');
 const thumb=timeline.querySelector('.timeline__thumb');
 const seeks=[];
 timeline.addEventListener('click',event=>{
   if(event.detail===0) pauses++;
   else seeks.push((event.clientX-bar.left)/bar.width);
 });
 const aligned=f=>{
   const track=rect('.timeline__track'),fill=played.getBoundingClientRect(),dot=thumb.getBoundingClientRect();
   const y=bar.top+bar.height/2,x=dot.left+dot.width/2;
   check(Math.abs(track.top+track.height/2-y)<.1&&Math.abs(dot.top+dot.height/2-y)<.1,'off-center track or thumb');
   check(Math.abs(x-fill.right)<.1&&Math.abs(x-bar.left-bar.width*f)<.1,'progress mismatch '+[f,x,fill.right]);
   check(+getComputedStyle(thumb).opacity===1&&dot.left>=0&&dot.right<=innerWidth,'invisible thumb');
 };
 aligned(.5);
 timeline.focus();
 for(const fraction of [0,.137,1]){
   played.style.transform='scaleX('+fraction+')';
   marker.style.transform='translateX('+fraction*100+'%)';
   timeline.getAnimations({subtree:true}).forEach(a=>a.finish());
   aligned(fraction);
 }
 for(const [x,y] of [[bar.left+1,bar.top+1],[bar.right-1,bar.bottom-1],[bar.left+bar.width/2,bar.top+bar.height/2]]){
   check(timeline.contains(clickAt(x,y)),'missed timeline '+[x,y]);
 }
 check(seeks.length===3&&seeks[0]<.01&&seeks[1]>.99&&Math.abs(seeks[2]-.5)<.01,'seeks '+seeks);
 check(keys.length===0&&!pauses,'timeline tap');
 const panel=document.createElement('div');
 panel.className='panel';
 panel.innerHTML='<div class="panel__scrim"></div><aside class="panel__body"><h2 class="panel__title">Настройки</h2><p class="panel__caption"></p><div class="panel__content"><div>'+
   '<button class="panel-row"><span class="panel-row__text"><span class="panel-row__label">Расположение субтитров и оформление фона</span><span class="panel-row__detail">Внизу экрана</span></span></button>'.repeat(24)+'</div></div></aside>';
 document.querySelector('.player').append(panel);
 panel.querySelector('.panel-row').click();
 check(keys.length===0,'settings tap');
 panel.querySelectorAll('*').forEach(e=>e.getAnimations().forEach(a=>a.finish()));
 const content=panel.querySelector('.panel__content'),bounds=rect('.panel__body');
 check(bounds.right<=innerWidth&&bounds.left>=0&&bounds.bottom<=innerHeight&&bounds.top>=0,'panel bounds');
 check(content.scrollHeight>content.clientHeight&&content.scrollWidth<=content.clientWidth+1,'panel scrolling');
 content.scrollTop=content.scrollHeight;
 check(reachable(panel.querySelector('.panel-row:last-child')),'last setting');
 check([...panel.querySelectorAll('.panel-row__label')].every(e=>e.scrollWidth<=e.clientWidth+1&&e.scrollHeight<=e.clientHeight+1),'clipped settings');
 check(!window.ttPlayerCanAdjust(innerWidth*.5,innerHeight*.3),'adjustment through panel');
 const scrim=panel.querySelector('.panel__scrim'),row=panel.querySelector('.panel-row');
 let selections=0;
 // Match Vue's synchronous dismissal. A click must not bubble to the video
 // after the panel has been removed. Back removes it without a click.
 scrim.onclick=()=>panel.remove();
 row.onclick=()=>{selections++;panel.remove()};
 for(const close of [()=>scrim.click(),()=>row.click(),()=>panel.remove()]) {
   player.append(panel);
   show(true);
   close();
   check(!panel.isConnected,'panel stayed open');
   check(!pauses,'dismissal toggled playback');
   tap(.5);
   check(!osd.classList.contains('osd--visible'),'tap after panel did not hide');
   tap(.5);
   check(osd.classList.contains('osd--visible')&&!pauses,'tap after panel toggled playback');
 }
 check(selections===1,'panel selection lost');
 const before=keys.length;
 btns[1].click();
 check(keys[before]===179&&keys.length===before+1,'explicit play/pause after panel');
} catch(e) {errors.push(String(e))}
document.title=JSON.stringify(errors);
},500);
"""
with tempfile.TemporaryDirectory() as work:
 p=Path(work)/'fixture.html'
 p.write_text('<!doctype html><html class="native-video" lang="ru" data-platform="web"><head><meta charset="utf-8"><title>INCOMPLETE</title><style>'+css+'</style></head><body><div id="app">'+body+'</div><script>window.torsherBridge={postMessage:()=>{}};</script><script>'+js+'</script><script>'+test+'</script></body></html>')
 failures=[]
 for w,h in [(412,855),(923,344),(360,740),(320,640),(800,1212),(1280,732),(768,956),(1024,700),(640,288),(800,360),(1440,900)]:
  args=[os.environ['CHROME'],'--disable-dev-shm-usage','--disable-gpu','--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND','--user-data-dir='+work+'/profile','--window-size=%d,%d'%(w,h),'--virtual-time-budget=2200','--dump-dom',p.resolve().as_uri()+'#/play/library/1']
  doc=subprocess.check_output(args,stderr=subprocess.DEVNULL,timeout=15).decode()
  result=html.unescape(re.search(r'<title>(.*?)</title>',doc)[1])
  print(w,h,result,flush=True)
  if result!='[]':failures.append((w,h))
 if failures: raise SystemExit(1)
