"""Анимации бойца: расчёт поз по фазе шага и обратной кинематике. Координаты Unity: X вправо, Y вверх, Z вперёд."""
import numpy as np, math
S=np.load('out/skel.npz',allow_pickle=True); NAMES=[str(x) for x in S['names']]; PAR=S['parent']; SOLE=float(S['sole'])
U=lambda p:np.stack([-p[...,0],p[...,2]-SOLE,-p[...,1]],-1)
HEAD=U(S['head']); TAIL=U(S['tail']); EYE=U(S['eye']); I={n:i for i,n in enumerate(NAMES)}
NB=len(NAMES); WPN=NB   # последняя "кость" - оружие, дочерняя к правой кисти
def nz(v): return v/max(np.linalg.norm(v),1e-9)
def frame(f,u):   # столбцы: x,y,z ; z=f, y близко к u
    z=nz(f); x=nz(np.cross(u,z)); return np.stack([x,np.cross(z,x),z],1)
def rot(ax,deg):
    a=nz(np.array(ax,float)); t=math.radians(deg); K=np.array([[0,-a[2],a[1]],[a[2],0,-a[0]],[-a[1],a[0],0]]); return np.eye(3)+math.sin(t)*K+(1-math.cos(t))*K@K
X,Y,Z=np.eye(3)
def euler(p=0,y=0,r=0): return rot(Y,y)@rot(X,p)@rot(Z,r)      # p>0 - наклон вперёд, y>0 - поворот вправо, r>0 - крен влево
class Pose:
    def __init__(s): s.R=[np.eye(3) for _ in range(NB)]; s.hip=HEAD[0].copy(); s.w=(np.zeros(3),np.eye(3))
    def pos(s,i):
        if i==0: return s.hip
        p=PAR[i]; return s.pos(p)+s.R[p]@(HEAD[i]-HEAD[p])
    def end(s,i): return s.pos(i)+s.R[i]@(TAIL[i]-HEAD[i])
def twobone(ps,a,b,c,tgt,pole,rest_pole):
    """a - верхняя кость, b - нижняя, c - конец (кисть/стопа)."""
    A,B,C=I[a],I[b],I[c]; p0=ps.pos(A); l1=np.linalg.norm(HEAD[B]-HEAD[A]); l2=np.linalg.norm(HEAD[C]-HEAD[B])
    d=tgt-p0; D=np.linalg.norm(d); D=min(max(D,abs(l1-l2)+.02),(l1+l2)*.998); d=nz(d); po=nz(pole-d*np.dot(pole,d))
    ca=(l1*l1+D*D-l2*l2)/(2*l1*D); k=p0+d*l1*ca+po*l1*math.sqrt(max(0,1-ca*ca)); e=p0+d*D
    def fr(v,pl): return frame(v,pl)
    r0=HEAD[B]-HEAD[A]; r1=HEAD[C]-HEAD[B]; hn=nz(np.cross(d,po)); h0=nz(np.cross(nz(HEAD[C]-HEAD[A]),nz(rest_pole)))
    ps.R[A]=frame(k-p0,hn)@frame(r0,h0).T; ps.R[B]=frame(e-k,hn)@frame(r1,h0).T
def spine(ps,p=0,y=0,r=0,cp=0,cy=0,cr=0,hd=(0,0,0)):
    ps.R[I['Spine']]=euler(p,y,r); ps.R[I['Chest']]=euler(p+cp,y+cy,r+cr); ps.R[I['Neck']]=euler(hd[0]*.6+(p+cp)*.3,hd[1]*.6+(y+cy)*.3,hd[2]*.5); ps.R[I['Head']]=euler(*hd)
KNEE0=Z*1.0; ELB0={'L':nz(np.array([-.0,-.35,-1.])),'R':nz(np.array([.0,-.35,-1.]))}
ANK=HEAD[I['Foot.L']][1]; HW=abs(HEAD[I['Thigh.L']][0])
def leg(ps,s,ankle,pitch,yaw=0,out=.0):
    sx=1 if s=='R' else -1
    twobone(ps,'Thigh.'+s,'Shin.'+s,'Foot.'+s,ankle,rot(Y,yaw)@nz(Z+X*sx*(.10+out)),KNEE0)
    ps.R[I['Foot.'+s]]=euler(pitch,yaw); ps.R[I['Toe.'+s]]=euler(min(pitch,0) if pitch<0 else pitch*.25,yaw)
