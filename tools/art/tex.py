import numpy as np, math, sys
from PIL import Image, ImageDraw, ImageFilter
from scipy import ndimage as nd
R=np.random.default_rng(7); O='out/'
def noise(n,beta=1.6,lo=1,hi=1e9,seed=None,ax=1.,ay=1.):
    r=np.random.default_rng(seed) if seed is not None else R
    fx=np.fft.fftfreq(n)*n*ax; fy=np.fft.fftfreq(n)*n*ay; k=np.hypot(fx[None],fy[:,None]); k[0,0]=1
    a=np.where((k>=lo)&(k<=hi),k**(-beta),0); a[0,0]=0; f=np.fft.ifft2(np.fft.fft2(r.standard_normal((n,n)))*a).real; f-=f.mean(); return f/f.std()
def n01(x,s=.22): return np.clip(.5+x*s,0,1)
def nrm(h,k):
    gx=(np.roll(h,-1,1)-np.roll(h,1,1))*k; gy=(np.roll(h,-1,0)-np.roll(h,1,0))*k; v=np.stack([-gx,gy,np.ones_like(h)],-1); v/=np.linalg.norm(v,axis=-1,keepdims=True); return v*.5+.5
def save(name,rgb,h=None,k=2.,a=None,q=None):
    im=np.clip(rgb,0,1); 
    if a is not None: im=np.concatenate([im,np.clip(a,0,1)[...,None]],-1)
    Image.fromarray((im*255+.5).astype(np.uint8)).save(O+name+'_d.png',optimize=False)
    if h is not None: Image.fromarray((nrm(h,k)*255+.5).astype(np.uint8)).save(O+name+'_n.png')
C=lambda s:np.array([int(s[i:i+2],16) for i in(1,3,5)])/255.
def mix(a,b,t): t=np.clip(t,0,1)[...,None]; return a*(1-t)+b*t
def sm(x,a,b): t=np.clip((x-a)/(b-a),0,1); return t*t*(3-2*t)
def wrapdraw(n,fn,count,seed=3):
    """Рисует мелкие детали бесшовно: копия на краях."""
    im=Image.new('RGBA',(n*3,n*3),(0,0,0,0)); d=ImageDraw.Draw(im); r=np.random.default_rng(seed)
    for _ in range(count): fn(d,r,n)
    a=np.asarray(im).astype(np.float32)/255; return a[n:2*n,n:2*n]
def grass():
    n=1024; base=mix(C('#3a3a1f'),C('#4c5528'),n01(noise(n,1.4,2,40))); base=mix(base,C('#5e5a35'),sm(noise(n,1.2,3,30),.6,1.8)*.7)
    h=noise(n,.9,8,400)*.25
    S=2; img=Image.new('RGB',(n,n)); lay=np.zeros((n,n,3)); al=np.zeros((n,n)); r=np.random.default_rng(5); him=np.zeros((n,n))
    im=Image.fromarray((np.clip(base,0,1)*255).astype(np.uint8)); hh=Image.fromarray((np.full((n,n),60)).astype(np.uint8)); d=ImageDraw.Draw(im); dh=ImageDraw.Draw(hh)
    pal=[C(x) for x in('#4a5a24','#5d6b2c','#71783a','#3c4b1e','#837f4a','#4f6128','#66702f')]
    for i in range(42000):
        x,y=r.random(2)*n; L=r.uniform(8,26); a=r.normal(-1.57,.9); x2,y2=x+math.cos(a)*L,y+math.sin(a)*L; c=pal[r.integers(7)]*r.uniform(.55,1.15)*(.55+.45*i/42000); t=tuple(int(v*255) for v in np.clip(c,0,1)); w=1+(r.random()<.35)
        for ox in(-n,0,n):
            for oy in(-n,0,n):
                if -30<x+ox<n+30 and -30<y+oy<n+30: d.line((x+ox,y+oy,x2+ox,y2+oy),fill=t,width=w); dh.line((x+ox,y+oy,x2+ox,y2+oy),fill=int(70+150*i/42000+r.integers(30)),width=w)
    c=np.asarray(im)/255.; g=np.asarray(hh)/255.; g=nd.gaussian_filter(g,.7,mode='wrap'); save('grass',c*(.75+.4*g[...,None]),g,2.2)
