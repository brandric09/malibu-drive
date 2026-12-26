// Original midsize sedan, ray-marched. usage: car first last step w h aa outdir
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
typedef float F; typedef struct{F x,y,z;} V;
static inline V v(F x,F y,F z){V a={x,y,z};return a;}
static inline V add(V a,V b){return v(a.x+b.x,a.y+b.y,a.z+b.z);} static inline V sub(V a,V b){return v(a.x-b.x,a.y-b.y,a.z-b.z);}
static inline V mul(V a,F s){return v(a.x*s,a.y*s,a.z*s);} static inline F dot(V a,V b){return a.x*b.x+a.y*b.y+a.z*b.z;}
static inline V had(V a,V b){return v(a.x*b.x,a.y*b.y,a.z*b.z);}
static inline V norm(V a){return mul(a,1/sqrtf(dot(a,a)+1e-12f));} static inline V cross(V a,V b){return v(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x);}
static inline F cl(F x,F a,F b){return x<a?a:x>b?b:x;} static inline F ss(F a,F b,F x){x=cl((x-a)/(b-a),0,1);return x*x*(3-2*x);} static inline F mix(F a,F b,F t){return a+(b-a)*t;}
static inline F smin(F a,F b,F k){F h=cl(.5f+.5f*(b-a)/k,0,1);return mix(b,a,h)-k*h*(1-h);}
// smooth curves through points (monotone cubic), tabulated
#define N 2048
#define X0 -2.6f
#define X1 2.6f
static F Ztop[N],Zbot[N],Wid[N],Roof[N],Rw[N],Slo[N];
static void curve(F*o,const F*p,int n){F m[32];for(int i=0;i<n;i++){F a=i?(p[2*i+1]-p[2*i-1])/(p[2*i]-p[2*i-2]):0,b=i<n-1?(p[2*i+3]-p[2*i+1])/(p[2*i+2]-p[2*i]):0;m[i]=!i?b:i==n-1?a:(a*b<=0?0:2*a*b/(a+b));}
 for(int k=0;k<N;k++){F x=X0+(X1-X0)*k/(N-1);int i=0;while(i<n-2&&x>p[2*i+2])i++;F h=p[2*i+2]-p[2*i],t=cl((x-p[2*i])/h,0,1),t2=t*t,t3=t2*t;o[k]=(2*t3-3*t2+1)*p[2*i+1]+(t3-2*t2+t)*h*m[i]+(-2*t3+3*t2)*p[2*i+3]+(t3-t2)*h*m[i+1];}}
static inline F look(const F*t,F x){F u=cl((x-X0)/(X1-X0)*(N-1),0,N-1.001f);int i=(int)u;return t[i]+(t[i+1]-t[i])*(u-i);}
static void init(void){
 static const F top[]={-2.46,.70,-2.40,.93,-2.30,1.025,-2.05,1.06,-1.6,1.055,-1.0,1.0,-.2,.965,.6,.955,1.05,.955,1.5,.925,1.95,.865,2.2,.805,2.36,.725,2.46,.60};
 static const F bot[]={-2.46,.42,-2.3,.30,-1.9,.21,-1.0,.18,1.0,.18,1.9,.18,2.25,.19,2.46,.24};
 static const F wid[]={-2.47,.30,-2.43,.55,-2.33,.74,-2.1,.85,-1.6,.915,-1.0,.92,0,.915,1.0,.92,1.6,.915,1.95,.865,2.2,.76,2.36,.60,2.44,.40,2.48,.12};
 static const F roof[]={-2.0,.80,-1.80,1.02,-1.5,1.18,-1.1,1.345,-.75,1.43,-.35,1.468,0,1.462,.3,1.415,.6,1.27,.9,1.09,1.15,.93,1.3,.80};
 static const F rw[]={-2.0,.60,-1.5,.72,-.9,.80,-.2,.825,.5,.81,1.0,.76,1.3,.70};
 curve(Ztop,top,14);curve(Zbot,bot,8);curve(Wid,wid,14);curve(Roof,roof,12);curve(Rw,rw,7);
 F h=2*(X1-X0)/(N-1);for(int i=1;i<N-1;i++){F a=(Wid[i+1]-Wid[i-1])/h,b=(Ztop[i+1]-Ztop[i-1])/h,c=(Zbot[i+1]-Zbot[i-1])/h;F m=fmaxf(fabsf(a),fmaxf(fabsf(b),fabsf(c)));Slo[i]=1/sqrtf(1+m*m);}Slo[0]=Slo[1];Slo[N-1]=Slo[N-2];}
