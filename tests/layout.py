"""Run CHROME=/path/to/chromium python3 tests/layout.py /path/to/server.css
Use the trusted stylesheet from the Torsher 1.11.0 web client.
Exercises synthetic DOM fixtures, not the native Android shell.
"""
import sys
import tempfile
from pathlib import Path
import re,json,subprocess,os
a=Path(__file__).resolve().parents[1] / 'app/src/main/assets'
css=re.sub(r'\[data-v-[a-z0-9]+\]','',Path(sys.argv[1]).read_text())
css=re.sub(r'@font-face\{[^}]*\}','',css)
js=(a/'touch.js').read_text().replace('"/*MOBILE_CSS*/"',json.dumps((a/'mobile.css').read_text()+'\n'+(a/'pixel.css').read_text()))+'\n'+(a/'discover.js').read_text()+'\n'+(a/'shelf.js').read_text()+'\n'+(a/'covers.js').read_text()+'\n'+(a/'sheet.js').read_text()
poster='<button class="poster-card"><span class="poster-card__frame"></span><span class="poster-card__title">Дорога к звёздам</span></button>'
row='<section class="row"><h2 class="row__title">Популярное</h2><div class="row__clip row__clip--native"><div class="row__track">'+('<div class="row__item">'+poster+'</div>')*11+'</div></div></section>'
screens={'home':'<main class="home"><div class="home__hero"><div class="hero hero--compact"><h1 class="hero__title">Дорога к звёздам</h1><p class="hero__overview">Фильм о путешествии.</p></div></div><div class="home__rows home__rows--native">'+row*6+'</div></main>',
'search':'<main class="search"><div class="search__left"><input class="field" placeholder="Поиск"></div><div class="search__right search__right--native"><div class="grid">'+poster*12+'</div></div></main>',
'title':'<main class="title title--native"><div class="title__stack"><div class="title__head"><div class="title__info"><h1 class="title__name">Путешествие вокруг Земли</h1><p class="title__overview">Интересная история</p><div class="title__meta-row"><span class="title__rating ratings"><span class="ratings__item">TMDB 6.7</span><span class="ratings__item">IMDb 6.9</span></span><span class="title__meta">2026 · Фильм · 2 ч 30 мин · фантастика, боевик, приключения</span><span class="title__age">PG-13</span></div><dl class="facts"><div class="facts__item"><dt class="facts__label">Премьера</dt><dd class="facts__value">15 декабря 2026 г.</dd></div><div class="facts__item"><dt class="facts__label">Бюджет</dt><dd class="facts__value">533 000 000 $</dd></div></dl></div><p class="title__overview">Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. </p><span class="title__overview-more">Ещё</span><div class="title__actions"><div class="button-row"><div class="button-row__fit"><button class="action title__primary">Смотреть</button><button class="action title__secondary">Отложить</button></div></div></div></div>'+row+'</div></main>',
'connect':'<main class="connect"><div class="connect__body"><div class="connect__guide"><h1 class="connect__title">Подключить устройство</h1></div><div class="connect__card"><div class="connect__code">123456</div></div></div></main>'}
# Reproduce inline flex-shrink and the row height set by SourcesScreen after measuring one result.
filters=''.join(f'<button class="chip action-button" style="flex-shrink:4"><span class="action-button__text"><span class="action-button__label">{label}</span></span></button>' for label in ('Все серии','Озвучка и перевод','Качество видео','Сортировка по размеру','Поиск по названию'))
release=('<button class="source"><span class="source__name">'+'Movie.S01E05.2160p.DV.HDR10.HEVC.'*3+'</span>'
 '<span class="source__tags"><span class="source__badge source__badge--resolution">2160p</span><span class="source__badge">HDR10</span>'
 '<span class="source__voice">Многоголосый перевод · Студия озвучивания</span><span class="source__unsure">Проверьте совпадение</span></span>'
 '<span class="source__foot"><span class="source__meta"><span class="source__tag">Последний просмотр</span><span class="source__meta-text">WEB-DL · 2026</span></span>'
 '<span class="source__stats"><span class="source__stat">42 Мбит/с</span><span class="source__stat source__seeders">112 сидов</span><span class="source__size">123,45 ГБ</span></span></span></button>')
