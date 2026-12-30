package dev.kinbridge.ui.scene.shaders

import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.theme.Season

/** ES 3.0 ports of world, plates and the four seasonal programs. UV is bottom-up in
 * the camera and framebuffers. Only Android image reads cross the top-down boundary. */
object LivingSceneGlShaders {
    private const val COMMON = """#version 300 es
precision highp float; precision highp int; precision highp sampler2D; precision highp sampler2DArray;
uniform float uT, uTan, uF, uWind, uNight, uGrad, uDiscR, uFocus, uAper, uMirror, uWater, uFogK;
uniform vec2 uRes, uDisc;
uniform mat4 uVP; uniform mat3 uCam;
uniform vec3 uSun, uSunC, uZen, uHor, uAmb, uRose, uGlow, uHer; uniform float uStars, uLamp, uFly, uBeadOn, uMoonOn, uMoonPh, uMoonLean; uniform vec3 uMoon; uniform vec2 uRayC; uniform float uCloud;
// Reversed edges occur throughout the reference. GLSL smoothstep leaves them undefined.
float ease(float a,float b,float x){
    if(a==b) return step(a,x);
    float t=clamp((x-a)/(b-a),0.,1.);
    return t*t*(3.-2.*t);
}
const float PI = 3.14159265;
float h11(float p){ p=fract(p*.1031); p*=p+33.33; p*=p+p; return fract(p); }
float h21(vec2 p){ vec3 q=fract(vec3(p.xyx)*.1031); q+=dot(q,q.yzx+33.33); return fract((q.x+q.y)*q.z); }
vec2 h22(vec2 p){ vec3 q=fract(vec3(p.xyx)*vec3(.1031,.1030,.0973)); q+=dot(q,q.yzx+33.33); return fract((q.xx+q.yz)*q.zy); }
float vn(vec2 p){ vec2 i=floor(p), f=fract(p);
    f=f*f*f*(f*(f*6.-15.)+10.);
    return mix(mix(h21(i),h21(i+vec2(1,0)),f.x), mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x), f.y); }
float fbm(vec2 p){ float a=.5,s=0.; for(int i=0;i<5;i++){ s+=a*vn(p); p=mat2(1.6,1.2,-1.2,1.6)*p+3.1; a*=.5; } return s; }
float ridged(vec2 p){ float a=.5,s=0.,w=1.;
    for(int i=0;i<6;i++){ float n=1.-abs(2.*vn(p)-1.);
    n*=n*w;
    w=clamp(n*1.7,0.,1.);
    s+=a*n;
    p=mat2(1.6,1.2,-1.2,1.6)*p+1.7;
    a*=.5; } return s; }
uniform float uAim; /* sideways, as a fraction of the picture's width */
vec3 ray(vec2 ndc){ return normalize(uCam*vec3((ndc.x*uRes.x/uRes.y+uAim*3.2)*uTan, ndc.y*uTan, 1.)); }
vec3 starField(vec3 rd){
  vec2 s=vec2(atan(rd.x,-rd.z)*cos(asin(clamp(rd.y,-1.,1.))), asin(clamp(rd.y,-1.,1.))); vec3 c=vec3(0); float pw=2.*uTan/uRes.y;
  for(int l=0;l<3;l++){ float k=26.+float(l)*31.; vec2 g=s*k+float(l)*17.3, id=floor(g), f=fract(g)-.5; vec2 r=h22(id); float m=h21(id+7.7);
    float d=length(f-(r-.5)*.8)/(pw*k*.62); float mag=pow(m,18.)*3.+pow(m,5.)*.16;
    c+=mag*exp(-d*d*.5)*mix(vec3(.62,.76,1.),vec3(1.,.86,.72),r.x*r.x)*(.82+.18*sin(uT*(.7+r.y*1.7)+r.x*40.)); }
  float b=dot(rd,normalize(vec3(.62,.34,.70))); float band=exp(-b*b/.030);
  float n=fbm(s*5.+2.); c+=band*(.030+.10*n*n)*vec3(.62,.60,.95)*.55*ease(.0,.16,rd.y);
  return c; }
vec3 moonDisc(vec3 rd,vec3 c){ if(uMoonOn<.5||uNight<.02) return c; const float MR=.0175;
    float am=acos(clamp(dot(rd,uMoon),-1.,1.));
    float inc=abs(uMoonPh-.5)*2.*PI, full=.5+.5*cos(inc);
    vec3 mcol=vec3(.66,.76,.98);
    if(am<MR*1.1){ vec3 mx=normalize(cross(uMoon,vec3(0,1,0))), my=cross(mx,uMoon);
    vec2 e=vec2(dot(rd,mx),dot(rd,my))/sin(MR);
    float rr2=dot(e,e);
    vec2 lb=vec2(-sin(uMoonLean),cos(uMoonLean));
    float z=sqrt(max(1.-rr2,0.));
      float lit=ease(-.13,.13,dot(e,lb)*sin(inc)+z*cos(inc));
    float mar=ease(.38,.66,fbm(e*1.7+3.3)*.75+.25*fbm(e*5.+1.));
    float cr=.92+.16*fbm(e*9.);
    c=mix(c,c*.7+mcol*mix(1.75,.86,mar)*cr*(lit+.022),ease(1.04,.96,sqrt(rr2))*uNight*uStars); }
    return c+mcol*full*(.30*exp(-max(am-MR,0.)/.014)+.085*exp(-am/.085))*uNight*uStars; }
vec3 clouds(vec3 rd,vec3 c){ if(uCloud<.06||rd.y<.02) return c;
    vec2 q=rd.xz/(rd.y+.13)*vec2(.62,.95)+vec2(uT*.006,2.);
    float n=fbm(q*1.25), n2=fbm(q*1.25+normalize(vec2(uSun.x,-uSun.z)+1e-3)*.20);
    float m=ease(.66-.40*uCloud,.80-.30*uCloud,n), lit=clamp(.5+(n-n2)*3.4,0.,1.2);
    vec3 cc=(uAmb*1.75+uHor*.42)*(.74+.46*lit)+uSunC*(.04+.17*lit);
    return mix(c,cc,m*ease(.02,.15,rd.y)*.94); }
vec3 skyBase(vec3 rd){
  float h=clamp(rd.y,0.,1.);
  vec3 c=mix(uHor,uZen,1.-exp(-h*uGrad));
  float a=acos(clamp(dot(rd,uSun),-1.,1.));
  return clouds(rd,c+uSunC*(uGlow.x*exp(-a*a/.014)+uGlow.y*exp(-a/.13)+uGlow.z*exp(-a/.5)));
}
"""

    const val FULL = COMMON + """out vec2 uv; void main(){ vec2 p=vec2((gl_VertexID<<1)&2, gl_VertexID&2); uv=p; gl_Position=vec4(p*2.-1.,0.,1.); }
"""

    const val DOWN = COMMON + """in vec2 uv; out vec4 o; uniform sampler2D uA; uniform vec2 uTx;
void main(){ vec3 s=vec3(0);
  vec3 a=texture(uA,uv+uTx*vec2(-2,2)).rgb,b=texture(uA,uv+uTx*vec2(0,2)).rgb,c=texture(uA,uv+uTx*vec2(2,2)).rgb,
  d=texture(uA,uv+uTx*vec2(-2,0)).rgb,e=texture(uA,uv).rgb,f=texture(uA,uv+uTx*vec2(2,0)).rgb,
  g=texture(uA,uv+uTx*vec2(-2,-2)).rgb,h=texture(uA,uv+uTx*vec2(0,-2)).rgb,i=texture(uA,uv+uTx*vec2(2,-2)).rgb,
  j=texture(uA,uv+uTx*vec2(-1,1)).rgb,k=texture(uA,uv+uTx*vec2(1,1)).rgb,l=texture(uA,uv+uTx*vec2(-1,-1)).rgb,m=texture(uA,uv+uTx*vec2(1,-1)).rgb;
  s=e*.125+(a+c+g+i)*.03125+(b+d+f+h)*.0625+(j+k+l+m)*.125; o=vec4(min(s,vec3(40.)),1.); }
"""

    const val UP = COMMON + """in vec2 uv; out vec4 o; uniform sampler2D uA,uB; uniform vec2 uTx; uniform float uMix;
void main(){ vec3 s=vec3(0);
    for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){ float w=float((2-abs(x))*(2-abs(y)));
    s+=w*texture(uA,uv+vec2(x,y)*uTx).rgb; } o=vec4(mix(texture(uB,uv).rgb,s/16.,uMix),1.); }
"""

    const val RAYS = COMMON + """in vec2 uv; out vec4 o; uniform sampler2D uA; uniform vec4 uRay;
float ign(vec2 p){ return fract(52.9829189*fract(dot(p,vec2(.06711056,.00583715)))); }
void main(){ vec2 c=uRayC*.5+.5, d=(c-uv)*uRay.x; float j=ign(gl_FragCoord.xy); vec3 s=vec3(0); float w=1.,W=0.;
  for(int i=0;i<56;i++){ vec2 q=uv+d*((float(i)+j)/56.);
    vec4 t=texture(uA,q);
    float near=exp(-pow(length((q-c)*vec2(uRes.x/uRes.y,1.))/uRay.z,2.));
    s+=w*t.a*near*min(t.rgb,vec3(6.));
    W+=w;
    w*=uRay.y; }
  o=vec4(s/W*uRay.w,1.); }
"""

    private const val REST = "//REST\n"

    /**
     * The glass pass without what is at [rest]: each entry names a uniform and the value it has all the time, such as
     * "uRain 0.". A phone pays for the branches of a program even where it takes none of them.
     */
    fun comp(rest: List<String> = emptyList()): String = COMP.replace(REST, rest.joinToString("") { "#define $it\n" })