#define AXF 1.42f
#define AXR -1.36f
#define WR .335f
static inline F p4(F a){a*=a;return a*a;}
static F body(V p){F ay=fabsf(p.y);
 F zt=look(Ztop,p.x),zb=look(Zbot,p.x),w=look(Wid,p.x);
 F zc=zb+(zt-zb)*.50f; F t=p.z>zc?(p.z-zc)/(zt-zc):(zc-p.z)/(zc-zb);
 // shoulder line, a hollow in the doors and a sill
 F mid=ss(-2.35f,-1.7f,p.x)*(1-ss(1.6f,2.2f,p.x));
 F zs=.80f-.035f*p.x; F cr=fabsf(p.z-zs); w+=mid*(.020f*fmaxf(0,1-cr/.07f)-.028f*expf(-(p.z-.52f)*(p.z-.52f)/.018f)+.014f*expf(-(p.z-.27f)*(p.z-.27f)/.004f));
 // fenders swell over the wheels
 F a=(p.x-AXF)/.52f,b=(p.x-AXR)/.55f; w+=.022f*(expf(-a*a)+expf(-b*b))*ss(.2f,.5f,p.z);
 F f=powf(ay/w,p.z>zc?3.0f:4.5f)+powf(fabsf(t),p.z>zc?4.2f:5.0f); f=powf(f,.27f)-1;
 F d=f*fminf(w,.5f*(zt-zb)+.06f)*.8f*look(Slo,p.x); d=fmaxf(d,fabsf(p.x)-2.465f);
 // front face: hollows for grille and lights are done by colour, edges by a small step
 return d;}
static F cabin(V p){F r=look(Roof,p.x),w=look(Rw,p.x);F t=(p.z-.80f)/fmaxf(.03f,r-.80f);F q=powf(fabsf(p.y)/(w*(1-.13f*cl(t,0,1))),3.2f)+powf(fmaxf(0,t),5.f);F d=(powf(q,.28f)-1)*fminf(.6f,.2f+.6f*fmaxf(0,r-.8f));return fmaxf(fmaxf(d,.74f-p.z),fmaxf(p.x-1.24f,-1.95f-p.x));}
static inline F cylY(V p,F cx,F r){F dx=p.x-cx,dz=p.z-WR;return sqrtf(dx*dx+dz*dz)-r;}
static F spin=0;
static F wheel(V p,F cx){F ay=fabsf(p.y)-.80f;F r=cylY(p,cx,0);F dr=r-WR,dy=fabsf(ay)-.105f;F tyre=fminf(fmaxf(dr,dy),0)+sqrtf(fmaxf(dr+.03f,0)*fmaxf(dr+.03f,0)+fmaxf(dy+.03f,0)*fmaxf(dy+.03f,0))-.03f;
 // open rim with ten spokes
 F hole=fmaxf(r-.245f,.045f-ay); tyre=fmaxf(tyre,-hole);
 F an=atan2f(p.z-WR,p.x-cx)+spin;F s=6.2831853f/5;F k=an-s*roundf(an/s);F off=fabsf(fabsf(r*sinf(k))-.030f-.10f*r)-(.016f+.02f*r);
 F spoke=fmaxf(fmaxf(off,r-.25f),fabsf(ay-.070f+.05f*(.25f-r))-.016f); if(r*cosf(k)<0)spoke=1;
 F hub=fmaxf(r-.058f,fabsf(ay-.065f)-.02f);F lip=sqrtf((r-.245f)*(r-.245f)+(ay-.095f)*(ay-.095f))-.012f;F disc=fmaxf(r-.17f,fabsf(ay-.0f)-.012f);
 return fminf(tyre,fminf(fminf(spoke,hub),fminf(lip,disc)));}
