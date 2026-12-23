import numpy as np
from model import deform, coords, getw
def dump(o,path,skin=True):
    deform(o,'TRIANGULATE',quad_method='BEAUTY'); m=o.data; m.calc_loop_triangles(); uvl=m.uv_layers['Atlas']; m.calc_tangents(uvmap='Atlas'); part=np.array([a.value for a in m.attributes['part'].data])
    key={}; vv=[]; tri=[]
    for t in m.loop_triangles:
        f=[]
        for li in t.loops:
            l=m.loops[li]; uv=uvl.data[li].uv; k=(l.vertex_index,round(uv[0],5),round(uv[1],5),tuple(round(x,2) for x in l.normal))
            if k not in key: key[k]=len(vv); vv.append((l.vertex_index,l.normal[:],l.tangent[:],l.bitangent_sign,uv[:]))
            f.append(key[k])
        tri.append(f)
    vi=np.array([x[0] for x in vv]); d=dict(co=coords(o)[vi],n=np.array([x[1] for x in vv]),t=np.array([x[2] for x in vv]),bs=np.array([x[3] for x in vv]),uv=np.array([x[4] for x in vv]),tri=np.array(tri),part=part[vi]); np.savez(path,**d); print(path,len(vv),len(tri))
