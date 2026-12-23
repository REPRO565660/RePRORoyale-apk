import sys; sys.path.insert(0,'.')
import bl, bpy, bmesh, math, numpy as np, os, json; from mathutils import Vector, Matrix
import mats
if __name__=='__main__': bl.reset()
B=lambda x,y,z:Vector((-x,-z,y))     # координаты оружия (Unity) -> Blender
CUR=[]
def fin(bm,mat,name='p',smooth=True):
    bmesh.ops.recalc_face_normals(bm,faces=bm.faces); m=bpy.data.meshes.new(name); bm.to_mesh(m); bm.free(); m.uv_layers.new(name='UVMap')
    if smooth: m.polygons.foreach_set('use_smooth',[True]*len(m.polygons)); m.set_sharp_from_angle(angle=math.radians(38))
    o=bpy.data.objects.new(name,m); bpy.context.scene.collection.objects.link(o); o['mat']=mat; CUR.append(o); return o
def prof(pts,w,mat,bev=.0025,x=0,seg=2):
    bm=bmesh.new(); a=[bm.verts.new(B(x-w/2,y,z)) for z,y in pts]; b=[bm.verts.new(B(x+w/2,y,z)) for z,y in pts]; n=len(pts)
    bm.faces.new(a); bm.faces.new(b[::-1])
    for i in range(n): bm.faces.new((a[i],a[(i+1)%n],b[(i+1)%n],b[i]))
    bmesh.ops.recalc_face_normals(bm,faces=bm.faces)
    if bev: bmesh.ops.bevel(bm,geom=[e for e in bm.edges],offset=bev,segments=seg,profile=.6,affect='EDGES',clamp_overlap=True)
    return fin(bm,mat)
def box(c,s,mat,bev=.002,seg=2):
    x,y,z=c; sx,sy,sz=s; return prof([(z-sz/2,y-sy/2),(z+sz/2,y-sy/2),(z+sz/2,y+sy/2),(z-sz/2,y+sy/2)],sx,mat,min(bev,min(s)*.4),x,seg)
def lathe(rz,c,mat,n=20,axis='z'):
    """rz: список (радиус, вдоль оси)."""
    bm=bmesh.new(); L=[]
    for r,z in rz: L.append([bm.verts.new(B(c[0]+r*math.cos(2*math.pi*k/n),c[1]+r*math.sin(2*math.pi*k/n),c[2]+z) if axis=='z' else (B(c[0]+z,c[1]+r*math.cos(2*math.pi*k/n),c[2]+r*math.sin(2*math.pi*k/n)) if axis=='x' else B(c[0]+r*math.cos(2*math.pi*k/n),c[1]+z,c[2]+r*math.sin(2*math.pi*k/n)))) for k in range(n)])
    for a,b in zip(L,L[1:]):
        for k in range(n): bm.faces.new((a[k],a[(k+1)%n],b[(k+1)%n],b[k]))
    bm.faces.new(L[0][::-1]); bm.faces.new(L[-1]); bmesh.ops.remove_doubles(bm,verts=bm.verts,dist=1e-5); return fin(bm,mat)
def cyl(z0,z1,r,y,mat,x=0,n=18,ch=.0015): return lathe([(r-ch,0),(r,ch),(r,z1-z0-ch),(r-ch,z1-z0)],(x,y,z0),mat,n)
def guard(z0,z1,y,mat,w=.010):
    box((0,y,(z0+z1)/2),(w,.004,z1-z0),mat,.001,1); box((0,y+.014,z1),(w,.030,.004),mat,.001,1); prof([(z0+.022,y+.030),(z0+.028,y+.012),(z0+.034,y+.010),(z0+.031,y+.030)],.006,'steel',.001,0,1)
