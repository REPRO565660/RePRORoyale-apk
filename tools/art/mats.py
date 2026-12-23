import bpy, bl, model
from model import T
def nodes(m): return m.node_tree.nodes, m.node_tree.links, m.node_tree.nodes['Principled BSDF']
def lin(h): 
    c=[int(h[i:i+2],16)/255 for i in(1,3,5)]; return tuple((x/12.92 if x<=.04045 else ((x+.055)/1.055)**2.4) for x in c)+(1,)
def camo_group(name,cols,scale=1):
    g=bpy.data.node_groups.new(name,'ShaderNodeTree'); g.interface.new_socket('Color',in_out='OUTPUT',socket_type='NodeSocketColor')
    N,L=g.nodes,g.links; out=N.new('NodeGroupOutput'); tc=N.new('ShaderNodeTexCoord'); prev=None
    for i,(c,sc,th,seed,dist) in enumerate(cols):
        if prev is None:
            r=N.new('ShaderNodeRGB'); r.outputs[0].default_value=lin(c); prev=r.outputs[0]; continue
        mp=N.new('ShaderNodeMapping'); mp.inputs['Location'].default_value=(seed*3.1,seed*1.7,seed*2.3); mp.inputs['Scale'].default_value=(1,1,1.55); L.new(tc.outputs['Object'],mp.inputs[0])
        n=N.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value=sc*scale; n.inputs['Detail'].default_value=3; n.inputs['Roughness'].default_value=.55; n.inputs['Distortion'].default_value=dist; L.new(mp.outputs[0],n.inputs['Vector'])
        mr=N.new('ShaderNodeMapRange'); mr.inputs['From Min'].default_value=th; mr.inputs['From Max'].default_value=th+.012; L.new(n.outputs[0],mr.inputs[0])
        mx=N.new('ShaderNodeMix'); mx.data_type='RGBA'; L.new(mr.outputs[0],mx.inputs[0]); L.new(prev,mx.inputs[6]); mx.inputs[7].default_value=lin(c); prev=mx.outputs[2]
    L.new(prev,out.inputs[0]); return g
THEMES={
 'green':dict(camo=[('#5d6143',0,0,0,0),('#3c4730',7,.50,1,.6),('#6f5f43',8,.57,2,.6),('#23281d',10,.615,3,.8)],vest='#4a4d38',gear='#54553d',gear2='#3a3b2c',helmet='#4c5038',cloth='#20221d',glove='#2a2b26',boot='#5a4a36'),
 'tan':dict(camo=[('#9c8a66',0,0,0,0),('#7d6d4c',7,.50,4,.6),('#b7a67f',8,.57,5,.6),('#5a4c36',10,.63,6,.8)],vest='#85734f',gear='#8f7c57',gear2='#665840',helmet='#94835f',cloth='#4c4232',glove='#5b4d38',boot='#7a6446'),
 'black':dict(camo=[('#2f3338',0,0,0,0),('#24272c',7,.50,7,.6),('#3b4046',8,.58,8,.6),('#181a1e',10,.62,9,.8)],vest='#1d1f22',gear='#26292d',gear2='#17181a',helmet='#1f2124',cloth='#121314',glove='#151617',boot='#141414')}
