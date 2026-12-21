"""Run CHROME=/path/to/chromium python3 tests/layout.py /path/to/server.css
Use the trusted stylesheet from the Torsher 1.11.0 web client.
Exercises synthetic DOM fixtures, not the native Android shell.
"""
import sys
from web_labels import localize
import tempfile
from pathlib import Path
import re,json,subprocess,os
a=Path(__file__).resolve().parents[1] / 'app/src/main/assets'
css=re.sub(r'\[data-v-[a-z0-9]+\]','',Path(sys.argv[1]).read_text())
css=re.sub(r'@font-face\{[^}]*\}','',css)
js=(a/'touch.js').read_text().replace('"/*MOBILE_CSS*/"',json.dumps('\n'.join((a/name).read_text() for name in ('mobile.css','pixel.css','appearance.css'))))+'\n'+(a/'discover.js').read_text()+'\n'+(a/'shelf.js').read_text()+'\n'+(a/'covers.js').read_text()+'\n'+(a/'sheet.js').read_text()
overlays = {locale: localize(js, locale) for locale in ("ru", "en")}
poster='<button class="poster-card"><span class="poster-card__frame"></span><span class="poster-card__title">Дорога к звёздам</span></button>'
row='<section class="row"><h2 class="row__title">Популярное</h2><div class="row__clip row__clip--native"><div class="row__track">'+('<div class="row__item">'+poster+'</div>')*11+'</div></div></section>'
screens={'home':'<main class="home"><div class="home__hero"><div class="hero hero--compact"><h1 class="hero__title">Дорога к звёздам</h1><p class="hero__overview">Фильм о путешествии.</p></div></div><div class="home__rows home__rows--native">'+row*6+'</div></main>',
'search':'<main class="search"><div class="search__left"><input class="field" placeholder="Поиск"></div><div class="search__right search__right--native"><div class="grid">'+poster*12+'</div></div></main>',
'title':('<main class="title title--native">'
 '<img class="title__backdrop" alt="" src="data:,broken"><div class="title__shade"></div><div class="title__dim"></div>'
 '<div><button class="screen-back" data-focusable>‹</button></div>'
 '<div class="title__stack"><section class="title__head" data-block="head"><div class="title__info"><h1 class="title__name">Путешествие вокруг Земли</h1><p class="title__overview">Интересная история</p><div class="title__meta-row"><span class="title__rating ratings"><span class="ratings__item">TMDB 6.7</span><span class="ratings__item">IMDb 6.9</span></span><span class="title__meta">2026 · Фильм · 2 ч 30 мин · фантастика, боевик, приключения</span><span class="title__age">PG-13</span></div><dl class="facts"><div class="facts__item"><dt class="facts__label">Премьера</dt><dd class="facts__value">15 декабря 2026 г.</dd></div><div class="facts__item"><dt class="facts__label">Бюджет</dt><dd class="facts__value">533 000 000 $</dd></div></dl></div><p class="title__overview">Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. Описание фильма. </p><span class="title__overview-more">Ещё</span><div class="title__actions"><div class="button-row"><div class="button-row__fit"><button class="action title__primary">Смотреть</button><button class="action title__secondary">Отложить</button></div></div></div></section>'+row+'</div></main>'),
'connect':'<main class="connect"><div class="connect__body"><div class="connect__guide"><h1 class="connect__title">Подключить устройство</h1></div><div class="connect__card"><div class="connect__code">123456</div></div></div></main>'}
episode=('<div class="block__inner episode-detail"><div class="episode-detail__text">'
 '<h3 class="episode-detail__title">S1E1 · Название пилотной серии'
 '<span class="episode-detail__meta">1 ч 1 мин · 10 янв. 1999 г.</span></h3>'
 '<p class="episode-detail__hint">OK — действия · удерживать OK — отметить просмотренной</p>'
 '<p class="episode-detail__overview">Первая серия. Здесь начинается история героев сериала.</p></div></div>')
def title_row(block, label, cards, detail=''):
 items=''.join(f'<div class="row__item" data-index="{i}">{card}</div>' for i,card in enumerate(cards))
 return (f'<section class="block" data-block="{block}"><section class="row"><h2 class="row__title">{label}</h2>'
  '<div class="row__frame"><div class="row__clip row__clip--native"><div class="row__view">'
  f'<div class="row__track" data-focus-section="title-{block}" style="padding-left:0px;padding-right:0px">'
  f'{items}</div></div></div></div></section>{detail}</section>')