    private const val COMP = COMMON + """in vec2 uv; out vec4 o;
uniform sampler2D uS,uBloom,uL1,uL2,uL3,uL4,uL5,uRaysT,uPane;
uniform float uScale, uHaze; uniform int uN; uniform vec4 uRect[9]; uniform vec4 uCard[9]; uniform float uPx, uExpo, uBloomK, uPaneK, uSat, uVig;
uniform vec3 uLift, uGain; uniform vec2 uDiscPx, uKeyPx; uniform float uNightTint; uniform vec3 uTint; uniform float uGlassSat, uTintK, uRead, uFade, uLose; uniform sampler2D uPrev; uniform float uShade; uniform vec4 uShadeBox;
float rr(vec2 p, vec2 b, float r){ vec2 q=abs(p)-b+r; return min(max(q.x,q.y),0.)+length(max(q,0.))-r; }
vec3 dusk(vec3 c){ float l=dot(c,vec3(.18,.62,.20)); return mix(c,l*vec3(.70,.90,1.38),uNight*uNightTint); }
// L2..L5 already contain the 3x3 tent, evaluated once per level.
vec3 tent(sampler2D t, vec2 p){ return dusk(texture(t,p).rgb); }
vec3 soft(vec2 p, float l){ if(l<1.) return dusk(mix(texture(uS,p).rgb,texture(uL1,p).rgb,l));
    if(l<2.) return mix(dusk(texture(uL1,p).rgb),tent(uL2,p),l-1.);
    if(l<3.) return mix(tent(uL2,p),tent(uL3,p),l-2.);
    if(l<4.) return mix(tent(uL3,p),tent(uL4,p),l-3.);
    return mix(tent(uL4,p),tent(uL5,p),clamp(l-4.,0.,1.)); }
uniform float uBeadSoft, uRimSoft, uBeadOpen, uBeadCap; uniform vec4 uBead, uBm, uBx; uniform vec3 uBabs, uSmoke; uniform sampler2D uLeaf; uniform float uCap, uSnow, uRain, uDrops, uMist, uHail, uGlaze, uBolt, uDust;
//REST
vec2 fold(vec2 x){ return 1.-abs(mod(x+1.,4.)-2.); }
vec3 envS(vec3 d,float l){ d.z=max(d.z,.16); vec2 n=vec2(d.x/(uRes.x/uRes.y*uTan),d.y/uTan)/d.z; return soft(fold(n)*.5+.5,l); }
float n3(vec3 p){ float z=floor(p.z), f=fract(p.z); f=f*f*(3.-2.*f); return mix(vn(p.xy+z*17.13),vn(p.xy+(z+1.)*17.13),f); }
vec3 bead(vec2 px,out float a){
  vec2 v=(px-uBead.xy)/uBead.z; v.y=-v.y; float r=length(v); a=ease(1.+1.1/uBead.z,1.-1.1/uBead.z,r); if(r>.9985) v*=.9985/r; r=length(v);
  float asp=uRes.x/uRes.y;
    vec2 nd=vec2(px.x,uRes.y-px.y)/uRes*2.-1.;
    vec3 d0=normalize(vec3(nd.x*asp*uTan,nd.y*uTan,1.));
    vec3 p1=vec3(v,-sqrt(max(1.-r*r,0.)));
  vec3 q=p1*1.7+vec3(0.,uT*.16,uT*.11); vec3 w=vec3(n3(q)-.5,n3(q+7.7)-.5,n3(q+13.1)-.5)*uBm.w; vec3 n1=normalize(p1+w);
  vec3 S=vec3(dot(uSun,uCam[0]),dot(uSun,uCam[1]),dot(uSun,uCam[2])), col=vec3(0), dG=vec3(0), dI=vec3(0);
    float len=0.;
    float quiet=exp(-pow(abs(v.y+.01)/.50,4.))*ease(1.,.74,abs(v.x));
    float bl=uBeadSoft*(1.+1.15*ease(.50,.94,r))+uBm.z*1.2+ease(.72,1.,r)*2.3+quiet*1.35+uLose*2.6, fr=.014*ease(.30,.86,r);
  for(int k=0;k<3;k++){ float ior=uBm.x+(float(k)-1.)*fr;
    vec3 d1=refract(d0,n1,1./ior);
    float t=-2.*dot(p1,d1);
    vec3 p2=normalize(p1+d1*t);
    vec3 d2=refract(d1,-p2,ior);
    if(dot(d2,d2)<.5) d2=reflect(d1,-p2);
    vec3 e=envS(d2,bl);
    if(k==0) col.r=e.r; else if(k==1){ col.g=e.g;
    dG=d2;
    dI=d1;
    len=t; } else col.b=e.b; }
  col+=uSunC*(pow(max(dot(dG,S),0.),420.)*5.+pow(max(dot(dG,S),0.),26.)*.16)*(1.-.92*quiet);
  col*=exp(-uBabs*len*.5);
  float lum=dot(tent(uL5,vec2(uBead.x,uRes.y-uBead.y)/uRes),vec3(.2126,.7152,.0722))*uExpo;
    vec3 lamp=uAmb*1.2+uSunC*.22+uHor*.3;
    vec3 tint=exp(-uBabs*.35);
  /* what is inside: fracture veils, bubbles, a leaf */
  if(uBx.x>0.) for(int i=0;i<4;i++){ float f=float(i);
    vec3 n=normalize(vec3(h11(f*3.1+1.)-.5,h11(f*5.7+2.)-.5,(h11(f*2.3+4.)-.5)*.8));
    float h=(h11(f*7.9+3.)-.5)*1.1;
    float s=(h-dot(n,p1))/dot(n,dI);
    if(s>0.&&s<len){ vec3 c=p1+dI*s;
    float nz=n3(c*1.7+f*4.);
    float m=ease(.50,.56,nz);
    float tx=n3(c*vec3(16.,44.,16.)+f*3.);
    float ed=ease(.030,.0,abs(nz-.505));
    col+=lamp*uBx.x*(m*(.03+.42*tx*tx*tx)+ed*.75*(.4+.6*tx))*vec3(.80,.93,1.)*ease(.22,.80,r); } }
  if(uBx.y>0.) for(int i=0;i<26;i++){ float f=float(i);
    vec3 c=(vec3(h11(f*3.3+.5),h11(f*4.9+.2),h11(f*6.1+.8))*2.-1.)*.80;
    if(dot(c,c)>.78) continue;
    float br=.008+.026*pow(h11(f*8.3+.1),3.);
    vec3 o=c-p1;
    float s=dot(o,dI);
    vec3 e=o-dI*s;
    float d=length(e)/br;
    if(d<1.) col+=lamp*uBx.y*(.10+1.1*pow(d,5.)+.9*ease(.35,.0,length(e.xy/br-vec2(-.35,.4)))); }
  if(uBx.z>0.){ float s=len*.52;
    vec3 c=p1+dI*s;
    vec2 l=c.xy-vec2(.36,-.52);
    float an=-.62;
    l=mat2(cos(an),-sin(an),sin(an),cos(an))*l;
    vec2 tu=l/.60+.5; tu.y=1.-tu.y;
    if(max(abs(tu.x-.5),abs(tu.y-.5))<.5){ vec4 lf=texture(uLeaf,tu);
    vec3 lc=(uSunC*vec3(.80,.46,.050)*.30+uAmb*vec3(.9,.6,.1)+col*.25)*(.30+1.25*lf.g*lf.g);
    col=mix(col,lc,lf.a*uBx.z*.92); } float fl=n3(vec3(c.xy*3.+n3(c*2.)*2.,c.z*2.));
    col*=.82+.42*fl; }
  /* smoked heart, clear edge: the hour stays readable */
  float dens=clamp(uBm.y+ease(.04,.9,lum)*.34,0.,.93)*ease(1.02,.30,r);
    dens*=1.-uBeadOpen*ease(.30,.95,dot(col,vec3(.2126,.7152,.0722))*uExpo)*ease(-.33,-.64,v.y); /* below the words the sky in it may shine */ col=mix(col,(uSmoke*(1.+lum*2.5)/uExpo+col*.12)*mix(vec3(1.),tint,.6),dens);
  /* frost on the skin */
  if(uBm.z>0.){ float f=ease(.42,.80,fbm(v*5.+3.)+.42*r*r-.16*v.y)*uBm.z; float g=ridged(v*9.+1.7); col=mix(col,lamp*(.55+.9*g),f*.42); }
  float F=.03+.97*pow(1.-abs(p1.z),4.2);
    vec3 rf=reflect(d0,n1);
    vec3 refl=rf.z>0.?envS(rf,1.6):tent(uL5,vec2(.5+v.x*.4,.72+v.y*.2));
    col=mix(col,refl*1.10+lamp*.10,F*.85);
  col+=uSunC*(pow(max(dot(rf,S),0.),700.)*7.+pow(max(dot(rf,S),0.),40.)*.22);
  float key=max(dot(normalize(v+1e-4),normalize(S.xy-vec2(dot(uHer,uCam[0]),dot(uHer,uCam[1]))+1e-4)),0.);
    col+=uSunC*ease(.955,.995,r)*(.10+1.25*key*key)*.8/max(uExpo,.7);
  /* her: a warm light resting at the bottom of the bead */
  float br=.5+.5*sin(uT*1.13);
    float pool=exp(-dot((v-vec2(0.,-.80))*vec2(.85,1.45),(v-vec2(0.,-.80))*vec2(.85,1.45))*4.2)*(.75+.25*br);
    float lip=ease(.86,.985,r)*pow(max(-v.y/r,0.),2.2);
    col+=(uRose*.62*pool+vec3(1.,.74,.80)*.80*lip)*uBx.w/uExpo;
  return col; }
float capH(float x,float s){ return .50+.62*vn(vec2(x*.021+s*7.,2.))+.20*vn(vec2(x*.10,s)); }
vec3 snowOn(vec3 col,float d,vec2 g,float x,float s,float k){ float u=ease(.28,.94,-g.y);
    if(u<=0.||uCap<=0.) return col;
    float th=uCap*uPx*k*u*capH(x,s), lo=-uPx*(1.2+2.6*vn(vec2(x*.06,s+4.)))*u;
    float m=ease(.7*uPx,-.7*uPx,d-th)*ease(lo-.8*uPx,lo+.8*uPx,d);
    float t=clamp((d-lo)/max(th-lo,1.),0.,1.);
    vec3 lamp=uAmb*2.6+uSunC*.60+uHor*1.05;
    if(uDust>.01) lamp*=vec3(.86,.66,.42);
    vec3 c=lamp*mix(vec3(.40,.46,.58),vec3(1.12),ease(.0,.85,t))+lamp*.10*(h21(floor(gl_FragCoord.xy*.5))-.5);
    return mix(col,c,m); }
float flakes(vec2 p,float n,float sp,float s,float soft,float den){ vec2 q=p*n; q.y-=uT*sp*n; q.x-=uT*uWind*.05*n*(.5+sp*4.)-sin(uT*.5+s+p.y*3.)*.14;
    vec2 id=floor(q), f=fract(q)-.5;
    float r=h21(id+s);
    if(r>den) return 0.;
    vec2 o=(h22(id+s*1.7)-.5)*.62;
    float z=mix(.045,.135,h21(id+s*2.3));
    return ease(z,z*(1.-soft),length(f-o))*(.55+.45*h21(id+9.)); }
/* rain on the pane: every drop is a tiny lens, the same optics as the bead */
void drops(vec2 p,inout vec2 n,inout float m,inout float wipe){
  for(int k=0;k<3;k++){ float fk=float(k), s=k==0?34.:k==1?19.:10.;
    vec2 g=p/s+fk*3.71, id=floor(g), f=fract(g)-.5, r=h22(id+fk*11.3);
    float w=h21(id+5.3+fk);
    if(w>uDrops*(k==2?.50:.34)) continue;
    float life=fract(uT*.035*(.5+w)+r.x*9.1);
    float R=(.16+.24*r.y*r.y)*ease(0.,.10,life)*ease(1.,.90,life);
    vec2 o=f-(r-.5)*.42; o.y*=.90+.10*r.x; o.x+=.05*sin(o.y*14.+w*20.)*R;
    float d=length(o)/max(R,.001);
    if(d<1.){ n=o/max(R,.001);
    m=max(m,ease(1.,.86,d)); } }
  for(int k=0;k<2;k++){ float fk=float(k), w=k==0?118.:76., h=w*5.2;
    float c=floor(p.x/w+fk*.37);
    vec2 g=vec2(fract(p.x/w+fk*.37),p.y/h-uT*(.018+.014*fk)+h11(c+fk*19.)*7.);
    float cy=floor(g.y);
    vec2 r=h22(vec2(c,cy)+fk*31.);
    if(r.x>uDrops*.62) continue;
    float fy=g.y-cy;
    float ph=fract(uT*(.045+.05*r.y)+r.y*5.);
    float y=.10+.78*(ph+.055*sin(ph*25.));
    float x=.5+(r.y-.5)*.44+.050*sin(fy*15.+r.x*30.)+.018*sin(fy*41.);
    float R=(5.+5.5*r.y)*ease(0.,.06,ph)*ease(1.,.93,ph);
    vec2 o=vec2((g.x-x)*w,(fy-y)*h*.80)/max(R,.01); o.x*=1.+.35*ease(0.,-1.4,o.y);
    float d=length(o);
    if(d<1.){ n=o;
    m=max(m,ease(1.,.88,d)); }
    float tw=R*.52*ease(y-.62,y,fy);
    float tr=step(fy,y)*ease(tw,tw*.55,abs(g.x-x)*w);
    wipe=max(wipe,tr*.9);
    vec2 bq=vec2((g.x-x)*w,mod(fy*h,13.)-6.5);
    float br=1.1+1.9*h21(vec2(c+fk,floor(fy*h/13.)+cy));
    float bd=length(bq+vec2(1.4*(h21(vec2(floor(fy*h/13.),c))-.5),0.))/br;
    if(bd<1.&&fy<y-.01&&fy>y-.60){ n=bq/br;
    m=max(m,ease(1.,.7,bd)*.9); } } }
float hold=0.;
float streaks(vec2 p,float n,float len,float sp,float s,float den,float thin){ p.x+=p.y*(.05+.20*uWind*.5);
    float cx=floor(p.x*n);
    float y=p.y*n/len-uT*sp+h11(cx+s)*17.;
    float id=floor(y), fy=fract(y);
    float r=h21(vec2(cx,id)+s);
    if(r>den) return 0.;
    float h=h21(vec2(cx,id)+7.), w=abs(fract(p.x*n)-.5-(h21(vec2(cx,id)+s+3.)-.5)*.80), l=mix(.34,.96,h21(vec2(cx,id)+s+11.)), o=(1.-l)*h21(vec2(cx,id)+s+19.), u=(fy-o)/l;
    if(u<0.||u>1.) return 0.;
    return ease(thin,0.,w)*ease(0.,.62,u)*ease(1.,.90,u)*(.12+.88*h*h); }
/* hail rests on ledges and bounces off them */
vec3 hailOn(vec3 col,float d,vec2 g,float x,float s){ if(uHail<=0.||-g.y<.55) return col;
    vec3 lamp=uAmb*2.6+uSunC*.6+uHor*1.1;
    for(int k=0;k<2;k++){ float cw=k==0?8.5:13., id=floor(x/cw+float(k)*.4), h=h11(id*1.7+s*9.+float(k)*50.);
    if(h>uHail*(k==0?.72:.50)) continue;
    float r=1.7+2.1*h11(id+s+3.);
    float up=k==0?0.:abs(sin(uT*7.*(.7+h)+h*40.))*(6.+20.*h11(id+s+8.));
    vec2 e=vec2((fract(x/cw+float(k)*.4)-.5)*cw,d/uPx-r-up+.4)/r;
    float q=length(e);
    if(q<1.) col=mix(col,lamp*(.70+.55*max(dot(e,vec2(-.45,.75)),0.)),ease(1.,.78,q)); } return col; }
vec3 splash(vec3 col,float d,vec2 g,float x,float s){ if(uRain<.30||-g.y<.6) return col;
    vec3 lamp=uAmb*2.+uSunC*.4+uHor*.9;
    float a=0.,dp=d/uPx;
    for(int k=0;k<3;k++){ float cw=k==0?9.:k==1?15.:23., cx=x/cw+float(k)*.37, id=floor(cx), h=h11(id*1.9+s*5.+float(k)*17.);
    if(h>(uRain-.22)*.95) continue;
    float tt=uT*(1.5+1.3*h)+h*31., t=fract(tt), j=h11(id+floor(tt)*7.3+s);
    vec2 o=vec2((fract(cx)-.5)*cw-(j-.5)*20.*t,dp-(3.+11.*j)*4.*t*(1.-t));
    a=max(a,ease(1.5,.5,length(o))*(1.-t*t)); } a=max(a,.30*ease(2.6,.0,abs(dp-.8))*uRain*vn(vec2(x*.21,uT*7.)));
    return mix(col,lamp,clamp(a,0.,1.)*.8); }
/* freezing rain leaves a skin of ice and icicles along every lower edge */
vec3 iceUnder(vec3 col,float d,vec2 g,float x,float s,vec3 behind){ if(uGlaze<=0.||g.y<.45) return col;
    vec3 lamp=uAmb*2.2+uSunC*.6+uHor*1.;
    float dp=d/uPx;
    for(int k=0;k<2;k++){ float cw=k==0?17.:9., id=floor(x/cw+float(k)*.37), h=h11(id*2.3+s*7.+float(k)*31.);
    float L=(k==0?7.+34.*h*h:3.+11.*h)*uGlaze*ease(.45,.9,g.y);
    if(h<.16||dp>L) continue;
    float t=clamp(dp/L,0.,1.), w=(k==0?2.5+2.3*h:1.6+1.*h)*pow(1.-t,.62)+.35;
    float e=((fract(x/cw+float(k)*.37)-.5)*cw+(h-.5)*4.)/w;
    if(abs(e)<1.){ vec3 c=mix(behind,lamp*.5,.16)+lamp*(.62*ease(.62,.98,abs(e))*step(e,0.)+.22*ease(.6,1.,abs(e))+.75*ease(.22,.0,abs(e+.36)))*(.45+.55*(1.-t));
    col=mix(col,c,ease(1.,.80,abs(e))*ease(L,L-1.6,dp)*ease(-1.,.6,dp+.6)); } } return col; }
vec3 agx(vec3 v){
  const mat3 A=mat3(.842479062253094,.0423282422610123,.0423756549057051,.0784335999999992,.878468636469772,.0784336,.0792237451477643,.0791661274605434,.879142973793104);
  v=A*max(v,vec3(1e-6)); v=clamp(log2(v),-12.47393,4.026069); v=(v+12.47393)/16.5; vec3 x2=v*v,x4=x2*x2;
  v=15.5*x4*x2-40.14*x4*v+31.96*x4-6.868*x2*v+.4298*x2+.1191*v-.00232;
  v=pow(max(v*uGain+uLift,0.),vec3(1.28)); float l=dot(v,vec3(.2126,.7152,.0722)); v=l+(v-l)*uSat;
  const mat3 B=mat3(1.19687900512017,-.0528968517574562,-.0529716355144438,-.0980208811401368,1.15190312990417,-.0980434501171241,-.0990297440797205,-.0989611768448433,1.15107367264116);
  return clamp(B*v,0.,1.); }
float seen(vec2 p){ return pow(dot(agx(tent(uL5,p)*uExpo),vec3(.2126,.7152,.0722)),2.2); }
float ceil_=.10, tintK=1.;
void keep(float m,float c){ if(m>hold||(m==hold&&c<ceil_)){ hold=m; ceil_=c; } }
void main(){
  vec2 px=vec2(uv.x,1.-uv.y)*uRes, q=uv; vec4 pane=vec4(.5,.5,0.,0.);
  if(uPaneK>0.){ pane=texture(uPane,vec2(uv.x,1.-uv.y)); q+=(pane.xy-.5)*pane.a*uPaneK*.05; }
  float flood=clamp((uRain-.72)/.28,0.,1.), ridge=0.;
    if(flood>0.){ vec2 p=px/uPx;
    float a=vn(vec2(p.x*.020+.6*vn(vec2(p.y*.006-uT*.5,3.)),p.y*.0032-uT*1.0)), b=vn(vec2(p.x*.050+9.,p.y*.0075-uT*1.9));
    q+=flood*vec2((a-.5)*.046+(b-.5)*.018,(vn(vec2(p.x*.032,p.y*.010-uT*1.5))-.5)*.055);
    ridge=pow(1.-abs(2.*a-1.),7.)*.8+pow(1.-abs(2.*b-1.),9.)*.4; }
  vec2 dn=vec2(0); float dm=0., wipe=0.; if(uDrops>0.) drops(px/uPx,dn,dm,wipe);
  vec3 bloom=texture(uBloom,q).rgb;
  float blurPane=pane.a*uPaneK*2.6+uMist*(1.-wipe)*(1.-dm)*2.1+flood*.7; blurPane=max(blurPane,uLose*4.7);
  vec3 col=(blurPane>.02?soft(q,blurPane):texture(uS,q).rgb)+texture(uRaysT,q).rgb;
  col=mix(col,bloom,uBloomK);
  if(flood>0.) col+=(uAmb*1.3+uHor*.55)*ridge*flood*.34*(1.-dm);
  if(uHaze>0.) col=mix(col,tent(uL4,uv),uHaze*.32);
  if(uMist>0.) col=mix(col,tent(uL5,uv)*1.02+uAmb*.03,uMist*.24*(1.-wipe)*(1.-dm));
  if(dm>0.){ float k=dot(dn,dn);
    vec2 du=vec2(-dn.x,dn.y)*(.10+.26*k)*vec2(uRes.y/uRes.x,1.);
    vec3 e=soft(fold((uv+du)*2.-1.)*.5+.5,.5+1.2*k);
    e*=mix(1.12,.42,ease(.45,1.,k));
    vec2 K=normalize(uKeyPx-px);
    e+=uSunC*.42*pow(max(dot(normalize(dn+1e-4),K),0.),4.)*ease(.40,.86,k)*ease(1.,.90,k);
    e+=(uAmb+uHor)*.10*ease(.2,-.9,dn.y);
    col=mix(col,e,dm); }
  /* lightning stays far away and inside the clouds: no full-screen flash */
  if(uBolt>0.){ float sk=texture(uS,q).a;
    vec2 p=vec2((uv.x-.5)*uRes.x/uRes.y,uv.y);
    float x0=.36, yy=1.-uv.y;
    float jx=x0+.055*(vn(vec2(yy*5.,3.))-.5)*2.+.022*(vn(vec2(yy*17.,7.))-.5)*2.+.008*(vn(vec2(yy*52.,1.))-.5)*2.+.10*yy;
    float dx=abs(p.x-jx)*uRes.y/uPx;
    float on=ease(.62,.50,yy);
    vec3 bc=vec3(.80,.84,1.)/uExpo;
    float th=1.1-.7*yy;
    col+=sk*uBolt*bc*(on*(1.5*ease(th+.9,th*.3,dx)+.42*exp(-dx/7.)+.13*exp(-dx/48.))+.42*exp(-pow(length((p-vec2(x0-.02,.93))*vec2(1.,1.5))/.36,2.))*(.35+1.1*fbm(p*3.2+4.))); }
  if(uDust>0.){ vec2 p=vec2(uv.x*uRes.x/uRes.y,uv.y);
    float s=fbm(vec2(p.x*1.4-uT*.16*(1.+2.*uWind),p.y*3.4)+vec2(0.,fbm(p*1.7-uT*.06)*1.6));
    float st=ease(.70,1.,uDust), gu=fbm(vec2(p.x*.85-uT*.55*(1.+uWind)+s*.6,p.y*4.2+p.x*.5));
    vec3 dc=(uHor*1.05+uAmb*.25)*(1.-.40*st)*mix(vec3(1.),vec3(1.02,.90,.74),st);
    col=mix(col,dc*(.72+.62*s),clamp(uDust*uDust*(.34+.44*ease(.35,.7,s))*(1.05-.40*uv.y)+st*(.34+.42*ease(.36,.70,gu)),0.,.97));
    float gr=streaks(p.yx*vec2(1.,-1.),70.,5.,9.*(1.+uWind),2.,.30*uDust*min(uWind,1.),.20);
    col+=dc*gr*.34*(1.-.7*st); }
  if(uRain>0.){ vec2 p=vec2(uv.x*uRes.x/uRes.y,1.-uv.y);
    vec3 lamp=uAmb*1.3+uSunC*.25+uHor*.8;
    float r=uRain;
    float a=streaks(p,126.,9.5,15.,1.,.16+.50*r,.17)*.26+streaks(p,61.,8.2,10.6,5.,.09+.40*r,.115)*.62+streaks(p,27.,5.2,8.6,9.,.03+.26*r,.062)*.95;
    col+=lamp*a*(.30+.75*r)*(1.-dm);
    if(flood>0.){ float cu=.65*fbm(vec2(p.x*2.6+p.y*.35,p.y*.55-uT*.75))+.35*vn(vec2(p.x*9.+p.y*1.6,p.y*1.3-uT*2.6));
    col=mix(col,(uHor*.62+uAmb*.55)*(.50+.80*cu),flood*(.20+.56*ease(.28,.74,cu))*(1.-.7*dm)); } }
  if(uHail>0.){ vec2 p=vec2(uv.x*uRes.x/uRes.y,1.-uv.y);
    vec3 lamp=uAmb*2.4+uSunC*.6+uHor*1.1;
    float a=0.;
    for(int k=0;k<3;k++){ float fk=float(k), n=k==0?44.:k==1?27.:15.;
    vec2 z=vec2((p.x+p.y*.10)*n,p.y*n*.62-uT*(7.-fk)+h11(floor((p.x+p.y*.10)*n)+fk*9.)*11.);
    vec2 id=floor(z), f=fract(z)-.5;
    if(h21(id+fk*5.)>uHail*.24) continue;
    vec2 o=(f-(h22(id+fk)-.5)*.5)*vec2(1.,1.25);
    a=max(a,ease(.15,.10,length(o))*(.75+.25*h21(id))+.30*ease(.05,.0,abs(o.x))*ease(.0,-.42,o.y)*step(o.y,0.)*ease(-.5,-.3,o.y)); } col=mix(col,lamp,clamp(a,0.,1.)*.92); }
  if(uSnow>0.){ vec2 p=vec2(uv.x*uRes.x/uRes.y,1.-uv.y);
    float a=0.;
    a+=flakes(p,46.,.045,3.,.6,.20+.62*uSnow)*.34;
    a+=flakes(p,28.,.075,7.,.6,.16+.60*uSnow)*.48;
    float hv=ease(.55,1.,uSnow);
    if(hv>0.){ a+=flakes(p+3.7,60.,.07,23.,.5,.75*hv)*.42;
    a+=flakes(p+1.3,36.,.10,29.,.55,.70*hv)*.55;
    float gu=fbm(vec2(p.x*1.6-uT*.22*uWind,p.y*2.6-uT*.05));
    col=mix(col,uHor*1.18+uAmb*.35,hv*(.40+.46*ease(.35,.7,gu)));
    float sd=ease(.78,1.02,uSnow), sl=mix(.80,.12,sd), dn2=hv*(.35+.65*sd);
    float sw=streaks(vec2(p.y+p.x*sl,-p.x),52.,8.,7.*(1.+uWind),13.,.62*dn2,.24)+streaks(vec2(p.y+p.x*sl*.85,-p.x),27.,7.,5.*(1.+uWind),31.,.46*dn2,.17);
    col+=(uAmb*2.+uSunC*.4+uHor)*sw*.32*hv*(.30+.70*sd); } vec3 lamp=uAmb*2.0+uSunC*.40+uHor*.95;
    col=mix(col,lamp,clamp(a*uSnow,0.,1.)); }
  /* the words' own shade: a soft pool under the disc, never a box */
  if(uShade>0.){ vec2 e=(px-uShadeBox.xy)/uShadeBox.zw; col*=1.-uShade*exp(-dot(e,e)*dot(e,e)); }
  if(uPaneK>0.){ vec2 L=normalize(uDiscPx-px);
    float ed=pane.b;
    col+=(uSunC*.10+uAmb*.8+uHor*.35)*ed*uPaneK*(.35+.9*max(dot(normalize(pane.xy-.5+1e-4),vec2(L.x,L.y)),0.)); }
  if(uRead>0.){ col=mix(col,soft(uv,2.1+1.5*ease(.75,.15,uv.y)),ease(0.,.8,uRead)); } /* behind the other pages the place is softly out of focus, never gone */
  if(uNight>0.&&uNightTint>0.&&dm<=0.&&uRead<.5) col=dusk(col);
  if(uBeadOn>.5&&uLamp>0.){ vec2 v=(px-uBead.xy)/uBead.z; v.y*=v.y>0.?.80:1.15;
    float r=length(v);
    col*=1.+uRose*uLamp*uNight*2.6*uBead.w*exp(-pow(max(r-.6,0.)/1.15,2.)); }
  if(uFly>0.){ vec2 p=vec2(uv.x*uRes.x/uRes.y,1.-uv.y);
    for(int k=0;k<3;k++){ float fk=float(k), n=k==0?17.:k==1?10.:6.;
    vec2 z=p*n+vec2(sin(uT*.10+fk)*.7,cos(uT*.08+fk*2.)*.5);
    vec2 id=floor(z), f=fract(z)-.5;
    float h=h21(id+fk*13.);
    if(h>.30*uFly*ease(.30,.62,(id.y+.5-cos(uT*.08+fk*2.)*.5)/n)) continue;
    vec2 o=f-(h22(id+fk)-.5)*.55-.10*vec2(sin(uT*.5+h*90.),cos(uT*.37+h*70.));
    float bl=pow(.5+.5*sin(uT*1.25+h*200.),2.2);
    float d=length(o)/n*uRes.y/uPx;
    float R=k==2?9.:k==1?3.2:1.7;
    col+=vec3(.78,1.,.22)*bl*(1.6*ease(R,R*.35,d)+.30*exp(-d/(R*3.))*ease(.5,.22,length(f)))/uExpo*(k==2?.42:1.); } }
  if(uBeadOn>.5){ vec2 v=(px-uBead.xy)/uBead.z;
    float r=length(v);
    if(r<2.2){ col*=1.-.17*uBead.w*ease(.05,.20,seen(vec2(uBead.x,uRes.y-uBead.y)/uRes))*exp(-pow(abs(r-1.41)/.19,2.));
    col+=uRose*uBx.w*uBead.w/uExpo*(.050*exp(-max(r-1.,0.)/.16)*(.4+.6*ease(-.6,1.,v.y)));
    if(r<1.02){ float a;
    vec3 b=bead(px,a); a*=uBead.w; /* she comes and goes: w is how much of her is there */
    col=mix(col,b,a); keep(a*ease(.98,.62,r)*.95*(1.-uBeadOpen*ease(.34,.62,v.y)),uBeadCap);
    tintK=0.; } if(r<1.35){ vec2 bg=v/max(r,1e-3);
    float bd=(r-1.)*uBead.z;
    col=snowOn(col,bd,bg,px.x/uPx,31.,17.);
    if(bd>-6.*uPx){ col=hailOn(col,bd,bg,px.x/uPx,31.);
    if(bd>0.) col=splash(col,bd,bg,px.x/uPx,31.);
    if(bd>-1.*uPx) col=iceUnder(col,bd,bg,px.x/uPx,31.,soft(uv,.6)); } } } }
  if(uRead>0.) keep(uRead,.150);
  for(int i=0;i<uN;i++){
    vec4 R=uRect[i], K=uCard[i]; if(K.w<0.) K.w=-K.w*ease(.040,.100,seen(vec2(R.x,uRes.y-R.y)/uRes)); vec2 p=px-R.xy; float d=rr(p,R.zw,K.x);
    if(d>46.*uPx||K.w<=0.) continue;
    if(K.y<0.){ /* a veil: out of focus, without an edge of its own */ float a=K.w*ease(0.,-10.*uPx,d)*ease(0.,-K.y,p.y+R.w);
    if(a>0.){ col=mix(col,soft(uv,max(K.z,uLose*4.7))+texture(uRaysT,uv).rgb,a); keep(a,.24); } continue; }
    vec2 e=vec2(1.,0.);
    if(d>0.){ col*=1.-K.w*.42*exp(-d/(15.*uPx))*(.45+.55*clamp(p.y/R.w,-1.,1.));
    if(((uCap>0.||uRain>.3)&&d<16.*uPx)||((uHail>0.||uGlaze>0.)&&d<46.*uPx)){ vec2 g=normalize(vec2(rr(p+e.xy,R.zw,K.x)-rr(p-e.xy,R.zw,K.x), rr(p+e.yx,R.zw,K.x)-rr(p-e.yx,R.zw,K.x))+1e-5);
    col=mix(col,snowOn(col,d,g,px.x/uPx,float(i),9.),K.w);
    col=mix(col,hailOn(col,d,g,px.x/uPx,float(i)),K.w);
    col=mix(col,splash(col,d,g,px.x/uPx,float(i)),K.w);
    if(uGlaze>0.) col=mix(col,iceUnder(col,d,g,px.x/uPx,float(i),soft(uv+vec2(.004,0.),.8)),K.w); } if(d>.5) continue; } vec2 g=normalize(vec2(rr(p+e.xy,R.zw,K.x)-rr(p-e.xy,R.zw,K.x), rr(p+e.yx,R.zw,K.x)-rr(p-e.yx,R.zw,K.x))+1e-5);
    float bev=max(.001,min(24.*uPx,R.w*.62)), t=clamp(-d/bev,0.,1.), sl=pow(1.-t,2.2);
    vec2 off=-g*sl*58.*uPx-p*.035; if(uGlaze>0.) off+=(vec2(vn(px/uPx*.045),vn(px/uPx*.045+9.))-.5)*26.*uPx*uGlaze; // Bound the red channel too, including the added frost displacement.
    off*=min(1.,36.*uScale/max(1.1*length(off),.001));
    vec2 du=vec2(off.x,-off.y)/uRes; float lv=max(mix(K.z,uRimSoft,ease(.15,.95,sl)),uLose*4.7);
    vec3 b; b.r=soft(uv+du*1.10,lv).r; b.g=soft(uv+du,lv).g; b.b=soft(uv+du*.90,lv).b;
    b+=texture(uRaysT,uv+du).rgb;
    /* photochromic: brighter world, denser glass */
    float lum=dot(tent(uL5,vec2(R.x,uRes.y-R.y)/uRes),vec3(.2126,.7152,.0722))*uExpo;
    float dens=K.y;
    vec3 smoke=uSmoke*(1.+lum*3.2)/uExpo;
    vec3 c=mix(b,smoke+b*vec3(.86,.80,.94)*.16,dens);
    { /* never black: where nothing bright lies behind it, the glass still holds a little of the air's light */ const vec3 W=vec3(.2126,.7152,.0722);
    float y=dot(c,W)*uExpo;
    vec3 air=mix(uAmb/max(dot(uAmb,W),1e-4),vec3(1.),.45);
    c+=air*(.5*(.038-y+sqrt((.038-y)*(.038-y)+.00016)))*.80/uExpo; }
    vec2 L=normalize(uKeyPx-(R.xy+p)); float f=dot(g,L);
    vec3 lc=mix(uSunC/max(max(uSunC.r,uSunC.g),max(uSunC.b,.001)),uRose*1.4,.35);
    float amp=(.10+min(lum,1.2)*.55)/uExpo;
    float rim=ease(1.7*uPx,.2*uPx,abs(d+.8*uPx));
    c+=lc*amp*rim*(.55+2.6*pow(max(f,0.),1.6)+.9*pow(max(-f,0.),3.));
    c+=lc*amp*.36*pow(max(-f,0.),2.5)*exp(d/(11.*uPx));
    c+=lc*amp*.13*pow(max(f,0.),1.5)*exp(d/(20.*uPx));

    { float pill=step(R.w*1.02,K.x*1.05); if(-d>0.) tintK=1.; keep(K.w*ease(1.2*uPx,mix(6.,4.,pill)*uPx,-d),.132); }
    if(uCap>0.&&d>-7.*uPx) c=snowOn(c,d,g,px.x/uPx,float(i),9.);
    col=mix(col,c,K.w*clamp(.5-d,0.,1.)); // the last pixel is shared, so round ends stay round
  }
  if(uSnow>0.){ vec2 p=vec2(uv.x*uRes.x/uRes.y,1.-uv.y);
    float a=flakes(p,15.,.12,11.,.75,.08+.62*uSnow)*.72+flakes(p,7.,.20,17.,.95,.05+.48*uSnow)*.50;
    vec3 lamp=uAmb*2.2+uSunC*.45+uHor*1.0;
    lamp=mix(lamp,dot(lamp,vec3(.2126,.7152,.0722))*vec3(.97,1.,1.06),.6)*1.12;
    col=mix(col,lamp,clamp(a*uSnow,0.,.85)*(1.-.82*hold)); }
  col*=1.-uVig*pow(length((uv-vec2(.5,.56))*vec2(1.05,1.)),2.4);
  col=agx(col*uExpo);
  if(hold>0.){ /* a neutral-density filter first: the whole slab deepens and keeps its detail. Then the last highlights are rounded off. */
    vec3 l=pow(col,vec3(2.2)); const vec3 Lw=vec3(.2126,.7152,.0722);
    float s=min(1.,.80*ceil_/max(seen(uv),1e-4));
    l*=mix(1.,s,hold);
    l*=mix(vec3(1.),uTint,uTintK*tintK*hold*(1.-s));
    float y=dot(l,Lw)+1e-5, c2=ceil_*1.06, k=y<c2*.45?1.:(c2*.45+c2*.55*(1.-exp(-(y-c2*.45)/(c2*.55))))/y;
    l*=mix(1.,k,hold);
    float y2=dot(l,Lw); l=max(mix(vec3(y2),l,mix(1.+.85*hold*(1.-s),mix(1.,uGlassSat,hold),tintK)),0.); col=pow(l,vec3(1./2.2)); }
  col+=(h21(gl_FragCoord.xy+fract(uT)*91.7)-.5)*.012;
  if(hold>=.999){
    vec3 rgb=clamp(col,0.,1.);
    vec3 l=mix(rgb/12.92,pow((rgb+.055)/1.055,vec3(2.4)),step(.04045,rgb));
    l*=min(1.,ceil_/max(dot(l,vec3(.2126,.7152,.0722)),1e-5));
    col=mix(l*12.92,1.055*pow(l,vec3(1./2.4))-.055,step(.0031308,l));
  }
  if(uFade>0.) col=mix(col,texture(uPrev,uv).rgb,uFade);
  o=vec4(col,1.);
}
"""

