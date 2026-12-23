"""Боец: тело и одежда MakeHuman (CC0) + своё снаряжение. Возвращает объекты Blender с весами."""
import sys, math, json; sys.path.insert(0,'.')
import numpy as np, bpy, bmesh
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree
import mh, bl
T=mh.A/'textures'
MIX={"macrodetails/caucasian-male-young":1,"macrodetails/universal-male-young-maxmuscle-averageweight":.6,
     "macrodetails/universal-male-young-averagemuscle-averageweight":.4,"macrodetails/proportions/male-young-maxmuscle-averageweight-idealproportions":.6}
# Игровой скелет: имя -> (родитель, начало, конец) по суставам MakeHuman
SK=[("Hips",None,"root____head","spine05____head"),("Spine","Hips","spine04____head","spine03____head"),("Chest","Spine","spine03____head","spine01____head"),
    ("Neck","Chest","neck01____head","head____head"),("Head","Neck","head____head","head____tail")]
for s in "LR":
    SK+=[("Clav."+s,"Chest",f"clavicle.{s}____head",f"upperarm01.{s}____head"),("Arm."+s,"Clav."+s,f"upperarm01.{s}____head",f"lowerarm01.{s}____head"),
         ("Fore."+s,"Arm."+s,f"lowerarm01.{s}____head",f"wrist.{s}____head"),("Hand."+s,"Fore."+s,f"wrist.{s}____head",f"finger3-1.{s}____head")]
    for n,f in (("Thumb",1),("Index",2),("Mid",3)):
        SK+=[(f"{n}1.{s}","Hand."+s,f"finger{f}-1.{s}____head",f"finger{f}-2.{s}____head"),(f"{n}2.{s}",f"{n}1.{s}",f"finger{f}-2.{s}____head",f"finger{f}-3.{s}____tail")]
    SK+=[("Thigh."+s,"Hips",f"upperleg01.{s}____head",f"lowerleg01.{s}____head"),("Shin."+s,"Thigh."+s,f"lowerleg01.{s}____head",f"foot.{s}____head"),
         ("Foot."+s,"Shin."+s,f"foot.{s}____head",f"toe1-1.{s}____head"),("Toe."+s,"Foot."+s,f"toe1-1.{s}____head",f"toe1-2.{s}____tail")]
NAMES=[b[0] for b in SK]
def gamebone(n):
    b,_,s=n.partition('.'); x='.'+s if s else ''
    if b in('root','pelvis','spine05'): return 'Hips'
    if b=='spine04': return 'Spine'
    if b in('spine03','spine02','spine01','breast'): return 'Chest'
    if b.startswith('neck'): return 'Neck'
    if b.startswith('clavicle') or b=='shoulder01': return 'Clav'+x
    if b.startswith('upperarm'): return 'Arm'+x
    if b.startswith('lowerarm'): return 'Fore'+x
    if b=='wrist' or b.startswith('metacarpal'): return 'Hand'+x
    if b.startswith('finger'):
        f,j=b[6:].split('-'); return {'1':'Thumb','2':'Index'}.get(f,'Mid')+('1' if j=='1' else '2')+x
    if b.startswith('upperleg'): return 'Thigh'+x
    if b.startswith('lowerleg'): return 'Shin'+x
    if b=='foot': return 'Foot'+x
    if b.startswith('toe'): return 'Toe'+x
    return 'Head'
V=mh.body(MIX); REG=mh.BA['regions']
P=bl.to_bl(V)
J={k:P[np.array(i)].mean(0) for k,i in mh.BM['joints'].items()}
_g=[NAMES.index(gamebone(b['name'])) for b in mh.BM['bones']]
W=np.zeros((len(V),len(NAMES)))
_o=mh.BA['wOff']
for i in range(len(V)):
    for k in range(_o[i],_o[i+1]): W[i,_g[mh.BA['wBone'][k]]]+=mh.BA['wVal'][k]