static F ell(V p,V c,V r){V q=v((p.x-c.x)/r.x,(fabsf(p.y)-c.y)/r.y,(p.z-c.z)/r.z);return (sqrtf(dot(q,q))-1)*fminf(r.x,fminf(r.y,r.z));}
static _Thread_local int id;
static F map(V p){ // distance to the car
 V q=v(fmaxf(fabsf(p.x)-2.5f,0),fmaxf(fabsf(p.y)-1.05f,0),fmaxf(fabsf(p.z-.74f)-.75f,0));F bb=sqrtf(dot(q,q));if(bb>.25f){id=0;return bb;}
 F b=body(p),c=cabin(p);F d=smin(b,c,.045f);id=1;
 F ay=fabsf(p.y);F ar=fminf(cylY(p,AXF,.385f),cylY(p,AXR,.385f));F cut=fmaxf(ar,.62f-ay);d=fmaxf(d,-cut);
 F u=fmaxf(fmaxf(fabsf(p.x)-1.9f,ay-.66f),fabsf(p.z-.42f)-.2f);if(u<d){d=u;id=2;}
 F w=fminf(wheel(p,AXF),wheel(p,AXR));if(w<d){d=w;id=3;}
 F m=ell(p,v(.80f,.985f,1.02f),v(.075f,.125f,.082f));if(p.x<.79f)m=fmaxf(m,.0f+(.775f-p.x));F st=ell(p,v(.82f,.88f,.965f),v(.04f,.10f,.02f));m=smin(m,st,.02f);if(m<d){d=m;id=4;}
 F h=fminf(ell(p,v(.10f,.915f,.835f),v(.10f,.03f,.017f)),ell(p,v(-.88f,.915f,.865f),v(.10f,.03f,.017f)));if(h<d){d=h;id=5;}
 return d;}
static V nrm(V p){F e=.0022f;F a=map(v(p.x+e,p.y-e,p.z-e)),b=map(v(p.x-e,p.y-e,p.z+e)),c=map(v(p.x-e,p.y+e,p.z-e)),d=map(v(p.x+e,p.y+e,p.z+e));return norm(v(a-b-c+d,-a-b+c+d,-a+b-c+d));}
static F march(V o,V d,F tm){F t=.004f;for(int i=0;i<190&&t<tm;i++){V p=add(o,mul(d,t));F h=map(p);if(h<.0006f*(1+t*.25f))return t;t+=fmaxf(h*.72f,.0008f);}return -1;}
static F ao(V p,V n){F a=0,s=1;for(int i=1;i<=4;i++){F h=.045f*i;F d=fminf(map(add(p,mul(n,h))),add(p,mul(n,h)).z);a+=(h-d)*s;s*=.72f;}return cl(1-3.2f*a,0,1);}
// studio: light strips above and at the side, moving
static F sweep=0,studio=1,lamp=0,rimk=1,tail=0;
static F box(F u,F a,F b,F s){return ss(a-s,a+s,u)*(1-ss(b-s,b+s,u));}
static V env(V o,V d){V c=v(.010f,.012f,.018f);c=add(c,mul(v(.05f,.065f,.10f),studio*powf(cl(1-fabsf(d.z),0,1),6)));
 if(d.z>.02f){F t=(3.0f-o.z)/d.z;F x=o.x+d.x*t,y=o.y+d.y*t;
  F l=box(y,-.42f,.42f,.05f)*box(x,-3.6f,3.6f,.15f)*studio*2.6f; c=add(c,mul(v(1,.99f,.97f),l));
  F l2=(box(y,2.2f,2.75f,.06f)+box(y,-2.75f,-2.2f,.06f))*box(x,-4.2f,4.2f,.2f)*studio*3.0f;c=add(c,mul(v(.86f,.93f,1.f),l2));
  F l3=box(x,sweep-.5f,sweep+.5f,.2f)*box(y,-5,5,.3f)*rimk*9;c=add(c,mul(v(.75f,.86f,1.f),l3));}
 if(d.y>.02f||d.y<-.02f){F t=((d.y>0?4.6f:-4.6f)-o.y)/d.y;F x=o.x+d.x*t,z=o.z+d.z*t;F l=box(z,1.15f,1.75f,.12f)*box(x,-4.5f,4.5f,.4f)*studio*1.5f;c=add(c,mul(v(.7f,.82f,1.f),l));}
 if(d.x>.02f){F t=(6.5f-o.x)/d.x;F y=o.y+d.y*t,z=o.z+d.z*t;c=add(c,mul(v(.9f,.95f,1.f),box(z,1.5f,2.1f,.15f)*box(y,-2.6f,2.6f,.3f)*studio*1.6f));}
 return c;}