def dirt():
    n=1024; a=noise(n,1.5,2); b=noise(n,.8,20,500); c=mix(C('#5b4a35'),C('#7d6a4c'),n01(a)); c=mix(c,C('#8f7f62'),sm(b,.8,2.2)*.6); h=a*.10+b*.10
    st=wrapdraw(n,lambda d,r,n:(lambda x,y,s,k:[d.ellipse((x+ox-s,y+oy-s*.75,x+ox+s,y+oy+s*.75),fill=(k,k-8,k-22,255)) for ox in(0,n,2*n) for oy in(0,n,2*n)])(r.random()*n,r.random()*n,r.uniform(1.2,7)*(1 if r.random()<.93 else 2.2),int(r.uniform(90,165))),2600)
    e=nd.distance_transform_edt(np.pad(st[...,3]>.5,32,'wrap'))[32:-32,32:-32]; s=np.sqrt(np.clip(e/6,0,1)); c=mix(c,st[...,:3]*(.62+.5*s[...,None]),(st[...,3]>.5)*1.); save('dirt',c*(1+.10*noise(n,.6,60)[...,None]*.5),nd.gaussian_filter(h+s*1.1,.8,mode='wrap'),1.5)
def plaster():
    n=1024; a=noise(n,1.8,1); b=noise(n,.9,30); st=noise(n,1.6,1,60,ax=.18,ay=1); c=mix(C('#b3a68c'),C('#c9bea6'),n01(a)); c=mix(c,C('#7d705a'),sm(st,.7,2.4)*.55)
    cr=sm(noise(n,1.9,2,300,seed=21),1.15,1.35); br,bh=brickraw(n); c=mix(c,br*.8,cr); edge=np.clip(nd.gaussian_filter(cr,3,mode='wrap')-cr,0,1); c=c*(1-edge[...,None]*.9)
    save('plaster',c*(1+.05*b[...,None]),b*.05+(1-cr)*.9+cr*bh*.5+a*.05,1.8)
def brickraw(n):
    rows,cols=16,8; y,x=np.mgrid[0:n,0:n]/n; wob=noise(n,1.5,3,60,seed=2)*.0012; yy=(y+wob)*rows; row=np.floor(yy); xx=(x+wob)*cols+(row%2)*.5; col=np.floor(xx)%cols; fy=yy-row; fx=xx-np.floor(xx)
    m=np.minimum(np.minimum(fx,1-fx)*2,np.minimum(fy,1-fy)); br=sm(m,.05,.13); rr=np.random.default_rng(4).random((rows+1,cols)); t=rr[row.astype(int)%rows,col.astype(int)]
    c=mix(C('#6e3524'),C('#9a5638'),t); c=mix(c,C('#4c2a22'),(t>.86)*.6); g=noise(n,.9,20,seed=9); c=c*(1+.09*g[...,None]); c=mix(C('#8d8474'),c,br); return c,br+g*.05+t*.12
def brick(): c,h=brickraw(1024); st=noise(1024,1.6,1,40,seed=31); save('brick',mix(c,C('#3b322b'),sm(st,.6,2.4)*.45),nd.gaussian_filter(h,1.,mode='wrap'),2.6)
def concrete():
    n=1024; a=noise(n,1.7,1); b=noise(n,.7,40); st=noise(n,1.6,1,50,ax=.15,ay=1); c=mix(C('#7a786f'),C('#9b988d'),n01(a)); c=mix(c,C('#4f4b43'),sm(st,.8,2.3)*.6); pits=sm(noise(n,.5,60,300,seed=8),2.3,3.); c=c*(1+.04*b[...,None])*(1-.5*pits[...,None])
    y,x=np.mgrid[0:n,0:n]/n; ln=np.minimum(np.abs(((y*2)%1)-.0),1-((y*2)%1)); g=1-sm(ln,.002,.008); c=c*(1-.45*g[...,None]); save('concrete',c,b*.05-pits*.6-g*1.2+a*.04,1.6)