def rifle():
    prof([(-.022,.030),(-.022,.082),(.165,.086),(.172,.070),(.172,.024),(.055,.018),(.03,.022)],.034,'metal',.003)
    prof([(-.020,.082),(-.012,.103),(.120,.107),(.148,.098),(.150,.084)],.031,'metal',.006,0,3)
    for i in range(5): box((0,.1055,.010+i*.022),(.0315,.003,.006),'metal',.001,1)
    prof([(.026,.026),(-.004,.026),(-.018,-.004),(-.046,-.082),(-.040,-.092),(-.016,-.095),(-.006,-.086),(.014,-.010)],.030,'grip',.006,0,3)
    guard(.024,.088,-.012,'metal')
    R=.30; hw=.0255; zc=.083+R; yc=.030; o=[];i_=[]
    for k in range(9):
        a=.62*k/8; o.append((zc-(R+hw)*math.cos(a),yc-(R+hw)*math.sin(a))); i_.append((zc-(R-hw)*math.cos(a),yc-(R-hw)*math.sin(a)))
    prof(o+i_[::-1],.023,'mag',.003)
    for a in(.16,.30,.44):
        for q in(-.012,.012): prof([(zc-(R+q-.004)*math.cos(a-.10),yc-(R+q-.004)*math.sin(a-.10)),(zc-(R+q+.004)*math.cos(a-.10),yc-(R+q+.004)*math.sin(a-.10)),(zc-(R+q+.004)*math.cos(a),yc-(R+q+.004)*math.sin(a)),(zc-(R+q-.004)*math.cos(a),yc-(R+q-.004)*math.sin(a))],.0262,'mag',.001,0,1)
    prof([(.174,.026),(.174,.068),(.345,.072),(.352,.060),(.350,.034),(.300,.024)],.044,'wood',.007,0,3)
    prof([(.186,.076),(.190,.104),(.330,.103),(.340,.078)],.036,'wood',.008,0,3)
    for s in(-1,1): 
        for k in range(3): box((s*.0222,.050,.215+k*.045),(.002,.010,.028),'black',.0008,1)
    cyl(.15,.405,.0105,.090,'metal'); cyl(.16,.565,.0088,.056,'metal'); box((0,.072,.405),(.020,.050,.028),'metal',.003); box((0,.060,.360),(.030,.050,.012),'metal',.003)
    cyl(.40,.52,.0030,.0455,'steel'); box((0,.056,.520),(.018,.024,.030),'metal',.003); prof([(.510,.062),(.514,.118),(.526,.118),(.532,.062)],.008,'metal',.001); 
    for s in(-1,1): box((s*.007,.119,.520),(.003,.020,.012),'metal',.001,1)
    lathe([(.009,0),(.0125,.003),(.0125,.018),(.0095,.020),(.0095,.026),(.0125,.028),(.0125,.040),(.0095,.042),(.0095,.048),(.0125,.050),(.0115,.066),(.006,.066)],(0,.056,.560),'metal')
    prof([(.140,.100),(.142,.114),(.186,.110),(.188,.098)],.018,'metal',.002); box((0,.117,.146),(.014,.010,.005),'metal',.001)
    prof([(-.020,.034),(-.020,.078),(-.060,.074),(-.150,.068),(-.262,.058),(-.270,.046),(-.268,-.052),(-.258,-.060),(-.150,-.018),(-.070,.020)],.036,'wood',.007,0,3); box((0,.000,-.272),(.034,.118,.010),'metal',.003)
    lathe([(.004,0),(.005,.002),(.005,.026),(.004,.028)],(.014,.090,.100),'steel',10,'x'); box((.0175,.066,.060),(.004,.007,.085),'metal',.001); box((.019,.060,.022),(.004,.016,.014),'metal',.001)
    return dict(muzzle=(0,.056,.628),sight=.124,eject=(.02,.092,.09))