W/=np.maximum(W.sum(1,keepdims=True),1e-9)
FV=mh.BA['faceVerts'].reshape(-1,4); FU=mh.BA['faceUVs'].reshape(-1,4); UV=mh.BA['uvs'].reshape(-1,2)
CAT=json.load(open(mh.A/'catalog.json')); BY={o['id']:o for k in('outfits','shoes') for o in CAT[k]}

def setw(o,w):
    for n in NAMES: o.vertex_groups.new(name=n)
    for i,row in enumerate(w):
        for b in np.nonzero(row>.01)[0]: o.vertex_groups[NAMES[b]].add([i],float(row[b]),'REPLACE')
def getw(o):
    w=np.zeros((len(o.data.vertices),len(NAMES)))
    for v in o.data.vertices:
        for g in v.groups: w[v.index,NAMES.index(o.vertex_groups[g.group].name)]=g.weight
    return w
def coords(o):
    a=np.empty(len(o.data.vertices)*3,np.float32); o.data.vertices.foreach_get('co',a); return a.reshape(-1,3).astype(float)
def setco(o,c): o.data.vertices.foreach_set('co',c.astype(np.float32).ravel()); o.data.update()
def compact(o):
    bm=bmesh.new(); bm.from_mesh(o.data); bmesh.ops.delete(bm,geom=[v for v in bm.verts if not v.link_faces],context='VERTS'); bm.to_mesh(o.data); bm.free()
def make(name,v,faces,fuv,uv,w,keep=None):
    o=bl.mesh(name,v,faces,fuv,uv,keep); setw(o,w); compact(o); return o
def prox(d):
    p=mh.proxy(d['file'],V); w=(W[p['refs']]*p['w'][...,None]).sum(1); w=np.clip(w,0,None); w/=np.maximum(w.sum(1,keepdims=True),1e-9)
    return p,w
def deform(o,mod,**k):
    m=o.modifiers.new('m',mod); [setattr(m,a,b) for a,b in k.items()]
    bpy.context.view_layer.objects.active=o; bpy.ops.object.modifier_apply(modifier=m.name)

def rbox(name,c,size,bev=.012,seg=2,rot=(0,0,0),taper=0):
    bm=bmesh.new(); bmesh.ops.create_cube(bm,size=1)
    for v in bm.verts:
        v.co=Vector((v.co.x*size[0],v.co.y*size[1],v.co.z*size[2]))
        if taper and v.co.z<0: v.co.x*=1-taper
    b=min(bev,min(size)*.45)
    bmesh.ops.bevel(bm,geom=bm.edges[:],offset=b,segments=seg,profile=.6,affect='EDGES')
    from mathutils import Euler
    bm.transform(Matrix.Translation(c)@Euler(rot).to_matrix().to_4x4())
    m=bpy.data.meshes.new(name); bm.to_mesh(m); bm.free(); m.polygons.foreach_set('use_smooth',[True]*len(m.polygons))
    o=bpy.data.objects.new(name,m); bpy.context.scene.collection.objects.link(o); m.uv_layers.new(name='UVMap'); return o
def rigid(o,bone):
    for n in NAMES: o.vertex_groups.new(name=n)
    o.vertex_groups[bone].add(range(len(o.data.vertices)),1,'REPLACE'); return o
def nearw(o,src,blend=None):
    """Веса ближайшей точки одежды (для одного предмета - одни и те же, чтобы он не гнулся)."""
    from mathutils.kdtree import KDTree
    c=coords(src); k=KDTree(len(c)); [k.insert(x,i) for i,x in enumerate(c)]; k.balance(); sw=getw(src)
    m=coords(o)
    if blend=='rigid':
        w=np.repeat(np.mean([sw[k.find(p)[1]] for p in m],0)[None],len(m),0)
    else: w=np.array([np.mean([sw[i] for _,i,_ in k.find_n(p,6)],0) for p in m])
    w/=w.sum(1,keepdims=True); setw(o,w)

