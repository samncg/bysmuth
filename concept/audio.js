/* Sound.
   1. renderTrack: synthesises the sample music in a worker, so nothing is downloaded.
   2. Deck: plays a buffer at the platter's speed, backwards included.
   3. sfx: the mechanism (tray, clicks, spin-up).
   4. readFile: opens the listener's own FLAC, WAV or MP3 and reads its tags. */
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
    if (t.buffer) return Promise.resolve(t.buffer); const key = t.style + t.seed; if (cache.has(key)) return cache.get(key);
    const st = STYLE[t.style], bpm = bpmOf(t), job = { t: { style: t.style, seed: t.seed, root: t.root }, st, bpm, bars: barsOf(t, st, 240 / bpm), SR };
    const p = new Promise(ok => { if (!worker) return setTimeout(() => ok(synth(job)), 20); const id = ++nid; waiting.set(id, { ok, job }); worker.postMessage({ id, job }); })
      .then(([l, r]) => { const b = new AudioBuffer({ length: l.length, numberOfChannels: 2, sampleRate: SR }); b.copyToChannel(l, 0); b.copyToChannel(r, 1); return b; });
    cache.set(key, p); if (cache.size > 5) cache.delete(cache.keys().next().value); return p;
  };

  /* ---------- the deck ---------- */
  BY.Deck = class {
    constructor() {
      const c = this.ctx = new (window.AudioContext || window.webkitAudioContext)({ latencyHint: 'interactive' });
      const shelf = (type, f) => { const n = c.createBiquadFilter(); n.type = type; n.frequency.value = f; return n; };
      this.bass = shelf('lowshelf', 140); this.treble = shelf('highshelf', 5200); this.an = c.createAnalyser(); this.an.fftSize = 2048; this.an.smoothingTimeConstant = .72;
      this.out = c.createGain(); this.out.gain.value = .9; this.fx = c.createGain(); this.fx.gain.value = .5;
      this.bass.connect(this.treble); this.treble.connect(this.an); this.an.connect(this.out); this.out.connect(c.destination); this.fx.connect(c.destination);
      this.bins = new Uint8Array(this.an.frequencyBinCount); this.pos = 0; this.rate = 0; this.buf = null; this.last = c.currentTime;
    }
    get dur() { return this.buf ? this.buf.duration : 0; }
    load(b, pos = 0) { this._kill(); this.buf = b; this.pos = pos; this.ended = false; this.last = this.ctx.currentTime; }
    unload() { this._kill(); this.buf = null; this.pos = 0; }
    seek(p) { this.pos = Math.max(0, Math.min(p, this.dur - .05)); this.ended = false; this._kill(); }
    _kill() { const s = this.src; if (!s) return; this.src = null; const t = this.ctx.currentTime; s.g.gain.cancelScheduledValues(t); s.g.gain.setValueAtTime(s.g.gain.value, t); s.g.gain.linearRampToValueAtTime(0, t + .008); try { s.n.stop(t + .012); } catch (e) {} }
    _spawn(dir) {
      this._kill(); const c = this.ctx, n = c.createBufferSource(), g = c.createGain(); g.gain.setValueAtTime(0, c.currentTime); g.gain.linearRampToValueAtTime(1, c.currentTime + .008);
      let off = this.pos;
      if (dir > 0) n.buffer = this.buf;
      else {                                         // a reversed copy of the last few seconds
        const sr = this.buf.sampleRate, e = this.pos * sr | 0, w = Math.min(e, sr * 6); if (w < 64) return;
        const rb = c.createBuffer(this.buf.numberOfChannels, w, sr); for (let ch = 0; ch < rb.numberOfChannels; ch++) { const a = this.buf.getChannelData(ch).slice(e - w, e); a.reverse(); rb.copyToChannel(a, ch); }
        n.buffer = rb; off = 0; this.revFloor = (e - w) / sr;
      }
      n.connect(g); g.connect(this.bass); n.playbackRate.value = Math.abs(this.rate); n.start(0, off); this.src = { n, g, dir };
    }
    // call often; rate 1 is normal speed, negative is backwards
    tick(rate) {
      const c = this.ctx, now = c.currentTime, dt = now - this.last; this.last = now; if (!this.buf) return;
      if (this.src) this.pos += this.rate * dt;
      this.rate = rate; const dir = rate > .02 ? 1 : rate < -.02 ? -1 : 0;
      if (this.pos >= this.dur - .03 && dir >= 0) { this.pos = this.dur; if (!this.ended) { this.ended = true; this._kill(); this.onend && this.onend(); } return; }
      if (this.pos < 0) { this.pos = 0; this._kill(); }
      if (!dir) return this._kill();
      if (dir < 0 && this.pos <= .02) return this._kill();
      if (!this.src || this.src.dir !== dir || (dir < 0 && this.pos <= this.revFloor + .02)) this._spawn(dir);
      if (this.src) this.src.n.playbackRate.setTargetAtTime(Math.min(4, Math.abs(rate)), now, .008);
    }
    // n values 0..1, spaced by ear rather than by Hz
    levels(n) {
      this.an.getByteFrequencyData(this.bins); const o = new Array(n), hz = this.ctx.sampleRate / this.an.fftSize;
      for (let i = 0; i < n; i++) { const lo = 45 * (300 ** (i / n)), hi = 45 * (300 ** ((i + 1) / n)); let a = Math.max(1, lo / hz | 0), b = Math.max(a + 1, Math.ceil(hi / hz)), m = 0; for (let k = a; k < b && k < this.bins.length; k++) m = Math.max(m, this.bins[k]); o[i] = Math.max(0, (m / 255 - .28) / .72) ** 1.25; }
      return o;
    }
    sfx(name) {
      const c = this.ctx, t = c.currentTime, to = this.fx;
      const g = (at, a, pk, d) => { const n = c.createGain(); n.gain.setValueAtTime(.0001, at); n.gain.linearRampToValueAtTime(pk, at + a); n.gain.exponentialRampToValueAtTime(.0001, at + a + d); n.connect(to); return n; };
      const o = (type, f0, f1, at, d, pk, a = .002) => { const n = c.createOscillator(); n.type = type; n.frequency.setValueAtTime(f0, at); n.frequency.exponentialRampToValueAtTime(f1, at + d); n.connect(g(at, a, pk, d)); n.start(at); n.stop(at + d + a + .05); };
      const nz = (at, d, pk, f0, f1, q = 1, a = .002) => { if (!this._nz) { const b = this._nz = c.createBuffer(1, SR, SR), x = b.getChannelData(0); for (let i = 0; i < SR; i++) x[i] = Math.random() * 2 - 1; } const n = c.createBufferSource(), f = c.createBiquadFilter(); n.buffer = this._nz; n.loop = true; f.type = 'bandpass'; f.Q.value = q; f.frequency.setValueAtTime(f0, at); f.frequency.exponentialRampToValueAtTime(f1, at + d); n.connect(f); f.connect(g(at, a, pk, d)); n.start(at, Math.random() * .5); n.stop(at + d + a + .05); };
      if (name === 'tick') { nz(t, .014, .5, 4200, 2600, 3); o('sine', 1500, 900, t, .012, .10); }
      if (name === 'key') { nz(t, .02, .5, 2400, 900, 1.4); o('sine', 210, 90, t, .05, .5); }
      if (name === 'up') { nz(t, .012, .22, 3600, 3000, 2); }
      if (name === 'motor') { o('sawtooth', 84, 128, t, .62, .10, .08); nz(t, .66, .24, 700, 1300, 5, .06); }
      if (name === 'clunk') { o('sine', 130, 46, t, .16, .95); nz(t, .05, .6, 900, 300, 1); nz(t + .05, .03, .3, 2600, 1800, 3); }
      if (name === 'spin') { nz(t, 1.3, .20, 300, 2600, 2.2, .5); o('triangle', 60, 240, t, 1.1, .05, .4); }
      if (name === 'flip') { nz(t, .20, .5, 500, 3400, 1.2, .03); o('sine', 2300, 2280, t + .18, .30, .05); }
      if (name === 'boot') {                         // the crystal growing, step by step
        o('sine', 41, 41, t, 3.2, .75, .5); o('triangle', 82.4, 82.4, t, 2.8, .22, .6);
        [52, 59, 64, 66, 71, 76, 78, 83, 88, 90].forEach((m, i) => { const at = t + .16 + i * .115, f = mtof(m); o('sine', f, f, at, 2.2 - i * .06, .16); o('sine', f * 2.76, f * 2.76, at, .5, .045); });
        nz(t + .2, 1.7, .12, 900, 7000, 2, .9);
      }
    }
  };

  /* ---------- the listener's own files ---------- */
  function tagsFLAC(v) {
    const o = {}; let p = 4;
    for (;;) {
      if (p + 4 > v.byteLength) break; const h = v.getUint8(p), type = h & 127, len = v.getUint32(p) & 0xffffff, b = p + 4; if (b + len > v.byteLength) break;
      if (type === 0) { const x = v.getUint32(b + 10); o.khz = (x >>> 12) / 1000; o.bits = ((x >>> 4) & 31) + 1; }
      if (type === 4) { let q = b; const td = new TextDecoder(), rd = () => { const n = v.getUint32(q, true); q += 4; const s = td.decode(new Uint8Array(v.buffer, q, n)); q += n; return s; }; rd(); const n = v.getUint32(q, true); q += 4; for (let i = 0; i < n; i++) { const s = rd(), e = s.indexOf('='), k = s.slice(0, e).toLowerCase(); if (!(k in o)) o[k] = s.slice(e + 1); } }
      if (type === 6) { let q = b + 4; const ml = v.getUint32(q), mime = new TextDecoder().decode(new Uint8Array(v.buffer, q + 4, ml)); q += 4 + ml; q += 4 + v.getUint32(q) + 16; const n = v.getUint32(q); o.pic = o.pic || new Blob([new Uint8Array(v.buffer, q + 4, n)], { type: mime }); }
      p = b + len; if (h & 128) break;
    }
    return { title: o.title, artist: o.artist, album: o.album, no: parseInt(o.tracknumber) || 0, pic: o.pic, khz: o.khz, bits: o.bits, fmt: 'FLAC' };
  }
  function tagsID3(v) {
    const o = { fmt: 'MP3' }, syn = p => v.getUint8(p) << 21 | v.getUint8(p + 1) << 14 | v.getUint8(p + 2) << 7 | v.getUint8(p + 3), ver = v.getUint8(3), end = Math.min(v.byteLength, 10 + syn(6)); let p = 10; if (ver < 3) return o;
    const txt = (a, n) => { const e = v.getUint8(a), u = new Uint8Array(v.buffer, a + 1, n - 1); return new TextDecoder(['latin1', 'utf-16', 'utf-16be', 'utf-8'][e] || 'latin1').decode(u).replace(/\0+$/, ''); };
    while (p + 10 < end) {
      const id = String.fromCharCode(v.getUint8(p), v.getUint8(p + 1), v.getUint8(p + 2), v.getUint8(p + 3)), n = ver === 4 ? syn(p + 4) : v.getUint32(p + 4), a = p + 10; if (!/^[A-Z0-9]{4}$/.test(id) || !n || a + n > end) break;
      if (id === 'TIT2') o.title = txt(a, n); if (id === 'TPE1') o.artist = txt(a, n); if (id === 'TALB') o.album = txt(a, n); if (id === 'TRCK') o.no = parseInt(txt(a, n)) || 0;
      if (id === 'APIC') { const e = v.getUint8(a); let q = a + 1, m = ''; while (v.getUint8(q)) m += String.fromCharCode(v.getUint8(q++)); q += 2; if (e === 1 || e === 2) { while (v.getUint16(q)) q += 2; q += 2; } else { while (v.getUint8(q)) q++; q++; } o.pic = new Blob([new Uint8Array(v.buffer, q, a + n - q)], { type: m }); }
      p = a + n;
    }
    return o;
  }
  BY.readFile = async function (file, ctx) {
    const ab = await file.arrayBuffer(), v = new DataView(ab), magic = ab.byteLength > 12 ? String.fromCharCode(...new Uint8Array(ab, 0, 4)) : ''; let t = {};
    try {
      if (magic === 'fLaC') t = tagsFLAC(v); else if (magic.startsWith('ID3')) t = tagsID3(v);
      else if (magic === 'RIFF') { t.fmt = 'WAV'; let p = 12; while (p + 8 < v.byteLength) { const n = v.getUint32(p + 4, true); if (v.getUint32(p) === 0x666d7420) { t.khz = v.getUint32(p + 12, true) / 1000; t.bits = v.getUint16(p + 22, true); break; } p += 8 + n + (n & 1); } }
      else t.fmt = (file.name.split('.').pop() || 'audio').toUpperCase();
    } catch (e) { t.fmt = t.fmt || (file.name.split('.').pop() || 'audio').toUpperCase(); }
    if (t.pic) { try { t.cover = await createImageBitmap(t.pic); } catch (e) {} }
    const buffer = await ctx.decodeAudioData(ab);
    return { ...t, title: t.title || file.name.replace(/\.[^.]+$/, ''), buffer };
  };
})();