def cloth(name,color=None,group=None,img=None,nrm=None,gain=1.6,rough=.9,bump=.35,wear=.25,molle=False):
    m=bl.mat(name,normal=nrm,rough=rough); N,L,b=nodes(m)
    if group: c=N.new('ShaderNodeGroup'); c.node_tree=group; col=c.outputs[0]
    else: c=N.new('ShaderNodeRGB'); c.outputs[0].default_value=lin(color); col=c.outputs[0]
    tc=N.new('ShaderNodeTexCoord')
    if img:   # складки и швы с фото ткани
        t=N.new('ShaderNodeTexImage'); t.image=bpy.data.images.load(str(img),check_existing=True)
        bw=N.new('ShaderNodeRGBToBW'); L.new(t.outputs[0],bw.inputs[0]); mul=N.new('ShaderNodeMath'); mul.operation='MULTIPLY_ADD'; mul.inputs[1].default_value=gain; mul.inputs[2].default_value=.38; mul.use_clamp=False; L.new(bw.outputs[0],mul.inputs[0])
        mx=N.new('ShaderNodeVectorMath'); mx.operation='SCALE'; L.new(col,mx.inputs[0]); L.new(mul.outputs[0],mx.inputs['Scale']); col=mx.outputs[0]
    # лёгкая грязь и потёртости
    n=N.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value=22; n.inputs['Detail'].default_value=6; L.new(tc.outputs['Object'],n.inputs['Vector'])
    r=N.new('ShaderNodeMapRange'); r.inputs['From Min'].default_value=.3; r.inputs['From Max'].default_value=.7; r.inputs['To Min'].default_value=1-wear; r.inputs['To Max'].default_value=1+wear; L.new(n.outputs[0],r.inputs[0])
    s=N.new('ShaderNodeVectorMath'); s.operation='SCALE'; L.new(col,s.inputs[0]); L.new(r.outputs[0],s.inputs['Scale']); L.new(s.outputs[0],b.inputs['Base Color'])
    hm=None
    if molle:   # горизонтальные стропы и вертикальные прострочки
        sp=N.new('ShaderNodeSeparateXYZ'); L.new(tc.outputs['Object'],sp.inputs[0])
        def band(sock,per,lo):
            d=N.new('ShaderNodeMath'); d.operation='DIVIDE'; d.inputs[1].default_value=per; L.new(sock,d.inputs[0]); f=N.new('ShaderNodeMath'); f.operation='FRACT'; L.new(d.outputs[0],f.inputs[0])
            r1=N.new('ShaderNodeMapRange'); r1.inputs['From Min'].default_value=lo; r1.inputs['From Max'].default_value=lo+.07; L.new(f.outputs[0],r1.inputs[0])
            r2=N.new('ShaderNodeMapRange'); r2.inputs['From Min'].default_value=1; r2.inputs['From Max'].default_value=.93; L.new(f.outputs[0],r2.inputs[0])
            q=N.new('ShaderNodeMath'); q.operation='MULTIPLY'; L.new(r1.outputs[0],q.inputs[0]); L.new(r2.outputs[0],q.inputs[1]); return q.outputs[0]
        hz=band(sp.outputs[2],.040,.34); vx=band(sp.outputs[0],.038,.06)
        q=N.new('ShaderNodeMath'); q.operation='MULTIPLY'; L.new(hz,q.inputs[0]); L.new(vx,q.inputs[1]); hm=q.outputs[0]
        r3=N.new('ShaderNodeMapRange'); r3.inputs['To Min'].default_value=.74; r3.inputs['To Max'].default_value=1.08; L.new(hm,r3.inputs[0])
        s2=N.new('ShaderNodeVectorMath'); s2.operation='SCALE'; L.new(s.outputs[0],s2.inputs[0]); L.new(r3.outputs[0],s2.inputs['Scale']); L.new(s2.outputs[0],b.inputs['Base Color'])
        bp0=N.new('ShaderNodeBump'); bp0.inputs['Strength'].default_value=.8; bp0.inputs['Distance'].default_value=.004; L.new(hm,bp0.inputs['Height'])
    if bump and not nrm:
        w=N.new('ShaderNodeTexNoise'); w.inputs['Scale'].default_value=160; L.new(tc.outputs['Object'],w.inputs['Vector']); bp=N.new('ShaderNodeBump'); bp.inputs['Strength'].default_value=bump; bp.inputs['Distance'].default_value=.002; L.new(w.outputs[0],bp.inputs['Height']); (L.new(bp0.outputs[0],bp.inputs['Normal']) if molle else None); L.new(bp.outputs[0],b.inputs['Normal'])
    return m
def assign(P,theme):
    t=THEMES[theme]; g=camo_group('camo_'+theme,t['camo'])
    A=lambda o,m:(o.data.materials.clear(),o.data.materials.append(m))
    A(P['suit'],cloth('suit',group=g,img=T/'outfit_male_casualsuit01_solid.jpg' if 0 else T/'outfit_male_casualsuit01.jpg',nrm=T/'outfit_male_casualsuit01_normal.jpg',gain=5.0,wear=.12))
    A(P['boots'],cloth('boots',t['boot'],img=T/'outfit_shoes03.jpg',gain=6,rough=.6,wear=.2))
    A(P['hands'],cloth('glove',t['glove'],wear=.3)); A(P['vest'],cloth('vest0',t['vest'],molle=True)); A(P['eyes'],bl.mat('eyes',T/'eyes_brown.png',rough=.1))
    # голова: кожа вокруг глаз, остальное - балаклава
    m=cloth('head',t['cloth'],wear=.25); N,L,b=nodes(m); cl=b.inputs['Base Color'].links[0].from_socket
    im=N.new('ShaderNodeTexImage'); im.image=bpy.data.images.load(str(T/'skin_middleage_caucasian_male.jpg'),check_existing=True)
    tc=N.new('ShaderNodeTexCoord'); sp=N.new('ShaderNodeSeparateXYZ'); L.new(tc.outputs['Object'],sp.inputs[0]); ez,ey=P['eyez'],P['eyey']
    def ramp(sock,a_,b_):
        r=N.new('ShaderNodeMapRange'); r.inputs['From Min'].default_value=a_; r.inputs['From Max'].default_value=b_; L.new(sock,r.inputs[0]); return r.outputs[0]
    def mul(x,y): q=N.new('ShaderNodeMath'); q.operation='MULTIPLY'; L.new(x,q.inputs[0]); L.new(y,q.inputs[1]); return q.outputs[0]
    ab=N.new('ShaderNodeMath'); ab.operation='ABSOLUTE'; L.new(sp.outputs[0],ab.inputs[0])
    k=mul(mul(ramp(sp.outputs[2],ez-.019,ez-.016),ramp(sp.outputs[2],ez+.034,ez+.031)),mul(ramp(ab.outputs[0],.058,.054),ramp(sp.outputs[1],ey+.052,ey+.048)))
    mx=N.new('ShaderNodeMix'); mx.data_type='RGBA'; L.new(k,mx.inputs[0]); L.new(cl,mx.inputs[6]); L.new(im.outputs[0],mx.inputs[7]); L.new(mx.outputs[2],b.inputs['Base Color'])
    A(P['head'],m)
    M={k:cloth(k,t[k],molle=k in('vest','gear')) for k in('vest','gear','gear2','helmet')}; M['black']=cloth('black','#141516',rough=.5,wear=.15); M['lens']=cloth('lens','#0b0d10',rough=.12,wear=0,bump=0)
    for o,mt,_ in P['gear']: A(o,M[mt])