screens['sources']=('<main class="sources"><button class="screen-back">‹</button><section class="sources__main">'
 '<header class="sources__head"><h2 class="sources__title">Раздачи · Путешествие вокруг Земли</h2><p class="sources__head-meta">Найдено 8 · обновлено сейчас</p></header>'
 '<div class="sources__history-row"><button class="history">Продолжить с последней раздачи</button></div>'
 '<div class="sources__controls">'+filters+'<button class="chip sources__reset">×</button></div>'
 '<div class="sources__list" style="--source-row-height:86px">'+release*8+'<div class="sources__footer"><button class="action">Обновить</button></div></div></section></main>')
test="""
const root=document.querySelector('#app'), report=[], $=s=>document.querySelector(s);
const check=(x,s)=>{if(!x)report.push(s)};
const rect=s=>$(s).getBoundingClientRect();
let params, mode='ok';
window.fetch=async url=>{
 if(mode==='error')return {ok:false,status:401};
 const p=url.pathname;
 const data=p.endsWith('/genres')?{items:[{id:'18',name:'Драма'}]}:p.includes('/titles/')?{overview:'Описание'}:{totalPages:1,items:mode==='empty'?[]:[{title:'Пример',id:'tmdb:movie:42',kind:'movie',year:1999}]};
 if(p.endsWith('discover'))params=url.searchParams;
 return {ok:true,json:async()=>data};
};
const tick=()=>new Promise(r=>setTimeout(r,40));
(async()=>{
 check(innerWidth===WIDTH,'width '+innerWidth);
 check(rect('.hero__title').width<=innerWidth,'hero');
 check(rect('.row__title').top>=rect('.hero__overview').bottom,'overlap');
 check($('.home__rows').scrollHeight>$('.home__rows').clientHeight,'rows scroll');
 check($('.row__clip').scrollWidth>$('.row__clip').clientWidth,'rail');
 check($('.tt-tabs')!=null,'tabs');
 for(const [name,markup] of Object.entries(SCREENS)){
   root.innerHTML=markup;
   await tick();
   const main=$('main');
   if(main.scrollWidth>innerWidth+2)report.push(name+' overflow '+main.scrollWidth);
   if(name==='search')check(rect('.field').height>=44&&rect('.grid').top>=rect('.field').bottom,'search');
   if(name==='title'){
    check(!$('.title__overview-more').getClientRects().length,'more label');
    check($('.title__overview').scrollHeight<=$('.title__overview').clientHeight+1,'clipped synopsis');
    check(rect('.title__meta').top>=rect('.title__rating').bottom,'metadata overlap');
    check(rect('.title__meta').top>=rect('.title__age').bottom,'age overlap');
    check([...document.querySelectorAll('.facts__item,.facts__label,.facts__value')].every(e=>e.getBoundingClientRect().right<=innerWidth+1&&e.scrollWidth<=e.clientWidth+1),'clipped facts');
   }
   if(name==='title')check(rect('.title__primary').width>rect('.title__head').width*.7&&rect('.title__primary').height>=44,'play '+JSON.stringify(rect('.title__primary')));
   if(name==='sources'){
    const panel=$('.sources__main');
    check(panel.scrollWidth<=panel.clientWidth+1,'sources horizontal overflow');
    for(const el of panel.querySelectorAll('.source,.source__name,.source__tags,.source__foot,.source__stats,.action-button__label')){
      check(el.scrollWidth<=el.clientWidth+1&&el.scrollHeight<=el.clientHeight+1,'clipped '+el.className);
    }
    for(const el of panel.querySelectorAll('button')){
      el.scrollIntoView({block:'center',behavior:'instant'});
      const r=el.getBoundingClientRect();
      check(r.height>=44&&r.width>=44&&el.contains(document.elementFromPoint(r.left+r.width/2,r.top+r.height/2)),'inaccessible '+el.className);
    }
   }
   if(name==='connect')check(rect('.connect__code').right<=innerWidth,'code');
 }
 window.touchPick(true);await tick();
 const filters=document.querySelectorAll('select');
 filters[0].value='series';filters[0].dispatchEvent(new Event('change',{bubbles:true}));await tick();
 filters[1].value='18';filters[2].value='1990';filters[3].value='7';
 const picker=$('.tt-picker');
 picker.scrollTop=20;
 const before=picker.scrollTop;
 $('.tt-form button').click();await tick();
 check(picker.scrollTop===before,'picker jumped');
 $('.tt-form button').click();await tick();
 check(picker.scrollTop===before,'picker jumped on next');
 check(params.get('type')==='series'&&params.get('genre')==='18'&&params.get('rating')==='7'&&params.get('decade')==='1990','params');
 check($('.tt-copy h2').textContent==='Пример','result');
 check($('.tt-picker').scrollWidth<=innerWidth,'picker overflow');
 mode='empty';$('.tt-form button').click();await tick();check($('.tt-message').textContent.includes('Ничего'),'empty');
 mode='error';$('.tt-form button').click();await tick();check($('.tt-message').textContent.includes('профиль'),'401');
 mode='ok';$('.tt-form button').click();await tick();$('.tt-copy button').click();await tick();
 check(location.hash==='#/title/tmdb:movie:42'&&!$('.tt-picker'),'navigation');
})().catch(e=>report.push(String(e))).finally(()=>{document.title=JSON.stringify(report)});
"""
work = tempfile.TemporaryDirectory()
os.chdir(work.name)
for w,h in [(412,923),(923,412),(412,855),(923,344),(800,1280),(1280,800),(800,1212),(1280,732),(768,1024),(1024,768),(360,800),(800,360)]:
 data=test.replace('WIDTH',str(w)).replace('SCREENS',json.dumps(screens))
 Path('fixture.html').write_text('<!doctype html><html lang="ru" data-platform="web"><head><meta charset="utf-8"><title>INCOMPLETE</title><style>'+css+'</style></head><body><div id="app">'+screens['home']+'</div><script>'+js+'</script><script>'+data+'</script></body></html>')
 args=[os.environ['CHROME'],'--disable-dev-shm-usage','--disable-gpu','--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND','--user-data-dir='+str(Path('testprofile').resolve()),'--window-size=%d,%d'%(w,h),'--virtual-time-budget=3000','--dump-dom',Path('fixture.html').resolve().as_uri()]
 html=subprocess.check_output(args,stderr=open('log','w'),timeout=15).decode()
 result = re.search(r'<title>(.*?)</title>',html)[1]
 print(w,h,result,flush=True)
 if result != '[]': raise SystemExit(1)