def title_poster(i, current=False):
 attr=' aria-current="true"' if current else ''
 return (f'<button class="card poster-card" type="button" data-focusable data-long-press aria-label="Фильм {i}"{attr}>'
  f'<span class="poster-card__frame"><span class="poster-card__placeholder">Фильм {i}</span>'
  '<span class="card__ring"></span></span></button>')
episode_card='<button class="card episode-card" data-focusable><span class="episode-card__frame"></span></button>'
person='<button class="card person-card" data-focusable><span class="person-card__face"></span></button>'
blocks=(title_row('episodes','Серии',[episode_card]*10,episode)+
 title_row('cast','В ролях',[person]*14)+title_row('crew','Создатели',[person]*14)+
 title_row('franchise','Части фильма',[title_poster(i,i==23) for i in range(24)],
           '<p class="title__franchise-line">Фильм 23</p>')+
 title_row('similar','Похожее',[title_poster(i) for i in range(20)]))
screens['title']=screens['title'].replace('</section>'+row, '</section>'+blocks)
screens['episodes']=('<main class="episode-list"><section class="episode-list__main">'
 '<p class="episode-list__hint">Hold OK to mark watched</p></section></main>')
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
title_checks="""
function checkTitleRows(main,check) {
 const doc=main.ownerDocument;
 for(const name of ['episodes','cast','crew']){
   const clip=main.querySelector('[data-block="'+name+'"] .row__clip');
   check(clip.scrollWidth>clip.clientWidth && doc.defaultView.getComputedStyle(clip).overflowX==='auto',
         name+' lost its horizontal rail');
 }
 for(const name of ['franchise','similar']){
   const block=main.querySelector('[data-block="'+name+'"]');
   const clip=block.querySelector('.row__clip'), view=clip.querySelector('.row__view');
   const track=view.querySelector('.row__track'), items=[...track.children];
   // ContentRow measures ten mounted items before rowTrack.ts computes the render window.
   const rest=items.slice(10);
   rest.forEach(el=>el.remove());
   track.style.paddingRight=(rest.length*140)+'px';
   const first=items[0].getBoundingClientRect();
   const step=items[1].getBoundingClientRect().left-first.left;
   const start=Math.max(0,items.findIndex(el=>el.querySelector('[aria-current=true]')));
   const offset=Math.max(0,start*step+first.width-view.clientWidth);
   const end=step>0 ? Math.min(items.length,Math.floor(offset/step)+2*Math.ceil(view.clientWidth/step)) : 10;
   check(offset===0 && end===items.length,name+' missing items '+end+'/'+items.length+' offset '+offset);
   track.style.paddingRight='0px';
   track.append(...rest);
   const cards=[...track.querySelectorAll('.poster-card')], boxes=cards.map(el=>el.getBoundingClientRect());
   const bounds=clip.getBoundingClientRect();
   check(clip.scrollWidth<=clip.clientWidth+1 && view.clientWidth<=clip.clientWidth+1 &&
         clip.scrollHeight<=clip.clientHeight+1,name+' nested scroll');
   check(boxes[1].top===boxes[0].top && boxes[1].left>boxes[0].right && boxes.at(-1).top>boxes[0].bottom &&
         boxes.every(r=>r.left>=bounds.left-1 && r.right<=bounds.right+1 && r.width>=80 &&
                      Math.abs(r.width-boxes[0].width)<1 && Math.abs(r.height-r.width*1.5)<1),name+' poster grid');
   for(const index of [0,1,cards.length-1]){
     const card=cards[index];
     card.scrollIntoView({block:'center',behavior:'instant'});
     const r=card.getBoundingClientRect();
     check(main.scrollTop>0 && clip.scrollLeft===0 && card.contains(doc.elementFromPoint(
           r.left+r.width/2,r.top+r.height/2)),name+' poster '+index+' unreachable');
   }
 }
 main.scrollTop=0;
}
"""
test=title_checks+"""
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
async function checkTrailer(main) {
 const link=$('.tt-trailer'), back=$('.screen-back'), art=$('.title__backdrop');
 const hit=(x,y)=>document.elementFromPoint(x,y);
 const center=el=>{
   const r=el.getBoundingClientRect();
   return el.contains(hit(r.left+r.width/2,r.top+r.height/2));
 };
 check(link instanceof HTMLAnchorElement && link.getAttribute('href')==='torsher-touch://trailer' &&
       link.textContent===EXPECTED.trailer && link.tabIndex===0,'trailer link');
 const preview=rect('.tt-trailer'), label=rect('.tt-trailer span');
 check(label.height>=44 && label.left>=rect('.screen-back').right && label.top>=0 &&
       label.bottom<=preview.bottom && preview.bottom<=rect('.title__name').top,'trailer overlap');
 check(center(back) && center(link) && link.contains(hit(innerWidth-24,preview.bottom/2)),'trailer hit area');
 check(getComputedStyle(link).touchAction==='manipulation','trailer scrolling');
 const color=getComputedStyle(link).color;
 document.documentElement.classList.add('tt-light');
 check(getComputedStyle(link).color!==color && center(link),'trailer light theme');
 document.documentElement.classList.remove('tt-light');
 check(getComputedStyle(art).visibility==='hidden','broken backdrop');
 await new Promise(resolve=>{
   art.onload=art.onerror=resolve;
   art.src='data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="32" height="18"/>');
 });
 check(art.naturalWidth===32 && getComputedStyle(art).visibility==='visible','backdrop retry '+art.naturalWidth+' '+getComputedStyle(art).visibility);
 check(center(link),'trailer hidden after retry');
 const enter=new KeyboardEvent('keydown',{key:'Enter',bubbles:true,cancelable:true});
 let remote=false;
 const onRemote=()=>{remote=true};
 window.addEventListener('keydown',onRemote);
 link.dispatchEvent(enter);
 window.removeEventListener('keydown',onRemote);
 check(!remote && !enter.defaultPrevented,'trailer Enter delegated to TV');
 check(!link.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true})),'synthetic click allowed');
 // --dump-dom cannot generate a user gesture. Exercise the guard separately
 // without following an external protocol URL.
 const allowed=()=>{
   let blocked=false;
   link.onclick({isTrusted:true,preventDefault(){blocked=true}});
   return !blocked;
 };
 check(allowed(),'trailer tap blocked');
 const overlay=document.createElement('div');
 overlay.setAttribute('role','dialog');
 main.append(overlay);
 check(!allowed(),'trailer behind dialog');
 overlay.remove();
 const play=$('.title__primary');
 play.scrollIntoView({block:'center',behavior:'instant'});
 check(center(play),'trailer swallowed play');
 check(Math.abs(rect('.tt-trailer').bottom+main.scrollTop-preview.bottom)<1,'trailer stayed fixed on scroll');
 main.scrollTop=0;
 location.hash='#/title/tmdb%3Atv%3A123?season=2';
 check(!allowed(),'stale trailer after navigation');
 await tick();
 check(!link.isConnected && document.querySelectorAll('.tt-trailer').length===1,'encoded series route');
 for (const id of ['local:movie:1','tmdb:movie:0','tmdb:tv:2147483648','tmdb:tv:9/sources','tmdb:person:11','tmdb:movie:%']) {
   location.hash='#/title/'+id;
   await tick();
   check(!$('.tt-trailer'),'trailer for '+id);
 }
 location.hash='#/';
}
(async()=>{
 check(innerWidth===WIDTH,'width '+innerWidth);
 check(rect('.hero__title').width<=innerWidth,'hero');
 check(rect('.row__title').top>=rect('.hero__overview').bottom,'overlap');
 check($('.home__rows').scrollHeight>$('.home__rows').clientHeight,'rows scroll');
 check($('.row__clip').scrollWidth>$('.row__clip').clientWidth,'rail');
 check($('.tt-tabs')!=null,'tabs');
 for(const [name,markup] of Object.entries(SCREENS)){
   if(name==='title')location.hash='#/title/tmdb:movie:42';
   root.innerHTML=markup;
   await tick();
   const main=$('main');
   if(main.scrollWidth>innerWidth+2)report.push(name+' overflow '+main.scrollWidth);
   if(name==='search')check(rect('.field').height>=44&&rect('.grid').top>=rect('.field').bottom,'search');
   if(name==='episodes'){
     // EpisodeList.vue uses Teleport to body, so selectors under #app won't match.
     document.body.append(main);
     check(!$('.episode-list__hint').getClientRects().length,'remote list hint');
     main.remove();
   }
   if(name==='title'){
    check(!$('.episode-detail__hint').getClientRects().length,'remote episode hint');
    const meta=rect('.episode-detail__meta'), synopsis=rect('.episode-detail__overview');
    check(meta.height>0 && synopsis.height>0 && meta.bottom<=synopsis.top+1 &&
      synopsis.bottom<=rect('.episode-detail').bottom+1,'clipped episode details');
    check(!$('.title__overview-more').getClientRects().length,'more label');
    check($('.title__overview').scrollHeight<=$('.title__overview').clientHeight+1,'clipped synopsis');
    check(rect('.title__meta').top>=rect('.title__rating').bottom,'metadata overlap');
    check(rect('.title__meta').top>=rect('.title__age').bottom,'age overlap');
    check([...document.querySelectorAll('.facts__item,.facts__label,.facts__value')].every(e=>e.getBoundingClientRect().right<=innerWidth+1&&e.scrollWidth<=e.clientWidth+1),'clipped facts');
    checkTitleRows(main,check);
    await checkTrailer(main);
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
 mode='empty';$('.tt-form button').click();await tick();check($('.tt-message').textContent.includes(EXPECTED.empty),'empty');
 mode='error';$('.tt-form button').click();await tick();check($('.tt-message').textContent.includes(EXPECTED.auth),'401');
 mode='ok';$('.tt-form button').click();await tick();$('.tt-copy button').click();await tick();
 check(location.hash==='#/title/tmdb:movie:42'&&!$('.tt-picker'),'navigation');
})().catch(e=>report.push(String(e))).finally(()=>{document.title=JSON.stringify(report)});
"""
work = tempfile.TemporaryDirectory()
os.chdir(work.name)
sizes = [(412,923),(923,412),(412,855),(923,344),(800,1280),(1280,800),(800,1212),(1280,732),(768,1024),(1024,768),(360,800),(800,360)]
# The host DOM deliberately stays Russian when the overlay switches to English.
for locale,(w,h) in [('en',size) for size in sizes[:6]] + [('ru',size) for size in sizes]:
 js=overlays[locale]
 expect = dict(trailer='Trailer', empty='No results', auth='profile') if locale == 'en' else dict(trailer='Трейлер', empty='Ничего', auth='профиль')
 data='const EXPECTED='+json.dumps(expect)+';\n'+test.replace('WIDTH',str(w)).replace('SCREENS',json.dumps(screens))
 Path('fixture.html').write_text('<!doctype html><html lang="ru" data-platform="web"><head><meta charset="utf-8"><title>INCOMPLETE</title><style>'+css+'</style></head><body><div id="app">'+screens['home']+'</div><script>'+js+'</script><script>'+data+'</script></body></html>')
 args=[os.environ['CHROME'],'--disable-dev-shm-usage','--disable-gpu','--disable-background-networking','--host-resolver-rules=MAP * ~NOTFOUND','--user-data-dir='+str(Path('testprofile').resolve()),'--window-size=%d,%d'%(w,h),'--virtual-time-budget=3000','--dump-dom',Path('fixture.html').resolve().as_uri()]
 html=subprocess.check_output(args,stderr=open('log','w'),timeout=15).decode()
 result = re.search(r'<title>(.*?)</title>',html)[1]
 print(locale,w,h,result,flush=True)
 if result != '[]': raise SystemExit(1)
