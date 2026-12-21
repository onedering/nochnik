/* A suspended WebView may resume before its network is usable. Keep retries
   inside the failed read so the router and the selected profile stay intact. */
(() => {
  if (window !== window.top || window.touchResume) return;
  const original = window.fetch.bind(window);
  const pause = ms => new Promise(resolve=>setTimeout(resolve,ms));
  const api = new URL('./api/', location.href).pathname;
  const reads = new Set(['profiles', 'guests/me', 'mine/items', 'mine/v1/continue',
    'mine/v1/section-counts', 'mine/v1/diary']);
  const sessionChanges = new Set(['auth/signin', 'auth/logout', 'guests/signin', 'guests/signout']);
  const transient = new Set([408, 500, 502, 503, 504]);
  const waits = [350,1100];
  let generation = 0, session = 0, failedProfile = false;
  window.fetch = async (input, options) => {
    const method = (options?.method || input?.method || 'GET').toUpperCase();
    const signal = options?.signal || input?.signal;
    const url = new URL(input?.url || input,location.href);
    if (url.origin !== location.origin || !url.pathname.startsWith(api) || signal?.aborted)
      return original(input,options);
    const path = url.pathname.slice(api.length);
    // Torsher 1.11 applies the saved subtitle when the key is absent. Request Off
    // on a new local playback, leaving explicit track changes and rooms alone.
    if (method === 'POST' && path === 'playback') {
      let payload;
      try {
        const body = options?.body ?? (input instanceof Request ? await input.clone().text() : null);
        if (typeof body === 'string') payload = JSON.parse(body);
      } catch (_) { /* Pass through streams and non-JSON requests. */ }
      if (payload && typeof payload === 'object' && !payload.room &&
          (payload.mediaFileId || payload.torrentId || payload.addonLaunchId) &&
          !('subtitle' in payload) && !('audioStream' in payload) && !payload.addonSessionId) {
        options = {...options, body: JSON.stringify({...payload, subtitle: null})};
      }
      return original(input, options);
    }
    const changesSession = method !== 'GET' &&
      (path === 'profiles' || path.startsWith('profiles/') || sessionChanges.has(path));
    if (path === 'profiles' || changesSession) {
      ++generation;
      if (changesSession) ++session;
      failedProfile = false;
    }
    if (method !== 'GET' || !reads.has(path)) return original(input, options);
    const ticket = generation, started = session;
    for (let attempt = 0; ; ++attempt) {
      let response, failure;
      try {
        response = await original(input,options);
        if (started !== session) throw new DOMException('Aborted','AbortError');
        if ([401,403,409].includes(response.status)) failedProfile = false;
        if (!transient.has(response.status)) return response;
      } catch (e) {
        if (signal?.aborted || e.name !== 'TypeError') throw e;
        failure = e;
      }
      if (attempt === waits.length) {
        if (path === 'profiles' && ticket === generation && !signal?.aborted) failedProfile = true;
        if (failure) throw failure;
        return response;
      }
      await pause(waits[attempt]);
      if (signal?.aborted || started !== session)
        throw signal?.reason || new DOMException('Aborted','AbortError');
    }
  };
  let resume = 0;
  window.touchResume = async () => {
    const current = ++resume;
    for (const delay of [300,900,1800]) {
      await pause(delay);
      if (resume !== current || document.hidden) return;
      if (!failedProfile) continue;
      const button = document.querySelector('main.profiles .profiles__choose .state button');
      if (button && !button.disabled && /^(повторить|retry|try again)$/i.test(button.textContent.trim())) {
        failedProfile = false;
        button.click();
        return;
      }
    }
  };
  window.addEventListener('online', () => {
    window.torsherBridge?.postMessage(JSON.stringify({type: 'network.online'}));
    void window.touchResume();
  });
})();