def build():
    parts=[]
    # --- форма и ботинки
    p,w=prox(BY['male_casualsuit01']); dele=set(p['delete'].tolist())
    suit=make('suit',p['v'],p['faces'],p['fuv'],p['uv'],w)
    pb,wb=prox(BY['shoes03']); dele|=set(pb['delete'].tolist())
    boots=make('boots',pb['v'],pb['faces'],pb['fuv'],pb['uv'],wb)
    sole=coords(boots)[:,2].min()
    keep=(REG!=255).copy(); keep[list(dele)]=False
    head=make('head',V,FV,FU,UV,W,keep&(np.abs(P[:,0])<.25)&(P[:,2]>J['neck01____head'][2]-.12))
    hands=make('hands',V,FV,FU,UV,W,keep&(np.abs(P[:,0])>.3))
    pe,we=prox({'file':'proxies/eyes_low-poly.pack'}); eyes=make('eyes',pe['v'],pe['faces'],pe['fuv'],pe['uv'],we)
    # перчатки чуть толще кисти
    hands.data.update(); n=np.array([v.normal[:] for v in hands.data.vertices]); setco(hands,coords(hands)+n*.0022)
    # --- бронежилет: оболочка из рубашки, сдвинутая наружу и сглаженная
    zlo=J['spine05____head'][2]+.085; neck=J['neck01____head']; ztop=J['clavicle.L____head'][2]
    arm=sum(W[:,NAMES.index(b+s)] for b in('Arm','Fore','Hand') for s in('.L','.R'))
    vest=make('vest',V,FV,FU,UV,W,(REG!=255)&(arm<.30)&(P[:,2]>zlo-.03)&(P[:,2]<ztop+.12)&(np.abs(P[:,0])<.2)&(W[:,NAMES.index('Head')]<.01))
    # ровные вырезы: низ, горловина, проймы
    bm=bmesh.new(); bm.from_mesh(vest.data)
    def cut(co,no):
        bmesh.ops.bisect_plane(bm,geom=bm.verts[:]+bm.edges[:]+bm.faces[:],plane_co=co,plane_no=no,clear_outer=True)
    cut((0,0,zlo),(0,0,-1)); 
    for sx in(-1,1): cut((sx*.158,0,ztop),(sx,0,.10))
    dl=[]
    for v in bm.verts:
        x,y,z=v.co; dy=y-neck[1]
        lim=ztop-.03-(.045 if dy<0 else .0)                      # спереди вырез глубже
        if z>J['spine01____head'][2]+(.075 if dy<0 else .10): dl.append(v)
    bmesh.ops.delete(bm,geom=dl,context='VERTS'); bmesh.ops.delete(bm,geom=[v for v in bm.verts if not v.link_faces],context='VERTS'); bm.to_mesh(vest.data); bm.free()
    bpy.context.view_layer.update(); suitT=BVHTree.FromObject(suit,bpy.context.evaluated_depsgraph_get())
    deform(vest,'SMOOTH',iterations=8,factor=.5)
    vest.data.update(); n=np.array([v.normal[:] for v in vest.data.vertices]); c=coords(vest); off=np.zeros(len(c))
    for i in range(len(c)):
        q=Vector(c[i]); d=0
        for _ in range(3):
            h=suitT.ray_cast(q+Vector(n[i])*(d+.0005),Vector(n[i]),.06)
            if h[0] is None: break
            d=(h[0]-q).length
        off[i]=d
    ed=np.array([e.vertices[:] for e in vest.data.edges])
    for _ in range(3): m2=off.copy(); np.maximum.at(m2,ed[:,0],off[ed[:,1]]); np.maximum.at(m2,ed[:,1],off[ed[:,0]]); off=m2
    for _ in range(12):
        ac=np.zeros(len(off)); ct=np.zeros(len(off))
        for x,y in((0,1),(1,0)): np.add.at(ac,ed[:,x],off[ed[:,y]]); np.add.at(ct,ed[:,x],1)
        off=.5*off+.5*ac/np.maximum(ct,1)
    setco(vest,c+n*(np.clip(off,.012,.05)+.007)[:,None]); deform(vest,'SMOOTH',iterations=4,factor=.4); deform(vest,'DECIMATE',ratio=.5)
    deform(vest,'SOLIDIFY',thickness=.018,offset=1)
    bpy.context.view_layer.update()
    dg=bpy.context.evaluated_depsgraph_get(); tree=BVHTree.FromObject(vest,dg); body=BVHTree.FromObject(suit,dg)
    def front(x,z,s=-1,t=tree):   # поверхность спереди (s=-1) или сзади (+1)
        for dz in np.arange(0,.2,.01):      # ниже края жилета берём ближайшую точку выше
            h=t.ray_cast(Vector((x,s*.6,z+dz)),Vector((0,-s,0)))
            if h[0] and h[0].y*s>-.02: return h[0].y
        h=body.ray_cast(Vector((x,s*.6,z)),Vector((0,-s,0))); return h[0].y if h[0] else 0
    G=[]
    def panel(name,x,z,sx,sz,th,s=-1,bev=.012,mat='gear',seg=1,curve=1.2,off=0,taper=0):
        o=rbox(name,(0,0,0),(sx,th,sz),bev,seg,taper=taper); bm=bmesh.new(); bm.from_mesh(o.data)
        if sx>.12: bmesh.ops.subdivide_edges(bm,edges=[e for e in bm.edges if abs(e.verts[0].co.x-e.verts[1].co.x)>sx*.5],cuts=3)
        bm.to_mesh(o.data); bm.free(); o.data.polygons.foreach_set('use_smooth',[True]*len(o.data.polygons))
        y0=front(x,z,s); yt=front(x,z+sz*.35,s) or y0; yb=front(x,z-sz*.35,s) or y0; sl=max(-.16,min(.16,(yt-yb)/(sz*.7)))
        y0=(min if s<0 else max)(y0,(yt+yb)/2)
        c=coords(o); yy=y0+s*(th*.38+off)+c[:,1]+sl*c[:,2]-s*curve*c[:,0]**2
        # повороты боковых подсумков по кривизне корпуса
        ya=front(x+.02,z,s); yb2=front(x-.02,z,s); sxl=(ya-yb2)/.04 if abs(x)>.1 else 0; sxl=max(-.9,min(.9,sxl)); yy+=sxl*c[:,0]
        setco(o,np.stack([c[:,0]+x,yy,c[:,2]+z],1)); G.append((o,mat,'rigid')); return o
    cz=J['spine01____head'][2]
    panel('plateF',0,cz-.07,.27,.29,.034,-1,.02,'vest')
    panel('plateB',0,cz-.06,.28,.32,.036,1,.02,'vest')
    F0=[tuple(int(q) for q in f) for f in FV if (REG[f]!=255).all() and (W[f][:,[NAMES.index('Head'),NAMES.index('Neck')]].sum(1)<.6).all()]
    skinT=BVHTree.FromPolygons([tuple(p) for p in P],F0)
    # плечевые лямки: от передней плиты через плечо к задней
    for sx in(-1,1):
        x0=sx*.098; o0=Vector((x0,neck[1]+.01,cz+.02)); pts=[]
        for k in range(15):
            an=math.radians(-12+204*k/14); d=Vector((0,-math.cos(an),math.sin(an)))
            hh=[q for q in[(lambda r:r[0]+d*.030 if r[0] else None)(skinT.ray_cast(o0+d*.5,-d)),tree.ray_cast(o0+d*.5,-d)[0]] if q and (q-o0).dot(d)>.09]
            if not hh: continue
            h=max(hh,key=lambda q:(q-o0).length); pts.append((h,d))
        # лямка натянута: выпуклая оболочка профиля в плоскости YZ
        q2=[(p.y,p.z) for p,_ in pts]; hull=[]
        for p in q2:
            while len(hull)>1 and (hull[-1][0]-hull[-2][0])*(p[1]-hull[-2][1])-(hull[-1][1]-hull[-2][1])*(p[0]-hull[-2][0])>=0: hull.pop()
            hull.append(p)
        H=np.array(hull); sl=np.r_[0,np.cumsum(np.hypot(*np.diff(H,axis=0).T))]; u=np.linspace(0,sl[-1],16)
        C=np.stack([np.interp(u,sl,H[:,0]),np.interp(u,sl,H[:,1])],1)
        for _ in range(2): C[1:-1]=.25*C[:-2]+.5*C[1:-1]+.25*C[2:]
        tn=np.gradient(C,axis=0); tn/=np.linalg.norm(tn,axis=1,keepdims=True)
        pts=[(Vector((x0,c[0],c[1])),Vector((0,-n[1],n[0]))) for c,n in zip(C,tn)]
        bm=bmesh.new(); ls=[]
        for q,d in pts:
            w2=.029; ls.append([bm.verts.new(q+d*e+Vector((dx,0,0))) for dx,e in((-w2,.002),(-w2*.93,.017),(w2*.93,.017),(w2,.002))])
        for A,B in zip(ls,ls[1:]):
            for j in range(3): bm.faces.new((A[j],B[j],B[j+1],A[j+1]))
        bmesh.ops.recalc_face_normals(bm,faces=bm.faces)
        m=bpy.data.meshes.new('strapS'); bm.to_mesh(m); bm.free(); m.uv_layers.new(name='UVMap'); o=bpy.data.objects.new('strapS',m); bpy.context.scene.collection.objects.link(o); m.polygons.foreach_set('use_smooth',[True]*len(m.polygons)); G.append((o,'gear2','near'))
    for i in(-1,0,1):
        panel(f'mag{i}',i*.083,cz-.175,.074,.135,.040,-1,.010,'gear',off=.026)
        panel(f'flap{i}',i*.083,cz-.122,.079,.042,.047,-1,.008,'gear2',off=.026)
    panel('admin',.045,cz+.005,.12,.075,.024,-1,.008,'gear',off=.028)
    panel('radio',-.115,cz-.01,.05,.105,.036,-1,.010,'gear2',off=.02)
    panel('pack',0,cz-.075,.235,.29,.085,1,.03,'gear',off=.03,seg=3)
    panel('packP',0,cz-.125,.18,.15,.035,1,.018,'gear2',off=.105)
    panel('roll',0,cz-.262,.27,.07,.07,1,.034,'gear2',off=.03,seg=3)
    for s in(-1,1): panel(f'side{s}',s*.142,cz-.175,.055,.11,.045,-1,.012,'gear',off=.0)
    # антенна
    y=front(-.115,cz,-1); a=rbox('ant',(-.13,y-.035,cz+.13),(.007,.007,.19),.003,1); G.append((a,'black','rigid'))
    # --- пояс с подсумками и кобура
    hz=J['spine05____head'][2]-.005
    def side(ang,z,t=body):
        d=Vector((math.sin(ang),-math.cos(ang),0)); h=t.ray_cast(Vector((0,.0,z))+d*.6,-d); return h[0],d
    ring=[]
    bm=bmesh.new(); N=28; loops=[]
    for k in range(N):
        an=2*math.pi*k/N; q,d=side(an,hz)
        loops.append([bm.verts.new(q+d*e+Vector((0,0,z))) for e,z in((.004,-.026),(.015,-.024),(.015,.024),(.004,.026))])
    for k in range(N):
        A,B=loops[k],loops[(k+1)%N]
        for j in range(3): bm.faces.new((A[j],B[j],B[j+1],A[j+1]))
    m=bpy.data.meshes.new('belt'); bm.to_mesh(m); bm.free(); m.uv_layers.new(name='UVMap'); belt=bpy.data.objects.new('belt',m); bpy.context.scene.collection.objects.link(belt); m.polygons.foreach_set('use_smooth',[True]*len(m.polygons)); G.append((belt,'gear2','rigid'))
    for ang,sz,mt in((62,(.075,.045,.10),'gear'),(100,(.085,.05,.12),'gear'),(-70,(.07,.05,.09),'gear'),(-108,(.10,.055,.12),'gear2'),(148,(.09,.05,.10),'gear'),(-150,(.09,.05,.10),'gear2')):
        an=math.radians(ang); q,d=side(an,hz); G.append((rbox('bp',q+d*(sz[1]*.5+.008)+Vector((0,0,-.02)),sz,.012,2,(0,0,an)),mt,'rigid'))
    # кобура на правом бедре (правая сторона бойца: -X)
    hip=J['upperleg01.R____head']; q,d=side(math.radians(-92),hip[2]-.10)
    G.append((rigid(rbox('holster',q+d*.022+Vector((0,0,-.02)),(.075,.034,.17),.014,2,(0,math.radians(4),math.radians(-92)),taper=.25),'Thigh.R'),'gear2',None))
    G.append((rigid(rbox('hgrip',q+d*.03+Vector((0,.012,.075)),(.032,.024,.07),.008,2,(math.radians(18),0,0)),'Thigh.R'),'black',None))
    # --- наколенники и налокотники
    for s,sn in((1,'L'),(-1,'R')):
        k=J[f'lowerleg01.{sn}____head']; h=body.ray_cast(Vector((k[0],-.6,k[2])),Vector((0,1,0)))[0]
        o=rbox('knee',(0,0,0),(.108,.03,.15),.03,3); c=coords(o); setco(o,np.stack([c[:,0]+k[0],c[:,1]+h.y-.004+3.2*c[:,0]**2+1.2*c[:,2]**2,c[:,2]+k[2]+.0],1)); kw=np.zeros((len(o.data.vertices),len(NAMES))); kw[:,NAMES.index('Shin.'+sn)]=.5; kw[:,NAMES.index('Thigh.'+sn)]=.5; setw(o,kw); G.append((o,'gear2',None))
        for dz in(-.045,.05):
            pts=[]
            bm=bmesh.new(); ls=[]
            for a in range(14):
                an=2*math.pi*a/14; dd=Vector((math.sin(an),-math.cos(an),0)); hh=body.ray_cast(Vector((k[0],k[1],k[2]+dz))+dd*.2,-dd)[0]
                if hh is None: hh=Vector((k[0],k[1],k[2]+dz))+dd*.06
                ls.append([bm.verts.new(hh+dd*e+Vector((0,0,z))) for e,z in((.002,-.012),(.006,-.011),(.006,.011),(.002,.012))])
            for a in range(14):
                A,B=ls[a],ls[(a+1)%14]
                for j in range(3): bm.faces.new((A[j],B[j],B[j+1],A[j+1]))
            m=bpy.data.meshes.new('strap'); bm.to_mesh(m); bm.free(); m.uv_layers.new(name='UVMap'); o=bpy.data.objects.new('strap',m); bpy.context.scene.collection.objects.link(o); G.append((rigid(o,('Shin.' if dz<0 else 'Thigh.')+sn),'black',None))
    # --- шлем
    hc=coords(head); top=hc[:,2].max(); ey=coords(eyes); eyez=ey[:,2].mean(); eyey=ey[:,1].min()
    skull=hc[hc[:,2]>eyez+.03]; cx,cy=0,(skull[:,1].min()+skull[:,1].max())/2; ry=(skull[:,1].max()-skull[:,1].min())/2+.022; rx=np.abs(skull[:,0]).max()+.020; rz=top-eyez-.012+.022; base=eyez+.012
    bm=bmesh.new(); N=32; M=10; rows=[]
    for i in range(M+1):
        t=i/M; row=[]
        for k in range(N):
            an=2*math.pi*k/N; fx,fy=math.sin(an),-math.cos(an)     # fy<0 - перёд
            side_=abs(fx); back=max(0,fy)
            drop=(.042 if fy<-.2 else 0)*0 - (.012 if fy<-.35 else 0)          # козырёк выше бровей
            low=base+(.034 if fy<-.45 else (.030 if side_>.8 and fy<.55 else -.045*min(1,back*1.6)))
            ph=t*math.pi/2; e=.62
            R=math.cos(ph)**e; H=math.sin(ph)**.86
            z=low+(base+rz-low)*H
            flare=1+.045*(1-t)**6
            row.append(bm.verts.new((cx+rx*R*fx*flare,cy+ry*R*fy*flare,z)))
        rows.append(row)
    for i in range(M):
        for k in range(N):
            if i==M-1: 
                try: bm.faces.new((rows[i][k],rows[i][(k+1)%N],rows[i+1][0]))
                except ValueError: pass
            else: bm.faces.new((rows[i][k],rows[i][(k+1)%N],rows[i+1][(k+1)%N],rows[i+1][k]))
    bmesh.ops.remove_doubles(bm,verts=bm.verts,dist=.0005); bmesh.ops.recalc_face_normals(bm,faces=bm.faces)
    m=bpy.data.meshes.new('helmet'); bm.to_mesh(m); bm.free(); m.uv_layers.new(name='UVMap'); hel=bpy.data.objects.new('helmet',m); bpy.context.scene.collection.objects.link(hel)
    deform(hel,'SMOOTH',iterations=3,factor=.4); deform(hel,'SOLIDIFY',thickness=.009,offset=-1); hel.data.polygons.foreach_set('use_smooth',[True]*len(hel.data.polygons)); G.append((rigid(hel,'Head'),'helmet',None))
    ht=BVHTree.FromObject(hel,bpy.context.evaluated_depsgraph_get())
    def hs(d,z): 
        d=Vector(d).normalized(); h=ht.ray_cast(Vector((cx,cy,z))+d*.4,-d); return h[0]
    f=hs((0,-1,0),base+.112)
    G.append((rigid(rbox('nvg',f+Vector((0,-.006,.0)),(.042,.022,.05),.006,2,(math.radians(-14),0,0)),'Head'),'black',None))
    G.append((rigid(rbox('nvg2',f+Vector((0,-.022,-.010)),(.026,.026,.026),.006,2),'Head'),'black',None))
    for s in(-1,1):
        rb=rbox('rail',(0,0,0),(.010,.10,.020),.003,1); bm=bmesh.new(); bm.from_mesh(rb.data); bmesh.ops.subdivide_edges(bm,edges=[e for e in bm.edges if abs(e.verts[0].co.y-e.verts[1].co.y)>.05],cuts=4); bm.to_mesh(rb.data); bm.free(); c=coords(rb)
        for i,p0 in enumerate(c):
            h=ht.ray_cast(Vector((s*.4,cy+p0[1]+.004,base+.066)),Vector((-s,0,0)))[0]; c[i]=((h.x if h else s*rx)+s*(p0[0]*s*s+.004),cy+p0[1]+.004,base+.066+p0[2])
        setco(rb,c); G.append((rigid(rb,'Head'),'black',None))
        q=body.ray_cast(Vector((s*.4,cy+.01,eyez-.012)),Vector((-s,0,0)))[0]
        ear=J['head____head']; 
        G.append((rigid(rbox('ear',Vector((s*(rx-.006),cy+.012,eyez-.012)),(.036,.062,.078),.017,3),'Head'),'gear2',None))
    # очки на шлеме
    def wrapped(name,sx,sz,th,fz,mat,off,tilt=0,nx=8):
        g=rbox(name,(0,0,0),(sx,th,sz),min(th,sz)*.42,2); bm=bmesh.new(); bm.from_mesh(g.data)
        bmesh.ops.subdivide_edges(bm,edges=[e for e in bm.edges if abs(e.verts[0].co.x-e.verts[1].co.x)>sx*.5],cuts=nx); bm.to_mesh(g.data); bm.free(); c=coords(g); o=c.copy()
        for i,p0 in enumerate(c):
            an=p0[0]/(rx*.98); d=Vector((math.sin(an),-math.cos(an),0)); z=fz+p0[2]
            h=ht.ray_cast(Vector((cx,cy,z))+d*.4,-d)[0] or Vector((cx,cy,z))+d*rx
            o[i]=h+d*(-p0[1]+off)
        setco(g,o); g.data.polygons.foreach_set('use_smooth',[True]*len(g.data.polygons)); G.append((rigid(g,'Head'),mat,None))
    wrapped('frame',.150,.052,.020,base+.068,'black',.008); wrapped('goggles',.136,.040,.012,base+.068,'lens',.017)
    wrapped('gstrap',.46,.020,.004,base+.072,'gear2',.002,nx=26)
    return dict(suit=suit,boots=boots,head=head,hands=hands,eyes=eyes,vest=vest,gear=G,sole=sole,base=base,eyez=eyez,eyey=eyey,cy=cy,rx=rx,ry=ry)
