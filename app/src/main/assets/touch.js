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
    if (e.target.closest("main.home,main.catalog") || e.touches.length !== 1 || location.hash.startsWith('#/play/') || /^#\/title\/[^/]+\/play(?:[/?]|$)/.test(location.hash) ||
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
    const home = document.querySelector('#app main.home, #app main.catalog');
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
      // Keep Torsher’s remote-control mouse handling out of the touch strip.
      // Let the browser distinguish a tap from a horizontal scroll.
      for (const type of ['mousedown','mouseup','mousemove']) {
        tabs.addEventListener(type, event => event.stopPropagation());
      }
      tabs.addEventListener('click', event => {
        const link = event.target.closest('a');
        if (!link || !window.touchNavigate) return;
        event.preventDefault();
        event.stopPropagation();
        window.touchNavigate(link.hash.slice(1));
      });
      home.append(tabs);
    }
    const route = location.hash.split('?')[0] || '#/';
    for (const a of tabs.children) {
      if (a.hash !== route) {
        a.removeAttribute('aria-current');
      } else if (!a.hasAttribute('aria-current')) {
        a.setAttribute('aria-current','page');
        tabs.scrollLeft = a.offsetLeft + (a.offsetWidth - tabs.clientWidth) / 2;
      }
    }
    if (home.classList.contains('catalog')) return;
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
      Promise.resolve().then(() => { pending = false; sync(); });
    }).observe(root,{childList:true,subtree:true});
    window.addEventListener('hashchange',sync);
    sync();
  }
})();

// Horizontal page gestures stay inside the upper sections. Android owns the edges.
(() => {
  if (window.touchAtRoot) return;
  const overlay = '.tt-picker, [role="dialog"], .modal, .side-panel, .title-actions, .options, .screensaver';
  window.touchAtRoot = title => {
    if (document.querySelector(overlay + ',.panel,.overview')) return false;
    const path = location.hash.slice(1).split('?')[0] || '/';
    if (title && title === path && document.querySelector('main.title')) return true;
    return path === '/' && !!document.querySelector('main.home');
  };
  let start;
  document.addEventListener('touchstart', event => {
    start = null;
    const screen = event.target.closest('main.home,main.catalog');
    if (!screen || event.touches.length !== 1 || document.querySelector(overlay) ||
        event.target.closest('input,textarea,select,[role="slider"],.row__clip,.row__track')) return;
    const point = event.touches[0];
    if (point.clientX < 24 || point.clientX > innerWidth-24) return;
    for (let el=event.target; el && el!==screen; el=el.parentElement) {
      if (el.matches('.tt-tabs')) break;
      if (el.scrollWidth>el.clientWidth+2 && /auto|scroll/.test(getComputedStyle(el).overflowX)) return;
    }
    start = {screen,x:point.clientX,y:point.clientY,hash:location.hash};
  }, {capture:true,passive:true});
  document.addEventListener('touchcancel',()=>{start=null;},{capture:true,passive:true});
  document.addEventListener('touchend', event => {
    const from = start;
    start = null;
    if (!from || !from.screen.isConnected || from.hash!==location.hash || event.touches.length ||
        !event.changedTouches.length || !window.touchNavigate) return;
    const point = event.changedTouches[0], dx = point.clientX-from.x;
    if (Math.abs(dx)<54 || Math.abs(dx)<1.7*Math.abs(point.clientY-from.y)) return;
    const tabs = Array.from(from.screen.querySelectorAll('.tt-tabs a'));
    const index = tabs.findIndex(a=>a.hasAttribute('aria-current'));
    const direction = dx<0 ? 1 : -1;
    const next = tabs[index+direction];
    if (index<0 || !next) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    const target = next.hash;
    window.touchNavigate(target.slice(1)).then(()=>{
      const view = document.querySelector('main.home,main.catalog');
      if (location.hash===target && view && view.animate && !matchMedia('(prefers-reduced-motion: reduce)').matches)
        view.animate([{transform:'translateX('+direction*24+'px)',opacity:.75},{transform:'translateX(0)',opacity:1}],{duration:180,easing:'ease-out'});
    });
  }, {capture:true,passive:false});
})();
