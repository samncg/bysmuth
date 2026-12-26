/* The metal.
   One WebGL2 canvas sits under the HTML. Every element with a data-m attribute
   gets its own quad here, shaded as the same sheet of bismuth: brushed grain,
   a studio light that follows the tilt, and an oxide film whose thickness
   decides its colour. Discs use the same light plus real grating diffraction. */
(function () {
  const BY = (window.BY = window.BY || {});

  const COMMON = `#version 300 es
precision highp float;
uniform vec2 uRes; uniform float uTime,uGrain,uFilm; uniform vec2 uTilt;
uniform sampler2D uNoise,uHeat;
`;

  const LIGHT = `
out vec4 o;
// Interference colour for a film with this optical path difference, in nm.
// 0 is bare silver; then gold, magenta, blue, teal, and round again.
vec3 filmTint(float opd,float amt){
  float k=opd/1900.;
  vec3 c=.5+.5*cos(6.28318*opd/vec3(630.,540.,462.))*exp(-k*k);      // later orders wash out
  c=mix(c,(c.gbr+c.brg)*.5,.13);
  c=pow(mix(vec3(1.),c,.88),vec3(.76));
  float l=dot(c,vec3(.30,.55,.15));
  c*=mix(1.,.79/max(l,.25),.70);          // hold brightness so labels stay readable
  return mix(vec3(1.),c,clamp(amt,0.,1.));
}
float env(vec3 r){
  float s=.63+.11*clamp(r.y,-1.,1.);
  s+=.36*exp(-pow((r.x-.20)*3.1,2.));
  s+=.20*exp(-pow((r.x+.60)*4.6,2.));
  s-=.12*exp(-pow((r.x+.24)*4.2,2.));
  return s;
}
vec4 N4(vec2 u){return textureLod(uNoise,u,0.);}
vec3 viewDir(vec2 p){
  vec2 q=vec2(p.x-.5*uRes.x,.5*uRes.y-p.y)/uRes.y;
  return normalize(vec3(-q*1.05,1.));
}
float heatAt(vec2 p){return texture(uHeat,p/uRes).r;}
// p in px, y down. N in view space, y up.
vec3 metal(vec2 p,vec3 N,float opd,float amt){
  float g=(N4(vec2(p.x/9000.,p.y/171.)).r-.5)*1.1+(N4(vec2(p.x/2100.+.37,p.y/113.)).g-.5)*.8;
  float sp=N4(p/197.).b;
  N.y+=g*.20*uGrain; N.x+=(sp-.5)*.12*uGrain;
  N=normalize(N);
  vec3 V=viewDir(p); vec3 r=reflect(-V,N); r.xy+=uTilt*.36;
  float l=env(r)+g*.15*uGrain;
  float h=heatAt(p);
  opd+=h*980.+g*38.*uGrain+(sp-.5)*26.*uGrain;
  amt=max(amt*uFilm,smoothstep(.015,.30,h)*.96*min(uFilm*1.6,1.));
  vec3 t=filmTint(opd,amt);
  t=mix(t,vec3(1.),smoothstep(.72,1.15,l)*.42);        // hot spots go back to silver
  vec3 c=vec3(.88,.855,.88)*l*t;
  float glint=smoothstep(.90,1.,sp)*uGrain;
  c+=glint*l*l*.30*mix(vec3(1.),t*1.3,.8);
  return c;
}
float box(vec2 p,vec2 b,float r,out vec2 g){
  vec2 q=abs(p)-b+r; vec2 s=vec2(p.x<0.?-1.:1.,p.y<0.?-1.:1.);
  if(q.x>0.&&q.y>0.){float l=length(q); g=s*q/max(l,1e-3); return l-r;}
  if(q.x>q.y){g=vec2(s.x,0.); return q.x-r;}
  g=vec2(0.,s.y); return q.y-r;
}
`;

  const PLATE_VS = COMMON + `
in vec2 aP; uniform vec4 uRect; uniform float uPad; out vec2 vP;
void main(){
  vec2 p=uRect.xy-uPad+(aP*.5+.5)*(uRect.zw+2.*uPad); vP=p;
  vec2 n=p/uRes*2.-1.; gl_Position=vec4(n.x,-n.y,0.,1.);
}`;

  // The background sheet.
  const SHEET_FS = COMMON + LIGHT + `
in vec2 vP;
void main(){
  vec2 u=vP/uRes;
  float n=N4(u*vec2(.011,.017)+uTime*.0009).r+N4(u*vec2(.023,.031)+.4-uTime*.0012).g;
  float opd=60.+n*250.+dot(uTilt,vec2(.7,.5))*150.+u.y*120.;
  o=vec4(metal(vP,vec3(0.,0.,1.),opd,.50),1.);
}`;

  // Stepped hopper-crystal parts: keys, pits, screens, slots, knobs.
  const PART_FS = COMMON + LIGHT + `
in vec2 vP; uniform vec4 uRect; uniform int uType,uN; uniform float uW,uRad,uSeed,uPress,uOn,uAlpha,uVal,uCirc,uLit;
uniform float uLv[16];
const vec2 LD=vec2(-.55,-.84);      // light comes from the top left, px space
void main(){
  vec2 half_=uRect.zw*.5, p=vP-uRect.xy-half_; vec2 g;
  float d0=box(p,half_,uRad,g);
  if(uType==5){d0=length(p)-half_.x; g=normalize(p+1e-4);}
  float cover=smoothstep(.6,-.6,d0);
  // shadow or lip outside the part
  if(cover<.004){
    if(uType==1||uType==5){
      vec2 gg; float ds=uType==5?length(p-vec2(1.,3.))-half_.x:box(p-vec2(1.,3.),half_,uRad,gg);
      float s=exp(-max(ds,0.)/4.5)*.42*(1.-uPress*.6)*smoothstep(uType==5?14.:12.,0.,ds);
      o=vec4(0.,0.,0.,s)*uAlpha; return;
    }
    float lip=smoothstep(1.8,.4,d0)*max(dot(g,-LD),0.)*.55;
    o=vec4(vec3(lip),lip*.6)*uAlpha; return;
  }
  vec3 col; vec2 q=vP;
  if(uType==5){                                   // knob
    float R=half_.x, r=length(p)/R; vec2 rd=p/max(length(p),1e-3); vec2 rv=vec2(rd.x,-rd.y);
    float a=atan(p.y,p.x)/6.28318;
    float gr=(N4(vec2(a*2.,r*.42)).r-.5)*uGrain, sp=N4(p/90.).b;
    float cap=smoothstep(.70,.68,r), rim=smoothstep(.71,.73,r);
    float w1=atan(uTilt.y+.55,uTilt.x+.35)/2.; vec2 ax=vec2(cos(w1*2.),sin(w1*2.));
    float hl=pow(abs(dot(rv,ax)),7.)+.5*pow(abs(dot(rv,vec2(ax.y,-ax.x))),14.);
    float l=.44+.62*hl+gr*.24+(sp>.93?.12*uGrain:0.);
    float h=heatAt(vP);
    float steps=floor(clamp((1.-r)/.30,0.,1.)*4.);
    float opd=mix(210.+steps*85.+dot(uTilt,rv)*160.+uVal*260.,120.+hl*330.+dot(uTilt,vec2(1.))*90.,cap)+h*800.+gr*160.;
    float amt=mix(.86,.30,cap); amt=max(amt*uFilm,smoothstep(.02,.3,h)*.9);
    // knurled edge
    float kn=smoothstep(.90,.93,r)*(.5+.5*sin((a+uVal*.75)*6.28318*46.));
    float e=0.; for(int k=1;k<5;k++){float rr=1.-float(k)*.075; e+=(smoothstep(.014,0.,abs(r-rr)))*dot(rd,-LD);}
    col=vec3(.88,.86,.88)*(l+e*.28-kn*.26)*filmTint(opd,amt);
    float ang=radians(-225.+uVal*270.); vec2 dir=vec2(cos(ang),sin(ang));
    float along=dot(p,dir)/R, across=abs(dot(p,vec2(-dir.y,dir.x)));
    float notch=smoothstep(2.6,1.7,across)*smoothstep(.20,.24,along)*smoothstep(.64,.60,along);
    col=mix(col,vec3(.075,.06,.075),notch);
    o=vec4(col*cover,cover)*uAlpha; return;
  }
  // terraces: each step sits a little off centre, the way bismuth grows
  int idx=0; float edge=0.; vec2 eg=vec2(0.); float ao=0.; vec2 gi=g; float din=-d0;
  float W=uW*(1.-uPress*.30);
  for(int k=0;k<16;k++){
    if(k>=uN)break; float fk=float(k);
    vec2 off=k==0?vec2(0.):vec2(sin(fk*2.4+uSeed),cos(fk*1.7+uSeed*1.3))*uW*.26;
    vec2 b=half_-fk*W; if(min(b.x,b.y)<=1.)break;
    vec2 gk; float d=box(p-off,b,max(uRad-fk*uW*.55,1.5),gk);
    if(d<0.){idx=k; ao=exp(d/2.6)*max(dot(gk,LD),0.);}
    float e=smoothstep(1.5,.2,abs(d+.4)); if(e>edge&&k>0){edge=e;eg=gk;}
  }
  float fi=float(idx), last=float(uN-1); bool fl=idx==uN-1;
  float dirn=uType==1?mix(1.,-1.,smoothstep(.2,.8,uPress)):-1.;   // keys stand up, pits go down
  vec3 N=normalize(vec3(eg.x*edge*dirn*.85,-eg.y*edge*dirn*.85,1.));
  vec2 c=(vP-.5*uRes)/uRes.y;
  float opd=205.+fi*82.+uSeed*37.+(c.x*.9+c.y*.7)*250.+dot(uTilt,vec2(.8,.6))*170.+uLv[idx]*430.;
  float amt=fl?.26:.90;
  if(uType==1&&fl){opd=150.+uSeed*30.+c.x*220.+dot(uTilt,vec2(1.,.4))*120.+uOn*230.; amt=.24+.50*uOn;}
  if(uType==2&&fl){opd+=60.; amt=.62;}
  col=metal(q,N,opd,amt);
  if(uType==1) col*=1.+.07*(1.-fi/max(last,1.));
  else col*=1.-.045*fi*(uType==2?.55:1.);
  col*=1.-ao*(uType==1?.0:.42);
  if(uType==1){ col*=1.-uPress*.12; }

  if(uType==2&&uCirc>0.){                         // round recess and spindle for the disc
    float r=length(p), dc=r-uCirc; vec2 rd=p/max(r,1e-3);
    if(dc<2.){
      float a=atan(p.y,p.x)/6.28318, gr=(N4(vec2(a*3.,r/210.)).r-.5)*uGrain;
      float hl=pow(abs(dot(vec2(rd.x,-rd.y),normalize(uTilt+vec2(.5,.8)))),6.);
      vec3 b=vec3(.34,.33,.36)*(.55+hl*.7+gr*.4)*filmTint(180.+r*1.6+hl*200.+dot(uTilt,rd)*140.,.8*uFilm);
      b*=1.-.6*exp(dc/7.)*max(dot(rd,LD)+.35,0.);
      b+=smoothstep(2.,0.,abs(dc+1.))*max(dot(rd,-LD),0.)*.5;
      float s=uCirc*.118;                         // spindle
      vec3 sp=vec3(.80,.78,.81)*(.55+.5*max(dot(rd,LD),0.)*smoothstep(s*.3,s,r)+.5*smoothstep(s*.45,0.,length(p+s*.3)))*filmTint(260.+r*9.,.45*uFilm);
      for(int k=0;k<3;k++){float t=float(k)*2.0944+uVal; vec2 q2=p-vec2(cos(t),sin(t))*s*.66; sp*=1.-.6*smoothstep(s*.20,s*.12,length(q2)); sp+=.7*smoothstep(s*.10,0.,length(q2+s*.05));}
      b=mix(b,vec3(.08),smoothstep(s+5.,s,r)*.7);
      b=mix(b,sp,smoothstep(s+.6,s-.6,r));
      col=mix(col,b,smoothstep(1.,-1.,dc));
    }
  }
  if(uType==3&&fl){                               // display glass
    vec2 cell=abs(fract(vP/2.5)-.5);
    float grid=smoothstep(.36,.5,max(cell.x,cell.y));
    vec2 u=p/half_;
    vec3 glass=mix(vec3(.030,.165,.190),vec3(.050,.275,.300),uLit);
    glass*=1.+.28*uLit*(1.-dot(u*vec2(.5,.8),u*vec2(.5,.8)));
    glass*=1.-grid*.16;
    glass*=1.-.45*ao;
    float st=(p.x*.8+p.y)/uRes.x+uTilt.x*.55+.1;
    float sh=smoothstep(.0,.02,st)*smoothstep(.21,.19,st)+.6*smoothstep(.25,.262,st)*smoothstep(.30,.288,st);
    glass+=sh*.035*filmTint(330.+p.x*1.4,1.);
    glass+=heatAt(vP)*.16*filmTint(240.+heatAt(vP)*900.,1.);
    col=mix(glass,col,edge*.75);
  }
  if(uType==4&&fl){                               // slot
    float a=smoothstep(half_.y,0.,abs(p.y));
    col=vec3(.035,.03,.036)*(1.+a)+uOn*vec3(1.,.29,.17)*.55*exp(-abs(p.y)/3.5)*smoothstep(1.,.2,abs(p.x)/half_.x);
    col+=smoothstep(half_.y-uW*last-2.,half_.y-uW*last,p.y)*.16;
  }
  if(uType==6&&fl){ col=metal(q,N,120.+c.x*200.,.35)*.62; col*=1.-.4*ao; }
  o=vec4(col*cover,cover)*uAlpha;
}`;

  const DISC_VS = COMMON + `
in vec2 aP; uniform vec2 uC; uniform float uR,uZ; uniform mat3 uM; out vec2 vL; out vec3 vPos;
void main(){
  vL=aP*1.012; vec3 p=uM*vec3(vL*uR,uZ);
  vPos=p+vec3(uC.x-.5*uRes.x,.5*uRes.y-uC.y,0.);
  float w=1.-p.z/1100.; vec2 cn=vec2(uC.x/uRes.x*2.-1.,1.-uC.y/uRes.y*2.);
  gl_Position=vec4(cn*w+p.xy*2./uRes,0.,w);
}`;

  const DISC_FS = COMMON + LIGHT + `
in vec2 vL; in vec3 vPos;
uniform vec2 uC; uniform mat3 uM; uniform float uSpin,uPlay,uOx,uSmoke,uEdge,uAlpha,uArtOn; uniform int uSel,uNB; uniform float uB[14];
uniform sampler2D uArt;
vec3 spectral(float w){
  float x=(w-400.)/300.;
  vec3 y=vec3(3.545,2.867,2.294)*(x-vec3(.695,.494,.283));
  vec3 c=clamp(1.-y*y-vec3(.023,.159,.535),0.,1.);
  return c*smoothstep(-.06,.04,x)*smoothstep(1.06,.96,x);
}
void main(){
  float r=length(vL), aa=max(fwidth(r),1e-4);
  float A=smoothstep(1.,1.-1.6*aa,r)*smoothstep(.125-aa,.125+aa,r);
  if(A<.004)discard;
  if(uEdge>.5){float e=.45+.4*smoothstep(-.4,.9,vL.x+uTilt.x);
    o=vec4(vec3(e)*filmTint(300.+vL.x*240.,.7)*A,A)*uAlpha; return;}
  vec2 rd=vL/r, td=vec2(-rd.y,rd.x);
  vec3 V=normalize(vec3(0.,0.,1100.)-vPos);
  vec3 N=uM[2]; float side=dot(N,V)>=0.?1.:-1.; N*=side;
  vec3 R3=uM*vec3(rd,0.), T3=uM*vec3(td,0.);
  float cs=cos(uSpin), sn=sin(uSpin); vec2 q=vec2(cs*vL.x-sn*vL.y, sn*vL.x+cs*vL.y);
  float an=atan(q.y,q.x)/6.28318;
  float g1=N4(vec2(an*3.,r*1.93)).r-.5, g2=N4(vec2(an*11.,r*.83+.3)).g-.5, sp=N4(q*1.6).b;
  float g=(g1*.8+g2*.55)*uGrain;
  vec2 px=vec2(vPos.x+.5*uRes.x,.5*uRes.y-vPos.y);
  float h=heatAt(px);

  // three studio lamps, first-order-plus grating diffraction off the radial grooves
  vec3 lp[3]; lp[0]=vec3(uTilt.x*760.+190.,uTilt.y*760.+420.,760.);
  lp[1]=vec3(-uTilt.x*520.-430.,uTilt.y*300.+120.,560.); lp[2]=vec3(uTilt.x*300.+120.,-620.+uTilt.y*260.,640.);
  float li[3]=float[3](1.,.62,.55);
  vec3 dif=vec3(0.); float spec=0.;
  for(int i=0;i<3;i++){
    vec3 H=normalize(lp[i]-vPos)+V;
    float ht=dot(H,T3)+g*.07, hr=abs(dot(H,R3)+g*.035);
    float st=exp(-ht*ht*26.), wd=exp(-ht*ht*2.6);
    vec3 c=spectral(1600.*hr)+.62*spectral(800.*hr)+.4*spectral(533.*hr);
    dif+=c*(st*1.10+wd*.36)*li[i];
    spec+=exp(-hr*hr*34.)*(st+wd*.12)*li[i];
  }
  vec3 rf=reflect(-V,normalize(N+R3*g*.30)); rf.xy+=uTilt*.35;
  float e=env(rf);
  float z=(r-.40)/.57;
  float played=uPlay>0.?smoothstep(uPlay+.003,uPlay-.003,z)*step(0.,z):0.;
  float opd=215.+z*760.+sin(atan(vL.y,vL.x)*2.+uTilt.x*2.5)*70.+dot(uTilt,vec2(.8,.6))*190.+g*170.+h*720.;
  opd*=.55+.45*abs(dot(N,V));
  float amt=mix(.16+uOx*.62,.95,played); amt=max(amt*uFilm,smoothstep(.02,.3,h)*.9*min(uFilm*1.6,1.));
  vec3 tint=filmTint(opd,amt);
  vec3 col=vec3(.84,.835,.86)*(.24+e*.72+g*.16)*tint;
  col+=smoothstep(.92,1.,sp)*uGrain*.28*e*tint;
  col=col*(1.-.45*clamp(dot(dif,vec3(.33)),0.,1.))+dif*mix(.62,.82,played)*mix(.55,1.,uFilm)+spec*.55;

  if(side<0.||uArtOn<.5){                          // data side: tracks are rings
    float line=0.; int band=0;
    for(int i=0;i<14;i++){ if(i>=uNB)break; float b=uB[i]; line=max(line,smoothstep(.0075,.003,abs(z-b))); if(z>b)band=i+1; }
    float inD=step(0.,z)*step(z,1.);
    col*=1.-line*.62*inD;
    if(uSel>=0){ if(band==uSel) col=col*1.28+.05; else col*=mix(1.,.62,inD); }
    col*=mix(1.,.5,smoothstep(.985,1.,z)*step(z,1.05));
  }
  if(uSmoke>.5) col=col*vec3(.24,.29,.33)*mix(1.,1.5,played)+dif*.62+spec*.35;

  if(side>0.&&uArtOn>.5){                          // printed label, ink over foil
    vec4 t=texture(uArt,vec2(q.x,-q.y)*.5+.5);
    vec3 ink=t.a>0.?t.rgb/max(t.a,.003):vec3(0.);
    float m=max(dif.r,max(dif.g,dif.b)); vec3 dn=dif/(m+.16);   // metallic ink takes the rainbow as a tint, so pale labels shine too
    vec3 pr=ink*(.36+e*.72+g*.26);
    pr=mix(pr,pr*(.28+dn*1.08)+dif*.10,clamp(m*1.2,0.,.82)*min(uFilm,1.25));
    pr+=dif*.24*(.35+ink*.4)*uFilm+spec*.22;
    pr+=smoothstep(.95,1.,sp)*uGrain*.13*e;
    pr=mix(pr,pr*tint*1.22,played*.42*uFilm+smoothstep(.02,.4,h)*.5);
    col=mix(col,pr,t.a*smoothstep(.334-aa,.334+aa,r));
  }
  if(uPlay>0.&&uPlay<1.){                          // where the laser is
    float L=exp(-pow((z-uPlay)/.0075,2.)); col=mix(col,vec3(1.,.36,.22),L*.85);
  }
  float a=A;
  if(r<.334+aa){                                      // clear hub
    float m=smoothstep(.300,.303,r);
    vec3 hub=vec3(.80,.84,.86)*(.35+e*.5)+spec*.5+dif*.12;
    float rg=smoothstep(.006,.0,abs(r-.205))+smoothstep(.006,0.,abs(r-.275))+smoothstep(.02,0.,r-.125);
    hub+=rg*.35; float ha=.34+rg*.3; if(uSmoke>.5)hub*=.6;
    vec3 mir=vec3(.9)*(.25+e*.8)*filmTint(opd*.6+200.,.35); if(uSmoke>.5)mir*=.45;
    float jn=smoothstep(.334+aa,.334-aa,r); col=mix(col,mix(hub,mir,m),jn); a=A*mix(ha,1.,m);
  }
  col*=1.-.35*smoothstep(1.-3.5*aa,1.,r);
  o=vec4(clamp(col,0.,1.)*a,a)*uAlpha;
}`;

  const SHADOW_FS = COMMON + `
in vec2 vL; in vec3 vPos; out vec4 o; uniform float uAlpha,uSoft;
void main(){ float r=length(vL)*1.35; float a=smoothstep(1.+uSoft,1.-uSoft,r); if(a<.003)discard; o=vec4(0.,0.,0.,a*uAlpha); }`;
  const SHADOW_VS = DISC_VS.replace('vL=aP*1.012;', 'vL=aP;').replace('vec3(vL*uR,uZ)', 'vec3(vL*uR*1.35,uZ)');

  function program(gl, vs, fs) {
    const p = gl.createProgram();
    for (const [t, s] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) {
      const sh = gl.createShader(t); gl.shaderSource(sh, s); gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(sh));
      gl.attachShader(p, sh);
    }
    gl.bindAttribLocation(p, 0, 'aP'); gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p));
    const u = {}, n = gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS);
    for (let i = 0; i < n; i++) { const a = gl.getActiveUniform(p, i), k = a.name.replace(/\[0\]$/, ''); u[k] = gl.getUniformLocation(p, a.name); }
    return { p, u };
  }

  const TYPES = { key: 1, pit: 2, lcd: 3, slot: 4, knob: 5, groove: 6 };
  const ZERO = new Float32Array(16);

  BY.Metal = class {
    constructor(canvas, hw, hh) {
      const gl = canvas.getContext('webgl2', { alpha: false, antialias: false, powerPreference: 'high-performance' });
      if (!gl) throw new Error('WebGL2 unavailable');
      this.gl = gl; this.canvas = canvas; this.hw = hw; this.hh = hh;
      this.sheetP = program(gl, PLATE_VS, SHEET_FS);
      this.partP = program(gl, PLATE_VS, PART_FS);
      this.discP = program(gl, DISC_VS, DISC_FS);
      this.shadP = program(gl, SHADOW_VS, SHADOW_FS);
      const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
      gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
      gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      const S = 256, px = new Uint8Array(S * S * 4); let s = 7;
      for (let i = 0; i < px.length; i++) { s = (s * 1664525 + 1013904223) >>> 0; px[i] = s >>> 24; }
      this.noise = this._tex(gl.RGBA, S, S, px, gl.REPEAT);
      this.heat = this._tex(gl.R8, hw, hh, null, gl.CLAMP_TO_EDGE);
    }
    _tex(fmt, w, h, data, wrap) {
      const gl = this.gl, t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t);
      gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
      gl.texImage2D(gl.TEXTURE_2D, 0, fmt === gl.R8 ? gl.R8 : gl.RGBA, w, h, 0, fmt === gl.R8 ? gl.RED : gl.RGBA, gl.UNSIGNED_BYTE, data);
      for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, wrap], [gl.TEXTURE_WRAP_T, wrap]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
      return t;
    }
    art(canvas) {
      const gl = this.gl, t = gl.createTexture(); gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, t);
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, canvas);
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
      gl.generateMipmap(gl.TEXTURE_2D);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      return t;
    }
    begin(f, heat) {           // f: {w,h,dpr,time,tilt,grain,film}
      const gl = this.gl, W = Math.round(f.w * f.dpr), H = Math.round(f.h * f.dpr);
      if (this.canvas.width !== W || this.canvas.height !== H) { this.canvas.width = W; this.canvas.height = H; }
      this.f = f; gl.viewport(0, 0, W, H); gl.disable(gl.SCISSOR_TEST);
      gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, this.heat);
      if (heat) gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, this.hw, this.hh, gl.RED, gl.UNSIGNED_BYTE, heat);
      gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, this.noise);
      for (const { p, u } of [this.sheetP, this.partP, this.discP, this.shadP]) {
        gl.useProgram(p);
        gl.uniform2f(u.uRes, f.w, f.h); gl.uniform2f(u.uTilt, f.tilt[0], f.tilt[1]);
        gl.uniform1f(u.uTime, f.time); gl.uniform1f(u.uGrain, f.grain); gl.uniform1f(u.uFilm, f.film);
        gl.uniform1i(u.uNoise, 0); gl.uniform1i(u.uHeat, 1); gl.uniform1i(u.uArt, 2);
      }
    }
    clip(r) {                  // css px rect in the canvas, or null
      const gl = this.gl; if (!r) return gl.disable(gl.SCISSOR_TEST);
      const d = this.f.dpr; gl.enable(gl.SCISSOR_TEST);
      gl.scissor(Math.round(r.x * d), Math.round((this.f.h - r.y - r.h) * d), Math.max(0, Math.round(r.w * d)), Math.max(0, Math.round(r.h * d)));
    }
    sheet() {
      const gl = this.gl, { p, u } = this.sheetP; gl.useProgram(p);
      gl.uniform4f(u.uRect, 0, 0, this.f.w, this.f.h); gl.uniform1f(u.uPad, 0); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
    part(type, r, a) {
      const gl = this.gl, { p, u } = this.partP; gl.useProgram(p);
      gl.uniform4f(u.uRect, r.x, r.y, r.w, r.h); gl.uniform1f(u.uPad, type === 'key' || type === 'knob' ? 16 : 3);
      gl.uniform1i(u.uType, TYPES[type]); gl.uniform1i(u.uN, a.n || 4);
      gl.uniform1f(u.uW, a.w || 3); gl.uniform1f(u.uRad, a.r ?? 6); gl.uniform1f(u.uSeed, a.seed || 0);
      gl.uniform1f(u.uPress, a.press || 0); gl.uniform1f(u.uOn, a.on || 0); gl.uniform1f(u.uAlpha, a.alpha ?? 1);
      gl.uniform1f(u.uVal, a.val || 0); gl.uniform1f(u.uCirc, a.circ || 0); gl.uniform1f(u.uLit, a.lit || 0);
      gl.uniform1fv(u.uLv, a.lv || ZERO);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
    // d: {x,y,R,rx,ry,spin,play,ox,smoke,art,bands,sel,alpha,thick}
    disc(d) {
      const gl = this.gl, sx = Math.sin(d.rx || 0), cx = Math.cos(d.rx || 0), sy = Math.sin(d.ry || 0), cy = Math.cos(d.ry || 0);
      // columns of Rx(-rx)·Ry(ry): positive rx leans the far edge back
      const M = new Float32Array([cy, -sy * sx, -sy * cx, 0, cx, -sx, sy, cy * sx, cy * cx]);
      const { p, u } = this.discP; gl.useProgram(p);
      gl.uniform2f(u.uC, d.x, d.y); gl.uniform1f(u.uR, d.R); gl.uniformMatrix3fv(u.uM, false, M);
      gl.uniform1f(u.uSpin, d.spin || 0); gl.uniform1f(u.uPlay, d.play || 0); gl.uniform1f(u.uOx, d.ox || 0);
      gl.uniform1f(u.uSmoke, d.smoke ? 1 : 0); gl.uniform1f(u.uAlpha, d.alpha ?? 1); gl.uniform1f(u.uArtOn, d.art ? 1 : 0);
      gl.uniform1i(u.uSel, d.sel ?? -1);
      const b = d.bands || []; gl.uniform1i(u.uNB, b.length); if (b.length) gl.uniform1fv(u.uB, b);
      if (d.art) { gl.activeTexture(gl.TEXTURE2); gl.bindTexture(gl.TEXTURE_2D, d.art); }
      const th = d.thick || 0;
      if (th) { gl.uniform1f(u.uEdge, 1); gl.uniform1f(u.uZ, -th); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); }
      gl.uniform1f(u.uEdge, 0); gl.uniform1f(u.uZ, 0); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
    shadow(d, dx, dy, soft, alpha) {
      const gl = this.gl, sx = Math.sin(d.rx || 0), cx = Math.cos(d.rx || 0), sy = Math.sin(d.ry || 0), cy = Math.cos(d.ry || 0);
      const { p, u } = this.shadP; gl.useProgram(p);
      gl.uniform2f(u.uC, d.x + dx, d.y + dy); gl.uniform1f(u.uR, d.R); gl.uniform1f(u.uZ, 0);
      gl.uniformMatrix3fv(u.uM, false, new Float32Array([cy, -sy * sx, -sy * cx, 0, cx, -sx, sy, cy * sx, cy * cx]));
      gl.uniform1f(u.uSoft, soft); gl.uniform1f(u.uAlpha, alpha); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
  };
})();