static V paint={.050f,.058f,.075f};
static F line(F a,F w){return 1-ss(w*.5f,w*1.5f,fabsf(a));}
static V trace(V o,V d,int depth);
static V shade(V p,V d,int what,int depth){V n=nrm(p);map(p);F ay=fabsf(p.y);if(dot(n,d)>0)n=mul(n,-1);
 V al=paint;F kr=.05f,rough=0;V em=v(0,0,0);F glass=0;F metal=0;
 if(what==1){
  F r=look(Roof,p.x);F belt=.955f+.02f*ss(0,-1.6f,p.x);int up=p.z>belt&&cabin(p)<.012f;
  if(up){F side=fabsf(n.y);
   if(side>.62f){ // side windows
     F in=box(p.z,belt+.022f,r-.075f,.004f)*box(p.x,-1.42f+.55f*(p.z-.95f),.98f-1.10f*(p.z-.95f),.004f);
     F bp=box(p.x,-.33f+.05f*(p.z-.95f),-.25f+.05f*(p.z-.95f),.003f)*.0f; glass=in;
     F frame=box(p.z,belt+.004f,r-.058f,.004f)*box(p.x,-1.47f+.55f*(p.z-.95f),1.03f-1.10f*(p.z-.95f),.004f);
     if(frame>.5f&&in<.5f){al=v(.55f,.56f,.58f);metal=1;}
     if(in>.5f&&fabsf(p.x+.29f)<.045f){glass=0;al=v(.006f,.006f,.007f);kr=.05f;} (void)bp;
   } else if(p.x>.22f){glass=box(p.z,.965f,1.405f,.004f)*(ay<look(Rw,p.x)*.93f-.045f-.10f*(p.z-.95f));}
   else if(p.x<-1.02f){glass=box(p.z,1.075f,1.36f,.004f)*(ay<look(Rw,p.x)*.93f-.05f-.10f*(p.z-.95f));}
  } else {
   F mid=(p.x>-1.75f&&p.x<1.3f&&ay>.6f);
   F s=0; if(mid&&p.z>.27f){s=fmaxf(line(p.x-.93f+.10f*(p.z-.6f),.004f),line(p.x+.29f,.004f));F ra=sqrtf((p.x-AXR)*(p.x-AXR)+(p.z-WR)*(p.z-WR));s=fmaxf(s,p.z>.62f?line(p.x+1.22f-.25f*(p.z-.62f),.004f):line(ra-.44f,.004f)*(p.x>AXR));s=fmaxf(s,line(p.z-.285f,.004f)*(p.x>-1.0f&&p.x<.96f));}
   if(p.x>1.0f&&n.z>.3f)s=fmaxf(s,line(ay-(.74f-.10f*(p.x-1.0f)),.005f)); // bonnet
   if(p.x>2.0f&&p.z>.55f)s=fmaxf(s,line(p.z-(.728f),.005f)*(ay<.50f));
   al=mul(al,1-.93f*s);kr*=1-.8f*s;
   if(p.z<.262f&&p.x>-2.2f&&p.x<2.6f){al=v(.012f,.012f,.013f);kr=.02f;}
   if(p.x>1.75f){ // the face: wide lower intake, slim upper grille, swept lamps
    F gy=ay, z=p.z;
    F g1=(gy<.44f-.35f*fabsf(z-.655f))&&z>.615f&&z<.700f, g2=(gy<.62f-.55f*fabsf(z-.44f))&&z>.300f&&z<.560f;
    F e1=(gy<.465f-.35f*fabsf(z-.655f))&&z>.600f&&z<.714f, e2=(gy<.642f-.55f*fabsf(z-.44f))&&z>.286f&&z<.574f;
    if(e1||e2){al=v(.62f,.63f,.65f);metal=1;}
    if(g1||g2){metal=0;F bars=ss(.25f,.45f,fabsf(sinf(z*3.14159f/(g1?.026f:.036f))));al=mul(v(.05f,.05f,.055f),bars*.6f);kr=.03f*bars;}
    F lz=.715f+.15f*(gy-.50f); F hw=.040f+.030f*ss(.46f,.62f,gy); // lamp grows outwards
    F L=(gy>.475f&&p.x>1.86f&&fabsf(z-lz)<hw);
    if(L){glass=0;metal=0;kr=.10f;al=v(.035f,.038f,.045f);
      F u=(gy-.565f),w=z-lz+.002f;F q=sqrtf(u*u+w*w);F u2=(gy-.665f),q2=sqrtf(u2*u2+(w-.018f)*(w-.018f));
      F core=(1-ss(.026f,.034f,q))+(1-ss(.024f,.032f,q2));F ring=line(q-.038f,.004f)+line(q2-.036f,.004f);
      al=add(al,mul(v(.4f,.42f,.45f),cl(ring,0,1)*.6f));
      F drl=line(z-(lz-hw+.010f),.006f); em=mul(v(1.f,.98f,.93f),lamp*(core*16+.12f)+fminf(lamp*3,1)*drl*6);}
    F fx=(gy-.735f)/.055f,fz=(z-.37f)/.030f;if(p.x>1.9f&&fx*fx+fz*fz<1){al=v(.05f,.05f,.055f);kr=.1f;em=mul(v(1.f,.95f,.85f),lamp*1.2f);}
   }
   if(p.x<-2.05f){F z=p.z;F tz=.83f;F q1=fmaxf(fabsf(ay-.62f)/.105f,fabsf(z-tz)/.075f),q2=fmaxf(fabsf(ay-.38f)/.09f,fabsf(z-tz)/.075f);F q=fminf(q1,q2);
     if(q<1){al=v(.16f,.004f,.006f);kr=.08f;em=mul(v(1.f,.03f,.02f),tail*(1.5f+7*line(q-.72f,.09f)));}
     if(z<.40f){al=v(.02f,.02f,.022f);}
     if(ay<.27f&&z>.62f&&z<.76f){al=v(.02f,.02f,.022f);}}
  }
 } else if(what==2){al=v(.004f,.004f,.004f);kr=.0f;}
 else if(what==3){F cx=fabsf(p.x-AXF)<.5f?AXF:AXR;F r=cylY(p,cx,0);if(r>.262f){al=v(.012f,.012f,.013f);kr=.015f;F g=line(r-.30f,.003f);al=mul(al,1-.5f*g);}else if(fabsf(p.y)<.815f){al=v(.06f,.06f,.065f);kr=.05f;}else{al=v(.60f,.61f,.64f);metal=1;rough=1;}}
 else if(what==5){al=v(.6f,.61f,.63f);metal=1;}
 F fr=powf(1-cl(-dot(n,d),0,1),5);F a=ao(p,n);V refl=add(d,mul(n,-2*dot(n,d)));V rc=v(0,0,0);
 F R=metal?.8f:glass>.5f?.07f+.93f*fr:kr+(1-kr)*fr*.85f; if(what==2)R=0;
 if(R>.004f){V q=add(p,mul(n,.006f));rc=depth>0?trace(q,refl,depth-1):env(q,refl);if(rough)rc=add(mul(rc,.6f),v(.06f,.065f,.075f));}
 if(glass>.5f)al=v(.006f,.007f,.009f);
 // broad soft light for the paint underneath the clear coat
 F up=.5f+.5f*n.z;F key=powf(cl(n.z,0,1),1.5f)*studio*1.7f+cl(fabsf(n.y),0,1)*studio*.55f+cl(n.x,0,1)*studio*.6f+.05f*up+rimk*2.6f*expf(-(p.x-sweep)*(p.x-sweep)*2.2f)*cl(n.z*.8f+.3f,0,1);
 V dif=mul(al,key*a*1.6f);
 V flake=mul(paint,(what==1&&!metal&&glass<.5f)?powf(cl(dot(refl,norm(v(.2f,p.y>0?.35f:-.35f,1))),0,1),6)*studio*1.6f:0);
 V col=metal?mul(had(rc,al),1.15f*(.35f+.65f*a)):add(add(dif,mul(flake,a)),mul(rc,R*(.25f+.75f*a)));
 return add(col,em);}
