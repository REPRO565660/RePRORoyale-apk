"""Тихая фоновая музыка: меню и матч. Запуск: python music.py ПАПКА — пишет music_menu.ogg и music_match.ogg (нужен ffmpeg).
Обе мелодии бесшовно повторяются: ноты и эхо, которые выходят за конец, продолжаются в начале."""
import sys, wave, subprocess, os, numpy as np
from scipy import signal as sg
F=44100; R=np.random.default_rng(7); OUT=sys.argv[1]
def midi(n): return 440*2**((n-69)/12)
class Loop:
    def __init__(s,L): s.L=L; s.n=int(L*F); s.dry=np.zeros((2,s.n)); s.wet=np.zeros((2,s.n))
    def add(s,x,t,g=1.,pan=0.,send=.5):
        """x — моно или стерео, t — секунда начала; хвост переходит в начало"""
        x=np.atleast_2d(x); x=np.repeat(x,2,0) if len(x)==1 else x; a=(pan+1)*np.pi/4; k=np.array([[np.cos(a)],[np.sin(a)]])*1.414*g
        i=(int(t*F)+np.arange(x.shape[1]))%s.n
        for c in(0,1): np.add.at(s.dry[c],i,x[c]*k[c]*(1-send*.5)); np.add.at(s.wet[c],i,x[c]*k[c]*send)
    def mix(s,rt,dark,amount):
        m=int(rt*1.4*F); t=np.arange(m)/F; o=s.dry.copy()
        for c in(0,1):
            ir=R.standard_normal(m)*np.exp(-6.9*t/rt)*np.clip(t/.03,0,1); ir=sg.sosfilt(sg.butter(1,dark,'low',fs=F,output='sos'),ir); ir=sg.sosfilt(sg.butter(2,90,'high',fs=F,output='sos'),ir); ir/=np.sqrt((ir**2).sum())
            h=np.zeros(s.n); h[:m]=ir; o[c]+=amount*np.fft.irfft(np.fft.rfft(s.wet[c])*np.fft.rfft(h),s.n)
        return o
def circ(x,sos):
    """фильтр без шва: прогон по двойной длине"""
    return sg.sosfilt(sos,np.concatenate([x,x],-1))[...,x.shape[-1]:]
def lp(x,f,o=2): return sg.sosfilt(sg.butter(o,f,'low',fs=F,output='sos'),x)
def bp(x,a,b,o=2): return sg.sosfilt(sg.butter(o,[a,b],'band',fs=F,output='sos'),x)
def env(L,a,r): t=np.arange(int(L*F))/F; e=np.clip(t/a,0,1)*np.clip((L-t)/r,0,1); return e*e*(3-2*e)
def pad(n,L,a,r,bright=.35):
    """тёплый слой: пять чуть расстроенных пил, верх медленно открывается"""
    t=np.arange(int(L*F))/F; f=midi(n); o=[]
    for c in(0,1):
        x=sum(sg.sawtooth(2*np.pi*f*(1+d)*t+R.random()*6.28) for d in(-.0045,-.002,.0007,.0026,.005))/5
        o.append(lp(x,min(2.4*f+260,1300))+bright*lp(x,3000)*(.5-.5*np.cos(2*np.pi*(t/L+c*.12))))
    return np.array(o)*env(L,a,r)
def sub(n,L,a,r): t=np.arange(int(L*F))/F; f=midi(n); return (np.sin(2*np.pi*f*t)+.28*np.sin(4*np.pi*f*t)+.10*np.sin(6*np.pi*f*t))*env(L,a,r)*(1+.12*np.sin(2*np.pi*.11*t))
def piano(n,v=1.):
    """приглушённое пианино: мягкий молоточек и гаснущие обертоны"""
    L=7.; t=np.arange(int(L*F))/F; f=midi(n); x=sum(np.sin(2*np.pi*f*h*np.sqrt(1+.0004*h*h)*t+R.random())*np.exp(-t*(.55+.42*h)*(f/260)**.35)/h**(2.1-.5*v) for h in range(1,9)); k=lp(R.standard_normal(len(t)),700)*np.exp(-t*70)*.5; return (x+k)*np.clip(t/.006,0,1)*np.clip((L-t)/.8,0,1)*v
