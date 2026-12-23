import bpy, numpy as np, math
from mathutils import Vector
def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
def to_bl(v):  # MakeHuman: Y вверх, дециметры, лицом к +Z -> Blender: Z вверх, метры, лицом к -Y
    return np.stack([v[:,0], -v[:,2], v[:,1]],1)*0.1
def mesh(name, v, faces, fuv, uv, keep=None):
    m=bpy.data.meshes.new(name)
    if keep is not None:
        k=[i for i,f in enumerate(faces) if all(keep[j] for j in f)]
        faces=[faces[i] for i in k]; fuv=[fuv[i] for i in k]
    m.from_pydata([tuple(x) for x in to_bl(v)],[],[tuple(int(j) for j in f) for f in faces])
    l=m.uv_layers.new(name="UVMap")
    l.data.foreach_set("uv", np.concatenate([uv[list(f)] for f in fuv]).astype(np.float32).ravel())
    m.polygons.foreach_set("use_smooth",[True]*len(m.polygons)); m.update()
    o=bpy.data.objects.new(name,m); bpy.context.scene.collection.objects.link(o); return o
def mat(name, img=None, normal=None, color=(1,1,1,1), rough=.8, metal=0, alpha=False, nstr=1):
    m=bpy.data.materials.new(name); m.use_nodes=True; nt=m.node_tree; b=nt.nodes["Principled BSDF"]
    b.inputs["Roughness"].default_value=rough; b.inputs["Metallic"].default_value=metal; b.inputs["Base Color"].default_value=color
    if img:
        t=nt.nodes.new("ShaderNodeTexImage"); t.image=bpy.data.images.load(str(img),check_existing=True)
        nt.links.new(t.outputs["Color"],b.inputs["Base Color"])
        if alpha: nt.links.new(t.outputs["Alpha"],b.inputs["Alpha"])
    if normal:
        t=nt.nodes.new("ShaderNodeTexImage"); t.image=bpy.data.images.load(str(normal),check_existing=True); t.image.colorspace_settings.name="Non-Color"
        n=nt.nodes.new("ShaderNodeNormalMap"); n.inputs["Strength"].default_value=nstr
        nt.links.new(t.outputs["Color"],n.inputs["Color"]); nt.links.new(n.outputs["Normal"],b.inputs["Normal"])
    return m
def studio(cams=None, res=(500,900), samples=24, bg=(.55,.6,.68)):
    s=bpy.context.scene; s.render.engine="CYCLES"; s.cycles.samples=samples; s.cycles.use_denoising=True
    s.cycles.max_bounces=4; s.render.resolution_x,s.render.resolution_y=res; s.render.image_settings.file_format="PNG"
    s.view_settings.view_transform="AgX" 
    w=bpy.data.worlds.new("w"); s.world=w; w.use_nodes=True; w.node_tree.nodes["Background"].inputs[0].default_value=(*bg,1); w.node_tree.nodes["Background"].inputs[1].default_value=.9
    l=bpy.data.lights.new("sun","SUN"); l.energy=3.2; l.angle=.05; l.color=(1,.93,.82); o=bpy.data.objects.new("sun",l); o.rotation_euler=(math.radians(50),0,math.radians(35)); s.collection.objects.link(o)
def camera(pos, look, lens=50):
    s=bpy.context.scene; c=bpy.data.objects.get("cam")
    if not c:
        c=bpy.data.objects.new("cam",bpy.data.cameras.new("cam")); s.collection.objects.link(c); s.camera=c
    c.data.lens=lens; c.location=pos; c.rotation_euler=(Vector(look)-Vector(pos)).to_track_quat("-Z","Y").to_euler()
def shot(path): bpy.context.scene.render.filepath=str(path); bpy.ops.render.render(write_still=True)
