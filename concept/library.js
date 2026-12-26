/* Sample library and disc art.
   Artists, albums and covers are invented for this concept. `kind: 'file'`
   discs carry a printed label. `kind: 'spotify'` discs stay unprinted and their
   square cover is shown untouched, because Spotify's design rules forbid
   cropping, animating or overlaying artwork. */
(function () {
  const BY = (window.BY = window.BY || {});
  const T = (names, o) => names.map((name, i) => ({ name, ...o, seed: o.seed * 100 + i }));

  BY.albums = [
    { id: 'orbit', kind: 'file', title: 'Low Orbit Motel', artist: 'Vesper Dial', year: 2001, fmt: 'FLAC', bits: 16, khz: 44.1, plays: .55,
      tracks: T(['Vacancy', 'Ice Machine', 'Room 12, Facing Earth', 'Checkout Drift', 'Neon, Then Nothing'], { style: 'dnb', bpm: 172, root: 45, seed: 3 }) },
    { id: 'salt', kind: 'file', title: 'Salt Flats', artist: 'Ama Corrigan', year: 2003, fmt: 'FLAC', bits: 24, khz: 96, plays: .15,
      tracks: T(['White Road', 'Mirage Season', 'Eleven Miles of Nothing', 'Brine', 'Headlights at Noon'], { style: 'trip', bpm: 84, root: 43, seed: 11 }) },
    { id: 'tidal', kind: 'spotify', title: 'Tidal Office', artist: 'June Abacus', year: 2024,
      tracks: T(['Clock In', 'Water Cooler', 'Desk by the Sea', 'Low Tide Memo'], { style: 'house', bpm: 118, root: 41, seed: 23 }) },
    { id: 'night', kind: 'file', title: 'Night Bus Atlas', artist: 'Odalys Reyes', year: 2002, fmt: 'FLAC', bits: 16, khz: 44.1, plays: .85,
      tracks: T(['N29 to Nowhere', 'Top Deck', 'Request Stop', 'Last Zone', 'Depot Lights'], { style: 'garage', bpm: 132, root: 42, seed: 37 }) },
    { id: 'kelp', kind: 'file', title: 'Kelp', artist: 'Moss Ferry', year: 2005, fmt: 'WAV', bits: 24, khz: 192, plays: 0,
      tracks: T(['Holdfast', 'Canopy', 'Slack Water', 'Urchin Barren', 'Drift Line'], { style: 'ambient', bpm: 72, root: 40, seed: 41 }) },
    { id: 'paper', kind: 'file', title: 'Paper Engines', artist: 'Twelve Volt Choir', year: 1999, fmt: 'FLAC', bits: 16, khz: 44.1, plays: .35,
      tracks: T(['Fold Here', 'Cardboard Pistons', 'Ream', 'Crease Pattern', 'Shredder'], { style: 'breaks', bpm: 134, root: 38, seed: 53 }) },
    { id: 'static', kind: 'spotify', title: 'Postcards from Static', artist: 'Halden and Rue', year: 2025,
      tracks: T(['Dear Antenna', 'Wish You Were Heard', 'Return to Sender', 'Greetings, Channel 3'], { style: 'trip', bpm: 92, root: 44, seed: 61 }) },
    { id: 'ceramic', kind: 'file', title: 'Ceramic', artist: 'Hotel Lumen', year: 2004, fmt: 'ALAC', bits: 24, khz: 48, plays: .05,
      tracks: T(['Bisque', 'Slip', 'Cone 10', 'Crackle', 'Kiln Song'], { style: 'house', bpm: 122, root: 45, seed: 71 }) },
  ];
  // A playlist is a disc you burned yourself.
  const pick = (id, i) => { const a = BY.albums.find(x => x.id === id); return { ...a.tracks[i], by: a.artist }; };
  BY.albums.splice(3, 0, { id: 'mix', kind: 'file', burned: true, title: 'Coast road mix', artist: 'Burned by you', year: 2026, fmt: 'FLAC', bits: 16, khz: 44.1, plays: .7,
    tracks: [pick('night', 1), pick('orbit', 2), pick('ceramic', 0), pick('salt', 3), pick('paper', 0), pick('kelp', 1)] });

  BY.fmtLabel = a => a.kind === 'spotify' ? 'Spotify' : a.bits ? `${a.fmt} ${a.bits}-bit ${a.khz} kHz` : a.fmt;

  /* ---- drawing ---- */
  const S = 1024, C = S / 2, TAU = Math.PI * 2;
  function font(x, w, px, stretch = 'normal', fam = 'Saira') { x.font = `${w} ${px}px ${fam}, sans-serif`; try { x.fontStretch = stretch; } catch (e) {} }
  function ring(x, str, r, a0, px, w = 500, stretch = 'semi-expanded') {
    x.save(); x.translate(C, C); font(x, w, px, stretch); x.textAlign = 'center'; x.textBaseline = 'middle';
    let a = a0; for (const ch of str) { const cw = x.measureText(ch).width; a += cw / 2 / r; x.save(); x.rotate(a); x.fillText(ch, 0, -r); x.restore(); a += cw / 2 / r; } x.restore();
  }
  const face = (x, r = 496) => { x.beginPath(); x.arc(C, C, r, 0, TAU); };
  function rnd(seed) { let a = seed; return () => { a = (a + 0x6D2B79F5) | 0; let t = Math.imul(a ^ (a >>> 15), 1 | a); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; }; }

  const LABEL = {
    orbit(x) {
      face(x); x.fillStyle = '#f0672a'; x.fill();
      x.save(); face(x); x.clip();
      x.fillStyle = '#2b1033'; x.beginPath(); x.arc(C + 330, C + 470, 560, 0, TAU); x.fill();
      x.globalCompositeOperation = 'destination-out';                     // orbits are cut through to the foil
      x.lineWidth = 9; for (let i = 0; i < 6; i++) { x.beginPath(); x.ellipse(C + 330, C + 470, 600 + i * 62, 600 + i * 62, 0, 0, TAU); x.lineWidth = 11 - i * 1.5; x.stroke(); }
      x.globalCompositeOperation = 'source-over';
      x.fillStyle = '#ffd9a0'; x.beginPath(); x.arc(250, 300, 34, 0, TAU); x.fill();
      x.restore();
      x.fillStyle = '#2b1033'; font(x, 800, 84, 'expanded'); x.textAlign = 'left'; x.fillText('Low Orbit', 214, 236); x.fillText('Motel', 330, 316);
      x.fillStyle = '#ffd9a0'; font(x, 600, 40, 'expanded'); x.textAlign = 'right'; x.fillText('Vesper Dial', 790, 830);
      ring(x, 'Made for this concept. All five rooms have been cleaned.', 470, .5, 20);
    },
    salt(x) {
      x.save(); face(x); x.clip();
      const cols = ['#f3ede2', '#e8d9cc', '#dcb9ae', '#a9b7c4', '#5f7f9c', '#26415c'];
      let y = 0; [330, 90, 74, 120, 150, 300].forEach((h, i) => { x.fillStyle = cols[i]; x.fillRect(0, y, S, h - 9); y += h; });
      x.fillStyle = '#c8452f'; x.beginPath(); x.arc(690, 250, 74, 0, TAU); x.fill();
      x.restore();
      x.fillStyle = '#26415c'; font(x, 300, 92, 'expanded'); x.textAlign = 'left'; x.fillText('Salt', 236, 250);
      x.fillStyle = '#f3ede2'; x.fillText('Flats', 420, 900); font(x, 500, 34, 'semi-expanded'); x.fillText('Ama Corrigan', 424, 806);
    },
    night(x) {
      face(x); x.fillStyle = '#10204a'; x.fill(); x.save(); face(x); x.clip();
      const L = [['#ffcf33', [[60, 620], [300, 620], [430, 750], [430, 1024]]], ['#ff5a4e', [[0, 330], [240, 330], [360, 210], [700, 210], [860, 370], [1024, 370]]],
        ['#49c4e8', [[620, 0], [620, 130], [800, 310], [800, 640], [700, 740], [700, 1024]]], ['#f4f6ff', [[120, 0], [120, 460], [260, 600], [260, 800], [420, 960]]]];
      x.lineJoin = 'round'; for (const [c, p] of L) { x.strokeStyle = c; x.lineWidth = 26; x.beginPath(); p.forEach((q, i) => x[i ? 'lineTo' : 'moveTo'](...q)); x.stroke();
        for (const q of p.slice(1, -1)) { x.globalCompositeOperation = 'destination-out'; x.beginPath(); x.arc(...q, 19, 0, TAU); x.fill(); x.globalCompositeOperation = 'source-over'; x.lineWidth = 7; x.strokeStyle = '#f4f6ff'; x.beginPath(); x.arc(...q, 21, 0, TAU); x.stroke(); x.strokeStyle = c; x.lineWidth = 26; } }
      x.restore(); x.fillStyle = '#f4f6ff'; font(x, 700, 58, 'expanded'); x.textAlign = 'center'; x.fillText('Night Bus Atlas', C, 870);
      font(x, 500, 34, 'semi-expanded'); x.fillText('Odalys Reyes', C, 922);
    },
    kelp(x) {
      x.save(); face(x); x.clip(); const r = rnd(5);
      for (let i = 0; i < 15; i++) {
        const bx = 40 + i * 70, w = 26 + r() * 40, ph = r() * 6; x.beginPath();
        for (let y = 0; y <= S; y += 16) x[y ? 'lineTo' : 'moveTo'](bx + Math.sin(y / 120 + ph) * 34, y);
        for (let y = S; y >= 0; y -= 16) x.lineTo(bx + w + Math.sin(y / 120 + ph + .35) * 34, y);
        x.fillStyle = ['#0e4a3c', '#1b6b4c', '#4f8f3d', '#c2b23a'][i % 4]; x.globalAlpha = .93; x.fill();
      }
      x.restore(); x.globalAlpha = 1; x.save(); x.globalCompositeOperation = 'destination-out'; font(x, 800, 210, 'expanded'); x.textAlign = 'center'; x.fillText('Kelp', C, 300); x.restore();
      x.fillStyle = '#f2f0d8'; font(x, 600, 38, 'expanded'); x.textAlign = 'center'; x.fillText('Moss Ferry', C, 850);
    },
    paper(x) {
      face(x); x.fillStyle = '#f4f1ea'; x.fill(); x.save(); face(x); x.clip();
      const gear = (cx, cy, R, n, col, rot) => { x.beginPath(); for (let i = 0; i < n * 4; i++) { const a = rot + i / (n * 4) * TAU, rr = i % 4 < 2 ? R : R * .84; x[i ? 'lineTo' : 'moveTo'](cx + Math.cos(a) * rr, cy + Math.sin(a) * rr); } x.closePath(); x.fillStyle = col; x.fill(); x.globalCompositeOperation = 'destination-out'; x.beginPath(); x.arc(cx, cy, R * .42, 0, TAU); x.fill(); x.globalCompositeOperation = 'source-over'; };
      gear(250, 700, 290, 18, '#d3222a', 0); gear(716, 800, 214, 13, '#1c1a1d', .12); gear(820, 420, 176, 11, '#d3222a', .3); gear(560, 170, 120, 9, '#f0b51f', .1);
      x.restore(); x.fillStyle = '#1c1a1d'; font(x, 800, 74, 'expanded'); x.textAlign = 'left'; x.fillText('Paper', 118, 330); x.fillText('Engines', 86, 404);
      ring(x, 'Twelve Volt Choir', 462, -.3, 34, 700);
    },
    ceramic(x) {
      face(x); x.fillStyle = '#eef0ec'; x.fill(); x.save(); face(x); x.clip();
      x.globalCompositeOperation = 'destination-out'; const r = rnd(9); x.lineCap = 'round';
      for (let i = 0; i < 26; i++) { let px = r() * S, py = r() * S, a = r() * TAU; x.lineWidth = 2 + r() * 4; x.beginPath(); x.moveTo(px, py); for (let k = 0; k < 9; k++) { a += (r() - .5) * 1.5; px += Math.cos(a) * 62; py += Math.sin(a) * 62; x.lineTo(px, py); } x.stroke(); }
      x.globalCompositeOperation = 'source-over'; x.restore();
      x.fillStyle = '#1f49b6'; x.fillRect(690, 610, 138, 138); x.fillStyle = '#eef0ec'; font(x, 800, 96, 'expanded'); x.textAlign = 'center'; x.fillText('HL', 759, 712);
      x.fillStyle = '#1f49b6'; font(x, 300, 104, 'expanded'); x.fillText('Ceramic', C, 262); font(x, 600, 34, 'expanded'); x.fillText('Hotel Lumen', C, 880);
    },
    mix(x) {
      x.fillStyle = '#12100f'; x.save(); x.translate(C, C); x.rotate(-.10); font(x, 400, 138, 'normal', "'Covered By Your Grace'"); x.textAlign = 'center'; x.fillText('coast road', -10, -250); x.fillText('MIX', 250, -60);
      font(x, 400, 66, 'normal', "'Covered By Your Grace'"); x.fillText('play loud, windows down', 0, 300); x.lineWidth = 7; x.strokeStyle = '#12100f'; x.beginPath(); x.moveTo(-290, -222); x.bezierCurveTo(-90, -198, 90, -240, 290, -214); x.stroke(); x.restore();
      x.fillStyle = 'rgba(20,18,20,.75)'; ring(x, 'CD-R   80 min   700 MB   Recordable', 440, 2.15, 26, 600);
    },
  };
  LABEL.generic = (x, a) => {
    const r = rnd([...a.title].reduce((s, c) => s * 31 + c.charCodeAt(0) | 0, 7)), h = r() * 360 | 0;
    face(x); x.fillStyle = `hsl(${h} 62% 38%)`; x.fill(); x.save(); face(x); x.clip();
    for (let i = 0; i < 7; i++) { x.fillStyle = `hsl(${h + 30 + i * 12} 70% ${46 + i * 5}%)`; x.fillRect(0, 560 + i * 70, S, 48); } x.restore();
    x.fillStyle = '#fff'; x.textAlign = 'center'; let px = 84; do { font(x, 800, px, 'expanded'); px -= 4; } while (x.measureText(a.title).width > 640 && px > 26); x.fillText(a.title, C, 270);
    font(x, 600, 36, 'semi-expanded'); x.fillText(a.artist, C, 870, 460);
  };

  BY.label = function (a) {
    const c = document.createElement('canvas'); c.width = c.height = S; const x = c.getContext('2d');
    if (a.cover) {                       // your own file's embedded cover, printed on the disc
      x.save(); face(x); x.clip(); const k = Math.max(S / a.cover.width, S / a.cover.height), w = a.cover.width * k, hh = a.cover.height * k;
      x.drawImage(a.cover, C - w / 2, C - hh / 2, w, hh); x.restore();
    } else (LABEL[a.id] || LABEL.generic)(x, a);
    return c;
  };

  const COVER = {
    tidal(x, s) {
      x.fillStyle = '#f7c9b6'; x.fillRect(0, 0, s, s); x.fillStyle = '#e8503a'; x.beginPath(); x.arc(s * .68, s * .32, s * .15, 0, TAU); x.fill();
      ['#2d6f8e', '#1f5273', '#123650'].forEach((c, i) => { x.fillStyle = c; x.beginPath(); x.moveTo(0, s); for (let k = 0; k <= 40; k++) x.lineTo(k / 40 * s, s * (.56 + i * .13) + Math.sin(k / 40 * 9 + i * 2) * s * .025); x.lineTo(s, s); x.fill(); });
      x.fillStyle = '#fff6ee'; x.fillRect(s * .14, s * .46, s * .3, s * .05); x.fillRect(s * .18, s * .51, s * .03, s * .16); x.fillRect(s * .37, s * .51, s * .03, s * .16);
    },
    static(x, s) {
      x.fillStyle = '#1e1b1a'; x.fillRect(0, 0, s, s); const r = rnd(4), n = 26, c = s / n;
      for (let i = 0; i < n; i++) for (let j = 0; j < n; j++) { const d = Math.hypot(i - n / 2 + .5, j - n / 2 + .5) / n; const v = r() * (1 - d * 1.2); x.fillStyle = v > .45 ? '#f3e7cf' : v > .3 ? '#e39b2d' : v > .2 ? '#a83b2c' : '#1e1b1a'; x.fillRect(i * c, j * c, c + .5, c + .5); }
    },
  };
  BY.cover = function (a, canvas) {
    const x = canvas.getContext('2d'), s = canvas.width; x.clearRect(0, 0, s, s); (COVER[a.id] || COVER.tidal)(x, s);
  };
})();
