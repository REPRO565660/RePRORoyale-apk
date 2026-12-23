import sys; sys.path.insert(0,'.')
import bl, bpy, numpy as np, math, json, time; bl.reset()
import weapons; from weapons import *
from model import coords
RES=1024; OUT='out/'; import os; os.makedirs(OUT,exist_ok=True)
O,M=build(); sc=bpy.context.scene
info={n:i for n,(o,i) in O.items()}
for i,(n,_) in enumerate(LIST): O[n][0].location=(i*3,0,0)       # чтобы AO не смешивался
for o in sc.objects: o.select_set(o in [x[0] for x in O.values()])
bpy.context.view_layer.objects.active=O['rifle'][0]
for n,(o,_) in O.items():
    a=o.data.attributes.new('part','INT','POINT'); a.data.foreach_set('value',[[x for x,_ in LIST].index(n)]*len(o.data.vertices))
bpy.ops.object.transform_apply(location=True); bpy.ops.object.join(); S=bpy.context.view_layer.objects.active; me=S.data
at=me.uv_layers.new(name='Atlas'); me.uv_layers.active=at
bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='SELECT'); bpy.ops.uv.smart_project(angle_limit=math.radians(66),island_margin=.001); bpy.ops.uv.select_all(action='SELECT'); bpy.ops.uv.average_islands_scale(); bpy.ops.uv.pack_islands(margin=.0015,rotate=True); bpy.ops.object.mode_set(mode='OBJECT')
sc.render.engine='CYCLES'; sc.cycles.use_denoising=False; sc.world=bpy.data.worlds.new('w')
def bake(kind,s,cs='Non-Color',**k):
    i=bpy.data.images.new(kind,RES,RES,alpha=False); i.colorspace_settings.name=cs
    for m in me.materials: nt=m.node_tree; n=nt.nodes.get('BK') or nt.nodes.new('ShaderNodeTexImage'); n.name='BK'; n.image=i; nt.nodes.active=n
    sc.cycles.samples=s; t=time.time(); bpy.ops.object.bake(type=kind,margin=6,use_clear=True,**k); print(kind,round(time.time()-t,1),flush=True)
    a=np.empty(RES*RES*4,np.float32); i.pixels.foreach_get(a); return a.reshape(RES,RES,4)
ao=bake('AO',20)[...,:1]; r=bake('ROUGHNESS',1)[...,:1]; c=bake('DIFFUSE',4,'sRGB',pass_filter={'COLOR'})
im=bpy.data.images.new('o',RES,RES,alpha=True); im.alpha_mode='CHANNEL_PACKED'; a=np.concatenate([c[...,:3]*(np.clip(ao,0,1)*.6+.4),1-r],-1).astype(np.float32); im.pixels.foreach_set(a.ravel()); im.filepath_raw=OUT+'weapons_d.png'; im.file_format='PNG'; im.save()
from bake_dump import dump
dump(S,OUT+'weapons.npz',None); json.dump(info,open(OUT+'weapons.json','w'))
