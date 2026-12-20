/* A suspended WebView may resume before its network is usable. Retry only
   the read-only profile list. Never cache session state or replay mutations. */
(() => {
  if (window !== window.top || window.touchResume) return;
  const original = window.fetch.bind(window);
  const pause = ms => new Promise(resolve=>setTimeout(resolve,ms));
  window.fetch = async (input, options) => {
    const method = options?.method || input?.method || 'GET';
    const signal = options?.signal || input?.signal;
    const url = new URL(input?.url || input,location.href);
    if (method !== 'GET' || url.origin !== location.origin ||
        url.pathname !== '/api/profiles' || signal?.aborted) return original(input,options);
    for (const delay of [350,1100]) {
      try {
        const response = await original(input,options);
        if (![502,503,504].includes(response.status)) return response;
      } catch (e) {
        if (signal?.aborted || e.name !== 'TypeError') throw e;
      }
      await pause(delay);
      if (signal?.aborted) throw signal.reason || new DOMException('Aborted','AbortError');
    }
    return original(input,options);
  };
  let resume = 0;
  window.touchResume = async () => {
    const current = ++resume;
    for (const delay of [300,900,1800]) {
      await pause(delay);
      if (resume !== current || document.hidden) return;
      const button = document.querySelector('main.profiles .profiles__choose .state button');
      if (button && /^(повторить|retry|try again)$/i.test(button.textContent.trim())) {
        button.click();
        return;
      }
    }
  };
  window.addEventListener('online',window.touchResume);
})();
