import sys,re,os
from playwright.sync_api import sync_playwright
AGE=sys.argv[1] if len(sys.argv)>1 else '7–9'; LANG=sys.argv[2] if len(sys.argv)>2 else 'Русский'; TAG=AGE[0]+LANG[0]; SH='--shots' in sys.argv
def run(pg,shot,bad=0):
    seen=set(); steps=0
    for _ in range(400):
        pg.wait_for_timeout(120)
        c=pg.evaluate("document.querySelector('#app').className")
        if 'win' in c: return steps
        k=pg.evaluate("document.querySelector('.ttl')?.innerText+'|'+(document.querySelector('.wcard')?1:0)+'|'+!!document.querySelector('.talk')")
        if k not in seen: seen.add(k); pg.wait_for_timeout(250); shot('u%02d'%len(seen))
        ov=pg.evaluate("(()=>{const a=document.querySelector('#app');return [a.scrollHeight-a.clientHeight,a.scrollWidth-a.clientWidth]})()")
        if ov[0]>2 or ov[1]>2: print('ПЕРЕПОЛНЕНИЕ',k.replace('\n',' '),ov)
        steps+=1
        # решает по звуку (последний запрошенный файл) или по картинке
        r=pg.evaluate("""()=>{const q=s=>document.querySelector(s),Q=s=>[...document.querySelectorAll(s)];const id=(window.__last||'').split('_')[1];
        if(q('.pairs')){const o=Q('.pairs [data-p]').find(x=>!x.classList.contains('ok'));if(!o)return 'w';o.click();q('.pairs [data-w='+o.dataset.p+']').click();return 'pair'}
        if(q('.bank')){const im=q('.hero1').src.match(/(\\w+)\\.webp/)[1];const n=Q('.slot.full').length,ph=!!q('.bank.ph');const parts=ph?__gs.W[im][2].split(' '):[...im];if(n>=parts.length)return 'w';Q('.let').find(b=>!b.disabled&&b.dataset.c===parts[n]).click();return 'b'}
        if(q('.grid')){if(q('.tile.ok'))return 'w';const im=q('.hero1')?.src.match(/(\\w+)\\.webp/)?.[1]||id;const x=q('.grid [data-id='+im+']');if(!x)return 'нет '+im;x.click();return 'g'}
        const g=q('.act .green')||q('.act .btn')||q('#app>.btn');if(g){g.click();return 'n'}return 'w'}""")
        if r.startswith('нет'): print(r)
    print('НЕ ДОШЛИ',k); return -1
with sync_playwright() as p:
    b=p.chromium.launch(executable_path='/usr/bin/google-chrome',args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader','--autoplay-policy=no-user-gesture-required'])
    x=b.new_context(timezone_id='America/New_York',viewport={'width':int(os.environ.get('VW',393)),'height':int(os.environ.get('VH',800))},device_scale_factor=1); pg=x.new_page(); errs=[]; pg.on('pageerror',lambda e:errs.append(str(e))); pg.on('console',lambda m:m.type=='error' and 'ERR_FILE' not in m.text and 'accounts' not in m.text and errs.append(m.text))
    pg.add_init_script("const _A=Audio;window.Audio=function(s){window.__last=s.split('/').pop().replace('.mp3','');return new _A(s)}")
    def shot(n):
        if SH: pg.screenshot(path=f'sh/{TAG}_{n}.png')
    os.makedirs('sh',exist_ok=True)
    pg.goto('file:///home/claude/w/www/index.html'); pg.wait_for_timeout(400); shot('a'); pg.get_by_role('button',name=LANG).click(); pg.locator('input').fill('Амир'); pg.get_by_role('button',name=AGE).click(); shot('b'); pg.locator('#app>.btn').click(); pg.locator('#app>.btn').click()
    for i in range(6):
        pg.wait_for_timeout(80); i<1 and shot('c'); pg.locator('.btn.ghost').click()
    pg.wait_for_timeout(2500)
    if os.environ.get('LV'): pg.evaluate("document.body.dataset.lv=__gs.db.ps[0].level=+'"+os.environ['LV']+"'"); pg.evaluate("localStorage['gorod-slov']=JSON.stringify(__gs.db)"); pg.reload(); pg.wait_for_timeout(1500)
    shot('map0'); pg.locator('.huge').click(); n=run(pg,shot); print(AGE,LANG,'шагов',n); pg.wait_for_timeout(5000); shot('win')
    d=pg.evaluate("({w:Object.keys(__gs.db.ps[0].words),b:__gs.db.ps[0].bricks,ok:__gs.db.ps[0].ok,all:__gs.db.ps[0].all,g:__gs.db.ps[0].gifts,l:__gs.db.ps[0].level})"); print(d)
    pg.reload(); pg.wait_for_timeout(1500); assert pg.evaluate("Object.keys(__gs.db.ps[0].words).length")==len(d['w']) and pg.locator('.huge').count(); print('после перезапуска прогресс на месте')
    # через 60 дней занятий город полон
    pg.evaluate("()=>{const d=JSON.parse(localStorage['gorod-slov']);const q=d.ps[0];Object.keys(__gs.W).forEach((i,n)=>q.words[i]={s:n%5,due:n<7?0:99999,bad:n%4});q.bricks=150;q.gifts=['balloon','windmill','flowers','boat','fountain','lamps','rainbow'];localStorage['gorod-slov']=JSON.stringify(d)}"); pg.reload(); pg.wait_for_timeout(4000); shot('mapfull')
    pg.locator('.huge').click(); print('повторение, шагов',run(pg,lambda n:None))
    pg.reload(); pg.wait_for_timeout(1000); pg.locator('[aria-label="%s"]'%('Родителям' if LANG=='Русский' else 'Барои волидон')).click(); a,c=map(int,re.findall(r'\d+',pg.locator('.sum').inner_text())); pg.locator('input').fill('1'); pg.locator('#app>.btn').click(); assert pg.locator('.sum').count(); a,c=map(int,re.findall(r'\d+',pg.locator('.sum').inner_text())); pg.locator('input').fill(str(a*c)); pg.locator('#app>.btn').click(); pg.wait_for_timeout(200); shot('par'); pg.locator('.btn.blue').click(); pg.wait_for_timeout(200); shot('about')
    print('ОШИБКИ',errs); b.close()