static F hash(F x,F y){F s=sinf(x*127.1f+y*311.7f)*43758.547f;return s-floorf(s);}
static V floorc(V p,V d,int depth){ // wet dark floor
 F sh=1-.93f*(1-ss(1.7f,2.75f,fabsf(p.x)))*(1-ss(.55f,1.35f,fabsf(p.y)));
 F r2=p.x*p.x*.35f+p.y*p.y;V c=mul(v(.020f,.024f,.034f),sh*(studio*1.1f*expf(-r2*.10f)+.10f)+rimk*.5f*sh*expf(-(p.x-sweep)*(p.x-sweep)));
 // pools of light in front of the lamps
 if(lamp>0&&p.x>2.2f){for(int s=-1;s<=1;s+=2){F dx=p.x-2.35f,dy=p.y-s*.6f;F w=.22f+.20f*dx;c=add(c,mul(v(1.f,.95f,.85f),lamp*.55f*expf(-dy*dy/(w*w))*ss(0,1.2f,dx)*expf(-dx*.30f)));}}
 F fr=.10f+.55f*powf(1-cl(-d.z,0,1),4);
 if(depth>0){V n=norm(v((hash(p.x*91,p.y*83)-.5f)*.016f,(hash(p.x*71+3,p.y*97)-.5f)*.016f,1));V rd=add(d,mul(n,-2*dot(n,d)));if(rd.z<.004f)rd.z=.004f;V q=add(p,v(0,0,.004f));F t=march(q,rd,7);V rc;if(t>0){V h=add(q,mul(rd,t));map(h);rc=shade(h,rd,id?id:1,0);}else rc=mul(env(q,rd),.035f);c=add(c,mul(rc,fr));}
 return c;}
