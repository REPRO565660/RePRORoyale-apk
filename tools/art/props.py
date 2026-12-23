"""Деревья, камни, мешки с песком. Координаты Unity, обход граней по часовой."""
import numpy as np, math
def nz(v): return v/np.maximum(np.linalg.norm(v,axis=-1,keepdims=True),1e-9)
class M:
    def __init__(s): s.v=[];s.n=[];s.uv=[];s.c=[];s.t=[];s.k=0
    def add(s,v,n,uv,c,t): s.v.append(np.asarray(v,float)); s.n.append(np.asarray(n,float)); s.uv.append(np.asarray(uv,float)); s.c.append(np.broadcast_to(np.asarray(c,float),(len(v),4)) if np.ndim(c)==1 else np.asarray(c,float)); s.t.append(np.asarray(t,int)+s.k); s.k+=len(v)
    def get(s):
        v,n,uv,c,t=[np.concatenate(x) for x in(s.v,s.n,s.uv,s.c,s.t)]; f=np.cross(v[t[:,1]]-v[t[:,0]],v[t[:,2]]-v[t[:,0]]); return dict(v=v,n=nz(n),uv=uv,c=c,t=t)
def tube(m,pts,rad,sides=8,vr=.5,u=2.,flex=None):
    pts=np.asarray(pts,float); L=np.r_[0,np.cumsum(np.linalg.norm(np.diff(pts,axis=0),axis=1))]; V=[];N=[];Uv=[];C=[]
    tg=nz(np.gradient(pts,axis=0)); ref=np.array([0,0,1.]) if abs(tg[0][2])<.9 else np.array([1.,0,0])
    for i,p in enumerate(pts):
        x=nz(np.cross(ref,tg[i])); y=np.cross(tg[i],x)
        for k in range(sides+1): a=2*math.pi*k/sides; d=x*math.cos(a)+y*math.sin(a); V.append(p+d*rad[i]); N.append(d); Uv.append((u*k/sides,L[i]*vr)); C.append((1,1,1,0 if flex is None else flex[i]))
    T=[]; q=sides+1
    for i in range(len(pts)-1):
        for k in range(sides): a,b,c_,d=i*q+k,i*q+k+1,(i+1)*q+k+1,(i+1)*q+k; T+=[(a,b,c_),(a,c_,d)]
    V=np.array(V); N=np.array(N); T=np.array(T); f=np.cross(V[T[:,1]]-V[T[:,0]],V[T[:,2]]-V[T[:,0]]); s=(f*N[T[:,0]]).sum(1).sum(); T=T if s>0 else T[:,::-1]; m.add(V,N,Uv,C,T)
def card(m,p,d,up,w,h,ctr,shade,flex,bend=.15):
    """Ветка с листвой: лёгкий изгиб, нормали "шаром" от центра кроны - мягкий свет."""
    d=nz(np.asarray(d,float)); s=nz(np.cross(up,d)); n0=np.cross(d,s); V=[];Uv=[]
    for j,t in enumerate((0,.5,1)):
        for k,u in enumerate((-.5,.5)): V.append(p+d*h*t+s*w*u-n0*bend*h*(t*t)*(1)); Uv.append((u+.5,t))
    V=np.array(V); n=nz(V-ctr)*.8+np.array([0,.45,0]); m.add(V,n,Uv,np.c_[np.full((6,3),shade),np.array([.2,.2,.6,.6,1,1])*flex],[(0,2,1),(1,2,3),(2,4,3),(3,4,5)])
def tree(seed,H=8.5,lod=0):
    r=np.random.default_rng(seed); w=M(); f=M(); n=9 if lod==0 else 4; y=np.linspace(0,H*.80,n); off=np.cumsum(r.normal(0,.10,(n,2))*(y[:,None]>0),0)*(.9 if lod==0 else .5); pts=np.c_[off[:,0],y,off[:,1]]; rad=.24*(1-y/H*.95)**.9; rad[0]*=1.45; tube(w,pts,rad,9 if lod==0 else 5,.35,2,y/H*.35)
    P=lambda t:np.array([np.interp(t*H,y,pts[:,i]) for i in range(3)]); ctr=np.array([0,H*.62,0]); nb=17 if lod==0 else 8
    for i in range(nb):
        t=.24+.55*i/(nb-1); a=i*2.399+r.normal(0,.3); L=H*(.36*math.sin(math.pi*min(1,(t-.12)/.86))**.7+.05)*r.uniform(.85,1.15); el=r.uniform(.25,.65)+t*.35; d=np.array([math.cos(a)*math.cos(el),math.sin(el),math.sin(a)*math.cos(el)]); b=P(t); e=b+d*L; mid=b+d*L*.5+np.array([0,.06*L,0])
        if lod==0: tube(w,[b,mid,e],[.075*(1-t*.6),.045,.012],5,.6,1,[t*.3,.4,.6])
        k=9 if lod==0 else 3
        for j in range(k):
            q=.30+.75*j/(k-1); p=b+(e-b)*q; dd=nz(d*.7+r.normal(0,.62,3)+np.array([0,.18,0])); s=(1.55 if lod==0 else 2.7)*r.uniform(.8,1.15); sh=np.clip(.50+.55*np.linalg.norm(p-ctr)/(H*.36),.5,1.12)*r.uniform(.88,1.1); card(f,p-dd*s*.2,dd,r.normal(0,1,3)+np.array([0,.4,0]),s,s,ctr,sh,.7)
    for j in range(16 if lod==0 else 6): p=P(.80)+r.normal(0,.55,3); dd=nz(r.normal(0,.7,3)+np.array([0,.9,0])); s=1.6 if lod==0 else 2.6; card(f,p,dd,r.normal(0,1,3),s,s,ctr,r.uniform(.95,1.15),.8)
    return w.get(),f.get()