def planks():
    n=1024; k=6; y,x=np.mgrid[0:n,0:n]/n; p=np.floor(x*k); f=x*k-p; r=np.random.default_rng(6); t=r.random(k)[p.astype(int)]; gr=np.zeros((n,n))
    for i in range(k): q=noise(n,1.2,2,ax=.09,ay=1.6,seed=40+i) if 0 else noise(n,1.15,1,ax=.10,ay=2.5,seed=40+i); gr=np.where(p==i,q,gr)
    c=mix(C('#5d4630'),C('#8a6c4a'),n01(gr,.25)*.7+t*.3); c=mix(c,C('#6f6a60'),n01(noise(n,1.6,1,30,seed=77),.3)*.5); e=sm(np.minimum(f,1-f),.012,.035); c=c*(.25+.75*e[...,None]); nl=np.zeros((n,n))
    for i in range(k):
        for yy in(.06,.56,.94):
            for dx in(.25,.75): d=np.hypot((x*k-i-dx)*n/k,(y-yy)*n); nl=np.maximum(nl,sm(-d,-6,-4))
    c=c*(1-.65*nl[...,None]); save('planks',c,e*1.2+gr*.08-nl*.4,2.)
def metal():
    n=1024; y,x=np.mgrid[0:n,0:n]/n; w=np.sin(x*2*np.pi*12); h=np.sign(w)*np.abs(w)**.6; a=noise(n,1.7,1,seed=51); st=noise(n,1.5,1,80,ax=.12,ay=1.4,seed=52); c=np.ones((n,n,3))*C('#c2c4c2')*(.80+.14*h[...,None])*(1+.05*a[...,None]); ru=sm(st+a*.7,1.0,2.0); c=mix(c,mix(C('#5e3019'),C('#8f4f28'),n01(noise(n,1.,10,seed=5))),ru*.9); save('metal',c,h*2.2-ru*.15+noise(n,.8,30,seed=3)*.04*ru,1.6)
def bark():
    n=512; a=noise(n,1.3,3,ax=.55,ay=2.6,seed=61); r=np.abs(a); c=mix(C('#2f2720'),C('#6f6152'),sm(r,.05,1.1)); c=mix(c,C('#565c3a'),sm(noise(n,1.6,1,20,seed=62),.7,2)*.5); save('bark',c*(1+.1*noise(n,.7,20,seed=63)[...,None]),nd.gaussian_filter(np.minimum(r,1.4),1,mode='wrap'),3.)
def rock():
    n=1024; a=noise(n,1.9,2,seed=71); b=noise(n,1.1,8,seed=72); cr=1-sm(np.abs(noise(n,1.6,3,80,seed=73)),.0,.10); c=mix(C('#5d5a53'),C('#8c877b'),n01(a*.5+b*.5,.3)); c=mix(c,C('#4d5236'),sm(noise(n,1.7,2,60,seed=74),.7,1.7)*.55); c=c*(1-.55*cr[...,None]); save('rock',c,a*.35+b*.18-cr*.9,2.2)
def canvas():
    n=512; y,x=np.mgrid[0:n,0:n]; w=(np.sin(x*2*np.pi*64/n)*np.sin(y*2*np.pi*64/n)); a=noise(n,1.7,1,seed=81); c=mix(C('#8a7a56'),C('#a3936c'),n01(a))*(1+.08*w[...,None]); c=mix(c,C('#5f5239'),sm(noise(n,1.6,1,40,seed=82),.6,2)*.6); save('canvas',c,w*.35+a*.25,1.5)
