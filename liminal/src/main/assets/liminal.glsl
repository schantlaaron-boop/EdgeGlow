// ===== Liminal – gemeinsamer Shader-Körper (GLSL 330 / GLSL ES 300) =====
uniform vec2 uRes;      // volle Bildgröße
uniform vec2 uOffset;   // Kachel-Versatz (y nach unten)
uniform float uScene;   // 0 Grashalle, 1 Lichterdecke, 2 Nachtrasen
uniform float uHour;
uniform int uAA;
out vec4 fragColor;

#define PI 3.14159265

float hash12(vec2 p){ vec3 p3=fract(vec3(p.xyx)*.1031); p3+=dot(p3,p3.yzx+33.33); return fract((p3.x+p3.y)*p3.z); }
float hash13(vec3 p3){ p3=fract(p3*.1031); p3+=dot(p3,p3.zyx+31.32); return fract((p3.x+p3.y)*p3.z); }
float vnoise(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.-2.*f);
  return mix(mix(hash12(i),hash12(i+vec2(1,0)),f.x),mix(hash12(i+vec2(0,1)),hash12(i+vec2(1,1)),f.x),f.y); }
float fbm(vec2 p){ float a=.5,s=0.; for(int i=0;i<5;i++){ s+=a*vnoise(p); p=p*2.03+vec2(1.7,9.2); a*=.5;} return s; }
float vnoise3(vec3 p){ vec3 i=floor(p), f=fract(p); f=f*f*(3.-2.*f);
  float n000=hash13(i),n100=hash13(i+vec3(1,0,0)),n010=hash13(i+vec3(0,1,0)),n110=hash13(i+vec3(1,1,0));
  float n001=hash13(i+vec3(0,0,1)),n101=hash13(i+vec3(1,0,1)),n011=hash13(i+vec3(0,1,1)),n111=hash13(i+vec3(1,1,1));
  return mix(mix(mix(n000,n100,f.x),mix(n010,n110,f.x),f.y),mix(mix(n001,n101,f.x),mix(n011,n111,f.x),f.y),f.z); }

vec3 aces(vec3 x){ return clamp((x*(2.51*x+.03))/(x*(2.43*x+.59)+.14),0.,1.); }

mat3 camMat(float pitch, float yaw){
  float cp=cos(pitch), sp=sin(pitch), cy=cos(yaw), sy=sin(yaw);
  vec3 f=vec3(sy*cp, sp, cy*cp); vec3 r=normalize(cross(vec3(0,1,0),f)); vec3 u=cross(f,r);
  return mat3(r,u,f);
}

// Gras-Albedo (scharfe Halme durch hochfrequentes, gestrecktes Rauschen)
vec3 grass(vec2 p, float lushness){
  float big=fbm(p*.35);
  float blades=vnoise(vec2(p.x*38.,p.y*9.))*.5+vnoise(vec2(p.x*9.,p.y*41.))*.5;
  float fine=vnoise(p*120.);
  vec3 g=mix(vec3(.04,.085,.02),vec3(.12,.20,.055),big);
  g=mix(g, vec3(.20,.19,.08), smoothstep(.62,.9,fbm(p*.9+3.))*(1.-lushness)*.8); // trockene Stellen
  g*= .55+.65*blades*(.7+.3*fine);
  return g;
}

