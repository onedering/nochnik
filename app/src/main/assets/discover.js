/* Torsher Touch — the current device session and profile stay on the same origin. */
(() => {
  if (window.touchPick) return;
  const make = (tag, cls, label) => {
    const node = document.createElement(tag);
    node.className = cls;
    if (label != null) node.textContent = label;
    return node;
  };
  const page = make('section','tt-picker');
  page.setAttribute('aria-label',ttText.pick_heading);
  const message = make('p','tt-message');
  message.setAttribute('role','status');
  const result = make('div','tt-result');
  const form = make('form','tt-form');
  const pick = make('button','tt-primary',ttText.pick_random);
  const fields = {};
  const filters = make('div','tt-fields');
  function select(key,label,items) {
    const box = make('label','tt-label',label);
    const input = make('select','tt-select');
    for (const [value,name] of items) input.add(new Option(name,value));
    fields[key] = input;
    box.append(input);
    filters.append(box);
  }
  select('type',ttText.pick_format,[['movies',ttText.nav_movies],['series',ttText.nav_series],['cartoons',ttText.pick_cartoons],['cartoonSeries',ttText.pick_cartoon_series],['anime',ttText.pick_anime]]);
  select('genre',ttText.pick_genre,[['',ttText.pick_any]]);
  select('decade',ttText.pick_years,[['',ttText.pick_all_years],...Array.from({length:8},(_,i)=> {
    const decade = Math.floor(new Date().getFullYear()/10)*10-i*10;
    return [String(decade),ttText.pick_decade.replace('%1$d', decade)];
  })]);
  select('rating',ttText.pick_rating,[['',ttText.pick_any],['6',ttText.pick_min_rating.replace('%1$d', '6')],['7',ttText.pick_min_rating.replace('%1$d', '7')],['8',ttText.pick_min_rating.replace('%1$d', '8')]]);
  const reset = make('button','tt-reset',ttText.pick_reset);
  reset.type = 'button';
  const head = make('header','tt-head');
  head.append(make('h1','',ttText.pick_heading),reset);
  form.append(filters,pick);
  page.append(head,form,message,result);
  let current, genres, lastId, stopShelf;
  async function catalog(path, params, owner) {
    const url = new URL('./api/catalog/'+path,location.href);
    const lang = document.documentElement.lang || 'ru';
    const language = ttText.catalogLanguage || (lang==='ru'?'ru-RU':lang.replace('_','-'));
    url.search = new URLSearchParams({language,...params}).toString();
    const timeout = setTimeout(()=>owner.abort(),15000);
    try {
      const response = await fetch(url,{signal:owner.signal,credentials:'same-origin',redirect:'error'});
      if (!response.ok) throw new Error([401,403].includes(response.status)?'auth':'server');
      return await response.json();
    } finally { clearTimeout(timeout); }
  }
  function clear() {
    if (current) current.abort();
    current = null;
    result.textContent = '';
    result.removeAttribute('aria-busy');
    message.textContent = '';
    pick.disabled = false;
    pick.textContent = ttText.pick_random;
  }
  const genreCache = new Map();
  async function getGenres(type, owner) {
    const key = document.documentElement.lang + ':' + type;
    const saved = genreCache.get(key);
    if (saved && Date.now() < saved.until) return saved.data;
    const data = await catalog('genres',{type},owner);
    if (Array.isArray(data.items)) genreCache.set(key,{data,until:Date.now()+300000});
    return data;
  }
  setTimeout(()=>{
    if (document.querySelector('.rail__avatar') && !page.isConnected)
      getGenres('movies',new AbortController()).catch(()=>{});
  },1200);
  async function loadGenres() {
    if (genres) genres.abort();
    const owner = genres = new AbortController();
    fields.genre.length = 1;
    fields.genre.disabled = true;
    try {
      const data = await getGenres(fields.type.value,owner);
      if (genres !== owner) return;
      for (const g of data.items) fields.genre.add(new Option(g.name,String(g.id)));
      fields.genre.disabled = false;
    } catch (e) {
      if (owner === genres) message.textContent = e.message === 'auth' ?
        ttText.web_sign_in : ttText.pick_genres_unavailable;
    }
  }
  filters.onchange = event => {
    clear();
    if (event.target === fields.type) loadGenres();
  };
  reset.onclick = () => { form.reset(); clear(); loadGenres(); };
  function render(card,info) {
    const box = make('article','tt-card');
    const art = info.backdrop || card.backdrop || card.poster;
    if (art) {
      const image = make('img', info.backdrop || card.backdrop ? 'tt-art':'tt-poster');
      image.alt = '';
      image.onerror = () => image.remove();
      image.src = art;
      box.append(image);
    }
    const body = make('div','tt-copy');
    const score = (info.ratings || card.ratings || []).find(r=>r.source==='tmdb');
    body.append(make('h2','',card.title),make('div','tt-meta',
      [card.year,card.kind==='movie'?ttText.pick_movie:ttText.pick_series,score && 'TMDB '+score.value].filter(Boolean).join(' · ')));
    if (info.overview || card.overview) body.append(make('p','',info.overview || card.overview));
    const open = make('button','tt-primary',ttText.web_open);
    open.onclick = () => {
      const target = '#/title/'+encodeURIComponent(String(card.id)).replace(/%3A/g,':');
      window.touchPick(false);
      if (window.touchNavigate) window.touchNavigate(target.slice(1));
      else location.hash = target;
    };
    body.append(open);
    box.append(body);
    result.replaceChildren(box);
  }
  form.onsubmit = async event => {
    event.preventDefault();
    if (current) current.abort();
    result.setAttribute('aria-busy','true');
    const owner = current = new AbortController();
    pick.disabled = true;
    pick.textContent = ttText.pick_searching_catalog;
    message.textContent = '';
    const query = {sort:'popularity',page:'1'};
    for (const k of Object.keys(fields)) if (fields[k].value) query[k]=fields[k].value;
    try {
      const first = await catalog('discover',query,owner);
      if (owner!==current) return;
      const pages = Math.min(20,Number(first.totalPages)||1);
      const n = Math.floor(Math.random()*pages)+1;
      let cards = first.items || [];
      if (n>1) {
        const batch = await catalog('discover',{...query,page:String(n)},owner);
        if (batch.items && batch.items.length) cards = batch.items;
      }
      if (owner!==current) return;
      const fresh = cards.filter(c=>c.id!==lastId);
      if (fresh.length) cards=fresh;
      if (!cards.length) { message.textContent=ttText.pick_no_results; return; }
      const card = cards[Math.floor(Math.random()*cards.length)];
      lastId = card.id;
      let info = {};
      try { info = await catalog('titles/'+encodeURIComponent(card.id),{},owner); } catch (_) { /* use the card */ }
      if (current!==owner) return;
      message.textContent='';
      render(card,info);
      pick.textContent=ttText.pick_another;

    } catch (e) {
      if (current===owner) message.textContent=e.message==='auth'?ttText.web_sign_in:ttText.pick_catalog_unavailable;
    } finally { if (owner===current) {
      result.removeAttribute('aria-busy');
      if (message.textContent) {
        result.replaceChildren();
        pick.textContent=ttText.pick_another;
      }
      pick.disabled=false;
    } }
  };
  window.touchPick = show => {
    if (stopShelf) stopShelf();
    stopShelf = null;
    if (show) {
      if (window.touchDismiss) window.touchDismiss();
      if (window.touchCancel) window.touchCancel();
      if (document.activeElement) document.activeElement.blur();
      document.body.append(page);
      page.scrollTop=0;
      if (window.touchShelf) stopShelf = window.touchShelf(page);
      clear();
      loadGenres();
    } else {
      clear();
      if (genres) genres.abort();
      genres=null;
      page.remove();
    }
    return true;
  };
})();
