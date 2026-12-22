'use strict';
/* Версия 2.2: сетевые папки, мини-плеер, свои иконки, раскладка файлов по папкам. */

/* ===================== Свои иконки ===================== */
let myIcons = {};
const ICON_KINDS = ['folder', 'image', 'video', 'audio', 'doc', 'archive', 'apk', 'text', 'other'];
function readIcons() { try { myIcons = call('icons') || {}; } catch (e) { } }
function myIcon(k) { return myIcons[k] ? `<img class="own" src="icon?k=${k}&v=${myIcons[k]}" alt="">` : ''; }
function folderIcon() {
  const own = myIcon('folder'); if (own) return `<div class="fi folder">${own}</div>`;
  return `<div class="fi folder">${S.style === 'hyper' ? HFOLDER : FOLDER}</div>`;
}
const HFOLDER = '<svg viewBox="0 0 48 48"><path style="fill:#4C9BFF" d="M5 15a7 7 0 0 1 7-7h7.500a6 6 0 0 1 4.400 1.900l1.900 2.100H36a7 7 0 0 1 7 7v6H5z"/><path style="fill:#8CC3FF" d="M5 22a6 6 0 0 1 6-6h26a6 6 0 0 1 6 6v11a7 7 0 0 1-7 7H12a7 7 0 0 1-7-7z"/><path style="fill:#fff;opacity:.75" d="M18 32.500h12a1.500 1.500 0 0 1 0 3H18a1.500 1.500 0 0 1 0-3z"/></svg>';
function openIcons() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('icons')}</h2></div><div class="scroll"></div>`);
  const demo = { folder: { d: true, n: 'x' }, image: { n: 'x.jpg' }, video: { n: 'x.mp4' }, audio: { n: 'x.mp3' }, doc: { n: 'x.docx' }, archive: { n: 'x.zip' }, apk: { n: 'x.apk' }, text: { n: 'x.txt' }, other: { n: 'x' } };
  pg.reload = () => {
    readIcons();
    pg.el.querySelector('.scroll').innerHTML = `<div class="hint" style="padding-top:6px">${t('iconsHint')}</div><div class="card icgrid">${ICON_KINDS.map(k => `<button data-k="${k}">${typeIcon(demo[k])}<span>${t(k === 'text' ? 'textFiles' : k)}</span></button>`).join('')}</div>
      <div class="card">${optHtml('pack', 'archive', '#FF8A3D', t('iconPack'), '', t('iconPackSub'))}${optHtml('short', 'phone', '#19B5FE', t('iconApp'), '', t('iconAppSub'))}${Object.keys(myIcons).length ? optHtml('reset', 'restore', '#8E9AAB', t('iconReset')) : ''}</div>`;
  };
  pg.reload();
  pg.el.onclick = async e => {
    const k = e.target.closest('[data-k]')?.dataset.k, a = e.target.closest('[data-a]')?.dataset.a;
    if (k) { if (!myIcons[k]) return call('iconPick', { k }); menu([{ t: t('iconChoose'), icon: 'image', fn: () => call('iconPick', { k }) }, { t: t('iconBack'), icon: 'restore', fn: () => { call('iconReset', { k }); iconsChanged(); } }], t(k === 'text' ? 'textFiles' : k)); }
    if (a === 'back') popPage();
    if (a === 'pack') call('iconPick', { k: 'pack' });
    if (a === 'short') call('iconPick', { k: 'shortcut' });
    if (a === 'reset' && await confirmBox(t('iconReset') + '?', '', t('iconReset'))) { call('iconReset'); iconsChanged(); }
  };
}
function iconsChanged() { readIcons(); panes.forEach(p => p.list && (p.list.key = null)); pages.forEach(p => p.reload && !p.noAuto && p.reload()); if (S.tab === 'files') reloadPanes(); if (S.tab === 'recent' && recentList) { recentList.key = null; drawRecent(); } drawFavs(); }
window.onIcons = (what, n, err) => {
  if (err) { toast(errMsg(new Error(err))); return; }
  if (what === 'shortcut') return;
  iconsChanged(); toast(what === 'pack' ? t('iconPackDone', { n }) : t('iconDone'));
};
async function importPackFile(p) {
  if (!await confirmBox(t('iconPack') + '?', base(p), t('iconApply'))) return;
  try { const n = await runTask(t('iconPack'), 'iconPack', { p }); iconsChanged(); toast(t('iconPackDone', { n })); } catch (e) { toast(errMsg(e)); }
}

/* ===================== Мини-плеер ===================== */
let pl = null, plAt = 0, plSheet = null;
const mmss = ms => { const s = Math.max(0, Math.floor(ms / 1000)), h = Math.floor(s / 3600), p = x => String(x).padStart(2, '0'); return (h ? h + ':' + p(Math.floor(s / 60) % 60) : Math.floor(s / 60)) + ':' + p(s % 60); };
const plPos = () => pl ? Math.min(pl.dur || 0, pl.pos + (pl.play && pl.dur ? Date.now() - plAt : 0)) : 0;
const plDo = (a, v) => { try { call('playerDo', { a, v: v == null ? '' : String(v) }); } catch (e) { toast(errMsg(e)); } };
function playMusic(it, all) {
  let l = (all || [it]).filter(x => !x.d && kindOf(x.n) === 'audio').map(x => x.p), i = l.indexOf(it.p);
  if (i < 0) { l = [it.p]; i = 0; }
  // Длинный список режем вокруг выбранной песни: очередь до 500 штук.
  if (l.length > 500) { const from = Math.max(0, Math.min(i - 100, l.length - 500)); l = l.slice(from, from + 500); i -= from; }
  call('music', { ps: l, i });
}
const plArt = s => `<div class="art">${ic('audio')}<img src="thumb?s=${s}&p=${encodeURIComponent(pl.p)}" onerror="this.remove()" alt=""></div>`;
window.onPlayer = s => {
  if (s && s.err) { toast(t('playFail')); try { call('open', { p: s.p, chooser: true }); } catch (e) { } return; }
  const same = s && pl && s.p === pl.p && s.title === pl.title && s.artist === pl.artist && s.i === pl.i;
  pl = s; plAt = Date.now();
  if (!same || !$('#mini').childElementCount) drawMini(); else tickMini();
  if (plSheet) { if (!pl) plSheet.close(); else if (same) tickSheet(); else drawPlSheet(); }
  updateBars();
};
function drawMini() {
  const m = $('#mini'); if (!pl) { m.innerHTML = ''; return; }
  m.innerHTML = `<div class="pb"><i></i></div>${plArt(160)}<div class="meta"><b>${esc(pl.title)}</b><small>${esc(pl.artist || base(parent(pl.p)))}</small></div>
    <button class="ib" data-m="toggle" aria-label="${t('playPause')}"></button>${pl.n > 1 ? `<button class="ib" data-m="next" aria-label="${t('nextTrack')}">${ic('next')}</button>` : ''}<button class="ib" data-m="stop" aria-label="${t('close')}">${ic('close')}</button>`;
  m.onclick = e => { const a = e.target.closest('[data-m]')?.dataset.m; if (a === 'stop') stopMusic(); else if (a) plDo(a); else openPlSheet(); };
  tickMini();
}
function stopMusic() { plDo('stop'); }
function tickMini() {
  if (!pl) return; const m = $('#mini'), b = m.querySelector('[data-m=toggle]'); if (!b) return;
  if (b.dataset.on !== String(pl.play)) { b.dataset.on = pl.play; b.innerHTML = ic(pl.play ? 'pause' : 'play'); }
  m.querySelector('.pb i').style.width = (pl.dur ? plPos() / pl.dur * 100 : 0) + '%';
}
function openPlSheet() {
  if (!pl || plSheet) return;
  plSheet = sheet('<div class="plr"></div>', { onClose: () => { plSheet = null; } }); drawPlSheet();
  plSheet.el.addEventListener('click', e => {
    const a = e.target.closest('[data-m]')?.dataset.m, j = e.target.closest('[data-j]')?.dataset.j;
    if (j != null) return plDo('jump', j); if (!a) return;
    if (a === 'repeat') plDo('repeat', { off: 'all', all: 'one', one: 'off' }[pl.repeat]); else if (a === 'shuffle') plDo('shuffle', pl.shuffle ? '0' : '1');
    else if (a === 'folder') { const p = parent(pl.p); plSheet.close(); openPath(p); } else plDo(a);
  });
}
function drawPlSheet() {
  const el = plSheet.el.querySelector('.plr'), old = el.querySelector('.q')?.scrollTop;
  el.innerHTML = `<div class="ptop">${plArt(400)}<div class="meta"><b>${esc(pl.title)}</b><small>${esc(pl.artist || base(parent(pl.p)))}</small></div>${pl.p.includes('/cache/') ? '' : `<button class="ib" data-m="folder" aria-label="${t('showInFolder')}">${ic('folder')}</button>`}</div>
    <input type="range" min="0" max="1000" value="0" aria-label="${t('position')}"><div class="tm"><span></span><span></span></div>
    <div class="ctl"><button class="ib" data-m="shuffle" aria-label="${t('shuffle')}">${ic('shuffle')}</button><button class="ib" data-m="prev" aria-label="${t('prevTrack')}">${ic('prev')}</button><button class="ib big3" data-m="toggle" aria-label="${t('playPause')}"></button><button class="ib" data-m="next" aria-label="${t('nextTrack')}">${ic('next')}</button><button class="ib" data-m="repeat" aria-label="${t('repeat')}">${ic('repeat')}<i>1</i></button></div>
    ${pl.n > 1 ? `<div class="q">${pl.list.map((p, i) => `<button data-j="${i}" class="${i === pl.i ? 'on' : ''}">${i === pl.i ? ic('audio') : `<span>${i + 1}</span>`}<b>${esc(stem(base(p)))}</b></button>`).join('')}</div>` : ''}`;
  const r = el.querySelector('input');
  r.oninput = () => { r.drag = true; el.querySelector('.tm span').textContent = mmss(r.value / 1000 * pl.dur); };
  r.onchange = () => { r.drag = false; plDo('seek', Math.round(r.value / 1000 * pl.dur)); };
  const q = el.querySelector('.q'); if (q) { if (old != null) q.scrollTop = old; else { const on = q.querySelector('.on'); if (on) q.scrollTop = on.offsetTop - q.offsetTop - 60; } }
  tickSheet();
}
function tickSheet() {
  if (!plSheet || !pl) return; const el = plSheet.el, r = el.querySelector('input'), [a, b] = el.querySelectorAll('.tm span'), g = el.querySelector('[data-m=toggle]');
  if (g.dataset.on !== String(pl.play)) { g.dataset.on = pl.play; g.innerHTML = ic(pl.play ? 'pause' : 'play'); }
  el.querySelector('[data-m=shuffle]').classList.toggle('on', pl.shuffle);
  const rp = el.querySelector('[data-m=repeat]'); rp.classList.toggle('on', pl.repeat !== 'off'); rp.classList.toggle('one', pl.repeat === 'one');
  if (!r.drag) { r.value = pl.dur ? plPos() / pl.dur * 1000 : 0; a.textContent = mmss(plPos()); } b.textContent = mmss(pl.dur || 0); r.style.setProperty('--v', r.value / 10 + '%');
}
setInterval(() => { if (pl && pl.play && !document.hidden) { tickMini(); tickSheet(); } }, 500);

/* ===================== Разложить по папкам ===================== */
function sortPlan(items, by) {
  const g = {};
  for (const it of items) {
    if (it.d || it.n.startsWith('.')) continue;
    let k;
    if (by === 'month') { const d = new Date(it.m); k = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; }
    else if (by === 'ext') k = extOf(it.n).toUpperCase() || t('other');
    else { const x = kindOf(it.n); k = t(x === 'image' ? 'sfImage' : x === 'text' ? 'doc' : x === 'apk' ? 'sfApk' : x); }
    (g[k] = g[k] || []).push(it.p);
  }
  return Object.keys(g).sort((a, b) => by === 'month' ? b.localeCompare(a) : g[b].length - g[a].length).map(k => ({ name: k, ps: g[k] }));
}
function sortFolder(dir) {
  let items; try { items = call('list', { p: dir, hidden: false }).items; } catch (e) { return toast(errMsg(e)); }
  if (!items.some(i => !i.d)) return toast(t('sfNone'));
  let by = 'kind';
  const s = sheet(`<h3>${t('sfTitle')}</h3><div class="msg" style="margin-bottom:12px">${esc(dir === S.root ? t('internal') : base(dir))}</div><div class="seg">${[['kind', 'sfKind'], ['month', 'sfMonth'], ['ext', 'sfExt']].map(([k, l]) => `<button data-b="${k}">${t(l)}</button>`).join('')}</div><div class="plan"></div><div class="hint" style="padding:0 4px 14px">${t('sfHint')}</div>
    <div class="btns"><button class="btn gray" data-a="0">${t('cancel')}</button><button class="btn" data-a="1">${t('sfGo')}</button></div>`);
  const draw = () => {
    $$('[data-b]', s.el).forEach(b => b.classList.toggle('on', b.dataset.b === by));
    s.el.querySelector('.plan').innerHTML = sortPlan(items, by).map(g => `<div>${folderIcon()}<b>${esc(g.name)}</b><span>${g.ps.length}</span></div>`).join('');
  };
  draw();
  s.el.onclick = async e => {
    const b = e.target.closest('[data-b]')?.dataset.b, a = e.target.closest('[data-a]')?.dataset.a;
    if (b) { by = b; draw(); }
    if (a) s.close();
    if (a !== '1') return;
    try { const r = await runTask(t('sfTitle'), 'organize', { dir, groups: sortPlan(items, by) }); store.set('lastSort', { dir, ...r }); sortDone(r); } catch (er) { toast(errMsg(er)); }
    afterChange();
  };
}
function sortDone(r) {
  const s = sheet(`<h3>${t('sfDone', { n: r.moves.length })}</h3><div class="msg">${t('sfDoneText')}</div><div class="btns"><button class="btn gray" data-a="undo">${ic('restore')}${t('sfUndo')}</button><button class="btn" data-a="ok">${t('done')}</button></div>`);
  s.el.onclick = e => { const a = e.target.closest('[data-a]')?.dataset.a; if (!a) return; s.close(); if (a === 'undo') undoSort(); };
}
async function undoSort() {
  const l = store.get('lastSort', null); if (!l) return;
  try { const n = await runTask(t('sfUndo'), 'organizeUndo', { moves: l.moves, made: l.made }); store.set('lastSort', null); toast(t('sfBack', { n })); } catch (e) { toast(errMsg(e)); }
  afterChange();
}

/* ===================== Сетевые папки ===================== */
const NET_T = { smb: 'SMB', ftp: 'FTP', ftps: 'FTPS' };
/** Сервер с самодельным сертификатом: показываем отпечаток и спрашиваем один раз. */
async function netTry(id, f) {
  try { return await f(); } catch (e) {
    const m = /netCert:([0-9A-F:]+)/.exec(e.message); if (!m) throw e;
    if (!await confirmBox(t('certTitle'), t('certText') + '\n\n' + m[1], t('certOk'), true)) throw new Error('cancelled');
    call('netTrust', { id, cert: m[1] }); return f();
  }
}
function netSendBar(el, on, fn) {
  if (!S.netSend && !S.netPick) return '';
  const pk = S.netPick;
  el.innerHTML = `<div class="sec" style="justify-content:center;padding:8px 22px 6px">${pk ? pk.text : t('netSending', { n: S.netSend.length })}</div><div class="btns2"><button class="btn gray" data-s="0">${t('cancel')}</button>${on ? `<button class="btn" data-s="1">${t(pk ? 'bkHere' : 'netHere')}</button>` : ''}</div>`;
  el.onclick = e => { const a = e.target.closest('[data-s]')?.dataset.s; if (a === '0') { S.netSend = S.netPick = null; el.innerHTML = ''; } if (a === '1') fn(); };
}
function openNet() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('net')}</h2><button class="ib" data-a="find" aria-label="${t('netFind')}">${ic('search')}</button><button class="ib" data-a="add" aria-label="${t('netAdd')}">${ic('plus')}</button></div><div class="scroll"></div><div class="nsb"></div>`);
  let l = [];
  pg.reload = () => {
    try { l = call('netAll'); } catch (e) { l = []; }
    pg.el.querySelector('.scroll').innerHTML = l.length ? `<div class="card" style="margin-top:8px">${l.map((c, i) => `<div class="opt" data-i="${i}" role="button"><div class="oi" style="background:${c.type === 'smb' ? '#2F7BF6' : '#17A28B'}">${ic(c.type === 'smb' ? 'pc' : 'globe')}</div><div class="meta">${esc(c.name)}<small>${NET_T[c.type]} · ${esc(c.host)}${c.user ? ' · ' + esc(c.user) : ''}</small></div><button class="ib" data-e="${i}" aria-label="${t('edit')}">${ic('dots')}</button></div>`).join('')}</div>`
      : `<div class="empty">${ic('pc')}<div style="margin-bottom:18px">${t('netEmpty')}</div><button class="btn" data-a="find" style="margin-bottom:10px">${ic('search')}${t('netFind')}</button><button class="btn gray" data-a="add">${ic('plus')}${t('netAdd')}</button></div>`;
    netSendBar(pg.el.querySelector('.nsb'), false);
  };
  pg.reload();
  pg.el.querySelector('.hdr').onclick = pg.el.querySelector('.scroll').onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a, ed = e.target.closest('[data-e]')?.dataset.e, i = e.target.closest('[data-i]')?.dataset.i;
    if (a === 'back') popPage(); else if (a === 'add') netForm({ type: 'smb' }, pg.reload); else if (a === 'find') netFind(pg.reload);
    else if (ed != null) menu([{ t: t('edit'), icon: 'edit', fn: () => netForm(l[ed], pg.reload) }, { t: t('netDel'), icon: 'trash', red: true, fn: async () => { if (await confirmBox(t('netDel') + '?', l[ed].name + '\n' + t('netDelText'), t('del'), true)) { call('netRemove', { id: l[ed].id }); pg.reload(); } } }], l[ed].name);
    else if (i != null) browseNet(l[i]);
  };
  const bk = pg.onClose; pg.onClose = () => { S.netSend = S.netPick = null; bk && bk(); };
}
async function netFind(done) {
  let r; try { r = await runTask(t('netFinding'), 'netFind'); } catch (e) { return toast(errMsg(e)); }
  if (!r.length) { if (await confirmBox(t('netNone'), t('netNoneText'), t('netAdd'))) netForm({ type: 'smb' }, done); return; }
  menu(r.map(x => ({ t: x.host, v: NET_T[x.type], icon: x.type === 'smb' ? 'pc' : 'globe', fn: () => netForm({ type: x.type, host: x.host }, done) })), t('netFound'));
}
function netForm(c, done) {
  let type = c.type;
  const f = (k, l, v, a = '') => `<div class="field"><label>${l}</label><input class="inp" data-f="${k}" value="${esc(v ?? '')}" autocapitalize="off" autocomplete="off" spellcheck="false" ${a}></div>`;
  const s = sheet(`<h3>${t(c.id ? 'netEdit' : 'netAdd')}</h3><div class="nform"><div class="seg" style="margin-bottom:14px">${Object.keys(NET_T).map(k => `<button data-b="${k}">${NET_T[k]}</button>`).join('')}</div>
    ${f('host', t('netHost'), c.host, 'placeholder="192.168.1.10" inputmode="url"')}${f('user', t('netUser'), c.user, `placeholder="${t('netGuest')}"`)}${f('pass', t('netPass'), '', `type="password" placeholder="${c.hasPass ? t('netKeep') : ''}"`)}
    <details><summary>${t('netMore')}</summary>${f('name', t('name'), c.name === c.host ? '' : c.name)}${f('dir', t('netDir'), c.dir === '/' ? '' : c.dir)}${f('port', t('netPort'), c.port, 'inputmode="numeric"')}</details><div class="hint" style="padding:0 4px 12px"></div></div>
    <div class="btns"><button class="btn gray" data-a="0">${t('cancel')}</button><button class="btn" data-a="1">${t('netConnect')}</button></div>`);
  const draw = () => { $$('[data-b]', s.el).forEach(b => b.classList.toggle('on', b.dataset.b === type)); s.el.querySelector('.hint').textContent = t('net_' + type); s.el.querySelector('[data-f=port]').placeholder = type === 'smb' ? '445' : '21'; };
  draw();
  s.el.onclick = e => {
    const b = e.target.closest('[data-b]')?.dataset.b, a = e.target.closest('[data-a]')?.dataset.a;
    if (b) { if (b !== type) { type = b; s.el.querySelector('[data-f=port]').value = ''; } draw(); }
    if (a === '0') s.close();
    if (a !== '1') return;
    const o = { id: c.id || '', type }; $$('[data-f]', s.el).forEach(i => o[i.dataset.f] = i.value);
    if (!o.host.trim()) return toast(t('netAddrE'));
    if (!o.pass && c.id) delete o.pass; o.port = parseInt(o.port) || 0;
    if (!o.user.trim()) o.pass = '';
    try { const id = call('netSave', o); s.close(); done && done(); const x = call('netAll').find(y => y.id === id); if (x) browseNet(x); } catch (er) { toast(errMsg(er)); }
  };
}
function browseNet(c) {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${esc(c.name)}</h2><button class="ib" data-a="ref" aria-label="${t('refresh')}">${ic('refresh')}</button><button class="ib" data-a="mk" aria-label="${t('newFolder')}">${ic('plus')}</button></div><div class="crumbs"></div><div class="scroll"></div><div class="nsb"></div>`);
  pg.noAuto = true;
  let path = '', items = [], run = 0;
  const sc = pg.el.querySelector('.scroll'), rootDir = c.dir || '/', shares = () => c.type === 'smb' && path === '/';
  const open = async it => {
    if (it.d) return go(it.p);
    const k = kindOf(it.n);
    if ((it.s || 0) > 50e6 && !await confirmBox(t('netBig'), t('netBigText', { s: fmtSize(it.s) }), t('open'))) return;
    try { const p = await runTask(t('netLoad'), 'netOpen', { id: c.id, items: [it] }); const x = { ...it, p, net: false }; openItem(x, [x]); } catch (e) { toast(errMsg(e)); }
  };
  const list = new FileList(sc, { onOpen: open, mode: () => 'list', sub: it => it.d ? (it.m ? fmtDate(it.m) : t('folder')) : `${it.m ? fmtDate(it.m) + ' · ' : ''}${fmtSize(it.s)}`,
    actions: () => shares() ? [] : [['get', 'download', 'netGet'], ['ren', 'edit', 'rename'], ['del', 'trash', 'del']],
    act: async (a, its) => {
      if (a === 'ren') { const n = its.length === 1 && await promptBox(t('rename'), its[0].n, { selectStem: !its[0].d }); clearSel(); if (!n || n === its[0].n) return; try { await runTask(t('rename'), 'netRename', { id: c.id, p: its[0].p, name: n }); } catch (e) { toast(errMsg(e)); } return go(path); }
      clearSel();
      if (a === 'del') { if (!await confirmBox(t('delTitle', { n: its.length === 1 ? '«' + its[0].n + '»' : plural(its.length) }), t('netDelForever'), t('del'), true)) return; try { await runTask(t('deleting'), 'netDelete', { id: c.id, items: its }); toast(t('deletedForever')); } catch (e) { toast(errMsg(e)); } return go(path); }
      const dl = async dst => { try { const n = await runTask(t('netLoad'), 'netGet', { id: c.id, items: its, dst }); toast(t('netGot', { n })); } catch (e) { toast(errMsg(e)); } };
      const m = await menu([{ t: t('download'), icon: 'download', k: 'd' }, { t: t('choose'), icon: 'move', k: 'c' }], t('netGet'));
      if (m && m.k === 'd') return dl(join(S.root, 'Download'));
      if (m) { closePagesAll(); S.clip = null; S.pick = { label: t('netGet'), okText: t('netGetHere'), ok: async d => { await dl(d); reloadPanes(); } }; if (!panes[active].path) panes[active].path = S.root; setTab('files'); }
    } });
  const crumbs = () => {
    let acc = ''; const parts = path.split('/').filter(Boolean);
    pg.el.querySelector('.crumbs').innerHTML = `<button data-p="/">${esc(c.host)}</button>` + parts.map(x => { acc += '/' + x; return `<span class="sep">›</span><button data-p="${esc(acc)}">${esc(x)}</button>`; }).join(''); pg.el.querySelector('.crumbs').scrollLeft = 99999;
    netSendBar(pg.el.querySelector('.nsb'), !shares() && path, async () => {
      if (S.netPick) { const pk = S.netPick; popPage(); popPage(); return pk.ok(c, path); }
      const ps = S.netSend; S.netSend = null; pg.el.querySelector('.nsb').innerHTML = '';
      try { const n = await runTask(t('netUp'), 'netPut', { id: c.id, ps, dst: path }); toast(t('netSent', { n })); } catch (e) { toast(errMsg(e)); }
      go(path);
    });
  };
  async function go(p) {
    const me = ++run; list.key = null; sc.innerHTML = `<div class="empty"><div class="spin2"></div><div>${t('netWait')}</div></div>`;
    try {
      const r = await netTry(c.id, () => task('netList', { id: c.id, p })); if (me !== run) return;
      path = r.path; items = sortItems(r.items.map(x => ({ ...x, net: true })), S.sort, S.asc); list.set(items); sc.scrollTop = 0;
    } catch (e) {
      if (me !== run) return;
      if (e.message === 'cancelled') return popPage();
      path = path || p || rootDir;
      sc.innerHTML = `<div class="empty">${ic('pc')}<div style="margin-bottom:18px">${esc(errMsg(e))}</div><button class="btn" data-r="1">${t('netAgain')}</button></div>`;
    }
    crumbs();
  }
  sc.addEventListener('click', e => { if (e.target.closest('[data-r]')) go(path); });
  pg.onBack = () => { if (!path || path === '/' || path === rootDir) return false; go(parent(path)); return true; };
  pg.el.querySelector('.crumbs').onclick = e => { const b = e.target.closest('[data-p]'); if (b) { clearSel(); go(b.dataset.p); } };
  pg.el.querySelector('.hdr').onclick = async e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back' && !pg.onBack()) popPage();
    if (a === 'ref') go(path);
    if (a === 'mk') { if (shares()) return toast(t('e_netRoot')); const n = await promptBox(t('newFolder'), t('newFolder'), { okText: t('create') }); if (!n) return; try { await runTask(t('newFolder'), 'netMkdir', { id: c.id, p: path, name: n }); } catch (er) { toast(errMsg(er)); } go(path); }
  };
  go('');
}

/* ===================== Темы оформления ===================== */
const STYLES = ['hyper', 'miui', 'material', 'glass', 'hand', 'side'];
/** Маленькая схема экрана: где стоят кнопки. */
function stylePic(k) {
  const r = (x, y, w, h, q, c) => `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${q}" class="${c}"/>`, dots = (x, y, dx, dy) => [0, 1, 2].map(i => `<circle cx="${x + i * dx}" cy="${y + i * dy}" r="4" class="${i ? 'g' : 'a'}"/>`).join('');
  const cards = (x, y, w) => r(x, y, w, 34, 7, 'c') + r(x, y + 39, w / 2 - 2, 22, 6, 'c') + r(x + w / 2 + 2, y + 39, w / 2 - 2, 22, 6, 'c') + r(x, y + 66, w, 20, 6, 'c');
  const body = {
    hyper: r(10, 12, 38, 8, 4, 't') + cards(10, 28, 80) + r(22, 128, 56, 20, 10, 'n') + dots(33, 138, 17, 0),
    miui: r(10, 12, 38, 8, 4, 't') + cards(10, 28, 80) + r(0, 132, 100, 28, 0, 'n') + dots(20, 144, 30, 0),
    material: r(10, 12, 38, 8, 4, 't') + r(10, 25, 80, 14, 7, 'n') + cards(10, 45, 80) + r(0, 134, 100, 26, 0, 'n') + r(10, 139, 22, 13, 6.5, 's') + dots(21, 145.5, 29, 0),
    glass: r(10, 10, 80, 18, 9, 'n') + dots(24, 19, 26, 0) + r(10, 36, 38, 8, 4, 't') + cards(10, 50, 80),
    hand: r(10, 34, 50, 10, 5, 't') + cards(10, 50, 80) + r(8, 140, 46, 14, 7, 'n') + dots(17, 147, 14, 0) + '<circle cx="68" cy="147" r="7" class="n"/><circle cx="85" cy="147" r="7" class="n"/>',
    side: r(0, 0, 20, 160, 0, 'n') + dots(10, 24, 0, 22) + r(27, 12, 34, 8, 4, 't') + cards(27, 28, 66),
  }[k];
  return `<svg class="spic" viewBox="0 0 100 160" aria-hidden="true">${body}</svg>`;
}
function openStyles(after) {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('style')}</h2></div><div class="scroll"></div>`);
  const draw = () => {
    pg.el.querySelector('.scroll').innerHTML = `<div class="stys">${STYLES.map(k => `<button data-k="${k}" class="${S.style === k ? 'on' : ''}">${stylePic(k)}<b>${t('style_' + k)}</b><small>${t('styleD_' + k)}</small></button>`).join('')}</div>
      <div class="card"><div class="opt"><div class="meta">${t('accent')}</div><div class="dotsel">${Object.entries(ACCENTS).map(([k, c]) => `<button data-c="${k}" class="${S.accent === k ? 'on' : ''}" style="background:${c}" aria-label="${k}"></button>`).join('')}</div></div></div>`;
  };
  draw();
  pg.el.onclick = e => {
    const k = e.target.closest('[data-k]')?.dataset.k, c = e.target.closest('[data-c]')?.dataset.c;
    if (e.target.closest('[data-a=back]')) return popPage();
    if (k) { S.style = k; store.set('style', k); } else if (c) { S.accent = c; store.set('accent', c); } else return;
    applyTheme(); const y = pg.el.querySelector('.scroll').scrollTop; draw(); pg.el.querySelector('.scroll').scrollTop = y; after && after();
  };
  pg.onClose = () => setTimeout(() => { if (!pages.length) ({ recent: renderRecent, storage: renderStorage, tools: renderTools, files: renderFiles, clean: renderClean })[S.tab](); }, 0);
}

/* ===================== Умные папки ===================== */
const smarts = () => store.get('smart', [{ id: 'a', key: 'smPdf', kinds: ['pdf'], days: 7, min: 0, text: '' }, { id: 'b', key: 'smVideo', kinds: ['video'], days: 0, min: 100, text: '' }, { id: 'c', key: 'smShots', kinds: ['image'], days: 0, min: 0, text: 'screenshot' }]);
const smartName = r => r.key ? t(r.key) : r.name;
const SM_K = ['image', 'video', 'audio', 'doc', 'pdf', 'archive', 'apk'], SM_D = [0, 1, 7, 30, 365], SM_S = [0, 10, 100, 1000];
function drawSmart() {
  const el = $('#smart'); if (!el) return; const l = smarts();
  el.innerHTML = `<div class="sec">${t('smart')}</div><div class="lchips">${l.map((r, i) => `<button data-i="${i}">${ic('smart')}${esc(smartName(r))}</button>`).join('')}<button data-i="+" aria-label="${t('smNew')}">${ic('plus')}</button></div>`;
  el.onclick = e => { const i = e.target.closest('[data-i]')?.dataset.i; if (i === '+') smartForm(); else if (i) openCategory('smart', l[i]); };
}
/** Имя из условий, если своё не введено. */
function smartAuto(r) { return [r.kinds.map(k => k === 'pdf' ? 'PDF' : t(k)).join(', ') || t('files'), r.min ? '> ' + smSize(r.min) : '', r.days ? t('smD' + r.days).toLowerCase() : '', r.text ? '«' + r.text + '»' : ''].filter(Boolean).join(' · '); }
const smSize = m => m >= 1000 ? m / 1000 + ' ГБ' : m + ' МБ';
function smartForm(old) {
  const r = old ? JSON.parse(JSON.stringify(old)) : { id: String(Date.now()), kinds: [], days: 7, min: 0, text: '', name: '' };
  const s = sheet(`<h3>${t(old ? 'smEdit' : 'smNew')}</h3><div class="nform"><div class="field"><label>${t('type')}</label><div class="pills" data-g="kinds"></div></div><div class="field"><label>${t('smWhen')}</label><div class="pills" data-g="days"></div></div><div class="field"><label>${t('size')}</label><div class="pills" data-g="min"></div></div>
    <div class="field"><label>${t('smText')}</label><input class="inp" data-f="text" value="${esc(r.text)}"></div><div class="field"><label>${t('name')}</label><input class="inp" data-f="name" value="${esc(old ? smartName(r) : '')}"></div></div>
    <div class="btns">${old ? `<button class="btn gray" data-a="del">${t('del')}</button>` : `<button class="btn gray" data-a="0">${t('cancel')}</button>`}<button class="btn" data-a="1">${t('save')}</button></div>`);
  const pill = (v, l, on) => `<button data-v="${v}" class="${on ? 'on' : ''}">${l}</button>`, g = k => s.el.querySelector(`[data-g=${k}]`);
  const draw = () => {
    g('kinds').innerHTML = pill('', t('all'), !r.kinds.length) + SM_K.map(k => pill(k, k === 'pdf' ? 'PDF' : t(k), r.kinds.includes(k))).join('');
    g('days').innerHTML = SM_D.map(d => pill(d, t('smD' + d), r.days === d)).join(''); g('min').innerHTML = SM_S.map(m => pill(m, m ? t('smFrom') + ' ' + smSize(m) : t('smAny'), r.min === m)).join('');
    s.el.querySelector('[data-f=name]').placeholder = smartAuto(r);
  };
  draw(); s.el.oninput = e => { if (e.target.dataset.f === 'text') { r.text = e.target.value.trim(); draw(); } };
  const done = l => { store.set('smart', l); s.close(); if (old) popPage(); drawSmart(); };
  s.el.onclick = async e => {
    const v = e.target.closest('[data-v]'), a = e.target.closest('[data-a]')?.dataset.a;
    if (v) { const k = v.closest('[data-g]').dataset.g, x = v.dataset.v; if (k !== 'kinds') r[k] = +x; else r.kinds = !x ? [] : r.kinds.includes(x) ? r.kinds.filter(y => y !== x) : [...r.kinds, x]; draw(); }
    if (a === '0') s.close();
    if (a === 'del') { s.close(); if (await confirmBox(t('smDel'), t('smDelText'), t('del'), true)) done(smarts().filter(x => x.id !== r.id)); }
    if (a !== '1') return;
    const n = s.el.querySelector('[data-f=name]').value.trim(); if (!(r.key && n === t(r.key))) { delete r.key; r.name = n || smartAuto(r); }
    const l = smarts(), i = l.findIndex(x => x.id === r.id); if (i < 0) l.push(r); else l[i] = r; done(l); openCategory('smart', r);
  };
}

/* ===================== Автокопирование фото ===================== */
function openBackup() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('bk')}</h2></div><div class="scroll"></div>`);
  let st, key = '';
  const srvOf = c => { try { return call('netAll').find(x => x.id === c.id); } catch (e) { } };
  const save = d => { try { call('backupSave', { ...st.cfg, ...d }); } catch (e) { toast(errMsg(e)); } draw(); };
  const pickSrv = () => new Promise(res => { S.netPick = { text: t('bkPick'), ok: (c, path) => res({ id: c.id, dir: path }) }; openNet(); const n = pages[pages.length - 1], k = n.onClose; n.onClose = () => { k && k(); setTimeout(() => res(null), 0); }; });
  const setSrv = async on => {
    const d = await pickSrv(); if (!d) return;
    const fresh = d.id !== st.cfg.id || d.dir !== st.cfg.dir;
    if (fresh) { const m = await menu([{ t: t('bkAll'), icon: 'image', since: 0 }, { t: t('bkNew'), icon: 'clock', since: Date.now() }], t('bkWhat')); if (!m) return; d.since = m.since; }
    save({ ...d, on: on || st.cfg.on });
  };
  function draw() {
    if (!pg.el.isConnected) return; try { st = call('backup'); } catch (e) { return; }
    const c = st.cfg, s = srvOf(c), r = st.run, l = st.last, h = JSON.stringify([st, s, S.lang]); if (h === key) return; key = h;
    const val = x => `<span class="val">${x}</span>`;
    const info = r ? `<b>${t('bkRun')} ${r.n ? r.i + ' ' + t('of') + ' ' + r.n : ''}</b><small>${esc(r.name)}</small><div class="prog ${r.n ? '' : 'ind'}"><i style="width:${r.n ? r.i / r.n * 100 : 0}%"></i></div>`
      : `<b>${t('bkTotal', { n: st.total })}</b><small>${!l ? t('bkNever') : fmtDate(l.time) + ' · ' + (l.err && l.err !== 'cancelled' ? esc(errMsg(new Error(l.err))) : l.err ? t('bkPaused') : t('bkDone', { n: l.done }))}${l && l.failed ? ' · ' + t('bkFail', { n: l.failed }) : ''}</small>`;
    pg.el.querySelector('.scroll').innerHTML = `<div class="card">${optHtml('on', 'cloud', '#FFB020', t('bkOn'), swHtml(c.on && s), t('bkOnSub'))}${optHtml('srv', 'pc', '#2F7BF6', t('bkTo'), '', s ? esc(s.name + (c.dir === '/' ? '' : ' ' + c.dir)) : t('bkNo'))}</div>
      ${s ? `<div class="card bkst">${info}<button class="btn ${r ? 'gray' : ''}" data-a="${r ? 'stop' : 'now'}">${t(r ? 'stop' : 'bkNow')}</button></div>
      <div class="card">${optHtml('src', 'image', '#2FC46B', t('bkSrc'), val(t('bk_' + c.src)))}${optHtml('video', 'video', '#FF5A5F', t('bkVideo'), swHtml(c.video))}${optHtml('charge', 'bolt', '#A35BFF', t('bkCharge'), swHtml(c.charge))}</div>` : ''}
      <div class="hint">${t('bkHint')}${s && s.type === 'ftp' ? '<br><br><b>' + t('bkFtp') + '</b>' : ''}</div>`;
  }
  draw(); pg.reload = draw; const iv = setInterval(draw, 1000); pg.onClose = () => clearInterval(iv);
  pg.el.onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a, c = st.cfg; if (!a) return;
    if (a === 'back') popPage(); if (a === 'srv') setSrv(false); if (a === 'on') { if (!srvOf(c)) setSrv(true); else save({ on: !c.on }); }
    if (a === 'video' || a === 'charge') save({ [a]: !c[a] });
    if (a === 'src') menu(['camera', 'shots', 'all'].map(k => ({ t: t('bk_' + k), v: c.src === k ? '✓' : '', fn: () => save({ src: k }) })), t('bkSrc'));
    if (a === 'now') { call('backupNow'); setTimeout(draw, 300); } if (a === 'stop') { call('backupStop'); setTimeout(draw, 300); }
  };
}