// ------------------------------------------------------------ Szene 0: Grashalle
const float HW=1.7, HH=3.1;
bool rightOpen(float z, float y){ float m=mod(z,4.6); return m>2.9 && y<2.55 && z>1.0 && z<30.; }
float sunLit(vec3 p, vec3 sd){
  if (sd.x<=0.) return 0.;
  float s=(HW-p.x)/sd.x; vec3 h=p+sd*s;
  if (h.y>HH) return 0.;
  return rightOpen(h.z,h.y)?1.:0.;
}
vec3 sceneHall(vec3 ro, vec3 rd, vec2 px){
  float day=clamp((uHour-6.)/11.,0.,1.);
  float elev=mix(.38,.8,sin(day*PI));
  vec3 sd=normalize(vec3(.9, elev, mix(.75,-.55,day)));
  vec3 sunC=mix(vec3(1.35,1.05,.72),vec3(1.5,1.42,1.25),sin(day*PI))*4.2;
  vec3 amb=vec3(.60,.61,.58)*.36;
  // Schnitt mit Flächen
  float t=1e9; int id=-1; vec3 n=vec3(0);
  if(rd.y<0.){ float tt=-ro.y/rd.y; if(tt<t){t=tt;id=0;n=vec3(0,1,0);} }
  if(rd.y>0.){ float tt=(HH-ro.y)/rd.y; if(tt<t){t=tt;id=1;n=vec3(0,-1,0);} }
  if(rd.x<0.){ float tt=(-HW-ro.x)/rd.x; if(tt<t){t=tt;id=2;n=vec3(1,0,0);} }
  if(rd.x>0.){ float tt=(HW-ro.x)/rd.x; vec3 h=ro+rd*tt; if(tt<t && !rightOpen(h.z,h.y)){t=tt;id=3;n=vec3(-1,0,0);} }
  if(rd.z>0.){ float tt=(30.-ro.z)/rd.z; vec3 h=ro+rd*tt; if(tt<t){ t=tt; id=(abs(h.x)<.55&&h.y<2.3)?5:4; n=vec3(0,0,-1);} }
  vec3 col; vec3 p=ro+rd*t;
  if(id==-1 || id==5 || (id==-1)){
    // Blick nach draußen: helles Grün/Himmel
    col=mix(vec3(1.4,1.55,1.4),vec3(1.9,2.0,2.05),clamp(rd.y*2.+.5,0.,1.))*1.2;
  } else {
    vec3 alb;
    if(id==0){
      float edge=smoothstep(.0,.55,HW-abs(p.x));
      float patchy=smoothstep(.05,.3,fbm(p.xz*1.3)+edge*.45);
      vec3 floorC=vec3(.62,.62,.6)*(.85+.15*vnoise(p.xz*6.));
      alb=mix(floorC, grass(p.xz,.9), patchy);
      // kleine weiße Blüten
      float fl=step(.993,hash12(floor(p.xz*70.)))*patchy*sunLit(p+vec3(0,.002,0),sd); alb=mix(alb,vec3(.85,.88,.82),fl*.6);
    } else {
      float plaster=.85+.08*vnoise(p.yz*7.+p.x)+.05*vnoise(p.zy*40.);
      alb=vec3(.88,.89,.86)*plaster;
      if(id==4) alb*=.95;
    }
    float lit=sunLit(p+n*.002,sd)*max(dot(n,sd),0.);
    // weicher Rand der Lichtflecken
    // Umgebungslicht mit Kanten-Verdunkelung
    float ao=1.;
    ao*=mix(.55,1.,smoothstep(0.,.7,HW-abs(p.x)));
    ao*=mix(.6,1.,smoothstep(0.,.6,p.y));
    ao*=mix(.7,1.,smoothstep(0.,.8,HH-p.y));
    vec3 bounce=amb*ao;
    // Licht von den Öffnungen rechts (weiches Seitenlicht)
    float side=.5+.5*cos((mod(p.z,4.6)-3.55)*1.4); bounce+=vec3(.55,.62,.5)*.22*side*(id==2?1.:.4)*ao;
    if(id==0) bounce+=vec3(.22,.36,.16)*.35*ao;
    col=alb*(bounce+sunC*lit);
  }
  // Lichtschächte (Volumetrie)
  float steps=28.; float tm=min(t,32.); float acc=0.;
  float j=hash12(px)*1.;
  for(float i=0.;i<28.;i++){ float s=(i+j)/steps*tm; vec3 q=ro+rd*s; acc+=sunLit(q,sd); }
  acc/=steps;
  float fogT=1.-exp(-tm*.035);
  col=mix(col, vec3(.75,.8,.75), fogT*.15);
  col+=sunC*acc*.03*(1.-exp(-tm*.3));
  return col;
}

