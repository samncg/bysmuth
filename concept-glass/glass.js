/* Liquid glass.
   For each glass element we take a cross-section of its rim (a convex curve),
   send a ray straight down at every point, bend it with Snell's law and note how
   far sideways it lands. That is done three times, with a different refractive
   index for red, green and blue, which is what splits colour at the edges.
   The offsets are baked into displacement maps and applied to whatever is
   behind the element through backdrop-filter, so the live page is refracted.
   backdrop-filter: url() needs Chromium (Chrome, Edge, Android WebView);
   elsewhere the glass falls back to a plain blur. */
(function () {
  const BY = (window.BY = window.BY || {});
  const chromium = !!(window.chrome || (navigator.userAgentData && navigator.userAgentData.brands.some(b => /Chromium/.test(b.brand)))) && !/firefox/i.test(navigator.userAgent);
  const NS = 'http://www.w3.org/2000/svg';
  let svg, uid = 0; const items = new Map(), cache = new Map();
  const P = { bend: 1, fringe: 1, frost: 1 };      // user-tunable, 1 = as designed

  // Sideways travel (px) of a ray entering at distance d from the edge.
  function rim(o, ior, n = 256) {
    const lut = new Float32Array(n + 1);
    for (let i = 0; i <= n; i++) {
      const t = Math.max(i / n, .004), u = 1 - t, f = 1 - u ** o.curve;
      const height = o.height * f ** (1 / o.curve), slope = (o.height / o.rim) * u ** (o.curve - 1) * f ** (1 / o.curve - 1);
      const incoming = Math.atan(slope), inside = Math.asin(Math.sin(incoming) / ior);
      lut[i] = Math.tan(incoming - inside) * (height + o.depth);
    }
    return lut;
  }

  function maps(w, h, o) {
    const key = [w, h, o.rx, o.ry, o.n, o.rim, o.height, o.depth, o.curve, o.fringe, P.bend, P.fringe].join(); if (cache.has(key)) return cache.get(key);
    const spread = .11 * P.fringe * (o.fringe ?? 1), iors = [1.5 - spread, 1.5, 1.5 + spread * 1.35];   // red bends least, blue most
    const q = { ...o, height: o.height * P.bend, depth: o.depth * P.bend }, luts = iors.map(i => rim(q, i)); let max = 1; for (const l of luts) for (const v of l) if (v > max) max = v;
    const cs = luts.map(() => { const c = document.createElement('canvas'); c.width = w; c.height = h; const x = c.getContext('2d'); return { c, x, d: x.createImageData(w, h) }; });
    const hw = w / 2, hh = h / 2, rx = Math.min(o.rx, hw), ry = Math.min(o.ry, hh), n = o.n;
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
      const px = x + .5 - hw, py = y + .5 - hh, sx = px < 0 ? -1 : 1, sy = py < 0 ? -1 : 1, qx = Math.abs(px) - hw + rx, qy = Math.abs(py) - hh + ry; let d, gx, gy;
      if (qx > 0 && qy > 0) { const a = qx / rx, b = qy / ry, f = (a ** n + b ** n) ** (1 / n), g = f ** (1 - n), u = a ** (n - 1) / rx * g, v = b ** (n - 1) / ry * g, l = Math.hypot(u, v); d = (1 - f) / l; gx = sx * u / l; gy = sy * v / l; }      // distance to a superellipse corner
      else { const zx = hw - Math.abs(px), zy = hh - Math.abs(py); if (zx < zy) { d = zx; gx = sx; gy = 0; } else { d = zy; gx = 0; gy = sy; } }
      const k = Math.min(1, Math.max(0, d / o.rim)) * 256, i = k | 0, f = k - i, p = (y * w + x) * 4;
      for (let c = 0; c < 3; c++) { const L = luts[c], v = d >= o.rim ? 0 : L[i] + (L[Math.min(256, i + 1)] - L[i]) * f, D = cs[c].d.data; D[p] = 127.5 + -gx * v / max * 127.5 + .5; D[p + 1] = 127.5 + -gy * v / max * 127.5 + .5; D[p + 2] = 128; D[p + 3] = 255; }
    }
    const out = { scale: max * 2, url: cs.map(s => { s.x.putImageData(s.d, 0, 0); return s.c.toDataURL(); }) };
    cache.set(key, out); if (cache.size > 60) cache.delete(cache.keys().next().value); return out;
  }

  // The corner as CSS draws it. corner-shape: superellipse(k) is the curve |x|^n + |y|^n = 1 with n = 2^k; a plain circle is n = 2.
  function shape(el) {
    const c = getComputedStyle(el), [a, b] = c.borderTopLeftRadius.split(' ').map(parseFloat), s = c.cornerTopLeftShape || 'round', k = s === 'squircle' ? 2 : parseFloat((s.match(/superellipse\(([-\d.]+)/) || [])[1]);
    return { rx: Math.max(a || 0, .5), ry: Math.max((b ?? a) || 0, .5), n: Number.isFinite(k) ? 2 ** k : 2 };
  }

  function build(el) {
    const o = items.get(el); if (!o) return; const w = Math.round(el.offsetWidth), h = Math.round(el.offsetHeight); if (!w || !h) return;
    if (!chromium) { const b = `blur(${(o.blur + 6) * P.frost}px) saturate(1.6)`; el.style.backdropFilter = el.style.webkitBackdropFilter = b; return; }
    const sig = [w, h, P.bend, P.fringe, P.frost].join(); if (o.sig === sig) return; o.sig = sig;
    const m = maps(w, h, { ...o, ...shape(el) });
    if (!svg) { svg = document.createElementNS(NS, 'svg'); svg.setAttribute('width', 0); svg.setAttribute('height', 0); svg.setAttribute('aria-hidden', 'true'); svg.style.cssText = 'position:absolute;top:0;left:0;pointer-events:none'; document.body.append(svg); }
    const id = 'glass' + ++uid, img = (c, n) => `<feImage href="${m.url[c]}" x="0" y="0" width="${w}" height="${h}" preserveAspectRatio="none" result="m${n}"/><feDisplacementMap in="src" in2="m${n}" scale="${m.scale.toFixed(2)}" xChannelSelector="R" yChannelSelector="G" result="d${n}"/>`;
    const only = (n, i) => `<feColorMatrix in="d${n}" values="${[0, 1, 2].map(r => [0, 1, 2, 3, 4].map(c => (r === i && c === i ? 1 : 0)).join(' ')).join(' ')} 0 0 0 1 0" result="c${n}"/>`;
    const f = document.createElementNS(NS, 'filter'); f.id = id; for (const [k, v] of Object.entries({ x: 0, y: 0, width: w, height: h, filterUnits: 'userSpaceOnUse', primitiveUnits: 'userSpaceOnUse', 'color-interpolation-filters': 'sRGB' })) f.setAttribute(k, v);
    f.innerHTML = `<feGaussianBlur in="SourceGraphic" stdDeviation="${(o.blur * P.frost).toFixed(2)}" result="src"/>${img(0, 'r')}${img(1, 'g')}${img(2, 'b')}${only('r', 0)}${only('g', 1)}${only('b', 2)}<feBlend in="cr" in2="cg" mode="screen" result="rg"/><feBlend in="rg" in2="cb" mode="screen" result="rgb"/><feColorMatrix in="rgb" type="saturate" values="${o.saturate}"/><feGaussianBlur stdDeviation=".32"/>`;   // the last pass only smooths the 8-bit map
    svg.append(f); el.style.backdropFilter = `url(#${id})`; if (o.node) { const old = o.node; setTimeout(() => old.remove(), 120); } o.node = f;
  }

  const ro = new ResizeObserver(es => es.forEach(e => build(e.target)));
  // rim: width of the curved edge. height, depth: thickness of the glass. curve: 2 is a dome, 4 a flat slab with rolled edges.
  BY.glass = (el, o = {}) => { items.set(el, { rim: 18, height: 16, depth: 18, curve: 4, blur: 1.1, saturate: 1.35, ...o }); el.classList.add('glass'); ro.observe(el); build(el); return el; };
  BY.glass.set = (k, v) => { P[k] = v; for (const el of items.keys()) build(el); };
  BY.glass.P = P; BY.glass.real = chromium; BY.glass.shape = shape;
})();