def drum(f,L,drop=1.4,noise=.35): t=np.arange(int(L*F))/F; return np.tanh((np.sin(2*np.pi*(f*t+f*drop*(1-np.exp(-t*16))/16))*np.exp(-t*5/L)+noise*lp(R.standard_normal(len(t)),260)*np.exp(-t*14/L))*1.2)*np.clip(t/.004,0,1)*np.clip((L-t)/.2,0,1)
def air(L,a,b): n=int(L*F); X=np.fft.rfft(R.standard_normal((2,n))); f=np.fft.rfftfreq(n,1/F); X*=np.exp(-.5*(np.log(np.maximum(f,1)/np.sqrt(a*b))/np.log(b/a)*2.4)**2); x=np.fft.irfft(X,n); return x/x.std()
def slow(L,k): t=np.arange(int(L*F))/F; return sum(np.sin(2*np.pi*(i+1)/L*t+R.random()*6.28)/(i+1)**.5 for i in range(k))/k**.5
def save(name,x,lufs):
    x=circ(x,sg.butter(2,28,'high',fs=F,output='sos')); p=np.abs(x).max(); x=np.tanh(x/p*1.2)*.8; w=wave.open(f'{OUT}/{name}.wav','wb'); w.setnchannels(2); w.setsampwidth(2); w.setframerate(F)
    e=subprocess
    # Громкость по слуху (K-взвешивание), без ограничителя: шов остаётся ровным
    k=circ(x,sg.butter(1,120,'high',fs=F,output='sos')); l=-.691+10*np.log10((k**2).mean(1).sum()); x=x*10**((lufs-l)/20); assert np.abs(x).max()<.98,np.abs(x).max()
    w.writeframes((x.T*32767).astype('<i2').tobytes()); w.close(); e.run(['ffmpeg','-v','error','-y','-i',f'{OUT}/{name}.wav','-c:a','libvorbis','-q:a','4',f'{OUT}/{name}.ogg'],check=True); print(name,round(x.shape[1]/F,2),'с, пик',round(float(np.abs(x).max()),2),os.path.getsize(f'{OUT}/{name}.ogg')//1024,'КБ')
    return x

# ---- Меню: дождь, неон, усталый боец. Ре минор, четыре аккорда по 16 секунд ----
M=Loop(64.)
for i,(root,ch) in enumerate(((26,(50,57,60,64)),(22,(46,53,57,62)),(31,(43,50,58,62)),(33,(45,52,55,62)))):      # Dm9, B♭maj7, Gm, A7sus
    t=i*16.; M.add(sub(root if root>24 else root+12,20.,4.,4.),t,.085,0,.1)
    for j,n in enumerate(ch): M.add(pad(n,20.5,4.5,4.5,.7),t,.15,(-.5,.4,-.2,.55)[j],.6)
    if i in(1,3): M.add(pad(ch[-1]+12,14.,6.,6.,.4),t+3,.05,.3,.9)
for t,n,v in((2,74,.8),(3.5,69,.55),(6,77,.7),(9,76,.75),(12,72,.5),(18,74,.7),(19.5,69,.5),(22,72,.65),(25,70,.7),(29,65,.5),(34,70,.75),(35.5,67,.5),(38,74,.7),(41,72,.65),(44,69,.5),(50,69,.75),(52,67,.55),(54,64,.6),(57,62,.7),(61,61,.45)): M.add(piano(n,v),t+R.uniform(-.03,.03),.34,R.uniform(-.35,.35),.75)
for k in range(16): M.add(drum(41,1.6,1.1,.2),k*4.,.15 if k%2==0 else .08,0,.25)
M.wet+=0; x=M.mix(4.2,3200,.95); x+=air(64.,500,2600)*.009*(1+.6*slow(64.,5)); save('music_menu',x,-20.)

# ---- Матч: ровный гул, далёкие барабаны, сухой пульс. Не мешает слушать шаги ----
G=Loop(96.)
for i,(root,ch) in enumerate(((38,(50,57)),(38,(50,56)),(34,(46,53)),(36,(48,55)),(38,(50,57)),(33,(45,52)))):
    t=i*16.; G.add(sub(root,20.,4.,4.),t,.07,0,.1)
    for j,n in enumerate(ch): G.add(pad(n+12*(j==1),20.5,4.5,4.5,.55),t,.13,(-.5,.5)[j],.55)
for t,n in((8,81),(27,80),(43,77),(58,79),(74,81),(88,76)): G.add(pad(n,9.,4.,4.5,.3),t,.034,R.uniform(-.6,.6),1.)
for b in range(96*2):                                              # приглушённая струна, восьмые
    t=b*.5; bar=int(t//16); part=(.0,.8,.35,1.,.9,.55)[bar]
    if part==0 or (b*5+bar)%8 in(3,6): continue
    n=(38,38,34,36,38,33)[bar]; u=np.arange(int(.42*F))/F; s=lp(sg.sawtooth(2*np.pi*midi(n+12)*u),950)*np.exp(-u*11)*np.clip(u/.004,0,1); G.add(s,t+R.uniform(-.006,.006),.13*part*(1. if b%4==0 else .62),R.uniform(-.25,.25),.35)
for t,g in((0,1),(1.5,.45),(16,.8),(31,.5),(32,1),(33.5,.45),(48,.9),(63,.4),(63.5,.55),(64,1),(65.5,.45),(80,.8),(94,.35),(95,.55)): G.add(drum(47,2.2,1.3,.5),t,.22*g,R.uniform(-.2,.2),.8)
for t,n,v in((13,62,.5),(29,65,.45),(45,58,.5),(61,60,.45),(77,62,.5),(92,57,.45)): G.add(piano(n,v),t,.24,R.uniform(-.4,.4),.95)
x=G.mix(5.,2200,.9); x+=air(96.,260,1500)*.007*(1+.6*slow(96.,6)); save('music_match',x,-22.)
