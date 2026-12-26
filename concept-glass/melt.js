/* Cover art that melts into its own background.
   The cover is sharp in the middle and blurs towards its edges. Past them, the
   colours found right at each edge carry on outwards, so the background always
   matches the side of the cover it touches. The blur keeps growing, then fades to
   the theme's black or white. It comes from the mip levels of a small copy of the
   cover with its edges already extended, sampled with a cubic filter so no blocks
   show.
   In CD mode the picture behind is all blur, and a disc printed with the cover is
   drawn on top, with the clear middle, mirror band and rim of a real CD. Its rainbow
   is calculated from the real groove spacing of a CD, once, and stays with the light
   while the print turns underneath.
   The last pass traces the player's glass: every pixel bends nine wavelengths by
   Snell's law, each with its own refractive index, and adds them back up. */
(function () {
  const BY = (window.BY = window.BY || {}), N = 1024, P = 512, MAX = 6;   // P: the extended copy, with the cover in its middle half
  const VS = '#version 300 es\nin vec2 aP; void main(){ gl_Position=vec4(aP,0.,1.); }';
  const SCENE = `#version 300 es
precision highp float; precision highp int;
uniform vec2 uRes,uFade; uniform float uDpr,uMelt,uTime,uRow; uniform vec4 uA,uB; uniform vec2 uPlain; uniform vec3 uTheme; uniform sampler2D tA,tB,eA,eB; out vec4 o;
vec3 cubic(sampler2D s,vec2 uv,float L){
  vec2 z=vec2(textureSize(s,int(L))), p=uv*z-.5, i=floor(p), f=p-i, g=1.-f, w0=g*g*g/6., w1=(4.-6.*f*f+3.*f*f*f)/6., w3=f*f*f/6., a=w0+w1, b=1.-a;
  vec2 u=(i-.5+w1/a)/z, v=(i+1.5+w3/b)/z;
  return (textureLod(s,vec2(u.x,u.y),L).rgb*a.x+textureLod(s,vec2(v.x,u.y),L).rgb*b.x)*a.y+(textureLod(s,vec2(u.x,v.y),L).rgb*a.x+textureLod(s,vec2(v.x,v.y),L).rgb*b.x)*b.y;
}
vec3 blurred(sampler2D s,vec2 uv,float sigma,vec3 sharp){      // sigma as a share of the cover's width
  float L=clamp(log2(max(sigma*${P / 2}.*1.5,1e-4)),-1.,7.); uv=uv*.5+.25; if(L<=-1.)return sharp; if(L<0.)return mix(sharp,cubic(s,uv,0.),L+1.);
  float f=floor(L); return mix(cubic(s,uv,f),cubic(s,uv,f+1.),L-f);
}
vec4 layer(sampler2D s,sampler2D e,vec4 a,vec2 p,float plain){             // a: centre x, centre y, half size
  float S=a.z*2., gap=max(uRes.x*.5-a.z,0.); vec2 d=p-a.xy; float ex=abs(d.x)-a.z, ey=abs(d.y)-a.z;
  float ix=mix(min(gap*1.5,.17*S),d.x>0.?.34*S:0.,uRow)*uMelt, ox=mix(1.,mix(.30,.50,uRow)*S,uMelt), iy=(d.y>0.?.27:.10)*(1.-uRow)*S*uMelt, oy=mix(1.,(d.y>0.?.36:.24)*S,uMelt);
  float kx=clamp((ex+ix)/(ix+ox),0.,1.), ky=clamp((ey+iy)/(iy+oy),0.,1.), k=max(1.-(1.-kx)*(1.-ky),plain);
  vec2 uv=d/S+.5; uv+=k*k*.085*vec2(sin(uTime*.23+uv.y*2.6),cos(uTime*.19+uv.x*2.2)); vec3 sharp=texture(s,uv).rgb, c=blurred(e,uv,.17*pow(k,1.75),sharp);
  float l=dot(c,vec3(.2126,.7152,.0722)); return vec4(clamp(mix(vec3(l),c,1.+.08*k),0.,1.),k);
}
float hash(vec2 p){ vec3 q=fract(vec3(p.xyx)*.1031); q+=dot(q,q.yzx+33.33); return fract((q.x+q.y)*q.z); }
void main(){
  vec2 p=vec2(gl_FragCoord.x,uRes.y*uDpr-gl_FragCoord.y)/uDpr; if(p.y>=uFade.y){ o=vec4(uTheme,1.); return; } vec4 c=layer(tA,eA,uA,p,uPlain.x);
  if(uB.w>0.){ vec4 b=layer(tB,eB,uB,p,uPlain.y); float W=uRes.x, off=(uB.x-W*.5)/W, t=clamp(1.-abs(off),0.,1.), s=mix(.05,.6,max(c.w,b.w))*W, x=off>0.?p.x:W-p.x, m=mix(W+s,-s,t); c=mix(c,b,smoothstep(m-s,m+s,x)); }
  float g=smoothstep(uFade.x,uFade.y,p.y); vec3 col=mix(c.rgb,uTheme,max(g,c.w*.03)); o=vec4(col+(hash(gl_FragCoord.xy)-.5)/200.,1.);
}`;
  const DISC_VS = `#version 300 es
precision highp float; in vec2 aP; uniform vec2 uRes,uC; uniform float uR,uPad; uniform mat3 uM; out vec2 vL; out vec3 vPos;
void main(){ vL=aP*uPad; vec3 p=uM*vec3(vL*uR,0.); vPos=p+vec3(uC.x-.5*uRes.x,.5*uRes.y-uC.y,0.); float w=1.-p.z/1100.; vec2 c=vec2(uC.x/uRes.x*2.-1.,1.-uC.y/uRes.y*2.); gl_Position=vec4(c*w+p.xy*2./uRes,0.,w); }`;
  // How the light falls on a disc, worked out once. A CD's track is a spiral with 1.6 micrometres between its turns, so it splits light like a fine
  // comb: from each of two long lamps it sends on the colour whose waves fit the detour across the track, where lamp, spot and eye line up with the middle.
  const LIGHT = `#version 300 es
precision highp float; out vec4 o;
vec3 spectrum(float w){ if(w<382.||w>718.)return vec3(0.); float x=(w-400.)/300.; vec3 y=vec3(3.545,2.867,2.294)*(x-vec3(.695,.494,.283)); return clamp(1.-y*y-vec3(.023,.159,.535),0.,1.)*smoothstep(-.06,.04,x)*smoothstep(1.06,.96,x); }
vec2 way(float d,float far){ return vec2(cos(radians(d)),sin(radians(d)))*far; }
void main(){
  vec2 v=(gl_FragCoord.xy/128.-1.)*vec2(1.34,-1.34), p=v/max(length(v),.02); vec3 eye=normalize(vec3(-v.x,-.6-v.y,5.)), c=vec3(0.);
  for(int i=0;i<60;i++){
    bool top=i<44; float t=top?(float(i)+.5)/44.:(float(i)-43.5)/16.; vec2 at=top?mix(way(130.,3.45),way(58.,3.9),t):mix(way(-8.,3.6),way(-24.,3.8),t);
    vec3 l=vec3(at-v,4.2); float far=length(l); vec2 h=eye.xy+l.xy/far; float aside=h.y*p.x-h.x*p.y; if(abs(aside)>.18)continue;
    float nm=abs(dot(h,p))*1600.; c+=(spectrum(nm)+.5*spectrum(nm/2.)+.2*spectrum(nm/3.))*exp(-aside*aside/.0036)*(top?1.2/44.:.45/16.)*4.2/far;
  }
  float most=max(c.r,max(c.g,c.b))/.1055; o=vec4(most>0.?clamp(c*1.2*pow(most,-.38)/.1055/1.6,0.,1.):vec3(0.),1.);   // lifts the wide, faint fan opposite the lamp
}`;
  // The parts of a real CD, measured from its middle: a hole to .125, clear plastic to .300, a bare mirror to .372, the print to .962, a clear rim from .976
  const DISC = `#version 300 es
precision highp float; in vec2 vL; in vec3 vPos; out vec4 o; uniform mat3 uM; uniform float uSpin,uBlank,uAlpha,uShadow,uPx; uniform sampler2D uArt,uNoise,uLight;
float aa;
float ring(float l,float mid,float w){ float d=(l-mid)/max(w,.7*aa); return exp(-d*d); }
float speck(vec2 q){ return textureLod(uNoise,q/256.,0.).r; }
void main(){
  vec2 v=vec2(vL.x,-vL.y); float l=max(length(v),1e-4); aa=max(fwidth(length(vL)),1e-4);
  if(uShadow>0.){ float a=smoothstep(1.+uShadow,1.-uShadow*1.4,l)*uAlpha; o=vec4(vec3(.05,.06,.12)*a,a); return; }
  float whole=smoothstep(1.,1.-1.6*aa,l)*smoothstep(.125-aa,.125+aa,l); if(whole<.004)discard;
  float fine=clamp(uPx/280.,.25,1.), big=smoothstep(80.,220.,uPx);                               // the smallest details would only flicker on a small disc
  vec2 turn=vec2(cos(uSpin),sin(uSpin)), q=vec2(turn.x*v.x+turn.y*v.y,turn.x*v.y-turn.y*v.x);     // the same place on the print
  float way=atan(q.y,q.x)/6.28318, g=(speck(vec2(way*768.,l*494.))-.5)*fine, track=(speck(vec2(.5,l*300.))-.5)*fine;
  vec2 rd=v/l, u=v+(rd+vec2(-rd.y,rd.x))*g*.035+clamp(vec2(uM[2].x,-uM[2].y)*1.3,-.28,.28)+.02*turn;   // tilting moves the light, and no disc lies quite flat
  vec3 rainbow=textureLod(uLight,clamp(u*95.522+128.,1.,255.)/256.,0.).rgb*1.6; float m=min(max(rainbow.r,max(rainbow.g,rainbow.b)),1.);
  float a=dot(rd,vec2(-.07,-.998)), b=dot(rd,vec2(.96,.28)), sheen=.16+.70*pow(a*a,2.5)+.22*pow(b*b,4.), lit=-dot(rd,vec2(.10,.99));
  vec3 c=1.-(1.-vec3(.84,.852,.875)*(.58+.46*sheen+g*.05+track*.035)*(1.-.42*m))*(1.-min(rainbow*.8,1.));
  float inked=smoothstep(.372-aa,.372+aa,l)*smoothstep(.962+aa,.962-aa,l)*(1.-uBlank);
  vec3 print=texture(uArt,q*.5+.5).rgb*(.84+.20*sheen+g*.03+track*.02)*(1.-.60*m+.85*min(rainbow,1.3));   // the light tints what is bright
  print=1.-(1.-min(print,1.))*(1.-min(rainbow*.5,.92))*(1.-.05*sheen); c=mix(c,print,inked);          // and shines over what is dark
  if(l<.372){                                                                                       // the bare mirror, with the maker's code
    float w=way+.5, code=0.; if(l>.325&&l<.343&&w>.10&&w<.34)code=step(.45,speck(vec2(floor(w*560.)+.5,40.5))); if(l>.327&&l<.341&&w>.40&&w<.52)code=step(.5,speck(vec2(floor(w*420.)+.5,floor((l-.327)/.0036)+90.5)));
    c=mix(vec3(.80,.812,.835)*(.40+.62*sheen)*(1.-.28*code*big)+rainbow*.05,c,smoothstep(.360-aa,.360+aa,l));
  }
  c*=(1.-.35*big*ring(l,.366,.004))*(1.-.12*ring(l,.968,.006));
  float solid=smoothstep(.300-aa,.300+aa,l)*smoothstep(.976+aa,.976-aa,l); vec4 disc=vec4(clamp(c,0.,1.),1.);
  if(solid<1.){                                                                                     // clear plastic, seen by the light on its moulded edges
    float up=max(lit,0.), down=max(-lit,0.), glow=.09+.13*sheen, dark=0.;
    if(l<.31){ glow+=ring(l,.133,.006)*(.25+.45*up)+big*(ring(l,.182,.0028)*.16+ring(l,.262,.006)*(.12+.55*up)+ring(l,.284,.005)*(.08+.40*down)); dark=ring(l,.141,.006)*.22*down+big*(ring(l,.187,.003)*.14+ring(l,.274,.006)*(.10+.28*up)+ring(l,.296,.004)*.30); }
    else { glow+=ring(l,.9955,.004)*(.30+.55*up+.2*down); dark=ring(l,.979,.004)*.32; }
    vec3 s=clamp(glow+rainbow*.1,0.,1.); disc=mix(vec4(s,1.-.9*(1.-min(dark,1.))*(1.-max(s.r,max(s.g,s.b)))),disc,solid);
  }
  o=disc*whole*uAlpha;
}`;
  const GLASS = `#version 300 es
precision highp float; precision highp int; uniform vec2 uRes; uniform float uDpr; uniform int uN; uniform vec4 uBox[${MAX}],uShape[${MAX}],uOpt[${MAX}]; uniform float uOn[${MAX}]; uniform vec3 uG; uniform sampler2D uScene; out vec4 o;
float bend(float t,float rim,float hgt,float dep,float cv,float n){ float u=1.-t, f=max(1.-pow(u,cv),1e-4), y=hgt*pow(f,1./cv), sl=hgt/rim*pow(u,cv-1.)*pow(f,1./cv-1.), a=atan(sl); return tan(a-asin(sin(a)/n))*(y+dep); }
float index(float t,float fr){ return 1.5+(t-.5)*(t>.5?.297:.22)*fr; }   // red to blue; real glass splits far less than this
vec3 basis(float t){ vec3 x=(vec3(t)-vec3(.08,.5,.92))/vec3(.30,.27,.30); return exp(-x*x); }
void main(){
  vec2 p=vec2(gl_FragCoord.x,uRes.y*uDpr-gl_FragCoord.y)/uDpr; vec3 c=texelFetch(uScene,ivec2(gl_FragCoord.xy),0).rgb;
  for(int j=0;j<${MAX};j++){ if(j>=uN)break;
    vec2 h=uBox[j].zw*.5, e=p-uBox[j].xy-h; if(abs(e.x)>h.x+1.||abs(e.y)>h.y+1.)continue; vec4 sh=uShape[j], op=uOpt[j];
    vec2 r=min(sh.xy,h), q=abs(e)-h+r, sg=vec2(e.x<0.?-1.:1.,e.y<0.?-1.:1.), n; float d;
    if(q.x>0.&&q.y>0.){ vec2 u=max(q/r,1e-4); float x=sh.z, f=pow(pow(u.x,x)+pow(u.y,x),1./x); vec2 g=pow(u,vec2(x-1.))/r*pow(f,1.-x); float l=length(g); d=(1.-f)/l; n=sg*g/l; }
    else { vec2 z=h-abs(e); if(z.x<z.y){ d=z.x; n=vec2(sg.x,0.); } else { d=z.y; n=vec2(0.,sg.y); } }
    float a=smoothstep(-.5/uDpr,.5/uDpr,d)*uOn[j]; if(a<=0.)continue;
    float t=clamp(d/sh.w,.004,1.); vec3 sum=vec3(0.),wt=vec3(0.);
    for(int i=0;i<9;i++){ float k=float(i)/8.; vec3 w=basis(k); float an=float(i)*2.39996, rr=sqrt((float(i)+.5)/9.)*op.w*uG.z;
      vec2 s=p-n*(t<1.?bend(t,sh.w,op.x*uG.x,op.y*uG.x,op.z,index(k,uG.y*1.3)):0.)+vec2(cos(an),sin(an))*rr; sum+=textureLod(uScene,vec2(s.x,uRes.y-s.y)/uRes,log2(1.+.6*op.w*uG.z*uDpr)).rgb*w; wt+=w; }
    vec3 g=sum/wt; float l=dot(g,vec3(.2126,.7152,.0722)); c=mix(c,clamp(mix(vec3(l),g,1.2),0.,1.),a);
  }
  o=vec4(c,1.);
}`;

  BY.Melt = class {
    constructor(canvas) {
      const gl = this.gl = canvas.getContext('webgl2', { alpha: false, antialias: false }); if (!gl) throw new Error('WebGL2 unavailable'); this.canvas = canvas;
      const link = (f, v = VS) => { const p = gl.createProgram(); for (const [t, s] of [[gl.VERTEX_SHADER, v], [gl.FRAGMENT_SHADER, f]]) { const h = gl.createShader(t); gl.shaderSource(h, s); gl.compileShader(h); if (!gl.getShaderParameter(h, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(h)); gl.attachShader(p, h); } gl.bindAttribLocation(p, 0, 'aP'); gl.linkProgram(p); if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p)); return { p, u: new Proxy({}, { get: (o, k) => (k in o ? o[k] : (o[k] = gl.getUniformLocation(p, k))) }) }; };
      this._link = link; this.s = link(SCENE); this.g = link(GLASS); gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW); gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
      gl.useProgram(this.s.p); gl.uniform1i(this.s.u.tA, 0); gl.uniform1i(this.s.u.tB, 1); gl.uniform1i(this.s.u.eA, 4); gl.uniform1i(this.s.u.eB, 5); gl.useProgram(this.g.p); gl.uniform1i(this.g.u.uScene, 2);
      this.buf = gl.createTexture(); this.fbo = gl.createFramebuffer(); gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, this.buf); this._wrap(gl.LINEAR_MIPMAP_LINEAR);
    }
    _wrap(min, edge) { const gl = this.gl; for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, min], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, edge || gl.MIRRORED_REPEAT], [gl.TEXTURE_WRAP_T, edge || gl.MIRRORED_REPEAT]]) gl.texParameteri(gl.TEXTURE_2D, k, v); }
    texture(src) {           // any image, cropped to a square: { art, ext }
      const c = this.pad || (this.pad = document.createElement('canvas')); c.width = c.height = N; const x = c.getContext('2d'), k = N / Math.min(src.width, src.height), w = src.width * k, h = src.height * k; x.fillStyle = '#888'; x.fillRect(0, 0, N, N); x.imageSmoothingQuality = 'high'; x.drawImage(src, (N - w) / 2, (N - h) / 2, w, h);
      const gl = this.gl, up = (from, edge) => { const t = gl.createTexture(); gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, t); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE, from); gl.generateMipmap(gl.TEXTURE_2D); this._wrap(gl.LINEAR_MIPMAP_LINEAR, edge); return t; };
      return { art: up(c), ext: up(this._extend(c), gl.CLAMP_TO_EDGE) };
    }
    _extend(c) {             // the outer 1.5% of each side, averaged and pulled outwards
      const mk = () => Object.assign(document.createElement('canvas'), { width: P, height: P }), e = this.ext || (this.ext = mk()), l = this.line || (this.line = mk()), x = e.getContext('2d'), y = l.getContext('2d'), q = P / 4, m = P / 2, d = Math.round(N * .015);
      x.imageSmoothingQuality = y.imageSmoothingQuality = 'high'; x.drawImage(c, 0, 0, N, N, q, q, m, m);
      for (const i of [0, 1, 2]) for (const j of [0, 1, 2]) {
        if (i === 1 && j === 1) continue; const at = v => [0, 0, N - d][v], sz = v => (v === 1 ? N : d), out = v => (v === 1 ? m : 1), to = v => [0, q, q + m][v], w = out(i), h = out(j);
        y.drawImage(c, at(i), at(j), sz(i), sz(j), 0, 0, w, h); x.imageSmoothingEnabled = false; x.drawImage(l, 0, 0, w, h, to(i), to(j), i === 1 ? m : q, j === 1 ? m : q); x.imageSmoothingEnabled = true;
      }
      return e;
    }
    free(t) { this.gl.deleteTexture(t.art); this.gl.deleteTexture(t.ext); }
    // o: {w, h, dpr, a: [cx, cy, half], ta, plainA, b, tb, plainB, melt, row, theme: [r, g, b], fade: [y0, y1], time}
    scene(o, direct) {
      const gl = this.gl, c = this.canvas, W = Math.round(o.w * o.dpr), H = Math.round(o.h * o.dpr), { p, u } = this.s; this.o = o;
      if (c.width !== W || c.height !== H) { c.width = W; c.height = H; } if (!direct && this.sized !== W + 'x' + H) { this.sized = W + 'x' + H; gl.activeTexture(gl.TEXTURE2); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, W, H, 0, gl.RGBA, gl.UNSIGNED_BYTE, null); gl.generateMipmap(gl.TEXTURE_2D); gl.bindFramebuffer(gl.FRAMEBUFFER, this.fbo); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, this.buf, 0); }
      gl.bindFramebuffer(gl.FRAMEBUFFER, direct ? null : this.fbo); gl.viewport(0, 0, W, H); gl.useProgram(p); const A = o.ta, B = o.tb || A; [[0, A.art], [1, B.art], [4, A.ext], [5, B.ext]].forEach(([i, t]) => { gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, t); });
      gl.uniform2f(u.uRes, o.w, o.h); gl.uniform1f(u.uDpr, o.dpr); gl.uniform4f(u.uA, ...o.a, 1); gl.uniform4f(u.uB, ...(o.b || [0, 0, 1]), o.b ? 1 : 0); gl.uniform2f(u.uPlain, +(o.plainA || 0), +(o.plainB || 0)); gl.uniform1f(u.uMelt, o.melt ?? 1); gl.uniform1f(u.uRow, o.row || 0);   // row 1: in a bar as tall as the cover, melting to the right only
      gl.uniform1f(u.uTime, o.time || 0); gl.uniform3f(u.uTheme, ...o.theme); gl.uniform2f(u.uFade, ...o.fade); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
    // works the light out on first use, and gives it as a picture for the small disc in the bar
    light() {
      if (this.lit) return this.lit; const gl = this.gl, S = 256, { p } = this._link(LIGHT), f = gl.createFramebuffer(), px = new Uint8Array(S * S * 4), c = Object.assign(document.createElement('canvas'), { width: S, height: S });
      this.lightTex = gl.createTexture(); gl.activeTexture(gl.TEXTURE6); gl.bindTexture(gl.TEXTURE_2D, this.lightTex); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, S, S, 0, gl.RGBA, gl.UNSIGNED_BYTE, null); this._wrap(gl.LINEAR, gl.CLAMP_TO_EDGE);
      gl.bindFramebuffer(gl.FRAMEBUFFER, f); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, this.lightTex, 0); gl.viewport(0, 0, S, S); gl.disable(gl.BLEND); gl.useProgram(p); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); gl.readPixels(0, 0, S, S, gl.RGBA, gl.UNSIGNED_BYTE, px);
      gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.deleteFramebuffer(f); gl.deleteProgram(p); c.getContext('2d').putImageData(new ImageData(new Uint8ClampedArray(px.buffer), S, S), 0, 0); return (this.lit = c.toDataURL());
    }
    // discs drawn over the scene, before the glass: {x, y, r, rx, ry, spin, tex, alpha}
    discs(list) {
      const gl = this.gl; if (!this.d) { this.d = this._link(DISC, DISC_VS); const px = new Uint8Array(65536 * 4); let s = 7; for (let i = 0; i < px.length; i++) { s = (Math.imul(s, 1664525) + 1013904223) >>> 0; px[i] = s >>> 24; } this.noise = gl.createTexture(); gl.activeTexture(gl.TEXTURE3); gl.bindTexture(gl.TEXTURE_2D, this.noise); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 256, 256, 0, gl.RGBA, gl.UNSIGNED_BYTE, px); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR); }
      const { p, u } = this.d; gl.useProgram(p); gl.uniform1i(u.uArt, 0); gl.uniform1i(u.uNoise, 3); gl.uniform1i(u.uLight, 6); gl.uniform2f(u.uRes, this.o.w, this.o.h); gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.activeTexture(gl.TEXTURE0);
      for (const d of list) {
        const sx = Math.sin(d.rx), cx = Math.cos(d.rx), sy = Math.sin(d.ry), cy = Math.cos(d.ry); gl.uniformMatrix3fv(u.uM, false, [cy, -sy * sx, -sy * cx, 0, cx, -sx, sy, cy * sx, cy * cx]); gl.uniform1f(u.uR, d.r); gl.uniform1f(u.uPx, d.r * this.o.dpr); if (d.tex) gl.bindTexture(gl.TEXTURE_2D, d.tex.art); gl.uniform1f(u.uBlank, d.tex ? 0 : 1); gl.uniform1f(u.uSpin, d.spin);
        for (const [s, dy, a] of [[.30, .13, .30], [.05, .015, .18], [0, 0, 1]]) { gl.uniform1f(u.uPad, s ? 1.4 : 1.01); gl.uniform1f(u.uShadow, s); gl.uniform1f(u.uAlpha, a * d.alpha); gl.uniform2f(u.uC, d.x, d.y + d.r * dy); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); }
      }
      gl.disable(gl.BLEND);
    }
    // boxes: {x, y, w, h, rx, ry, n, rim, height, depth, curve, blur, on}
    glass(boxes, optics) {
      const gl = this.gl, { p, u } = this.g, L = boxes.slice(0, MAX), F = f => new Float32Array(L.flatMap(f)); gl.activeTexture(gl.TEXTURE2); if (L.length) gl.generateMipmap(gl.TEXTURE_2D); gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.useProgram(p); gl.uniform2f(u.uRes, this.o.w, this.o.h); gl.uniform1f(u.uDpr, this.o.dpr); gl.uniform1i(u.uN, L.length); gl.uniform3fv(u.uG, optics);
      if (L.length) { gl.uniform4fv(u['uBox[0]'], F(b => [b.x, b.y, b.w, b.h])); gl.uniform4fv(u['uShape[0]'], F(b => [b.rx, b.ry, b.n, b.rim])); gl.uniform4fv(u['uOpt[0]'], F(b => [b.height, b.depth, b.curve, b.blur])); gl.uniform1fv(u['uOn[0]'], F(b => [b.on])); }
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
  };
})();
