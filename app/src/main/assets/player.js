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
  function bind() {
    const osd = root.querySelector('.player .osd');
    if (!osd) return;
    if (window.torsherBridge && !osd.querySelector('.tt-player-menu')) {
      const menu = document.createElement('button');
      menu.className='tt-player-menu';
      menu.type='button';
      menu.textContent='•••';
      menu.setAttribute('aria-label','Меню плеера');
      menu.onclick=event=>{
        event.stopPropagation();
        window.torsherBridge.postMessage(JSON.stringify({type:'touch.menu'}));
      };
      osd.append(menu);
    }
    const existing = osd.querySelector('.tt-transport');
    if (!osd.querySelector('button.timeline')) {
      if (existing) existing.remove();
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
          button.setAttribute('aria-label',paused?'Воспроизвести':'Пауза');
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
        button.setAttribute('aria-label',(forward?'Вперёд':'Назад')+' на 10 секунд');
        button.innerHTML = icon(forward?'<g transform="translate(34 0) scale(-1 1)">'+skip+'</g>':skip)+'<span>10</span>';
      }
      button.onclick = event => {
        event.stopPropagation();
        if (!osd.classList.contains('osd--visible')) return;
        for (const type of ['keydown','keyup']) {
          const e = new KeyboardEvent(type,{bubbles:true,cancelable:true});
          Object.defineProperty(e,'keyCode',{value:keyCode});
          window.dispatchEvent(e);
        }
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
