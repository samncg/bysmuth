/* Sound.
   1. renderTrack: synthesises the sample music in a worker, so nothing is downloaded.
   2. Deck: one audio element that streams a file through bass and treble.
   3. readFile: tags and cover from the listener's own files, without loading them whole.
   4. songs, keep: remembers imported files and settings in this browser. */
(function () {
  const BY = (window.BY = window.BY || {});
  const SR = 44100, mtof = m => 440 * 2 ** ((m - 69) / 12);

  /* ---------- styles: 16-step patterns, x hit, g ghost ---------- */
  const STYLE = {
    dnb: { k: ['x.........x.....', 'x..x......x.....'], s: ['....x..g.g..x...', '....x.......x..g'], h: 'x.x.x.x.x.x.x.x.', o: '..............x.', sn: 'snare', swing: 0, bass: 'roll', arp: 4, padCut: 1500, secs: 62 },
    trip: { k: ['x......x..x.....', 'x.....x...x....x'], s: ['....x.......x...', '....x..g....x..g'], h: 'x.gxx.x.x.gxx.x.', o: '................', sn: 'snare', swing: .16, bass: 'long', arp: 2, padCut: 950, secs: 58 },
    garage: { k: ['x.....x...x.....', 'x.........x..x..'], s: ['....x.......x...', '....x..g....x...'], h: '..x...x...x...xg', o: '..x.......x.....', sn: 'clap', swing: .2, bass: 'stab', arp: 4, padCut: 1700, secs: 60 },
    house: { k: ['x...x...x...x...', 'x...x...x...x..g'], s: ['....x.......x...', '....x.......x...'], h: 'g.g.g.gxg.g.g.gx', o: '..x...x...x...x.', sn: 'clap', swing: .08, bass: 'off', arp: 4, padCut: 1300, secs: 60 },
    breaks: { k: ['x..x..x...x..x..', 'x.x.......x..x..'], s: ['....x..g.g..x...', '....x..g.x..x.g.'], h: 'x.x.x.x.x.x.x.x.', o: '......x.........', sn: 'snare', swing: .05, bass: 'roll', arp: 4, padCut: 1900, secs: 56 },
    ambient: { k: ['................'], s: ['................'], h: '................', o: '................', sn: 'rim', swing: 0, bass: 'long', arp: 1, padCut: 800, secs: 64 },
  };
  const bpmOf = t => t.bpm + (t.seed % 5) - 2;
  const barsOf = (t, s, bar) => Math.round((s.secs + (t.seed * 7) % 17) / bar / 4) * 4;
  BY.trackSeconds = t => { const s = STYLE[t.style], bar = 240 / bpmOf(t); return barsOf(t, s, bar) * bar + 2; };

  /* The synth. Self-contained so it can run in a worker; every note only costs
     its own length. Returns [left, right]. */
  function synth(job) {
    const { t, st, bpm, bars, SR } = job, TAU = Math.PI * 2, beat = 60 / bpm, bar = beat * 4, s16 = beat / 4, N = Math.ceil((bars * bar + 2) * SR), amb = t.style === 'ambient';
    const F = () => new Float32Array(N), L = F(), R = F(), mL = F(), mR = F(), rv = F(), dl = F();   // out, music bus, reverb and delay sends
    const rng = seed => { let a = seed * 7919 + 13; return () => { a = (a + 0x6D2B79F5) | 0; let x = Math.imul(a ^ (a >>> 15), 1 | a); x = (x + Math.imul(x ^ (x >>> 7), 61 | x)) ^ x; return ((x ^ (x >>> 14)) >>> 0) / 4294967296; }; };
    const r = rng(t.seed), rn = rng(99), mtof = m => 440 * 2 ** ((m - 69) / 12);
    const TB = new Float32Array(4097); for (let i = 0; i < 4097; i++) TB[i] = Math.sin(i / 4096 * TAU); const sin = p => TB[((p - Math.floor(p)) * 4096) | 0];
    const saw = (p, d) => { let v = 2 * p - 1; if (p < d) { const x = p / d; v -= x + x - x * x - 1; } else if (p > 1 - d) { const x = (p - 1) / d; v -= x * x + x + x + 1; } return v; };
    // drums
    const mk = (sec, f) => { const n = sec * SR | 0, a = new Float32Array(n), s = { p: 0, l: 0, b: 0, c: 0 }; for (let i = 0; i < n; i++) a[i] = f(i / SR, s) * Math.min(1, (n - i) / 200); return a; }, nz = () => rn() * 2 - 1;
    const K = {
      kick: mk(.42, (x, s) => { s.p += (46 + 150 * Math.exp(-x * 34)) / SR; return Math.tanh(1.5 * Math.sin(s.p * TAU) * Math.exp(-x * 7.5)) + (x < .004 ? nz() * .25 : 0); }),
      snare: mk(.28, (x, s) => { const n = nz(), h = n - s.l * .55; s.l = n; return h * .5 * Math.exp(-x * 19) + .5 * Math.sin(TAU * (182 * x - Math.exp(-x * 60))) * Math.exp(-x * 24); }),
      clap: mk(.3, (x, s) => { s.b += .35 * (nz() - s.b); s.c += .06 * (s.b - s.c); return (s.b - s.c) * (x < .03 ? Math.exp(-(x % .01) * 260) : Math.exp(-(x - .03) * 20)) * 1.3; }),
      hat: mk(.09, (x, s) => { const n = nz(), h = n - s.l; s.l = n; return h * .30 * Math.exp(-x * 70); }),
      open: mk(.3, (x, s) => { const n = nz(), h = n - s.l; s.l = n; return h * .22 * Math.exp(-x * 13); }),
      rim: mk(.06, x => .5 * Math.sin(TAU * 1720 * x) * Math.exp(-x * 90)),
    };
    const hit = (b, at, v, pan = 0) => { const o = at * SR | 0, a = v * (1 - Math.max(0, pan)), c = v * (1 + Math.min(0, pan)); for (let i = 0; i < b.length && o + i < N; i++) { L[o + i] += b[i] * a; R[o + i] += b[i] * c; rv[o + i] += b[i] * v * .07; } };
    const duck = new Float32Array(N).fill(1);

    const Q = { m9: [0, 7, 10, 14, 15], M9: [0, 7, 11, 14, 16], m7: [0, 7, 10, 15], M7: [0, 7, 11, 16], sus: [0, 7, 10, 14, 17] };
    const PROG = [[[0, 'm9'], [-4, 'M9'], [3, 'M7'], [-2, 'sus']], [[0, 'm9'], [5, 'm7'], [-4, 'M9'], [-2, 'sus']], [[-4, 'M9'], [-2, 'sus'], [0, 'm9'], [0, 'm7']], [[0, 'm7'], [3, 'M9'], [5, 'm9'], [-4, 'M7']], [[0, 'm9'], [-5, 'm7'], [-4, 'M9'], [3, 'M7']]];
    const root = t.root + [0, 2, -3, 5, -1][t.seed % 5], prog = PROG[(r() * PROG.length) | 0], kp = st.k[(r() * st.k.length) | 0], sp = st.s[(r() * st.s.length) | 0];
    const sect = b => { const x = b / bars; return x < .14 ? 0 : x < .46 ? 1 : x < .60 ? 2 : x < .92 ? 3 : 4; };   // intro, groove, break, full, outro
    const motif = [0, 1].map(() => Array.from({ length: 8 }, () => r() < .55 ? [0, 3, 5, 7, 10, 12, 15][(r() * 7) | 0] : null)), swing = i => (i % 2 ? st.swing * s16 : 0), lfo = .07 + r() * .05;

    // chord pad: detuned saws through a slowly moving two-pole filter
    const pad = (t0, notes, cut, pk) => {
      const o = t0 * SR | 0, n = Math.min(N - o, bar * 1.24 * SR | 0), V = []; notes.forEach((m, i) => { const pan = (i / (notes.length - 1) - .5) * .9; for (const c of [-7, 8]) V.push({ d: mtof(m + c / 100) / SR, p: r(), l: .5 - pan * .5, r: .5 + pan * .5 }); });
      let a1 = 0, a2 = 0, b1 = 0, b2 = 0, g = 0; const up = bar * .22 * SR, dn = bar * .85 * SR, e = bar * 1.22 * SR;
      for (let i = 0; i < n; i++) {
        if (!(i & 63)) g = 1 - Math.exp(-TAU * cut * (1 + .45 * sin(lfo * (o + i) / SR)) / SR); let x = 0, y = 0; for (const v of V) { v.p += v.d; if (v.p >= 1) v.p--; const s = saw(v.p, v.d); x += s * v.l; y += s * v.r; }
        a1 += g * (x - a1); a2 += g * (a1 - a2); b1 += g * (y - b1); b2 += g * (b1 - b2); const w = pk * (i < up ? i / up : i > dn ? Math.max(0, 1 - (i - dn) / (e - dn)) : 1); mL[o + i] += a2 * w; mR[o + i] += b2 * w; rv[o + i] += (a2 + b2) * w * .32;
      }
    };
    // glassy two-operator bell
    const bell = (at, m, v, len, pan) => { const o = at * SR | 0, f = mtof(m) / SR, n = Math.min(N - o, len * 1.6 * SR | 0), k = Math.exp(-5 / (len * SR)), km = Math.exp(-9 / (len * SR)); let e = v, em = .26, p = 0, q = 0; for (let i = 0; i < n; i++) { p += f; q += f * 3.01; const s = sin(p + em * sin(q)) * e * Math.min(1, i / 90) * Math.min(1, (n - i) / 400); e *= k; em *= km; mL[o + i] += s * (1 - pan); mR[o + i] += s * (1 + pan); dl[o + i] += s * .6; rv[o + i] += s * .35; } };
    const lead = (at, m, v) => { const o = at * SR | 0, f = mtof(m) / SR, n = Math.min(N - o, beat * 1.3 * SR | 0), k = Math.exp(-4.2 / (beat * 1.1 * SR)); let e = v, p = 0, y = 0, z = 0; for (let i = 0; i < n; i++) { p += f; const ph = p - Math.floor(p), vib = p * 2 + .02 * sin(5.2 * i / SR), s = (saw(ph, f) - saw((ph + .5) % 1, f)) * .5 + .6 * sin(vib), c = .32 * Math.exp(-3 * i / n) + .06; y += c * (s - y); z += c * (y - z); const u = z * e * Math.min(1, i / 500) * Math.min(1, (n - i) / 600); e *= k; mL[o + i] += u; mR[o + i] += u; dl[o + i] += u * .7; rv[o + i] += u * .4; } };
    const bass = (at, m, len, v, c0) => { const o = at * SR | 0, f = mtof(m) / SR, n = Math.min(N - o, len * SR | 0); let p = 0, q = .3, s1 = 0, s2 = 0; for (let i = 0; i < n; i++) { p += f * .9966; q += f * 1.0052; if (p >= 1) p--; if (q >= 1) q--; const x = saw(p, f) + saw(q, f), g = 1 - Math.exp(-TAU * (110 + c0 * Math.exp(-4 * i / n)) / SR); s1 += g * (x - s1); s2 += g * (s1 - s2); const e = v * Math.min(1, i / 400) * Math.min(1, (n - i) / (n * .22)), u = (s2 * .8 + .85 * sin(f * i)) * e; L[o + i] += u; R[o + i] += u; } };

    for (let b = 0; b < bars; b++) {
      const t0 = b * bar, sec = sect(b), [deg, q] = prog[((b / (t.style === 'dnb' || t.style === 'breaks' ? 2 : 1)) | 0) % 4], ch = Q[q].map(n => root + 12 + deg + n), beats = sec === 1 || sec === 3, last = b % 4 === 3;
      pad(t0, ch, st.padCut * (sec === 2 ? 1.6 : 1), beats ? .13 : .19);
      if (sec !== 1 || t.style !== 'trip') for (let i = 0; i < 16; i += 4 / st.arp) { if (r() < (sec === 2 ? .15 : .40)) continue; bell(t0 + i * s16 + swing(i), ch[(i * 3 + b) % ch.length] + 12 * (1 + ((i >> 2) % 2)), .055 + r() * .035, amb ? 2.4 : .55, (r() - .5) * .8); }
      if ((sec === 2 || sec === 3) && !amb) motif[b % 4 === 2 ? 1 : 0].forEach((n, i) => { if (n !== null) lead(t0 + i * 2 * s16 + swing(i * 2), root + 24 + n, .15); });
      if (sec !== 0 || amb) { let m = root - 12 + deg; if (m < 30) m += 12; for (const [p, l] of { roll: [[0, 5], [6, 3], [10, 5]], long: [[0, 15]], stab: [[0, 2], [3, 1], [6, 3], [11, 2]], off: [[2, 2], [6, 2], [10, 2], [14, 2]] }[st.bass]) { if (sec === 2 && p) continue; bass(t0 + p * s16 + swing(p), m, l * s16, amb ? .16 : .30, st.bass === 'long' ? 220 : 620); } }
      if (beats || (sec === 0 && b >= bars * .07) || (sec === 2 && last)) for (let i = 0; i < 16; i++) {
        const at = t0 + i * s16 + swing(i), hv = .55 + r() * .3;
        if (beats) { if (kp[i] === 'x') { hit(K.kick, at, .92); const o = at * SR | 0, n = beat * .7 * SR | 0; for (let j = 0; j < n && o + j < N; j++) duck[o + j] = Math.min(duck[o + j], .5 + .5 * j / n); } if (sp[i] === 'x') hit(K[st.sn], at, .62); if (sp[i] === 'g') hit(K[st.sn], at, .16); if (last && i > 12 && r() < .45) hit(K.snare, at, .26); if (st.o[i] === 'x') hit(K.open, at, .5, .2); }
        if (st.h[i] === 'x') hit(K.hat, at, hv * (sec === 0 ? .6 : .95), -.25); if (st.h[i] === 'g') hit(K.hat, at, .26, .3);
      }
    }
    // ping-pong delay, three sixteenths
    { const D = Math.round(s16 * 3 * SR), A = new Float32Array(D), B = new Float32Array(D); let a = 0, b = 0, j = 0; for (let i = 0; i < N; i++) { const x = A[j], y = B[j]; a += .32 * (x - a); b += .32 * (y - b); A[j] = dl[i] + b * .52; B[j] = a * .82; mL[i] += a * .5; mR[i] += b * .5; rv[i] += (a + b) * .14; if (++j >= D) j = 0; } }
    // reverb: eight damped combs into three allpasses, per side
    { const fbk = amb ? .90 : .80, wet = amb ? .20 : .13; for (const [X, off] of [[mL, 0], [mR, 23]]) { const C = [1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617].map(n => ({ b: new Float32Array(n + off), i: 0, s: 0 })), P = [556, 441, 341].map(n => ({ b: new Float32Array(n + off), i: 0 })); for (let i = 0; i < N; i++) { const x = rv[i]; let y = 0; for (let k = 0; k < 8; k++) { const c = C[k], v = c.b[c.i]; c.s = v * .68 + c.s * .32; c.b[c.i] = x + c.s * fbk; if (++c.i >= c.b.length) c.i = 0; y += v; } for (let k = 0; k < 3; k++) { const p = P[k], v = p.b[p.i], w = y * .5; p.b[p.i] = y + v * .5; if (++p.i >= p.b.length) p.i = 0; y = v - w; } X[i] += y * wet; } } }
    let pk = 0; for (let i = 0; i < N; i++) { const d = duck[i]; L[i] = Math.tanh((L[i] + mL[i] * d) * .95); R[i] = Math.tanh((R[i] + mR[i] * d) * .95); const m = Math.max(Math.abs(L[i]), Math.abs(R[i])); if (m > pk) pk = m; }
    const g = .86 / (pk || 1), fi = SR * .02, fo = SR * 2.4; for (let i = 0; i < N; i++) { const v = g * (i < fi ? i / fi : i > N - fo ? (N - i) / fo : 1); L[i] *= v; R[i] *= v; }
    return [L, R];
  }

  const cache = new Map(), waiting = new Map(); let worker = null, nid = 0;
  try { worker = new Worker(URL.createObjectURL(new Blob([`const synth=${synth};onmessage=e=>{const o=synth(e.data.job);postMessage({id:e.data.id,o},o.map(a=>a.buffer))}`], { type: 'text/javascript' })));
    worker.onmessage = e => { waiting.get(e.data.id).ok(e.data.o); waiting.delete(e.data.id); };
    worker.onerror = () => { worker = null; for (const w of waiting.values()) w.ok(synth(w.job)); waiting.clear(); };
  } catch (e) { worker = null; }
  BY.renderTrack = function (t) {
    const key = t.style + t.seed; if (cache.has(key)) return cache.get(key);
    const st = STYLE[t.style], bpm = bpmOf(t), job = { t: { style: t.style, seed: t.seed, root: t.root }, st, bpm, bars: barsOf(t, st, 240 / bpm), SR };
    const p = new Promise(ok => { if (!worker) return setTimeout(() => ok(synth(job)), 20); const id = ++nid; waiting.set(id, { ok, job }); worker.postMessage({ id, job }); })
      .then(([l, r]) => { const b = new AudioBuffer({ length: l.length, numberOfChannels: 2, sampleRate: SR }); b.copyToChannel(l, 0); b.copyToChannel(r, 1); return b; });
    cache.set(key, p); if (cache.size > 5) cache.delete(cache.keys().next().value); return p;
  };

  /* ---------- playback: one audio element for everything, through bass and treble ---------- */
  function wav(b) {                          // sample tracks become ordinary files
    const n = b.length, o = new DataView(new ArrayBuffer(44 + n * 4)), t = (p, s) => [...s].forEach((c, i) => o.setUint8(p + i, c.charCodeAt(0))), L = b.getChannelData(0), R = b.getChannelData(1), f = v => Math.max(-1, Math.min(1, v)) * 32767;
    t(0, 'RIFF'); o.setUint32(4, 36 + n * 4, true); t(8, 'WAVEfmt '); o.setUint32(16, 16, true); o.setUint16(20, 1, true); o.setUint16(22, 2, true); o.setUint32(24, b.sampleRate, true); o.setUint32(28, b.sampleRate * 4, true); o.setUint16(32, 4, true); o.setUint16(34, 16, true); t(36, 'data'); o.setUint32(40, n * 4, true);
    const a = new Int16Array(o.buffer, 44); for (let i = 0; i < n; i++) { a[i * 2] = f(L[i]); a[i * 2 + 1] = f(R[i]); } return new Blob([o.buffer], { type: 'audio/wav' });
  }
  const urls = new Map();                    // the last few tracks, as object URLs
  BY.source = async t => {
    if (urls.has(t)) { const u = urls.get(t); urls.delete(t); urls.set(t, u); return u; } const u = URL.createObjectURL(t.file || wav(await BY.renderTrack(t))); urls.set(t, u);
    if (urls.size > 6) { const [k, v] = urls.entries().next().value; urls.delete(k); URL.revokeObjectURL(v); } return u;
  };
  BY.Deck = class {
    constructor() {
      const c = this.ctx = new (window.AudioContext || window.webkitAudioContext)({ latencyHint: 'playback' }), el = this.el = new Audio(); el.preload = 'auto';
      const shelf = (type, f) => { const n = c.createBiquadFilter(); n.type = type; n.frequency.value = f; return n; };
      this.bass = shelf('lowshelf', 140); this.treble = shelf('highshelf', 5200); this.out = c.createGain(); c.createMediaElementSource(el).connect(this.bass).connect(this.treble).connect(this.out).connect(c.destination);
      el.addEventListener('ended', () => this.onend && this.onend()); el.addEventListener('error', () => el.getAttribute('src') && this.onerror && this.onerror());
    }
    get pos() { return this.el.currentTime; } get dur() { return Number.isFinite(this.el.duration) ? this.el.duration : 0; }
    _fade(to, s) { const g = this.out.gain, t = this.ctx.currentTime; g.cancelScheduledValues(t); g.setValueAtTime(g.value, t); g.linearRampToValueAtTime(to, t + s); }
    load(url, pos = 0) { this.el.src = url; if (pos) this.el.currentTime = pos; }
    unload() { this.el.pause(); this.el.removeAttribute('src'); }
    play() { clearTimeout(this.t); this.ctx.resume(); this._fade(1, .05); return this.el.play().catch(e => { if (e.name !== 'AbortError') this.onerror && this.onerror(e); }); }
    pause() { this._fade(0, .09); clearTimeout(this.t); this.t = setTimeout(() => this.el.pause(), 110); }
    seek(p) { this.el.currentTime = Math.max(0, Math.min(p, (this.dur || p + 1) - .05)); }
  };

  /* ---------- reading the listener's files: tags only, never the whole file ---------- */
  const text = (u, enc = 'utf-8') => new TextDecoder(enc).decode(u).replace(/\0+$/, ''), slice = async (f, a, b) => new DataView(await f.slice(a, b).arrayBuffer()), at = (v, p, n) => new Uint8Array(v.buffer, v.byteOffset + p, Math.max(0, Math.min(n, v.byteLength - p))), four = (v, p) => String.fromCharCode(...at(v, p, 4));
  const num = s => parseInt(s) || 0;
  function picture(v) { let q = 4; const ml = v.getUint32(q), mime = text(at(v, q + 4, ml)); q += 4 + ml; q += 4 + v.getUint32(q) + 16; return new Blob([at(v, q + 4, v.getUint32(q)).slice()], { type: mime }); }
  function comments(v, q, o) {               // Vorbis comments: FLAC, Ogg and Opus
    const rd = () => { const n = v.getUint32(q, true); q += 4; const s = at(v, q, n); q += n; return s; }, m = {}; rd(); const n = v.getUint32(q, true); q += 4;
    for (let i = 0; i < n && q + 4 <= v.byteLength; i++) { const s = text(rd()), e = s.indexOf('='), k = s.slice(0, e).toLowerCase(); if (!(k in m)) m[k] = s.slice(e + 1); }
    Object.assign(o, { title: m.title, artist: m.artist, album: m.album, albumArtist: m.albumartist || m['album artist'], no: num(m.tracknumber), disc: num(m.discnumber) });
    if (m.metadata_block_picture && !o.pic) try { const b = Uint8Array.from(atob(m.metadata_block_picture), c => c.charCodeAt(0)); o.pic = picture(new DataView(b.buffer)); } catch (e) {}
  }
  async function flac(f, p, o) {
    o.fmt = 'FLAC'; p += 4; for (let i = 0; i < 128; i++) {
      const h = await slice(f, p, p + 4); if (h.byteLength < 4) break; const k = h.getUint8(0), len = h.getUint32(0) & 0xffffff, type = k & 127;
      if (type === 0 || type === 4 || (type === 6 && !o.pic)) { const v = await slice(f, p + 4, p + 4 + len); if (type === 0) { const x = v.getUint32(10), hz = x >>> 12; o.khz = hz / 1000; o.bits = ((x >>> 4) & 31) + 1; o.dur = ((x & 15) * 4294967296 + v.getUint32(14)) / hz; } else if (type === 4) comments(v, 0, o); else o.pic = picture(v); }
      p += 4 + len; if (k & 128) break;
    }
  }
  async function id3(f, o) {
    const syn = (v, p) => v.getUint8(p) << 21 | v.getUint8(p + 1) << 14 | v.getUint8(p + 2) << 7 | v.getUint8(p + 3), h = await slice(f, 0, 10), ver = h.getUint8(3), size = syn(h, 6), flags = h.getUint8(5); let v = await slice(f, 10, 10 + size);
    if (flags & 128 && ver < 4) { const u = new Uint8Array(v.buffer), r = new Uint8Array(u.length); let n = 0; for (let i = 0; i < u.length; i++) { r[n++] = u[i]; if (u[i] === 255 && u[i + 1] === 0) i++; } v = new DataView(r.buffer, 0, n); }
    let p = 0; const two = ver === 2, hd = two ? 6 : 10; if (flags & 64 && !two) p = ver === 4 ? syn(v, 0) : v.getUint32(0) + 4;
    const str = (a, n) => { const e = v.getUint8(a); return text(at(v, a + 1, n - 1), ['latin1', 'utf-16', 'utf-16be', 'utf-8'][e] || 'latin1').split('\0')[0].replace(/^\ufeff/, ''); };
    const K = { TIT2: 'title', TT2: 'title', TPE1: 'artist', TP1: 'artist', TPE2: 'albumArtist', TP2: 'albumArtist', TALB: 'album', TAL: 'album' };
    while (p + hd < v.byteLength) {
      const id = text(at(v, p, two ? 3 : 4)), n = two ? v.getUint32(p + 2) & 0xffffff : ver === 4 ? syn(v, p + 4) : v.getUint32(p + 4), a = p + hd; if (!/^[A-Z0-9]{3,4}$/.test(id) || !n || a + n > v.byteLength) break;
      if (K[id]) o[K[id]] = str(a, n); else if (id === 'TRCK' || id === 'TRK') o.no = num(str(a, n)); else if (id === 'TPOS' || id === 'TPA') o.disc = num(str(a, n));
      else if ((id === 'APIC' || id === 'PIC') && !o.pic) { const e = v.getUint8(a); let q = a + 1, m = 'image/jpeg'; if (two) { m = text(at(v, q, 3)) === 'PNG' ? 'image/png' : m; q += 3; } else { const s = q; while (v.getUint8(q)) q++; m = text(at(v, s, q - s)) || m; q++; } q++; if (e === 1 || e === 2) { while (v.getUint16(q)) q += 2; q += 2; } else { while (v.getUint8(q)) q++; q++; } o.pic = new Blob([at(v, q, a + n - q).slice()], { type: m }); }
      p = a + n;
    }
    return 10 + size;
  }
  async function mp4(f, o) {
    o.fmt = 'AAC'; let p = 0, moov; while (p + 8 < f.size) { const h = await slice(f, p, p + 16); let n = h.getUint32(0); if (n === 1 && h.byteLength >= 16) n = h.getUint32(8) * 4294967296 + h.getUint32(12); if (!n) n = f.size - p; if (four(h, 4) === 'moov') { moov = await slice(f, p + 8, p + n); break; } if (n < 8) break; p += n; } if (!moov) return;
    const kids = function* (v, a, b) { while (a + 8 <= b) { const n = v.getUint32(a); if (n < 8) return; yield [text(at(v, a + 4, 4), 'latin1'), a + 8, Math.min(b, a + n)]; a += n; } }, find = (v, a, b, path) => { if (!path.length) return [a, b]; for (const [k, s, e] of kids(v, a, b)) if (k === path[0]) return find(v, k === 'meta' ? s + 4 : s, e, path.slice(1)); };
    const sd = find(moov, 0, moov.byteLength, ['trak', 'mdia', 'minf', 'stbl', 'stsd']); if (sd) { const e = sd[0] + 8; o.khz = (moov.getUint32(e + 32) >>> 16) / 1000; if (four(moov, e + 4) === 'alac') { o.fmt = 'ALAC'; o.bits = moov.getUint16(e + 26); } }
    const il = find(moov, 0, moov.byteLength, ['udta', 'meta', 'ilst']); if (!il) return;
    for (const [k, s, e] of kids(moov, ...il)) { const d = s + 16, n = e - d; if (n < 1) continue; const K = { '©nam': 'title', '©ART': 'artist', aART: 'albumArtist', '©alb': 'album' }[k]; if (K) o[K] = text(at(moov, d, n)); else if (k === 'trkn') o.no = moov.getUint16(d + 2); else if (k === 'disk') o.disc = moov.getUint16(d + 2); else if (k === 'covr' && !o.pic) o.pic = new Blob([at(moov, d, moov.getUint32(s) - 16).slice()], { type: moov.getUint32(s + 8) === 14 ? 'image/png' : 'image/jpeg' }); }
  }
  async function ogg(f, o) {                 // the second packet holds the tags; it may span many pages
    const v = await slice(f, 0, 6e6); let p = 0, cur = [], packs = []; while (p + 27 < v.byteLength && packs.length < 2 && four(v, p) === 'OggS') { const n = v.getUint8(p + 26); let q = p + 27 + n; for (let i = 0; i < n; i++) { const l = v.getUint8(p + 27 + i); cur.push(at(v, q, l)); q += l; if (l < 255) { packs.push(cur); cur = []; } } p = q; }
    const j = a => { const u = new Uint8Array(a.reduce((s, x) => s + x.length, 0)); let i = 0; for (const x of a) { u.set(x, i); i += x.length; } return new DataView(u.buffer); }; o.fmt = 'Ogg'; if (packs.length < 2) return; const a = j(packs[0]), b = j(packs[1]); if (four(a, 0) === 'Opus') { o.fmt = 'Opus'; comments(b, 8, o); } else if (text(at(a, 1, 4)) === 'FLAC') { o.fmt = 'FLAC'; comments(b, 4, o); } else { o.khz = a.getUint32(12, true) / 1000; comments(b, 7, o); }
  }
  async function riff(f, o) { o.fmt = 'WAV'; let p = 12, rate = 0; for (let i = 0; i < 40 && p + 8 < f.size; i++) { const h = await slice(f, p, p + 8), k = four(h, 0), n = h.getUint32(4, true); if (k === 'fmt ') { const v = await slice(f, p + 8, p + 24); o.khz = v.getUint32(4, true) / 1000; rate = v.getUint32(8, true); o.bits = v.getUint16(14, true); } else if (k === 'data' && rate) o.dur = Math.min(n, f.size - p) / rate; else if (k === 'LIST') { const v = await slice(f, p + 8, p + 8 + n), M = { INAM: 'title', IART: 'artist', IPRD: 'album', ITRK: 'no' }; let q = 4; while (q + 8 < v.byteLength) { const t = four(v, q), l = v.getUint32(q + 4, true); if (M[t]) o[M[t]] = t === 'ITRK' ? num(text(at(v, q + 8, l))) : text(at(v, q + 8, l)); q += 8 + l + (l & 1); } } p += 8 + n + (n & 1); } }

  // can this browser play it, and how long is it?
  const probe = f => new Promise((ok, no) => { const a = new Audio(), u = URL.createObjectURL(f), end = (fn, v) => { clearTimeout(t); a.onloadedmetadata = a.onerror = null; a.removeAttribute('src'); URL.revokeObjectURL(u); fn(v); }, t = setTimeout(() => end(ok, 0), 12000); a.preload = 'metadata'; a.onloadedmetadata = () => end(ok, Number.isFinite(a.duration) ? a.duration : 0); a.onerror = () => end(no, new Error('unsupported')); a.src = u; });
  BY.isAudio = f => /\.(flac|mp3|m4a|m4b|aac|wav|wave|ogg|oga|opus|weba)$/i.test(f.name) || /^audio\//.test(f.type);
  BY.readFile = async f => {
    const o = {}; try {
      const m = await slice(f, 0, 12), k = m.byteLength > 11 ? four(m, 0) : '';
      if (k === 'fLaC') await flac(f, 0, o); else if (k.startsWith('ID3')) { const e = await id3(f, o), n = await slice(f, e, e + 4); if (n.byteLength > 3 && four(n, 0) === 'fLaC') await flac(f, e, o); else o.fmt = 'MP3'; }
      else if (k === 'RIFF') await riff(f, o); else if (k === 'OggS') await ogg(f, o); else if (four(m, 4) === 'ftyp') await mp4(f, o);
      else { o.fmt = /\.aac$/i.test(f.name) ? 'AAC' : 'MP3'; if (f.size > 128) { const v = await slice(f, f.size - 128, f.size); if (text(at(v, 0, 3)) === 'TAG') { const g = (a, n) => text(at(v, a, n), 'latin1').split('\0')[0].trim(); o.title = g(3, 30); o.artist = g(33, 30); o.album = g(63, 30); if (!v.getUint8(125)) o.no = v.getUint8(126); } } }
    } catch (e) { console.warn('Tags skipped:', f.name, e.message); }
    let dur; try { dur = await probe(f); } catch (e) { e.fmt = o.fmt; throw e; } const clean = s => (s || '').trim(), base = f.name.replace(/\.[^.]+$/, ''), nm = base.match(/^(\d{1,3})[\s._-]+(.+)$/);
    return { title: clean(o.title) || (nm ? nm[2] : base), artist: clean(o.artist), albumArtist: clean(o.albumArtist), album: clean(o.album), no: o.no || (nm ? +nm[1] : 0), disc: o.disc || 0, fmt: o.fmt || 'Audio', bits: o.bits || 0, khz: o.khz || 0, dur: dur || o.dur || 0, pic: o.pic && o.pic.size ? o.pic : null };
  };

  /* ---------- remembering: files in IndexedDB, small settings in localStorage ---------- */
  const open = () => new Promise((ok, no) => { const r = indexedDB.open('bysmuth', 1); r.onupgradeneeded = () => r.result.createObjectStore('songs', { keyPath: 'id' }); r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error); });
  const tx = async (mode, fn) => { const d = await open(); try { return await new Promise((ok, no) => { const t = d.transaction('songs', mode), r = fn(t.objectStore('songs')); t.oncomplete = () => ok(r && r.result); t.onerror = t.onabort = () => no(t.error || new Error('storage')); }); } finally { d.close(); } };
  BY.songs = { all: () => tx('readonly', s => s.getAll()), put: rs => tx('readwrite', s => { rs.forEach(r => s.put(r)); }), remove: ids => tx('readwrite', s => { ids.forEach(i => s.delete(i)); }) };
  BY.keep = { get() { try { return JSON.parse(localStorage.getItem('bysmuth') || '{}'); } catch (e) { return {}; } }, set(v) { try { localStorage.setItem('bysmuth', JSON.stringify(v)); } catch (e) {} } };
})();