def pistol():
    prof([(-.052,.040),(-.052,.066),(-.046,.072),(.138,.072),(.146,.066),(.146,.038)],.0265,'metal',.0028,0,2)
    for i in range(7):
        for s in(-1,1): box((s*.0135,.055,-.044+i*.0062),(.0014,.026,.0028),'black',.0004,1)
    prof([(-.044,.022),(-.050,.040),(.142,.038),(.140,.024),(.060,.016),(.030,.014)],.0245,'poly',.003)
    prof([(.026,.022),(-.034,.026),(-.030,.006),(-.050,-.070),(-.056,-.094),(-.012,-.102),(-.006,-.086),(.016,-.010)],.030,'poly',.006,0,3); box((0,-.101,-.034),(.029,.010,.052),'black',.003)
    guard(.018,.066,-.010,'poly',.011); lathe([(.0075,0),(.0075,.006),(.0045,.006)],(0,.056,.144),'steel')
    box((0,.0755,-.042),(.018,.007,.008),'black',.001); 
    for s in(-1,1): box((s*.0055,.0765,-.0465),(.002,.002,.001),'white',.0002,1)
    box((0,.0755,.136),(.004,.007,.006),'black',.001); box((0,.0765,.1325),(.002,.002,.001),'white',.0002,1)
    box((.0135,.058,.040),(.0015,.016,.034),'steel',.0005,1); box((0,.022,.112),(.020,.010,.040),'poly',.002); box((-.0135,.036,.020),(.003,.006,.034),'black',.001)
    for i in range(6):
        for s in(-1,1): box((s*.0152,-.018-i*.011,-.020-i*.004),(.0012,.004,.030),'black',.0004,1)
    return dict(muzzle=(0,.056,.152),sight=.079,eject=(.015,.062,.045))
def shotgun():
    prof([(-.030,.030),(-.026,.080),(.000,.098),(.190,.098),(.200,.086),(.200,.026),(.070,.020),(.03,.024)],.038,'metal',.005,0,3)
    prof([(.026,.028),(-.010,.028),(-.022,-.004),(-.050,-.082),(-.044,-.092),(-.018,-.096),(-.008,-.086),(.014,-.010)],.032,'poly',.007,0,3); guard(.024,.090,-.012,'metal')
    cyl(.19,.620,.0125,.080,'metal'); cyl(.19,.530,.0135,.048,'metal'); lathe([(.0135,0),(.0155,.002),(.0155,.020),(.012,.026)],(0,.048,.525),'metal'); box((0,.064,.505),(.014,.052,.016),'metal',.002)
    r=[(.020,0)]; 
    for k in range(9): r+=[(.0245,.004+k*.018),(.0245,.013+k*.018),(.0215,.015+k*.018),(.0215,.019+k*.018)]
    lathe(r+[(.018,.172)],(0,.050,.215),'poly',20)
    box((0,.103,.090),(.016,.010,.160),'black',.001); 
    for k in range(10): box((0,.1095,.018+k*.0155),(.020,.005,.008),'black',.0008,1)
    prof([(.606,.090),(.608,.112),(.616,.112),(.622,.090)],.005,'black',.0008); box((0,.117,.030),(.018,.014,.008),'black',.001)
    prof([(-.028,.036),(-.024,.080),(-.080,.070),(-.262,.064),(-.268,-.052),(-.255,-.060),(-.150,-.020),(-.070,.020)],.038,'poly',.008,0,3); box((0,.002,-.274),(.036,.120,.014),'black',.004)
    box((.0195,.066,.110),(.002,.022,.070),'steel',.0008,1)
    for k in range(5): lathe([(.0095,0),(.0095,.012),(.0088,.013),(.0088,.052),(.007,.054)],(-.030,.040,.030+k*.0225),'brass' if 0 else 'shell',12,'y')
    box((-.022,.062,.075),(.006,.030,.115),'black',.002); return dict(muzzle=(0,.080,.624),sight=.114,eject=(.022,.07,.11))