# --- кисти: локальный базис кисти в позе покоя (пальцы, ладонь)
def handrest(s):
    w=HEAD[I['Hand.'+s]]; f=nz(TAIL[I['Hand.'+s]]-w); th=HEAD[I['Thumb1.'+s]]-w; idx=HEAD[I['Index1.'+s]]-w
    side=nz(idx-f*np.dot(idx,f)); palm=np.cross(f,side) if s=='R' else np.cross(side,f)     # ладонь
    if np.dot(palm,th)<0 and abs(np.dot(palm,th))>.008: palm=-palm
    return f,palm
HR={s:handrest(s) for s in 'LR'}
def hand(ps,s,wrist,fing,palm,curl=(60,70),thumb=(10,20),trig=None,pole=None):
    twobone(ps,'Arm.'+s,'Fore.'+s,'Hand.'+s,wrist,pole,ELB0[s])
    f0,p0=HR[s]; R=frame(fing,palm)@frame(f0,p0).T; ps.R[I['Hand.'+s]]=R
    ax=np.cross(fing,palm)   # ось сгиба: пальцы к ладони
    for n in('Mid','Index'):
        c=curl if n=='Mid' or trig is None else trig
        ps.R[I[f'{n}1.{s}']]=rot(ax,c[0])@R; ps.R[I[f'{n}2.{s}']]=rot(ax,c[0]+c[1])@R
    ps.R[I['Thumb1.'+s]]=rot(ax,thumb[0])@R; ps.R[I['Thumb2.'+s]]=rot(ax,thumb[0]+thumb[1])@R
def shoulders(ps,l=(0,0,0),r=(0,0,0)):
    c=ps.R[I['Chest']]; ps.R[I['Clav.L']]=c@euler(*l); ps.R[I['Clav.R']]=c@euler(*r)
# --- хваты. Начало координат оружия - рукоятка у перепонки большого пальца, ствол по +Z
def hold(ps,wp,wr,left=(0,.012,.30),kind='rifle',lh=None):
    """wp, wr - положение и поворот оружия в пространстве персонажа."""
    ps.w=(wp,wr); f=wr@nz(np.array([-.12,-.42,.80])); pl=wr@nz(np.array([-1,-.05,-.1]))
    pole=nz(np.array([.55,-1.,-.25])) if kind=='rifle' else nz(np.array([.5,-1.,-.1]))
    hand(ps,'R',wp+wr@np.array([.030,-.018,-.070]),f,pl,(62,60),(25,25),(22,30),pole)
    if lh is not None: hand(ps,'L',*lh); return
    if kind=='rifle':
        L=np.array(left); hand(ps,'L',wp+wr@(L+np.array([-.045,-.050,-.075])),wr@nz(np.array([.42,.20,.80])),wr@nz(np.array([.45,.85,-.2])),(48,55),(5,10),None,nz(np.array([-.55,-1.,.05])))
    else:
        hand(ps,'L',wp+wr@np.array([-.050,-.050,-.055]),wr@nz(np.array([.50,-.15,.80])),wr@nz(np.array([.80,.10,-.45])),(55,60),(10,20),None,nz(np.array([-.6,-1.,0])))
def upper(ps,kind,t=0,ref=None):
    """Верх тела считается относительно груди: оружие двигается вместе с ней."""
    c=ps.pos(I['Chest']); R=ps.R[I['Chest']]@(ref.T if ref is not None else np.eye(3)); ch0=CH0
    def W(p,e): return c+R@(np.array(p)-ch0), R@euler(*e)
    br=math.sin(t*2*math.pi)*.004
    if kind=='aim': shoulders(ps,(0,14,-3),(0,-8,-5)); hold(ps,*W((.075,1.565+br,.235),(0,0,0)))
    elif kind=='ready': shoulders(ps,(0,12,0),(0,-6,-2)); hold(ps,*W((.095,1.335+br,.225),(20,-9,6)))
    elif kind=='sprint': shoulders(ps,(0,10,0),(0,-4,0)); hold(ps,*W((.155,1.215+br,.215),(34,-48,14)))
    elif kind=='pistol': shoulders(ps,(0,16,-2),(0,-16,-3)); hold(ps,*W((.03,1.60+br,.47),(0,0,0)),kind='pistol')
    elif kind=='pistol_ready': shoulders(ps,(0,14,0),(0,-14,0)); hold(ps,*W((.04,1.27+br,.36),(38,-6,0)),kind='pistol')
BL=12.   # поворот корпуса к правому плечу при стрельбе
CH0=None
def base(ps,hip_drop=0): ps.hip=HEAD[0]+np.array([0,-hip_drop,0])
_p=Pose(); CH0=_p.pos(I['Chest']).copy()

