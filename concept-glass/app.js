(async function () {
  const BY = window.BY, $ = s => document.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v)), mix = (a, b, k) => a + (b - a) * k, sleep = ms => new Promise(r => setTimeout(r, ms));
  const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const mmss = s => { s = Math.max(0, s | 0); const h = s / 3600 | 0, m = s / 60 % 60 | 0; return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s % 60).padStart(2, '0'); };
  const icon = n => `<svg><use href="#i-${n}"/></svg>`, setIcon = (el, n) => el.querySelector('use').setAttribute('href', '#i-' + n);
  const calm = matchMedia('(prefers-reduced-motion: reduce)').matches, root = document.documentElement, screen_ = $('#screen');
  const buzz = ms => { try { navigator.userActivation?.hasBeenActive && navigator.vibrate?.(ms); } catch (e) {} };
  const tried = k => document.querySelector(`[data-t="${k}"]`)?.classList.add('did');
  await Promise.race([Promise.all(['800 80px Inter', '600 34px Inter'].map(f => document.fonts.load(f).catch(() => {}))), sleep(1800)]);

  /* ---------- library ---------- */
  const albums = BY.albums, kept = BY.keep.get(); let lists = BY.playlists;
  albums.forEach(a => { a.tracks.forEach((t, i) => { t.dur = BY.trackSeconds(t); t.id = a.id + '-' + i; }); const c = BY.cover(a); BY.paletteOf(a, c); a.url = c.toDataURL('image/jpeg', .9); });
  const itemsOf = a => a.tracks.map(track => ({ album: a, track })), isSp = a => a.kind === 'spotify', own = () => albums.filter(a => a.own);
  const seen = a => a.own || st.samples, vis = () => albums.filter(seen), listItems = l => l.items.filter(i => seen(i.album));
  const dressList = l => { l.canvas = BY.listArt(l); l.url = l.canvas.toDataURL('image/jpeg', .9); BY.paletteOf(l, l.canvas); return l; };
  // quality is per song for imported files, per album for the samples
  const specs = it => (it.track.fmt ? { ...it.track, kind: 'file' } : it.album);

  /* ---------- state ---------- */
  const st = { q: itemsOf(albums[0]), qi: 1, from: albums[0].title, playing: false, ready: false, pos: 0, tilt: [.2, .3], repeat: 0, shuffle: false, k: 0, kTo: 0, kv: 0, page: 'home', stack: null, seg: 0, out: 'usb', bass: 0, treble: 0, query: '', genre: '',
    look: ['light', 'dark'].includes(kept.look) ? kept.look : 'auto', samples: kept.samples !== false, cd: kept.cd === true, disc: +(kept.cd === true), spin: 0, rpm: 0, kick: 0, jolt: 0, jv: 0, fr: 0, glide: 0, dir: 0, off: 0, big: 1, pull: 1 };
  const cur = () => st.q[st.qi]; let deck = null;
  const show = { album: null, x: 0, other: null, bo: 1, drag: false };                 // the cover on screen, and the one arriving or leaving beside it
  const save = () => BY.keep.set({ look: st.look, cd: st.cd, samples: st.samples, glass: { ...BY.glass.P }, lists: lists.map(l => ({ title: l.title, star: l.star, colors: l.colors, sample: l.sample, ids: l.items.map(i => i.track.id) })) });

  /* ---------- light and dark ---------- */
  const mq = matchMedia('(prefers-color-scheme: dark)'), dark = () => st.look === 'dark' || (st.look === 'auto' && (root.dataset.theme ? root.dataset.theme === 'dark' : mq.matches)); let wasDark = null;
  function relook() { const d = dark(); root.style.colorScheme = d ? 'dark' : 'light'; if (wasDark !== null && wasDark !== d) { stills(); if (st.stack) hero(st.stack); } wasDark = d; barTone(); }
  mq.addEventListener('change', relook); new MutationObserver(relook).observe(root, { attributes: true, attributeFilter: ['data-theme'] });
  const rgbX = document.createElement('canvas').getContext('2d', { willReadFrequently: true }), rgbC = {}, rgb = c => rgbC[c] || (rgbX.fillStyle = c, rgbX.fillRect(0, 0, 1, 1), rgbC[c] = [...rgbX.getImageData(0, 0, 1, 1).data].slice(0, 3).map(v => v / 255));
  const washOf = a => { const c = document.createElement('canvas'); c.width = c.height = 64; const x = c.getContext('2d'); x.fillStyle = a.wash[1]; x.fillRect(0, 0, 64, 64); [[6, 10, a.wash[0]], [60, 26, a.wash[2]], [20, 62, a.wash[0]]].forEach(([p, q, col]) => { const g = x.createRadialGradient(p, q, 0, p, q, 44); g.addColorStop(0, col); g.addColorStop(1, 'transparent'); x.fillStyle = g; x.fillRect(0, 0, 64, 64); }); return c; };

  /* ---------- the now playing bar: the cover fills its left end and melts into the rest ---------- */
  const bar = { key: '' }, smooth = q => q * q * (3 - 2 * q);
  function barMask(W, whole) {      // thinner at the rim, so the glass still bends what is behind it
    const w = W >> 1, c = document.createElement('canvas'); c.width = w; c.height = 30; const x = c.getContext('2d'), m = x.createImageData(w, 30);
    for (let y = 0; y < 30; y++) for (let i = 0; i < w; i++) { const X = i * 2 + 1, q = whole ? 1 - smooth(clamp((X - 36) / 60)) : 0, rim = 28 - Math.hypot(Math.max(0, Math.abs(X - W / 2) - W / 2 + 30), y * 2 - 29); m.data[(y * w + i) * 4 + 3] = 255 * mix(mix(.4, .86, q), mix(.9, 1, q), smooth(clamp(rim / 10))); }
    x.putImageData(m, 0, 0); return c;
  }
  async function barTone() {
    const el = $('#mini'), a = cur().album, d = dark(), sp = isSp(a), W = el.offsetWidth, whole = !sp && !st.cd, key = [a.url.slice(-60), d, W, whole].join(); if (!lab || !W || key === bar.key) return; bar.key = key;
    let src; try { src = sp ? washOf(a) : await BY.art(a); } catch (e) { bar.key = ''; return; } if (bar.key !== key) return;
    const r = Math.min(2, devicePixelRatio || 1), t = lab.texture(src), cv = document.createElement('canvas'), x = cv.getContext('2d'); lab.scene({ w: W, h: 60, dpr: r, a: [30, 30, 30], ta: t, plainA: !whole, row: 1, theme: d ? [0, 0, 0] : [1, 1, 1], fade: [98, 99], time: 4 }, true); cv.width = lab.canvas.width; cv.height = lab.canvas.height; x.drawImage(lab.canvas, 0, 0); lab.free(t);
    // bright covers are dimmed on black and dark ones lifted on white, just enough for the title to read easily
    const s = document.createElement('canvas'); s.width = 48; s.height = 10; const y = s.getContext('2d', { willReadFrequently: true }); y.drawImage(cv, 72 * r, 0, (W - 72) * r, 60 * r, 0, 0, 48, 10); const p = y.getImageData(0, 0, 48, 10).data, lin = v => v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4;
    const fits = f => { for (let i = 0; i < p.length; i += 4) { const [R, G, B] = [0, 1, 2].map(j => lin(d ? p[i + j] / 255 * (1 - f) : mix(p[i + j] / 255, 1, f))), l = .2126 * R + .7152 * G + .0722 * B; if (d ? l > .084 : l < .5) return false; } return true; };
    let f = 0; if (!fits(0)) { let lo = 0, hi = 1; for (let i = 0; i < 9; i++) { f = (lo + hi) / 2; if (fits(f)) hi = f; else lo = f; } f = hi; }
    const g = x.createLinearGradient((whole ? 8 : -2) * r, 0, (whole ? 80 : -1) * r, 0), v = d ? 0 : 255; for (let i = 0; i <= 6; i++) g.addColorStop(i / 6, `rgba(${v},${v},${v},${(f * smooth(i / 6)).toFixed(4)})`); x.fillStyle = g; x.fillRect(0, 0, cv.width, cv.height);
    if (d) { x.globalCompositeOperation = 'lighter'; x.fillStyle = 'rgb(9,9,11)'; x.fillRect(0, 0, cv.width, cv.height); }
    x.globalCompositeOperation = 'destination-in'; x.imageSmoothingQuality = 'high'; x.drawImage(barMask(W, whole), 0, 0, cv.width, cv.height);
    // the old bar and the new one always add up to one, so the glass never flickers between songs
    let box = el.querySelector('.tones'); if (!box) { box = document.createElement('span'); box.className = 'tones'; el.prepend(box); el.classList.add('toned'); }
    const old = [...box.children], o = { duration: 520, easing: 'cubic-bezier(.4,0,.3,1)', fill: 'both' }, was = old.map(c => getComputedStyle(c).opacity); box.append(cv); el.classList.toggle('melted', whole); if (calm || document.hidden) return old.forEach(c => c.remove());
    old.forEach((c, i) => { c.getAnimations().forEach(n => n.cancel()); c.animate([{ opacity: was[i] }, { opacity: 0 }], o).onfinish = () => c.remove(); }); if (old.length) cv.animate([{ opacity: 0 }, { opacity: 1 }], o);
  }
  new ResizeObserver(() => barTone()).observe($('#mini'));

  /* ---------- still pictures of a melting cover, for cards and album pages ---------- */
  let lab = null, line = Promise.resolve(); try { lab = new BY.Melt(document.createElement('canvas')); } catch (e) { console.warn('Melt off:', e.message); }
  const still = (cv, d, o) => (line = line.then(async () => {
    const sp = d.kind === 'spotify', src = sp ? washOf(d) : await BY.art(d); if (!cv.isConnected) return; const dpr = Math.min(2, devicePixelRatio || 1); cv.width = o.w * dpr; cv.height = o.h * dpr; const x = cv.getContext('2d');
    if (lab) { const t = lab.texture(src); lab.scene({ ...o, dpr, ta: t, plainA: sp, time: 4 }, true); x.drawImage(lab.canvas, 0, 0); lab.free(t); }
    else { x.scale(dpr, dpr); const [cx, cy, h] = o.a, css = `rgb(${o.theme.map(v => v * 255).join()}`; x.fillStyle = d.wash[1]; x.fillRect(0, 0, o.w, o.h); x.drawImage(src, cx - h, cy - h, h * 2, h * 2); const g = x.createLinearGradient(0, o.fade[0], 0, o.fade[1]); g.addColorStop(0, css + ',0)'); g.addColorStop(1, css + ',1)'); x.fillStyle = g; x.fillRect(0, 0, o.w, o.h); }
  }).catch(e => console.warn('Still skipped:', e.message)));
  const card = (cv, a) => still(cv, a, { w: 252, h: 334, a: [126, 126, 126], theme: rgb(a.ink), fade: [196, 330] });
  const stills = () => $$('.reel canvas').forEach(c => card(c, albums[+c.closest('[data-a]').dataset.a]));
  function hero(d) { const cv = $('#detail .hero'); if (!cv) return; const w = screen_.offsetWidth, h = Math.round(w * 1.42), sp = isSp(d); cv.style.height = h + 'px'; const t = parseFloat(getComputedStyle($('#detail')).getPropertyValue('--top')) || 0, y = Math.max(0, t - 38); still(cv, d, { w, h, a: [w / 2, y + w / 2, w / 2], theme: dark() ? [0, 0, 0] : [1, 1, 1], fade: sp ? [w * .1, h] : [y + w * .74, y + w * 1.24] }); }

  /* ---------- pages ---------- */
  const capt = (t, s) => `<span class="cap"><b>${esc(t)}</b><small>${esc(s)}</small></span>`, ai = a => albums.indexOf(a), art = a => `<img class="art${isSp(a) ? ' sp' : ''}" src="${a.url}" alt="" loading="lazy">`, count = n => n + (n === 1 ? ' song' : ' songs');
  const canFolder = 'webkitdirectory' in document.createElement('input') && !/iPhone|iPad/.test(navigator.userAgent), pick = `<div class="duo"><button data-files>${icon('file')}Choose files</button>${canFolder ? `<button data-folder>${icon('folder')}Choose folder</button>` : ''}</div>`;
  const reel = L => `<div class="reel">${L.map(a => `<button data-a="${ai(a)}" style="--c:${a.ink}"><canvas></canvas>${capt(a.title, a.artist)}</button>`).join('')}</div>`, grid = L => `<div class="grid">${L.map(a => `<button data-a="${ai(a)}">${art(a)}${capt(a.title, a.artist)}</button>`).join('')}</div>`;
  function home() {
    const mine = own(), smp = st.samples ? albums.filter(a => !a.own && !isSp(a)) : [], sp = st.samples ? albums.filter(isSp) : [];
    $('#home').innerHTML = `<h1>Home</h1>${mine.length ? '' : `<div class="lead"><b>Play your own music</b><p>FLAC, MP3, M4A, WAV, Ogg or Opus. Files stay on this device.</p>${pick}</div>`}${mine.length ? `<h2 style="margin-top:0">Your music</h2>${reel(mine.slice(0, 8))}${mine.length > 8 ? grid(mine.slice(8, 14)) : ''}` : ''}
      ${smp.length ? `<h2 style="margin-top:${mine.length ? 12 : 0}px">Keep listening</h2>${reel(smp.slice(0, 5))}<h2 style="margin-top:12px">Recently added</h2>${grid(smp.slice(5).concat(smp.slice(0, 1)))}` : ''}${sp.length ? `<h2>From Spotify</h2>${grid(sp)}` : ''}`; stills();
  }
  const albumRow = a => `<button class="row" data-a="${ai(a)}">${art(a)}<span><b>${esc(a.title)}</b><small>${esc(a.artist)}${isSp(a) ? ', on Spotify' : ''}</small></span>${icon('chev')}</button>`;
  const songRow = (it, k, set) => `<button class="row" data-song="${k}" data-set="${set}" data-id="${esc(it.track.id)}">${art(it.album)}<span><b>${esc(it.track.name)}</b><small>${esc(it.track.by || it.album.artist)}</small></span><time>${it.track.dur ? mmss(it.track.dur) : ''}</time></button>`, sets = {};
  const seg = (name, opts, val, label) => { const i = Math.max(0, opts.findIndex(o => o[0] === val)); return `<div class="seg" role="radiogroup" aria-label="${label}" data-seg="${name}">${opts.map(([v, t]) => `<button role="radio" data-v="${v}" aria-checked="${v === val}">${t}</button>`).join('')}<i style="--i:${i}"></i></div>`; };
  const moveSeg = b => { const s = b.parentElement, L = $$('button', s); L.forEach(x => x.setAttribute('aria-checked', x === b)); s.querySelector('i').style.setProperty('--i', L.indexOf(b)); };
  function library() { sets.songs = vis().flatMap(itemsOf); $('#library').innerHTML = `<h1>Library</h1>${seg('lib', [[0, 'Playlists'], [1, 'Albums'], [2, 'Songs']], st.seg, 'Show')}<div class="rows" id="libRows"></div>`; libRows(); }
  function libRows() { $('#libRows').innerHTML = (st.seg === 0 ? lists.map((l, i) => (l.sample && !st.samples ? '' : `<button class="row" data-l="${i}"><img class="art" src="${l.url}" alt=""><span><b>${esc(l.title)}</b><small>${count(listItems(l).length)}</small></span>${icon('chev')}</button>`)).join('') : st.seg === 1 ? vis().map(albumRow).join('') : sets.songs.map((s, i) => songRow(s, i, 'songs')).join('')) || `<p class="none">Nothing here yet. Import your music to fill your library.</p>${pick}`; mark(); }
  function search() { $('#search').innerHTML = `<h1>Search</h1><label class="field">${icon('search')}<input type="search" id="q" placeholder="Artists, albums, songs" aria-label="Search artists, albums and songs" autocomplete="off"></label><div id="hits"></div>`; $('#q').value = st.query; $('#q').oninput = e => { st.query = e.target.value; st.genre = ''; hits(); }; hits(); }
  function hits() {
    const q = st.query.trim().toLowerCase(), g = st.genre, has = s => s.toLowerCase().includes(q), V = vis(); let h = '';
    if (!q && !g) h = `<div class="grid" style="gap:12px">${BY.genres.map(([n, c]) => { const a = n === 'Imported' ? own()[0] : albums.find(a => a.genre === n && !isSp(a)); return `<button class="tile" data-g="${n}" style="--c:${c}">${a ? `<img src="${a.url}" alt="">` : ''}<b>${n}</b></button>`; }).join('')}</div>`;
    else {
      const A = V.filter(a => (g ? (g === 'Imported' ? a.own : a.genre === g) : has(a.title) || has(a.artist))); sets.hits = V.flatMap(itemsOf).filter(it => (g ? A.includes(it.album) && it.album.tracks.indexOf(it.track) < 2 : has(it.track.name) || has(it.track.by || ''))).slice(0, 40);
      h = (g ? `<div class="duo" style="margin-top:0"><button data-clear>${esc(g)}</button><button data-clear>Clear</button></div>` : '') + (A.map(albumRow).join('') + sets.hits.map((s, i) => songRow(s, i, 'hits')).join('') || (g === 'Imported' ? `<p class="none">You haven't imported anything yet.</p>${pick}` : `<p class="none">${g ? `No ${esc(g)} in your library.` : `Nothing matches “${esc(st.query)}”. Try an artist, album or song.`}</p>`));
    }
    $('#hits').innerHTML = h; mark();
  }

  const ctl = (k, t) => `<div class="ctl"><div><span>${t}</span><output id="o-${k}"></output></div><div class="slide" id="c-${k}"></div></div>`;
  function settings() {
    const n = own().reduce((s, a) => s + a.tracks.length, 0);
    $('#settings').innerHTML = `<h1>Settings</h1><h2 style="margin-top:0">Appearance</h2>${seg('look', [['auto', 'Automatic'], ['light', 'Light'], ['dark', 'Dark']], st.look, 'Appearance')}<button class="sw" role="switch" id="cdSw" aria-checked="${st.cd}" style="margin-top:10px"><span>CD mode<small>Puts the cover on a spinning disc in the player. Spotify covers stay square.</small></span><i></i></button>
      <h2>Your music</h2><div class="lead" style="margin-bottom:6px"><b>${n ? count(n) + ' imported' : 'Import from this device'}</b><p>${n ? 'Saved in this browser and never uploaded.' : 'FLAC, MP3, M4A, WAV, Ogg or Opus. Nothing is uploaded.'}</p>${pick}</div><button class="sw" role="switch" id="smp" aria-checked="${st.samples}"><span>Show sample music</span><i></i></button>${n ? `<button class="wide" id="wipe" style="width:calc(100% - 40px);margin-top:8px">Remove imported music</button>` : ''}
      <h2>Sound</h2><div class="sig" aria-live="polite"><b id="sV"></b><p id="sW"></p><ol><li><span>Source</span><em id="s1"></em></li><li><span>Path</span><em id="s2"></em></li><li><span>Output</span><em id="s3"></em></li></ol></div><div style="height:14px"></div>${seg('out', [['usb', 'USB DAC'], ['wired', 'Headphones'], ['bt', 'Bluetooth']], st.out, 'Output')}
      <div id="tone">${ctl('bass', 'Bass')}${ctl('treble', 'Treble')}</div><h2>Glass</h2>${ctl('bend', 'Refraction')}${ctl('fringe', 'Color fringing')}${ctl('frost', 'Frost')}<button class="wide" id="gReset" style="margin-top:16px;width:calc(100% - 40px)">Reset glass</button>`;
    const db = v => (v > 0 ? '+' : '') + Math.round(v) + ' dB', pc = v => Math.round(v * 100) + '%';
    for (const k of ['bass', 'treble']) slider($(`#c-${k}`), { label: k, min: -12, max: 12, step: 1, get: () => st[k], set: v => { st[k] = v; $(`#o-${k}`).textContent = db(v); tone(); signal(); } });
    const G = {}; for (const [k, max, label] of [['bend', 2, 'Refraction'], ['fringe', 3, 'Color fringing'], ['frost', 4, 'Frost']]) G[k] = slider($(`#c-${k}`), { label, min: 0, max, step: .05, get: () => BY.glass.P[k], set: v => { $(`#o-${k}`).textContent = pc(v); }, commit: v => { BY.glass.set(k, v); save(); } });
    $('#gReset').onclick = () => { for (const k in G) { BY.glass.set(k, 1); G[k].sync(); } save(); };
    $('#cdSw').onclick = () => cdMode(!st.cd);
    $('#smp').onclick = e => { st.samples = !st.samples; e.currentTarget.setAttribute('aria-checked', st.samples); save(); home(); library(); hits(); };
    if (n) { let sure = false; $('#wipe').onclick = e => { if (!sure) { sure = true; e.currentTarget.textContent = `Tap again to remove ${count(n)}`; return; } drop(own()); toast('Imported music removed'); }; } signal();
  }
  const light = () => { if (st.cd && gl) screen_.style.setProperty('--light', `url(${gl.light()})`); };
  function cdMode(on) { st.cd = on; screen_.classList.toggle('cd', on); light(); $('#cdSw')?.setAttribute('aria-checked', on); barTone(); if (on) tried('cd'); save(); }
  // says plainly when the sound is, and is not, lossless
  function signal() {
    if (!$('#sV')) return; const a = specs(cur()), sp = isSp(a), tn = st.bass || st.treble; $('#tone').classList.toggle('off', sp); let v, w, p = tn ? 'Bass or treble applied' : 'Untouched', o = { usb: a.khz ? `USB DAC at ${a.khz} kHz` : 'USB DAC', wired: 'Headphones at 48 kHz', bt: 'Bluetooth, compressed' }[st.out];
    if (sp) { v = 'Set by Spotify'; w = 'Spotify plays through its own app. Bysmuth sends commands and never touches the sound.'; p = 'Inside the Spotify app'; o = 'Chosen in Spotify'; }
    else if (!a.bits) { v = 'Lossy file'; w = `${a.fmt} drops detail when it is made. No output can bring it back.`; }
    else if (st.out === 'bt') { v = 'Not lossless'; w = 'Bluetooth compresses the sound again on its way out.'; }
    else if (tn) { v = 'Lossless, adjusted'; w = 'Set bass and treble to 0 dB for a bit-perfect path.'; }
    else if (st.out === 'wired') { v = a.khz === 48 ? 'Lossless' : 'Lossless, resampled'; w = a.khz === 48 ? 'This file already matches the phone at 48 kHz.' : `Android converts ${a.khz} kHz to 48 kHz for this output.`; if (a.khz !== 48) p = 'Resampled'; }
    else { v = 'Bit-perfect'; w = 'Every sample in the file reaches the DAC unchanged.'; }
    $('#sV').textContent = v; $('#sW').textContent = w; $('#s1').textContent = BY.spec(a); $('#s2').textContent = p; $('#s3').textContent = o;
  }
  const tone = () => { if (!deck) return; const sp = isSp(cur().album), t = deck.ctx.currentTime; deck.bass.gain.setTargetAtTime(sp ? 0 : st.bass, t, .02); deck.treble.gain.setTargetAtTime(sp ? 0 : st.treble, t, .02); };

  function detail(d) {                       // an album or a playlist
    const al = d.tracks ? d : null, items = al ? itemsOf(al) : listItems(d), total = items.reduce((s, i) => s + (i.track.dur || 0), 0), sp = al && isSp(al), w = screen_.offsetWidth, top = parseFloat(getComputedStyle(screen_).getPropertyValue('--top')) || 12; sets.detail = items; st.stack = d; const D = $('#detail'); D.style.setProperty('--ink0', d.ink); D.style.setProperty('--tone0', d.tone); D.style.setProperty('--accent', 'light-dark(var(--ink0),var(--tone0))'); D.style.setProperty('--fill', d.ink);
    D.innerHTML = `<canvas class="hero"></canvas>${sp ? `<img class="whole" src="${d.url}" alt="" style="width:${w - 130}px;margin-left:${(130 - w) / 2}px;top:${top + 12}px">` : ''}<div style="height:${sp ? w - 130 + top + 34 : Math.max(0, top - 38) + w * .96}px"></div><h1>${esc(d.title)}</h1>${al ? `<div class="by">${esc(al.artist)}</div><div class="sp">${[al.genre, al.year, BY.spec(al)].filter(Boolean).map(esc).join(', ')}</div>` : `<div class="sp">${count(items.length)}</div>`}
      ${items.length ? `<div class="duo"><button data-play>${icon('play')}Play</button><button data-shuffle>${icon('shuffle')}Shuffle</button></div>` : '<p class="none" style="text-align:center">No songs yet. Use the menu to add some.</p>'}
      ${items.map((it, i) => (al ? `<button class="row trk" data-song="${i}" data-set="detail" data-id="${esc(it.track.id)}"><span>${i + 1}</span><span><b>${esc(it.track.name)}</b>${it.track.by && it.track.by !== al.artist ? `<small>${esc(it.track.by)}</small>` : ''}</span><time>${it.track.dur ? mmss(it.track.dur) : ''}</time></button>` : songRow(it, i, 'detail'))).join('')}
      ${items.length ? `<p class="foot">${count(items.length)}, ${total < 90 ? Math.round(total) + ' seconds' : Math.round(total / 60) + ' minutes'}.${sp ? ' Listen in full on Spotify.' : ''}</p>` : ''}`; D.scrollTop = 0; hero(d); mark();
  }
  function open_(d) { detail(d); $('#detail').classList.add('on'); $('#detail').inert = false; $('#' + st.page).inert = true; chrome_(); }
  function back() { if (!st.stack) return; st.stack = null; $('#detail').classList.remove('on'); $('#detail').inert = true; $('#' + st.page).inert = false; chrome_(); }
  function go(p) {
    if (st.stack) back(); else if (p === st.page) $('#' + p).scrollTo({ top: 0, behavior: calm ? 'auto' : 'smooth' });
    st.page = p; for (const id of ['home', 'library', 'search', 'settings']) { $('#' + id).classList.toggle('on', id === p); $('#' + id).inert = id !== p; } $$('#tabs button').forEach(b => { b.classList.toggle('sel', b.dataset.p === p); b.dataset.p === p ? b.setAttribute('aria-current', 'page') : b.removeAttribute('aria-current'); }); chrome_();
  }
  const chrome_ = () => { $('#back').classList.toggle('show', !!st.stack); $('#more').classList.toggle('show', !!st.stack || st.page === 'library' || st.page === 'home'); setIcon($('#more'), st.stack ? 'more' : 'plus'); $('#more').setAttribute('aria-label', st.stack ? 'More options' : 'Add music'); $('#back').tabIndex = st.stack ? 0 : -1; };
  $('#back').onclick = back;
  function mark() { const id = cur() ? cur().track.id : ''; $$('[data-id]').forEach(r => { const on = r.dataset.id === id && (r.dataset.set !== 'queue' || +r.dataset.song === st.qi); r.classList.toggle('cur', on); if (r.classList.contains('trk')) r.querySelector('span:first-child').innerHTML = on ? '<span class="bars"><i></i><i></i><i></i></span>' : +r.dataset.song + 1; }); screen_.classList.toggle('still', !st.playing); }

  $('#pages').addEventListener('click', e => {
    const b = e.target.closest('button'); if (!b || !b.isConnected) return; const d = b.dataset, sg = b.parentElement.dataset.seg;
    if (sg) { moveSeg(b); if (sg === 'lib') { st.seg = +d.v; libRows(); } else if (sg === 'look') { st.look = d.v; relook(); save(); tried('look'); } else { st.out = d.v; signal(); } }
    else if ('files' in d) $('#files').click(); else if ('folder' in d) $('#folder').click();
    else if (d.a) open_(albums[+d.a]); else if (d.l) open_(lists[+d.l]); else if (d.song) playItems(sets[d.set], +d.song, st.stack && d.set === 'detail' ? st.stack.title : d.set === 'songs' ? 'Songs' : 'Search');
    else if ('play' in d) playItems(sets.detail, 0, st.stack.title); else if ('shuffle' in d) { st.shuffle = true; playItems(sets.detail, Math.random() * sets.detail.length | 0, st.stack.title); }
    else if (d.g) { st.genre = d.g; hits(); } else if ('clear' in d) { st.genre = ''; hits(); }
  });

  /* ---------- moving to another song ----------
     Everything travels the way you skipped. All of it can be interrupted by the next skip. */
  const ghosts = new WeakMap(), OUT = { duration: 240, easing: 'cubic-bezier(.4,0,.8,.6)', fill: 'forwards' }, IN = { duration: 460, easing: 'cubic-bezier(.16,1,.3,1)', fill: 'backwards' };
  function leave(el, css, frames) {          // a copy of the old content that moves away
    ghosts.get(el)?.remove(); el.getAnimations().forEach(a => a.cancel()); const g = el.cloneNode(true); g.removeAttribute('id'); g.setAttribute('aria-hidden', 'true'); g.style.cssText += `;position:absolute;pointer-events:none;margin:0;left:${el.offsetLeft}px;top:${el.offsetTop}px;width:${el.offsetWidth}px;` + css; el.after(g); ghosts.set(el, g); g.animate(frames, OUT).onfinish = () => g.remove(); setTimeout(() => g.remove(), 600);
  }
  function swap(el, text, d, delay = 0) {
    if (el.textContent === text) return; if (!d || calm) { ghosts.get(el)?.remove(); el.textContent = text; return; } const o = st.off;
    leave(el, '', [{ transform: `translateX(${o}px)`, opacity: 1 - Math.min(1, Math.abs(o) / 100), filter: 'blur(0)' }, { transform: `translateX(${o - 30 * d}px)`, opacity: 0, filter: 'blur(5px)' }]);
    el.textContent = text; el.animate([{ transform: `translateX(${40 * d}px)`, opacity: 0, filter: 'blur(6px)' }, { transform: 'none', opacity: 1, filter: 'blur(0)' }], { ...IN, delay: 90 + delay });
  }
  function swapArt(m, d) { const c = getComputedStyle(m); leave(m, `height:42px;background:${c.backgroundImage} center/cover;border-radius:${c.borderTopLeftRadius};corner-shape:${c.cornerTopLeftShape || 'round'};mask:${c.maskImage};`, [{ translate: '0', scale: 1, opacity: 1 }, { translate: `${-16 * d}px`, scale: .6, opacity: 0 }]); m.animate([{ translate: `${16 * d}px`, scale: .6, opacity: 0 }, { translate: '0', scale: 1, opacity: 1 }], { ...IN, delay: 40 }); }
  // the skip arrows run one place along: the front one leaves, a new one arrives behind
  const TRI = '<path d="M2 5.7c0-.9 1-1.500 1.800-1l10.400 6.500c.7.400.7 1.300 0 1.700l-10.400 6.400c-.8.500-1.800 0-1.800-1z"/>', skipBtns = { 1: ['#next', '#mNext'], '-1': ['#prev'] };
  for (const d in skipBtns) for (const id of skipBtns[d]) $(id).innerHTML = `<svg viewBox="0 0 28 24" class="skip${d < 0 ? ' back' : ''}"><g>${TRI}</g><g>${TRI}</g><g>${TRI}</g></svg>`;
  function arrows(d) { if (calm) return; for (const id of skipBtns[d]) { const g = $$(id + ' g'), o = { duration: 420, easing: 'cubic-bezier(.3,1.25,.4,1)' }, at = (x, s, a) => ({ transform: `translateX(${x}px) scale(${s})`, opacity: a }); g.forEach(e => e.getAnimations().forEach(a => a.cancel())); g[0].animate([at(-5, .2, 0), at(0, 1, 1)], o); g[1].animate([at(0, 1, 1), at(11, 1, 1)], o); g[2].animate([at(11, 1, 1), at(17, .2, 0)], { ...o, easing: 'ease-out', duration: 260, fill: 'none' }); } }

  /* ---------- playback ---------- */
  function audio() {
    if (!deck) { deck = new BY.Deck(); deck.onend = () => { if (st.repeat === 2) { seekTo(0); return deck.play(); } const i = nextIndex(1); i < 0 ? (st.playing = false, ui()) : setTrack(i, true); }; deck.onerror = () => { st.playing = false; ui(); toast(`“${cur().track.name}” can't be played in this browser`); }; tone(); } deck.ctx.resume(); return deck;
  }
  function playItems(items, i, from) { if (items === st.src && i === st.qi && st.ready) return toggle(); st.src = items; st.q = items.slice(); st.from = from; st.order = null; setTrack(i, true, 1); }
  async function setTrack(i, play, dir) {
    const old = st.qi, tk = st.token = {}; st.qi = i; audio(); st.ready = false; st.pos = 0; deck.unload(); if (play) st.playing = true; st.dir = dir ?? (i >= old ? 1 : -1);
    if (cur().track !== st.last && !calm) { st.glide = st.fr; if (!isSp(cur().album)) { if (cur().album === show.album && !show.moved && !show.x) { st.jv = 11 * st.dir; st.kick = 10 * st.dir; } else st.kick = 4 * st.dir; } }
    if (!show.moved) slideTo(cur().album, st.dir); show.moved = false; ui();
    const hurry = performance.now() - (st.at || -1e4) < 450; st.at = performance.now(); if (hurry) { await sleep(180); if (tk !== st.token) return; }   // skipping fast: only load where it stops
    let u; try { u = await BY.source(cur().track); } catch (e) { return deck.onerror(); } if (tk !== st.token) return; deck.load(u, st.pos); st.ready = true; if (st.playing) deck.play();
    const n = nextIndex(1); if (n >= 0) setTimeout(() => { if (tk !== st.token) return; BY.source(st.q[n].track).catch(() => {}); tex(st.q[n].album); }, 900);
  }
  function nextIndex(d) { const n = st.q.length; if (st.shuffle && n > 1) { if (!st.order || st.order.length !== n) st.order = [st.qi, ...[...Array(n).keys()].filter(i => i !== st.qi).sort(() => Math.random() - .5)]; const k = st.order.indexOf(st.qi) + d; return k >= 0 && k < n ? st.order[k] : st.repeat ? st.order[(k + n) % n] : -1; } const k = st.qi + d; return k >= 0 && k < n ? k : st.repeat ? (k + n) % n : -1; }
  function step(d) { arrows(d); if (d < 0 && st.pos > 3) { if (!calm) st.glide = st.fr; return seekTo(0); } const i = nextIndex(d); if (i >= 0) return setTrack(i, st.playing, d); if (d < 0) seekTo(0); else toast('That was the last song in the queue'); }
  function toggle() { audio(); if (!st.ready) { if (!st.playing) { st.playing = true; const p = st.pos; setTrack(st.qi, true); st.pos = p; st.glide = 0; } else { st.playing = false; ui(); } return; } st.playing = !st.playing; if (st.playing) { if (st.pos >= (deck.dur || 1e9) - .1) seekTo(0); deck.play(); } else deck.pause(); ui(); }
  function seekTo(p) { st.pos = clamp(p, 0, Math.max(0, len() - .1)); if (deck && st.ready) deck.seek(st.pos); }
  const len = () => (st.ready && deck.dur) || cur().track.dur || 1;
  function slideTo(a, dir) { const same = a === show.album; if (same && !show.x) return; if (!same && show.album && st.k > .5 && !calm) { show.other = show.album; show.x += dir; show.bo = -dir; } else if (!same) { show.x = 0; show.other = null; } show.album = a; }

  function ui() {
    const { album: a, track: t } = cur(), sp = isSp(a), by = t.by || a.artist; root.style.setProperty('--ink0', a.ink); root.style.setProperty('--tone0', a.tone);
    const d = st.last && st.last !== t ? st.dir : 0; st.last = t; for (const id of ['#mTitle', '#nTitle']) swap($(id), t.name, d); for (const id of ['#mArtist', '#nArtist']) swap($(id), by, d, 40); swap($('#tQ'), BY.quality(specs(cur())), d, 40); st.off = 0;
    for (const id of ['#play', '#mPlay']) { setIcon($(id), st.playing ? 'pause' : 'play'); $(id).setAttribute('aria-label', st.playing ? 'Pause' : 'Play'); }
    const m = $('#miniArt'); if (d && !calm && !sp && (st.cd || !lab) && !m.classList.contains('sp') && m.dataset.u !== a.url.slice(-60)) swapArt(m, d); m.classList.toggle('sp', sp); if (m.dataset.u !== a.url.slice(-60)) { m.dataset.u = a.url.slice(-60); m.style.backgroundImage = `url("${a.url}")`; }
    $('#shuf').setAttribute('aria-pressed', st.shuffle); $('#rep').setAttribute('aria-pressed', !!st.repeat); $('#rep').setAttribute('aria-label', ['Repeat off', 'Repeat queue', 'Repeat song'][st.repeat]); $('#rep sup').textContent = st.repeat === 2 ? '1' : '';
    $('#fav').setAttribute('aria-pressed', lists[0].items.some(i => i.track === t)); mark(); signal(); tone(); barTone(); if ($('#queue').classList.contains('on')) queueRows();
    try { const ms = navigator.mediaSession; ms.metadata = new MediaMetadata({ title: t.name, artist: by, album: a.title, artwork: [{ src: a.url, sizes: '640x640', type: 'image/jpeg' }] }); ms.playbackState = st.playing ? 'playing' : 'paused'; } catch (e) {}
  }
  for (const [k, f] of [['play', toggle], ['pause', toggle], ['nexttrack', () => step(1)], ['previoustrack', () => step(-1)], ['seekto', e => seekTo(e.seekTime)]]) try { navigator.mediaSession.setActionHandler(k, f); } catch (e) {}
  $('#play').onclick = $('#mPlay').onclick = toggle; $('#next').onclick = $('#mNext').onclick = () => step(1); $('#prev').onclick = () => step(-1);
  $('#shuf').onclick = () => { st.shuffle = !st.shuffle; st.order = null; ui(); }; $('#rep').onclick = () => { st.repeat = (st.repeat + 1) % 3; ui(); };
  $('#fav').onclick = () => { const L = lists[0].items, i = L.findIndex(x => x.track === cur().track); if (i < 0) { if (isSp(cur().album)) return toast('In the app, this saves it in Spotify'); L.unshift(cur()); } else L.splice(i, 1); ui(); save(); if (st.seg === 0) libRows(); if (st.stack === lists[0]) detail(lists[0]); };
  function queueRows() { sets.queue = st.q; const a = Math.max(0, st.qi - 40), L = st.q.slice(a, st.qi + 160); $('#qRows').innerHTML = L.map((it, i) => songRow(it, a + i, 'queue')).join(''); mark(); $('#qRows .cur')?.scrollIntoView({ block: 'nearest' }); }
  $('#queueBtn').onclick = () => { const Q = $('#queue'), on = !Q.classList.contains('on'); if (on) { const t = $('#grab').offsetTop + 34; Q.style.top = t + 'px'; Q.style.height = $('#ctl').offsetTop + $('#ctl .tools').offsetTop - t - 12 + 'px'; queueRows(); } Q.classList.toggle('on', on); Q.inert = !on; $('#queueBtn').setAttribute('aria-pressed', on); for (const s of ['.who', '#scrub', '.times', '.trans']) $('#ctl ' + s).inert = on; };
  $('#qRows').onclick = e => { const b = e.target.closest('[data-song]'); if (b) +b.dataset.song === st.qi ? toggle() : setTrack(+b.dataset.song, true); };

  /* ---------- sliders ---------- */
  function slider(el, o) {
    el.innerHTML = '<i class="fill"></i><i class="knob"></i>'; el.tabIndex = 0; el.setAttribute('role', 'slider'); el.setAttribute('aria-label', o.label); BY.glass(el.querySelector('.knob'), { rim: 12, height: 8, depth: 5, curve: 2, blur: 0 });
    const put = v => { const k = clamp((v - o.min) / (o.max() - o.min)); el.style.setProperty('--v', k); if (o.min < 0) { const f = el.firstChild; f.style.left = Math.min(k, .5) * 100 + '%'; f.style.width = Math.abs(k - .5) * 100 + '%'; } el.setAttribute('aria-valuenow', Math.round(v * 100) / 100); el.setAttribute('aria-valuemin', o.min); el.setAttribute('aria-valuemax', o.max()); if (o.text) el.setAttribute('aria-valuetext', o.text(v)); };
    if (typeof o.max !== 'function') { const m = o.max; o.max = () => m; } let d = null; const q = v => clamp(Math.round(v / o.step) * o.step, o.min, o.max());
    const at = e => { const r = el.getBoundingClientRect(), k = r.width / el.offsetWidth || 1; return o.min + clamp((e.clientX - r.left - 19 * k) / (r.width - 38 * k)) * (o.max() - o.min); };
    el.addEventListener('pointerdown', e => { e.stopPropagation(); el.setPointerCapture(e.pointerId); el.classList.add('held'); d = q(at(e)); put(d); o.set(d); buzz(6); });
    el.addEventListener('pointermove', e => { if (d === null) return; d = q(at(e)); put(d); o.set(d); }); const end = () => { if (d === null) return; el.classList.remove('held'); const v = d; o.commit && o.commit(v); d = null; }; el.addEventListener('pointerup', end); el.addEventListener('pointercancel', end);
    el.addEventListener('keydown', e => { const s = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1 }[e.key]; if (!s) return; e.preventDefault(); e.stopPropagation(); const v = q(o.get() + s * (o.key || o.step)); put(v); o.set(v); o.commit && o.commit(v); });
    const api = { sync() { if (d === null) { put(o.get()); if (!o.quiet) o.set(o.get()); } }, get held() { return d !== null; } }; api.sync(); return api;
  }

  /* ---------- menu, sheet, toast ---------- */
  let tT; function toast(t, hold) { const e = $('#toast'); e.innerHTML = `<span>${esc(t)}</span>`; e.classList.add('on'); clearTimeout(tT); tT = setTimeout(() => e.classList.remove('on'), hold ? 60000 : Math.max(2600, t.length * 70)); }
  function menu(btn, items) {
    const m = $('#menu'), s = B, r = btn.getBoundingClientRect(), below = r.top - s.top < s.height / 2; m.innerHTML = items.map(([i, t], k) => `<button role="menuitem" data-k="${k}">${icon(i)}<span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(t)}</span></button>`).join(''); m.hidden = $('#scrim').hidden = false; m.style.top = below ? r.top - s.top + 'px' : 'auto'; m.style.bottom = below ? 'auto' : s.bottom - r.bottom + 'px'; m.style.right = s.right - r.right + 'px'; m.style.transformOrigin = `calc(100% - ${r.width / 2}px) ${below ? r.height / 2 + 'px' : `calc(100% - ${r.height / 2}px)`}`; void m.offsetWidth; m.classList.add('on'); btn.style.opacity = 0; m.querySelector('button').focus({ preventScroll: true, focusVisible: false });
    const close = () => { m.classList.remove('on'); btn.style.opacity = ''; $('#scrim').hidden = true; setTimeout(() => { if (!m.classList.contains('on')) m.hidden = true; }, 240); m.onclick = null; }; $('#scrim').onclick = close; m.onkeydown = e => { const b = $$('button', m), i = b.indexOf(document.activeElement); if (e.key === 'Escape') { e.stopPropagation(); close(); btn.focus(); } if (e.key === 'ArrowDown') b[(i + 1) % b.length].focus(); if (e.key === 'ArrowUp') b[(i + b.length - 1) % b.length].focus(); }; m.onclick = e => { const b = e.target.closest('button'); if (b) { close(); items[+b.dataset.k][2](); } };
  }
  const chooser = [['file', 'Import files', () => $('#files').click()], ...(canFolder ? [['folder', 'Import a folder', () => $('#folder').click()]] : [])];
  const queueUp = L => { st.q = st.q.concat(L); st.order = null; ui(); toast('Added to the queue'); };
  $('#more').onclick = e => {
    const d = st.stack, L = []; if (!d) L.push(...chooser, ['plus', 'New playlist', () => sheet()]);
    else { L.push(['list', 'Add to queue', () => queueUp(sets.detail)]); if (d.items) { L.push(['plus', 'Add songs', () => sheet(d)]); if (!d.star) L.push(['trash', 'Delete playlist', () => { lists.splice(lists.indexOf(d), 1); back(); libRows(); save(); toast('Playlist deleted'); }]); } else if (isSp(d)) L.push(['file', 'Open in Spotify', () => toast('In the app, this opens Spotify')]); else if (d.own) L.push(['trash', 'Remove from library', () => { back(); drop([d]); toast('Album removed'); }]); } menu(e.currentTarget, L);
  };
  $('#npMore').onclick = e => { const { album: a } = cur(), it = cur(), btn = e.currentTarget, L = [['library', 'Go to album', () => { expand(false); if (st.stack !== a) open_(a); }]]; if (!isSp(a) && gl) L.push(['disc', st.cd ? 'Turn off CD mode' : 'Turn on CD mode', () => cdMode(!st.cd)]); if (isSp(a)) L.push(['file', 'Open in Spotify', () => toast('In the app, this opens Spotify')]); else L.push(['plus', 'Add to a playlist', () => setTimeout(() => menu(btn, lists.filter(l => !l.sample || st.samples).map(l => ['list', l.title, () => { if (!l.items.some(i => i.track === it.track)) l.items.push(it); save(); libRows(); ui(); toast(`Added to ${l.title}`); }])), 260)]); menu(btn, L); };
  function sheet(l) {
    const s = $('#sheet'), pick = new Set(l ? l.items.map(i => i.track) : []), all = vis().filter(a => !isSp(a)).flatMap(itemsOf); s.setAttribute('aria-label', l ? 'Add songs' : 'New playlist');
    s.innerHTML = `<h2>${l ? 'Add songs' : 'New playlist'}</h2>${l ? '' : '<label class="field"><input id="plName" placeholder="Playlist name" aria-label="Playlist name" maxlength="40" autocomplete="off"></label>'}<div class="scroll">${all.map((it, i) => `<button class="row" data-i="${i}" aria-pressed="${pick.has(it.track)}">${art(it.album)}<span><b>${esc(it.track.name)}</b><small>${esc(it.track.by || it.album.artist)}</small></span><span class="tick">${icon('check')}</span></button>`).join('')}</div><div class="duo"><button data-ok>${l ? 'Save songs' : 'Create playlist'}</button><button data-no>Cancel</button></div>`;
    const close = () => { s.classList.remove('on'); s.inert = true; $('#scrim').hidden = true; }; s.classList.add('on'); s.inert = false; $('#scrim').hidden = false; $('#scrim').onclick = close;
    s.onclick = e => { const b = e.target.closest('button'); if (!b) return; if (b.dataset.i) { const t = all[+b.dataset.i].track, on = !pick.has(t); on ? pick.add(t) : pick.delete(t); b.setAttribute('aria-pressed', on); return; } if ('ok' in b.dataset) { const items = all.filter(i => pick.has(i.track)); if (l) { l.items = items; detail(l); } else { const n = dressList({ title: $('#plName').value.trim() || 'New playlist', items, colors: items.length ? [items[0].album.wash[0], items[items.length - 1].album.ink] : ['#c9ccd6', '#8f94a6'] }); lists.splice(1, 0, n); st.seg = 0; library(); go('library'); open_(n); } libRows(); save(); } close(); }; s.onkeydown = e => { if (e.key === 'Escape') { e.stopPropagation(); close(); } };
  }

  /* ---------- the listener's own music ---------- */
  const NONE = 'Loose songs';
  async function dress(a) {                  // cover, thumbnail and colours for an imported album
    a.tracks.sort((p, q) => p.disc - q.disc || p.no - q.no || p.name.localeCompare(q.name, undefined, { numeric: true })); const f = a.tracks[0], names = new Set(a.tracks.map(t => t.by).filter(Boolean)); a.artist = a.albumArtist || (names.size === 1 ? [...names][0] : names.size ? 'Various artists' : 'On this device'); const low = a.tracks.find(t => !t.bits) || f; Object.assign(a, { fmt: low.fmt, bits: low.bits, khz: low.khz }); if (a.dressed === !!a.pic && a.url) return a;
    a.master = null; const src = await BY.art(a), c = document.createElement('canvas'), k = 600 / Math.min(src.width, src.height); c.width = c.height = 600; const x = c.getContext('2d'); x.imageSmoothingQuality = 'high'; x.drawImage(src, (600 - src.width * k) / 2, (600 - src.height * k) / 2, src.width * k, src.height * k); a.ink = a.wash = null; BY.paletteOf(a, c); a.dressed = !!a.pic; const b = await new Promise(r => c.toBlob(r, 'image/jpeg', .9)); if (a.url) URL.revokeObjectURL(a.url); a.url = URL.createObjectURL(b); return a;
  }
  async function shelve(recs) {              // songs into albums
    const hit = new Set(); for (const r of recs) {
      let a = albums.find(a => a.own && a.key === r.key); if (!a) { a = { id: 'own-' + r.key, key: r.key, own: true, kind: 'file', title: r.album || NONE, albumArtist: r.albumArtist, tracks: [], at: r.at }; const i = albums.findIndex(x => !x.own); albums.splice(i < 0 ? albums.length : i, 0, a); }
      if (a.tracks.some(t => t.id === r.id)) continue; if (r.pic && !a.pic) a.pic = r.pic; a.tracks.push({ id: r.id, name: r.title, by: r.artist, no: r.no, disc: r.disc, dur: r.dur, fmt: r.fmt, bits: r.bits, khz: r.khz, file: r.file }); hit.add(a);
    }
    for (const a of hit) await dress(a); const mine = own().sort((p, q) => q.at - p.at), rest = albums.filter(a => !a.own); albums.splice(0, albums.length, ...mine, ...rest); return [...hit];
  }
  const refresh = () => { home(); library(); hits(); settings(); };
  async function importFiles(all) {
    if (st.busy) return toast('Still reading the last import'); const fs = all.filter(BY.isAudio); if (!fs.length) return toast(all.length ? 'No music found there. Try FLAC, MP3, M4A, WAV, Ogg or Opus' : 'That folder is empty'); st.busy = true;
    const dirOf = f => (f.path_ || f.webkitRelativePath || '').split('/').slice(0, -1).join('/'), pics = new Map(); for (const f of all) if (/\.(jpe?g|png|webp)$/i.test(f.name)) { const d = dirOf(f), s = /cover|folder|front|album/i.test(f.name) ? 2 : 1; if (!pics.has(d) || pics.get(d).s < s) pics.set(d, { s, f }); }
    const recs = [], bad = [], now = Date.now(); let i = 0, done = 0; const has = new Set(own().flatMap(a => a.tracks.map(t => t.id))); let dup = 0; toast(`Reading ${count(fs.length)}`, true);
    await Promise.all([1, 2, 3, 4].map(async () => { while (i < fs.length) { const n = i++, f = fs[n], id = `f:${f.name}|${f.size}|${f.lastModified}`; if (has.has(id)) { dup++; done++; continue; } has.add(id); try { const t = await BY.readFile(f), d = dirOf(f), album = t.album || (d ? d.split('/').pop() : ''); recs.push({ id, n, at: now, file: f, ...t, album, pic: t.pic || pics.get(d)?.f || null, key: album ? album.toLowerCase() + '|' + (t.albumArtist ? t.albumArtist.toLowerCase() : t.album ? '' : d) : '' }); } catch (e) { bad.push([f, e.fmt]); } done++; if (done % 5 === 0 || done === fs.length) toast(`Reading ${done} of ${fs.length}`, true); } }));
    recs.sort((a, b) => a.n - b.n); const lead = new Set(); for (const r of recs) { if (r.pic && lead.has(r.key)) r.pic = null; else if (r.pic) lead.add(r.key); }   // one cover per album is enough
    const hit = await shelve(recs); st.busy = false; refresh(); if (hit.length) { tried('own'); if (st.kTo) expand(false); if (hit.length === 1) open_(hit[0]); else { st.seg = 1; library(); go('library'); } }
    const why = bad.length ? ` ${count(bad.length)} couldn't be read${bad.some(b => b[1] === 'ALAC') ? ': browsers can’t play Apple Lossless' : ''}.` : ''; let msg = recs.length ? `Added ${count(recs.length)}.${why}` : dup ? 'Those songs are already in your library' : `Nothing added.${why}`;
    if (recs.length) try { try { navigator.storage?.persist?.(); } catch (e) {} for (let k = 0; k < recs.length; k += 20) await BY.songs.put(recs.slice(k, k + 20)); } catch (e) { console.warn('Not saved:', e); msg = `Added ${count(recs.length)}, but this browser can't store them. They'll go when you close the page.`; } toast(msg);
  }
  function drop(L) {                         // take imported albums out again
    const gone = new Set(L), ids = L.flatMap(a => a.tracks.map(t => t.id)); if (gone.has(cur().album)) { if (deck) { deck.pause(); deck.unload(); } st.playing = st.ready = false; } const now = cur(); st.q = st.q.filter(i => !gone.has(i.album)); for (const a of L) { albums.splice(albums.indexOf(a), 1); URL.revokeObjectURL(a.url); }
    if (!st.q.length || gone.has(now.album)) { const a = vis()[0] || albums[0]; st.q = itemsOf(a); st.qi = 0; st.from = a.title; st.pos = 0; show.album = a; show.other = null; show.x = 0; } else st.qi = st.q.indexOf(now); st.order = null; for (const l of lists) l.items = l.items.filter(i => !gone.has(i.album)); BY.songs.remove(ids).catch(() => {}); refresh(); ui(); save();
  }
  for (const id of ['#files', '#folder']) $(id).onchange = e => { const L = [...e.target.files]; e.target.value = ''; importFiles(L); };
  let dragN = 0; const hasFiles = e => [...(e.dataTransfer?.types || [])].includes('Files'); addEventListener('dragenter', e => { if (hasFiles(e)) { dragN++; $('#drop').hidden = false; } }); addEventListener('dragleave', e => { if (hasFiles(e) && --dragN <= 0) { dragN = 0; $('#drop').hidden = true; } }); addEventListener('dragover', e => e.preventDefault());
  addEventListener('drop', async e => {
    e.preventDefault(); dragN = 0; $('#drop').hidden = true; const roots = [...(e.dataTransfer.items || [])].map(i => i.webkitGetAsEntry?.()).filter(Boolean), out = []; if (!roots.length) return importFiles([...e.dataTransfer.files]);
    const walk = async (n, p) => { if (n.isFile) { const f = await new Promise((ok, no) => n.file(ok, no)); f.path_ = p + f.name; out.push(f); } else { const r = n.createReader(); for (;;) { const L = await new Promise((ok, no) => r.readEntries(ok, no)); if (!L.length) break; for (const x of L) await walk(x, p + n.name + '/'); } } }; try { for (const n of roots) await walk(n, ''); } catch (x) {} importFiles(out);
  });

  /* ---------- the tab bar and its lens ---------- */
  const tabs = $('#tabs'), lens = $('#lens'), pill = $('#pill'), tb = $$('#tabs button'), L = { x: 0, v: 0, to: 0, down: false, a: 0, s: 1, w: 0 };
  const tabX = i => 5 + i * L.w; let hov = 0;
  tabs.addEventListener('pointerdown', e => { tabs.setPointerCapture(e.pointerId); L.down = true; L.x0 = e.clientX; L.moved = 0; tabMove(e); buzz(6); });
  const tabMove = e => { const r = tabs.getBoundingClientRect(), x = (e.clientX - r.left) * tabs.offsetWidth / r.width; L.to = clamp(x - L.w / 2, 0, tabs.offsetWidth - L.w); const i = clamp(Math.floor((x - 5) / L.w), 0, 3) | 0; if (i !== hov) { hov = i; buzz(5); } };
  tabs.addEventListener('pointermove', e => { if (!L.down) return; L.moved = Math.max(L.moved, Math.abs(e.clientX - L.x0)); if (L.moved > 40) tried('lens'); tabMove(e); });
  const tabUp = e => { if (!L.down) return; L.down = false; L.until = performance.now() + 260; if (e.type !== 'pointercancel') go(tb[hov].dataset.p); }; tabs.addEventListener('pointerup', tabUp); tabs.addEventListener('pointercancel', tabUp);
  tabs.addEventListener('click', e => { const b = e.target.closest('button'); if (b && e.detail === 0) { hov = tb.indexOf(b); go(b.dataset.p); } });

  /* ---------- mini player: tap, pull up, or swipe sideways ---------- */
  const mini = $('#mini'); let mg = null;
  mini.addEventListener('pointerdown', e => { if (e.target.closest('#mPlay,#mNext')) return; mini.setPointerCapture(e.pointerId); mg = { x: e.clientX, y: e.clientY, ax: '', dx: 0, vy: 0, ly: e.clientY }; });
  mini.addEventListener('pointermove', e => { if (!mg) return; const dx = e.clientX - mg.x, dy = e.clientY - mg.y; mg.vy = mix(mg.vy, e.clientY - mg.ly, .5); mg.ly = e.clientY; if (!mg.ax && Math.hypot(dx, dy) > 8) mg.ax = Math.abs(dx) > Math.abs(dy) ? 'x' : 'y'; if (mg.ax === 'x') { mg.dx = dx; $('#mini .t').style.transform = `translateX(${dx * .6}px)`; $('#mini .t').style.opacity = clamp(1 - Math.abs(dx) / 160); } if (mg.ax === 'y') { st.kHold = true; st.k = clamp(-dy / (B.height * .62)); st.kv = 0; } });
  const miniUp = e => { const g = mg; if (!g) return; mg = null; const t = $('#mini .t'); t.style.transform = t.style.opacity = ''; if (g.ax === 'x') { const was = st.last; if (Math.abs(g.dx) > 56 && e.type !== 'pointercancel') { st.off = g.dx * .6; step(g.dx < 0 ? 1 : -1); st.off = 0; } if (st.last === was && !calm) t.animate([{ transform: `translateX(${g.dx * .6}px)`, opacity: clamp(1 - Math.abs(g.dx) / 160) }, { transform: 'none', opacity: 1 }], IN); return; } if (g.ax === 'y') { st.kHold = false; return expand(e.type !== 'pointercancel' && (st.k > .35 || g.vy < -5)); } if (e.type === 'pointerup') expand(true); };
  mini.addEventListener('pointerup', miniUp); mini.addEventListener('pointercancel', miniUp); $('#miniOpen').addEventListener('click', e => { if (e.detail === 0) expand(true); });
  function expand(on) { const had = $('#np').contains(document.activeElement); st.kTo = on ? 1 : 0; $('#np').inert = !on; $('#pages').inert = on; $('#dock').inert = on; if (!on && had) st.refocus = true; if (on) { st.refocus = false; $('#np').style.visibility = 'visible'; tex(cur().album); } if (!on && $('#queue').classList.contains('on')) $('#queueBtn').click(); if (on && !$('#np').contains(document.activeElement)) $('#play').focus({ preventScroll: true, focusVisible: false }); }
  $('#grab').onclick = () => expand(false);

  /* ---------- hands on the cover: swipe for the next song, pull down to close, hold for a glass lens ---------- */
  const np = $('#np'), mag = { x: 0, y: 0, tx: 0, ty: 0, a: 0, on: false }; let ng = null, holdT;
  np.addEventListener('pointerdown', e => { if (e.target.closest('button,.slide,#queue')) return; np.setPointerCapture(e.pointerId); const y = (e.clientY - B.top) * scale(), onArt = y < $('#ctl').offsetTop - 6 && !isSp(cur().album); ng = { x: e.clientX, y: e.clientY, ly: e.clientY, lx: e.clientX, vx: 0, v: 0, ax: '', onArt, touch: e.pointerType === 'touch' }; if (onArt) { magAt(e); mag.x = mag.tx; mag.y = mag.ty; clearTimeout(holdT); holdT = setTimeout(() => { if (ng && !ng.ax) { ng.ax = 'lens'; mag.on = true; buzz(12); } }, 260); } });
  const scale = () => screen_.offsetWidth / B.width, magAt = e => { mag.tx = (e.clientX - B.left) * scale(); mag.ty = (e.clientY - B.top) * scale() - (ng && ng.touch ? 62 : 0); };
  np.addEventListener('pointermove', e => {
    const g = ng; if (!g) return; const dx = e.clientX - g.x, dy = e.clientY - g.y; g.v = mix(g.v, e.clientY - g.ly, .5); g.vx = mix(g.vx, e.clientX - g.lx, .5); g.ly = e.clientY; g.lx = e.clientX;
    if (!g.ax && Math.hypot(dx, dy) > 9) { clearTimeout(holdT); g.ax = Math.abs(dx) > Math.abs(dy) && g.onArt ? 'x' : 'y'; if (g.ax === 'x') { show.drag = true; show.x = 0; } }
    if (g.ax === 'lens') { magAt(e); if (Math.hypot(dx, dy) > 20) tried('hold'); } if (g.ax === 'y') { st.kHold = true; st.k = clamp(1 - Math.max(0, dy) / (B.height * .8)); st.kv = 0; }
    if (g.ax === 'x') { const d = dx < 0 ? 1 : -1, i = nextIndex(d); g.i = i; g.d = d; const x = dx / B.width; show.x = i < 0 ? x * .25 : x; show.other = i < 0 ? null : st.q[i].album; show.bo = d; if (i >= 0) tex(st.q[i].album); }
  });
  const npUp = e => { const g = ng; if (!g) return; ng = null; clearTimeout(holdT); mag.on = false; if (g.ax === 'y') { st.kHold = false; return expand(!(st.k < .72 || g.v > 6)); } if (g.ax === 'x') { show.drag = false; if (g.i >= 0 && e.type !== 'pointercancel' && (Math.abs(show.x) > .26 || g.vx * -g.d > 6)) { const was = show.album; show.album = show.other; show.other = was; show.x += show.bo; show.bo = -show.bo; show.v = g.vx / B.width * 60; show.moved = true; tried('swipe'); buzz(8); setTrack(g.i, st.playing, g.d); } } };
  np.addEventListener('pointerup', npUp); np.addEventListener('pointercancel', npUp);

  addEventListener('keydown', e => { const t = e.target; if (!t.closest || t.matches('input') || e.metaKey || e.ctrlKey || e.altKey) return; if (e.key === ' ' && !t.closest('button,[role=slider]')) { e.preventDefault(); toggle(); } if (e.key === 'Escape') { if (st.kTo) expand(false); else back(); } if (st.kTo && !t.closest('[role=slider]')) { if (e.key === 'ArrowRight') step(1); if (e.key === 'ArrowLeft') step(-1); } });
  const aim = [.2, .3]; let aimT = -1e4; addEventListener('pointermove', e => { aim[0] = clamp((e.clientX - B.left) / B.width * 2 - 1, -1.2, 1.2); aim[1] = clamp(1 - (e.clientY - B.top) / B.height * 2, -1.2, 1.2); aimT = performance.now(); }, true);

  /* ---------- glass parts ---------- */
  if (kept.glass) for (const k of ['bend', 'fringe', 'frost']) if (kept.glass[k] >= 0) BY.glass.P[k] = kept.glass[k];
  let B = screen_.getBoundingClientRect(); screen_.classList.toggle('noglass', !BY.glass.real);
  BY.glass(mini, { rim: 22, height: 20, depth: 18 }); BY.glass(tabs, { rim: 24, height: 22, depth: 20 }); BY.glass(lens, { rim: 24, height: 17, depth: 9, curve: 2.4, blur: 0, saturate: 1.1 });
  for (const id of ['#back', '#more']) BY.glass($(id), { rim: 17, height: 16, depth: 14, blur: .8 }); BY.glass($('#menu'), { rim: 24, height: 22, depth: 20, blur: 5 }); BY.glass($('#toast'), { rim: 18, height: 16, depth: 16, blur: 2.5 });
  // traced by melt.js, since they sit on its canvas
  const traced = [[$('.tools'), { rim: 24, height: 24, depth: 26, curve: 3.4, blur: 1.6 }], [$('#queue'), { rim: 30, height: 30, depth: 30, curve: 4, blur: 16 }], [$('#mag'), { rim: 66, height: 36, depth: 16, curve: 2, blur: 0 }]];
  let gl = null; try { gl = new BY.Melt($('#bg')); } catch (e) { console.warn('Player glass off:', e.message); } traced.forEach(([el, o]) => (gl ? el.classList.add('glass') : BY.glass(el, o)));

  /* ---------- cover textures, the last few kept ---------- */
  const texs = new Map(); function tex(a) {
    if (!gl) return null; const sp = isSp(a); let t = texs.get(a); if (t) { texs.delete(a); texs.set(a, t); return t.t || t.wash; } t = { wash: gl.texture(washOf(a)) }; texs.set(a, t); if (!sp) BY.art(a).then(src => { if (texs.get(a) === t) t.t = gl.texture(src); }).catch(() => {});
    if (texs.size > 6) for (const [k, v] of texs) { if (k === show.album || k === show.other || k === a) continue; if (v.t) gl.free(v.t); gl.free(v.wash); texs.delete(k); break; } return t.wash;
  }

  /* ---------- start ---------- */
  const byId = new Map(); try { const recs = await Promise.race([BY.songs.all(), sleep(4000).then(() => [])]); if (recs.length) await shelve(recs.sort((a, b) => a.at - b.at || a.n - b.n)); } catch (e) { console.warn('No saved music:', e.message); }
  albums.forEach(a => a.tracks.forEach(t => byId.set(t.id, { album: a, track: t }))); lists.forEach(l => { if (!l.star) l.sample = true; });
  if (Array.isArray(kept.lists) && kept.lists[0]?.star) lists = kept.lists.map(l => ({ title: String(l.title), star: l.star, colors: l.colors, sample: l.sample, items: (l.ids || []).map(i => byId.get(i)).filter(Boolean) })); lists.forEach(dressList);
  BY.genres[BY.genres.length - 1] = ['Imported', '#5a5f6e']; relook(); if (own().length) { st.q = itemsOf(own()[0]); st.qi = 0; st.from = own()[0].title; } else st.pos = 21;
  home(); library(); search(); settings(); screen_.classList.toggle('cd', st.cd); light();
  const scrub = slider($('#scrub'), { label: 'Position in song', min: 0, max: len, step: .1, key: 5, quiet: true, text: mmss, get: () => clamp(st.pos / len() + st.glide) * len(), set: v => { st.glide = 0; st.pos = v; }, commit: v => seekTo(v) });
  show.album = cur().album; tex(show.album); ui(); go('home');

  /* ---------- frame ---------- */
  let last = performance.now(), T = 0, statusOld = ''; const qNow = { o: 0 };
  function frame(now) {
    const dt = clamp((now - last) / 1000, .001, .05); last = now; if (!calm) T += dt; B = screen_.getBoundingClientRect(); const W = screen_.offsetWidth, H = screen_.offsetHeight, sc = W / B.width, ease = r => 1 - Math.exp(-dt * r);
    const idle = now - aimT > 2600 && !calm, q = ease(idle ? 1.1 : 6); st.tilt[0] += ((idle ? Math.sin(T * .33) * .6 : aim[0]) - st.tilt[0]) * q; st.tilt[1] += ((idle ? Math.sin(T * .24 + 1) * .4 + .2 : aim[1]) - st.tilt[1]) * q;
    if (st.ready && !scrub.held) st.pos = deck.pos; st.fr = clamp(st.pos / len() + st.glide); st.glide -= st.glide * ease(11); if (st.glide < .001) st.glide = 0; if (st.k > 0) { scrub.sync(); $('#tEl').textContent = mmss(st.pos); $('#tRe').textContent = '-' + mmss(len() - st.pos); }
    // tab lens: a drop of clear glass that travels, then settles into the grey pill
    { L.w = (tabs.offsetWidth - 10) / 4; const i = tb.findIndex(b => b.dataset.p === st.page); if (!L.down) { L.to = tabX(i); hov = i; } if (!L.init) { L.x = L.to; L.init = 1; } L.v += ((L.to - L.x) * 420 - L.v * 32) * dt; L.x += L.v * dt; if (calm) { L.x = L.to; L.v = 0; } const act = L.down || Math.abs(L.to - L.x) > 2 || now < (L.until || 0) ? 1 : 0; L.a += (act - L.a) * ease(act ? 22 : 9); L.s += ((L.down ? 1.22 : 1) - L.s) * ease(13); const sq = clamp(Math.abs(L.v) / 2600, 0, .28);
      if (!lens.style.width || L.ow !== L.w) { L.ow = L.w; lens.style.width = Math.round(L.w) + 'px'; } lens.style.transform = `translateX(${L.x.toFixed(2)}px) scale(${(L.s * (1 + sq)).toFixed(3)},${(L.s * (1 - sq * .7)).toFixed(3)})`; lens.style.opacity = L.a < .01 ? 0 : L.a.toFixed(3); lens.style.visibility = L.a < .01 ? 'hidden' : 'visible'; pill.style.transform = `translateX(${(L.x - 5).toFixed(2)}px)`; pill.style.opacity = 1 - L.a; tb.forEach((b, j) => b.classList.toggle('sel', j === hov)); }
    // the disc takes a moment to get up to speed, and to stop
    st.disc += (+st.cd - st.disc) * ease(calm ? 99 : 9); if (Math.abs(+st.cd - st.disc) < .004) st.disc = +st.cd; st.rpm += ((st.playing && !calm ? .8 : 0) - st.rpm) * ease(2.6); st.kick -= st.kick * ease(4.5); st.spin = (st.spin + (st.rpm + st.kick) * dt) % 6.283185; st.jv -= (st.jolt * 81 + st.jv * 18) * dt; st.jolt += st.jv * dt; if (Math.abs(st.jolt) + Math.abs(st.jv) < .003) st.jolt = st.jv = 0; if (st.cd) $('#miniArt').style.transform = isSp(cur().album) ? '' : `rotate(${st.spin.toFixed(3)}rad)`; else if (st.disc) $('#miniArt').style.transform = '';
    // the player opens as one movement: the small cover grows, then melts
    if (!st.kHold) { st.kv += ((st.kTo - st.k) * 230 - st.kv * 27) * dt; st.k += st.kv * dt; if (calm || Math.abs(st.kTo - st.k) + Math.abs(st.kv) < .002) { st.k = st.kTo; st.kv = 0; } } const k = clamp(st.k), vis_ = k > .002;
    np.style.visibility = vis_ ? 'visible' : 'hidden'; const dk = $('#dock'); mini.style.opacity = clamp(1 - k * 5); mini.style.visibility = k > .2 ? 'hidden' : ''; if (st.refocus && k < .15) { st.refocus = false; $('#miniOpen').focus({ preventScroll: true, focusVisible: false }); } tabs.style.transform = `translateY(${k * 130}px)`; if (k > 0) lens.style.opacity = 0;
    // status bar and handle stay readable over the picture behind them
    const over = k > .5 ? show.album : st.stack && $('#detail').scrollTop < W * .7 ? st.stack : null, col = over && !(isSp(over) && !dark()) ? (over.topDark ? '#fff' : '#0b0b0f') : ''; if (col !== statusOld) { statusOld = col; $('#status').style.color = $('#grab').style.color = col; }
    if (vis_) {
      const t = dk.offsetTop, l = dk.offsetLeft, b = H - t - 60; np.style.clipPath = k > .998 ? 'none' : `inset(${mix(t, 0, k)}px ${mix(l, 0, k)}px ${mix(b, 0, k)}px ${mix(l, 0, k)}px round ${mix(30, 50, k)}px)`; np.style.opacity = clamp(k * 7); const ct = $('#ctl'); ct.style.transform = `translateY(${(1 - k) * 150}px)`; ct.style.opacity = clamp(k * 2.4 - 1.2);
      st.pull += ((st.playing ? 1 : .8) - st.pull) * ease(calm ? 99 : 5.5); if (show.drag) show.v = 0; else if (show.x || show.v) { show.v = (show.v || 0) - (show.x * 144 + (show.v || 0) * 23) * dt; show.x += show.v * dt; if (Math.abs(show.x) + Math.abs(show.v) * .05 < .002 || calm) { show.x = show.v = 0; show.other = null; } }
      const top = Math.max(4, $('#grab').offsetTop - 6), cy0 = ct.offsetTop, full = Math.min(W / 2, (cy0 + 44 - top) / 2), a = show.album, o = show.other, slack = Math.max(0, cy0 - 20 - top - full * 2), geo = (al, x) => { const sp = isSp(al), z0 = sp || !lab ? 1 : st.disc, h = sp ? Math.min(W / 2 - 34, (cy0 - 26 - top - 26) / 2) : full * st.pull, y = sp ? top + 30 + (cy0 - 26 - top - 30) / 2 : top + full + slack * .3; return [mix(l + mix(30, 33, z0), W / 2, k) + x * W, mix(t + 30, y, k), mix(mix(30, 21, z0), h, k)]; };
      const J = st.jolt * k, A = geo(a, show.x - J * .09), O = o && geo(o, show.x + show.bo); mag.a += ((mag.on ? 1 : 0) - mag.a) * ease(mag.on ? 16 : 11); mag.x += (mag.tx - mag.x) * ease(24); mag.y += (mag.ty - mag.y) * ease(24); const mg_ = $('#mag'); mg_.style.opacity = mag.a.toFixed(3); mg_.style.transform = `translate(${mag.x - 68}px,${mag.y - 68}px) scale(${(.5 + .5 * mag.a).toFixed(3)})`;
      if (gl) {
        gl.scene({ w: W, h: H, dpr: Math.min(2, devicePixelRatio || 1), a: A, ta: tex(a), plainA: isSp(a) || !texs.get(a)?.t ? 1 : Math.max(st.disc, Math.min(1, Math.abs(J) * 1.2)), b: O, tb: o && tex(o), plainB: o && (isSp(o) || !texs.get(o)?.t ? 1 : st.disc), melt: lab ? 1 : clamp(k * 1.5 - .5), row: lab ? 1 - smooth(clamp(k * 1.6)) : 0, theme: dark() ? [0, 0, 0] : [1, 1, 1], fade: dark() ? [mix(H, cy0 - 230, k), mix(H * 1.2, cy0 + 175, k)] : [mix(H, cy0 - 215, k), mix(H * 1.2, cy0 + 190, k)], time: T });
        if (st.disc > 0) { const R = Math.min(W / 2 - 24, (cy0 - 26 - top - 26) / 2), y = top + 30 + (cy0 - 26 - top - 30) / 2; gl.discs([[a, show.x], o && [o, show.x + show.bo]].filter(d => d && !isSp(d[0])).map(([al, x]) => ({ x: mix(l + 33, W / 2, k) + (x - J * .05) * W, y: mix(t + 30, y, k), r: mix(21, R, k) * (.9 + .1 * st.disc) * (1 - Math.abs(J) * .1), rx: -st.tilt[1] * .16 * k, ry: st.tilt[0] * .2 * k - J * .9, spin: st.spin + x * W / R, tex: texs.get(al)?.t, alpha: st.disc }))); }
        const qo = +getComputedStyle($('#queue')).opacity, boxes = []; for (const [el, op] of traced) { const on = el.id === 'queue' ? qo : el.id === 'mag' ? mag.a : clamp(k * 2.4 - 1.2) * (el.className.includes('tools') ? 1 : 1 - qo); if (on < .01) continue; const r = el.getBoundingClientRect(), z = r.width * sc / el.offsetWidth, s = op.s || (op.s = BY.glass.shape(el)); boxes.push({ ...op, x: (r.left - B.left) * sc, y: (r.top - B.top) * sc, w: r.width * sc, h: r.height * sc, rx: s.rx * z, ry: s.ry * z, n: s.n, rim: op.rim * z, height: op.height * z, depth: op.depth * z, on }); }
        gl.glass(boxes, [BY.glass.P.bend, BY.glass.P.fringe, BY.glass.P.frost]);
      }
      $$('.sleeve').forEach((im, i) => { const al = i ? o : a, on = al && isSp(al), g = on && geo(al, 0); im.hidden = !on; if (!on) return; if (im.dataset.u !== al.id) { im.dataset.u = al.id; im.src = al.url; } const z = Math.round(geo(al, 0)[2] / mix(21, 1, 0)) && Math.min(W / 2 - 34, (cy0 - 26 - top - 26) / 2) * 2; im.style.width = z + 'px'; im.style.opacity = clamp(1 - Math.abs(show.x + (i ? show.bo : 0)) * 2.2); im.style.transform = `translate(${g[0] - z / 2}px,${g[1] - z / 2}px) scale(${g[2] * 2 / z})`; });
      { const e = $('#queue').classList.contains('on') ? .12 : 1; qNow.o += (e - qNow.o) * ease(14); for (const s of ['.who', '#scrub', '.times', '.trans']) $('#ctl ' + s).style.opacity = qNow.o > .995 ? '' : qNow.o < .13 ? 0 : qNow.o.toFixed(2); }
    }
    requestAnimationFrame(loop);
  }
  function loop(n) { try { frame(n); } catch (e) { console.error(e); requestAnimationFrame(loop); } }
  Object.assign(BY, { st, show, importFiles, player: () => deck }); let sawOpen = false; const oldToggle = $('#play').onclick; $('#play').onclick = () => { if (sawOpen) tried('open'); sawOpen = true; oldToggle(); };
  requestAnimationFrame(loop);
})();