def sniper():
    prof([(-.045,.040),(-.040,.080),(.260,.080),(.275,.066),(.275,.040),(.120,.018),(.03,.022)],.042,'tan',.006,0,3); cyl(-.060,.250,.0165,.088,'metal')
    prof([(.026,.028),(-.010,.028),(-.020,-.004),(-.040,-.086),(-.034,-.096),(-.006,-.098),(.002,-.088),(.016,-.010)],.034,'tan',.008,0,3); guard(.026,.090,-.012,'metal')
    prof([(.092,.026),(.092,-.052),(.158,-.058),(.160,.030)],.028,'metal',.003); prof([(.262,.040),(.262,.076),(.455,.070),(.470,.056),(.455,.034),(.300,.026)],.046,'tan',.009,0,3)
    for s in(-1,1):
        for k in range(4): box((s*.0235,.053,.300+k*.040),(.002,.012,.024),'black',.0008,1)
    lathe([(.0145,0),(.0140,.12),(.0110,.32),(.0105,.56)],(0,.088,.245),'metal',18); lathe([(.011,0),(.0165,.003),(.0165,.022),(.012,.024),(.012,.032),(.0165,.034),(.0165,.054),(.012,.056),(.012,.064),(.0165,.066),(.0165,.084),(.007,.084)],(0,.088,.795),'metal')
    # оптика
    lathe([(.020,0),(.0225,.004),(.0225,.050),(.0165,.066),(.0165,.205),(.027,.245),(.027,.310),(.025,.314),(.022,.314),(.022,.306)],(0,.150,-.060),'metal',24); lathe([(.0215,0),(.0215,.001)],(0,.150,.246),'glass',24); lathe([(.019,0),(.019,.001)],(0,.150,-.0605),'glass',24)
    lathe([(.013,0),(.013,.018),(.011,.020)],(0,.164,.060),'metal',16,'y'); lathe([(.012,0),(.012,.016),(.010,.018)],(.014,.150,.060),'metal',16,'x')
    for z in(.025,.115): box((0,.124,z),(.026,.050,.018),'metal',.003); 
    box((0,.106,.070),(.022,.010,.200),'metal',.002)
    prof([(-.042,.040),(-.040,.078),(-.090,.078),(-.110,.098),(-.225,.098),(-.235,.082),(-.300,.078),(-.302,-.050),(-.255,-.052),(-.240,-.010),(-.110,.018)],.040,'tan',.008,0,3); box((0,.014,-.308),(.038,.130,.014),'black',.005)
    lathe([(.0045,0),(.0045,.040)],(.012,.080,.004),'steel',10,'x'); lathe([(.004,-.010),(.010,-.006),(.010,.006),(.004,.010)],(.055,.072,.002),'black',12,'x')
    for s in(-1,1): prof([(.425,.036),(.430,.024),(.690,.034),(.690,.044)],.010,'metal',.002,s*.016); box((s*.016,.038,.692),(.014,.020,.014),'black',.003)
    box((0,.030,.425),(.052,.022,.034),'metal',.003); return dict(muzzle=(0,.088,.884),sight=.150,eject=(.024,.09,.06))
def ammo():
    box((0,.075,0),(.150,.140,.270),'olive',.006); box((0,.152,0),(.160,.022,.284),'olive',.005); box((0,.172,0),(.020,.010,.110),'metal',.003); box((0,.105,.142),(.060,.050,.010),'metal',.003)
    for s in(-1,1): box((s*.0755,.075,0),(.002,.050,.150),'yellow',.0005,1)
    return {}
def medkit():
    box((0,.085,0),(.320,.160,.230),'red',.030,3); box((0,.172,0),(.110,.014,.030),'black',.006); box((0,.120,0),(.326,.012,.236),'black',.004)
    box((0,.085,.117),(.090,.028,.004),'white',.001,1); box((0,.085,.117),(.028,.090,.0045),'white',.001,1); box((0,.166,.0),(.10,.004,.03),'white',.001,1); return {}
def bandage():
    lathe([(.018,0),(.044,.001),(.046,.004),(.046,.066),(.044,.069),(.018,.070)],(0,0,0),'white',24,'y'); lathe([(.020,0),(.020,.071)],(0,0,0),'red',16,'y'); lathe([(.018,0),(.040,.001),(.042,.004),(.042,.056),(.040,.059),(.018,.060)],(.085,0,.03),'white',24,'y'); return {}
