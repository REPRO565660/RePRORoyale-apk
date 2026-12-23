import numpy as np, wave
from scipy import signal as sg
F=44100; R=np.random.default_rng(1); O='out/'
def sec(t): return int(F*t)
def T(t): return np.arange(sec(t))/F
def nz(t): return R.standard_normal(sec(t))
def bp(x,a,b,o=2): return sg.sosfilt(sg.butter(o,[a,min(b,21000)],'band',fs=F,output='sos'),x)
def lp(x,a,o=2): return sg.sosfilt(sg.butter(o,a,'low',fs=F,output='sos'),x)
def hp(x,a,o=2): return sg.sosfilt(sg.butter(o,a,'high',fs=F,output='sos'),x)
def dec(t,k,at=.0004): u=T(t); return np.exp(-u*k)*np.clip(u/at,0,1)
def put(b,x,t,g=1.):
    i=sec(t); n=min(len(x),len(b)-i); b[i:i+n]+=x[:n]*g
def save(n,x,peak=.92,st=False):
    x=x-x.mean() if not st else x; f=min(len(x),sec(.008)); x=x.copy(); x[-f:]*=np.linspace(1,0,f); x=x/np.abs(x).max()*peak; w=wave.open(O+n+'.wav','wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(F); w.writeframes((x*32767).astype('<i2').tobytes()); w.close(); print(n,round(len(x)/F,2))
def shot(L,crack,body,low,tail,f0,drive=2.6):
    b=np.zeros(sec(L)); put(b,hp(nz(.05),2500)*dec(.05,140),0,crack); put(b,bp(nz(.22),220,2600)*dec(.22,32),0,body); u=T(.30); put(b,np.sin(2*np.pi*(f0*u+f0*.9*(1-np.exp(-u*30))/30*2))*dec(.30,15),0,low); 
    t=T(L); e=nz(L)*np.exp(-t*tail)*np.clip(t/.012,0,1); put(b,bp(e,120,1500),0,.55); b=np.tanh(b*drive)
    for d,g in((.085,.20),(.17,.13),(.31,.08),(.46,.05)): put(b,lp(b,1300)[:sec(L-d)],d,g)
    return b
save('shot_rifle',shot(1.3,1.0,1.4,1.5,5.,78)); save('shot_pistol',shot(.9,1.1,1.1,1.0,8.,110,2.2)); save('shot_shotgun',shot(1.6,.8,1.8,2.2,4.,58,3.2)); save('shot_sniper',shot(2.2,1.3,1.7,2.4,2.8,52,3.4))
far=lp(shot(1.8,.3,1.2,1.6,3.2,70),900); save('shot_far',far,.8)
def click(f,k,g=1): return bp(nz(.05),f*.7,min(f*1.6,19000))*dec(.05,k)*g+np.sin(2*np.pi*f*T(.05))*dec(.05,k*1.4)*.35*g
b=np.zeros(sec(1.9)); 
for t,f,k,g in((.12,1900,90,.7),(.17,900,60,.8),(.24,2600,120,.4),(1.02,1100,60,.9),(1.07,2100,90,.8),(1.42,1500,70,.8),(1.55,2300,80,1.)): put(b,click(f,k,g),t)
put(b,bp(nz(.30),700,3500)*np.hanning(sec(.30))*.10,.40); put(b,bp(nz(.25),700,3500)*np.hanning(sec(.25))*.10,.75); save('reload',b,.7)
b=np.zeros(sec(.35)); put(b,click(2100,90,.8),0); put(b,click(1300,70,.9),.09); save('draw',b,.6); save('empty',click(2600,130),.5)
for i in range(4):
    b=np.zeros(sec(.32)); put(b,lp(nz(.16),260)*dec(.16,30,.004),0,2.2); put(b,bp(nz(.28),600,4200)*np.exp(-T(.28)*16)*np.clip(T(.28)/.02,0,1)*(.6+.4*np.abs(lp(nz(.28),60)*8).clip(0,1)),.01,.30); save(f'step{i+1}',b,.55)
b=np.zeros(sec(.10)); put(b,bp(nz(.05),2500,9000)*dec(.05,120),0,.9); u=T(.08); put(b,np.sin(2*np.pi*1850*u)*dec(.08,55),0,.6); save('hit',b,.7)
b=np.zeros(sec(.30)); u=T(.28); put(b,np.sin(2*np.pi*2600*u)*dec(.28,16)+.6*np.sin(2*np.pi*3910*u)*dec(.28,20),0); save('headshot',b,.7)
b=np.zeros(sec(.35)); put(b,bp(nz(.12),500,5000)*dec(.12,45),0,1.); put(b,bp(nz(.3),1500,9000)*np.exp(-T(.3)*18)*np.clip(T(.3)/.02,0,1),.01,.25); save('impact',b,.6)
b=np.zeros(sec(.30)); put(b,lp(nz(.16),420)*dec(.16,26,.002),0,2.4); put(b,bp(nz(.10),900,3000)*dec(.10,55),0,.4); save('flesh',b,.8)
u=T(.22); f=5200-14000*u; x=bp(nz(.22),1800,8000)*np.exp(-((u-.06)/.035)**2)*.8; save('whiz',x,.6)
b=np.zeros(sec(.5)); put(b,lp(nz(.28),220)*dec(.28,16,.004),0,3); put(b,bp(nz(.3),400,2500)*np.exp(-T(.3)*12),.02,.22); save('fall',b,.8)
u=T(.20); save('pickup',bp(nz(.20),900,5000)*np.hanning(sec(.20))*.5+np.pad(click(1500,70,.8),(sec(.07),sec(.20)-sec(.07)-sec(.05))),.55)
def loop(x,f=.8): n=sec(f); a=x[:n]*np.sqrt(np.linspace(0,1,n))+x[-n:]*np.sqrt(np.linspace(1,0,n)); return np.r_[a,x[n:-n]]
L=9.; t=T(L); w=lp(nz(L),420)*(.6+.4*np.interp(t,np.linspace(0,L,14),R.random(14)))*1.; g=bp(nz(L),900,3600)*np.interp(t,np.linspace(0,L,18),R.random(18)**2)*.16; x=loop(w+g); save('wind',x,.5)
# дождь по крышам и гром для главного экрана
L=9.; t=T(L); x=bp(nz(L),900,9000)*.34+lp(nz(L),300)*.5+bp(nz(L),300,1400)*.22*(.75+.25*np.interp(t,np.linspace(0,L,10),R.random(10)))
for k in range(520): d=R.uniform(.004,.012); put(x,bp(nz(.02),1800,9500)*dec(.02,1/d*.9),R.uniform(0,L-.05),R.uniform(.2,1.1))
save('rain',loop(x),.55)
L=5.; t=T(L); e=np.clip(t/.05,0,1)*np.exp(-t*.85)*(.45+.55*np.interp(t,np.linspace(0,L,26),R.random(26)**1.4)); save('thunder',np.tanh((lp(nz(L),130)*4+bp(nz(L),110,700)*.7*np.exp(-t*2.2))*e*1.5),.85)
# кинематографичная музыка: низкий гул, удары, нарастание
def tone(f,L,k=1): t=T(L); return sum(np.sin(2*np.pi*f*h*t+R.random()*6)/h**1.5 for h in range(1,9))*k
def boom(L=2.4,f=46): u=T(L); return np.tanh((np.sin(2*np.pi*(f*u+ f*1.8*(1-np.exp(-u*14))/14))*np.exp(-u*2.2)+lp(nz(L),180)*np.exp(-u*5)*1.5)*1.6)
def brass(f,L): t=T(L); e=np.clip(t/.18,0,1)*np.clip((L-t)/.5,0,1); s=sum(sg.sawtooth(2*np.pi*f*d*t+R.random()*6) for d in(.995,1.,1.006,.5)); return lp(s,240+0*t[0],2)*.5*e+lp(s,900)*.35*e*np.clip(t/.5,0,1)
M=np.zeros(sec(11.)); 
for i,(f,t0) in enumerate(((36.7,0),(36.7,2.5),(43.65,5.),(48.99,7.5))): put(M,boom(),t0,1.1); put(M,brass(f*2,2.6),t0,.55); put(M,brass(f*3,2.6),t0,.25)
for k in range(44):
    t0=k*.25*2.5/2.5; put(M,lp(nz(.12),900)*dec(.12,38),t0,.35 if k%4 else .6)
put(M,hp(nz(2.4),3000)*np.linspace(0,1,sec(2.4))**3,7.6,.10); put(M,boom(1.,52),10.0,1.2); save('intro',np.tanh(M*.6),.85)
M=np.zeros(sec(6.)); 
for f,t0 in((73.4,0),(92.5,.0),(110,.0),(146.8,.6),(185,.6),(220,1.2)): put(M,brass(f,4.6-t0),t0,.4)
put(M,boom(3.,49),0,1.2); put(M,boom(3.,49),1.2,1.); save('win',np.tanh(M*.6),.85)
M=np.zeros(sec(5.)); 
for f,t0 in((55,0),(65.4,0),(82.4,.4)): put(M,brass(f,4.2-t0),t0,.5)
put(M,boom(3.5,38),0,1.3); save('lose',np.tanh(M*.6),.8)
b=np.zeros(sec(1.0)); put(b,np.sin(2*np.pi*48*T(.16))*np.hanning(sec(.16)),0,1); put(b,np.sin(2*np.pi*44*T(.18))*np.hanning(sec(.18)),.24,.8); save('heart',b,.8)