def pine(seed,H=11.,lod=0):
    r=np.random.default_rng(seed); w=M(); f=M(); y=np.array([0,H*.33,H*.66,H*.98]); pts=np.c_[r.normal(0,.05,4),y,r.normal(0,.05,4)]; pts[0,[0,2]]=0; tube(w,pts,[.27,.18,.10,.02],8 if lod==0 else 5,.35,2,y/H*.3); rows=17 if lod==0 else 9
    for i in range(rows):
        t=.17+.79*i/(rows-1); L=H*.27*(1-t)**.8+.28; k=(7 if t<.7 else 5) if lod==0 else 4
        for j in range(k): a=j*2*math.pi/k+i*1.3+r.normal(0,.15); el=-.30+.65*t+r.normal(0,.07); d=np.array([math.cos(a)*math.cos(el),math.sin(el),math.sin(a)*math.cos(el)]); l=L*r.uniform(.85,1.12); sd=np.array([-math.sin(a),0,math.cos(a)]); [card(f,np.array([0,t*H+r.normal(0,.05),0]),d-np.array([0,.10,0])*(q!=0),np.array([0,1.,0])+sd*q,l*(.95 if lod==0 else 1.4),l,np.array([0,t*H-.6,0]),r.uniform(.72,1.1)*(.75+.35*t),.55,.16) for q in((.75,-.75) if lod==0 else (.5*(-1)**j,))]
    card(f,np.array([0,H*.86,0]),(0,1,0),(1,0,0),1.0,1.7,np.array([0,H*.8,0]),1.,.6,0); card(f,np.array([0,H*.86,0]),(0,1,0),(0,0,1),1.0,1.7,np.array([0,H*.8,0]),1.,.6,0); return w.get(),f.get()
def bush(seed):
    r=np.random.default_rng(seed); f=M(); ctr=np.array([0,.25,0])
    for i in range(22): a=r.uniform(0,6.28); el=r.uniform(.25,1.35); d=np.array([math.cos(a)*math.cos(el),math.sin(el),math.sin(a)*math.cos(el)]); s=r.uniform(.8,1.25); card(f,np.r_[r.normal(0,.16),0.,r.normal(0,.16)],d,r.normal(0,1,3),s,s,ctr,r.uniform(.7,1.1),.6)
    return f.get()
def grass(seed):
    r=np.random.default_rng(seed); f=M()
    for i in range(4): a=i*math.pi/4+r.normal(0,.2); s=np.array([math.cos(a),0,math.sin(a)]); p=np.r_[r.normal(0,.12),0,r.normal(0,.12)]; w=.75; h=.42*r.uniform(.8,1.2); V=[p-s*w/2,p+s*w/2,p-s*w/2+np.array([0,h,0]),p+s*w/2+np.array([0,h,0])]; f.add(V,[(0,1,0)]*4,[(0,0),(1,0),(0,1),(1,1)],[(.55,.55,.55,0)]*2+[(1.05,1.05,1.05,1)]*2,[(0,2,1),(1,2,3)])
    return f.get()
def ico(sub):
    t=(1+5**.5)/2; v=[(-1,t,0),(1,t,0),(-1,-t,0),(1,-t,0),(0,-1,t),(0,1,t),(0,-1,-t),(0,1,-t),(t,0,-1),(t,0,1),(-t,0,-1),(-t,0,1)]; f=[(0,11,5),(0,5,1),(0,1,7),(0,7,10),(0,10,11),(1,5,9),(5,11,4),(11,10,2),(10,7,6),(7,1,8),(3,9,4),(3,4,2),(3,2,6),(3,6,8),(3,8,9),(4,9,5),(2,4,11),(6,2,10),(8,6,7),(9,8,1)]; v=[np.array(x)/np.linalg.norm(x) for x in v]
    for _ in range(sub):
        c={}; g=[]
        def mid(a,b):
            k=(min(a,b),max(a,b))
            if k not in c: c[k]=len(v); q=v[a]+v[b]; v.append(q/np.linalg.norm(q))
            return c[k]
        for a,b,d in f: x,y,z=mid(a,b),mid(b,d),mid(d,a); g+=[(a,x,z),(b,y,x),(d,z,y),(x,y,z)]
        f=g
    return np.array(v),np.array(f)
