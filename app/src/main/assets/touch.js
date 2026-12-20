// Adapt TV-only rails without taking over native scrolling, input or the player.
(() => {
  if (window.__torsherTouch) return;
  window.__torsherTouch = true;
  const css = document.createElement('style');
  css.textContent = '[data-focusable],button {touch-action:manipulation;-webkit-tap-highlight-color:rgba(232,184,74,.22)} input,textarea {font-size:max(16px,1em)}';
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
    if (e.touches.length !== 1 || /^#\/title\/[^/]+\/play(?:[/?]|$)/.test(location.hash) ||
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
