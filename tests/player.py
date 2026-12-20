"""Run CHROME=/path/to/chromium python3 tests/player.py /path/to/server.css
Use the trusted stylesheet from the Torsher 1.11.0 web client.
Checks portrait player controls with simulated events, without streaming video.
"""
import sys
from pathlib import Path
import tempfile,subprocess,re,os,json,html
a=Path(__file__).resolve().parents[1] / 'app/src/main/assets'
css=re.sub(r'\[data-v-[a-z0-9]+\]','',Path(sys.argv[1]).read_text())
css=re.sub(r'@font-face\{[^}]*\}','',css)+'\n'+(a/'mobile.css').read_text()+'\n'+(a/'pixel.css').read_text()
js=(a/'player.js').read_text()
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
<div><button data-focusable class="timeline" type="button"><span class="timeline__track">
<span class="timeline__fill timeline__fill--buffer" style="transform:scaleX(0.7)"></span><span class="timeline__fill timeline__fill--played" style="transform:scaleX(0.5)"></span></span>
<span class="timeline__marker" style="left:50%"><span class="timeline__thumb"></span></span></button></div>
<div class="osd__times"><span class="osd__time"><svg class="osd__state"></svg>23:45</span><span class="osd__time"><b class="osd__remaining">Осталось 31:42</b> · Конец в 22:13</span></div>
<div><div class="button-row osd__buttons"><div class="button-row__fit">""" + ''.join('<button class="action action-button osd__button" data-focusable>'+s+'</button>' for s in ['С начала','Аудио','Субтитры','Серии','Скорость'])+"""</div></div></div>
</div></div><div class="player__back-section"><button class="player__back">‹</button></div></main>"""
test="""
const errors=[],keys=[],check=(v,msg)=>{if(!v)errors.push(msg)};
window.addEventListener('keydown',e=>keys.push(e.keyCode),true);
setTimeout(()=>{
try {
 const rect=s=>document.querySelector(s).getBoundingClientRect();
 const btns=Array.from(document.querySelectorAll('.tt-transport button'));
 const strip=document.querySelector('.tt-transport');
 if(innerHeight>innerWidth){
 check(btns.length===3,'count '+btns.length);
 const a=rect('.osd__top'),b=rect('.osd__bottom');
 btns.forEach((btn,i)=>{
   const r=btn.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2;
   check(r.top>=a.bottom&&r.bottom<=b.top,'overlap '+[a.bottom,r.top,r.bottom,b.top]);
   check(r.left>=0&&r.right<=innerWidth&&r.width>=44&&r.height>=44,'size');
   check(Math.abs(y-innerHeight/2)<2&&(i!==1||Math.abs(x-innerWidth/2)<2),'center '+[x,y]);
   const hit=document.elementFromPoint(x,y);
   check(btn.contains(hit),'hit '+hit.className);
   hit.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));
 });
 check(keys.join(',')==='227,179,228','keys '+keys);
 } else check(!strip || !strip.getClientRects().length || getComputedStyle(strip).visibility==='hidden','visible in landscape');
} catch(e) {errors.push(String(e))}
document.title=JSON.stringify(errors);
},500);
"""
with tempfile.TemporaryDirectory() as work:
 p=Path(work)/'fixture.html'
 p.write_text('<!doctype html><html class="native-video" lang="ru" data-platform="web"><head><meta charset="utf-8"><title>INCOMPLETE</title><style>'+css+'</style></head><body><div id="app">'+body+'</div><script>'+js+'</script><script>'+test+'</script></body></html>')
 failures=[]
 for w,h in [(412,855),(923,344),(360,740),(320,640),(800,1212),(1280,732),(768,956),(1024,700)]:
  args=[os.environ['CHROME'],'--disable-dev-shm-usage','--disable-gpu','--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND','--user-data-dir='+work+'/profile','--window-size=%d,%d'%(w,h),'--virtual-time-budget=2200','--dump-dom',p.resolve().as_uri()+'#/play/library/1']
  doc=subprocess.check_output(args,stderr=subprocess.DEVNULL,timeout=15).decode()
  result=html.unescape(re.search(r'<title>(.*?)</title>',doc)[1])
  print(w,h,result,flush=True)
  if result!='[]':failures.append((w,h))
 if failures: raise SystemExit(1)