def boxuv(v,n,s): a=np.abs(n).argmax(1); return np.where((a==0)[:,None],v[:,[2,1]],np.where((a==1)[:,None],v[:,[0,2]],v[:,[0,1]]))*s
def rock(seed,sub=3):
    r=np.random.default_rng(seed); v,f=ico(sub); d=np.ones(len(v))
    for _ in range(12): n=nz(r.normal(0,1,3)); o=r.uniform(.62,.95); q=v@n; d=np.minimum(d,np.where(q>1e-3,o/np.maximum(q,1e-3),9))
    p=v*d[:,None]*np.array([.62,.58,.62]); p+=v*(sum(np.sin(v@r.normal(0,1,3)*k+r.uniform(0,6))/k for k in(4,7,11,17))*.045)[:,None]; mn=p.min(0); mx=p.max(0); p=(p-mn)/(mx-mn); p=p-np.array([.5,.10,.5]); fl=f if np.einsum('ij,ij->i',np.cross(p[f[:,1]]-p[f[:,0]],p[f[:,2]]-p[f[:,0]]),p[f].mean(1)-np.array([0,.4,0])).sum()>0 else f[:,::-1]
    m=M(); q=p[fl].reshape(-1,3); fn=np.cross(p[fl[:,1]]-p[fl[:,0]],p[fl[:,2]]-p[fl[:,0]]); vn=np.zeros_like(p); [np.add.at(vn,fl[:,i],fn) for i in range(3)]; vn=nz(vn); N=nz(vn[fl].reshape(-1,3)*.7+np.repeat(nz(fn),3,0)*.3); fa=np.repeat(nz(fn),3,0); ao=np.clip(.55+q[:,1]*.7,.45,1.); m.add(q,N,boxuv(q,fa,.8),np.c_[ao,ao,ao,np.zeros(len(q))],np.arange(len(q)).reshape(-1,3)); return m.get()   # единичный куб, масштаб задаёт игра
def sandbags(seed,rows=4,cols=3):
    """Укладка мешков в единичном кубе (ширина X, высота Y, толщина Z)."""
    r=np.random.default_rng(seed); m=M(); bv,bf=ico(1); se=lambda x,e:np.sign(x)*np.abs(x)**e
    for y in range(rows):
        n=cols+(y%2)*0; sh=(.5 if y%2 else 0)/n
        for z in range(2):
            for x in range(n+(1 if y%2 else 0)):
                x0=(x+.5)/n-sh; w=1/n
                if y%2 and x in(0,n): w=.5/n; x0=.25/n if x==0 else 1-.25/n
                s=np.array([w*.56,1/rows*.60,.29]); p=se(bv,.62)*s; p[:,1]-=.10*s[1]*np.cos(bv[:,0]*2.)*1.; a=r.normal(0,.05); R=np.array([[math.cos(a),0,math.sin(a)],[0,1,0],[-math.sin(a),0,math.cos(a)]]); p=p@R+np.array([x0-.5,(y+.5)/rows,-.24+.48*z])+r.normal(0,.008,3); fn=np.cross(p[bf[:,1]]-p[bf[:,0]],p[bf[:,2]]-p[bf[:,0]]); c=p.mean(0); f=bf if ((p[bf].mean(1)-c)*fn).sum()>0 else bf[:,::-1]; fn=np.cross(p[f[:,1]]-p[f[:,0]],p[f[:,2]]-p[f[:,0]]); vn=np.zeros_like(p); [np.add.at(vn,f[:,i],fn) for i in range(3)]; vn=nz(vn); t=r.uniform(.72,1.05); ao=t*np.clip(.62+.5*np.abs((p-c)[:,1]/s[1]*.0+(np.abs((p-c)[:,2])/s[2])),.5,1.); m.add(p,vn,np.c_[p[:,0]+p[:,2]*.7,p[:,1]+p[:,2]*.3]*2.2+r.random(2),np.c_[ao,ao,ao,np.zeros(len(p))],f)
    return m.get()
def all_props():
    o={}
    for i in range(2): o[f'tree{i}_w'],o[f'tree{i}_f']=tree(11+i,8.2+i*1.2); o[f'tree{i}_w1'],o[f'tree{i}_f1']=tree(11+i,8.2+i*1.2,1); o[f'pine{i}_w'],o[f'pine{i}_f']=pine(21+i,10.5+i*2.); o[f'pine{i}_w1'],o[f'pine{i}_f1']=pine(21+i,10.5+i*2.,1)
    o['bush']=bush(31); o['grass']=grass(41)
    for i in range(3): o[f'rock{i}']=rock(51+i)
    o['sandbags']=sandbags(61); return o
if __name__=='__main__':
    for k,v in all_props().items(): print(k,len(v['v']),len(v['t']))