    const val SEED_VS = COMMON + """layout(location=0) in vec2 aQ; layout(location=1) in vec4 aA; layout(location=2) in vec4 aB; uniform vec3 uSeedF, uFrom; out vec2 vC; flat out vec2 vCell; flat out float vBias, vFade, vFog; out vec3 vLight, vAir;
void main(){ float push=.45+.75*uWind, cell=mod(aB.x,8.), show=1.; vec3 q;
  if(aB.x<8.){ float d=aA.z, v=(.075+.10*aB.y)*push, wide=1.9*d;
    q=vec3((.5-fract(aA.x+uT*v/wide))*wide,(-.30+.76*aA.y)*d*uTan/.445+(.040*sin(uT*.29+aB.z*40.)+.014*sin(uT*.8+aB.w*30.))*min(d,2.5),d); }
  else { float life=26.+22.*aB.y, k=fract(uT*push/life+aA.x), s=k*life;
    q=uFrom+vec3(-.085-.045*aB.y,.018+.030*aB.w,.030*aB.z-.004)*s+.0052*s*vec3(sin(s*.43+aB.z*40.),cos(s*.37+aB.w*40.),0.);
    show=ease(0.,.05,k)*ease(1.,.82,k); }
  vec3 p=uCam*q;
    float d=q.z, h=aA.w*uF/d, coc=uSeedF.y*uF*abs(d-uSeedF.x)/(d*uSeedF.x);
    vFade=show*uSeedF.z*ease(1.2,3.2,h)*(1.-.55*ease(2.,16.,coc));
    vBias=clamp(log2(1.+coc*.9),0.,3.4);
  float a=.40+.26*(aB.w-.5)+.15*sin(uT*.6+aB.z*20.)+.10*sin(uT*.23+q.x*2.); mat2 R=mat2(cos(a),sin(a),-sin(a),cos(a));
    vC=aQ;
    vCell=vec2(mod(cell,4.),floor(cell/4.));
  vec4 c=uVP*vec4(p,1.); gl_Position=c+vec4(R*aQ*h*2./uRes*c.w,0.,0.);
    vec3 rd=normalize(p);
    float mu=max(dot(rd,uSun),0.);
    vLight=uSunC*(.26+1.1*pow(mu,6.)+1.8*pow(mu,40.))+uAmb*1.6;
    vFog=1.-exp(-d*uFogK*1.2);
    vAir=skyBase(normalize(vec3(rd.x,max(rd.y,.03),rd.z))); }
"""