def cr(keys,p):   # периодический сплайн по ключам (фаза, значения...)
    k=np.array(keys,float); n=len(k); ph=k[:,0]; i=np.searchsorted(ph,p,'right')-1; g=lambda j:k[j%n]+np.r_[1.*(j//n),np.zeros(k.shape[1]-1)]
    a,b,c,d=g(i-1),g(i),g(i+1),g(i+2); h=c[0]-b[0]; u=(p-b[0])/h
    m1=(c[1:]-a[1:])/(c[0]-a[0])*h; m2=(d[1:]-b[1:])/(d[0]-b[0])*h
    return (2*u**3-3*u*u+1)*b[1:]+(u**3-2*u*u+u)*m1+(-2*u**3+3*u*u)*c[1:]+(u**3-u*u)*m2
# стопа: фаза, вперёд, высота щиколотки над опорой, наклон стопы (носок вниз +)
JOG=[(0,.34,.02,-10),(.10,.10,.0,0),(.22,-.24,.02,14),(.34,-.52,.15,52),(.46,-.56,.38,88),(.60,-.20,.44,72),(.74,.24,.34,26),(.88,.47,.16,-8)]
WALK=[(0,.36,.02,-18),(.10,.22,0,0),(.35,-.10,0,0),(.52,-.34,.04,22),(.62,-.44,.13,48),(.74,-.14,.15,34),(.86,.22,.08,0),(.94,.38,.055,-16)]
CROUCH=[(0,.30,.01,-10),(.12,.17,0,0),(.38,-.12,0,0),(.55,-.32,.05,26),(.66,-.32,.16,42),(.80,.04,.18,16),(.92,.28,.07,-10)]
def gait(kind,p,dirn=(0,1),up='ready'):
    ps=Pose(); d=np.array([dirn[0],0,dirn[1]],float); fwd=dirn[1]; lat=dirn[0]
    K,drop,bob,yaw,lean,stw=dict(jog=(JOG,.075,.032,10,11,.085),walk=(WALK,.030,.017,6,4,.095),crouch=(CROUCH,.33,.014,7,24,.13))[kind]
    ph2=2*math.pi*p
    # таз: ниже всего сразу после касания стопы
    b=-bob*math.cos(2*(ph2-2*math.pi*.10)); sway=math.sin(ph2-.6)*(.018 if kind!='jog' else .010)
    ps.hip=HEAD[0]+np.array([sway,-drop+b,-.02*fwd*0])
    hy=yaw*math.cos(ph2)*(1 if fwd>=0 else -1)*abs(fwd); hr=(3.5 if kind=='jog' else 4)*math.sin(ph2+.2)
    ln=lean*(fwd if fwd>0 else fwd*.25) if kind!='crouch' else lean
    ll=-lean*.45*lat if kind!='crouch' else -5*lat
    tw=lat*(-0)      # корпус всегда смотрит вперёд
    ps.R[0]=euler(ln*.45,-hy+lat*18*(1 if fwd>=0 else -1),ll*.6-hr*.6)
    y0=BL
    spine(ps,ln*.75,hy*.35+lat*8+y0*.4,ll-hr*.0,cp=ln*.25,cy=hy*.45+y0*.6-lat*8,hd=(2 if kind!='crouch' else 4,0,ll*.2))
    for s,o in(('R',0.),('L',.5)):
        q=(p+o)%1; f,h,pt=cr(K,q); sx=1 if s=='R' else -1; amp=1 if fwd>0 else .72; sc=(1. if abs(lat)<.1 else .62)
        a=d*f*amp*sc; ank=np.array([sx*stw,ANK+max(h,0)*(1 if fwd>0 and abs(lat)<.1 else .55),-.03])+a
        if fwd<0: pt=-pt*.35 if h<.05 else pt*.45
        elif abs(lat)>.6: pt*=.35
        ey=sx*7+lat*22*(1 if fwd>=0 else -1)
        if pt>0: ank=ank+np.array([0,.085*math.sin(math.radians(min(pt,60)))*(1 if h<.16 else .5)*0,0])
        leg(ps,s,ank,pt,ey,.05 if kind!='crouch' else .10)
    upper(ps,up,p,euler(0,y0))
    return ps
def stand(p,crouch=False,up='ready'):
    ps=Pose(); br=math.sin(2*math.pi*p); 
    if crouch: ps.hip=HEAD[0]+np.array([.0,-.36+br*.003,-.04]); ps.R[0]=euler(12,14); spine(ps,18,BL*.5,0,cp=4,cy=BL*.5,hd=(3,0,0)); leg(ps,'L',np.array([-.12,ANK,.24]),0,-4,.25); leg(ps,'R',np.array([.16,ANK+.075,-.26]),38,26,.35)
    else: ps.hip=HEAD[0]+np.array([.008*br,-.045+br*.004,-.0]); ps.R[0]=euler(3,16); spine(ps,5,BL*.5,0,cp=2+br*.6,cy=BL*.5,hd=(1,0,0)); leg(ps,'L',np.array([-.13,ANK,.15]),0,-6,.08); leg(ps,'R',np.array([.15,ANK,-.15]),0,30,.15)
    upper(ps,up,p,ps.R[I['Chest']].copy() if up in('aim','pistol') else euler(0,BL)); return ps
def air(p,up='ready'):
    ps=Pose(); ps.R[0]=euler(6,8); spine(ps,10,BL*.5,0,cp=4,cy=BL*.5,hd=(4,0,0)); leg(ps,'L',np.array([-.11,ANK+.26,.16]),14,-4,.1); leg(ps,'R',np.array([.12,ANK+.12,-.20]),42,8,.1); upper(ps,up,p,euler(0,BL)); return ps
# --- перезарядка: левая рука к подсумку и обратно (только верх тела)
def ease(x): x=min(max(x,0),1); return x*x*(3-2*x)
def path(keys,t):
    for (a,A),(b,B) in zip(keys,keys[1:]):
        if t<=b: u=ease((t-a)/(b-a)); return np.array(A)*(1-u)+np.array(B)*u
    return np.array(keys[-1][1],float)
def reload(t,kind='rifle'):
    ps=stand(0); ref=euler(0,BL); c=ps.pos(I['Chest']); R=ps.R[I['Chest']]@ref.T
    if kind=='rifle':
        wo=path([(0,(.095,1.335,.225,20,-9,6)),(.14,(.10,1.36,.21,-14,-6,-22)),(.80,(.10,1.36,.21,-14,-6,-20)),(.90,(.095,1.35,.22,6,-8,4)),(1,(.095,1.335,.225,20,-9,6))],t); mag=np.array([0,-.10,.085]); grip=np.array([-.045,-.038,.225])
    else:
        wo=path([(0,(.04,1.27,.36,38,-6,0)),(.14,(.07,1.36,.32,-18,-10,-25)),(.80,(.07,1.36,.32,-18,-10,-25)),(1,(.04,1.27,.36,38,-6,0))],t); mag=np.array([0,-.12,.01]); grip=np.array([-.05,-.05,-.055])
    wp=c+R@(wo[:3]-CH0); wr=R@euler(*wo[3:]); pouch=c+R@(np.array([-.075,1.10,.22])-CH0)
    g=wp+wr@grip; m=wp+wr@(mag+np.array([-.05,-.05,-.03])); dn=m-Y*.10+Z*-.02
    k=path([(0,g),(.16,m),(.26,m),(.36,dn),(.48,pouch),(.55,pouch),(.68,dn),(.78,m),(.84,m),(1,g)],t)
    fg=path([(0,(.42,.20,.80)),(.16,(.55,.55,.50)),(.40,(.5,-.3,.5)),(.55,(.6,-.45,.4)),(.68,(.55,.45,.5)),(.84,(.55,.6,.5)),(1,(.42,.20,.80))],t); pm=path([(0,(.45,.85,-.2)),(.16,(.80,.3,.35)),(.48,(.4,.2,-.8)),(.55,(.4,.2,-.8)),(.70,(.8,.3,.3)),(.84,(.8,.3,.3)),(1,(.45,.85,-.2))],t)
    shoulders(ps,(0,12,0),(0,-6,-2)); hold(ps,wp,wr,kind=kind,lh=(k,wr@nz(fg),wr@nz(pm),(46,52),(8,14),None,nz(np.array([-.6,-1.,-.1]))))
    dn_=math.sin(math.pi*min(t/.9,1)); ps.R[I['Head']]=euler(10*dn_,-6*dn_,0); ps.R[I['Neck']]=euler(6*dn_,-3*dn_,0); return ps
# --- гибель: колени подгибаются, корпус падает
def death(t,back=True):
    ps=stand(0); f=ease(t/.62); g=min(t/.62,1)**2; s=-1 if back else 1
    drop=path([(0,(0,)),(.30,(.36,)),(.62,(.80,)),(.70,(.775,)),(.80,(.80,)),(1,(.80,))],t)[0]
    tilt=path([(0,(0,)),(.12,(10,)),(.30,(30,)),(.62,(84,)),(.70,(80,)),(.80,(86,)),(1,(86,))],t)[0]*s
    ps.hip=HEAD[0]+np.array([.05*f,-.045-drop,s*(.10*f+.22*g)]); ps.R[0]=euler(tilt,16+18*f,8*f)
    sp=euler(tilt*1.02+(-10*math.sin(math.pi*min(t/.5,1))*s),14+16*f,6*f); ps.R[I['Spine']]=sp; ps.R[I['Chest']]=euler(tilt*1.03,12+14*f,-4*f)
    lag=path([(0,(0,)),(.3,(-18,)),(.62,(-14,)),(.72,(10,)),(1,(3,))],t)[0]*s
    ps.R[I['Neck']]=euler(tilt+lag*.5,8+14*f,0); ps.R[I['Head']]=euler(tilt+lag,4+26*f,8*f)
    H=ps.hip
    if back:
        leg(ps,'L',np.array([-.17,ANK+.02*f,.15+.22*g]),0-18*f,-10-14*f,.3); leg(ps,'R',np.array([.24,ANK+.01,-.15+.72*f]),-30*f,24+18*f,.5*f)
    else:
        leg(ps,'L',np.array([-.15,ANK+.03*f,.10-.60*f]),70*f,-12,.2); leg(ps,'R',np.array([.20,ANK+.03*f,-.15-.42*f]),75*f,18,.35)
    # руки отпускают оружие и раскидываются
    c=ps.R[I['Chest']]; ps.R[I['Clav.L']]=c.copy(); ps.R[I['Clav.R']]=c.copy(); q=stand(0)
    for s_ in 'LR':
        sx=1 if s_=='R' else -1; w0=q.pos(I['Hand.'+s_]); sh=ps.pos(I['Arm.'+s_])
        fl=np.array([sh[0]+sx*(.34 if s_=='L' else .30),max(.07,sh[1]-.10*(1-f)-.02),sh[2]+(.22 if s_=='L' else -.22)*(1 if back else -1)]); fl[1]=max(.06,fl[1]*(1-g)+.06*g); u=ease(t/.55); w=w0*(1-u)+fl*u; w[1]=max(w[1],.06)
        fing=nz(np.array([sx*.8,-.25*(1-g),.45*(1 if s_=='L' else -1)*(1 if back else -1)])); palm=np.array([0,1. if back else -1.,0]) ; palm=nz(palm*u+nz(np.array([-sx*1.,0,0.1]))*(1-u))
        hand(ps,s_,w,fing,palm,(28,30),(10,10),None,nz(np.array([sx*.6,-.2 if not back else -.5,-.6*s])))
    wp0,wr0=q.w; gp=np.array([.42,.045,.10*s]); fy=max(1-(t/.42)**2,0); ps.w=(np.array([wp0[0]+(gp[0]-wp0[0])*u,max(.045,wp0[1]*fy+.045*(1-fy)),wp0[2]+(gp[2]-wp0[2]+.2)*u]),rot(Y,-60*u)@rot(Z,-88*u)@wr0 if u<1 else rot(Y,-60)@rot(Z,-88))
    # не проваливаться под землю
    lo=min(ps.pos(i)[1] for i in range(NB)); 
    if lo<.075 and t>.3: ps.hip[1]+=(.075-lo)*.6
    return ps
D2=.7071
CLIPS={}
def add(n,fn,T,N,loop=1): CLIPS[n]=dict(T=T,loop=loop,poses=[fn(i/N if loop else i/(N-1)) for i in range(N)])
def all_clips():
    add('idle',lambda p:stand(p),3.0,24); add('crouch_idle',lambda p:stand(p,True),3.0,24); add('air',lambda p:air(p),1.0,2)
    for n,d in(('f',(0,1)),('b',(0,-1)),('l',(-1,0)),('r',(1,0))):
        add('jog_'+n,lambda p,d=d:gait('jog',p,d),.64,20); add('walk_'+n,lambda p,d=d:gait('walk',p,d),1.0,24); add('crouch_'+n,lambda p,d=d:gait('crouch',p,d),.80,20)
    for k in('ready','aim','sprint','pistol','pistol_ready'): add('up_'+k,lambda p,k=k:stand(p,up=k),3.0,12)
    add('reload_rifle',lambda t:reload(t),2.0,40,0); add('reload_pistol',lambda t:reload(t,'pistol'),1.6,36,0)
    add('death_back',lambda t:death(t),1.5,38,0); add('death_front',lambda t:death(t,False),1.5,38,0)
    return CLIPS
def skin(ps,co,bi,bw):
    P=np.array([ps.pos(i) for i in range(NB)]); R=np.array(ps.R); v=np.zeros_like(co)
    for k in range(4): v+=bw[:,k:k+1]*(np.einsum('nij,nj->ni',R[bi[:,k]],co-HEAD[bi[:,k]])+P[bi[:,k]])
    return v
