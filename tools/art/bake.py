"""LOD, единый атлас, запекание цвета/нормалей/AO, экспорт данных в формат игры."""
import sys; sys.path.insert(0,'.')
import bl, bpy, numpy as np, json, time; bl.reset()
import model, mats
from model import *
RES=int(sys.argv[1]) if len(sys.argv)>1 else 1024; OUT='out/'; import os; os.makedirs(OUT,exist_ok=True)
P=model.build(); mats.assign(P,'green')
R=dict(suit=.30,boots=.24,head=.24,hands=.30,vest=.8)
for k,r in R.items(): deform(P[k],'DECIMATE',ratio=r)
for o,_,mode in P['gear']:
    if o.name.startswith(('gstrap','belt','helmet')): deform(o,'DECIMATE',ratio=.55)
    if mode: nearw(o,P['suit'],mode)
    if not o.data.materials: raise SystemExit(o.name)
objs=[P[k] for k in('suit','boots','head','hands','eyes','vest')]+[g[0] for g in P['gear']]
tag={}
for o in objs:
    a=o.data.attributes.new('part','INT','POINT'); part={'hands':1,'suit':2}.get(o.name,3 if o in(P['head'],P['eyes']) else 0); a.data.foreach_set('value',[part]*len(o.data.vertices))
for o in bpy.context.scene.objects: o.select_set(False)
for o in objs: o.select_set(True)
# развёртка снаряжения
bpy.context.view_layer.objects.active=P['suit']; bpy.ops.object.join(); S=P['suit']; S.name='Soldier'
me=S.data; print('LOD0 tris',sum(len(p.vertices)-2 for p in me.polygons))
at=me.uv_layers.new(name='Atlas'); me.uv_layers.active=at
bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='SELECT')
bpy.ops.uv.smart_project(angle_limit=math.radians(62),island_margin=.002,area_weight=.3,correct_aspect=False,scale_to_bounds=False)
bpy.ops.uv.select_all(action='SELECT'); bpy.ops.uv.average_islands_scale(); bpy.ops.uv.pack_islands(margin=.0025,rotate=True)
bpy.ops.object.mode_set(mode='OBJECT')
me.uv_layers['UVMap'].active_render=True
sc=bpy.context.scene; sc.render.engine='CYCLES'; sc.cycles.use_denoising=False
def bake(kind,img,samples,**k):
    for m in me.materials:
        nt=m.node_tree; n=nt.nodes.get('BK') or nt.nodes.new('ShaderNodeTexImage'); n.name='BK'; n.image=img; nt.nodes.active=n
        for x in nt.nodes: x.select=(x==n)
    # старые узлы картинок читают исходную UV
    sc.cycles.samples=samples; me.uv_layers.active=me.uv_layers['Atlas']; t=time.time()
    bpy.ops.object.bake(type=kind,margin=8,use_clear=True,**k); print(kind,round(time.time()-t,1),flush=True)
def px(img): a=np.empty(RES*RES*4,np.float32); img.pixels.foreach_get(a); return a.reshape(RES,RES,4)
def new(n,cs): i=bpy.data.images.new(n,RES,RES,alpha=False,float_buffer=False); i.colorspace_settings.name=cs; return i
for o in bpy.context.scene.objects: o.select_set(False)
S.select_set(True); bpy.context.view_layer.objects.active=S
w=bpy.data.worlds.new('w'); sc.world=w
ao=new('ao','Non-Color'); bake('AO',ao,24); A=px(ao)[...,:1]
ro=new('ro','Non-Color'); bake('ROUGHNESS',ro,1); G_=1-px(ro)[...,:1]
nm=new('nm','Non-Color'); bake('NORMAL',nm,4,normal_space='TANGENT'); nm.filepath_raw=OUT+'soldier_n.png'; nm.file_format='PNG'; nm.save()
from collections import OrderedDict
names=[m.name for m in me.materials]
def save(theme):
    c=new('c_'+theme,'sRGB'); bake('DIFFUSE',c,4,pass_filter={'COLOR'}); a=px(c); a[...,:3]*=np.clip(A,0,1)**1.0*.62+.38; a[...,3:]=G_; c=bpy.data.images.new('o_'+theme,RES,RES,alpha=True); c.alpha_mode='CHANNEL_PACKED'; c.pixels.foreach_set(a.ravel()); c.filepath_raw=OUT+f'soldier_{theme}.png'; c.file_format='PNG'; c.save()
save('green')
mats_green=list(me.materials)
# другие расцветки: те же слоты, меняем цвета в узлах
for theme in('tan','black'):
    t=mats.THEMES[theme]; g=mats.camo_group('camo2_'+theme,t['camo'])
    base={'suit':None,'boots':t['boot'],'glove':t['glove'],'vest0':t['vest'],'vest':t['vest'],'gear':t['gear'],'gear2':t['gear2'],'helmet':t['helmet'],'head':t['cloth']}
    for m in me.materials:
        n0=m.name.split('.')[0]
        if n0 not in base: continue
        for n in m.node_tree.nodes:
            if n0=='suit' and n.type=='GROUP': n.node_tree=g
            if n.type=='RGB' and base[n0]: n.outputs[0].default_value=mats.lin(base[n0])
    save(theme)
# --- LOD и данные
def dump(o,name):
    deform(o,'TRIANGULATE',quad_method='BEAUTY'); m=o.data; m.calc_loop_triangles(); uvl=m.uv_layers['Atlas']; m.calc_tangents(uvmap='Atlas')
    W_=getw(o); part=np.array([a.value for a in m.attributes['part'].data])
    key={}; vv=[]; tri=[]
    for t in m.loop_triangles:
        f=[]
        for li in t.loops:
            l=m.loops[li]; uv=uvl.data[li].uv; k=(l.vertex_index,round(uv[0],5),round(uv[1],5),tuple(round(x,2) for x in l.normal))
            if k not in key: key[k]=len(vv); vv.append((l.vertex_index,l.normal[:],l.tangent[:],l.bitangent_sign,uv[:]))
            f.append(key[k])
        tri.append(f)
    vi=np.array([x[0] for x in vv]); co=coords(o)[vi]; nr=np.array([x[1] for x in vv]); tg=np.array([x[2] for x in vv]); bs=np.array([x[3] for x in vv]); uv=np.array([x[4] for x in vv])
    w=W_[vi]; ix=np.argsort(-w,1)[:,:4]; ww=np.take_along_axis(w,ix,1); ww/=ww.sum(1,keepdims=True)
    np.savez(OUT+name+'.npz',co=co,n=nr,t=tg,bs=bs,uv=uv,bi=ix,bw=ww,tri=np.array(tri),part=part[vi]); print(name,len(vv),len(tri))
dump(S,'lod0')
for i,r in((1,.30),(2,.085)):
    o=S.copy(); o.data=S.data.copy(); sc.collection.objects.link(o); deform(o,'DECIMATE',ratio=r); dump(o,f'lod{i}')
np.savez(OUT+'skel.npz',names=np.array(NAMES),parent=np.array([NAMES.index(p) if p else -1 for _,p,_,_ in SK]),head=np.array([J[a] for _,_,a,_ in SK]),tail=np.array([J[b] for _,_,_,b in SK]),sole=P['sole'],eye=np.array([0,P['eyey'],P['eyez']]))
bpy.ops.wm.save_as_mainfile(filepath=os.path.abspath(OUT+'soldier.blend'))