    const val SEED_FS = COMMON + """in vec2 vC; flat in vec2 vCell; flat in float vBias, vFade, vFog; in vec3 vLight, vAir; out vec4 o; uniform sampler2D uTex;
void main(){ vec2 st=(vCell+clamp(vC*.5+.5,.006,.994))/vec2(4.,2.);
    vec2 t=texture(uTex,vec2(st.x,1.-st.y),vBias).rg*vFade;
    float hair=min(pow(t.r,.80)*1.45,1.), body=t.g;
    float a=clamp(hair*.86+body,0.,1.);
    vec3 c=hair*vLight*1.15+body*mix(vLight,vec3(dot(vLight,vec3(.33))),.65)*vec3(.170,.138,.108);
    o=vec4(mix(c,vAir*a,vFog),a); }
"""

    const val MOTE_VS = COMMON + """layout(location=0) in vec2 aQ; layout(location=1) in vec4 aA; layout(location=2) in vec4 aB; out vec2 vC; flat out vec3 vL;
void main(){ float d=aA.z, wide=2.*d;
    float x=(fract(aA.x+uT*(.006+.010*aB.x)*(.3+uWind)+.011*sin(uT*.23+aB.z*30.))-.5)*wide, y=(-.40+.86*fract(aA.y-uT*.0022*(aB.y-.3)+.010*sin(uT*.19+aB.w*30.)))*d*uTan/.445;
    vec3 p=uCam*vec3(x,y,d);
    vec4 c=uVP*vec4(p,1.);
  vec2 s=c.xy/c.w, o=vec2(dot(uSun,uCam[0]),dot(uSun,uCam[1]))/max(dot(uSun,uCam[2]),.2)/uTan; o.x*=uRes.y/uRes.x;
    float an=atan(s.x-o.x,o.y-s.y), shaft=ease(.40,.68,vn(vec2(an*7.+4.,uT*.035+2.))), mu=max(dot(normalize(p),uSun),0.);
  float near=ease(1.6,.7,d), r=(mix(1.15+1.35*aB.w*aB.w,7.5,near))*uRes.y/900.;
    vC=aQ;
    vL=uSunC*(.16+.9*pow(mu,5.))*shaft*mix(.35+2.6*pow(aA.w,5.),.055,near)*(1.-ease(.22,.6,uCloud))*(1.-uNight); gl_Position=vec4((s+aQ*r*2./uRes)*c.w,c.z,c.w); }
"""

