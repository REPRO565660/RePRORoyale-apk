import base64,os,sys
from playwright.sync_api import sync_playwright
os.makedirs('www/img',exist_ok=True)
with sync_playwright() as p:
    b=p.chromium.launch(executable_path='/usr/bin/google-chrome',args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'])
    g=b.new_page(); g.on('console',lambda m:print(m.text)); g.on('pageerror',lambda e:print('ERR',e))
    g.set_content('<body></body>'); g.add_script_tag(path='thumbs.out.js')
    jobs=[(i,None,i) for i in g.evaluate('ids')]+[('kiko',k,'kiko_'+k) for k in('idle','happy','think','wave')]
    for i,k,n in jobs:
        d=g.evaluate('([a,b])=>shot(a,b)',[i,k]); open(f'www/img/{n}.webp','wb').write(base64.b64decode(d.split(',')[1]))
    b.close()
from PIL import Image
S=Image.new('RGB',(6*250,4*250),'#dff1ff')
for n,(i,k,f) in enumerate(jobs):
    im=Image.open(f'www/img/{f}.webp').convert('RGBA').resize((240,240)); S.paste(im,(n%6*250+5,n//6*250+5),im)
S.save('sheet.png')
