// Adapt TV-only rails without taking over native scrolling, input or the player.
(() => {
  if (window.__torsherTouch) return;
  window.__torsherTouch = true;
  const css = document.createElement('style');
  css.textContent = "/*MOBILE_CSS*/";
  document.head.append(css);
  let start;
  function horizontalScroller(node) {
    for (let n = node; n && n !== document.body; n = n.parentElement) {
      if (n.scrollWidth > n.clientWidth + 2 && /^(auto|scroll)$/.test(getComputedStyle(n).overflowX)) return true;
    }
    return false;
  }
  document.addEventListener('touchstart', e => {
    start = null;
    if (e.touches.length !== 1 || location.hash.startsWith('#/play/') || /^#\/title\/[^/]+\/play(?:[/?]|$)/.test(location.hash) ||
        e.target.closest('input,textarea,select,video,[role="slider"],[contenteditable]') ||
        horizontalScroller(e.target)) return;
    const t = e.touches[0];
    start = {x:t.clientX, y:t.clientY, target:e.target.closest('[data-focusable]')};
  }, {passive:true});
  document.addEventListener('touchcancel', () => {start = null;}, {passive:true});
  document.addEventListener('touchend', e => {
    const from = start;
    start = null;
    if (!from || !from.target || !from.target.isConnected || e.touches.length || !e.changedTouches.length) return;
    const t = e.changedTouches[0];
    const dx = t.clientX - from.x;
    if (Math.abs(dx) < 44 || Math.abs(dx) < 1.8 * Math.abs(t.clientY - from.y)) return;
    if (e.cancelable) e.preventDefault();
    from.target.dispatchEvent(new MouseEvent('mousemove', {bubbles:true, screenX:from.x, screenY:from.y}));
    const code = dx < 0 ? 39 : 37;
    for (const type of ['keydown','keyup']) {
      const evt = new KeyboardEvent(type, {bubbles:true,cancelable:true,key:dx<0?'ArrowRight':'ArrowLeft'});
      Object.defineProperty(evt,'keyCode',{value:code});
      window.dispatchEvent(evt);
    }
  }, {passive:false});
})();

(() => {
  if (window.__touchHome) return;
  window.__touchHome = true;
  const sync = () => {
    const home = document.querySelector('#app .home');
    if (!home) return;
    let tabs = home.querySelector('.tt-tabs');
    if (!tabs) {
      tabs = document.createElement('nav');
      tabs.className = 'tt-tabs';
      tabs.setAttribute('aria-label','Разделы');
      for (const [path,name] of [['/','Главное'],['/movies','Фильмы'],['/series','Сериалы'],['/library','Библиотека'],['/catalog','Каталог']]) {
        const a = document.createElement('a');
        a.href = '#'+path;
        a.textContent = name;
        tabs.append(a);
      }
      home.append(tabs);
    }
    const route = location.hash.split('?')[0] || '#/';
    for (const a of tabs.children) {
      if (a.hash === route) a.setAttribute('aria-current','page');
      else a.removeAttribute('aria-current');
    }
    const rows = home.querySelector('.home__rows--native');
    const hero = home.querySelector('.home__hero');
    if (hero && rows) {
      const label = hero.querySelector('.hero__title, .hero__logo');
      const name = label && (label.alt || label.textContent).trim();
      const matches = name ? Array.from(rows.querySelectorAll('.poster-card__title'))
        .filter(el => el.textContent.trim() === name) : [];
      let open = hero.querySelector('.tt-open');
      if (matches.length === 1) {
        if (!open) {
          open = document.createElement('button');
          open.className = 'tt-primary tt-open';
          open.textContent = 'Открыть карточку';
          hero.append(open);
        }
        open.onclick = () => matches[0].closest('.poster-card').click();
      } else if (open) open.remove();
    }
    if (rows && !rows.dataset.touchScroll) {
      rows.dataset.touchScroll='true';
      const shift = () => {
        home.style.setProperty('--tt-shift',-rows.scrollTop+'px');
        tabs.style.backgroundColor = rows.scrollTop > 32 ? '#0b0d12' : '';
      };
      rows.addEventListener('scroll',shift,{passive:true});
      shift();
    }
  };
  const root = document.querySelector('#app');
  if (root) {
    let pending = false;
    new MutationObserver(() => {
      if (pending) return;
      pending = true;
      requestAnimationFrame(() => { pending = false; sync(); });
    }).observe(root,{childList:true,subtree:true});
    window.addEventListener('hashchange',sync);
    sync();
  }
})();