LIST=[('rifle',rifle),('pistol',pistol),('shotgun',shotgun),('sniper',sniper),('ammo',ammo),('medkit',medkit),('bandage',bandage)]
COL=dict(metal=('#2f3134',.46,.70),steel=('#8b8d90',.3,.9),black=('#141517',.6,.1),poly=('#1f2124',.65,.05),grip=('#3b2016',.58,0),mag=('#2c2e30',.45,.6),wood=('#4a3222',.62,0),tan=('#8d7a55',.7,0),olive=('#454b30',.6,.1),yellow=('#c9a227',.7,0),red=('#9c1f1f',.75,0),white=('#d9d8d0',.85,0),shell=('#a02a22',.5,0),brass=('#b08d3c',.35,.8),glass=('#0a1a2c',.05,0))
def mat_for(k):
    c,r,mt=COL[k]; m=bl.mat('W_'+k,rough=r); N,L=m.node_tree.nodes,m.node_tree.links; b=N['Principled BSDF']
    tc=N.new('ShaderNodeTexCoord'); g=N.new('ShaderNodeNewGeometry'); base=N.new('ShaderNodeRGB'); base.outputs[0].default_value=mats.lin(c); col=base.outputs[0]
    if k in('wood','grip'):
        mp=N.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value=(60,5,60); L.new(tc.outputs['Object'],mp.inputs[0]); n=N.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value=2.2; n.inputs['Detail'].default_value=6; n.inputs['Distortion'].default_value=1.2; L.new(mp.outputs[0],n.inputs['Vector']); lo,hi=.62,1.32
    else:
        n=N.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value=55; n.inputs['Detail'].default_value=8; L.new(tc.outputs['Object'],n.inputs['Vector']); lo,hi=.80,1.22
    r_=N.new('ShaderNodeMapRange'); r_.inputs['From Min'].default_value=.32; r_.inputs['From Max'].default_value=.68; r_.inputs['To Min'].default_value=lo; r_.inputs['To Max'].default_value=hi; L.new(n.outputs[0],r_.inputs[0]); s=N.new('ShaderNodeVectorMath'); s.operation='SCALE'; L.new(col,s.inputs[0]); L.new(r_.outputs[0],s.inputs['Scale']); col=s.outputs[0]
    if k not in('glass','white','steel'):   # потёртые кромки
        e=N.new('ShaderNodeMapRange'); e.inputs['From Min'].default_value=.515; e.inputs['From Max'].default_value=.60; e.inputs['To Max'].default_value=.75; L.new(g.outputs['Pointiness'],e.inputs[0]); mx=N.new('ShaderNodeMix'); mx.data_type='RGBA'; L.new(e.outputs[0],mx.inputs[0]); L.new(col,mx.inputs[6]); w=mats.lin(c); mx.inputs[7].default_value=(min(1,w[0]*2.2+.10),min(1,w[1]*2.2+.10),min(1,w[2]*2.2+.10),1) if mt>.3 or k in('black','poly') else tuple(min(1,x*1.7+.02) for x in w[:3])+(1,); L.new(mx.outputs[2],b.inputs['Base Color'])
    else: L.new(col,b.inputs['Base Color'])
    m['gloss']=1-r; return m
def build():
    global CUR; M={k:mat_for(k) for k in COL}; out={}
    for i,(n,f) in enumerate(LIST):
        CUR=[]; info=f()
        for o in CUR: o.data.materials.append(M[o['mat']])
        for o in bpy.context.scene.objects: o.select_set(False)
        for o in CUR: o.select_set(True)
        bpy.context.view_layer.objects.active=CUR[0]; bpy.ops.object.join(); o=bpy.context.view_layer.objects.active; o.name=n; out[n]=(o,info); print(n,sum(len(p.vertices)-2 for p in o.data.polygons))
    return out,M
if __name__=='__main__':
    O,M=build()
    for i,(n,_) in enumerate(LIST): O[n][0].location=(0 if i<4 else -.45+.45*(i-4),0,.55-i*.30 if i<4 else -.72)
    bl.studio(res=(1100,1100),samples=24); bl.camera((3,-.9,.35),(0,-.12,-.05),62) if 0 else bl.camera((-2.6,-1.0,.5),(0,-.12,-.05),58); bl.shot(os.path.abspath('weapons.png'))
