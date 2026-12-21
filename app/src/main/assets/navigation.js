/* Drive Torsher’s own Vue router so its guard, selected profile and KeepAlive state stay in sync. */
(() => {
  if (window.touchNavigate) return;
  const root = document.getElementById('app');
  const getRouter = () => {
    const app = root && root.__vue_app__;
    return app && app.config.globalProperties.$router;
  };
  window.touchViewer = () => {
    const icon = document.querySelector('.rail__avatar');
    if (!icon) return null;
    const label = icon.parentElement.querySelector('.rail__label');
    const rgb = getComputedStyle(icon).backgroundColor.match(/[0-9]+/g) || [];
    return {
      name: label ? label.textContent.trim() : '',
      color: '#' + rgb.slice(0,3).map(v=>Number(v).toString(16).padStart(2,'0')).join('')
    };
  };

  // The TV focus engine activates the search field on every tab entry.
  // Keep the keyboard closed until the user actually chooses the field.
  let editing;
  const search = 'main.search input[type="search"]';
  document.addEventListener('pointerdown', event => {
    editing = event.target.closest(search);
  },true);
  document.addEventListener('click', event => {
    if (event.target.matches(search)) {
      editing = event.target;
      editing.focus({preventScroll:true});
    }
  },true);
  document.addEventListener('focus',event=>{
    if (event.target.matches(search) && editing !== event.target) event.target.blur();
  },true);
  document.addEventListener('blur',event=>{
    if (editing === event.target) editing = null;
  },true);

  let generation = 0;
  window.touchCancel = () => { ++generation; };
  window.touchNavigate = async path => {
    if (typeof path !== 'string' || !/^\/(?!\/)/.test(path)) return;
    // Native taps are invisible to the TV client's inactivity detector.
    // Wake its listener before opening a page. No synthetic click on any control.
    window.dispatchEvent(new MouseEvent('mousedown', {cancelable:true}));
    if (window.touchStyle) window.touchStyle();
    const ticket = ++generation;
    if (window.touchDismiss) await window.touchDismiss();
    if (ticket !== generation) return;
    if (document.activeElement) document.activeElement.blur();
    if (document.querySelector('.tt-picker')) window.touchPick(false);
    const router = getRouter();
    // On a slow guard, a second press can leave the cached title active.
    // Retry through browser history only while the same screen remains.
    if (path === '/' && root.querySelector('main.title,main.search')) {
      const previous = location.hash;
      const source = root.querySelector('main.title,main.search');
      const stuck = () => ticket === generation && source.isConnected &&
        (location.hash === previous || location.hash === '#/');
      setTimeout(() => {
        if (!stuck()) return;
        if (location.hash !== '#/') location.replace('#/');
        setTimeout(() => {
          if (stuck() && location.hash === '#/') location.reload();
        },1800);
      },1400);
    }
    if (router) await router.isReady().catch(()=>{});
    if (ticket !== generation) return;
    const section = path === '/mine?section=continue' ? 'continue' :
      path === '/mine?section=watchlist' ? 'watchlist' : '';
    const target = path.split('?')[0];
    const current = () => router ? router.currentRoute.value.path : location.hash.slice(1).split('?')[0];
    try {
      if (!router) location.hash = path;
      else if (target.startsWith('/title/')) await router.push(path);
      else if (!section || current() !== '/mine') {
        const { path: dest, query } = router.resolve(path);
        await router.replace({path:dest,query,state:{forward:null}});
      }
    } catch (_) {
      if (ticket === generation) location.hash = path;
    }
    if (ticket !== generation) return;
    // A cached Mine screen can clear its query in a second router.replace.
    // Reconcile once if that replaced a more recent tab. Respect server gates.
    if (router && current() !== target && current()==='/mine' && !target.startsWith('/title/')) {
      await router.replace(path).catch(()=>{});
    }
    const finish = retries => {
      if (ticket !== generation) return;
      if (section && current()==='/mine') {
        const chip = root.querySelector('.mine__section[data-section="'+section+'"]');
        if (!chip && retries) return setTimeout(()=>finish(retries-1),100);
        if (chip) {
          if (chip.getAttribute('aria-pressed') !== 'true') {
            if (retries % 5 === 0 || !chip.dataset.ttPending) chip.click();
            chip.dataset.ttPending='1';
            if (retries) return setTimeout(()=>finish(retries-1),250);
          }
          delete chip.dataset.ttPending;
          chip.scrollIntoView({block:'nearest',inline:'center'});
        }
      }
      if (target === '/' && current()==='/') {
        const list = root.querySelector('.home__rows--native');
        if (list) {
          list.scrollTop = 0;
          list.dispatchEvent(new Event('scroll'));
        }
      }
    };
    setTimeout(()=>finish(60), 30);
  };
})();
