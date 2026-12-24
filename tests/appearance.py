"""Run CHROME=/path/to/chromium python3 tests/appearance.py /path/to/server.css
Check the Torsher 1.12.0 showcase on a synthetic DOM, without a server or stream.
"""
import html
import os
from pathlib import Path
import re
import subprocess
import sys
from web_labels import localize
import tempfile

assets = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
server = re.sub(r'\[data-v-[a-z0-9]+\]|@font-face\{[^}]*\}', '', Path(sys.argv[1]).read_text())
base = '\n'.join([server, (assets/'mobile.css').read_text(), (assets/'pixel.css').read_text()])
light = (assets/'appearance.css').read_text()
shelf = localize((assets/'shelf.js').read_text())

fixture = """
<div id="app">
  <main class="title">
    <div class="title__shade"></div>
    <h1 class="title__name">Путешествие</h1>
    <p class="title__overview">Описание</p>
    <div class="facts"><dt class="facts__label">Страна</dt></div>
    <div class="title__actions"><button class="action title__primary">Смотреть</button></div>
  </main>
  <div class="search"><div class="search-field"><input class="field" value="Путь"></div></div>
  <button class="source"><span class="source__tag">Последний просмотр</span></button>
  <div class="options"><div class="options__panel">
    <button class="options__row" aria-pressed="true">Избранное</button>
  </div></div>
  <aside class="tt-picker"><select class="tt-select"><option>Жанр</option></select></aside>
</div>
"""
test = r"""
window.fetch = async () => ({ok:true, json: async () => ({items:[{id:'42', title:'Фильм', year:2020}]})});
window.touchShelf(document.querySelector('.tt-picker'));
window.onload = () => {
  const root = document.documentElement, app = document.querySelector('#app'), errors = [];
  const check = (ok, message) => { if (!ok) errors.push(message) };
  const style = selector => getComputedStyle(document.querySelector(selector));
  const snapshot = () => [...document.querySelectorAll('html,body,#app *')].map(node => {
    const s = getComputedStyle(node);
    return [s.background, s.color, s.colorScheme, s.filter].join('|');
  }).join(';');
  const luminance = rgb => rgb.match(/\d+/g).slice(0, 3).reduce((sum, n, i) => {
    const v = n / 255;
    return sum + [0.2126,0.7152,0.0722][i] * (v <= .04045 ? v/12.92 : ((v+.055)/1.055)**2.4);
  }, 0);
  const contrast = (text, bg=text) => {
    const a = luminance(style(text).color), b = luminance(style(bg).backgroundColor);
    check((Math.max(a,b)+.05)/(Math.min(a,b)+.05) >= 4.5, 'contrast ' + text);
  };
  const toggle = value => root.classList.toggle('tt-light', value);
  const initial = snapshot();
  document.querySelector('#theme').media = 'all';
  check(snapshot() === initial && luminance(style('body').backgroundColor) === 0, 'dark default');
  toggle(true);
  check(luminance(style('body').backgroundColor) > .9, 'light page');
  check(style('.title__shade').backgroundImage.includes('255, 255, 255'), 'light gradient');
  check(style('.tt-picker').colorScheme === 'light', 'picker controls');
  for (const name of ['.title__name', '.title__overview', '.facts__label']) contrast(name, 'body');
  for (const name of ['.field', '.title__primary', '.tt-select', '.source']) contrast(name);
  contrast('.options__row', '.options__panel');
  for (const name of ['.tt-shelf h2', '.tt-name', '.tt-year']) contrast(name, '.tt-picker');
  contrast('.source__tag', '.source');
  document.querySelector('.source').focus();
  contrast('.source__tag', '.source');
  document.querySelector('.source').blur();
  toggle(false);
  check(snapshot() === initial && document.querySelector('.field').value === 'Путь', 'dark restored');
  app.innerHTML = '<main class="player"><div class="sources__shade"></div><video class="player__video"></video>' +
    '<div class="osd"><button class="action osd__button">Звук</button></div>' +
    '<div class="panel"><div class="panel__body"><button class="panel-row">Субтитры</button></div></div></main>';
  for (const native of [false, true]) {
    root.classList.toggle('native-video', native);
    const player = snapshot();
    toggle(true);
    check(snapshot() === player, 'player changed, native=' + native);
    if (native) for (const selector of ['html','body','.player']) {
      check(style(selector).backgroundColor === 'rgba(0, 0, 0, 0)', 'opaque ' + selector);
    }
    toggle(false);
  }
  document.title = JSON.stringify(errors);
};
"""

with tempfile.TemporaryDirectory() as work:
    page = Path(work) / 'appearance.html'
    page.write_text(f'<!doctype html><meta charset="utf-8"><title>INCOMPLETE</title><style>{base}</style>'
                    f'<style id="theme" media="not all">{light}</style>{fixture}<script>{shelf}\n{test}</script>')
    for size in ['412,855', '923,344', '800,1212', '1280,732', '1440,900']:
        command = [os.environ['CHROME'], '--disable-dev-shm-usage', '--disable-gpu',
                   '--disable-background-networking', '--host-resolver-rules=MAP * ~NOTFOUND',
                   f'--user-data-dir={work}/profile', f'--window-size={size}', '--dump-dom', page.as_uri()]
        dom = subprocess.check_output(command, stderr=subprocess.DEVNULL, timeout=15, text=True)
        result = html.unescape(re.search(r'<title>(.*?)</title>', dom)[1])
        print(size, result, flush=True)
        if result != '[]':
            raise SystemExit(1)