// ------------------------------------------------------------ Szene 1: Lichterdecke
const float CH=5.2;
float sdBox(vec3 p, vec3 b){ vec3 q=abs(p)-b; return length(max(q,0.))+min(max(q.x,max(q.y,q.z)),0.); }
float houses(vec3 p, out float isRoof){
  float side=sign(p.x); vec3 q=p; q.x=abs(q.x)-10.5; float cz=floor((q.z+8.)/16.); q.z=mod(q.z+8.,16.)-8.;
  float r=hash12(vec2(cz,side));
  vec3 hs=vec3(3.2+r*.8,1.45,4.2);
  float body=sdBox(q-vec3(0,hs.y,0),hs);
  // Satteldach
  vec3 rq=q-vec3(0,hs.y*2.,0);
  float roof=max(abs(rq.x)*.55+rq.y-1.0, max(-rq.y, abs(rq.z)-hs.z-.3));
  roof=max(roof, abs(rq.x)-hs.x-.35);
  isRoof=step(roof,body);
  return min(body,roof);
}
float lamps(vec3 p, out float isGlobe){
  vec3 q=p; q.x-=1.35; q.z=mod(q.z+7.,14.)-7.;
  float pole=max(length(q.xz)-.055, abs(q.y-2.1)-2.1);
  float globe=length(q-vec3(0,4.42,0))-.23;
  isGlobe=step(globe,pole);
  return min(pole,globe);
}
vec3 sceneCeiling(vec3 ro, vec3 rd, vec2 px){
  float dusk=smoothstep(16.5,21.,uHour)+ (uHour<6.?1.:0.);
  dusk=clamp(dusk,0.,1.);
  vec3 fogC=mix(vec3(.70,.74,.80),vec3(.16,.19,.30),dusk);
  vec3 panelC=vec3(1.0,.98,.93)*mix(5.,7.,dusk);
  float t=1e9; int id=-1; vec3 n;
  if(rd.y<0.){ t=-ro.y/rd.y; id=0; n=vec3(0,1,0);} 
  if(rd.y>0.){ float tt=(CH-ro.y)/rd.y; if(tt<t){t=tt;id=1;n=vec3(0,-1,0);} }
  // SDF-Objekte (Häuser, Laternen)
  float s=0.; float roofF=0., globeF=0.;
  for(int i=0;i<110;i++){
    vec3 p=ro+rd*s; float r1,r2; float dh=houses(p,r1); float dl=lamps(p,r2);
    float d=min(dh,dl);
    if(d<.002*s+.001){ if(s<t){ t=s; if(dl<dh){ id=3; globeF=r2;} else { id=2; roofF=r1;} } break; }
    s+=d*.9; if(s>min(t,90.)) break;
  }
  vec3 p=ro+rd*t; vec3 col;
  vec3 skyLight=fogC*.9+vec3(.05);
  if(id==1){
    vec2 g=p.xz/1.25; vec2 c=floor(g); vec2 f=fract(g);
    float frame=1.-smoothstep(.0,.03,min(min(f.x,1.-f.x),min(f.y,1.-f.y)));
    bool panel=mod(c.x,2.)==0. && mod(c.y,2.)==0.;
    float dead=step(hash12(c),.035);
    vec3 tile=vec3(.62,.63,.62)*(.9+.1*vnoise(p.xz*4.));
    col=tile*panelC*.16;
    if(panel && dead<.5){ vec2 e=abs(f-.5); float inside=step(e.x,.44)*step(e.y,.44);
      float diff=.85+.15*vnoise(c*3.1)+.1*smoothstep(.44,.2,max(e.x,e.y));
      col=mix(col,panelC*diff*(.9+.2*hash12(c+7.)),inside); }
    col*=1.-frame*.55;
  } else if(id==0){
    float path=step(abs(p.x),.78);
    float cross=step(abs(mod(p.z,18.)-9.),.55)*step(abs(p.x),9.);
    float isPath=max(path,cross);
    vec3 conc=vec3(.55,.55,.52)*(.85+.15*vnoise(p.xz*5.))*(.95+.05*vnoise(p.xz*60.));
    float joint=1.-.45*(1.-smoothstep(0.,.02,abs(mod(p.z,2.4)-1.2)-1.18))*path;
    conc*=joint;
    vec3 alb=mix(grass(p.xz*1.2,.6), conc, isPath);
    // Rasenkante
    alb*=1.-.25*(1.-smoothstep(.0,.06,abs(abs(p.x)-.78)))*(1.-cross);
    vec3 E=panelC*.13+skyLight*.25;
    // Laternen-Licht am Boden
    vec3 q=p; q.x-=1.35; q.z=mod(q.z+7.,14.)-7.;
    float dl=length(q-vec3(0,4.4,0)); E+=vec3(1.,.8,.45)*2.5/(dl*dl)*mix(.3,1.,dusk);
    col=alb*E;
  } else if(id==2){
    vec3 h=vec3(.86,.87,.84);
    if(roofF>.5) h=vec3(.33,.32,.31);
    // Fenster
    vec3 q=p; q.x=abs(q.x)-10.5; q.z=mod(q.z+8.,16.)-8.;
    float win=step(abs(mod(q.z,2.6)-1.3),.42)*step(abs(q.y-1.45),.5)*(1.-roofF);
    h=mix(h,vec3(.12,.13,.14),win);
    col=h*(panelC*.11+skyLight*.25);
  } else if(id==3){
    col= globeF>.5 ? vec3(1.6,1.25,.55)*mix(.8,2.5,dusk) : vec3(.22,.17,.12)*(panelC*.1);
  } else col=fogC;
  float fogT=1.-exp(-t*.038);
  fogT=max(fogT, 1.-exp(-max(t-0.,0.)*.0));
  col=mix(col, fogC, fogT);
  // Glühen der Laternen im Nebel
  for(int k=0;k<3;k++){
    float zc=floor((ro.z+7.)/14.)*14.+float(k)*14.;
    vec3 lp=vec3(1.35,4.42,zc); vec3 v=lp-ro; float tt=dot(v,rd); if(tt>0. && tt<t){ float d=length(v-rd*tt); col+=vec3(1.,.75,.4)*.012/(d*d+.002)*exp(-tt*.05)*mix(.2,1.,dusk);} 
  }
  return col;
}