    const val MOTE_FS = """#version 300 es
precision highp float; in vec2 vC; flat in vec3 vL; out vec4 o; void main(){ float k=max(1.-dot(vC,vC),0.); o=vec4(vL*k*k*k,0.); }
"""

    const val DUST_VS = COMMON + """layout(location=0) in vec2 aQ; layout(location=1) in vec4 aA; layout(location=2) in vec4 aB; out vec2 vC; flat out vec3 vL;
void main(){ float d=aA.z, wide=2.*d;
    float x=(fract(aA.x+uT*.0035*(.4+aB.x)+.006*sin(uT*.3+aB.z*30.))-.5)*wide, y=(-.42+.92*fract(aA.y-uT*(.0045+.004*aB.y)))*d*uTan/.445;
    vec3 p=uCam*vec3(x,y,d);
    vec4 c=uVP*vec4(p,1.);
  float mu=max(dot(normalize(p),uSun),0.), turn=pow(.5+.5*sin(uT*(.9+1.6*aB.z)+aB.w*60.),26.), r=(.9+1.5*aB.w*aB.w)*uRes.y/900.;
    vC=aQ;
    vL=(uSunC*(.25+1.6*pow(mu,3.))+uAmb*.8)*turn*(.5+2.2*pow(aA.w,4.))*(1.-ease(.3,.7,uCloud)); gl_Position=vec4((c.xy/c.w+aQ*r*2.6/uRes)*c.w,c.z,c.w); }
"""

    const val DUST_FS = """#version 300 es
precision highp float; in vec2 vC; flat in vec3 vL; out vec4 o; void main(){ float k=max(1.-dot(vC,vC),0.), star=max(1.-abs(vC.x)*9.,0.)*max(1.-abs(vC.y),0.)+max(1.-abs(vC.y)*9.,0.)*max(1.-abs(vC.x),0.);
    o=vec4(vL*(k*k*k*k*1.4+.35*star*k),0.); }
"""