import html as markup
js=overlays['ru']
inner='<!doctype html><html lang="ru" data-platform="web"><head><meta charset="utf-8"><style>'+css+'</style></head><body><div id="app">'+screens['title']+'</div><script>'+js+'</script></body></html>'
outer="""<!doctype html><title>wait</title><iframe style="border:0" srcdoc="SRC"></iframe><script>"""+title_checks+"""
const f=document.querySelector('iframe');
window.onload=async()=>{
const d=f.contentDocument,head=d.querySelector('.title__head'),errors=[];
for(const [w,h] of [[248,580],[412,855],[923,344],[412,855],[800,1212],[1280,732],[800,1212],[768,956],[1024,700],[768,956]]){
 f.width=w; f.height=h;
 await new Promise(r=>setTimeout(r,150));
 const rect=s=>d.querySelector(s).getBoundingClientRect();
 const check=(ok,msg)=>{if(!ok)errors.push([w,h,msg])};
 check(f.contentWindow.innerWidth===w && f.contentWindow.innerHeight===h,'size');
 check(head===d.querySelector('.title__head'),'remount');
 check(rect('.title__meta').top>=Math.max(rect('.title__age').bottom,rect('.title__rating').bottom),'overlap');
 check([...d.querySelectorAll('.facts__item,.facts__label,.facts__value')].every(e=>e.getBoundingClientRect().right<=w+1&&e.scrollWidth<=e.clientWidth+1),'clipped');
 checkTitleRows(d.querySelector('main.title'),check);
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
