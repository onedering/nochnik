// Adapt TV-only rails without taking over native scrolling, input or the player.
(() => {
  const styles = "/*MOBILE_CSS*/";
  window.touchStyle = () => {
    if (document.getElementById('tt-mobile-style')) return;
    const css = document.createElement('style');
    css.id = 'tt-mobile-style';
    css.textContent = styles;
    document.head.append(css);
  };
  window.touchStyle();
  if (window.__torsherTouch) return;
  window.__torsherTouch = true;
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

  const isTrailerPath = path => {
    if (!path.startsWith('/title/')) return false;
    try {
      const id = /^tmdb:(?:movie|tv):([1-9]\d{0,9})$/.exec(decodeURIComponent(path.slice(7)));
      return id && Number(id[1]) <= 2147483647;
    } catch { return false; }
  };
  // covers.js can retry the same image. Leave it mounted until it loads.
  const updateBackdrop = img => {
    if (img instanceof HTMLImageElement && img.classList.contains('title__backdrop'))
      img.classList.toggle('tt-loaded', img.complete && img.naturalWidth > 0);
  };
  // Element load stops at document. Catch errors ahead of covers.js retries.
  document.addEventListener('load', event => updateBackdrop(event.target), true);
  window.addEventListener('error', event => updateBackdrop(event.target), true);

  let trailer;
  const syncTrailer = () => {
    const title = root.querySelector('main.title');
    if (title) updateBackdrop(title.querySelector('.title__backdrop'));
    const head = title?.querySelector('.title__stack:not([aria-hidden="true"]) > .title__head');
    const path = location.hash.slice(1).split('?')[0];
    if (head && trailer?.path === path && trailer.link.parentNode === head) return;
    trailer?.link.remove();
    trailer = null;
    if (!head || !isTrailerPath(path)) return;

    // Let WebView distinguish taps from scrolling and deliver the user gesture
    // to Android. The app resolves the title from its own current route.
    const link = document.createElement('a');
    link.className = 'tt-trailer';
    link.href = 'torsher-touch://trailer';
    link.setAttribute('aria-label',ttText.web_watch_trailer);
    const label = document.createElement('span');
    label.textContent = ttText.web_trailer;
    link.append(label);
    // Keep Enter on this link out of the TV focus engine's current action.
    for (const type of ['keydown','keyup']) {
      link.addEventListener(type, event => {
        if (event.key === 'Enter') event.stopPropagation();
      });
    }
    link.onclick = event => {
      if (!event.isTrusted || !link.isConnected || !window.touchAtRoot(path))
        event.preventDefault();
    };
    head.prepend(link);
    trailer = {path,link};
  };
  const sync = () => {
    syncTrailer();
    const home = document.querySelector('#app main.home, #app main.catalog');
    if (!home) return;
    let tabs = home.querySelector('.tt-tabs');
    if (!tabs) {
      tabs = document.createElement('nav');
      tabs.className = 'tt-tabs';
      tabs.setAttribute('aria-label',ttText.web_sections);
      for (const [path,name] of [['/',ttText.touch_home],['/movies',ttText.nav_movies],['/series',ttText.nav_series],['/library',ttText.nav_library],['/catalog',ttText.nav_catalog]]) {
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
          open.textContent = ttText.web_title;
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
