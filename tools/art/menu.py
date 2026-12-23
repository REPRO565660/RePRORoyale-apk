"""Иконка приложения и главный экран из картинки src/cover.jpg.
Запуск: python menu.py ПАПКА_СО_ШРИФТАМИ (oswald-{latin,cyrillic}-{500,700}.ttf, russo-one-latin-400.ttf; лицензия OFL)."""
import sys, os, numpy as np, cv2
from PIL import Image, ImageDraw, ImageFont, ImageFilter
FONTS=sys.argv[1]; P='../../Assets/_Project/'; UI=P+'Resources/Art/Ui/'; MENU=P+'Resources/Art/Menu/'; ICON=P+'Icon/'
for d in(MENU,ICON,'out'): os.makedirs(d,exist_ok=True)
SRC=cv2.imread('src/cover.jpg').astype(np.float32)/255; H,W=SRC.shape[:2]; K=W/1493.
ss=lambda a,b,x:(lambda t:t*t*(3-2*t))(np.clip((x-a)/(b-a),0,1))

# ---- вырез бойца: нужен для объёма ----
def soldier():
    s=4; sm=cv2.resize((SRC*255).astype(np.uint8),(W//s,H//s),interpolation=cv2.INTER_AREA); h,w=sm.shape[:2]; k=K/s
    m=np.full((h,w),cv2.GC_PR_BGD,np.uint8); pt=lambda L:np.array([[int(x*k),int(y*k)] for x,y in L],np.int32)
    out=pt([(600,205),(860,205),(1010,300),(1090,430),(1115,560),(1155,640),(1160,900),(1215,1060),(1195,1160),(1185,1300),(1160,1500),(1130,1600),(1230,1700),(1330,2000),(0,2000),(0,1350),(130,1290),(200,1160),(90,1010),(90,900),(170,680),(200,480),(290,440),(420,290)])
    ins=pt([(620,260),(830,260),(980,340),(1060,470),(1090,620),(1115,800),(1060,1160),(1140,1290),(1090,1520),(1060,1640),(1200,1800),(1250,1990),(20,1990),(20,1420),(240,1290),(330,1180),(190,1080),(130,960),(200,720),(270,520),(400,330)])
    cv2.fillPoly(m,[out],cv2.GC_PR_FGD); cv2.fillPoly(m,[ins],cv2.GC_FGD); o=np.zeros_like(m); cv2.fillPoly(o,[out],1); o=cv2.dilate(o,np.ones((25,25),np.uint8)); m[o==0]=cv2.GC_BGD
    cv2.grabCut(sm,m,None,np.zeros((1,65)),np.zeros((1,65)),6,cv2.GC_INIT_WITH_MASK)
    a=((m==1)|(m==3)).astype(np.uint8); a=cv2.morphologyEx(a,cv2.MORPH_OPEN,np.ones((5,5),np.uint8)); a=cv2.morphologyEx(a,cv2.MORPH_CLOSE,np.ones((9,9),np.uint8))
    n,l,st,_=cv2.connectedComponentsWithStats(a); a=(l==1+np.argmax(st[1:,4])).astype(np.float32)
    return cv2.GaussianBlur(cv2.resize(a,(W,H),interpolation=cv2.INTER_CUBIC),(0,0),3)
FG=soldier(); cv2.imwrite('out/cover_mask.png',(FG*255).clip(0,255).astype(np.uint8))

# ---- фон меню 2400x1350: боец справа, слева стена уходит в темноту под кнопки ----
BW,BH=2400,1350; z=.845/K; iw,ih=int(W*z),int(H*z); img=cv2.resize(SRC,(iw,ih),interpolation=cv2.INTER_AREA); fg=cv2.resize(FG,(iw,ih),interpolation=cv2.INTER_AREA)
y0=int(95*K*z); X0=BW-iw; vis=img[y0:y0+BH]; vf=fg[y0:y0+BH]
bg=np.zeros((BH,BW,3),np.float32); bg[:,X0:]=vis; mask=np.zeros((BH,BW),np.float32); mask[:,X0:]=vf
# Стена слева продолжается своей же фактурой: чистый кусок сверху даёт рельеф, край картинки — цвет
pw,ph=236,300; patch=vis[8:8+ph,4:4+pw]; det=patch/np.maximum(cv2.GaussianBlur(patch,(0,0),38),1e-3); det=np.concatenate([det,det[:,::-1]],1); det=np.concatenate([det,det[::-1]],0)
det=np.tile(det,(BH//det.shape[0]+2,X0//det.shape[1]+2,1)); det=np.roll(det,(140,57),(0,1))[:BH,:X0]
lim=700; row=vis[:,:34].mean(1,keepdims=True).copy(); row[lim:]=row[lim-60:lim].mean(0); kern=np.hanning(161); kern/=kern.sum()
row=np.stack([np.convolve(np.pad(row[:,0,c],80,'edge'),kern,'valid') for c in range(3)],1)[:,None].astype(np.float32); syn=row*(1+(det-1)*(1-.65*ss(60,420,X0-1-np.arange(X0,dtype=np.float32)))[None,:,None])
near=(X0-1-np.arange(X0,dtype=np.float32)); far=ss(4,56,near)[None,:,None]; mir=vis[:,np.clip(near,0,60).astype(int)]; ext=(mir*(1-far)+syn*far).astype(np.float32)
noise=cv2.GaussianBlur(np.random.default_rng(2).standard_normal((BH,X0)).astype(np.float32),(0,0),60); ext=ext*(1+noise[...,None]/np.abs(noise).max()*.25*far)
bg[:,:X0]=ext
x=np.arange(BW,dtype=np.float32)[None]; y=np.arange(BH,dtype=np.float32)[:,None]
low=ss(560,1230,y); fade=ss(X0-430+low*400,X0+190+low*170,x); tint=np.array([.055,.035,.022],np.float32)            # тёмно-синий, BGR
f=np.maximum(fade,mask*.0+fade)[...,None]; base=bg*(.05+.95*f)+tint*(1-f)
# Холодный и розовый отсвет неона слева
def glow(cx,cy,r,c,a): 
    global base
    base+= (np.exp(-(((x-cx)/r)**2+((y-cy)/(r*1.2))**2))*a)[...,None]*np.array(c,np.float32)
glow(120,-60,620,(.75,.42,.06),.24); glow(560,1380,560,(.55,.05,.62),.17)
bg=np.clip(base,0,1)
# Глубина: 0 — далеко, 1 — лицо. Стена слева ближе города справа
wall=(1-ss(X0+330,X0+800,x))*.30; mask*=np.clip(fade*1.6,0,1)
cx,cy=X0+735*K*z,(900-95)*K*z; dome=np.clip(1-((x-cx)/(760*K*z))**2-((y-cy)/(1000*K*z))**2,0,1)**.5
wide=cv2.dilate(mask,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(45,45))); depth=np.maximum(wall*(1-wide),wide*(.62+.38*dome)).astype(np.float32); depth=cv2.GaussianBlur(np.clip(depth,0,1),(0,0),20)   # шире силуэта: край шлема не тянется
# Неон: яркие насыщенные места фона и отражения в стекле маски
mx,mn=bg.max(2),bg.min(2); sat=(mx-mn)/(mx+1e-4); neon=ss(.42,.75,mx)*ss(.45,.75,sat)*(bg[...,2]<bg[...,0]*2.2); neon=cv2.GaussianBlur(neon.astype(np.float32),(0,0),5)
neon=np.clip(neon*1.3,0,1)
mk=np.stack([1-mask,neon,depth],2)     # BGR → R глубина, G неон, B фон
cv2.imwrite('out/menu_bg.png',bg*255); cv2.imwrite(MENU+'menu_bg.jpg',cv2.resize(bg*255,(2048,1152),interpolation=cv2.INTER_AREA),[cv2.IMWRITE_JPEG_QUALITY,93]); cv2.imwrite(MENU+'menu_mask.png',cv2.resize(mk*255,(1024,576),interpolation=cv2.INTER_AREA))

# ---- иконка: лицо в маске, ярче и контрастнее, чтобы читалось мелко ----
def grade(i,g=1.0):
    i=np.clip(i,0,1); l=i.mean(2,keepdims=True); i=l+(i-l)*1.22; i=np.clip(i,0,1)**.74*1.06; i=i*i*(3-2*i)*.35+i*.65; return np.clip(i*g,0,1)
def crop(cx,cy,d,n):
    d=int(d*K); pad=d//2; big=cv2.copyMakeBorder(SRC,pad,pad,pad,pad,cv2.BORDER_REFLECT_101); a,b=int(cx*K)-d//2+pad,int(cy*K)-d//2+pad
    i=grade(big[b:b+d,a:a+d]); i=cv2.resize(i,(n,n),interpolation=cv2.INTER_AREA); return np.clip(i+(i-cv2.GaussianBlur(i,(0,0),n/220))*.6,0,1)
cx,cy=715,880; ad=crop(cx,cy,1210*1.5,432); cv2.imwrite(ICON+'icon_back.png',ad*255)
Image.new('RGBA',(432,432),(0,0,0,0)).save(ICON+'icon_front.png')
sq=crop(cx,cy,1300,512); cv2.imwrite(ICON+'icon.png',sq*255)
yy,xx=np.mgrid[:512,:512]; r=np.hypot(xx-255.5,yy-255.5); a=np.clip(254.5-r,0,1); cv2.imwrite(ICON+'icon_round.png',np.dstack([crop(cx,cy,1250,512),a])*255)

# ---- надписи и кнопки ----
def font(n,s): return ImageFont.truetype(f'{FONTS}/{n}.ttf',s)
def spaced(d,xy,t,f,fill,sp):
    x,y=xy
    for c in t: d.text((x,y),c,font=f(c),fill=fill); x+=f(c).getlength(c)+sp
    return x
osw=lambda w,s:(lambda c,L=font(f'oswald-latin-{w}',s),C=font(f'oswald-cyrillic-{w}',s): C if 'А'<=c<='я' or c in'ёЁ' else L)
def logo():
    w,h=1160,470; f1=font('russo-one-latin-400',190); f2=font('russo-one-latin-400',190)
    def layer(t,f,y,sp):
        m=Image.new('L',(w,h),0); d=ImageDraw.Draw(m); spaced(d,(40,y),t,lambda c:f,255,sp); return np.asarray(m,np.float32)/255
    a,b=layer('RePRO',f1,18,10),layer('ROYALE',f2,208,10); Y=np.linspace(0,1,h)[:,None]; X=np.linspace(0,1,w)[None]
    steel=(.70+.30*np.cos((Y*h-120)/62.))[...,None]*np.array([.93,.97,1.])*np.ones((1,w,1)); neon=(np.array([1.,.16,.62])*(1-X[...,None])+np.array([.10,.80,1.])*X[...,None])*np.ones((h,1,1)); neon=neon*.9+.1
    col=steel*(a>0)[...,None]+neon*(b>0)[...,None]; al=np.clip(a+b,0,1)
    g=cv2.GaussianBlur(b,(0,0),16)*.95+cv2.GaussianBlur(b,(0,0),5)*.35; sh=cv2.GaussianBlur(a,(0,0),9)*.6; gc=neon*g[...,None]
    A=np.clip(al+(1-al)*np.clip(g*.8+sh,0,1),0,1); C=(col*al[...,None]+(1-al[...,None])*gc)/np.maximum(A[...,None],1e-3)
    Image.fromarray((np.clip(np.dstack([C,A]),0,1)*255).astype(np.uint8)).save(MENU+'logo.png')
def button(name,text,main):
    w,h=1000,180; cut=44; s=2; m=Image.new('L',(w*s,h*s),0); d=ImageDraw.Draw(m); q=[(8,8),(w-8,8),(w-8,h-8-cut),(w-8-cut,h-8),(8,h-8)]; d.polygon([(a*s,b*s) for a,b in q],fill=255)
    ln=Image.new('L',(w*s,h*s),0); ImageDraw.Draw(ln).line([(a*s,b*s) for a,b in q+q[:1]],fill=255,width=3*s,joint='curve')
    m,ln=[np.asarray(i.resize((w,h),Image.LANCZOS),np.float32)/255 for i in(m,ln)]; X=np.linspace(0,1,w)[None,:,None]; Y=np.linspace(0,1,h)[:,None,None]
    c1,c2=(np.array([.98,.20,.62]),np.array([.46,.20,.98])) if main else (np.array([.05,.09,.14]),np.array([.03,.05,.09])); C=(c1*(1-X)+c2*X)*(1.12-.34*Y); A=m*(.95 if main else .66)*np.ones((h,w))
    e=np.array([1.,.72,.92]) if main else np.array([.22,.78,.98]); k=ln*(.9 if main else (.75-.55*X[...,0])); C=C*(1-k[...,None])+e*k[...,None]; A=np.maximum(A,k)
    if not main: bar=((np.arange(w)>8)&(np.arange(w)<20))[None]*(m>.5); C=np.where(bar[...,None],e,C); A=np.maximum(A,bar*1.)
    i=Image.fromarray((np.clip(np.dstack([C,A]),0,1)*255).astype(np.uint8)); t=Image.new('RGBA',(w,h),(0,0,0,0)); f=osw(700 if main else 500,92 if main else 76); d=ImageDraw.Draw(t); spaced(d,(62,h/2-(92 if main else 76)*.76),text,f,(255,255,255,255),5 if main else 3)
    i.alpha_composite(t); i.save(MENU+name+'.png')
def label(name,text,size,w,h):
    i=Image.new('RGBA',(w,h),(0,0,0,0)); spaced(ImageDraw.Draw(i),(4,0),text,osw(500,size),(205,226,240,255),2); i.save(MENU+name+'.png')
def knob():
    n=176; yy,xx=np.mgrid[:n,:n]; r=np.hypot(xx-(n-1)/2,yy-(n-1)/2); a=np.clip(58-r,0,1); g=np.exp(-np.clip(r-56,0,None)/9)*.55*np.clip((n/2-2-r)/12,0,1); A=np.clip(a+(1-a)*g,0,1); C=np.where((r<44)[...,None],np.array([1.,1.,1.]),np.array([1.,.22,.66])); cv2.imwrite(MENU+'knob.png',np.dstack([C[...,::-1],A])*255)
knob(); logo(); button('play','ИГРАТЬ',1); button('lan','ИГРА ПО WI-FI',0); button('controls','УПРАВЛЕНИЕ',0); button('about','ОБ ИГРЕ',0); button('quit','ВЫХОД',0); label('sens','ЧУВСТВИТЕЛЬНОСТЬ ОБЗОРА',46,1000,76)