static V trace(V o,V d,int depth){
 F tf=d.z<-1e-4f?-o.z/d.z:1e9f;F t=march(o,d,fminf(tf,14));
 if(t>0){V p=add(o,mul(d,t));map(p);return shade(p,d,id?id:1,depth);}
 if(tf<40){V p=add(o,mul(d,tf));V c=floorc(p,d,depth);F fog=expf(-fmaxf(0,tf-5)*.13f);return add(mul(c,fog),mul(v(.010f,.012f,.018f),1-fog));}
 return depth>=2?v(.010f,.012f,.018f):env(o,d);}
static F ez(F t){t=cl(t,0,1);return t*t*t*(t*(6*t-15)+10);}
int main(int c,char**a){init();int f0=atoi(a[1]),f1=atoi(a[2]),st=atoi(a[3]),W=atoi(a[4]),H=atoi(a[5]),AA=atoi(a[6]);float*buf=malloc(W*H*12);
 for(int f=f0;f<f1;f+=st){F T=f/30.f; // 3.4 s
  sweep=mix(-4.2f,4.6f,ez(T/1.25f)); rimk=1-ss(1.05f,1.4f,T); studio=ss(.75f,1.75f,T);
  F bl=T-2.15f; lamp=bl<0?0:bl<.07f?.7f:bl<.15f?.1f:mix(.5f,1,ss(.15f,.4f,bl)); tail=.75f*ss(.12f,.3f,T);
  F k=ez(T/3.0f);F az=mix(2.45f,.50f,k),el=mix(.10f,.17f,k),R=mix(3.9f,4.9f,k);if(c>8){az=atof(a[8]);sweep=9;studio=1;rimk=0;R=5.0f;el=.15f;if(c>9)el=atof(a[9]);}
  V ta=v(mix(-.25f,.12f,k),0,mix(.70f,.62f,k));V o=add(ta,v(cosf(az)*cosf(el)*R,-sinf(az)*cosf(el)*R,sinf(el)*R));V fw=norm(sub(ta,o)),ri=norm(cross(fw,v(0,0,1))),up=cross(ri,fw);F fl=2.05f;
  #pragma omp parallel for schedule(dynamic,4)
  for(int y=0;y<H;y++){for(int x=0;x<W;x++){V s=v(0,0,0);for(int j=0;j<AA*AA;j++){F u=((x+(j%AA+.5f)/AA)-W*.5f)/(H*.5f),w=-((y+(j/AA+.5f)/AA)-H*.5f)/(H*.5f);V d=norm(add(add(mul(ri,u),mul(up,w)),mul(fw,fl)));V q=trace(o,d,2);s=add(s,v(fminf(q.x,30),fminf(q.y,30),fminf(q.z,30)));}F i=1.f/(AA*AA);float*b=buf+(y*W+x)*3;b[0]=s.z*i;b[1]=s.y*i;b[2]=s.x*i;}}
  char n[200];sprintf(n,"%s/%04d.raw",a[7],f);FILE*o2=fopen(n,"wb");fwrite(buf,12,W*H,o2);fclose(o2);}
}