// ------------------------------------------------------------ Szene 2: Nachtrasen
float groundH(vec2 xz){ return 1.9*smoothstep(1.,17.,xz.y)+.10*sin(xz.x*.13+1.)+.04*fbm(xz*.3); }
float trees(vec3 p, out float leaf){
  float d=1e9; leaf=0.;
  for(int i=0;i<5;i++){
    vec3 tp = i==0?vec3(-.9,0.,11.5):i==1?vec3(1.2,0.,19.):i==2?vec3(4.6,0.,21.5):i==3?vec3(7.5,0.,23.):vec3(-5.5,0.,20.);
    float sc = i==0?.72:i==1?.75:i==2?.6:i==3?.5:.65;
    tp.y=groundH(tp.xz);
    vec3 q=(p-tp)/sc;
    float trunk=max(length(q.xz-vec2(q.y*.06,0.))-.05, abs(q.y-1.3)-1.3);
    vec3 c=q-vec3(.1,2.75,0.);
    float crown=length(c*vec3(1.,1.45,1.))/1.2 -1.05;
    crown+= (vnoise3(q*3.1)-.5)*.55 + (vnoise3(q*9.)-.5)*.18;
    float dd=min(trunk,crown*.6)*sc;
    if(dd<d){ d=dd; leaf=step(crown*.6,trunk);} 
  }
  return d;
}
vec3 sceneNight(vec3 ro, vec3 rd, vec2 px){
  vec3 lp=ro+vec3(-1.6,1.1,-.6);
  // Boden: Höhenfeld abtasten
  float t=1e9; float s=.5; float lh=0.;
  for(int i=0;i<160;i++){ vec3 p=ro+rd*s; float h=p.y-groundH(p.xz); if(h<0.){ // verfeinern
      float a=s-lh, b=s; for(int k=0;k<6;k++){ float m=(a+b)*.5; vec3 pm=ro+rd*m; if(pm.y-groundH(pm.xz)<0.) b=m; else a=m; } t=b; break; }
    lh=.06*s+.02; s+=lh; if(s>80.) break; }
  float lf=0.; float st=0.; int hitTree=0;
  for(int i=0;i<140;i++){ vec3 p=ro+rd*st; float l; float d=trees(p,l); if(d<.002*st+.001){ if(st<t){t=st;hitTree=1;lf=l;} break;} st+=d*.8; if(st>min(t,80.)) break; }
  if(t>79.) return vec3(.003,.003,.004);
  vec3 p=ro+rd*t; vec3 n; vec3 alb;
  if(hitTree==1){
    float l; vec2 e=vec2(.004,0);
    n=normalize(vec3(trees(p+e.xyy,l)-trees(p-e.xyy,l),trees(p+e.yxy,l)-trees(p-e.yxy,l),trees(p+e.yyx,l)-trees(p-e.yyx,l)));
    alb= lf>.5 ? vec3(.22,.30,.09)*(.6+.8*vnoise3(p*14.)) : vec3(.55,.52,.45);
  } else {
    vec2 e=vec2(.02,0);
    n=normalize(vec3(groundH(p.xz-e.xy)-groundH(p.xz+e.xy),2.*e.x,groundH(p.xz-e.yx)-groundH(p.xz+e.yx)));
    alb=grass(p.xz*1.6,1.)*1.25;
  }
  vec3 L=lp-p; float dist=length(L); L/=dist;
  // Schatten zum Blitz
  float sh=1.; float ss=.05;
  for(int i=0;i<60;i++){ float l; float d=trees(p+L*ss,l); sh=min(sh,10.*d/ss); ss+=max(d,.03); if(ss>dist-.2||sh<0.) break; }
  sh=clamp(sh,0.,1.);
  float ndl=max(dot(n,L),0.);
  if(hitTree==1 && lf>.5) ndl=ndl*.7+.3; // Blätter durchscheinend
  vec3 col=alb*vec3(1.,.98,.92)*85.*ndl*sh/(dist*dist);
  col+=alb*.004;
  return col;
}

