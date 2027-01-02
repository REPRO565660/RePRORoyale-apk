// Заглушка моста для проверки интерфейса в обычном браузере (на телефоне не используется).
(function () {
  const R = '/storage/emulated/0', now = Date.now();
  const fs = {};
  const add = (p, d, s) => { fs[p] = { n: p.split('/').pop(), p, d, s: s || 0, m: now - (Object.keys(fs).length % 9) * 3e7 }; };
  ['DCIM', 'DCIM/Camera', 'Download', 'Documents', 'Music', 'Pictures', 'Movies', 'Android', 'Telegram'].forEach(d => add(R + '/' + d, true));
  for (let i = 1; i <= 8; i++) add(R + '/DCIM/Camera/IMG_2024' + i + '.jpg', false, 3e6 + i * 1e5);
  add(R + '/Download/книга.pdf', false, 2.4e6); add(R + '/Download/archive.zip', false, 15e6); add(R + '/Download/app-release.apk', false, 48e6);
  add(R + '/Download/notes.txt', false, 1200); add(R + '/Documents/Ҳисобот.docx', false, 340000); add(R + '/Music/Суруд.mp3', false, 7e6); add(R + '/Movies/clip.mp4', false, 120e6);
  const kids = d => Object.values(fs).filter(f => f.p.slice(0, f.p.lastIndexOf('/')) === d).map(f => ({ ...f, c: f.d ? Object.values(fs).filter(x => x.p.startsWith(f.p + '/') && x.p.split('/').length === f.p.split('/').length + 1).length : undefined }));
  const files = () => Object.values(fs).filter(f => !f.d);
  const ext = n => n.split('.').pop().toLowerCase();
  const catOf = { image: ['jpg', 'png'], video: ['mp4'], audio: ['mp3'], doc: ['pdf', 'docx', 'txt'], apk: ['apk'], archive: ['zip'] };
  const defs = ['image', 'video', 'audio', 'doc', 'archive'].map((k, i) => ({ k, on: true, us: i === 4, label: i === 4 ? 'Файлы 2' : i === 0 ? 'Галерея' : null, pkg: i === 0 ? 'com.miui.gallery' : i === 4 ? 'tj.files.app2' : null }));
  window.MOCK = { fs, add, R };
  const marks = {};
  let pin = null; const vault = [], trash = [];
  const api = {
    perm: () => true, askPerm: () => true, root: () => R, roots: () => [{ name: 'internal', path: R, total: 128e9, free: 41e9, primary: true }],
    list: a => ({ path: a.p, items: kids(a.p), ok: true }), pending: () => null, exists: a => !!fs[a.p],
    mkdir: a => add(a.dir + '/' + a.name, true), newFile: a => add(a.dir + '/' + a.name, false, 0), rename: a => { for (const { p, name } of a.items) { const f = fs[p]; delete fs[p]; add(p.replace(/[^/]+$/, name), f.d, f.s); } return a.items.length; },
    vaultWait: () => 0, secure: () => true, readText: () => ({ t: 'Салом, ҷаҳон!\nПривет, мир!', cs: 'UTF-8', bom: false, crlf: false }), writeText: () => true, open: () => true, share: () => true, copyText: () => true, toast: () => true, vibrate: () => true,
    apkInfo: () => ({ label: 'Demo', pkg: 'tj.demo', ver: '1.0', installed: null }), trashList: () => trash, trashRestore: () => [], trashRemove: a => { for (const i of a.ids) trash.splice(trash.findIndex(x => x.id === i), 1); return true; }, trashEmpty: () => (trash.length = 0, true),
    vaultHasPin: () => !!pin, vaultSetPin: a => (pin = a.pin, true), vaultCheck: a => a.pin === pin, vaultList: () => vault, vaultRemove: () => true, vaultLock: () => true, vaultOpen: () => true,
    bio: () => true, wifiStart: () => (api._wifi = 'http://192.168.1.5:8080/k7m2xq/', true), wifiStop: () => (api._wifi = null, true), wifiState: () => ({ url: api._wifi || null, ip: '192.168.1.5' }),
    labels: () => marks, labelCounts: () => [1, 2, 3, 4, 5, 6].map(c => Object.keys(marks).filter(p => marks[p] === c && fs[p]).length), labelSet: a => { a.ps.forEach(p => { if (a.c) marks[p] = a.c; else delete marks[p]; }); return true; },
    version: () => '2.4', isArchive: () => true, bars: () => true, cacheDir: () => '/data/cache/arch', watch: () => true, item: a => fs[a.p], play: () => true, pdfInfo: () => [1.41, 1.41], defaultEnable: a => { const d = defs.find(x => x.k === a.k); d.on = a.on; return true; }, defaultAsk: a => { const d = defs.find(x => x.k === a.k); d.us = true; d.label = 'Файлы 2'; setTimeout(() => window.onDefaultPicked(), 50); return true; }, defaults: () => defs, appDetails: () => true, insets: () => ({ top: 24, bottom: 16 }),
  };
  const mus = { q: [], i: 0, play: false, repeat: 'off', shuffle: false, pos: 0 }, emit = () => setTimeout(() => onPlayer(api.player()), 20);
  const nets = [], icons = {}, srv = { '/Общая': ['Фильмы/', 'Отчёт.txt', 'Песня.mp3'], '/Общая/Фильмы': ['Кино.mp4'], '/': ['Общая/', 'Фото/'], '/Фото': [] }; window.MOCK.srv = srv; window.MOCK.nets = nets;
  Object.assign(api, {
    music: a => { mus.q = a.ps; mus.i = a.i; mus.play = true; mus.pos = 0; emit(); return true; },
    player: () => mus.q.length ? { p: mus.q[mus.i], title: mus.q[mus.i].split('/').pop().replace(/\.\w+$/, ''), artist: 'Исполнитель', play: mus.play, pos: 61000, dur: 215000, i: mus.i, n: mus.q.length, repeat: mus.repeat, shuffle: mus.shuffle, list: mus.q } : null,
    playerDo: a => { const n = mus.q.length; if (a.a === 'toggle') mus.play = !mus.play; if (a.a === 'next') mus.i = (mus.i + 1) % n; if (a.a === 'prev') mus.i = (mus.i + n - 1) % n; if (a.a === 'jump') mus.i = +a.v; if (a.a === 'repeat') mus.repeat = a.v; if (a.a === 'shuffle') mus.shuffle = a.v === '1'; if (a.a === 'stop') mus.q = []; emit(); return true; },
    icons: () => ({ ...icons }), iconPick: a => { setTimeout(() => { (a.k === 'pack' ? ['folder', 'audio'] : [a.k]).forEach(k => icons[k] = Date.now()); onIcons(a.k, a.k === 'pack' ? 2 : 1, ''); }, 20); return true; }, iconReset: a => { Object.keys(icons).forEach(k => (!a.k || a.k === k) && delete icons[k]); return true; },
    netAll: () => nets.map(({ pass, ...x }) => ({ ...x, hasPass: !!pass })), netSave: a => { let x = nets.find(n => n.id === a.id); if (!x) nets.push(x = { id: 'n' + nets.length }); Object.assign(x, a, { id: x.id, name: a.name || a.host, dir: '/' + (a.dir || '').replace(/^\/+/, '') }); return x.id; }, netTrust: a => { nets.find(n => n.id === a.id).cert = a.cert; return true; }, netRemove: a => { nets.splice(nets.findIndex(n => n.id === a.id), 1); return true; },
  });
  const bk = { cfg: { on: false, src: 'camera', video: false, charge: false, since: 0 }, run: null, last: null, total: 0 };
  Object.assign(api, { backup: () => JSON.parse(JSON.stringify(bk)), backupSave: a => (bk.cfg = a, true), backupStop: () => (bk.run = null, true), backupNow: () => { bk.run = { i: 3, n: 8, name: 'IMG_1.jpg' }; setTimeout(() => { bk.run = null; bk.total = 8; bk.last = { time: now, done: 8, failed: 0, err: null }; }, 1500); return true; } });
  const tasks = {
    smart: a => files().filter(f => (!a.kinds.length || a.kinds.some(k => k === 'pdf' ? ext(f.n) === 'pdf' : catOf[k].includes(ext(f.n)))) && f.s >= a.min * 1048576 && (!a.days || f.m > now - a.days * 864e5) && f.p.toLowerCase().includes(a.text.toLowerCase())),
    organize: a => { const moves = [], made = []; for (const g of a.groups) { const d = a.dir + '/' + g.name; if (!fs[d]) { add(d, true); made.push(d); } for (const p of g.ps) { const f = fs[p], q = d + '/' + f.n; delete fs[p]; add(q, false, f.s); moves.push([p, q]); } } return { moves, made }; },
    organizeUndo: a => { a.moves.forEach(([p, q]) => { const f = fs[q]; delete fs[q]; add(p, false, f.s); }); a.made.forEach(d => delete fs[d]); return a.moves.length; },
    netFind: () => [{ host: '192.168.1.10', type: 'smb' }, { host: '192.168.1.1', type: 'ftp' }],
    netList: a => { const c = nets.find(n => n.id === a.id), p = a.p || c.dir; if (c.host === 'bad') throw new Error('netHost'); if (c.type === 'ftps' && !c.cert) throw new Error('netCert:AB:CD'); if (!srv[p]) throw new Error('netMissing'); return { path: p, items: srv[p].map(n => { const d = n.endsWith('/'), x = n.replace('/', ''); return { n: x, p: (p === '/' ? '' : p) + '/' + x, d, s: d ? 0 : 12e5, m: d ? 0 : now }; }) }; },
    netMkdir: a => { srv[a.p].push(a.name + '/'); srv[a.p + '/' + a.name] = []; return true; }, netRename: () => true, netDelete: a => { a.items.forEach(i => { for (const k in srv) srv[k] = srv[k].filter(n => (k === '/' ? '' : k) + '/' + n.replace('/', '') !== i.p); }); return a.items.length; },
    netGet: a => { a.items.forEach(i => add(a.dst + '/' + i.n, i.d, i.s)); return a.items.length; }, netPut: a => { a.ps.forEach(p => srv[a.dst].push(p.split('/').pop())); return a.ps.length; }, netOpen: a => '/data/cache/net/' + a.items[0].n, iconPack: () => 3,
    paste: a => (window.__last = a, a.ps.length), trash: a => { a.ps.forEach(p => { trash.push({ id: 'x' + trash.length, name: fs[p].n, from: p, time: now, d: fs[p].d, s: fs[p].s, left: 30 }); delete fs[p]; }); return a.ps.length; },
    delete: a => { a.ps.forEach(p => delete fs[p]); return a.ps.length; }, size: () => ({ s: 123456789, files: 42 }),
    search: a => Object.values(fs).filter(f => f.n.toLowerCase().includes(a.q)),
    category: a => files().filter(f => (catOf[a.cat] || []).includes(ext(f.n)) || (a.cat === 'download' && f.p.includes('/Download/'))),
    labeled: a => Object.values(fs).filter(f => marks[f.p] === a.c),
    recent: () => files().sort((x, y) => y.m - x.m),
    stats: () => { const o = { total: 128e9, free: 41e9 }; for (const k in catOf) { const l = files().filter(f => catOf[k].includes(ext(f.n))); o[k] = { size: l.reduce((a, b) => a + b.s, 0) * 400, count: l.length }; } return o; },
    archList: () => ({ kind: 'zip', encrypted: false, entries: [{ n: 'docs/', d: true, s: 0, m: now }, { n: 'docs/readme.txt', d: false, s: 1200, m: now }, { n: 'docs/img/photo.jpg', d: false, s: 2e6, m: now }, { n: 'setup.exe', d: false, s: 9e6, m: now }] }),
    extract: a => ({ n: 3, dst: a.dst }), compress: a => a.target, test: () => 'OK: 3',
    clean: () => ({ junk: [{ n: 'a.tmp', p: R + '/a.tmp', s: 12000 }, { n: '.thumbnails', p: R + '/DCIM/.thumbnails', s: 54e6, d: true }], empty: [{ n: 'New', p: R + '/New', s: 0, d: true }], apk: [{ n: 'app-release.apk', p: R + '/Download/app-release.apk', s: 48e6 }],
      large: [{ n: 'clip.mp4', p: R + '/Movies/clip.mp4', s: 120e6 }], dupes: [[{ n: 'IMG_1.jpg', p: R + '/DCIM/IMG_1.jpg', s: 3e6 }, { n: 'IMG_1 (1).jpg', p: R + '/Download/IMG_1 (1).jpg', s: 3e6 }]], trash: 5e6 }),
    vaultAdd: a => { a.ps.forEach(p => vault.push({ id: 'v' + vault.length, n: fs[p].n, s: fs[p].s, m: now })); return a.ps.length; }, vaultExport: () => [],
  };
  window.FM = {
    call(m, a) { try { if (!api[m]) throw new Error('mock: ' + m); return JSON.stringify({ ok: true, r: api[m](JSON.parse(a)) ?? null }); } catch (e) { return JSON.stringify({ ok: false, err: e.message }); } },
    task(id, m, a) { setTimeout(() => { FMcb(id, { t: 'p', pct: 50, label: 'mock' }); try { const r = tasks[m](JSON.parse(a)); setTimeout(() => FMcb(id, { t: 'done', r }), 150); } catch (e) { FMcb(id, { t: 'err', err: e.message }); } }, 50); },
    cancel() { },
  };
})();
