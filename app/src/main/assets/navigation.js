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

  let generation = 0;
  window.touchNavigate = async path => {
    if (typeof path !== 'string' || !/^\/(?!\/)/.test(path)) return;
    const ticket = ++generation;
    if (document.activeElement) document.activeElement.blur();
    const router = getRouter();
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
    const finish = retries => {
      if (ticket !== generation) return;
      if (section && current()==='/mine') {
        const chip = root.querySelector('.mine__section[data-section="'+section+'"]');
        if (!chip && retries) return setTimeout(()=>finish(retries-1),100);
        if (chip) {
          if (chip.getAttribute('aria-pressed') !== 'true') chip.click();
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
      if (target === '/search' && current()==='/search') {
        const input = root.querySelector('.search input');
        if (input) input.focus();
      }
    };
    setTimeout(()=>finish(20), 30);
  };
  document.addEventListener('click',event=>{
    const a=event.target.closest('.tt-tabs a');
    if (a) {
      event.preventDefault();
      window.touchNavigate(a.hash.slice(1));
    }
  },true);
})();