vec3 render(vec2 fragPx){
  // fragPx: Pixel mit y nach unten
  vec2 uv=(fragPx-.5*uRes)/uRes.y; uv.y=-uv.y;
  vec3 ro; mat3 cm; float fl;
  if(uScene<.5){ ro=vec3(-.35,1.2,0.); cm=camMat(-.06,.05); fl=1.05; }
  else if(uScene<1.5){ ro=vec3(.05,1.6,0.); cm=camMat(.10,.0); fl=1.0; }
  else { ro=vec3(0.,1.5,0.); cm=camMat(.0,.1); fl=1.1; }
  vec3 rd=normalize(cm*vec3(uv,fl));
  if(uScene<.5) return sceneHall(ro,rd,fragPx);
  if(uScene<1.5) return sceneCeiling(ro,rd,fragPx);
  return sceneNight(ro,rd,fragPx);
}

void main(){
  vec2 px=vec2(gl_FragCoord.x, gl_FragCoord.y)+uOffset;
  vec3 c=vec3(0);
  int n=uAA;
  for(int i=0;i<4;i++){ if(i>=n*n) break; vec2 o=(vec2(mod(float(i),float(n)),floor(float(i)/float(n)))+.5)/float(n);
    c+=render(px-.5+o); }
  c/=float(n*n);
  c=aces(c*1.05);
  c=pow(c,vec3(1./2.2));
  // Filmkorn + Vignette
  float gr=hash12(px*1.37+uHour)-.5; c+=gr*.025;
  vec2 q=px/uRes; c*=mix(.82,1.,smoothstep(.95,.35,length((q-.5)*vec2(.9,.7))));
  fragColor=vec4(clamp(c,0.,1.),1.);
}
