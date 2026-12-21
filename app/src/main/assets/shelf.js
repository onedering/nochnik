/* A shelf belongs to one opening of the picker. Never persist viewer data. */
window.touchShelf = function touchShelf(page) {
  const make = (tag, cls, text) => {
    const el = document.createElement(tag);
    el.className = cls;
    if (text) el.textContent = text;
    return el;
  };
  const host = make('section','tt-shelf');
  const css = make('style','',`
    .tt-picker .tt-shelf { padding: 28px 0 16px; max-width: 640px; color: white; }
    .tt-shelf h2 { font-size: 19px; line-height: 1.24; margin: 0 0 14px; overflow-wrap: anywhere; }
    .tt-shelf .tt-stripe { display: flex; overflow: auto hidden; scroll-snap-type: x proximity; scrollbar-width: none; }
    .tt-shelf .tt-stripe::-webkit-scrollbar { display: none; }
    .tt-shelf .tt-film { flex: 0 0 126px; flex-basis: clamp(110px,34vw,154px); min-width: 0; padding: 0 0 6px; margin-right: 12px; background: transparent; color: white; text-align: left; line-height: 1.35; font-family: inherit; font-size: 14px; font-weight: 600; border: 0; scroll-snap-align: start; }
    .tt-shelf .tt-cover { position: relative; display: block; padding-top: 150%; background: linear-gradient(150deg,#35220c,#111 75%); border-radius: 12px; overflow: hidden; }
    .tt-shelf .tt-cover img { position: absolute; inset: 0; top: 0; left: 0; width: 100%; height: 100%; object-fit: cover; }
    .tt-shelf .tt-name { margin-top: 8px; display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .tt-shelf .tt-year { display: block; font-size: 12px; color: var(--color-accent); margin-top: 3px; }
    .tt-shelf .tt-muted { font-size: 14px; color: #adadb5; }
  `);
  const heading = make('h2','',ttText.web_collection);
  const rail = make('div','tt-stripe');
  rail.append(make('span','tt-muted',ttText.pick_choosing));
  host.append(css,heading,rail);
  page.append(host);
  let closed = false;
  const pending = new Set();
  const lang = (document.documentElement.lang || 'ru').replace('_','-');
  const language = ttText.catalogLanguage || (lang === 'ru' ? 'ru-RU' : lang);
  async function get(path,params = {}) {
    if (closed) return null;
    const owner = new AbortController();
    const timeout = setTimeout(()=>owner.abort(),6500);
    pending.add(owner);
    try {
      const url = new URL('./api/'+path,location.href);
      url.search = new URLSearchParams(params).toString();
      const response = await fetch(url,{credentials:'same-origin',cache:'no-store',redirect:'error',signal:owner.signal});
      return response.ok && !closed ? await response.json() : null;
    } catch (_) {
      return null;
    } finally {
      clearTimeout(timeout);
      pending.delete(owner);
    }
  }
  const valid = id => typeof id === 'string' && /^[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}$/.test(id);
  const titlePath = id => '/title/'+encodeURIComponent(id).replace(/%3A/g,':');
  function render(items,label,exclude) {
    if (closed || !Array.isArray(items)) return false;
    const ids = new Set([exclude]);
    const cards = items.filter(item=>{
      if (!item || !valid(item.id) || !item.title || ids.has(item.id)) return false;
      ids.add(item.id);
      return true;
    });
    if (!cards.length) return false;
    for (let i=cards.length-1;i>0;i--) {
      const j = Math.floor(Math.random()*(i+1));
      [cards[i],cards[j]] = [cards[j],cards[i]];
    }
    heading.textContent = label;
    rail.textContent = '';
    for (const card of cards.slice(0,12)) {
      const button = make('button','tt-film');
      button.type = 'button';
      const frame = make('span','tt-cover');
      if (card.poster || card.backdrop) {
        const image = make('img','tt-film-image');
        image.loading = 'lazy';
        image.decoding = 'async';
        image.alt = '';
        image.onerror = () => image.remove();
        image.src = card.poster || card.backdrop;
        frame.append(image);
      }
      button.append(frame,make('span','tt-name',card.title),
        make('span','tt-year',[card.year,card.kind==='movie'?ttText.pick_movie:ttText.pick_series].filter(Boolean).join(' · ')));
      button.onclick = () => {
        if (closed) return;
        window.touchPick(false);
        window.touchNavigate(titlePath(card.id));
      };
      rail.append(button);
    }
    return true;
  }
  async function populate() {
    const profiles = await get('profiles');
    const id = profiles && profiles.selected && profiles.currentId;
    if (id) {
      const query = {expectedProfileId:id,language};
      const diary = await get('mine/v1/diary',{...query,limit:10});
      const latest = diary && diary.profileId===id && Array.isArray(diary.entries)
        && diary.entries.find(row=>valid(row.titleId));
      let seed = latest && {id:latest.titleId,title:latest.metadata && latest.metadata.title};
      if (!seed) {
        const recent = await get('home/continue',{...query,mode:'all',personalContinue:'1'});
        seed = recent && Array.isArray(recent.items) && recent.items.find(item=>valid(item.id));
      }
      if (seed) {
        const extras = await get('catalog/titles/'+encodeURIComponent(seed.id)+'/extras',{language});
        const label = seed.title ? ttText.web_like.replace('%1$s', () => seed.title) : ttText.web_like_recent;
        if (extras && render(extras.similar,label,seed.id)) return;
      }
    }
    const picks = await get('catalog/trending',{language});
    if (picks && render(picks.items,ttText.pick_popular)) return;
    if (!closed) host.remove();
  }
  populate().catch(()=>host.remove());
  return () => {
    closed = true;
    pending.forEach(owner=>owner.abort());
    host.remove();
  };
};
