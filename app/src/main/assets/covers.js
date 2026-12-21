/* Torsher Touch: let WebView own the HTTP cache, its validators and expiry.
   Pre-decode nearby artwork in the renderer's memory, never persist a second
   copy of images, profile identifiers, signed URLs or session cookies. */
(() => {
  if (window !== window.top || window.__ttCovers || !/^https?:$/.test(location.protocol)) return;
  window.__ttCovers = true;
  const selector = [
    '.poster-card__image', '.top-card__image', '.continue-card__image',
    '.episode-card__image', '.episode-row__image', '.episode-list__poster',
    '.file-card__image', '.album-card__image', '.file__image', '.new-episode__image',
    '.release-card__image', '.schedule-card__image', '.person-card__photo',
    '.backdrop__image', '.title__backdrop', '.sources__poster', '.title__logo',
    '.hero__logo', '.tt-art', '.tt-poster', '.tt-shelf img',
  ].join(',');
  function eligible(img) {
    if (!(img instanceof HTMLImageElement) || !img.matches(selector) ||
        !img.getAttribute('src') || img.srcset) return false;
    try {
      const url = new URL(img.src);
      return url.origin === location.origin && url.protocol === location.protocol &&
        !url.username && !url.password;
    } catch (_) { return false; }
  }

  const state = new WeakMap();
  const retries = new Set();
  const warm = new Set();
  let active = 0, timer = 0;
  function pump() {
    // At most two decode promises and 12 pending thumbnails, with no detached
    // image nodes retained after the work finishes.
    while (active < 2 && warm.size) {
      const img = warm.values().next().value;
      warm.delete(img);
      if (!img.isConnected || !img.naturalWidth || !eligible(img)) continue;
      active++;
      const done = () => { active--; pump(); };
      img.decode().then(done, done);
    }
  }
  function prepare(img) {
    if (!img.isConnected || !eligible(img)) return;
    img.loading = 'eager';
    if (!img.complete || !img.naturalWidth || !img.decode || warm.size >= 12 ||
        img.naturalWidth * img.naturalHeight > 800000) return;
    warm.add(img);
    pump();
  }
  const visible = new WeakSet();
  const observer = typeof IntersectionObserver === 'function' ?
    new IntersectionObserver(entries => {
      for (const entry of entries) {
        const img = entry.target;
        if (entry.isIntersecting) {
          visible.add(img);
          prepare(img);
        } else {
          visible.delete(img);
          warm.delete(img);
        }
      }
    }, {rootMargin:'260px 130px'}) : null;

  function watch(img) {
    if (!eligible(img)) return;
    img.decoding = 'async';
    // The title grid can mount an entire collection. Keep nearby images eager via prepare().
    if (observer && !img.hasAttribute('loading') && img.closest(
        '.title [data-block="similar"], .title [data-block="franchise"]')) {
      img.loading = 'lazy';
    }
    const deferred = state.get(img);
    if (deferred && deferred.deferred && deferred.url === img.src) {
      deferred.deferred = false;
      img.src = deferred.url;
    }
    if (observer) {
      observer.observe(img);
    }
  }
  function scan(node, add) {
    if (node.nodeType !== 1) return;
    const run = img => {
      if (add) watch(img);
      else {
        if (observer) observer.unobserve(img);
        visible.delete(img);
        warm.delete(img);
      }
    };
    if (node.tagName === 'IMG') run(node);
    else node.querySelectorAll('img').forEach(run);
  }
  new MutationObserver(records => {
    for (const rec of records) {
      if (rec.type === 'attributes') {
        if (rec.target.tagName === 'IMG') watch(rec.target);
      } else {
        for (const node of rec.removedNodes) scan(node, false);
        for (const node of rec.addedNodes) scan(node, true);
      }
    }
  }).observe(document, {subtree:true, childList:true, attributes:true, attributeFilter:['src']});
  document.querySelectorAll('img').forEach(watch);

  // Retry only transient-looking image failures. Vue normally removes the img
  // immediately on error. Let its own fallback run after two attempts.
  function retryNext() {
    timer = 0;
    let next = Infinity;
    const now = Date.now();
    for (const img of retries) {
      const attempt = state.get(img);
      if (!attempt || attempt.url !== img.src || !eligible(img) || img.naturalWidth) {
        retries.delete(img);
        continue;
      }
      if (attempt.at > now) { next = Math.min(next, attempt.at - now); continue; }
      retries.delete(img);
      if (!img.isConnected) { attempt.deferred = true; continue; }
      // Preserve the exact URL, cache policy and same-origin session.
      img.src = attempt.url;
      next = 250;
      break;
    }
    if (retries.size) timer = setTimeout(retryNext, next);
  }
  document.addEventListener('error', event => {
    const img = event.target;
    if (!eligible(img) || !img.isConnected) return;
    let attempt = state.get(img);
    if (!attempt || attempt.url !== img.src) {
      attempt = {url:img.src, count:0};
      state.set(img, attempt);
    }
    if (attempt.count >= 2 || retries.size >= 16) return;
    event.stopImmediatePropagation();
    if (retries.has(img)) return;
    attempt.at = Date.now() + (attempt.count++ ? 2400 : 650);
    retries.add(img);
    if (!timer) retryNext();
  }, true);
  document.addEventListener('load', event => {
    const img = event.target;
    if (!(img instanceof HTMLImageElement)) return;
    retries.delete(img);
    state.delete(img);
    if (visible.has(img)) prepare(img);
  }, true);
})();
