/* Sample library and cover art. Artists, albums and covers are invented.
   ink: an accent dark enough for text on white. tone: the same hue, light enough for text on black. */
(function () {
  const BY = (window.BY = window.BY || {});
  const T = (names, o) => names.map((name, i) => ({ name, ...o, seed: o.seed * 100 + i }));
  const A = (id, title, artist, genre, year, fmt, bits, khz, ink, wash, names, style, bpm, root, seed) =>
    ({ id, title, artist, genre, year, fmt, bits, khz, ink, wash, kind: fmt === 'Spotify' ? 'spotify' : 'file', tracks: T(names, { style, bpm, root, seed }) });

  BY.albums = [
    A('pool', 'Pool Rules', 'The Lidos', 'Pop', 2004, 'FLAC', 24, 96, '#0077a8', ['#7fdcf0', '#c9f3ee', '#ffb4a2'], ['No Running', 'Deep End', 'Lane Four', 'Towel Weather', 'Last Swim'], 'garage', 126, 41, 83),
    A('orbit', 'Low Orbit Motel', 'Vesper Dial', 'Electronic', 2001, 'FLAC', 16, 44.1, '#b3306a', ['#ff9a6b', '#c46bd0', '#ffd98f'], ['Vacancy', 'Ice Machine', 'Room 12, Facing Earth', 'Checkout Drift', 'Neon, Then Nothing'], 'dnb', 172, 45, 3),
    A('tidal', 'Tidal Office', 'June Abacus', 'House', 2024, 'Spotify', 0, 0, '#1f6d8c', ['#f7b9a2', '#7db8cc', '#fbe3d6'], ['Clock In', 'Water Cooler', 'Desk by the Sea', 'Low Tide Memo'], 'house', 118, 41, 23),
    A('citrus', 'Citrus Weather', 'Nilo Park', 'House', 2005, 'FLAC', 24, 48, '#b65400', ['#ffd23f', '#ff9d4d', '#fff0b8'], ['Pith', 'Marmalade Sky', 'Half a Lemon', 'Zest', 'Grove Road'], 'house', 116, 43, 91),
    A('kelp', 'Kelp', 'Moss Ferry', 'Ambient', 2005, 'WAV', 24, 192, '#0c7a5c', ['#7fd6b4', '#2f9d8a', '#dff0b0'], ['Holdfast', 'Canopy', 'Slack Water', 'Urchin Barren', 'Drift Line'], 'ambient', 72, 40, 41),
    A('paper', 'Paper Engines', 'Twelve Volt Choir', 'Breaks', 1999, 'FLAC', 16, 44.1, '#c62f3c', ['#ff8f8a', '#ffd0b5', '#f7a8c4'], ['Fold Here', 'Cardboard Pistons', 'Ream', 'Crease Pattern', 'Shredder'], 'breaks', 134, 38, 53),
    A('salt', 'Salt Flats', 'Ama Corrigan', 'Downtempo', 2003, 'FLAC', 24, 96, '#8a4f8f', ['#f4c3cf', '#b9c6ec', '#fdeedd'], ['White Road', 'Mirage Season', 'Eleven Miles of Nothing', 'Brine', 'Headlights at Noon'], 'trip', 84, 43, 11),
    A('static', 'Postcards from Static', 'Halden and Rue', 'Downtempo', 2025, 'Spotify', 0, 0, '#9a5a12', ['#f2c46d', '#e6a08f', '#fbeccb'], ['Dear Antenna', 'Wish You Were Heard', 'Return to Sender', 'Greetings, Channel 3'], 'trip', 92, 44, 61),
    A('night', 'Night Bus Atlas', 'Odalys Reyes', 'Garage', 2002, 'FLAC', 16, 44.1, '#3346c4', ['#8fa2ff', '#7fd4ee', '#ffd27a'], ['N29 to Nowhere', 'Top Deck', 'Request Stop', 'Last Zone', 'Depot Lights'], 'garage', 132, 42, 37),
    A('ceramic', 'Ceramic', 'Hotel Lumen', 'Ambient', 2004, 'ALAC', 24, 48, '#2456c9', ['#b8cdfb', '#e6ecfa', '#8fb0f5'], ['Bisque', 'Slip', 'Cone 10', 'Crackle', 'Kiln Song'], 'house', 122, 45, 71),
  ];
  BY.genres = [['Electronic', '#5b46e0'], ['Pop', '#fa5288'], ['House', '#f08a12'], ['Garage', '#4b87f5'], ['Downtempo', '#a765d8'], ['Ambient', '#00a878'], ['Breaks', '#ee4b3a'], ['On this device', '#1d1d22']];
  const ref = (id, i) => { const album = BY.albums.find(a => a.id === id); return { album, track: album.tracks[i] }; };
  BY.playlists = [
    { title: 'Favorite songs', star: true, items: [ref('citrus', 1), ref('pool', 4), ref('orbit', 2)] },
    { title: 'Coast road', colors: ['#20b8d8', '#ff9f6b'], items: [ref('pool', 1), ref('citrus', 4), ref('night', 1), ref('salt', 3), ref('orbit', 0), ref('kelp', 4)] },
    { title: 'Work focus', colors: ['#f7a3ae', '#2f6fd0'], items: [ref('ceramic', 0), ref('kelp', 1), ref('ceramic', 3), ref('salt', 0)] },
    { title: 'Late kitchen', colors: ['#5a2ec2', '#ff7a59'], items: [ref('night', 3), ref('orbit', 4), ref('salt', 4), ref('citrus', 0)] },
    { title: 'Run, then coffee', colors: ['#0c9d6c', '#e8e04a'], items: [ref('paper', 0), ref('orbit', 1), ref('paper', 4), ref('night', 0)] },
  ];
  BY.quality = a => a.kind === 'spotify' ? 'Spotify' : a.bits >= 24 ? 'Hi-res lossless' : a.bits ? 'Lossless' : a.fmt;
  BY.spec = a => a.kind === 'spotify' ? 'Plays in the Spotify app' : a.bits ? `${a.fmt} ${a.bits}-bit ${a.khz} kHz` : a.fmt;

  /* ---- covers, 800 square ---- */
  const S = 800, TAU = Math.PI * 2;
  const rnd = seed => { let a = seed; return () => { a = (a + 0x6D2B79F5) | 0; let t = Math.imul(a ^ (a >>> 15), 1 | a); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; }; };
  const lg = (x, a, stops) => { const g = x.createLinearGradient(...a); stops.forEach(([p, c]) => g.addColorStop(p, c)); return g; };
  const rg = (x, cx, cy, r0, r1, stops) => { const g = x.createRadialGradient(cx, cy, r0, cx, cy, r1); stops.forEach(([p, c]) => g.addColorStop(p, c)); return g; };
  const fill = (x, c) => { x.fillStyle = c; x.fillRect(0, 0, S, S); };
  const disc = (x, cx, cy, r, c) => { x.fillStyle = c; x.beginPath(); x.arc(cx, cy, r, 0, TAU); x.fill(); };
  function text(x, s, px, y, size, c, w = 700, al = 'left') { x.font = `${w} ${size}px Inter, system-ui, sans-serif`; x.textAlign = al; x.fillStyle = c; x.letterSpacing = -size * .03 + 'px'; x.fillText(s, px, y); x.letterSpacing = '0px'; }
  function grain(x, a) { const n = 200, c = document.createElement('canvas'); c.width = c.height = n; const y = c.getContext('2d'), d = y.createImageData(n, n), r = rnd(3); for (let i = 0; i < d.data.length; i += 4) { const v = r() * 255; d.data[i] = d.data[i + 1] = d.data[i + 2] = v; d.data[i + 3] = 255; } y.putImageData(d, 0, 0); x.save(); x.globalAlpha = a; x.globalCompositeOperation = 'overlay'; x.fillStyle = x.createPattern(c, 'repeat'); x.fillRect(0, 0, S, S); x.restore(); }

  const COVER = {
    pool(x) {                                              // light through water
      const n = 200, c = document.createElement('canvas'); c.width = c.height = n; const y = c.getContext('2d'), d = y.createImageData(n, n), r = rnd(12), P = Array.from({ length: 34 }, () => [r() * n, r() * n]);
      for (let j = 0; j < n; j++) for (let i = 0; i < n; i++) { const u = i + Math.sin(j * .05) * 7, v = j + Math.sin(i * .06) * 6; let a = 1e9, b = 1e9; for (const p of P) { let dx = Math.abs(u - p[0]), dy = Math.abs(v - p[1]) * 1.35; dx = Math.min(dx, n - dx); const q = dx * dx + dy * dy; if (q < a) { b = a; a = q; } else if (q < b) b = q; } const e = Math.max(0, 1 - (Math.sqrt(b) - Math.sqrt(a)) / 7) ** 2.2, g = j / n, k = (j * n + i) * 4; d.data[k] = 20 + 40 * (1 - g) + 210 * e; d.data[k + 1] = 168 + 24 * (1 - g) + 70 * e; d.data[k + 2] = 205 + 18 * (1 - g) + 40 * e; d.data[k + 3] = 255; }
      y.putImageData(d, 0, 0); x.imageSmoothingQuality = 'high'; x.drawImage(c, 0, 0, S, S);
      x.save(); x.translate(590, 214); x.rotate(-.3); x.fillStyle = 'rgba(0,60,90,.22)'; x.beginPath(); x.ellipse(24, 44, 150, 146, 0, 0, TAU); x.ellipse(24, 44, 70, 66, 0, 0, TAU, true); x.fill();
      for (let i = 0; i < 8; i++) { x.beginPath(); x.arc(0, 0, 146, i * TAU / 8, (i + 1) * TAU / 8); x.arc(0, 0, 68, (i + 1) * TAU / 8, i * TAU / 8, true); x.fillStyle = i % 2 ? '#fff' : '#ff5a4a'; x.fill(); } x.lineWidth = 16; x.strokeStyle = 'rgba(255,255,255,.35)'; x.beginPath(); x.arc(-6, -8, 112, 3.4, 5.2); x.stroke(); x.restore();
      text(x, 'Pool Rules', 48, 700, 84, '#fff', 800); text(x, 'The Lidos', 50, 748, 34, '#fff', 600);
    },
    orbit(x) {
      fill(x, lg(x, [0, 0, 0, S], [[0, '#2b1160'], [.42, '#a12d86'], [.68, '#ff6a4a'], [1, '#ffcf7d']]));
      const r = rnd(8); for (let i = 0; i < 90; i++) disc(x, r() * S, r() * 330, r() * 1.9 + .5, `rgba(255,255,255,${.25 + r() * .6})`);
      x.save(); x.translate(400, 430); x.rotate(-.34); for (let i = 0; i < 5; i++) { x.strokeStyle = `rgba(255,226,190,${.85 - i * .15})`; x.lineWidth = 7 - i; x.beginPath(); x.ellipse(0, 0, 330 + i * 34, 84 + i * 13, 0, Math.PI * .98, TAU * 1.01); x.stroke(); } x.restore();
      disc(x, 400, 430, 196, rg(x, 330, 350, 20, 330, [[0, '#ffe9bd'], [.4, '#ff9a5c'], [.8, '#c23a78'], [1, '#5b1c72']]));
      x.save(); x.translate(400, 430); x.rotate(-.34); for (let i = 0; i < 5; i++) { x.strokeStyle = `rgba(255,240,214,${.95 - i * .15})`; x.lineWidth = 7 - i; x.beginPath(); x.ellipse(0, 0, 330 + i * 34, 84 + i * 13, 0, -.02, Math.PI * 1.0); x.stroke(); } x.restore();
      text(x, 'Low Orbit Motel', 48, 108, 70, '#fff', 800); text(x, 'Vesper Dial', 50, 752, 34, '#4a1558', 700);
    },
    citrus(x) {
      fill(x, '#ffc928'); const slice = (cx, cy, R, rot, rind, pith, flesh) => { x.fillStyle = 'rgba(190,96,0,.28)'; x.beginPath(); x.arc(cx + 14, cy + 22, R, 0, TAU); x.fill(); disc(x, cx, cy, R, rind); disc(x, cx, cy, R * .94, pith); for (let i = 0; i < 10; i++) { x.save(); x.translate(cx, cy); x.rotate(rot + i * TAU / 10); x.beginPath(); x.moveTo(R * .07, 0); x.lineTo(R * .80, -R * .225); x.quadraticCurveTo(R * .93, 0, R * .80, R * .225); x.closePath(); x.lineJoin = 'round'; x.lineWidth = R * .05; const g = x.createRadialGradient(0, 0, 0, 0, 0, R); g.addColorStop(0, flesh[0]); g.addColorStop(1, flesh[1]); x.fillStyle = x.strokeStyle = g; x.stroke(); x.fill(); x.restore(); } };
      slice(300, 510, 330, .1, '#ff8a1f', '#fff3d2', ['#ffb347', '#ff7a1a']); slice(700, 150, 210, .4, '#ffe04a', '#fffbe3', ['#fff08a', '#ffd21f']); slice(730, 700, 128, .2, '#79c143', '#f3fbdc', ['#d3f08a', '#93d04b']);
      text(x, 'Citrus', 46, 104, 78, '#7a2e00', 800); text(x, 'Weather', 46, 176, 78, '#7a2e00', 800); text(x, 'Nilo Park', 752, 470, 34, '#7a2e00', 700, 'right');
    },
    kelp(x) {
      fill(x, lg(x, [0, 0, 0, S], [[0, '#c9f2cf'], [.3, '#4fc2a5'], [.7, '#0f7a6c'], [1, '#053f41']]));
      for (let i = 0; i < 5; i++) { x.fillStyle = 'rgba(255,255,235,.10)'; x.beginPath(); x.moveTo(140 + i * 130, 0); x.lineTo(240 + i * 130, 0); x.lineTo(60 + i * 210, S); x.lineTo(-90 + i * 210, S); x.fill(); }
      const r = rnd(21); for (let l = 0; l < 3; l++) for (let i = 0; i < 7; i++) { const bx = i * 130 - 20 + l * 44 + r() * 30, ph = r() * 6, top = 60 + r() * 260 - l * 20, c = [['#1c8f78', '#0b6156'], ['#3fae6a', '#0d5a4b'], ['#b4c944', '#2b7c46']][l]; x.fillStyle = lg(x, [0, top, 0, S], [[0, c[0]], [1, c[1]]]); x.beginPath(); for (let y = top; y <= S; y += 12) { const w = (10 + l * 5) * Math.min(1, (y - top) / 90), q = bx + Math.sin(y / 110 + ph) * 26; x.lineTo(q - w, y); } for (let y = S; y >= top; y -= 12) { const w = (10 + l * 5) * Math.min(1, (y - top) / 90), q = bx + Math.sin(y / 110 + ph) * 26; x.lineTo(q + w, y); } x.fill(); for (let y = top + 70; y < S; y += 74) { const sd = (y / 74 | 0) % 2 ? 1 : -1, q = bx + Math.sin(y / 110 + ph) * 26; x.beginPath(); x.moveTo(q, y); x.quadraticCurveTo(q + sd * 50, y - 46, q + sd * 74, y - 62); x.quadraticCurveTo(q + sd * 56, y + 4, q, y + 16); x.fill(); } }
      text(x, 'Kelp', 48, 128, 118, '#04403d', 800); text(x, 'Moss Ferry', 748, 752, 34, '#e9f7d4', 700, 'right');
    },
    paper(x) {                                             // stacked paper cut-outs
      const c = ['#ffe3cf', '#ffc0ab', '#ff9a8b', '#f7707a', '#e24a62', '#b92c52', '#7d1a43']; fill(x, c[0]); const r = rnd(33);
      for (let k = 1; k < 7; k++) { const R = 430 - k * 58, ph = r() * 6, n = 5 + k % 3; x.save(); x.shadowColor = 'rgba(80,10,40,.42)'; x.shadowBlur = 26; x.shadowOffsetX = 9; x.shadowOffsetY = 14; x.beginPath(); for (let i = 0; i <= 120; i++) { const a = i / 120 * TAU, q = R + Math.sin(a * n + ph) * 24 + Math.sin(a * 2 + ph * 2) * 20; x.lineTo(430 + Math.cos(a) * q, 400 + Math.sin(a) * q); } x.fillStyle = c[k]; x.fill(); x.restore(); }
      text(x, 'Paper', 46, 684, 78, '#7d1a43', 800); text(x, 'Engines', 46, 754, 78, '#7d1a43', 800); text(x, 'Twelve Volt Choir', 752, 76, 32, '#7d1a43', 700, 'right');
    },
    salt(x) {
      fill(x, lg(x, [0, 0, 0, 470], [[0, '#a9b6ea'], [.5, '#e6bfdc'], [1, '#ffe3d3']])); disc(x, 500, 330, 104, '#fff8ee');
      x.fillStyle = lg(x, [0, 470, 0, S], [[0, '#ffe6d8'], [.45, '#dcc4e2'], [1, '#98a9e0']]); x.fillRect(0, 470, S, 330);
      x.fillStyle = '#9a8cc4'; x.beginPath(); x.moveTo(0, 470); for (const [a, b] of [[90, 440], [170, 456], [260, 418], [350, 452], [440, 462], [600, 446], [700, 424], [800, 448]]) x.lineTo(a, b); x.lineTo(800, 470); x.fill();
      const r = rnd(5); for (let i = 0; i < 60; i++) { const y = 478 + (i / 60) ** 1.6 * 320, w = (30 + r() * 120) * (.4 + i / 60); x.fillStyle = `rgba(255,250,242,${.75 - i / 120})`; x.fillRect(500 - w / 2 + (r() - .5) * 60, y, w, 2 + i / 18); }
      x.strokeStyle = 'rgba(255,255,255,.55)'; x.lineWidth = 2.5; for (let i = -5; i <= 5; i++) { x.beginPath(); x.moveTo(400 + i * 40, 482); x.lineTo(400 + i * 260, S); x.stroke(); }
      text(x, 'Salt Flats', 48, 120, 84, '#fff', 800); text(x, 'Ama Corrigan', 50, 168, 34, '#fff', 600);
    },
    night(x) {
      fill(x, lg(x, [0, 0, S, S], [[0, '#1a2a8f'], [1, '#0a1147']])); x.lineJoin = x.lineCap = 'round';
      const L = [['#ffd23f', [[-20, 560], [230, 560], [370, 700], [370, 830]]], ['#ff5d73', [[-20, 300], [190, 300], [300, 190], [600, 190], [730, 320], [830, 320]]], ['#43d6f5', [[500, -20], [500, 110], [660, 270], [660, 560], [560, 660], [560, 830]]], ['#ffffff', [[110, -20], [110, 420], [230, 540], [450, 540], [660, 330], [830, 500]]], ['#8f7bff', [[-20, 690], [150, 690], [330, 510], [330, 190], [440, 80], [830, 80]]]];
      for (const [c, p] of L) { x.strokeStyle = c; x.lineWidth = 22; x.shadowColor = c; x.shadowBlur = 26; x.beginPath(); p.forEach(q => x.lineTo(...q)); x.stroke(); x.shadowBlur = 0; for (const q of p.slice(1, -1)) { disc(x, ...q, 19, '#fff'); disc(x, ...q, 10, '#0d1757'); } }
      text(x, 'Night Bus Atlas', 752, 716, 62, '#fff', 800, 'right'); text(x, 'Odalys Reyes', 752, 760, 32, '#c4ccff', 600, 'right');
    },
    ceramic(x) {
      fill(x, lg(x, [0, 0, S, S], [[0, '#ffffff'], [1, '#dbe4f4']])); const g = lg(x, [180, 0, 620, 0], [[0, '#cfdcf3'], [.3, '#ffffff'], [.7, '#dfe8f8'], [1, '#9db4de']]);
      x.fillStyle = 'rgba(40,70,140,.18)'; x.beginPath(); x.ellipse(430, 716, 230, 26, 0, 0, TAU); x.fill();
      const vase = () => { x.beginPath(); x.moveTo(330, 170); x.bezierCurveTo(336, 290, 170, 330, 176, 500); x.bezierCurveTo(182, 640, 290, 700, 320, 716); x.lineTo(480, 716); x.bezierCurveTo(510, 700, 618, 640, 624, 500); x.bezierCurveTo(630, 330, 464, 290, 470, 170); x.closePath(); };
      vase(); x.fillStyle = g; x.fill(); x.save(); vase(); x.clip(); x.lineCap = 'round'; x.strokeStyle = '#1d4fd0'; for (let i = 0; i < 9; i++) { x.lineWidth = 9 + (i % 3) * 9; x.globalAlpha = .92; x.beginPath(); for (let k = 0; k <= 40; k++) { const u = k / 40; x.lineTo(150 + u * 500, 300 + i * 46 + Math.sin(u * 7 + i * .9) * 24); } x.stroke(); } x.globalAlpha = 1; x.fillStyle = lg(x, [170, 0, 630, 0], [[0, 'rgba(20,40,110,.22)'], [.3, 'rgba(255,255,255,.30)'], [.42, 'rgba(255,255,255,0)'], [1, 'rgba(10,25,90,.40)']]); x.fillRect(0, 0, S, S); x.restore();
      x.fillStyle = '#c3d1ee'; x.beginPath(); x.ellipse(400, 170, 70, 15, 0, 0, TAU); x.fill(); text(x, 'Ceramic', 46, 92, 72, '#1d4fd0', 800); text(x, 'Hotel Lumen', 752, 88, 32, '#1d4fd0', 600, 'right');
    },
    tidal(x) {
      fill(x, lg(x, [0, 0, 0, S], [[0, '#ffd9c7'], [1, '#f7a98f']])); disc(x, 560, 250, 122, '#ef4f3c'); ['#58a3bd', '#2d7593', '#174d6c'].forEach((c, i) => { x.fillStyle = c; x.beginPath(); x.moveTo(0, S); for (let k = 0; k <= 60; k++) x.lineTo(k / 60 * S, 430 + i * 108 + Math.sin(k / 60 * 9 + i * 2) * 24); x.lineTo(S, S); x.fill(); });
      x.fillStyle = '#fffaf4'; x.fillRect(110, 380, 270, 30); x.fillRect(136, 410, 20, 150); x.fillRect(334, 410, 20, 150); x.fillRect(196, 300, 96, 66); x.fillRect(236, 366, 16, 16); text(x, 'Tidal Office', 48, 700, 78, '#fff', 800); text(x, 'June Abacus', 50, 748, 34, '#fff', 600);
    },
    static(x) {
      fill(x, '#f7e7c4'); const r = rnd(4), n = 20, c = 640 / n; for (let i = 0; i < n; i++) for (let j = 0; j < n; j++) { const d = Math.hypot(i - n / 2 + .5, j - n / 2 + .5) / n, v = r() * (1.15 - d * 1.5); disc(x, 80 + (i + .5) * c, 60 + (j + .5) * c, c * .47 * Math.max(.12, Math.min(1, v * 1.7)), v > .5 ? '#d6452f' : v > .28 ? '#eb9a2a' : '#2d2622'); }
      text(x, 'Postcards from Static', 80, 748, 40, '#2d2622', 800);
    },
  };
  function own(x, a) { const h = [...a.title].reduce((s, c) => (s * 31 + c.charCodeAt(0)) | 0, 7) >>> 0; fill(x, lg(x, [0, 0, S, S], [[0, `hsl(${h % 360} 80% 66%)`], [1, `hsl(${(h + 70) % 360} 75% 52%)`]])); disc(x, 560, 300, 250, 'rgba(255,255,255,.22)'); disc(x, 300, 520, 190, 'rgba(255,255,255,.18)'); let z = 84; do { x.font = `800 ${z}px Inter`; z -= 4; } while (x.measureText(a.title).width > 700 && z > 24); text(x, a.title, 48, 690, z, '#fff', 800); text(x, a.artist, 50, 742, 34, '#fff', 600); }

  BY.cover = a => {                                        // cached master
    if (a.master) return a.master; const c = a.master = document.createElement('canvas'); c.width = c.height = S; const x = c.getContext('2d');
    if (COVER[a.id]) { COVER[a.id](x); if (a.kind === 'file') grain(x, .10); } else own(x, a);
    return c;
  };
  BY.listArt = l => {
    const c = document.createElement('canvas'); c.width = c.height = 600; const x = c.getContext('2d');
    if (l.star) { x.fillStyle = lg(x, [0, 0, 600, 600], [[0, '#ff6b8f'], [1, '#f0224f']]); x.fillRect(0, 0, 600, 600); x.translate(300, 312); x.fillStyle = x.strokeStyle = '#fff'; x.beginPath(); for (let i = 0; i < 10; i++) { const a = i * Math.PI / 5 - Math.PI / 2, r = i % 2 ? 76 : 172; x.lineTo(Math.cos(a) * r, Math.sin(a) * r); } x.lineJoin = 'round'; x.lineWidth = 26; x.closePath(); x.fill(); x.stroke(); }
    else { x.fillStyle = lg(x, [0, 0, 600, 600], [[0, l.colors[0]], [1, l.colors[1]]]); x.fillRect(0, 0, 600, 600); for (let i = 0; i < 4; i++) { x.strokeStyle = `rgba(255,255,255,${.34 - i * .07})`; x.lineWidth = 40; x.beginPath(); x.arc(460, 460, 100 + i * 92, 0, TAU); x.stroke(); } }
    return c;
  };
  const lum = k => .2126 * (k[0] / 255) ** 2.2 + .7152 * (k[1] / 255) ** 2.2 + .0722 * (k[2] / 255) ** 2.2, css = p => `rgb(${p.slice(0, 3).map(Math.round).join()})`;
  // reads a cover's colours: accents for both themes, and whether its top edge is dark
  BY.paletteOf = (a, img) => {
    const c = document.createElement('canvas'); c.width = c.height = 12; const x = c.getContext('2d', { willReadFrequently: true }); x.drawImage(img, 0, 0, 12, 12); const d = x.getImageData(0, 0, 12, 12).data, L = []; let top = 0;
    for (let i = 0; i < d.length; i += 4) { const [r, g, b] = [d[i], d[i + 1], d[i + 2]], mx = Math.max(r, g, b), mn = Math.min(r, g, b); L.push([r, g, b, (mx - mn) / (mx || 1) * (.4 + mx / 400)]); if (i < 12 * 4 * 2) top += lum([r, g, b]) < .2 ? 1 : 0; } a.topDark = top > 13; L.sort((p, q) => q[3] - p[3]);
    let k; if (a.ink) k = a.ink.match(/\w\w/g).map(h => parseInt(h, 16)); else { k = L[0].slice(0, 3); while (lum(k) > .15) k = k.map(v => v * .94); a.ink = css(k); } if (!a.wash) a.wash = [css(L[0]), css(L[30]), css(L[80])];
    let t = k.slice(); while (lum(t) < .34) t = t.map(v => v + (255 - v) * .06); a.tone = css(t); return a;
  };
  // the untouched picture behind an album or playlist
  BY.art = async d => { if (d.pic) { try { return await createImageBitmap(d.pic); } catch (e) { d.pic = null; } } return d.canvas || BY.cover(d); };
})();
