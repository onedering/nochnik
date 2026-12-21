// Use Torsher's media commands, including its seek coalescing and room rules.
(() => {
  if (window.ttPlayer) return;
  window.ttPlayer = true;
  const root = document.querySelector('#app');
  if (!root) return;
  const skip = '<path d="M10 10H3V3M3 10a14 14 0 1 1-1 12" fill="none" stroke="currentColor" stroke-width="2.7" stroke-linecap="round" stroke-linejoin="round"/>';
  const pause = '<path d="M8 5h6v24H8zm12 0h6v24h-6z"/>';
  const play = '<path d="M7 3v28l23-14z"/>';
  const icon = path => '<svg aria-hidden="true" viewBox="-1 -1 36 36" fill="currentColor">'+path+'</svg>';
  function mediaKey(keyCode) {
    for (const type of ['keydown','keyup']) {
      const e = new KeyboardEvent(type,{bubbles:true,cancelable:true});
      Object.defineProperty(e,'keyCode',{value:keyCode});
      window.dispatchEvent(e);
    }
  }
  const players = new WeakSet();
  const overlays = '.panel, .side-panel, .options, .player__sources, .player__room-status, [role="dialog"]';
  const blocked = () => Array.from(root.querySelectorAll(overlays)).some(el => el.getClientRects().length);
  const onControl = target => target.closest('button,a,input,select,textarea,[role="button"],[role="slider"],[data-focusable]');
  const stopBubble = event => event.stopPropagation();
  window.ttPlayerCanAdjust = (x,y) => {
    const target = document.elementFromPoint(x,y);
    const player = target?.closest('.player');
    return !!player?.querySelector('.osd button.timeline') && !blocked() && !onControl(target)
      && !target.closest('.osd__buttons,.timeline,.tt-transport');
  };
  function bindGestures(player) {
    if (players.has(player)) return;
    players.add(player);
    let tap = null, pointer = 0;
    const clear = () => { if (tap) clearTimeout(tap.timer); tap = null; };
    // The WebView synthesizes a mouse move before a touch click. Let only the
    // completed tap reveal controls. Preserve pointer navigation with a mouse.
    player.addEventListener('mousemove', event => {
      if (event.sourceCapabilities?.firesTouchEvents && !onControl(event.target) && !blocked())
        event.stopImmediatePropagation();
    }, true);
    player.addEventListener('pointercancel', clear);
    player.addEventListener('click', event => {
      const osd = player.querySelector('.osd');
      // Vue closes the panel synchronously. Keep this same click from reaching
      // PlayerPage.onPointer after it has already cleared its panel state.
      const panel = event.target.closest(overlays);
      if (panel && player.contains(panel)) {
        clear();
        panel.addEventListener('click', stopBubble);
        return;
      }
      if (!osd?.querySelector('button.timeline') || onControl(event.target)) {
        clear();
        return;
      }
      event.stopImmediatePropagation();
      event.preventDefault();
      if (blocked()) { clear(); return; }
      const bounds = player.getBoundingClientRect();
      const fraction = (event.clientX - bounds.left) / Math.max(1,bounds.width);
      const side = fraction < 0.4 ? -1 : fraction > 0.6 ? 1 : 0;
      const visible = osd.classList.contains('osd--visible');
      const active = () => osd.isConnected && !document.hidden && !blocked() &&
        osd.querySelector('button.timeline') && root.querySelector('.player .osd') === osd;
      const toggleControls = () => {
        clear();
        if (!active() || visible !== osd.classList.contains('osd--visible')) return;
        // Torsher binds Back to hide only while the live OSD is visible.
        if (visible) mediaKey(461);
        else player.dispatchEvent(new MouseEvent('mousemove',{bubbles:true,screenX:++pointer}));
      };
      if (side && tap?.side === side && tap.osd === osd &&
          Math.hypot(event.clientX-tap.x,event.clientY-tap.y) < 96) {
        clear();
        if (active()) mediaKey(side < 0 ? 227 : 228);
        return;
      }
      clear();
      if (!side) return toggleControls();
      tap = {side, osd, x:event.clientX, y:event.clientY, timer:setTimeout(toggleControls,280)};
    },true);
  }
  function bind() {
    const osd = root.querySelector('.player .osd');
    if (!osd) return;
    bindGestures(osd.closest('.player'));
    if (window.torsherBridge && !osd.querySelector('.tt-player-menu')) {
      const menu = document.createElement('button');
      menu.className='tt-player-menu';
      menu.type='button';
      menu.textContent='•••';
      menu.setAttribute('aria-label',ttText.touch_menu);
      menu.onclick=event=>{
        event.stopPropagation();
        window.torsherBridge.postMessage(JSON.stringify({type:'touch.menu'}));
      };
      osd.append(menu);
    }
    const existing = osd.querySelector('.tt-transport');
    if (!osd.querySelector('button.timeline')) {
      if (existing) { existing.dispose?.(); existing.remove(); }
      return;
    }
    if (existing) return;
    const group = document.createElement('div');
    group.className = 'tt-transport';
    const video = root.querySelector('.player__video');
    for (const keyCode of [227,179,228]) {
      const button = document.createElement('button');
      button.type = 'button';
      if (keyCode === 179) {
        const update = () => {
          const paused = video && video.paused;
          button.setAttribute('aria-label',paused?ttText.web_play:ttText.web_pause);
          button.innerHTML = icon(paused?play:pause);
        };
        update();
        if (video) {
          video.addEventListener('play',update);
          video.addEventListener('pause',update);
          group.dispose = () => {
            video.removeEventListener('play',update);
            video.removeEventListener('pause',update);
          };
        }
      } else {
        const forward = keyCode===228;
        button.setAttribute('aria-label',forward?ttText.web_forward:ttText.web_backward);
        button.innerHTML = icon(forward?'<g transform="translate(34 0) scale(-1 1)">'+skip+'</g>':skip)+'<span>10</span>';
      }
      button.onclick = event => {
        event.stopPropagation();
        if (!osd.classList.contains('osd--visible')) return;
        mediaKey(keyCode);
      };
      group.append(button);
    }
    osd.append(group);
  }
  let previous;
  const sync = () => {
    if (previous && !previous.isConnected) { previous.dispose?.(); previous=null; }
    bind();
    previous = root.querySelector('.tt-transport');
  };
  new MutationObserver(sync).observe(root,{childList:true,subtree:true});
  sync();
})();
