(function () {
  const BY = window.BY, $ = s => document.querySelector(s), $$ = s => [...document.querySelectorAll(s)];
  const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v)), mix = (a, b, k) => a + (b - a) * k, TAU = Math.PI * 2;
  const smooth = k => { k = clamp(k); return k * k * (3 - 2 * k); };
  const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const mmss = s => { s = Math.max(0, s | 0); return (s / 60 | 0) + ':' + String(s % 60).padStart(2, '0'); };
  const calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const REV = 1.6;                                   // seconds of music in one turn of the disc
  const phone = $('#phone'), screen_ = $('#screen'), strip = $('#strip');
  const buzz = ms => { try { navigator.vibrate && navigator.vibrate(ms); } catch (e) {} };
  const tried = k => { const li = document.querySelector(`[data-t="${k}"]`); if (li) li.classList.add('did'); };

  const albums = BY.albums; albums.forEach(prep);
  function prep(a) {
    a.tracks.forEach(t => { t.dur = t.buffer ? t.buffer.duration : BY.trackSeconds(t); });
    a.total = a.tracks.reduce((s, t) => s + t.dur, 0); let c = 0; a.starts = a.tracks.map(t => { const s = c; c += t.dur; return s; });
    a.bands = new Float32Array(Math.min(14, a.tracks.length - 1)); for (let i = 0; i < a.bands.length; i++) a.bands[i] = a.starts[i + 1] / a.total;
  }

  const st = { on: false, screen: 0, x: 0, xv: 0, album: null, ti: 0, playing: false, ready: false, phase: '', omega: 0, spin: 0, flip: 0, flipTo: 0, sel: -1,
    push: [0, 0], drop: 0, busy: false, repeat: 'off', shuffle: false, order: null, filter: 'all', out: 'usb', pos: 0, focus: 0, lit: .55, litTo: .55 };
  const rack = { pos: 1, to: 1, v: 0, drag: null, list: albums.slice(), last: 1 };
  let deck = null, metal = null, pick = null, fly = null;

  /* ---------- knobs ---------- */
  const pct = v => Math.round(v) + '%', db = v => (v > 0 ? '+' : '') + Math.round(v) + ' dB';
  const K = {
    kBass: { min: -12, max: 12, def: 0, step: 1, fmt: db }, kTreble: { min: -12, max: 12, def: 0, step: 1, fmt: db }, kMech: { min: 0, max: 100, def: 60, step: 5, fmt: pct },
    kGrain: { min: 0, max: 100, def: 55, step: 5, fmt: pct }, kFilm: { min: 0, max: 100, def: 75, step: 5, fmt: pct }, kTilt: { min: 0, max: 100, def: 60, step: 5, fmt: pct },
  };
  let saved = {}; try { saved = JSON.parse(localStorage.getItem('bysmuth-finish') || '{}'); } catch (e) {}
  for (const id in K) K[id].v = ['kGrain', 'kFilm', 'kTilt', 'kMech'].includes(id) && Number.isFinite(saved[id]) ? clamp(saved[id], 0, 100) : K[id].def;
  function setKnob(id, v, quiet) {
    const k = K[id], old = k.v; k.v = clamp(Math.round(v / k.step) * k.step, k.min, k.max); const el = $('#' + id);
    el.setAttribute('aria-valuemin', k.min); el.setAttribute('aria-valuemax', k.max); el.setAttribute('aria-valuenow', k.v); el.setAttribute('aria-valuetext', k.fmt(k.v));
    el.parentNode.querySelector('output').textContent = k.fmt(k.v);
    if (!quiet && k.v !== old) { deck && deck.sfx('tick'); buzz(4); if (id === 'kBass' || id === 'kTreble') tried('tone'); try { localStorage.setItem('bysmuth-finish', JSON.stringify(Object.fromEntries(Object.entries(K).map(([a, b]) => [a, b.v])))); } catch (e) {} }
    if (deck) { const sp = st.album && st.album.kind === 'spotify', t = deck.ctx.currentTime; deck.bass.gain.setTargetAtTime(sp ? 0 : K.kBass.v, t, .02); deck.treble.gain.setTargetAtTime(sp ? 0 : K.kTreble.v, t, .02); deck.fx.gain.setTargetAtTime(K.kMech.v / 100 * .85, t, .02); }
    signal();
  }
  for (const id in K) {
    const el = $('#' + id); let d = null;
    el.addEventListener('pointerdown', e => { if (el.getAttribute('aria-disabled') === 'true') return hint2('Spotify plays through its own app, so these stay flat.'); el.setPointerCapture(e.pointerId); d = { y: e.clientY, x: e.clientX, v: K[id].v }; });
    el.addEventListener('pointermove', e => { if (d) { const k = K[id]; setKnob(id, d.v + ((d.y - e.clientY) + (e.clientX - d.x)) / 170 * (k.max - k.min)); } });
    const end = () => { d = null; }; el.addEventListener('pointerup', end); el.addEventListener('pointercancel', end);
    el.addEventListener('dblclick', () => setKnob(id, K[id].def));
    el.addEventListener('keydown', e => { if (el.getAttribute('aria-disabled') === 'true') return; const s = { ArrowUp: 1, ArrowRight: 1, ArrowDown: -1, ArrowLeft: -1 }[e.key]; if (s) { e.preventDefault(); e.stopPropagation(); setKnob(id, K[id].v + s * K[id].step); } });
    el.addEventListener('wheel', e => { e.preventDefault(); if (el.getAttribute('aria-disabled') !== 'true') setKnob(id, K[id].v - Math.sign(e.deltaY) * K[id].step); }, { passive: false });
  }

  /* ---------- signal path: says plainly when sound is and is not lossless ---------- */
  let why2 = 0;
  function hint2(t) { $('#why').textContent = t; clearTimeout(why2); why2 = setTimeout(signal, 2600); }
  function signal() {
    const a = st.album, sp = a && a.kind === 'spotify', tone = K.kBass.v || K.kTreble.v, lossy = a && !sp && !a.bits;
    for (const id of ['kBass', 'kTreble']) { $('#' + id).setAttribute('aria-disabled', !!sp); $('#' + id).parentNode.classList.toggle('locked', !!sp); }
    let v, w, src, mid, out;
    const O = { usb: a && a.bits ? `USB DAC, ${a.bits}-bit ${a.khz} kHz` : 'USB DAC', wired: '48 kHz, Android mixer', bt: 'LDAC, up to 990 kbps' }[st.out];
    if (!a) { v = 'No signal'; w = 'Load a disc to see where the sound goes.'; src = 'None'; mid = tone ? 'Tone controls on' : 'Untouched'; out = { usb: 'USB DAC', wired: 'Headphones', bt: 'Bluetooth' }[st.out]; }
    else if (sp) { v = 'Set by Spotify'; w = 'Spotify plays through its own app. Bysmuth sends commands and never touches the sound.'; src = 'Spotify app'; mid = 'Not visible to Bysmuth'; out = 'Chosen in Spotify'; }
    else {
      src = BY.fmtLabel(a); mid = tone ? 'Tone controls on' : 'Untouched'; out = O;
      if (lossy) { v = 'Lossy file'; w = `${a.fmt} drops detail when it is made. No output can put it back.`; }
      else if (st.out === 'bt') { v = 'Not lossless'; w = 'Bluetooth compresses the sound again on its way out.'; }
      else if (tone) { v = 'Lossless, adjusted'; w = 'Bass or treble is changing the samples. Set both to 0 dB for bit-perfect.'; }
      else if (st.out === 'wired') { v = a.khz === 48 ? 'Lossless' : 'Lossless, resampled'; w = a.khz === 48 ? 'The file already matches the phone at 48 kHz.' : `Android converts ${a.khz} kHz to 48 kHz for this output.`; mid = a.khz === 48 ? mid : 'Resampled'; }
      else { v = 'Bit-perfect'; w = 'Every sample in the file reaches the DAC unchanged.'; }
    }
    $('#verdict').textContent = v; $('#why').textContent = w; $('#pSrc').textContent = src; $('#pMid').textContent = mid; $('#pOut').textContent = out;
  }

  /* ---------- segmented switches ---------- */
  function segment(id, fn) {
    const el = $(id), bs = [...el.querySelectorAll('button')];
    const set = (i, quiet) => { bs.forEach((b, j) => { b.setAttribute('aria-checked', i === j); b.tabIndex = i === j ? 0 : -1; }); el.dataset.i = i; if (!quiet && deck) deck.sfx('key'); fn(bs[i].dataset.v); };
    bs.forEach((b, i) => { b.onclick = () => set(i); b.tabIndex = i ? -1 : 0; });
    el.addEventListener('keydown', e => { const s = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (!s) return; e.stopPropagation(); const i = (+(el.dataset.i || 0) + s + bs.length) % bs.length; set(i); bs[i].focus(); });
  }
  segment('#output', v => { st.out = v; signal(); });
  segment('#filter', v => { st.filter = v; refilter(); });
  function refilter(keep) {
    const cur = keep || rack.list[Math.round(rack.pos)]; rack.list = albums.filter(a => st.filter === 'all' || a.kind === st.filter);
    const i = Math.max(0, rack.list.indexOf(cur)); rack.pos = rack.to = i; rack.v = 0; focus(true); rows();
  }

  /* ---------- navigation ---------- */
  const NAMES = ['rack', 'deck', 'signal'];
  function go(name, quiet) {
    const i = NAMES.indexOf(name); if (i < 0) return; if (i !== st.screen && deck && !quiet) deck.sfx('key'); st.screen = i;
    $$('nav .key').forEach(b => b.dataset.go === name ? b.setAttribute('aria-current', 'page') : b.removeAttribute('aria-current'));
    $$('.scr').forEach((s, j) => { s.inert = j !== i; });
    if (st.on && location.hash !== '#' + name) { try { history.replaceState(null, '', '#' + name); } catch (e) {} }
    if (name === 'deck') light();
  }
  $$('nav .key').forEach(b => { b.onclick = () => go(b.dataset.go); });
  addEventListener('hashchange', () => st.on && go(location.hash.slice(1), true));
  let litT; function light() { st.litTo = 1; clearTimeout(litT); litT = setTimeout(() => { st.litTo = .55; }, 6000); }
  addEventListener('pointerdown', light, true);

  /* ---------- the rack ---------- */
  const cur = () => rack.list[clamp(Math.round(rack.pos), 0, rack.list.length - 1)];
  function focus(force) {
    const a = cur(); if (!a || (a === rack.shown && !force)) return; rack.shown = a;
    $('#rTitle').textContent = a.title; $('#rArtist').textContent = a.artist; $('#rFmt').textContent = a.kind === 'spotify' ? 'Plays through Spotify' : BY.fmtLabel(a);
    const c = $('#rackCover'); c.hidden = a.kind !== 'spotify'; if (!c.hidden) BY.cover(a, c);
    $('#loadBtn').textContent = a === st.album ? 'In deck' : 'Load';
  }
  const spindle = $('#spindle');
  const rackGeo = () => { const r = rectOf(spindle); return { ...r, cx: r.x + r.w / 2, cy: r.y + r.h / 2, R: Math.min(r.w * .385, r.h * .335) }; };
  function rackPose(o, g) {
    const s = smooth(Math.abs(o)), far = Math.max(Math.abs(o) - 1, 0), sg = Math.sign(o);
    const step = (g.h / 2 - g.R * 1.10) / 2.6;
    return { x: g.cx, y: g.cy + sg * (s * g.R * 1.13 + far * step), R: g.R * (1 - .05 * s - .03 * far), rx: mix(.26, 1.24, s) + st.tilt[1] * -.05, ry: st.tilt[0] * .16 * (1 - s * .5), alpha: clamp(3.5 - Math.abs(o)) };
  }
  spindle.addEventListener('pointerdown', e => {
    if (st.busy) return; spindle.setPointerCapture(e.pointerId); const p = local(e), g = rackGeo();
    rack.drag = { x: p.x, y: p.y, p0: rack.pos, lx: p.x, ly: p.y, t: performance.now(), vx: 0, vy: 0, mode: '', onDisc: Math.hypot(p.x - g.cx, (p.y - g.cy) / .97) < g.R, g }; rack.to = null; rack.v = 0;
  });
  spindle.addEventListener('pointermove', e => {
    const d = rack.drag; if (!d) return; const p = local(e), n = performance.now(), dt = Math.max(4, n - d.t);
    d.vx = mix(d.vx, (p.x - d.lx) / dt, .4); d.vy = mix(d.vy, (p.y - d.ly) / dt, .4); d.lx = p.x; d.ly = p.y; d.t = n; const dx = p.x - d.x, dy = p.y - d.y;
    if (!d.mode) {
      if (d.onDisc && Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * .9 && cur() !== st.album) { d.mode = 'pick'; const q = rackPose(Math.round(rack.pos) - rack.pos, d.g); pick = { a: cur(), ...q, tx: q.x, ty: q.y, gx: q.x - p.x, gy: q.y - p.y, vx: 0, vy: 0 }; rack.to = Math.round(rack.pos); deck.sfx('up'); buzz(12); }
      else if (Math.abs(dy) > 6 || Math.abs(dx) > 20) d.mode = 'scroll';
    }
    if (d.mode === 'scroll') rack.pos = clamp(d.p0 - dy / 66, -.4, rack.list.length - .6);
    if (d.mode === 'pick' && pick) { pick.tx = p.x + pick.gx; pick.ty = p.y + pick.gy; }
  });
  function rackUp(e) {
    const d = rack.drag; if (!d) return; rack.drag = null;
    if (d.mode === 'pick' && pick) {
      const s = rectOf($('#slot')), a = pick.a;
      if (e.type !== 'pointercancel' && (pick.ty > s.y - d.g.R * .95 || (d.vy > .7 && d.vy > Math.abs(d.vx)))) { tried('load'); insert(a, pick); }
      else { const f = { ...pick }, i = rack.list.indexOf(a); pick = null; fly = { a, ...f }; tween(320, k => { const q = rackPose(i - rack.pos, rackGeo()); for (const m of ['x', 'y', 'R', 'rx', 'ry']) fly[m] = mix(f[m], q[m], k); }).then(() => { fly = null; deck.sfx('up'); }); }
      return;
    }
    if (d.mode === 'scroll') { rack.to = clamp(Math.round(rack.pos - d.vy * 2.6), 0, rack.list.length - 1); return; }
    rack.to = Math.round(rack.pos); const g = d.g, off = d.y - g.cy;
    if (d.onDisc) load(cur()); else rack.to = clamp(Math.round(rack.pos) + Math.sign(off) * (1 + Math.max(0, Math.floor((Math.abs(off) - g.R * 1.25) / ((g.h / 2 - g.R * 1.1) / 2.6)))), 0, rack.list.length - 1);
  }
  spindle.addEventListener('pointerup', rackUp); spindle.addEventListener('pointercancel', rackUp);
  let wh = 0; spindle.addEventListener('wheel', e => { e.preventDefault(); wh += e.deltaY; if (Math.abs(wh) > 40) { rack.to = clamp(Math.round(rack.to ?? rack.pos) + Math.sign(wh), 0, rack.list.length - 1); wh = 0; } }, { passive: false });
  spindle.addEventListener('keydown', e => {
    const s = { ArrowDown: 1, ArrowUp: -1 }[e.key]; if (s) { e.preventDefault(); rack.to = clamp(Math.round(rack.to ?? rack.pos) + s, 0, rack.list.length - 1); }
    if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.stopPropagation(); load(cur()); }
  });
  $('#loadBtn').onclick = () => load(cur());
  function load(a, ti = 0) {
    if (!a || st.busy) return; if (a === st.album) { go('deck'); if (ti !== st.ti) setTrack(ti, true); return; }
    let i = rack.list.indexOf(a); const g = rackGeo(); insert(a, i >= 0 && !$('#spindle').hidden ? rackPose(i - rack.pos, g) : { x: g.cx, y: screen_.clientHeight * .4, R: screen_.clientWidth * .3, rx: .26, ry: 0 }, ti);
  }

  /* ---------- list and search ---------- */
  $('#viewBtn').onclick = () => { const on = $('#list').hidden; $('#list').hidden = !on; spindle.hidden = on; $('#viewBtn').setAttribute('aria-pressed', on); $('#viewBtn').textContent = on ? 'Stack' : 'List'; rows(); };
  $('#q').oninput = rows;
  function rows() {
    if ($('#list').hidden) return regather(); const q = $('#q').value.trim().toLowerCase(), has = s => s.toLowerCase().includes(q); let h = '';
    for (const a of rack.list) {
      const hits = q ? a.tracks.map((t, i) => [t, i]).filter(([t]) => has(t.name)) : [], i = albums.indexOf(a); if (q && !hits.length && !has(a.title) && !has(a.artist)) continue;
      if (!q || has(a.title) || has(a.artist)) h += `<button class="row" data-i="${i}"><i data-m="disc" data-a="${i}"></i><span><b>${esc(a.title)}</b><small>${esc(a.artist)}</small></span><em>${a.kind === 'spotify' ? 'Spotify' : a.bits ? `${esc(a.fmt)}<br>${a.bits}/${a.khz}` : esc(a.fmt)}</em></button>`;
      for (const [t, j] of hits) h += `<button class="row" data-i="${i}" data-t="${j}"><i data-m="disc" data-a="${i}"></i><span><b>${esc(t.name)}</b><small>Track ${j + 1} on ${esc(a.title)}</small></span><em>${mmss(t.dur)}</em></button>`;
    }
    $('#rows').innerHTML = h || `<p>${q ? 'Nothing matches. Try an artist, a disc or a track name.' : 'No discs here yet. Add files to make one.'}</p>`; regather();
  }
  $('#rows').onclick = e => { const b = e.target.closest('.row'); if (b) load(albums[+b.dataset.i], +(b.dataset.t || 0)); };

  /* ---------- your own files become a disc ---------- */
  $('#addBtn').onclick = () => $('#files').click();
  $('#files').onchange = e => { addFiles([...e.target.files]); e.target.value = ''; };
  addEventListener('dragover', e => e.preventDefault()); addEventListener('drop', e => { e.preventDefault(); if (st.on && e.dataTransfer.files.length) addFiles([...e.dataTransfer.files]); });
  async function addFiles(fs) {
    if (!fs.length || !deck) return; const by = new Map(), bad = []; go('rack', true);
    for (const [i, f] of fs.entries()) {
      $('#rTitle').textContent = `Reading ${i + 1} of ${fs.length}`; $('#rArtist').textContent = f.name; $('#rFmt').textContent = '';
      try { const t = await BY.readFile(f, deck.ctx), k = t.album || 'My files'; if (!by.has(k)) by.set(k, []); by.get(k).push(t); } catch (err) { bad.push(f.name); }
    }
    let first; for (const [title, ts] of by) {
      ts.sort((a, b) => a.no - b.no); const t = ts[0], a = { id: 'own' + Date.now() + Math.random(), kind: 'file', title, artist: t.artist || 'From this device', fmt: t.fmt, bits: t.fmt === 'MP3' ? 0 : t.bits || 0, khz: t.khz, plays: 0, cover: ts.map(x => x.cover).find(Boolean), tracks: ts.map(x => ({ name: x.title, by: x.artist, buffer: x.buffer })) };
      prep(a); albums.unshift(a); if (metal) a.tex = metal.art(BY.label(a)); first = first || a;
    }
    if (first) { tried('own'); refilter(first); }
    if (bad.length) { rack.shown = null; $('#rTitle').textContent = 'File not added'; $('#rArtist').textContent = bad[0]; $('#rFmt').textContent = 'This browser cannot decode it. Try FLAC, WAV or MP3.'; }
  }

  /* ---------- loading and ejecting ---------- */
  const anims = new Set(), ease = k => k < .5 ? 4 * k ** 3 : 1 - (-2 * k + 2) ** 3 / 2;
  const tween = (ms, fn, e = ease) => new Promise(r => { let t0 = 0; anims.add(n => { t0 = t0 || n; const k = clamp((n - t0) / (calm ? 1 : ms)); fn(e(k)); if (k >= 1) { r(); return true; } }); });
  const wait = ms => new Promise(r => setTimeout(r, ms));
  async function insert(a, from, ti = 0) {
    st.busy = true; screen_.classList.add('loading'); pick = null; const prevA = st.album; if (prevA) stopDeck();
    const f = { x: from.x, y: from.y, R: from.R, rx: from.rx, ry: from.ry }; fly = { a, ...f }; st.flying = a;
    const s = rectOf($('#slot')), my = s.y + s.h / 2, R = Math.min(f.R, s.w * .44); deck.sfx('motor'); $('#slot')._on = 1;
    await tween(430, k => { fly.x = mix(f.x, s.x + s.w / 2, k); fly.y = mix(f.y, my - R * .30, k); fly.R = mix(f.R, R, k); fly.rx = mix(f.rx, 1.33, k); fly.ry = mix(f.ry, 0, k); });
    fly.floor = my; const y1 = fly.y; await tween(430, k => { fly.y = mix(y1, my + R * .42, k); }, k => k * k);
    deck.sfx('clunk'); buzz(25); fly = null; $('#slot')._on = 0; heatAt(s.x + s.w / 2, s.y, .9, 60);
    st.album = a; st.flying = null; st.drop = 1; st.flip = st.flipTo = 0; st.spin = 0; st.omega = 0; st.pos = 0; st.order = null; st.phase = 'reading'; screen_.classList.remove('loading'); setAlbumUI(); go('deck', true); focus(true);
    await wait(calm ? 0 : 240); await tween(420, k => { st.drop = 1 - k; }, k => 1 - (1 - k) ** 3); deck.sfx('clunk'); buzz(15);
    deck.sfx('spin'); const t0 = performance.now(), n = a.tracks.length;
    const count = setInterval(() => { $('#tBy').textContent = `${Math.min(n, 1 + ((performance.now() - t0) / 170 | 0))} tracks found`; }, 90);
    await Promise.all([setTrack(ti, false), wait(calm ? 200 : 1150)]); clearInterval(count); st.phase = ''; st.busy = false;
    if (a.kind === 'spotify') { tried('spotify'); say('Press play. Keys only for Spotify.', 6000); } else { st.playing = true; }
    nowUI();
  }
  function stopDeck() { st.playing = false; st.ready = false; st.album = null; st.token = {}; deck.unload(); $('#tracks').hidden || toggleTracks(false); }
  async function eject() {
    if (!st.album || st.busy) return; st.busy = true; st.playing = false; const w0 = st.omega; deck.sfx('motor'); await tween(260, k => { st.omega = w0 * (1 - k); }); await tween(300, k => { st.drop = k; }); deck.sfx('clunk');
    const a = st.album; stopDeck(); st.drop = 0; setAlbumUI(); const i = rack.list.indexOf(a); if (i >= 0) { rack.pos = rack.to = i; } focus(true); go('rack', true); st.busy = false;
  }
  $('#eject').onclick = eject;

  /* ---------- playback ---------- */
  async function setTrack(i, play, pos = 0) {
    const a = st.album; if (!a) return; const tk = st.token = {}; st.ti = i; st.ready = false; deck.unload(); st.pos = pos; if (play) st.playing = true; nowUI();
    const b = await BY.renderTrack(a.tracks[i]); if (tk !== st.token) return; deck.load(b, pos); st.ready = true;
    const nx = nextIndex(1); if (nx >= 0 && nx !== i) setTimeout(() => tk === st.token && BY.renderTrack(a.tracks[nx]), 900);
  }
  function nextIndex(d, auto) {
    const n = st.album.tracks.length; if (auto && st.repeat === 'track') return st.ti;
    if (st.shuffle) { if (!st.order || st.order.length !== n) { st.order = [...Array(n).keys()].sort(() => Math.random() - .5); } const o = st.order, k = o.indexOf(st.ti) + d; return k < n && k >= 0 ? o[k] : st.repeat === 'off' ? -1 : o[(k + n) % n]; }
    const k = st.ti + d; return k >= 0 && k < n ? k : st.repeat === 'off' ? -1 : (k + n) % n;
  }
  const step = d => { if (!st.album || st.busy) return; if (d < 0 && st.pos > 3) return seekTo(0); const i = nextIndex(d); if (i < 0) return d < 0 ? seekTo(0) : say('Last track on this disc'); setTrack(i, st.playing); };
  $('#prev').onclick = () => step(-1); $('#next').onclick = () => step(1);
  $('#play').onclick = () => { if (!st.album) return go('rack'); if (st.busy) return; if (deck.ended) seekTo(0); st.playing = !st.playing; nowUI(); };
  function seekTo(p) { st.pos = p; deck.seek(p); }
  function onEnd() { if (!st.album || finger) return; st.album.plays = Math.min(1, (st.album.plays || 0) + (st.album.kind === 'file' ? .06 : 0)); const i = nextIndex(1, true); if (i < 0) { st.playing = false; nowUI(); say('End of disc'); } else setTrack(i, true); }

  let sayT = 0; function say(t, ms = 2600) { $('#tBy').textContent = t; sayT = performance.now() + ms; }
  function setAlbumUI() {
    const a = st.album, sp = a && a.kind === 'spotify'; screen_.classList.toggle('loaded', !!a); $('#cover').hidden = $('#openSp').hidden = !sp; $('#spec').hidden = !!sp; if (sp) BY.cover(a, $('#cover'));
    if (metal && a && !a.tex && !sp) a.tex = metal.art(BY.label(a)); trackList(); nowUI(); signal(); for (const k of ['kBass', 'kTreble']) setKnob(k, K[k].v, true);
  }
  function nowUI() {
    const a = st.album, t = a && a.tracks[st.ti];
    $('#deckHead').textContent = !a ? 'No disc' : st.phase === 'reading' ? 'Reading disc' : st.playing ? 'Now Playing' : 'Paused';
    $('#tNo').textContent = a ? String(st.ti + 1).padStart(2, '0') : ''; $('#tName').textContent = a ? t.name : 'Pick a disc from the rack';
    if (performance.now() > sayT || !a) $('#tBy').textContent = a ? `${t.by || a.artist}, ${a.title}` : 'Or press play to go there';
    $('#playIcon').setAttribute('d', st.playing ? 'M6 5h4.5v14H6zM13.5 5H18v14h-4.5z' : 'M6 4l15 8-15 8z'); $('#play').setAttribute('aria-label', st.playing ? 'Pause' : 'Play');
    for (const id of ['eject', 'flipBtn', 'prev', 'next', 'trkBtn', 'seek']) $('#' + id).disabled = !a; $$('#tracks [data-i]').forEach(b => b.setAttribute('aria-current', +b.dataset.i === st.ti));
  }
  $('#openSp').onclick = () => say('In the app, this opens Spotify', 3200);
  const seek = $('#seek'); let seeking = false;
  seek.addEventListener('input', () => { seeking = true; st.pos = +seek.value; if (st.album && st.album.kind === 'file') deck.seek(st.pos); });
  seek.addEventListener('change', () => { seekTo(+seek.value); seeking = false; });

  function trackList() {
    const a = st.album; $('#tracks').innerHTML = !a ? '' : a.tracks.map((t, i) => `<button data-i="${i}"><span>${i + 1}</span><span>${esc(t.name)}</span><span>${mmss(t.dur)}</span></button>`).join('') + `<div class="modes"><button data-m2="repeat" aria-pressed="${st.repeat !== 'off'}">Repeat ${st.repeat}</button><button data-m2="shuffle" aria-pressed="${st.shuffle}">Shuffle ${st.shuffle ? 'on' : 'off'}</button></div>`;
  }
  $('#tracks').onclick = e => {
    const b = e.target.closest('button'); if (!b || st.busy) return; deck.sfx('tick');
    if (b.dataset.i) { setTrack(+b.dataset.i, true); return; }
    if (b.dataset.m2 === 'repeat') st.repeat = { off: 'disc', disc: 'track', track: 'off' }[st.repeat]; else { st.shuffle = !st.shuffle; st.order = null; } trackList(); nowUI();
  };
  function toggleTracks(on = $('#tracks').hidden) {
    const d = $('#disp'), w = $('#dispWrap'), p = $('#pitWrap'); $('#tracks').hidden = !on; d.style.setProperty('--open', w.offsetHeight + 12 + p.offsetHeight + 'px'); d.classList.toggle('open', on); $('#trkBtn').setAttribute('aria-pressed', on); $('#pit').inert = on;
  }
  $('#trkBtn').onclick = () => toggleTracks();
  $('.now').addEventListener('click', e => { if (st.album && !e.target.closest('button')) toggleTracks(); });
  function flip() { if (!st.album || st.busy) return; st.flipTo = st.flipTo ? 0 : 1; deck.sfx('flip'); $('#flipBtn').setAttribute('aria-pressed', !!st.flipTo); if (st.flipTo) { tried('flip'); say(st.album.kind === 'file' ? 'Each ring is a track. Press one' : 'Spotify tracks: use the keys', 4200); } }
  $('#flipBtn').onclick = flip;

  /* ---------- hands on the disc ---------- */
  const pit = $('#pit'); let finger = null, tap = { t: 0 };
  const discGeo = () => { const r = rectOf(pit); return { x: r.x + r.w / 2, y: r.y + r.h / 2, R: Math.min(r.w, r.h) * .5 - 36 }; };
  const bandAt = r => { const a = st.album, z = clamp((r - .40) / .57, 0, .999); let b = 0; for (const s of a.bands) if (z > s) b++; return b; };
  pit.addEventListener('pointerdown', e => {
    if (!st.album || st.busy) return; const g = discGeo(), p = local(e), x = p.x - g.x, y = p.y - g.y, r = Math.hypot(x, y) / g.R; if (r > 1.03) return; pit.setPointerCapture(e.pointerId);
    finger = { ang: Math.atan2(y, x), lx: x / g.R, ly: -y / g.R, t: performance.now(), t0: performance.now(), x0: p.x, y0: p.y, moved: 0, w: 0, acc: 0, r, pick: st.flipTo === 1 && st.album.kind === 'file', free: st.album.kind === 'spotify' };
    if (finger.pick) { st.sel = bandAt(r); ringName(); } buzz(8);
  });
  const ringName = () => { say(`Ring ${st.sel + 1}: ${st.album.tracks[st.sel].name}`, 4000); deck.sfx('tick'); };
  pit.addEventListener('pointermove', e => {
    const f = finger; if (!f) return; const g = discGeo(), p = local(e), x = p.x - g.x, y = p.y - g.y; f.moved = Math.max(f.moved, Math.hypot(p.x - f.x0, p.y - f.y0)); f.lx = x / g.R; f.ly = -y / g.R; f.r = Math.hypot(x, y) / g.R;
    if (f.pick) { const b = bandAt(f.r); if (b !== st.sel) { st.sel = b; ringName(); buzz(5); } return; }
    let d = Math.atan2(y, x) - f.ang; d -= TAU * Math.round(d / TAU); f.ang += d; if (f.r > .12) f.acc += d;
    if (!f.free && f.moved > 26) tried('stop');
  });
  function pitUp(e) {
    const f = finger; if (!f) return; finger = null; const n = performance.now(), quick = n - f.t0 < 260 && f.moved < 10;
    if (quick && n - tap.t < 380) { tap.t = 0; st.sel = -1; clearTimeout(tap.h); return flip(); }
    tap.t = quick ? n : 0;
    if (f.pick) { const s = st.sel; const doit = () => { st.sel = -1; if (e.type !== 'pointercancel' && s >= 0 && st.album) { sayT = 0; setTrack(s, true); } }; quick ? tap.h = setTimeout(doit, 390) : doit(); return; }
    if (f.free && f.moved > 20) say('Spotify plays from the keys only', 3000); else if (!f.free && n - f.t0 > 500) tried('stop');
  }
  pit.addEventListener('pointerup', pitUp); pit.addEventListener('pointercancel', pitUp);

  addEventListener('keydown', e => {
    if (!st.on || e.target.matches('input') || e.metaKey || e.ctrlKey || e.altKey) return;
    if (e.key === ' ' && !e.target.closest('button,[role=slider]')) { e.preventDefault(); $('#play').click(); }
    if (st.screen === 1 && !e.target.closest('[role=radio],[role=slider]')) { if (e.key === 'ArrowRight') step(1); if (e.key === 'ArrowLeft') step(-1); }
    if (e.key === 'f' && st.screen === 1) flip();
  });

  /* ---------- light, heat, pressing ---------- */
  st.tilt = [0.15, 0.2]; const aim = [0.15, 0.2]; let aimT = -1e4, box0 = screen_.getBoundingClientRect();
  const local = e => ({ x: e.clientX - box0.left, y: e.clientY - box0.top });
  const rectOf = el => { const r = el.getBoundingClientRect(); return { x: r.left - box0.left, y: r.top - box0.top, w: r.width, h: r.height }; };
  const HW = 72, HH = 156; let heat = new Float32Array(HW * HH), heat2 = new Float32Array(HW * HH); const heatPx = new Uint8Array(HW * HH);
  function heatAt(x, y, amt, rad) {
    const sx = HW / box0.width, sy = HH / box0.height, cx = x * sx, cy = y * sy, rx = rad * sx, ry = rad * sy;
    for (let j = Math.max(0, cy - ry * 2 | 0); j <= Math.min(HH - 1, cy + ry * 2); j++) for (let i = Math.max(0, cx - rx * 2 | 0); i <= Math.min(HW - 1, cx + rx * 2); i++) { const d = ((i - cx) / rx) ** 2 + ((j - cy) / ry) ** 2, k = j * HW + i, v = amt * Math.exp(-d * 1.8); heat[k] = Math.min(1, heat[k] + v * (1 - heat[k])); }
  }
  let hand = null, rub = 0;
  addEventListener('pointermove', e => {
    const p = local(e), nx = (p.x - box0.width / 2) / (box0.width * .5), ny = -(p.y - box0.height / 2) / (box0.height * .5);
    if (!gyro) { aim[0] = clamp(nx, -1.3, 1.3); aim[1] = clamp(ny, -1.3, 1.3); aimT = performance.now(); }
    if (p.x < 0 || p.y < 0 || p.x > box0.width || p.y > box0.height) { hand = null; return; }
    const down = e.buttons > 0 || e.pointerType === 'touch';
    if (hand) { const L = Math.hypot(p.x - hand.x, p.y - hand.y), n = Math.min(24, Math.ceil(L / 9)); for (let i = 1; i <= n; i++) heatAt(mix(hand.x, p.x, i / n), mix(hand.y, p.y, i / n), down ? .17 : .045, down ? 21 : 17); if (down && st.on) { rub += L; if (rub > 900) tried('rub'); } }
    hand = p;
  }, true);
  addEventListener('pointerdown', e => { const p = local(e); hand = p; heatAt(p.x, p.y, .5, 24); const k = e.target.closest('.key'); if (k && !k.disabled) { k._dn = true; deck && deck.sfx('key'); buzz(8); } }, true);
  const lift = () => { $$('.key').forEach(k => { k._dn = false; }); }; addEventListener('pointerup', lift, true); addEventListener('pointercancel', lift, true);
  let gyro = false; addEventListener('deviceorientation', e => { if (e.gamma == null || (!e.gamma && !e.beta)) return; gyro = true; aim[0] = clamp(e.gamma / 26, -1.3, 1.3); aim[1] = clamp((e.beta - 42) / 26, -1.3, 1.3); aimT = performance.now(); });

  /* ---------- parts drawn under the HTML ---------- */
  let parts = [];
  function regather() {
    parts = $$('#screen [data-m]').map((el, i) => ({ el, m: el.dataset.m, n: +el.dataset.n || (el.dataset.m === 'key' ? 4 : 3), w: +el.dataset.w || 3, r: +(el.dataset.r ?? 8), seed: +el.dataset.s || 0, scr: el.closest('.scr'), clip: el.closest('.scroll'), nav: !!el.closest('nav'), press: 0, on: 0, lv: el.id === 'pit' || el.id === 'power' ? new Float32Array(16) : null }));
  }
  function drawPart(p, f, alpha = 1) {
    if (p.el.hidden || !p.el.offsetParent) return; const r = rectOf(p.el); if (r.x > f.w || r.x + r.w < 0 || r.y > f.h || r.y + r.h < 0 || r.w < 2) return;
    if (p.clip) { const c = rectOf(p.clip); if (r.y > c.y + c.h || r.y + r.h < c.y) return; metal.clip(c); }
    if (p.m === 'disc') {
      const a = p.el.dataset.live ? st.album : albums[+p.el.dataset.a]; if (a) metal.disc({ x: r.x + r.w / 2, y: r.y + r.h / 2, R: r.w / 2, rx: .1, ry: 0, spin: p.el.dataset.live ? st.spin : 0, play: p.el.dataset.live ? frac() : 0, ox: a.plays || 0, smoke: a.kind === 'spotify', art: a.kind === 'spotify' ? null : tex(a), alpha });
    } else {
      const el = p.el; p.press += ((el._dn ? 1 : 0) - p.press) * .35; const on = el.getAttribute('aria-pressed') === 'true' || el.hasAttribute('aria-current') || el._on || (el.id === 'play' && st.playing) ? 1 : 0; p.on += (on - p.on) * .16;
      const k = K[el.id], o = { n: p.n, w: p.w, r: p.r, seed: p.seed, press: p.press, on: p.on, alpha: alpha * (el.disabled ? .55 : 1), lv: p.lv, lit: st.lit };
      if (k) o.val = (k.v - k.min) / (k.max - k.min); if (el.id === 'pit') { o.circ = discGeo().R + 5; o.val = st.album ? 0 : .3; }
      metal.part(p.m, r, o);
    }
    if (p.clip) metal.clip(null);
  }
  const tex = a => a.tex || (a.tex = metal.art(BY.label(a)));
  const frac = () => { const a = st.album; if (!a) return 0; return clamp((a.starts[st.ti] + st.pos) / a.total, 0, 1); };
  const look = a => ({ smoke: a.kind === 'spotify', art: a.kind === 'spotify' ? null : tex(a), ox: a.plays || 0, bands: a.bands });

  /* ---------- spectrum on the display ---------- */
  const spec = $('#spec'), sx = spec.getContext('2d'); let bars = new Array(24).fill(0), lv = new Array(24).fill(0);
  function drawSpec() {
    const w = spec.clientWidth, h = spec.clientHeight, d = Math.min(2, devicePixelRatio || 1); if (!w) return; if (spec.width !== Math.round(w * d)) { spec.width = Math.round(w * d); spec.height = Math.round(h * d); } sx.setTransform(d, 0, 0, d, 0, 0); sx.clearRect(0, 0, w, h);
    const n = bars.length, cw = w / n, rowsN = 6, rh = h / rowsN; for (let i = 0; i < n; i++) { const v = Math.round(bars[i] * rowsN); for (let j = 0; j < rowsN; j++) { sx.fillStyle = j < v ? '#d9f7ec' : 'rgba(143,196,189,.14)'; sx.fillRect(i * cw, h - (j + 1) * rh, cw - 2, rh - 1.5); } }
  }

  /* ---------- frame ---------- */
  let last = performance.now(), boot = { k: 0, a: 1 }, slow = 0, dprCap = 2, tNow = 0;
  function step_(now) {
    const dt = Math.min(.05, Math.max(.001, (now - last) / 1000)); last = now; tNow += dt; box0 = screen_.getBoundingClientRect(); const f = finger;
    // tilt: follow the pointer or the phone, drift a little when left alone
    const idle = now - aimT > 2600 && !calm, tk = K.kTilt.v / 60, gx = idle ? Math.sin(tNow * .33) * .55 : aim[0], gy = idle ? Math.sin(tNow * .24 + 1) * .4 + .15 : aim[1]; const q = 1 - Math.exp(-dt * (idle ? 1.1 : 6));
    st.tilt[0] += (gx * tk - st.tilt[0]) * q; st.tilt[1] += (gy * tk - st.tilt[1]) * q; st.lit += (st.litTo - st.lit) * (1 - Math.exp(-dt * 4));
    for (const a of [...anims]) if (a(now)) anims.delete(a);
    // heat spreads and cools
    { const c = Math.exp(-dt * .62), a = Math.min(.2, dt * 4.2); for (let y = 0; y < HH; y++) for (let x = 0; x < HW; x++) { const i = y * HW + x, h = heat[i]; const s = (x ? heat[i - 1] : h) + (x < HW - 1 ? heat[i + 1] : h) + (y ? heat[i - HW] : h) + (y < HH - 1 ? heat[i + HW] : h); heat2[i] = Math.max(0, (h + (s - 4 * h) * a) * c - dt * .012); heatPx[i] = heat2[i] * 255; } [heat, heat2] = [heat2, heat]; }
    // strip slides between screens
    st.xv += ((st.screen - st.x) * 210 - st.xv * 25) * dt; st.x += st.xv * dt; if (calm || Math.abs(st.screen - st.x) + Math.abs(st.xv) < .0006) { st.x = st.screen; st.xv = 0; } strip.style.transform = `translate3d(${-st.x * 100}%,0,0)`;
    // rack spring and detents
    if (!rack.drag || rack.drag.mode === 'pick') { if (rack.to != null) { rack.v += ((rack.to - rack.pos) * 150 - rack.v * 21) * dt; rack.pos += rack.v * dt; if (Math.abs(rack.to - rack.pos) + Math.abs(rack.v) < .001) { rack.pos = rack.to; rack.v = 0; } } }
    const ri = Math.round(rack.pos); if (ri !== rack.last) { rack.last = ri; if (deck && st.on && st.screen === 0) { deck.sfx('tick'); buzz(5); } focus(); }
    if (pick) { const kx = 1 - Math.exp(-dt * 20), px = pick.x, py = pick.y; pick.x += (pick.tx - pick.x) * kx; pick.y += (pick.ty - pick.y) * kx; pick.vx = mix(pick.vx, (pick.x - px) / dt, .2); pick.vy = mix(pick.vy, (pick.y - py) / dt, .2); pick.ry += (clamp(-pick.vx / 1500, -.7, .7) + st.tilt[0] * .1 - pick.ry) * .2; const s = rectOf($('#slot')), near = smooth(1 - (s.y - pick.y - pick.R * .5) / (pick.R * 1.4)); pick.rx += (mix(.12, 1.05, near) + clamp(pick.vy / 1800, -.4, .4) - pick.rx) * .2; $('#slot')._on = near > .25 ? 1 : 0; }
    // platter: a finger holds it, the motor pulls it back to speed
    const file = st.album && st.album.kind === 'file';
    if (f && !f.pick && file) { const w = f.acc / (TAU / REV) / dt; f.w += (w - f.w) * (1 - Math.exp(-dt * 38)); st.omega = Math.abs(f.w) < .03 ? 0 : f.w; if (!calm || f.moved > 4) st.spin += f.acc; f.acc = 0; }
    else { const to = st.phase === 'reading' && st.drop === 0 ? 1.5 : st.playing && st.album ? 1 : 0; st.omega += (to - st.omega) * (1 - Math.exp(-dt * (to ? 3.6 : 6))); if (Math.abs(st.omega) < .004 && !to) st.omega = 0; if (!calm) st.spin += st.omega * TAU / REV * dt; }
    st.flip += (st.flipTo - st.flip) * (1 - Math.exp(-dt * 9)); if (Math.abs(st.flipTo - st.flip) < .001) st.flip = st.flipTo;
    const pz = 1 - Math.exp(-dt * 14); st.push[0] += ((f ? f.lx : 0) - st.push[0]) * pz; st.push[1] += ((f ? f.ly : 0) - st.push[1]) * pz;
    if (deck && st.album) {
      const steady = Math.abs(st.omega - 1) < .01 && !f ? 1 : st.omega; deck.tick(st.ready && st.phase !== 'reading' ? (file ? steady : st.playing ? 1 : 0) : 0); if (st.ready && !seeking) st.pos = deck.pos;
      const d = st.album.tracks[st.ti].dur; if (!seeking) { seek.max = d; seek.value = st.pos; } seek.style.setProperty('--p', st.pos / d * 100 + '%'); $('#tEl').textContent = mmss(st.pos); $('#tRe').textContent = '-' + mmss(d - st.pos);
      if (sayT && now > sayT && st.phase !== 'reading') { sayT = 0; nowUI(); }
    } else { $('#tEl').textContent = '0:00'; $('#tRe').textContent = '0:00'; seek.value = 0; seek.style.setProperty('--p', '0%'); }
    // your files light the crystal; Spotify's audio is never analysed, so its disc gets a slow drift
    const src = deck && file && st.ready && Math.abs(st.omega) > .02 ? deck.levels(24) : lv.map(() => 0); bars = bars.map((b, i) => Math.max(src[i], b - dt * 2.4)); if (st.screen === 1 && !spec.hidden) drawSpec();
    if (metal) draw(now, dt);
  }

  function draw(now, dt) {
    const f = { w: box0.width, h: box0.height, dpr: Math.min(dprCap, devicePixelRatio || 1), time: calm ? 0 : tNow, tilt: st.tilt, grain: K.kGrain.v / 55, film: K.kFilm.v / 75 };
    metal.begin(f, heatPx); metal.sheet(); const S = parts.filter(p => p.scr || p.nav);
    if (boot.k < 1 && !st.on) { drawBoot(f, dt); return; }
    for (const p of S) if (p.el.id === 'pit') { for (let k = 0; k < 8; k++) { const i = k * 3, v = (bars[i] + bars[i + 1] + bars[i + 2]) / 3, to = st.album && st.album.kind === 'spotify' && st.playing && !calm ? .28 + .28 * Math.sin(tNow * .5 - k * .45) : v; p.lv[k] += (to - p.lv[k]) * .3; } drawPart(p, f); }
    // discs standing in the rack, far ones first
    if (st.x < .99 && !spindle.hidden) {
      const g = rackGeo(), L = rack.list.map((a, i) => [a, i - rack.pos]).filter(([a, o]) => Math.abs(o) < 3.5).sort((p, q) => Math.abs(q[1]) - Math.abs(p[1])); metal.clip({ x: 0, y: g.y - 10, w: f.w, h: g.h + 20 });
      for (const [a, o] of L) { if ((pick && pick.a === a) || (fly && fly.a === a) || st.flying === a) continue; const d = { ...rackPose(o, g), ...look(a), thick: 3 }; if (a === st.album) { d.alpha *= .22; } metal.shadow(d, 0, 12, .20, .40 * d.alpha); metal.disc({ ...d, play: 0, spin: a.burned ? .1 : 0 }); } metal.clip(null);
    }
    // the disc on the spindle
    if (st.album && st.x > .01 && st.x < 1.99) {
      const g = discGeo(), up = st.drop, fl = Math.sin(st.flip * Math.PI), d = { x: g.x, y: g.y, R: g.R * (1 + up * .32 + fl * .06), rx: st.tilt[1] * -.10 + st.push[1] * .13 + up * .2, ry: st.tilt[0] * .12 + st.push[0] * .13 + st.flip * Math.PI, spin: st.spin * (st.flip > .5 ? 1 : 1), play: st.phase === 'reading' ? 0 : Math.max(.004, frac()), sel: st.sel, alpha: 1 - smooth(up * 1.05), ...look(st.album), ox: .1 };
      metal.shadow(d, 2 + fl * 6, 5 + up * 26 + fl * 14, .06 + up * .2 + fl * .12, .5 * d.alpha); metal.disc(d);
    }
    for (const p of S) if (p.el.id !== 'pit') drawPart(p, f);
    for (const d of [pick, fly]) if (d) { if (d.floor) metal.clip({ x: 0, y: 0, w: f.w, h: d.floor }); metal.shadow(d, 4, 22, .22, .42); metal.disc({ ...d, ...look(d.a), alpha: 1, thick: 3, play: 0, spin: d.a.burned ? .1 : 0 }); if (d.floor) metal.clip(null); }
    if (boot.a > .002) drawBoot(f, dt);
  }
  function drawBoot(f, dt) {
    const p = parts.find(p => p.el.id === 'power'); if (!p) return; const t = boot.t ? (performance.now() - boot.t) / 1000 : -1;
    for (let k = 0; k < 16; k++) p.lv[k] = t < 0 ? (calm ? 0 : .16 * Math.sin(tNow * .8 - k * .5)) : 1.9 * smooth((t - .08 - k * .12) / .5) * (1 - .3 * smooth((t - 1.4) / .7));
    const z = 1 + boot.k * 1.25, w = f.w * z, h = f.h * z; metal.part('pit', { x: (f.w - w) / 2, y: (f.h - h) / 2, w, h }, { n: p.n, w: p.w * z, r: 34 * z, seed: 2, alpha: boot.a, lv: p.lv });
  }

  /* ---------- power on ---------- */
  $('#power').onclick = async () => {
    if (boot.t) return; try { deck = new BY.Deck(); deck.ctx.resume(); } catch (e) { $('#powerTxt').textContent = 'Sound is blocked in this browser'; return; }
    deck.onend = onEnd; window.BY.st = st; window.BY.deck = deck; for (const k in K) setKnob(k, K[k].v, true); boot.t = performance.now(); deck.sfx('boot'); $('#power').classList.add('go');
    BY.renderTrack(cur().tracks[0]); await wait(calm ? 50 : 1500); st.on = true; screen_.classList.add('on'); const h = location.hash.slice(1); go(NAMES.includes(h) ? h : 'rack', true); st.x = st.screen;
    await tween(650, k => { boot.k = k; boot.a = 1 - smooth((k - .15) / .85); }); $('#power').hidden = true; boot.a = 0; spindle.focus({ preventScroll: true });
  };

  function fail(e) { console.warn('Metal renderer off:', e.message); metal = null; screen_.classList.add('nogl'); }
  function loop(now) { try { step_(now); } catch (e) { console.error(e); } requestAnimationFrame(loop); }
  // keep music moving between tracks while the page is hidden
  setInterval(() => { if (document.hidden && deck && st.album) { last = performance.now(); deck.tick(st.ready && st.playing ? 1 : 0); st.pos = deck.pos; } }, 400);

  regather(); for (const k in K) setKnob(k, K[k].v, true); setAlbumUI(); refilter(albums[4]); go('rack', true); signal();
  const fonts = ['800 40px Saira', '300 40px Saira', "400 40px 'Covered By Your Grace'", '450 20px Handjet'].map(f => document.fonts.load(f).catch(() => {}));
  Promise.race([Promise.all(fonts), wait(2500)]).then(() => { if (metal) albums.forEach(a => { if (a.kind === 'file' && !a.cover) { a.tex = metal.art(BY.label(a)); } }); });
  try { metal = new BY.Metal($('#gl'), HW, HH); } catch (e) { fail(e); }
  requestAnimationFrame(loop);
})();