    private const val LIT = """
uniform vec3 uLeafA, uLeafB, uLeafC, uBark; uniform float uTrans, uMistK;
vec3 mistAt(vec3 rd){ return skyBase(normalize(vec3(rd.x,max(rd.y,.0)+.02,rd.z))); }
vec3 breeze(vec3 p,float ph){ float g=vn(p.xz*.12-vec2(uT*.30,uT*.04));
    return vec3(.05+.16*g,.0,.03)*uWind*sin(uT*(.7+ph*.6)+ph*40.+p.x*.4)*clamp(p.y*.12,0.,1.2); }
vec3 leafLight(vec3 rd,float shade,float lum,float hue,float back){ float mu=max(dot(rd,uSun),0.);
    vec3 alb=mix(mix(uLeafA,uLeafB,hue),uLeafC,ease(.55,.0,lum));
    float tr=(.16+.95*pow(mu,6.)+1.5*pow(mu,40.))*uTrans;
    return alb*(uSunC*tr*lum*lum*shade*back+uAmb*(.34+.66*shade)*(.35+.65*lum)); }
"""

    const val FALL_VS = COMMON + LIT + """layout(location=0) in vec2 aQ; layout(location=1) in vec4 aA; layout(location=2) in vec4 aB; uniform float uBlurs, uFall, uGroundY; out vec2 vT; flat out vec3 vL; flat out vec3 vI; out vec3 vRd; flat out float vF; flat out vec3 vNn;
  void main(){ float ph=aB.w; vec3 p=aA.xyz; float lay=step(uFall,.5); vec3 n,u;
    if(lay>.5){ float a=ph*6.283;
    vec2 t=(h22(vec2(ph*91.,aB.z*37.))-.5)*.62;
    n=normalize(vec3(t.x,1.,t.y));
    u=normalize(vec3(cos(a),0.,sin(a))-n*dot(vec3(cos(a),0.,sin(a)),n)); }
    else { float H=aB.y, mv=step(.01,H), sp=.34+.30*aB.z;
    float y=mv>.5?fract(ph+uT*sp/H):1.; p.y+=H*(1.-y);
    float w=uT*(1.1+aB.z*1.3)*mix(.16,1.,mv)+ph*40.; p.x+=mv*(sin(w)*.24+uWind*.9*(y-.5)+.10*sin(w*2.3)); p.z+=mv*cos(w*.8)*.16;
    float A=w*1.25+ph*9., B=.9*sin(w)+ph*4.;
    n=normalize(vec3(sin(A)*cos(B),cos(A)*.75+.2,sin(B)+.35*cos(A*.7)));
    vec3 r=normalize(vec3(cos(w*.6+ph*20.),sin(w*.6),.3));
    u=normalize(r-n*dot(r,n)); }
    vec3 v=cross(n,u);
    float s=aA.w;
    float d0=max(dot(p,uCam[2]),.05), rp=s*uF/d0, coc=uAper*uF*abs(d0-uFocus)/(d0*uFocus), k=coc/max(rp,.5)*.5;
    float L=k<.012?0.:k<.05?(k-.012)/.038:k<.13?1.+(k-.05)/.08:2.;
    L=min(L,uBlurs-1.);
    vL=vec3(aB.x*uBlurs+floor(min(L,uBlurs-1.001)),aB.x*uBlurs+min(floor(L)+1.,uBlurs-1.),fract(min(L,uBlurs-1.001)));
    vec3 P=p+(u*aQ.x+v*aQ.y)*s*1.35; vT=aQ; vI=vec3(aB.z,ph,lay); vNn=n; vRd=normalize(P); vF=1.-exp(-d0*uFogK); gl_Position=uVP*vec4(P,1.); }
"""

    const val FALL_FS = COMMON + LIT + """in vec2 vT; flat in vec3 vL; flat in vec3 vI; in vec3 vRd; flat in float vF; flat in vec3 vNn; out vec4 o; uniform sampler2DArray uTex;
  void main(){ vec2 q=vT*vec2(.5,-.5)+.5;
    vec3 t=mix(texture(uTex,vec3(q,vL.x)).rgb,texture(uTex,vec3(q,vL.y)).rgb,vL.z);
    float a=ease(.06,.55,t.r);
    if(a<.01) discard;
    float fac=abs(dot(vNn,uSun));
    float face=abs(dot(vNn,vRd));
    vec3 c;
    if(vI.z>.5){ vec3 alb=mix(mix(uLeafA,uLeafB,vI.y),uLeafC,.30*t.b+.35*step(.8,vI.x));
    float mu=max(dot(reflect(vRd,vNn),uSun),0.);
    c=alb*(uAmb*.85+uSunC*(.10+.30*fac)*t.g)+uSunC*pow(mu,14.)*.10; } else { c=leafLight(vRd,.75+.45*fac,.35+.65*t.g,vI.y*.8+.2*t.b,.45+.9*fac)+uSunC*.05*pow(1.-face,3.); }
    c=mix(c,mistAt(vRd),vF); o=vec4(c*a,a); }
"""

    private const val SPRING_1 = """vec2 sway(vec2 q,float g,float d){ float gust=vn(vec2(q.x*2.6-uT*.42,q.y*1.3+uT*.05)), ph=vn(q*vec2(7.,5.));
    return g*2.2*uWind*vec2(.0056*(gust*gust-.22)+.0012*sin(uT*1.5+ph*12.6),.0009*cos(uT*1.3+ph*9.)); }
vec3 far(vec3 rd,vec3 m){ vec3 s = skyIn(normalize(vec3(rd.x,max(rd.y,.03),rd.z)),step(.035,rd.y)); return mix(m,s,.9)*vec3(.88,.90,.94); }
vec3 grade(vec3 c,vec3 D,vec2 q,float d,vec3 rd){
    float az = atan(rd.x,-rd.z), side = ease(.12,.60,abs(az-atan(uSun.x,-uSun.z)))*uLow*(1.-uNight), hi = ease(.20,.40,uSun.y)*(1.-uNight);
    c *= mix(vec3(1.05,1.,.95),vec3(.87,.89,1.03),side);
    float tq = (uAmb.r-uSunC.r)*c.b-(uAmb.b-uSunC.b)*c.r, tm = clamp((uSunC.b*c.r-uSunC.r*c.b)/(abs(tq)<1e-6?1e-6:tq),0.,1.);
    vec3 w = c/max(mix(uSunC,uAmb,tm),vec3(.002));
    float lw = dot(c,vec3(.2126,.7152,.0722)), pale = ease(.70,.82,min(w.r,min(w.g,w.b))/max(max(w.r,max(w.g,w.b)),1e-4))*ease(.22,.50,lw)*mix(.66,1.,ease(1.,6.,d))*mix(1.,.45,ease(35.,90.,d));
    c = mix(c,lw*vec3(1.13,.95,1.36),side*pale*.52);
    c = mix(c,c*.80*pow(clamp(lw/1.8,.12,2.6),.60),ease(1.7,1.2,d)*ease(.24,.07,acos(clamp(dot(rd,uSun),-1.,1.)))*uLow*(1.-uNight));
    float g = dot(c,vec3(.2126,.7152,.0722)), mx = max(c.r,max(c.g,c.b)), gr = ease(.0,.45,(c.g-max(c.r,c.b))/max(c.g,1e-4));
    c = mix(c,vec3(g),gr*mix(.16,.24,hi));
    c *= mix(vec3(1.),vec3(1.11,.985,.93),gr*ease(.35,.85,tm)*uLow);
    float fr = ease(.985,1.,D.r), wh = ease(.60,.80,min(c.r,min(c.g,c.b))/max(mx,1e-4));
    vec3 n = pow(c*1.25,vec3(1.45))*mix(.56,1.5,wh)*mix(vec3(1.),vec3(1.30,1.,.66),gr);
    c = mix(c,mix(n,c*vec3(.34,.42,.56),fr),hi);
    c = mix(c,vec3(.18,.27,.30),.85*fr*ease(.14,.28,uSun.y)*(1.-uNight));
    float mi = ease(50.,130.,d)*exp(-pow(abs(rd.y-.012)/.015,2.))*ease(.42,.80,vn(vec2(az*6.5+uT*.012,2.3))+.28*vn(vec2(az*23.-uT*.02,9.)))*uLow;
    if(mi>.002) c = mix(c,skyIn(normalize(vec3(rd.x,.03,rd.z)),0.)*vec3(1.02,1.,1.),.82*mi);
    return c;
}
"""

    private const val SPRING_2 = """vec2 sway(vec2 q,float g,float d){ float near=clamp(3.2/d,.10,2.2), gust=vn(vec2(q.x*2.6-uT*.42,q.y*1.3+uT*.05)), ph=vn(q*vec2(7.,5.));
    return g*near*uWind*vec2(.0056*(gust*gust-.22)+.0012*sin(uT*1.5+ph*12.6),.0009*cos(uT*1.3+ph*9.)); }
vec3 far(vec3 rd,vec3 m){ return m; }
vec3 grade(vec3 c,vec3 D,vec2 q,float d,vec3 rd){
    float fg = 1.-exp(-max(d-9.,0.)*uFogK), az = atan(rd.x,-rd.z)-atan(uSun.x,-uSun.z), fr = ease(.985,1.,D.r), hi = ease(.20,.34,uSun.y)*(1.-uNight), dull = clamp(uCloud*1.15,0.,1.);
    float mx = max(c.r,max(c.g,c.b)), mn = min(c.r,min(c.g,c.b));
    c *= 1.+hi*(1.-dull)*mix(-.20,1.15,ease(.50,.82,mn/max(mx,1e-4)))*(1.-fr)*ease(.97,.90,D.r);
    vec3 hz = skyIn(normalize(vec3(rd.x,.03,rd.z)),0.), sk = max(fr,fg)>.002 ? skyIn(normalize(vec3(rd.x,max(rd.y,.03),rd.z)),step(.035,rd.y)) : hz;
    vec3 tn = mix(mix(vec3(.74,.90,1.16),vec3(1.,.99,.96),exp(-az*az/.09)),vec3(.95,1.,1.02),max(dull,.75*hi)), tg = mix(hz,sk,.8)*tn;
    c = mix(c,tg*mix(mix(vec3(.62,.74,.94),vec3(.9),exp(-az*az/.05)),vec3(.88),dull),fr*mix(.62,.34,ease(.03,.15,rd.y)));
    float mi = ease(75.,190.,d)*exp(-max(rd.y-.066,0.)/.034)*ease(.34,.10,uSun.y)*(.62+.76*vn(vec2(az*7.+uT*.01,rd.y*38.)));
    c = mix(c,hz*mix(vec3(.96,1.,1.06),vec3(1.06,1.02,.97),exp(-az*az/.12))*1.12,clamp(mi,0.,.92)*(1.-uNight*.6));
    c += (tg-hz)*fg/max(1.-fg,.05);
    return c;
}
"""

