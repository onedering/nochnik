(() => {
  if (window.touchDismiss) return;
  const root = document.querySelector('#app');
  const icons = {
    watchlist:'M6 4Q6 3 7 3H17Q18 3 18 4V21L12 17L6 21Z',
    favorite:'M12 21L4 13C-3 6 6 0 12 7C18 0 27 6 20 13Z',
    rate:'M12 2L15 9L22 10L17 15L18 22L12 18L6 22L7 15L2 10L9 9Z',
    collections:'M3 5H10L12 8H21V20H3ZM12 11V17M9 14H15',
    dropped:'M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M6 6L18 18',
    watched:'M2 12Q12 -3 22 12Q12 27 2 12ZM15 12A3 3 0 1 1 9 12A3 3 0 1 1 15 12',
    logWatch:'M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M12 8V16M8 12H16',
    titleNote:'M4 4H20V15L15 20H4ZM14 20V14H20M8 8H16M8 11H13',
    openTitle:'M4 4H20V20H4ZM10 8L16 12L10 16Z'
  };
  window.touchDismiss = async () => {
    // Rating and collection submenus return to the title menu first.
    for (let n=0;n<2;n++) {
      const scrim = root.querySelector('.options__scrim');
      if (!scrim) break;
      scrim.click();
      await Promise.resolve();
    }
  };
  // Vue replaces the panel when opening a submenu. Animate only the first entry.
  let current = null;
  function decorate() {
    const panel = root.querySelector('.options__panel');
    if (!panel) {
      current = null;
      return;
    }
    if (panel !== current) {
      panel.parentElement.classList.toggle('tt-enter', !current);
      current = panel;
    }
    if (!panel.querySelector('.tt-close')) {
      const close = document.createElement('button');
      close.type='button';
      close.className='tt-close';
      close.setAttribute('aria-label',ttText.extras_close);
      close.textContent='×';
      close.onclick=()=>panel.parentElement.querySelector('.options__scrim')?.click();
      panel.append(close);
    }
    for (const row of panel.querySelectorAll('.options__row[data-option]')) {
      const id=row.dataset.option;
      if (!Object.prototype.hasOwnProperty.call(icons,id) || row.querySelector('.tt-mark')) continue;
      const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
      svg.setAttribute('viewBox','0 0 24 24');
      svg.setAttribute('class','tt-mark');
      svg.setAttribute('aria-hidden','true');
      const path=document.createElementNS(svg.namespaceURI,'path');
      path.setAttribute('d',icons[id]);
      svg.append(path);
      row.prepend(svg);
    }
  }
  new MutationObserver(decorate).observe(root,{childList:true,subtree:true});
  decorate();
})();