def window():
    W,H=512,640; im=Image.new('RGBA',(W,H),(0,0,0,0)); d=ImageDraw.Draw(im); y,x=np.mgrid[0:H,0:W]; g=noise(1024,1.8,1,seed=91)[:H,:W]; c=mix(C('#141b20'),C('#46555c'),sm(H-y+x*.7+g*50,150,900)); sm_=np.full((H,W),.93)
    cur=(x%256<70)|(x%256>200); c=mix(c,C('#57524a')*(.6+.4*np.sin(x*.25))[...,None],cur*.35); f=C('#d8d3c6'); m=np.zeros((H,W)); 
    for a,b in((0,34),(W//2-15,W//2+15),(W-34,W)): m[:,a:b]=1
    for a,b in((0,34),(int(H*.30)-11,int(H*.30)+11),(H-38,H)): m[a:b]=1
    e=nd.gaussian_filter(m,3); fr=f*(.75+.25*n01(noise(1024,1.2,3,seed=92)[:H,:W]))[...,None]*(.55+.45*e)[...,None]; c=mix(c,fr,m); 
    dirt_=nd.gaussian_filter(m,14)*(1-m); c=c*(1-.55*dirt_[...,None]); im=np.concatenate([np.clip(c,0,1),np.where(m>.5,.25,.93)[...,None]],-1); Image.fromarray((im*255).astype(np.uint8)).resize((512,512),Image.LANCZOS).save(O+'window_d.png'); h=nd.gaussian_filter(m,1.6); Image.fromarray((nrm(h,2)*255).astype(np.uint8)).resize((512,512)).save(O+'window_n.png')
def door():
    W,H=512,1024; y,x=np.mgrid[0:H,0:W]; g=noise(1024,1.2,1,ax=.12,ay=2.2,seed=95)[:H,:W]; c=mix(C('#3f4a3c'),C('#5a6853'),n01(g)); h=np.ones((H,W))
    for a,b,q,r in((70,235,90,430),(277,442,90,430),(70,235,520,930),(277,442,520,930)): 
        m=(x>a)&(x<b)&(y>q)&(y<r); dd=nd.distance_transform_edt(m); h=np.where(m,1-.8*sm(dd,0,16)+.5*sm(dd,26,42),h)
    ch=sm(noise(1024,1.6,2,seed=96)[:H,:W],1.3,1.6); c=mix(c,C('#75604a'),ch*.8); gy=np.gradient(nd.gaussian_filter(h,1.5),axis=0); c=c*(1+gy*5)[...,None].clip(.4,1.5); k=np.hypot(x-455,y-500)<17; c=np.where(k[...,None],C('#b39a5a'),c); e=np.minimum(np.minimum(x,W-1-x),np.minimum(y,H-1-y)); c=c*(.35+.65*sm(e,0,14))[...,None]; Image.fromarray((np.clip(c,0,1)*255).astype(np.uint8)).resize((512,512),Image.LANCZOS).save(O+'door_d.png'); Image.fromarray((nrm(nd.gaussian_filter(h,1.5),3)*255).astype(np.uint8)).resize((512,512)).save(O+'door_n.png')
def leafcard(name,kind,n=512,seed=1):
    S=2; N=n*S; im=Image.new('RGBA',(N,N),(0,0,0,0)); d=ImageDraw.Draw(im); r=np.random.default_rng(seed)
    if kind=='leaf':
        def twig(x,y,a,L,w,dep):
            x2,y2=x+math.cos(a)*L,y+math.sin(a)*L; d.line((x,y,x2,y2),fill=(74,62,46,255),width=max(2,int(w)))
            if dep:
                for i in range(4): t=.35+.65*i/3; twig(x+(x2-x)*t,y+(y2-y)*t,a+(-1)**i*r.uniform(.45,.95),L*r.uniform(.42,.60),w*.55,dep-1)
            for i in range(16 if dep else 13): t=r.uniform(.15,1.05); leaf(x+(x2-x)*t,y+(y2-y)*t,a+r.normal(0,1.0),r.uniform(40,66)*S/2)
        def leaf(x,y,a,L):
            pts=[]; b=r.uniform(.34,.48)
            for k in range(13): t=k/12; pts.append((t*L,math.sin(math.pi*t**.75)*L*b*.62))
            for k in range(12,-1,-1): t=k/12; pts.append((t*L,-math.sin(math.pi*t**.75)*L*b*.62))
            ca,sa=math.cos(a),math.sin(a); s=r.uniform(.62,1.15); q=r.random(); c=(1-q)*C('#4a5e24')+q*C('#7d8436'); c=np.clip(c*s,0,1); p=[(x+u*ca-v*sa,y+u*sa+v*ca) for u,v in pts]; d.polygon(p,fill=tuple(int(v*255) for v in c)+(255,)); d.line((x,y,x+L*ca,y+L*sa),fill=tuple(int(v*210) for v in c)+(255,),width=2)
        twig(N*.5,N*.985,-math.pi/2,N*.52,9,2); [twig(N*.5,N*(.80-.09*i),-math.pi/2+(-1)**i*r.uniform(.55,1.0),N*r.uniform(.26,.36),6,1) for i in range(6)]
    elif kind=='pine':
        def needles(x,y,x2,y2,L):
            m=int(math.hypot(x2-x,y2-y)/2.6)
            for i in range(m):
                t=i/m; a=math.atan2(y2-y,x2-x)
                for s in(-1,1):
                    b=a+s*r.uniform(.5,1.05); l=L*r.uniform(.7,1.1)*(1-.4*t); q=r.uniform(.5,1.15); c=((1-(k:=r.random()))*C('#2c4220')+k*C('#56683a'))*q; d.line((x+(x2-x)*t,y+(y2-y)*t,x+(x2-x)*t+math.cos(b)*l,y+(y2-y)*t+math.sin(b)*l),fill=tuple(int(min(1,v)*255) for v in c)+(255,),width=3)
        d.line((N*.5,N*.99,N*.5,N*.06),fill=(70,56,42,255),width=9); needles(N*.5,N*.95,N*.5,N*.04,44)
        for i in range(13):
            t=.10+.80*i/12; y=N*(.97-.90*t); l=N*.44*(1-t)**.75+20
            for s in(-1,1): x2=N*.5+s*l; y2=y-l*.42; d.line((N*.5,y,x2,y2),fill=(66,52,40,255),width=5); needles(N*.5,y,x2,y2,36)
    else:  # трава
        for i in range(150):
            x=N*r.uniform(.12,.88); L=N*r.uniform(.35,.93)*(1-abs(x/N-.5)*.9); w=r.uniform(5,11); b=r.normal(0,.22)*L; q=r.random(); c=((1-q)*C('#4c5b26')+q*C('#8a8450'))*r.uniform(.6,1.1); m=14; lt=[];rt=[]
            for k in range(m+1): t=k/m; cx=x+b*t*t; cy=N-L*t; ww=w*(1-t)**.7; lt.append((cx-ww,cy)); rt.append((cx+ww,cy))
            d.polygon(lt+rt[::-1],fill=tuple(int(min(1,v)*255) for v in c)+(255,))
    a=np.asarray(im).astype(np.float32)/255; A=a[...,3]; rgb=a[...,:3]
    # цвет растекается под прозрачные места, чтобы не было светлой каймы
    ix=nd.distance_transform_edt(A<.5,return_distances=False,return_indices=True); rgb=rgb[ix[0],ix[1]]; o=np.concatenate([rgb,A[...,None]],-1); Image.fromarray((o*255).astype(np.uint8)).resize((n,n),Image.BOX).save(O+name+'_d.png')
def sprites():
    n=256; y,x=np.mgrid[0:n,0:n]/(n-1)*2-1; r=np.hypot(x,y); w=lambda a,name:Image.fromarray((np.clip(np.stack([np.ones((n,n))]*3+[a],-1),0,1)*255).astype(np.uint8)).save(O+name+'.png')
    w(np.clip(1-r,0,1)**2,'fx_soft'); t=np.arctan2(y,x); q=np.random.default_rng(3); s=np.zeros((n,n))
    for k in range(9): a0=q.uniform(-math.pi,math.pi); L=q.uniform(.55,1.); dd=np.abs((t-a0+math.pi)%(2*math.pi)-math.pi); s=np.maximum(s,np.clip(1-dd/(.16*(1-r/L).clip(0,1)+.02),0,1)*np.clip(1-r/L,0,1)**.7)
    w(np.clip(s+np.clip(1-r/.42,0,1)**1.2*1.5,0,1),'fx_flash'); m=noise(256,1.7,2,seed=12); w(np.clip(1-r,0,1)**1.1*np.clip(.55+m*.35,0,1)*1.3,'fx_smoke')
    h=np.clip(1-np.abs(r)/.30,0,1); c=sm(noise(256,1.4,4,seed=14)*.12+ .30-r,0,.10); rgb=np.stack([np.where(r<.13,.05,.42)]*3,-1); Image.fromarray((np.clip(np.concatenate([rgb,c[...,None]*(.95)],-1),0,1)*255).astype(np.uint8)).resize((64,64)).save(O+'fx_hole.png')
G=dict(grass=grass,dirt=dirt,plaster=plaster,brick=brick,concrete=concrete,planks=planks,metal=metal,bark=bark,rock=rock,canvas=canvas,window=window,door=door,leaf=lambda:leafcard('leaf','leaf',seed=2),pine=lambda:leafcard('pine','pine',seed=3),blades=lambda:leafcard('blades','grass',seed=4),sprites=sprites)
for a in sys.argv[1:]: G[a](); print(a)