    private const val SUMMER_1 = """vec2 sway(vec2 q,float g,float d){ float near=clamp(7./d,.2,1.8);
    vec2 f=vec2(vn(q*vec2(40.,28.)+vec2(uT*.8,3.)),vn(q*vec2(36.,30.)+vec2(9.,uT*.7)))-.5;
    float gust=.3+.9*vn(vec2(q.x*2.6-uT*.28,q.y*1.8));
    return g*near*uWind*(f*.0030*gust+vec2(.0022*(vn(vec2(q.x*3.-uT*.22,q.y*2.))-.4),0.)); }
vec3 far(vec3 rd,vec3 m){ return m; }
vec3 grade(vec3 c,vec3 D,vec2 q,float d,vec3 rd){
    float day=1.-uNight, low=(ease(.40,.10,uSun.y)+.55*uCloud)*day*ease(.0,-.12,rd.y);
    c+=sq(texture(uPS,imageUV(q)).rgb)*uAmb*3.*low;
    float y=dot(c,vec3(.2126,.7152,.0722));float wt=ease(.88,.97,D.g);
    if(wt>0.){ vec2 h=vec2(.0032,0.);
    vec3 so=vec3(0);
    for(int i=-3;i<4;i++){ vec2 p=q+h*float(i)*2.4;
    so+=(sq(textureLod(uPA,imageUV(p),3.2).rgb)*3.*uPW.x+sq(textureLod(uPB,imageUV(p),3.2).rgb)*2.*uPW.y+sq(textureLod(uPC,imageUV(p),3.2).rgb)*3.*uPW.z)*uSunC*3.2+sq(textureLod(uPS,imageUV(p),3.2).rgb)*uAmb*3.; } so/=7.;
    float far=ease(-.34,-.09,rd.y), k=wt*mix(.52,.70,far)*(1.-ease(1.1,3.2,y));
    c=mix(c,so*mix(vec3(.66,.92,.74),vec3(.80,1.02,.92),far),k); }vec2 e1=(q-vec2(.815,.95))/vec2(.17,.17), e2=(q-vec2(.355,.49))/vec2(.055,.10), e3=(q-vec2(.70,.53))/vec2(.085,.11), f1=(q-vec2(.075,.165))/vec2(.085,.11), f2=(q-vec2(.955,.235))/vec2(.065,.085);float sh=clamp(exp(-dot(e1,e1))+.9*exp(-dot(e2,e2))+.9*exp(-dot(e3,e3)),0.,1.)*day*ease(.02,.10,D.g), fe=clamp(1.1*exp(-dot(f1,f1))+.85*exp(-dot(f2,f2)),0.,1.)*day*(1.-wt);
    c*=mix(vec3(1.),vec3(.66,.80,.98),sh*.85);
    float yf=dot(c,vec3(.2126,.7152,.0722));
    c*=1.-.62*fe*ease(.25,1.5,yf);float st=(1.-ease(.010,.05,D.g))*ease(-.14,-.24,rd.y)*(1.-wt)*day;
    if(st>0.){ float ys=dot(c,vec3(.2126,.7152,.0722));
    c*=mix(1.,.56+.62*ease(.30,1.25,ys),st*.85); }float mu=max(dot(rd,uSun),0.);
    vec3 air=(uHor*mix(vec3(.41,.64,.40),vec3(.47,.62,.60),ease(22.,80.,d))+uSunC*(.012+.13*pow(mu,7.)))*mix(1.,.40,uNight);
    c=mix(c,air,1.-exp(-max(d-15.,0.)*uFogK*5.));if(uNight>0.){ float yn=dot(c,vec3(.2126,.7152,.0722));
    vec3 deep=c*vec3(.50,.70,.72)*(.60+.80*ease(.0,.30,yn))+vec3(.0060,.0150,.0185);
    c=mix(c,deep,uNight*(1.-.55*wt)); }
    return c;
}
"""

    private const val SUMMER_2 = """vec2 sway(vec2 q,float g,float d){ float near=clamp(7./d,.2,1.8);
    vec2 f=vec2(vn(q*vec2(40.,28.)+vec2(uT*.8,3.)),vn(q*vec2(36.,30.)+vec2(9.,uT*.7)))-.5;
    float gust=.3+.9*vn(vec2(q.x*2.6-uT*.28,q.y*1.8));
    return g*near*uWind*(f*.0030*gust+vec2(.0022*(vn(vec2(q.x*3.-uT*.22,q.y*2.))-.4),0.)); }
vec3 far(vec3 rd,vec3 m){ return m; }
vec3 grade(vec3 c,vec3 D,vec2 q,float d,vec3 rd){

    return c;
}
"""

    private const val AUTUMN_1 = """vec2 sway(vec2 q,float g,float d){ float near=clamp(9./d,.25,1.8);
    vec2 sw=vec2(vn(q*vec2(44.,30.)+vec2(uT*.9,3.)),vn(q*vec2(39.,33.)+vec2(9.,uT*.8)))-.5;
    return sw*g*(.35+.9*vn(vec2(q.x*3.-uT*.35,q.y*2.)))*uWind*.0034*near; }
vec3 far(vec3 rd,vec3 m){ float az=atan(rd.x,-rd.z)-atan(uSun.x,-uSun.z); return mix(m,m*vec3(1.16,1.02,.66),.75*exp(-az*az/.5)); }
vec3 grade(vec3 c,vec3 D,vec2 q,float d,vec3 rd){
    float gold=ease(.45,.85,1.-c.b/max(c.r,1e-4)); c*=mix(vec3(1.),vec3(.97,mix(1.20,1.42,ease(.92,.68,uSunC.g/max(uSunC.r,1e-3))),1.10),gold);
    return c;
}
"""

    private const val WINTER_1 = """vec2 sway(vec2 q,float g,float d){ return g*clamp(6./d,.15,1.6)*uWind*vec2(.0016*sin(uT*1.1+vn(q*vec2(9.,7.))*12.6),.0006*cos(uT*.9+q.x*30.)); }
vec3 far(vec3 rd,vec3 m){ return m; }
vec3 grade(vec3 c,vec3 D,vec2 q,float d,vec3 rd){
    vec3 l=(sq(texture(uPA,imageUV(q)).rgb)*3.*uPW.x+sq(texture(uPB,imageUV(q)).rgb)*2.*uPW.y+sq(texture(uPC,imageUV(q)).rgb)*3.*uPW.z)/max(D.b,.06);
    float mo=mix(.16,min(1.,.75+.5*cos(abs(uMoonPh-.5)*6.2832)),uMoonOn);
    c+=l*uSunC*1.3*(mix(vec3(3.900),vec3(10.890,7.600,6.102)*mo,uNight)-1.); { float mi=texture(uPM,imageUV(q)).r;
    mi*=mi;
    float az=atan(rd.x,-rd.z)-atan(uSun.x,-uSun.z), el=asin(clamp(-rd.y,0.,1.))-asin(clamp(uSun.y,0.,1.)), w=.0016+.0040*ease(-.05,.25,-el);
    float st=.62+.55*vn(vec2(az*95.,el*5.))+.35*vn(vec2(az*260.,el*9.)+7.);
    c+=uSunC*mi*(st*exp(-az*az/w)*exp(-pow(abs(el)/.20,1.4))*mix(.55,1.5,uNight)+mix(.8,3.2,uNight)*exp(-(az*az*1.6+el*el*.35)/.00055))*step(0.,uSun.y); }
    return c;
}
"""

    private const val PLATE = """in vec2 uv; out vec4 o;
uniform sampler2D uPA,uPB,uPC,uPS,uPD;
#ifdef ICE
uniform sampler2D uPM,uPL;
#endif
uniform float uLit, uWhite;
uniform vec3 uPW, uLight;
uniform vec4 uMist;
vec3 sq(vec3 v){ return v*v; }
vec2 imageUV(vec2 p){ return vec2(p.x,1.-p.y); }
vec3 data(vec2 q){
    // Sample LOD zero so filtering never crosses a band boundary.
    float halfRow=1.5/float(textureSize(uPD,0).y);
    vec2 p=vec2(q.x,clamp(1.-q.y,halfRow,1.-halfRow)/3.);
    float rp=textureLod(uPD,p,0.).r;
    float swayMask=textureLod(uPD,p+vec2(0.,1./3.),0.).r;
    float al=textureLod(uPD,p+vec2(0.,2./3.),0.).r;
    return vec3(min(rp/max(al,.02),1.),swayMask,al);
}
uniform float uLow, uHalo; uniform vec3 uMid;
/* Low over the horizon neither cirrus nor clouds can be told, so there only their light is worked out (veils 0.). */
vec3 skyIn(vec3 rd,float veils){ float h=clamp(rd.y,0.,1.), t=1.-exp(-h*uGrad); vec3 c=mix(mix(uHor,uMid,ease(0.,.52,t)),uZen,ease(.34,1.,t));
  float a=acos(clamp(dot(rd,uSun),-1.,1.)), az=atan(rd.x,-rd.z)-atan(uSun.x,-uSun.z), el=asin(clamp(rd.y,-1.,1.)), clear=1.-ease(.25,.75,uCloud);
  vec3 ring=uSunC*(1.3*exp(-a*a/.0015)*clear+uGlow.x*.62*exp(-a/.060)+uGlow.y*1.25*exp(-a/.17)+uGlow.z*exp(-a/.5));
  float up=max(asin(clamp(uSun.y,-1.,1.)),0.), wide=exp(-az*az/.42), band=exp(-pow(max(el-.02,0.)/(.085+.55*up),1.35));
    vec3 peach=uSunC.r*vec3(1.,.66,.50), warm=mix(mix(uSunC,peach,.72),uSunC.r*vec3(1.,.50,.60),ease(.05,.85,abs(az))*.70+.30*ease(.03,.22,el));
  vec3 lie=uSunC*(1.5*exp(-a*a/.0013)+.40*exp(-a/.050))*clear+warm*(.60*band*wide+.13*band)*(.30+uGlow.y*.7+uGlow.z*2.)*(1.-.8*uNight);
    c+=mix(ring,lie,uLow);
  if(veils>.5&&clear>0.&&rd.y>.015){ vec2 q=rd.xz/(rd.y+.16);
    q=mat2(.94,-.34,.34,.94)*q;
    float n=fbm(q*vec2(.42,2.6)+vec2(uT*.0025,7.)), f=vn(q*vec2(.30,.55)+3.7), m=ease(.47,.86,n)*ease(.34,.72,f)*ease(.02,.16,rd.y);
    vec3 lit=mix(uHor*1.05+uAmb*1.2,warm*.30+uHor*.62,uLow)+uSunC*.10*exp(-a/.35);
    c=mix(c,lit,m*clear*mix(.42,.62,uLow)*(1.-.72*uNight)); }
#ifdef ICE
  /* ice crystals high in cold air bend light by 22 degrees: a ring around moon and sun, and in daylight two bright dogs on it */
  { float ha=degrees(a);
    vec3 hc=vec3(ease(21.0,21.75,ha),ease(21.25,22.0,ha),ease(21.4,22.3,ha))*(exp(-max(ha-22.,0.)/.85)+.22*exp(-max(ha-22.,0.)/4.5));
    hc=mix(vec3(dot(hc,vec3(.33))),hc,.62);
    c+=hc*uHalo*mix(uSunC,vec3(dot(uSunC,vec3(.33))),.45)*(.35+1.1*fbm(vec2(az*2.3+4.,el*4.+uT*.008)));
    float se=asin(clamp(uSun.y,-1.,1.)), dx=abs(az)-radians(22.6)/max(cos(se),.2);
    c+=exp(-pow(abs(el-se)/.030,2.))*exp(-pow(max(dx,0.)/.075,1.2))*ease(-.03,.004,dx)*uHalo*uSunC*vec3(1.2,.95,.85)*1.1*(1.-uNight); }
#endif
  return veils>.5?clouds(rd,c):c; }
vec3 skyIn(vec3 rd){ return skyIn(rd,1.); }
#ifdef STREAM
vec2 onWater(vec3 rd){ return rd.xz*1.150/max(-rd.y,.012); }
float chop(vec2 p,float t){ vec2 f=vec2(.050,1.0);
    return vn(p*vec2(5.1,8.3)-f*t*7.+vec2(3.,11.))+.55*vn(p*vec2(12.7,17.9)-f*t*15.+vec2(t*.7,-t*.4))+.28*vn(p*vec2(31.,39.)-f*t*31.+vec2(-t*1.3,t*.9)); }
vec2 ripple(vec2 p,float t){ const float e=.012; float a=chop(p,t); return vec2(chop(p+vec2(e,0.),t)-a,chop(p+vec2(0.,e),t)-a)/e; }
#endif
"""

