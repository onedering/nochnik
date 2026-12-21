"""Run CHROME=/path/to/chromium python3 tests/recovery.py. All requests are mocked."""
import os
from pathlib import Path
import subprocess
import tempfile

assets = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
fixture = """
<!doctype html><title>INCOMPLETE</title>
<main class="profiles"><div class="profiles__choose">
<div class="state"><button>Повторить</button></div></div></main>
<script>
let replies = [], calls = 0, clicks = 0;
const messages = [];
window.torsherBridge = {postMessage: value => messages.push(JSON.parse(value).type)};
document.querySelector('button').onclick = () => ++clicks;
let sent;
window.fetch = async (input, options) => {
  sent = options?.body;
  ++calls;
  const item = replies.shift();
  if (item === 'offline') throw TypeError('offline');
  const status = typeof item === 'number' ? item : 200;
  return {status,ok:status===200,json:async()=>item};
};
</script>
"""
test = """
(async () => {
  const check = (v, msg) => {if (!v) throw Error(msg)};
  const grid = document.createElement('section');
  grid.className = 'title';
  grid.innerHTML = '<div data-block="similar"><img class="poster-card__image" src="https://media.invalid/example.jpg"></div>' +
    '<div data-block="franchise"><img loading="eager" class="poster-card__image" src="https://media.invalid/collection.jpg"></div>' +
    '<img class="title__backdrop" src="https://media.invalid/hero.jpg">';
  document.body.append(grid);
  await Promise.resolve();
  const [tile, eager, hero] = grid.querySelectorAll('img');
  check(tile.loading === 'lazy' && eager.loading === 'eager' && !hero.hasAttribute('loading'), 'grid image priority');
  grid.remove();
  const request = async (path, queue, options) => {
    calls = 0;
    replies = queue;
    return (await fetch(path,options)).status;
  };
  const profile = './api/profiles';
  const play = async extra => {
    const body = JSON.stringify({title:{id:'tmdb:movie:1'},mediaFileId:'local',...extra});
    await fetch('./api/playback',{method:'POST',body});
    return JSON.parse(sent);
  };
  check((await play({})).subtitle === null, 'library starts with subtitles off');
  check((await play({})).subtitle === null, 'second launch');
  check((await play({mediaFileId:undefined,torrentId:'torrent',fileIndex:1})).subtitle === null,'torrent');
  check((await play({subtitle:'s2'})).subtitle === 's2', 'explicit subtitle');
  check(!('subtitle' in await play({room:{}})), 'shared playback');
  check(!('subtitle' in await play({audioStream:1})), 'audio change');
  check(!('subtitle' in await play({mediaFileId:undefined,addonSessionId:'existing'})), 'restart');
  const raw = JSON.stringify({mediaFileId:'local'});
  await fetch('https://example.invalid/api/playback',{method:'POST',body:raw});
  check(sent === raw,'foreign playback');
  check(await request(profile,['offline',502,200]) === 200 && calls === 3,'network recovery');
  const guest = './api/guests/me';
  check(await request(guest,['offline',503,200]) === 200 && calls === 3,'guest recovery');
  check(await request(guest,[401]) === 401 && calls === 1,'expired guest session');
  replies = [503,200];
  calls = 0;
  const guestRead = fetch(guest).catch(error=>error.name);
  await fetch('./api/guests/signout',{method:'POST'});
  check(await guestRead === 'AbortError' && calls === 2,'pending guest read after signout');
  check(await request('./api/mine/items?offset=10',[503,200]) === 200 && calls === 2,'mine');
  for (const status of [401,403,409]) {
    check(await request(profile,[status]) === status && calls === 1,'session');
  }
  await touchResume();
  check(clicks === 0,'retry after auth failure');
  await request(profile,[503],{method:'POST'});
  check(calls === 1,'mutation replay');
  await request('https://example.invalid/api/profiles',[503]);
  check(calls === 1,'foreign request');
  const owner = new AbortController();
  const interrupted = request(profile,[503],{signal:owner.signal});
  setTimeout(()=>owner.abort(),50);
  check(await interrupted.catch(e=>e.name)==='AbortError' && calls===1,'cancel');
  check(await request(profile,[503,503,503]) === 503 && calls === 3,'retry limit');
  window.dispatchEvent(new Event('online'));
  await Promise.all([touchResume(),touchResume()]);
  await touchResume();
  check(clicks === 1 && messages.join() === 'network.online','duplicate picker click or missing online event');
  const active = {selected:true,currentId:'a'};
  const counts = {profileId:'a',counts:{watched:5}};
  replies = [active,counts,403];
  check((await touchStats()).watched === undefined,'stale stats after logout');
  replies = [active,503,counts,{profileId:'a',entries:[]}];
  check((await touchStats()).watched === 5,'counts retry');
  replies = [{selected:false}];
  check((await touchStats()).watched === undefined,'profile deselected');
  document.title = 'PASS';
})().catch(error=>document.title=String(error));
"""
with tempfile.TemporaryDirectory() as work:
    page = Path(work) / 'fixture.html'
    script = '\n'.join((assets/name).read_text() for name in ['recovery.js','stats.js'])
    # Give the cover observer a synthetic same-origin URL. Chromium blocks all host lookups.
    script += '\n((location) => {\n' + (assets/'covers.js').read_text() + '\n})(new URL("https://media.invalid/"));'
    page.write_text(fixture + '<script>' + script + test + '</script>')
    html = subprocess.check_output([
        os.environ['CHROME'], '--disable-dev-shm-usage', '--disable-gpu',
        '--disable-background-networking', '--host-resolver-rules=MAP * ~NOTFOUND',
        '--user-data-dir=' + work + '/profile', '--virtual-time-budget=20000',
        '--dump-dom', page.as_uri()
    ], text=True, timeout=20)
    assert '<title>PASS</title>' in html, html.split('</title>')[0]
    print('Profile and mine recovery passed')