import html as markup
inner='<!doctype html><html lang="ru" data-platform="web"><head><meta charset="utf-8"><style>'+css+'</style></head><body><div id="app">'+screens['title']+'</div><script>'+js+'</script></body></html>'
outer="""<!doctype html><title>wait</title><iframe style="border:0" srcdoc="SRC"></iframe><script>
const f=document.querySelector('iframe');
window.onload=async()=>{
const d=f.contentDocument,head=d.querySelector('.title__head'),errors=[];
for(const [w,h] of [[412,855],[923,344],[412,855],[800,1212],[1280,732],[800,1212],[768,956],[1024,700],[768,956]]){
 f.width=w; f.height=h;
 await new Promise(r=>setTimeout(r,150));
 const rect=s=>d.querySelector(s).getBoundingClientRect();
 const check=(ok,msg)=>{if(!ok)errors.push([w,h,msg])};
 check(f.contentWindow.innerWidth===w && f.contentWindow.innerHeight===h,'size');
 check(head===d.querySelector('.title__head'),'remount');
 check(rect('.title__meta').top>=Math.max(rect('.title__age').bottom,rect('.title__rating').bottom),'overlap');
 check([...d.querySelectorAll('.facts__item,.facts__label,.facts__value')].every(e=>e.getBoundingClientRect().right<=w+1&&e.scrollWidth<=e.clientWidth+1),'clipped');
 const btn=d.querySelector('.title__primary');
 btn.scrollIntoView({block:'center',behavior:'instant'});
 check(rect('.title__primary').bottom<=h+1 && rect('.title__primary').top>=0,'play out of reach');
}
document.title=JSON.stringify(errors);
};
</script>"""
Path('turn.html').write_text(outer.replace('SRC',markup.escape(inner,quote=True)))
w,h=1400,1400
args=[os.environ['CHROME'],'--disable-dev-shm-usage','--disable-gpu','--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND','--user-data-dir='+str(Path('testprofile').resolve()),'--window-size=%d,%d'%(w,h),'--virtual-time-budget=3000','--dump-dom',Path('turn.html').resolve().as_uri()]
html=subprocess.check_output(args,stderr=open('log','w'),timeout=15).decode()
result = re.search(r'<title>(.*?)</title>',html)[1]
print(w,h,result,flush=True)
if result != '[]': raise SystemExit(1)