    private const val RELIGHT = """void main(){ vec3 rd=ray(uv*2.-1.);
    float el=asin(clamp(rd.y,-1.,1.)), asp=uRes.x/uRes.y;
    vec2 q=uv;
    if(asp>1.6) q.y=.5+(uv.y-.5)*1.6/asp; else q.x=.5+(uv.x-.5)*asp/1.6+uAim;
    q=.5+(q-.5)*.994;
    vec3 D=data(q); float wet=0.;
#ifdef STREAM
    vec2 wp=onWater(rd); wet=ease(.88,.97,D.g); if(wet>0.){ vec2 n=ripple(wp,uT); q+=wet*n*vec2(.00085,.00062)/(.35+length(wp)*.42); }
#endif
  if(D.g>.002){ q+=(1.-wet)*sway(q,D.g,exp2(D.r*8.)); D=data(q); } float d=exp2(D.r*8.), al=D.b;
  float ia=1./max(al,.06); /* the pictures are stored already multiplied by coverage; undo that, or every edge against the sky turns dark */
  vec3 lit=(sq(texture(uPA,imageUV(q)).rgb)*3.*uPW.x+sq(texture(uPB,imageUV(q)).rgb)*2.*uPW.y+sq(texture(uPC,imageUV(q)).rgb)*3.*uPW.z)*ia, open=sq(texture(uPS,imageUV(q)).rgb)*ia;
#ifdef STREAM
    { float tr=(1.-ease(.010,.05,D.g))*ease(-.13,-.03,rd.y)*(1.-ease(17.,24.,d))*(1.-uNight);
    if(tr>0.){ vec2 k=vec2(q.x*1.6,q.y)*vec2(30.,21.)+vec2(.35*sin(uT*.31+q.y*9.),.25*sin(uT*.23+q.x*14.));
    float s=ease(.36,.62,vn(k)*.60+vn(k*2.35+7.)*.40);
    lit*=mix(1.,.42+.84*s,tr*.80); } }
    if(wet>0.){ float l=max(lit.r,max(lit.g,lit.b)), tw=ease(.42,.70,vn(wp*vec2(23.,37.)+vec2(uT*1.9,-uT*2.6))*.62+vn(wp*vec2(57.,71.)+vec2(-uT*3.1,uT*2.2))*.38);
    lit*=mix(1.,.30+1.75*tw,wet*ease(.35,1.4,l)); }
#endif
    vec3 c=grade(lit*uSunC*uLight.x+open*uAmb*uLight.y,D,q,d,rd);
#ifdef ICE
    float mi=texture(uPM,imageUV(q)).r;
    mi*=mi;
    if(mi>.002){ /* the ice mirrors the painted sky, a little unevenly */ vec2 ip=rd.xz/max(-rd.y,.02);
    vec2 dn=vec2(vn(ip*1.3)-.5,vn(ip*1.3+9.)-.5)*.018+vec2(vn(ip*vec2(9.,5.)+3.)-.5,vn(ip*vec2(7.,6.)+17.)-.5)*.006;
    vec3 r=normalize(vec3(rd.x+dn.x,abs(rd.y)+abs(dn.y)*.6+.004,rd.z)), s=skyIn(r);
    if(uNight>.01){ s+=starField(r)*uStars*.55*ease(.05,.22,r.y);
    if(uMoonOn>.5&&dot(r,uMoon)>.95){ /* the ice is no perfect mirror: the moon in it is drawn out into a broken silver path */ float ma=atan(r.x,-r.z)-atan(uMoon.x,-uMoon.z), me=asin(r.y)-asin(uMoon.y), am=acos(clamp(dot(r,uMoon),-1.,1.)), w=ma+(vn(vec2(me*34.,ip.x*1.7))-.5)*.020;
    float full=.5+.5*cos(abs(uMoonPh-.5)*2.*PI), br=ease(.22,.74,.62*vn(vec2(ip.x*3.+4.,me*120.))+.38*vn(vec2(ip.x*9.,me*300.+7.)));
    s+=vec3(.70,.80,1.)*(.35+.65*full)*(1.9*exp(-w*w/.00021)*exp(-pow(abs(me)/.062,1.6))*(.25+.95*br)+.16*exp(-am/.030)+.06*exp(-am/.085))*uNight*uStars; } } c+=s*mi*ia; }
    { vec3 w=sq(texture(uPL,imageUV(q)).rgb)*4.*1.; c+=w*uLit*vec3(1.55,.80,.30)*ia; }
    if(uWhite>0.){ /* snow on ice: the wind lays it in long low drifts; between them the ice stays clear until it has snowed for a while */ vec3 lamp=uAmb*2.2+uSunC*.30+uHor*.5;
    float up=ease(.012,-.035,el)*(1.-ease(.02,.10,D.g));
    vec2 ip=rd.xz/max(-rd.y,.025);
    float dr=.62*fbm(ip*vec2(.26,.95)+vec2(3.,uT*.004))+.38*vn(ip*vec2(.9,2.7)+11.), cov=ease(.98-uWhite*.86,1.10-uWhite*.66,dr+.30)*up, far=ease(3.,16.,length(ip));
    float roll=fbm(ip*vec2(.55,2.1)+7.)-.5, lip=vn(ip*vec2(1.6,5.2)+17.)-.5;
    vec3 sn=lamp*vec3(.95,1.02,1.10)*(1.02+.46*roll*(1.-.6*far)+.16*lip*(1.-far));
    c=mix(c,sn,cov*mix(.93,.80,far)); }
#else
    if(uWhite>0.){ vec3 lamp=uAmb*2.2+uSunC*.30+uHor*.5;
    float up=ease(.02,-.05,el), n=fbm(q*vec2(46.,90.))+.35*vn(q*vec2(210.,260.));
    c=mix(c,lamp*.62,uWhite*(up*ease(.62,.92,n+uWhite*.42)*(1.-.6*D.g)+.30*D.g*ease(.55,.80,vn(q*vec2(150.,190.))))); }
#endif
  float haze=1.-exp(-max(d-uLight.z,0.)*uFogK);
  vec3 m=haze>.002||uMist.x>0.?far(rd,skyIn(normalize(vec3(rd.x,.03,rd.z)),0.)):c; c=mix(c,m,haze);
  if(uMist.x>0.){ float H=uMist.z, hi=uMist.y, lo=max(hi+rd.y*d,-1.), fall=hi-lo, a=exp(-hi/H), b=exp(-lo/H), thick=abs(fall)<.02?b:clamp((b-a)*H/fall,0.,2.5);
    vec2 g=rd.xz*d;
    float drift=.30+1.25*vn(g*vec2(.050,.028)+vec2(uT*.035,uT*.012))+.45*vn(g*vec2(.21,.12)+vec2(uT*.09,-uT*.03)-7.);
    float mu=max(dot(rd,uSun),0.);
    vec3 mc=mix(m*1.06,uAmb*5.2+uHor*.22,.52)+uSunC*(.05*pow(mu,3.)+.16*pow(mu,14.)); /* half horizon light, half the cool open sky */ c=mix(c,mc,.93*(1.-exp(-uMist.x*thick*drift*max(d-uMist.w,0.)*.040))); }
  vec3 w=c; if(al<.998){ vec3 b=skyIn(rd); if(uNight>.01){ b+=starField(rd)*uStars*ease(.05,.22,el); b=moonDisc(rd,b); }
    w=mix(b,c,al); }
#ifdef ICE
    { vec2 p=(q-vec2(.6812,.5574))*vec2(1.6,1.);
    float door=ease(.0022,.0012,abs(p.x))*ease(.0040,.0028,abs(p.y));
    w+=uLit*vec3(1.55,.80,.30)*(1.9*door+.20*exp(-dot(p,p)/.00011)+.05*exp(-dot(p,p)/.0009))*al;
    float y=(q.y-.652)/.165;
    if(y>0.&&y<1.&&abs(q.x-.722)<.05){ float t=uT*.045, cx=.7098+.0135*y+.009*y*y+(vn(vec2(q.y*24.-t*6.,3.))-.5)*.011*y, wd=mix(.0036,.0165,pow(y,.85)), dx=(q.x-cx)/wd, n=fbm(vec2((q.x-cx)*110.,q.y*42.-t*8.)+5.);
    float a=exp(-dx*dx*1.3)*ease(0.,.16,y)*pow(1.-y,1.5)*(.30+1.05*n)*(1.-.75*min(uWind*.6,1.));
    w=mix(w,uAmb*3.3+uSunC*.62+uHor*.35,clamp(a*.80,0.,.85)); } }
#endif
    o=vec4(w,1.-al);
}
"""

    fun plate(scene: SceneId): String {
        val feature = when (scene) {
            SceneId.SUMMER_1 -> "#define STREAM\n"
            SceneId.WINTER_1 -> "#define ICE\n"
            else -> ""
        }
        val grade = when (scene) {
            SceneId.SPRING_1 -> SPRING_1
            SceneId.SPRING_2 -> SPRING_2
            SceneId.SUMMER_1 -> SUMMER_1
            SceneId.SUMMER_2 -> SUMMER_2
            SceneId.AUTUMN_1 -> AUTUMN_1
            SceneId.WINTER_1 -> WINTER_1
        }
        return COMMON + feature + PLATE + grade + RELIGHT
    }

    fun vertex(season: Season) = when (season) {
        Season.SPRING -> SEED_VS
        Season.SUMMER -> MOTE_VS
        Season.AUTUMN -> FALL_VS
        Season.WINTER -> DUST_VS
    }

    fun fragment(season: Season) = when (season) {
        Season.SPRING -> SEED_FS
        Season.SUMMER -> MOTE_FS
        Season.AUTUMN -> FALL_FS
        Season.WINTER -> DUST_FS
    }
}
