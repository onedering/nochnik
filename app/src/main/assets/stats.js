/* Only keep aggregates in memory. Torsher records diary runtimes, not wall-clock playback. */
(() => {
  let cache, pending;
  window.touchStats = async () => {
    if (pending) pending.abort();
    const owner = pending = new AbortController();
    const timeout = setTimeout(() => owner.abort(), 6500);
    async function read(path, query = {}) {
      const url = new URL('./api/' + path, location.href);
      url.search = new URLSearchParams(query).toString();
      const response = await fetch(url, {
        signal: owner.signal, credentials: 'same-origin', cache: 'no-store', mode: 'same-origin'
      });
      if (!response.ok) throw Object.assign(Error('stats unavailable'), {status: response.status});
      return response.json();
    }
    try {
      const profiles = await read('profiles');
      const id = profiles.selected && profiles.currentId;
      if (!id || (cache && cache.id !== id)) cache = null;
      if (!id) return {};
      if (cache && cache.id === id && cache.until > Date.now()) return cache.value;
      const lang = (document.documentElement.lang || 'ru').replace('_', '-');
      const query = {expectedProfileId: id, language: lang === 'ru' ? 'ru-RU' : lang};
      const value = {};
      const counts = await read('mine/v1/section-counts', query);
      if (counts.profileId !== id) { cache = null; return {}; }
      for (const field of ['watched', 'watchlist']) {
        const n = counts.counts && counts.counts[field];
        if (Number.isSafeInteger(n) && n >= 0) value[field] = n;
      }
      let minutes = 0, missing = false, cursor;
      const seen = new Set();
      // Cap profile-open traffic. A truncated diary must never look like an exact total.
      for (let i = 0; i < 30; i++) {
        const page = await read('mine/v1/diary', {
          ...query, limit: 40, ...(cursor ? {cursor, direction:'older'} : {})
        }).catch(error => {
          if ([401,403,409].includes(error.status)) throw error;
          return null;
        });
        if (!page) return value;
        if (page.profileId !== id || !Array.isArray(page.entries)) { cache = null; return {}; }
        for (const entry of page.entries) {
          if (entry.id && seen.has(entry.id)) continue;
          if (entry.id) seen.add(entry.id);
          const n = entry.metadata && entry.metadata.runtimeMinutes;
          if (Number.isFinite(n) && n > 0) minutes += n;
          else missing = true;
        }
        if (!page.olderCursor) break;
        if (page.olderCursor === cursor || i === 29) { missing = true; break; }
        cursor = page.olderCursor;
      }
      if (minutes > 0) {
        value.minutes = Math.round(minutes);
        value.partial = missing;
      }
      if (!owner.signal.aborted) cache = {id, value, until: Date.now() + 30000};
      return value;
    } catch (error) {
      if ([401,403,409].includes(error.status)) cache = null;
      return {};
    } finally {
      clearTimeout(timeout);
      if (pending === owner) pending = null;
    }
  };
})();
