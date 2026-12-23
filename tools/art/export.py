"""Упаковка моделей, анимаций и картинок в папку Resources игры."""
import sys, os, json, struct, numpy as np, shutil
sys.path.insert(0,'.'); import anim; from anim import *; import props
from PIL import Image
D=os.path.abspath('../../Assets/_Project/Resources/Art')+'/'; S='out/'
for d in('','Tex','Audio','Ui'): os.makedirs(D+d,exist_ok=True)
class W:
    def __init__(s): s.b=bytearray()
    def i(s,*v): s.b+=struct.pack('<%di'%len(v),*v)
    def f(s,*v): s.b+=struct.pack('<%df'%len(v),*v)
    def s_(s,t): e=t.encode(); s.b+=bytes([len(e)])+e          # как BinaryReader.ReadString
    def a(s,x,t): s.b+=np.ascontiguousarray(x,dtype=t).tobytes()
    def mesh(s,name,v,n,uv,t,tan=None,col=None,bi=None,bw=None):
        s.s_(name); s.i(len(v),len(t),(tan is not None)|(col is not None)<<1|(bi is not None)<<2); s.a(v,'<f4'); s.a(n,'<f4'); s.a(uv,'<f4')
        if tan is not None: s.a(tan,'<f4')
        if col is not None: s.a(np.clip(col*200,0,255),'u1')     # 200 = яркость 1
        if bi is not None: s.a(bi,'u1'); s.a(bw,'<f4')
        s.a(t,'<u2' if len(v)<65000 else None)
        if len(t)%2: s.b+=b'\0\0'
    def save(s,p): open(p,'wb').write(s.b); print(os.path.basename(p),len(s.b)//1024,'КБ')
def ub(v): return np.stack([-v[...,0],v[...,2],-v[...,1]],-1)
def load(p): d=dict(np.load(p)); return d
# ---------- боец ----------
w=W(); w.i(0x314b5052,NB)
for i,n in enumerate(NAMES): w.s_(n); w.i(int(PAR[i])); w.f(*HEAD[i])
w.f(*EYE); L=[('lod%d'%k,load(S+f'lod{k}.npz')) for k in(0,1,2)]
arm={i for i,n in enumerate(NAMES) if n.split('.')[0] in('Arm','Fore','Hand') or n[:4] in('Thum','Inde','Mid1','Mid2')}
d=L[0][1]; dom=d['bi'][np.arange(len(d['bi'])),d['bw'].argmax(1)]; ok=np.isin(dom,list(arm))&np.isin(d['part'],(1,2)); t=d['tri'][ok[d['tri']].all(1)]; u,inv=np.unique(t,return_inverse=True); a={k:d[k][u] for k in('co','n','t','bs','uv','bi','bw')}; a['tri']=inv.reshape(-1,3); L.append(('arms',a))
w.i(len(L))
for n,d in L: w.mesh(n,U(d['co']),ub(d['n']),d['uv'],d['tri'][:,::-1],np.c_[ub(d['t']),-d['bs']],None,d['bi'],d['bw']); print(n,len(d['co']),len(d['tri']))
def quat(R):
    m=R; t=np.trace(m)
    if t>0: s=2*math.sqrt(t+1); q=((m[2,1]-m[1,2])/s,(m[0,2]-m[2,0])/s,(m[1,0]-m[0,1])/s,s/4)
    else:
        i=int(np.argmax(np.diag(m))); j,k=(i+1)%3,(i+2)%3; s=2*math.sqrt(max(1e-12,1+m[i,i]-m[j,j]-m[k,k])); q=[0]*4; q[i]=s/4; q[j]=(m[j,i]+m[i,j])/s; q[k]=(m[k,i]+m[i,k])/s; q[3]=(m[k,j]-m[j,k])/s
    return np.array(q)
C=all_clips(); w.i(len(C)); HR_=I['Hand.R']
for n,c in C.items():
    w.s_(n); w.f(c['T']); w.i(c['loop'],len(c['poses'])); prev=None
    for p in c['poses']:
        Q=[quat(p.R[0])]+[quat(p.R[PAR[i]].T@p.R[i]) for i in range(1,NB)]; hr=p.R[HR_]; Q.append(quat(hr.T@p.w[1])); wp=hr.T@(p.w[0]-p.pos(HR_)); Q=np.array(Q); Q/=np.linalg.norm(Q,axis=1,keepdims=True)
        if prev is not None: Q[(Q*prev).sum(1)<0]*=-1
        prev=Q; w.f(*(p.hip-0),*wp); w.a(np.round(Q*32767),'<i2')
w.save(D+'soldier.bytes')
# ---------- оружие и предметы ----------
d=load(S+'weapons.npz'); info=json.load(open(S+'weapons.json')); names=['rifle','pistol','shotgun','sniper','ammo','medkit','bandage']; w=W(); w.i(0x314b5052); 
def sub(d,m): t=d['tri'][m[d['tri']].all(1)]; u,i=np.unique(t,return_inverse=True); return {k:d[k][u] for k in('co','n','t','bs','uv')},i.reshape(-1,3)
P=props.all_props(); w.i(len(names)+len(P)+2)
for k,n in enumerate(names):
    a,t=sub(d,d['part']==k); v=ub(a['co']-np.array([k*3,0,0])); w.mesh(n,v,ub(a['n']),a['uv'],t[:,::-1],np.c_[ub(a['t']),-a['bs']]); print(n,len(v),len(t),v.min(0).round(2),v.max(0).round(2))
# бронежилет и шлем для лута - части самого бойца
g=L[0][1]; bn={n:i for i,n in enumerate(NAMES)}; hc=ub(g['co']); y=U(g['co'])
for nm,m in(('helmet',(dom==bn['Head'])&(g['part']==0)),('vest',np.isin(dom,[bn['Spine'],bn['Chest']])&(g['part']==0))):
    a,t=sub(g,m); v=U(a['co']); mn,mx=v.min(0),v.max(0); v=v-np.array([(mn[0]+mx[0])/2,mn[1],(mn[2]+mx[2])/2]); w.mesh(nm,v,ub(a['n']),a['uv'],t[:,::-1],np.c_[ub(a['t']),-a['bs']]); print(nm,len(t),(mx-mn).round(2))
def tang(p):    # касательные по UV
    v,uv,t,n=p['v'],p['uv'],p['t'],p['n']; e1=v[t[:,1]]-v[t[:,0]]; e2=v[t[:,2]]-v[t[:,0]]; a=uv[t[:,1]]-uv[t[:,0]]; b=uv[t[:,2]]-uv[t[:,0]]; r=a[:,0]*b[:,1]-b[:,0]*a[:,1]; r=np.where(np.abs(r)<1e-9,1e-9,r)[:,None]; T=(e1*b[:,1:]-e2*a[:,1:])/r; B=(e2*a[:,:1]-e1*b[:,:1])/r; Tv=np.zeros_like(v); Bv=np.zeros_like(v)
    for i in range(3): np.add.at(Tv,t[:,i],T); np.add.at(Bv,t[:,i],B)
    Tv=Tv-n*(n*Tv).sum(1,keepdims=True); Tv=props.nz(np.where(np.linalg.norm(Tv,axis=1,keepdims=True)<1e-9,np.array([1.,0,0]),Tv)); return np.c_[Tv,np.where((np.cross(n,Tv)*Bv).sum(1)<0,-1.,1.)]
for n,p in P.items(): w.mesh(n,p['v'],p['n'],p['uv'],p['t'],None if n.endswith(('_f','_f1')) or n in('bush','grass') else tang(p),p['c'])
w.save(D+'props.bytes'); json.dump(info,open('winfo.json','w')); print(info)
# ---------- картинки ----------
def jpg(a,b,n,q=91): Image.open(a).convert('RGB').resize((n,n),Image.LANCZOS).save(D+'Tex/'+b+'.jpg',quality=q,subsampling=0)
def png(a,b,n=None): i=Image.open(a); i=i.resize((n,n),Image.LANCZOS) if n else i; i.save(D+'Tex/'+b+'.png')
for n,s in dict(grass=1024,dirt=1024,plaster=1024,brick=1024,concrete=512,planks=512,metal=512,bark=512,rock=512,canvas=512,door=512).items(): jpg(f'out/{n}_d.png',n+'_d',s); png(f'out/{n}_n.png',n+'_n',512)
for n in('window_d','leaf_d','pine_d','blades_d'): png(f'out/{n}.png',n)
png('out/window_n.png','window_n',256)
for n in('soft','flash','smoke','hole'): png(f'out/fx_{n}.png','fx_'+n)
for n in('soldier_green','soldier_tan','soldier_black','soldier_n','weapons_d'):
    i=Image.open(S+n+'.png'); (i.convert('RGB') if n.endswith('_n') else i).save(D+'Tex/'+n+'.png',optimize=True)
for f in os.listdir('out'):
    if f.endswith('.wav'): shutil.copy('out/'+f,D+'Audio/'+f)
