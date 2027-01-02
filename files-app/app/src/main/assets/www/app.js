'use strict';
/* ===================== Базовое ===================== */
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const store = {
  get(k, d) { try { const v = localStorage.getItem('fm.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { localStorage.setItem('fm.' + k, JSON.stringify(v)); }
};
const S = {
  lang: store.get('lang', /^tg/i.test(navigator.language) ? 'tg' : 'ru'), theme: store.get('theme', 'auto'), hidden: store.get('hidden', false), useTrash: store.get('useTrash', true),
  sort: store.get('sort', 'name'), asc: store.get('asc', true), view: store.get('view', 'list'), dual: store.get('dual', false),
  accent: store.get('accent', 'blue'), shape: store.get('shape', 'round'), style: store.get('style', 'hyper'), startTab: store.get('startTab', 'recent'), builtin: store.get('builtin', true), favs: store.get('favs', []), readFs: store.get('readFs', 17),
  tab: 'recent', clip: null, pick: null, root: '/storage/emulated/0'
};
function t(k, v) { let s = (I18N[S.lang] || I18N.ru)[k]; if (s == null) s = I18N.ru[k] ?? k; if (v) for (const x in v) s = s.replace('{' + x + '}', v[x]); return s; }
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const base = p => p.replace(/\/+$/, '').split('/').pop();
const parent = p => p.replace(/\/+$/, '').split('/').slice(0, -1).join('/') || '/';
const join = (a, b) => a.replace(/\/+$/, '') + '/' + b;
const extOf = n => { const i = n.lastIndexOf('.'); return i > 0 ? n.slice(i + 1).toLowerCase() : ''; };
const stem = n => { const i = n.lastIndexOf('.'); return i > 0 ? n.slice(0, i) : n; };
function fmtSize(b) {
  if (b == null || b < 0) return '';
  const u = S.lang === 'tg' ? ['Б', 'КБ', 'МБ', 'ГБ', 'ТБ'] : ['Б', 'КБ', 'МБ', 'ГБ', 'ТБ'];
  let i = 0; while (b >= 1024 && i < 4) { b /= 1024; i++; }
  return (i === 0 ? b : b < 10 ? b.toFixed(2) : b < 100 ? b.toFixed(1) : Math.round(b)) + ' ' + u[i];
}
function fmtDate(ms) {
  if (!ms) return '';
  const d = new Date(ms), n = new Date(), p = x => String(x).padStart(2, '0');
  const hm = p(d.getHours()) + ':' + p(d.getMinutes());
  const day = new Date(n.getFullYear(), n.getMonth(), n.getDate()).getTime();
  if (ms >= day) return t('today') + ' ' + hm;
  if (ms >= day - 864e5) return t('yesterday') + ' ' + hm;
  return p(d.getDate()) + '.' + p(d.getMonth() + 1) + '.' + d.getFullYear() + ' ' + hm;
}
function plural(n) { const f = t('itemsN'), a = n % 10, b = n % 100; return n + ' ' + f[a === 1 && b !== 11 ? 0 : a > 1 && a < 5 && (b < 12 || b > 14) ? 1 : 2]; }

/* ===================== Мост к Kotlin ===================== */
function call(m, a) { const r = JSON.parse(FM.call(m, JSON.stringify(a || {}))); if (!r.ok) throw new Error(r.err); return r.r; }
const tasks = {}; let tid = 0;
function task(m, a, onp) {
  const id = 't' + (++tid);
  const p = new Promise((res, rej) => { tasks[id] = { res, rej, onp }; FM.task(id, m, JSON.stringify(a || {})); });
  p.id = id; return p;
}
window.FMcb = (id, o) => {
  const x = tasks[id]; if (!x) return;
  if (o.t === 'p') { x.onp && x.onp(o.pct, o.label); return; }
  delete tasks[id]; o.t === 'done' ? x.res(o.r) : x.rej(new Error(o.err));
};
const vibrate = () => { try { call('vibrate'); } catch (e) { } };

/* ===================== Иконки ===================== */
const P = {
  pause: 'M8 5v14M16 5v14', next: 'M6 5l9 7-9 7zM18 5v14', prev: 'M18 5l-9 7 9 7zM6 5v14', shuffle: 'M3 7h4l10 10h4M18 14l3 3-3 3M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3', repeat: 'M17 3l3 3-3 3M4 11V9a3 3 0 0 1 3-3h13M7 21l-3-3 3-3M20 13v2a3 3 0 0 1-3 3H4',
  cloud: 'M7 18a4.500 4.500 0 0 1-.5-9A6 6 0 0 1 18 10.500a3.800 3.800 0 0 1-.5 7.500M12 20v-8M9 15l3-3 3 3', smart: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM12 10.500l.9 2 2.100.9-2.100.9-.9 2-.9-2-2.100-.9 2.100-.9z',
  bolt: 'M13 3L5 14h6l-1 7 8-11h-6z',
  pc: 'M4 5h16v11H4zM9 20h6M12 16v4', sortf: 'M3 6h6l2 2h4M3 6v12h7M14 13h7M14 17h7M14 21h7',
  clock: 'M12 4a8 8 0 1 1 0 16a8 8 0 1 1 0-16zM12 8v4l3 2', gear: 'M12 9a3 3 0 1 1 0 6a3 3 0 1 1 0-6zM12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.2 2.2M16.2 16.2l2.2 2.2M18.4 5.6l-2.2 2.2M7.8 16.2l-2.2 2.2', star: 'M12 4l2.5 5.1 5.5.8-4 3.9 1 5.5-5-2.6-5 2.6 1-5.5-4-3.9 5.5-.8z', palette: 'M12 3a9 9 0 1 0 0 18c1.5 0 2-1 1.5-2-.6-1.300 .2-2.500 1.700-2.500H18a3 3 0 0 0 3-3C21 7 17 3 12 3zM7.500 11v.01M10 7.500v.01M14.500 7.500v.01', play: 'M7 4l13 8-13 8z', app: 'M5 5h6v6H5zM13 5h6v6h-6zM5 13h6v6H5zM16 13v6M13 16h6',
  home: 'M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z', folder: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
  clean: 'M12 3l1.8 4.7 4.7 1.8-4.7 1.8L12 16l-1.8-4.7-4.7-1.8 4.7-1.8zM19 15l.8 2.2 2.2.8-2.2.8L19 21l-.8-2.2-2.2-.8 2.2-.8z', more: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
  search: 'M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14zM20 20l-4-4', image: 'M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15.5 8.5v.01', video: 'M3 6h12v12H3zM15 10l6-3v10l-6-3',
  audio: 'M9 18V6l11-2v12M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0M20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0', doc: 'M6 3h8l5 5v13H6zM14 3v5h5M9 13h7M9 17h7',
  apk: 'M6 10h12v8a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1zM6 9a6 5 0 0 1 12 0zM9 5.5L7.5 3.5M15 5.5l1.5-2', archive: 'M4 8h16v12H4zM3 4h18v4H3zM10 12h4',
  download: 'M12 4v11M7 10l5 5 5-5M5 20h14', telegram: 'M21 4L3 11l6 2 2 7 3-4 5 4zM9 13l12-9', trash: 'M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3',
  lock: 'M6 11h12v10H6zM8 11V8a4 4 0 0 1 8 0v3', wifi: 'M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 19.5v.01',
  chart: 'M12 3a9 9 0 1 0 9 9h-9zM15 3.5a9 9 0 0 1 5.5 5.5H15z', back: 'M15 5l-7 7 7 7', close: 'M6 6l12 12M18 6L6 18', check: 'M5 12l5 5 9-10',
  plus: 'M12 5v14M5 12h14', dots: 'M12 5v.01M12 12v.01M12 19v.01', sort: 'M4 6h13M4 12h9M4 18h5M18 9v10M15 16l3 3 3-3', list: 'M8 6h12M8 12h12M8 18h12M4 6v.01M4 12v.01M4 18v.01',
  grid: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z', split: 'M4 4h16v16H4zM4 12h16', copy: 'M8 8h12v12H8zM16 8V4H4v12h4',
  move: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 13h7M13 10l3 3-3 3',
  share: 'M18 2a3 3 0 1 1 0 6a3 3 0 1 1 0-6zM6 9a3 3 0 1 1 0 6a3 3 0 1 1 0-6zM18 16a3 3 0 1 1 0 6a3 3 0 1 1 0-6zM8.6 10.5l6.8-4M8.6 13.5l6.8 4',
  edit: 'M4 20h4L19 9l-4-4L4 16zM14 6l4 4', zip: 'M7 3h10v18H7zM12 5v2M12 9v2M12 13v2M10.5 16.5h3v2.5h-3z', extract: 'M4 10h16v10H4zM12 15V3M8 7l4-4 4 4',
  info: 'M12 3a9 9 0 1 1 0 18a9 9 0 1 1 0-18zM12 11v6M12 7.5v.01', link: 'M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1',
  label: 'M4 4h8l8 8-8 8-8-8zM8.5 8.5h.01',
  openw: 'M14 4h6v6M20 4l-9 9M18 14v6H4V6h6', restore: 'M4 12a8 8 0 1 0 2.5-5.8M4 4v5h5', globe: 'M12 3a9 9 0 1 1 0 18a9 9 0 1 1 0-18zM3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18',
  moon: 'M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z', eye: 'M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 9a3 3 0 1 1 0 6a3 3 0 1 1 0-6z',
  finger: 'M12 11v4M8.5 16c0-4.5 1-8 3.5-8s3.5 3.5 3.5 8M5 14c0-6 3-10 7-10s7 4 7 10M10 20c.6-1.2 1-3 1-5', bksp: 'M21 5H9l-6 7 6 7h12zM12 9l6 6M18 9l-6 6',
  refresh: 'M20 12a8 8 0 1 1-2.3-5.7M20 4v5h-5', sd: 'M7 3h8l4 4v14H7zM10 7v3M13 7v3M16 8v2', text: 'M6 3h8l5 5v13H6zM14 3v5h5M9 12h6M9 15h7M9 18h4',
  phone: 'M7 2h10v20H7zM11 18h2', star: 'M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z', newf: 'M6 3h8l5 5v13H6zM14 3v5h5M12 11v6M9 14h6',
  key: 'M14 4a6 6 0 1 1-5.2 9L3 18.8V21h3v-2h2v-2h2l1.2-1.2A6 6 0 0 1 14 4zM16 8v.01', test: 'M9 12l2 2 4-4M12 3l7 3v6c0 4.5-3 8-7 9-4-1-7-4.5-7-9V6z',
};
const ic = (n, cls = '') => `<svg viewBox="0 0 24 24" class="${cls}"><path d="${P[n]}"/></svg>`;
const FOLDER = `<svg viewBox="0 0 48 48"><path style="fill:#7FB5FF" d="M4 12a4 4 0 0 1 4-4h11l4 4h17a4 4 0 0 1 4 4v20a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4z"/><path style="fill:#3D8BFF" d="M4 18a4 4 0 0 1 4-4h32a4 4 0 0 1 4 4v18a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4z"/></svg>`;
const FOLDER_SPEC = { DCIM: 'image', Pictures: 'image', Movies: 'video', Music: 'audio', Download: 'download', Documents: 'doc', Telegram: 'telegram' };

const CAT = {
  image: { c: '#FFB020', i: 'image' }, video: { c: '#FF5A5F', i: 'video' }, audio: { c: '#A35BFF', i: 'audio' }, doc: { c: '#3D8BFF', i: 'doc' },
  apk: { c: '#2FC46B', i: 'apk' }, archive: { c: '#FF8A3D', i: 'archive' }, download: { c: '#19B5FE', i: 'download' }, telegram: { c: '#2AABEE', i: 'telegram' },
};
const EXT = {
  image: 'jpg jpeg png gif webp bmp heic heif svg ico tif tiff raw dng', video: 'mp4 mkv avi mov webm 3gp m4v ts flv wmv mpg mpeg',
  audio: 'mp3 m4a aac wav ogg opus flac amr wma mid midi', archive: 'zip rar 7z tar gz tgz bz2 tbz2 xz txz jar zst', apk: 'apk apks xapk',
  doc: 'pdf doc docx docm dotx xls xlsx xlsm ppt pptx pptm pps ppsx odt ods odp rtf epub fb2 djvu tsv',
  text: 'txt md log json xml csv ini cfg conf yml yaml properties srt vtt sh py js kt java c cpp h css html htm sql gradle',
};
const KIND = {}; for (const k in EXT) EXT[k].split(' ').forEach(e => KIND[e] = k);
function kindOf(n) { return KIND[extOf(n)] || (/\.(z\d\d|r\d\d|\d{3})$/i.test(n) ? 'archive' : 'other'); }
function typeIcon(it) {
  if (it.d) return folderIcon();
  const e = extOf(it.n), k = kindOf(it.n);
  const docC = { pdf: '#F2453D', doc: '#2B7CD3', docx: '#2B7CD3', xls: '#21A366', xlsx: '#21A366', csv: '#21A366', ppt: '#FF7A2F', pptx: '#FF7A2F', epub: '#8B5CF6', fb2: '#8B5CF6' };
  let color = '#B0B7C3', icon = 'doc', label = '';
  if (k === 'image') { color = CAT.image.c; icon = 'image'; }
  else if (k === 'video') { color = CAT.video.c; icon = 'video'; }
  else if (k === 'audio') { color = CAT.audio.c; icon = 'audio'; }
  else if (k === 'archive') { color = CAT.archive.c; icon = 'zip'; }
  else if (k === 'apk') { color = CAT.apk.c; icon = 'apk'; }
  else if (docC[e]) { color = docC[e]; label = e.toUpperCase().slice(0, 4); }
  else if (k === 'text') { color = '#8E9AAB'; icon = 'text'; }
  const thumb = (k === 'image' || k === 'video' || k === 'apk' || k === 'audio') && it.p && !it.net ? `<img loading="lazy" src="thumb?s=160&p=${encodeURIComponent(it.p)}" onerror="this.remove()">` : '';
  const own = myIcon(k); if (own) return `<div class="fi own">${own}${thumb}</div>`;
  return `<div class="fi" style="--c:${color};background-color:${color}">${label || ic(icon)}${thumb}</div>`;
}

/* ===================== Тосты, листы, диалоги ===================== */
let toastT;
function toast(s) { const el = $('#toast'); el.textContent = s; el.classList.add('on'); clearTimeout(toastT); toastT = setTimeout(() => el.classList.remove('on'), 2200); }
const sheets = [];
function sheet(html, opts = {}) {
  const wrap = document.createElement('div');
  wrap.innerHTML = `<div class="dim"></div><div class="sheet">${html}</div>`;
  $('#sheets').appendChild(wrap);
  const o = { el: wrap.querySelector('.sheet'), close() { if (o.closed) return; o.closed = true; wrap.remove(); sheets.splice(sheets.indexOf(o), 1); opts.onClose && opts.onClose(); }, opts };
  wrap.querySelector('.dim').onclick = () => { if (!opts.modal) o.close(); };
  sheets.push(o); return o;
}
function confirmBox(title, msg, okText, danger) {
  return new Promise(res => {
    const s = sheet(`<h3>${esc(title)}</h3>${msg ? `<div class="msg">${esc(msg)}</div>` : ''}<div class="btns"><button class="btn gray" data-a="0">${t('cancel')}</button><button class="btn ${danger ? 'red' : ''}" data-a="1">${esc(okText || t('ok'))}</button></div>`, { onClose: () => res(false) });
    s.el.onclick = e => { const b = e.target.closest('[data-a]'); if (!b) return; const v = b.dataset.a === '1'; s.opts.onClose = null; s.close(); res(v); };
  });
}
function promptBox(title, value = '', { okText, selectStem, type = 'text', placeholder = '' } = {}) {
  return new Promise(res => {
    const s = sheet(`<h3>${esc(title)}</h3><input class="inp" type="${type}" placeholder="${esc(placeholder)}" value="${esc(value)}"><div class="btns"><button class="btn gray" data-a="0">${t('cancel')}</button><button class="btn" data-a="1">${esc(okText || t('ok'))}</button></div>`, { onClose: () => res(null) });
    const inp = s.el.querySelector('input');
    setTimeout(() => { inp.focus(); if (selectStem) { const i = value.lastIndexOf('.'); inp.setSelectionRange(0, i > 0 ? i : value.length); } else inp.select(); }, 80);
    const done = v => { s.opts.onClose = null; s.close(); res(v); };
    inp.onkeydown = e => { if (e.key === 'Enter') done(inp.value.trim() || null); };
    s.el.onclick = e => { const b = e.target.closest('[data-a]'); if (!b) return; done(b.dataset.a === '1' ? (inp.value.trim() || null) : null); };
  });
}
function menu(items, title) {
  return new Promise(res => {
    const html = (title ? `<h3>${esc(title)}</h3>` : '') + '<div class="menu">' + items.map((x, i) => x === '-' ? '<div class="sep"></div>' :
      `<button data-i="${i}" class="${x.red ? 'red' : ''}">${x.icon ? ic(x.icon) : ''}<span style="flex:1">${esc(x.t)}</span>${x.v ? `<span style="color:var(--acct);font-size:13px">${esc(x.v)}</span>` : ''}</button>`).join('') + '</div>';
    const s = sheet(html, { onClose: () => res(null) });
    s.el.onclick = e => { const b = e.target.closest('[data-i]'); if (!b) return; s.opts.onClose = null; s.close(); const it = items[+b.dataset.i]; res(it); it.fn && it.fn(); };
  });
}
/** Долгая операция с листом прогресса и кнопкой «Отмена». */
function runTask(title, m, a) {
  let s = null, bar, lbl;
  const show = () => {
    s = sheet(`<h3>${esc(title)}</h3><div class="prog ind"><i></i></div><div class="plabel"></div><div class="btns"><button class="btn gray">${t('cancel')}</button></div>`, { modal: true });
    bar = s.el.querySelector('.prog'); lbl = s.el.querySelector('.plabel');
    s.el.querySelector('button').onclick = () => FM.cancel(p.id);
  };
  const timer = setTimeout(show, 250);
  const p = task(m, a, (pct, label) => {
    if (!s) return;
    if (pct >= 0) { bar.classList.remove('ind'); bar.firstChild.style.width = pct + '%'; }
    if (label) lbl.textContent = label;
  });
  const end = () => { clearTimeout(timer); s && s.close(); };
  return p.then(r => { end(); return r; }, e => { end(); throw e; });
}
const waitText = s => s < 60 ? t('secs', { n: s }) : t('mins', { n: Math.ceil(s / 60) });
/** Сообщения из Kotlin по-русски; для таджикского подставляем перевод. */
const trKt = m => { if (S.lang === 'tg') for (const [r, s] of KT_TG) { const x = r.exec(m); if (x) return s.replace('$1', x[1] || '').replace('$2', x[2] || ''); } return m; };
function errMsg(e) {
  const m = e && e.message || String(e);
  if (/^(net[A-Z]|noIcons|notImage|noShortcut|noSpace)/.test(m)) return t('e_' + m.split(':')[0]);
  return m === 'binary' || m === 'big' ? t('unsupportedEdit') : m === 'vaultLocked' ? t('vaultLocked') : m.startsWith('pinWait:') ? t('pinWait', { n: waitText(+m.slice(8)) }) : m === 'cancelled' ? t('cancelled') : m === 'password' ? t('wrongPass') : ['volume', 'memory', 'broken'].includes(m) ? t('arc_' + m) : m === 'exists' ? t('exists') : t('error') + ': ' + trKt(m);
}

/* ===================== Тема и язык ===================== */
const mq = matchMedia('(prefers-color-scheme: dark)');
function applyTheme() {
  const dark = S.theme === 'dark' || (S.theme === 'auto' && mq.matches);
  document.documentElement.classList.toggle('dark', dark);
  document.documentElement.dataset.accent = S.accent; document.documentElement.dataset.shape = S.shape; document.documentElement.dataset.style = S.style;
  try { call('bars', { light: !dark }); } catch (e) { }
}
mq.addEventListener && mq.addEventListener('change', applyTheme);

/* ===================== Цветные метки ===================== */
const LABELS = ['#F2453D', '#FF9500', '#F5C400', '#2FB457', '#2F7BF6', '#A35BFF'];
let labels = {};
function readLabels() { try { labels = call('labels') || {}; } catch (e) { } }
function dot(p) { const c = labels[p]; return c ? `<i class="lb" style="background:${LABELS[c - 1]}" role="img" aria-label="${esc(t('label') + ': ' + t('labelV')[c - 1])}"></i>` : ''; }
function labelDialog(ps) {
  readLabels();
  const cur = ps.every(p => labels[p] === labels[ps[0]]) ? labels[ps[0]] || 0 : -1;
  const s = sheet(`<h3>${t('label')}</h3><div class="lbs">${LABELS.map((c, i) => `<button data-c="${i + 1}" class="${cur === i + 1 ? 'on' : ''}"><i style="background:${c}"></i><span>${t('labelV')[i]}</span></button>`).join('')}</div>
    <div class="btns"><button class="btn gray" data-c="0">${t(cur ? 'labelOff' : 'cancel')}</button></div>`);
  s.el.onclick = e => {
    const b = e.target.closest('[data-c]'); if (!b) return; const c = +b.dataset.c; s.close();
    if (!c && !cur) return;
    try { call('labelSet', { ps, c }); toast(t(c ? 'labelSet' : 'labelDel')); } catch (er) { toast(errMsg(er)); }
    afterChange();
  };
}

/* ===================== Список файлов с выделением ===================== */
const Sel = { list: null, set: new Set() };
class FileList {
  constructor(el, opts) { this.el = el; this.o = opts; this.items = []; this.bind(); }
  set(items) {
    readLabels();
    const key = JSON.stringify(items) + S.lang + items.map(i => labels[i.p] || '').join();
    if (key === this.key && this.el.childElementCount) return; // ничего не изменилось — не мигаем
    this.key = key; this.items = items; this.render();
  }
  mode() { return this.o.mode ? this.o.mode() : S.view; }
  render() {
    const m = this.mode(), sel = Sel.list === this ? Sel.set : null;
    if (!this.items.length) { this.el.innerHTML = `<div class="empty">${ic(this.o.emptyIcon || 'folder')}<div>${esc(this.o.emptyText || t('empty'))}</div></div>`; return; }
    const grouped = (cls, cell) => {
      let out = '', open = false, last = null;
      this.items.forEach((it, i) => {
        const g = this.o.group ? this.o.group(it) : '';
        if (g !== last) { if (open) out += '</div>'; if (g) out += `<div class="gh">${esc(g)}</div>`; out += `<div class="${cls}">`; open = true; last = g; }
        out += cell(it, i);
      });
      return out + '</div>';
    };
    if (m === 'photos') {
      this.el.innerHTML = grouped('photos', (it, i) => `<div class="ph ${sel && sel.has(it.p) ? 'sel' : ''}" data-i="${i}"><img loading="lazy" src="thumb?s=256&p=${encodeURIComponent(it.p)}" onerror="this.style.opacity=0">${kindOf(it.n) === 'video' ? `<span class="dur">▶</span>` : ''}${dot(it.p)}</div>`);
      return;
    }
    const sub = it => this.o.sub ? this.o.sub(it) : it.d ? `${fmtDate(it.m)} · ${it.c} ${t('items')}` : `${fmtDate(it.m)} · ${fmtSize(it.s)}`;
    this.el.innerHTML = grouped(m === 'grid' ? 'grid' : 'list', (it, i) => `<div class="it ${sel && sel.has(it.p) ? 'sel' : ''}" data-i="${i}">${typeIcon(it)}<div class="meta"><div class="nm">${dot(it.p)}${esc(it.n)}</div><div class="sub">${esc(sub(it))}</div></div>${sel ? '<div class="chk"></div>' : it.d ? ic('back', 'arr').replace('<svg', '<svg style="transform:rotate(180deg)"') : ''}</div>`);
  }
  bind() {
    let timer = null, long = false, sx = 0, sy = 0;
    const idx = e => { const n = e.target.closest('[data-i]'); return n ? +n.dataset.i : -1; };
    this.el.addEventListener('touchstart', e => {
      const i = idx(e); if (i < 0) return; long = false; sx = e.touches[0].clientX; sy = e.touches[0].clientY;
      const it = this.items[i], can = this.o.drag && e.touches.length === 1; let held = false, keep = false, dragging = false;
      clearTimeout(timer);
      timer = setTimeout(() => { long = held = true; vibrate(); keep = can && Sel.list === this && Sel.set.has(it.p); if (!keep) this.longPress(this.items.indexOf(it)); }, 430);
      // Список после выделения рисуется заново, поэтому дальше слушаем саму нажатую деталь: события пальца приходят только ей.
      const n = e.target, move = ev => {
        const c = ev.touches[0], far = Math.abs(c.clientX - sx) > 8 || Math.abs(c.clientY - sy) > 8;
        if (!held) { if (far) clearTimeout(timer); return; }
        if (ev.cancelable) ev.preventDefault();
        if (can && far && !dragging && Sel.list === this) dragging = Drag.start(selItems());
        if (dragging) Drag.move(c.clientX, c.clientY);
      }, end = ev => {
        clearTimeout(timer); ['touchmove', 'touchend', 'touchcancel'].forEach(k => n.removeEventListener(k, k === 'touchmove' ? move : end));
        if (dragging) { ev.preventDefault(); long = false; Drag.end(ev.type === 'touchend'); }
        else if (held && keep && Sel.list === this) toggleSel(it.p);
        if (held) setTimeout(() => long = false, 60);
      };
      n.addEventListener('touchmove', move, { passive: false }); n.addEventListener('touchend', end); n.addEventListener('touchcancel', end);
    }, { passive: true });
    this.el.addEventListener('touchmove', () => { }, { passive: false }); // чтобы прокрутку можно было остановить при перетаскивании
    this.el.addEventListener('contextmenu', e => { e.preventDefault(); const i = idx(e); if (i >= 0 && !long) { long = true; this.longPress(i); setTimeout(() => long = false, 50); } });
    this.el.addEventListener('click', e => {
      if (long) { long = false; return; }
      const i = idx(e); if (i < 0) return;
      const it = this.items[i];
      if (Sel.list === this) { toggleSel(it.p); return; }
      if (Sel.list) clearSel();
      this.o.onOpen(it, this.items);
    });
  }
  longPress(i) {
    if (this.o.noSelect) { this.o.onLong && this.o.onLong(this.items[i]); return; }
    if (Sel.list !== this) { clearSel(true); Sel.list = this; }
    toggleSel(this.items[i].p);
  }
}
function toggleSel(p) { Sel.set.has(p) ? Sel.set.delete(p) : Sel.set.add(p); if (!Sel.set.size) clearSel(); else { Sel.list.render(); updateBars(); } }
function clearSel(silent) { const l = Sel.list; Sel.list = null; Sel.set.clear(); if (l) l.render(); if (!silent) updateBars(); if (l && dirty) refreshSoon(); }
function selItems() { return Sel.list ? Sel.list.items.filter(i => Sel.set.has(i.p)) : []; }

/* ===================== Перетаскивание ===================== */
/** Держим файл и тянем: на другую панель, на папку или на строку пути. Над папкой можно задержаться, и она откроется. */
const Drag = {
  its: null, x: 0, y: 0, to: null,
  start(its) {
    if (!its.length) return false;
    this.its = its; this.set = new Set(its.map(i => i.p)); this.to = null; this.hover = null;
    const g = this.g = document.createElement('div'); g.id = 'ghost'; g.innerHTML = `${typeIcon(its[0])}<b>${esc(its.length === 1 ? its[0].n : plural(its.length))}</b><small></small>`; $('#app').appendChild(g);
    $('#app').classList.add('dragging'); this.iv = setInterval(() => this.tick(), 30); return true;
  },
  /** Куда попадёт файл, если отпустить здесь. */
  target(x, y) {
    const el = document.elementFromPoint(x, y), pe = el && el.closest('.pane'); if (!pe) return null;
    const pn = panes.find(p => p.el === pe), cr = el.closest('.crumbs [data-p]'), row = el.closest('.scroll [data-i]'); if (!pn) return null;
    let p = pn.path, n = pe, it = row && pn.items[+row.dataset.i], dir = false;
    if (cr) { p = cr.dataset.p; n = cr; } else if (it && it.d && !this.set.has(it.p)) { p = it.p; n = row; dir = true; }
    // В ту же папку и внутрь самих себя переносить нельзя.
    if (this.its.every(i => parent(i.p) === p) || this.its.some(i => i.d && (p === i.p || p.startsWith(i.p + '/')))) return { pn, n: null, sc: pe.querySelector('.scroll') };
    return { pn, n, p, dir, sc: pe.querySelector('.scroll') };
  },
  move(x, y) { this.x = x; this.y = y; this.g.style.transform = `translate(${Math.max(8, Math.min(innerWidth - 228, x - 60))}px,${y - 74}px)`; this.look(); },
  look() {
    const o = this.target(this.x, this.y), key = o && o.n ? o.p + (o.dir ? '/' : '') : null;
    $$('.drop').forEach(e => e !== (o && o.n) && e.classList.remove('drop')); if (o && o.n) o.n.classList.add('drop');
    if (key !== this.hover) { this.hover = key; this.since = Date.now(); this.g.querySelector('small').textContent = key ? '→ ' + (o.p === S.root ? t('internal') : base(o.p)) : ''; }
    this.to = o;
  },
  tick() {
    const o = this.to; if (!o) return;
    const r = o.sc.getBoundingClientRect(), v = this.y < r.top + 46 && this.y > r.top - 10 ? -9 : this.y > r.bottom - 46 ? 9 : 0;
    if (v) { const was = o.sc.scrollTop; o.sc.scrollTop += v; if (o.sc.scrollTop !== was) { this.since = Date.now(); this.look(); return; } }
    if (o.dir && Date.now() - this.since > 900) { vibrate(); const i = panes.indexOf(o.pn); setActive(i); o.pn.path = o.p; loadPane(i); updateWatch(); this.hover = null; this.look(); }
  },
  async end(ok) {
    clearInterval(this.iv); this.g.remove(); $('#app').classList.remove('dragging'); $$('.drop').forEach(e => e.classList.remove('drop'));
    const o = this.to, ps = this.its.map(i => i.p); this.its = this.to = null;
    if (!ok || !o || !o.n) return;
    clearSel();
    const go = async move => { try { await runTask(t(move ? 'moveTo' : 'copyTo'), 'paste', { ps, dst: o.p, move }); toast(t(move ? 'moved' : 'copied')); } catch (e) { toast(errMsg(e)); } afterChange(); };
    menu([{ t: t('move'), icon: 'move', fn: () => go(true) }, { t: t('copy'), icon: 'copy', fn: () => go(false) }], (ps.length === 1 ? base(ps[0]) : plural(ps.length)) + ' → ' + (o.p === S.root ? t('internal') : base(o.p)));
  }
};

/* ===================== Нижние панели ===================== */
function updateBars() {
  const sb = $('#selbar'), ab = $('#actbar'), nav = $('#nav');
  const topPage = pages[pages.length - 1];
  // Полоска музыки видна там же, где нижняя панель; в просмотре на весь экран и при выборе файлов прячется.
  const mini = !!pl && !Sel.list && !((S.clip || S.pick) && S.tab === 'files' && !topPage) && (!topPage || topPage.el.classList.contains('withnav'));
  $('#app').classList.toggle('music', mini);
  $('#app').classList.toggle('over', !!topPage && topPage.el.classList.contains('withnav'));
  if (Sel.list) {
    const n = Sel.set.size, all = Sel.set.size === Sel.list.items.length;
    sb.style.display = 'block'; ab.style.display = 'block'; ab.className = '';
    sb.innerHTML = `<div class="in"><button class="ib" data-a="x">${ic('close')}</button><b>${t('selected', { n })}</b><button class="tb" data-a="all">${all ? t('deselectAll') : t('selectAll')}</button></div>`;
    const one = n === 1;
    const own = Sel.list.o.actions;
    if (own) {
      ab.innerHTML = `<div class="in">${own().map(([a, i, l]) => `<button data-a="${a}" ${a === 'ren' && !one ? 'disabled' : ''}>${ic(i)}${t(l)}</button>`).join('')}</div>`; if (!own().length) ab.style.display = 'none';
    } else ab.innerHTML = `<div class="in"><button data-a="share">${ic('share')}${t('share')}</button><button data-a="copy">${ic('copy')}${t('copy')}</button><button data-a="move">${ic('move')}${t('move')}</button><button data-a="del">${ic('trash')}${t('del')}</button><button data-a="more">${ic('dots')}${t('moreAct')}</button></div>`;
    sb.onclick = e => { const a = e.target.closest('[data-a]')?.dataset.a; if (a === 'x') clearSel(); if (a === 'all') { if (all) clearSel(); else { Sel.list.items.forEach(i => Sel.set.add(i.p)); Sel.list.render(); updateBars(); } } };
    ab.onclick = e => { const a = e.target.closest('[data-a]')?.dataset.a; if (a) own ? Sel.list.o.act(a, selItems()) : selAction(a); };
    $$('[data-a=share]', ab).forEach(b => b.disabled = selItems().some(i => i.d));
    return;
  }
  sb.style.display = 'none';
  const clipBar = (S.clip || S.pick) && S.tab === 'files' && !topPage;
  if (clipBar) {
    ab.style.display = 'block'; ab.className = 'pastebar';
    const lbl = S.pick ? S.pick.label : t(S.clip.move ? 'clipMove' : 'clipCopy', { n: S.clip.ps.length });
    const okT = S.pick ? S.pick.okText : S.clip.move ? t('moveHere') : t('pasteHere');
    ab.innerHTML = `<div class="in"><button class="btn gray" data-a="x">${t('cancel')}</button><button class="btn" data-a="ok">${esc(okT)}</button></div>`;
    ab.insertAdjacentHTML('afterbegin', `<div class="sec" style="padding:8px 22px 0;justify-content:center">${esc(lbl)}</div>`);
    ab.onclick = e => { const a = e.target.closest('[data-a]')?.dataset.a; if (a === 'x') { S.clip = null; const pk = S.pick; S.pick = null; pk && pk.cancel && pk.cancel(); updateBars(); } if (a === 'ok') doPaste(); };
  } else { ab.style.display = 'none'; }
  nav.style.display = clipBar ? 'none' : 'flex';
  $('#app').classList.toggle('nonav', !!clipBar);
}

/* ===================== Навигация и страницы ===================== */
const pages = [];
function pushPage(html, { onBack, withNav, cls = '' } = {}) {
  const el = document.createElement('div'); el.className = 'page ' + cls + (withNav ? ' withnav' : ''); el.innerHTML = html;
  $('#pages').appendChild(el); const pg = { el, onBack }; pages.push(pg); if (Sel.list) clearSel(); updateBars(); return pg;
}
function popPage() { const p = pages.pop(); if (p) { p.el.remove(); p.onClose && p.onClose(); } updateBars(); }
function closePagesAll() { while (pages.length) popPage(); }
window.goBack = function () {
  if (sheets.length) { const s = sheets[sheets.length - 1]; if (!s.opts.modal) s.close(); return true; }
  if (Sel.list) { clearSel(); return true; }
  if (pages.length) { const p = pages[pages.length - 1]; if (p.onBack && p.onBack()) return true; popPage(); return true; }
  if (S.tab === 'files') {
    const pn = panes[active];
    if (pn.path !== rootOf(pn.path)) { openPath(parent(pn.path)); return true; }
    if (S.clip || S.pick) { S.clip = null; S.pick = null; updateBars(); return true; }
  }
  const up = { files: 'storage', clean: 'tools' }[S.tab] || S.startTab;
  if (S.tab !== up) { setTab(up); return true; }
  return false;
};
const NAV = { files: 'storage', clean: 'tools' }; // внутренние экраны и их вкладка
function setTab(tb) {
  S.tab = tb; $('#app').dataset.tab = tb; closePagesAll(); clearSel(true);
  $$('.tab').forEach(e => e.classList.toggle('on', e.id === 'tab-' + tb));
  $$('#nav button').forEach(b => b.classList.toggle('on', b.dataset.t === (NAV[tb] || tb)));
  ({ recent: renderRecent, storage: renderStorage, files: renderFiles, clean: renderClean, tools: renderTools })[tb]();
  updateBars(); updateWatch();
}
function renderNav() {
  $('#nav').innerHTML = [['recent', 'clock'], ['storage', 'folder'], ['tools', 'more']]
    .map(([k, i]) => `<button data-t="${k}" class="${(NAV[S.tab] || S.tab) === k ? 'on' : ''}">${ic(i)}<span>${t(k)}</span></button>`).join('');
  $('#nav').onclick = e => { const b = e.target.closest('[data-t]'); if (b) setTab(b.dataset.t); };
}

/* ===================== Автообновление ===================== */
let dirty = false, refreshT = null;
/** Перечитать то, что сейчас на экране. Пока выделены файлы или открыт лист, ждём. */
function refreshAll(user) {
  if (Sel.list || (sheets.length && !user)) { dirty = true; return Promise.resolve(); }
  dirty = false; const w = [];
  if (S.tab === 'recent') w.push(loadRecent());
  if (S.tab === 'storage') { w.push(loadStats()); drawFavs(); drawLabels(); }
  if (S.tab === 'files') reloadPanes(); else pages.forEach(p => p.reload && !p.noAuto && w.push(p.reload()));
  return Promise.all(w).catch(() => { });
}
function refreshSoon() { clearTimeout(refreshT); refreshT = setTimeout(() => refreshAll(), 150); }
function updateWatch() { try { call('watch', { ps: S.tab === 'files' ? panes.filter((p, i) => p.path && (i === 0 || S.dual)).map(p => p.path) : [] }); } catch (e) { } }
window.onFsChange = refreshSoon;
window.onMediaChange = () => { if (started) refreshSoon(); };
/** Жест «потянуть вниз». */
(function pull() {
  let y0 = null, sc = null, d = 0;
  const p = $('#pull');
  const reset = () => { y0 = null; d = 0; p.style.transform = ''; p.classList.remove('on', 'spin'); };
  document.addEventListener('touchstart', e => {
    y0 = null; if (!started || e.touches.length > 1 || Sel.list || sheets.length || e.target.closest('.viewer,textarea,input')) return;
    sc = e.target.closest('.scroll,.tab'); if (sc && sc.scrollTop <= 0 && !(sc.id === 'tab-files' || sc.id === 'tab-clean')) { y0 = e.touches[0].clientY; d = 0; }
  }, { passive: true });
  document.addEventListener('touchmove', e => {
    if (y0 == null) return; d = e.touches[0].clientY - y0;
    if (d < 0 || sc.scrollTop > 0) { reset(); return; }
    if (d > 12) { p.classList.add('on'); p.style.transform = `translate(-50%,${Math.min(90, d * .5)}px) rotate(${d * 2}deg)`; }
  }, { passive: true });
  document.addEventListener('touchend', () => {
    if (y0 == null) return; const go = d > 110; y0 = null;
    if (!go) { reset(); return; }
    vibrate(); p.style.transform = 'translate(-50%,60px)'; p.classList.add('spin');
    Promise.all([refreshAll(true), new Promise(r => setTimeout(r, 450))]).then(() => { reset(); toast(t('refreshed')); });
  });
  document.addEventListener('touchcancel', reset);
})();

/* ===================== Недавние ===================== */
let statsCache = null, rootsCache = null, recentItems = null, recentList = null, recentKind = 'all';
function dayName(ms) { const s = fmtDate(ms); return s.slice(0, s.lastIndexOf(' ')); }
function head(title, extra = '') { return `<div class="top"><h1>${title}</h1>${extra}<button class="ib" data-h="search" aria-label="${t('search')}">${ic('search')}</button><button class="ib" data-h="set" aria-label="${t('settings')}">${ic('gear')}</button></div>`; }
function bindHead(el) { el.querySelector('.top').onclick = e => { const a = e.target.closest('[data-h]')?.dataset.h; if (a === 'search') openSearch(S.root, true); if (a === 'set') openSettings(); }; }
function renderRecent() {
  const el = $('#tab-recent');
  el.innerHTML = head(t('recent')) + `<div class="chips">${['all', 'image', 'video', 'audio', 'doc', 'apk', 'archive'].map(k => `<button data-k="${k}" class="${k === recentKind ? 'on' : ''}">${t(k)}</button>`).join('')}</div><div id="rlist"><div class="empty">…</div></div>`;
  bindHead(el);
  el.querySelector('.chips').onclick = e => { const b = e.target.closest('[data-k]'); if (!b) return; clearSel(); recentKind = b.dataset.k; $$('.chips button', el).forEach(x => x.classList.toggle('on', x === b)); drawRecent(); };
  recentList = new FileList($('#rlist'), { onOpen: (it, all) => openItem(it, all), emptyText: t('noRecent'), emptyIcon: 'clock', group: it => dayName(it.m), mode: () => recentKind === 'image' || recentKind === 'video' ? 'photos' : 'list', sub: it => `${fmtDate(it.m).split(' ').pop()} · ${fmtSize(it.s)} · ${base(parent(it.p))}` });
  if (recentItems) drawRecent();
  loadRecent();
}
function drawRecent() { recentList.set((recentItems || []).filter(i => recentKind === 'all' || (recentKind === 'doc' ? ['doc', 'text'].includes(kindOf(i.n)) : kindOf(i.n) === recentKind))); }
function loadRecent() { return task('recent').then(r => { recentItems = r; if (S.tab === 'recent' && !Sel.list) drawRecent(); }).catch(e => { if (!recentItems) { recentItems = []; drawRecent(); } }); }

/* ===================== Память ===================== */
function renderStorage() {
  const el = $('#tab-storage');
  el.innerHTML = head(t('storage')) + `<div class="card stor" id="stor"></div><div id="favs"></div><div id="smart"></div><div id="labels"></div>
  <div class="sec">${t('categories')}</div>
  <div class="tiles">${['image', 'video', 'audio', 'doc', 'download', 'telegram', 'apk', 'archive'].map(k => `<button class="tile" data-c="${k}"><div class="ico" style="--c:${CAT[k].c}">${ic(CAT[k].i)}</div><div><b>${t(k)}</b><small id="cnt-${k}">&nbsp;</small></div></button>`).join('')}</div>`;
  bindHead(el);
  el.querySelector('.tiles').onclick = e => { const b = e.target.closest('[data-c]'); if (b) openCategory(b.dataset.c); };
  drawStorage(); drawFavs(); drawSmart(); drawLabels(); loadStats();
}
function loadStats() { return task('stats').then(s => { statsCache = s; if (S.tab === 'storage') drawStorage(); }).catch(() => { }); }
function drawStorage() {
  const el = $('#stor'); if (!el) return;
  try { rootsCache = call('roots'); } catch (e) { rootsCache = rootsCache || []; }
  const r = rootsCache.find(x => x.primary) || { total: 0, free: 0 }, pc = v => r.total ? v / r.total * 100 : 0;
  const used = r.total - r.free, s = statsCache;
  const segs = s ? ['image', 'video', 'audio', 'doc', 'apk', 'archive'].map(k => [k, s[k].size]) : [];
  const known = segs.reduce((a, b) => a + b[1], 0);
  const bar = s ? segs.map(([k, v]) => `<i style="width:${pc(v)}%;background:${CAT[k].c}"></i>`).join('') + `<i style="width:${Math.max(0, pc(used - known))}%;background:#A9B1BD"></i>` : `<i style="width:${pc(used)}%;background:var(--acc)"></i>`;
  const sd = rootsCache.filter(x => !x.primary).map(x => `<button class="opt sdrow" data-p="${esc(x.path)}">${ic('sd')}<div class="meta">${esc(x.name)}<small>${fmtSize(x.total - x.free)} ${t('of')} ${fmtSize(x.total)}</small></div></button>`).join('');
  el.innerHTML = `<button class="storin" data-p="${esc(S.root)}"><div class="row1"><div><b>${fmtSize(r.free)}</b><small>${t('free')} ${t('of')} ${fmtSize(r.total)}</small></div><div class="pct">${Math.round(pc(used))}% <small>${t('used')}</small></div></div>
  <div class="bar">${bar}</div></button>
  <div class="two"><button class="btn" data-p="${esc(S.root)}">${ic('folder')}${t('openFolders')}</button><button class="btn gray stclean">${ic('clean')}${t('clean')}</button></div>${sd}`;
  el.querySelector('.stclean').onclick = () => setTab('clean');
  $$('[data-p]', el).forEach(b => b.onclick = () => openPath(b.dataset.p, 0));
  if (s) for (const k in CAT) { const c = $('#cnt-' + k); if (c && s[k]) c.textContent = `${s[k].count} · ${fmtSize(s[k].size)}`; }
}
function drawFavs() {
  const el = $('#favs'); if (!el) return;
  const l = S.favs.filter(p => { try { return call('exists', { p }); } catch (e) { return false; } });
  el.innerHTML = (l.length ? `<div class="sec">${t('favs')}</div><div class="favs">${l.map(p => `<button data-p="${esc(p)}">${folderIcon()}<span>${esc(p === S.root ? t('internal') : base(p))}</span></button>`).join('')}</div>` : '');
  el.onclick = e => { const b = e.target.closest('[data-p]'); if (b) openPath(b.dataset.p, 0); };
}
function drawLabels() {
  const el = $('#labels'); if (!el) return;
  let n = []; try { n = call('labelCounts'); } catch (e) { }
  // Пока нет ни избранного, ни меток, хватает одной строки подсказки.
  el.innerHTML = (n.some(x => x) ? `<div class="sec">${t('labels')}</div><div class="lchips">${LABELS.map((c, i) => n[i] ? `<button data-c="${i + 1}"><i class="lb" style="background:${c}"></i>${t('labelV')[i]}<small>${n[i]}</small></button>` : '').join('')}</div>` : $('#favs').childElementCount ? '' : `<div class="hint small">${t('emptyHint')}</div>`);
  el.onclick = e => { const b = e.target.closest('[data-c]'); if (b) openCategory('label', +b.dataset.c); };
}
function toggleFav(p) { const on = !S.favs.includes(p); S.favs = on ? [...S.favs, p] : S.favs.filter(x => x !== p); store.set('favs', S.favs); toast(t(on ? 'favAdded' : 'favRemoved')); }

/* ===================== Категории ===================== */
function openCategory(cat, color) {
  if (cat === 'telegram') {
    const cands = [S.root + '/Android/media/org.telegram.messenger/Telegram', S.root + '/Telegram', S.root + '/Download/Telegram'];
    const p = cands.find(x => { try { return call('exists', { p: x }); } catch (e) { return false; } });
    if (!p) { toast(t('empty')); return; }
    setTab('files'); openPath(p); return;
  }
  const photos = cat === 'image' || cat === 'video' || (cat === 'smart' && color.kinds.length > 0 && color.kinds.every(k => k === 'image' || k === 'video'));
  let mode = photos ? 'photos' : 'list';
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${cat === 'label' ? `<i class="lb" style="background:${LABELS[color - 1]}"></i>${t('labelV')[color - 1]}` : cat === 'smart' ? esc(smartName(color)) : t(cat)}</h2>${cat === 'smart' ? `<button class="ib" data-a="edit" aria-label="${t('edit')}">${ic('edit')}</button>` : ''}<button class="ib" data-a="view">${ic(photos ? 'list' : 'grid')}</button><button class="ib" data-a="sort">${ic('sort')}</button></div>
    <div class="bar2"><span class="grow" id="ccount"></span></div><div class="scroll"><div class="empty">…</div></div>`, { withNav: true });
  const fl = new FileList(pg.el.querySelector('.scroll'), { onOpen: (it, all) => openItem(it, all), mode: () => mode });
  let items = [], sortBy = 'date';
  const draw = () => { fl.set(sortItems(items, sortBy, sortBy === 'name')); pg.el.querySelector('#ccount').textContent = plural(items.length) + ' · ' + fmtSize(items.reduce((a, b) => a + (b.s || 0), 0)); };
  pg.reload = () => task(cat === 'recent' ? 'recent' : cat === 'label' ? 'labeled' : cat === 'smart' ? 'smart' : 'category', cat === 'smart' ? color : { cat, c: color }).then(r => { items = r; draw(); });
  pg.reload().catch(e => toast(errMsg(e)));
  pg.el.querySelector('.hdr').onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back') popPage();
    if (a === 'edit') smartForm(color);
    if (a === 'view') { mode = mode === 'list' ? (photos ? 'photos' : 'grid') : 'list'; e.target.closest('button').innerHTML = ic(mode === 'list' ? (photos ? 'grid' : 'grid') : 'list'); fl.render(); }
    if (a === 'sort') menu([['date', 'byDate'], ['name', 'byName'], ['size', 'bySize']].map(([k, l]) => ({ t: t(l), v: sortBy === k ? '✓' : '', fn: () => { sortBy = k; draw(); } })), t('sort'));
  };
}
function sortItems(items, by, asc) {
  const a = [...items], dir = asc ? 1 : -1;
  const cmp = { name: (x, y) => x.n.localeCompare(y.n, undefined, { numeric: true, sensitivity: 'base' }), date: (x, y) => x.m - y.m, size: (x, y) => (x.s || 0) - (y.s || 0), type: (x, y) => extOf(x.n).localeCompare(extOf(y.n)) || x.n.localeCompare(y.n) }[by];
  a.sort((x, y) => (y.d - x.d) || cmp(x, y) * dir);
  return a;
}

/* ===================== Файлы (одна или две панели) ===================== */
const panes = [{ path: null, items: [] }, { path: null, items: [] }];
let active = 0;
function rootOf(p) { const r = (rootsCache || []).map(x => x.path).find(x => p === x || p.startsWith(x + '/')); return r || S.root; }
function renderFiles() {
  const el = $('#tab-files');
  el.innerHTML = `<div class="hdr"><button class="ib" data-a="up" aria-label="${t('storage')}">${ic('back')}</button><h2>${t('files')}</h2><button class="ib" data-a="search">${ic('search')}</button><button class="ib ${S.dual ? 'on' : ''}" data-a="dual">${ic('split')}</button><button class="ib" data-a="more">${ic('dots')}</button></div>
  <div class="panes ${S.dual ? '' : ''}">${[0, 1].map(i => `<div class="pane ${i === active ? 'act' : ''}" id="pane${i}" style="${i === 1 && !S.dual ? 'display:none' : ''}"><div class="crumbs"></div><div class="bar2"><span class="grow"></span><button data-a="sort">${ic('sort')}<span></span></button></div><div class="scroll"></div></div>`).join('')}</div>
  <button class="fab" id="fab">${ic('plus')}</button>`;
  el.classList.toggle('dual', S.dual);
  el.style.overflow = 'hidden';
  el.querySelector('.hdr').onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'up') setTab('storage');
    if (a === 'search') openSearch(panes[active].path);
    if (a === 'dual') { S.dual = !S.dual; store.set('dual', S.dual); if (!S.dual) active = 0; renderFiles(); }
    if (a === 'more') filesMenu();
  };
  $('#fab').onclick = createMenu;
  for (const i of [0, 1]) {
    const pe = $('#pane' + i), pn = panes[i];
    pn.el = pe;
    pn.list = new FileList(pe.querySelector('.scroll'), { drag: true, onOpen: (it, all) => { setActive(i); it.d ? openPath(it.p, i) : openItem(it, all); } });
    pe.addEventListener('touchstart', () => setActive(i), { passive: true });
    pe.addEventListener('mousedown', () => setActive(i));
    pe.querySelector('.bar2').onclick = e => { if (e.target.closest('[data-a=sort]')) sortMenu(); };
    pe.querySelector('.crumbs').onclick = e => { const b = e.target.closest('[data-p]'); if (b) { setActive(i); openPath(b.dataset.p, i); } };
    if (!pn.path) pn.path = S.root;
    if (i === 0 || S.dual) loadPane(i);
  }
}
function setActive(i) { if (active === i) return; active = i; $$('.pane').forEach((p, k) => p.classList.toggle('act', k === i)); }
function openPath(p, i = active) { panes[i].path = p; if (S.tab !== 'files' || pages.length) setTab('files'); else { loadPane(i); updateWatch(); } }
function loadPane(i, keepScroll) {
  const pn = panes[i]; if (!pn.el) return;
  let r;
  try { r = call('list', { p: pn.path, hidden: S.hidden }); } catch (e) { toast(errMsg(e)); r = { items: [] }; }
  if (r.ok === false && pn.path !== S.root && !call('exists', { p: pn.path })) { pn.path = rootOf(pn.path); return loadPane(i); } // папку удалили
  pn.items = sortItems(r.items, S.sort, S.asc);
  const sc = pn.el.querySelector('.scroll'), top = sc.scrollTop;
  if (Sel.list === pn.list) clearSel(true);
  pn.list.set(pn.items);
  sc.scrollTop = keepScroll ? top : 0;
  // хлебные крошки
  const root = rootOf(pn.path), rootName = (rootsCache || []).find(x => x.path === root && !x.primary)?.name || t('internal');
  const parts = pn.path === root ? [] : pn.path.slice(root.length + 1).split('/');
  let acc = root;
  const cr = pn.el.querySelector('.crumbs');
  cr.innerHTML = `<button data-p="${esc(root)}">${esc(rootName)}</button>` + parts.map(x => { acc += '/' + x; return `<span class="sep">›</span><button data-p="${esc(acc)}">${esc(x)}</button>`; }).join('');
  cr.scrollLeft = 99999;
  const nd = pn.items.filter(x => x.d).length;
  pn.el.querySelector('.bar2 .grow').textContent = plural(pn.items.length);
  pn.el.querySelector('.bar2 [data-a=sort] span').textContent = t({ name: 'byName', date: 'byDate', size: 'bySize', type: 'byType' }[S.sort]);
}
function reloadPanes() { for (const i of [0, 1]) if (i === 0 || S.dual) loadPane(i, true); pages.forEach(p => p.reload && p.reload()); }
function sortMenu() {
  menu([...[['name', 'byName'], ['date', 'byDate'], ['size', 'bySize'], ['type', 'byType']].map(([k, l]) => ({ t: t(l), v: S.sort === k ? '✓' : '', fn: () => { S.sort = k; store.set('sort', k); reloadPanes(); } })),
    '-', { t: t('asc'), v: S.asc ? '✓' : '', fn: () => { S.asc = true; store.set('asc', true); reloadPanes(); } }, { t: t('desc'), v: !S.asc ? '✓' : '', fn: () => { S.asc = false; store.set('asc', false); reloadPanes(); } }], t('sort'));
}
function filesMenu() {
  const cur = panes[active].path;
  menu([
    { t: t(S.favs.includes(cur) ? 'favDel' : 'favAdd'), icon: 'star', fn: () => toggleFav(cur) },
    { t: t('newFolder'), icon: 'folder', fn: () => mkFolder() },
    { t: t('sfTitle'), icon: 'sortf', fn: () => sortFolder(cur) },
    ...(store.get('lastSort', null)?.dir === cur ? [{ t: t('sfUndo'), icon: 'restore', fn: undoSort }] : []),
    { t: S.view === 'list' ? t('viewGrid') : t('viewList'), icon: S.view === 'list' ? 'grid' : 'list', fn: () => { S.view = S.view === 'list' ? 'grid' : 'list'; store.set('view', S.view); panes.forEach(p => p.list && (p.list.key = null)); reloadPanes(); } },
    { t: t('sort'), icon: 'sort', fn: sortMenu },
    { t: t('showHidden'), icon: 'eye', v: S.hidden ? '✓' : '', fn: () => { S.hidden = !S.hidden; store.set('hidden', S.hidden); reloadPanes(); } },
    { t: t('dual'), icon: 'split', v: S.dual ? '✓' : '', fn: () => { S.dual = !S.dual; store.set('dual', S.dual); if (!S.dual) active = 0; renderFiles(); } },
  ]);
}
function createMenu() { menu([{ t: t('newFolder'), icon: 'folder', fn: mkFolder }, { t: t('newFile'), icon: 'newf', fn: mkFile }]); }
async function mkFolder() {
  const n = await promptBox(t('newFolder'), t('newFolder'), { okText: t('create') }); if (!n) return;
  try { call('mkdir', { dir: panes[active].path, name: n }); loadPane(active, true); } catch (e) { toast(errMsg(e)); }
}
async function mkFile() {
  const n = await promptBox(t('newFile'), 'new.txt', { okText: t('create'), selectStem: true }); if (!n) return;
  try { call('newFile', { dir: panes[active].path, name: n }); loadPane(active, true); } catch (e) { toast(errMsg(e)); }
}

/* ===================== Действия над выделенным ===================== */
async function selAction(a) {
  const its = selItems(), ps = its.map(i => i.p);
  if (!its.length) return;
  if (a === 'share') { call('share', { ps }); clearSel(); return; }
  if (a === 'copy' || a === 'move') {
    clearSel();
    if (S.dual && S.tab === 'files' && !pages.length) {
      const dst = panes[1 - active].path;
      try { await runTask(t(a === 'move' ? 'moveTo' : 'copyTo'), 'paste', { ps, dst, move: a === 'move' }); toast(t(a === 'move' ? 'moved' : 'copied')); } catch (e) { toast(errMsg(e)); }
      reloadPanes(); return;
    }
    S.clip = { ps, move: a === 'move' }; S.pick = null;
    if (S.tab !== 'files' || pages.length) { const d = parent(ps[0]); panes[active].path = d; setTab('files'); }
    updateBars(); toast(t('choosePlace')); return;
  }
  if (a === 'del') { clearSel(); return deleteItems(ps); }
  if (a === 'more') {
    const one = its.length === 1 ? its[0] : null;
    const items = [];
    items.push(one ? { t: t('rename'), icon: 'edit', fn: () => renameItem(one) } : { t: t('renameMany'), icon: 'edit', fn: () => renameMany(its) });
    items.push({ t: t('label'), icon: 'label', fn: () => labelDialog(ps) });
    if (one && one.d) items.push({ t: t(S.favs.includes(one.p) ? 'favDel' : 'favAdd'), icon: 'star', fn: () => toggleFav(one.p) });
    if (one && !one.d) items.push({ t: t('showInFolder'), icon: 'folder', fn: () => openPath(parent(one.p)) });
    items.push({ t: t('compress'), icon: 'zip', fn: () => compressDialog(ps) });
    if (one && !one.d && kindOf(one.n) === 'archive') items.push({ t: t('extract'), icon: 'extract', fn: () => extractFlow(one.p) });
    if (one && !one.d) items.push({ t: t('openWith'), icon: 'openw', fn: () => call('open', { p: one.p, chooser: true }) });
    items.push({ t: t('netTo'), icon: 'pc', fn: () => { S.netSend = ps; openNet(); } });
    items.push({ t: t('toVault'), icon: 'lock', fn: () => toVault(ps) });
    if (one) items.push({ t: t('copyPath'), icon: 'link', fn: () => { call('copyText', { t: one.p }); toast(t('copied')); } });
    if (one) items.push({ t: t('props'), icon: 'info', fn: () => props(one) });
    items.push('-', { t: t('delPerm'), icon: 'trash', red: true, fn: () => deleteItems(ps, true) });
    clearSel();
    menu(items);
  }
}
async function deleteItems(ps, forever) {
  const perm = forever || !S.useTrash;
  const ok = await confirmBox(t('delTitle', { n: ps.length === 1 ? '«' + base(ps[0]) + '»' : plural(ps.length) }), perm ? t('delForever') : t('delTrash'), t('del'), true);
  if (!ok) return false;
  let done = false;
  try { await runTask(t('deleting'), perm ? 'delete' : 'trash', { ps }); toast(perm ? t('deletedForever') : t('deleted')); done = true; } catch (e) { toast(errMsg(e)); }
  afterChange(); return done;
}
async function renameItem(it) {
  const n = await promptBox(t('rename'), it.n, { selectStem: !it.d }); if (!n || n === it.n) return;
  try { call('rename', { items: [{ p: it.p, name: n }] }); if (S.favs.includes(it.p)) { S.favs = S.favs.map(x => x === it.p ? join(parent(it.p), n) : x); store.set('favs', S.favs); } } catch (e) { toast(errMsg(e)); }
  afterChange();
}
/** После своих действий обновляем и папки, и экран под ними. */
function afterChange() { statsCache = null; if (S.tab === 'files') reloadPanes(); else refreshAll(true); }
function renameMany(its) {
  const names = (tpl, from) => { const w = String(from + its.length - 1).length; return its.map((x, i) => { const num = String(from + i).padStart(w, '0'), e = !x.d && extOf(x.n) ? x.n.slice(x.n.lastIndexOf('.')) : ''; return (tpl.includes('#') ? tpl.replace('#', num) : tpl + ' ' + num) + e; }); };
  const s = sheet(`<h3>${t('renameMany')}</h3><div class="field"><label>${t('tplName')}</label><input class="inp" id="rmn" value="${esc(t('file'))}"></div><div class="field"><label>${t('tplFrom')}</label><input class="inp" id="rmf" type="number" min="0" value="1"></div><div class="msg" id="rmp" style="text-align:left;margin:0"></div>
    <div class="btns"><button class="btn gray" data-a="0">${t('cancel')}</button><button class="btn" data-a="1">${t('rename')}</button></div>`);
  const get = () => names($('#rmn').value.trim(), Math.max(0, parseInt($('#rmf').value) || 0));
  const draw = () => { const n = get(); $('#rmp').textContent = its.slice(0, 3).map((x, i) => x.n + ' → ' + n[i]).join('\n') + (its.length > 3 ? '\n…' : ''); };
  s.el.oninput = draw; draw();
  s.el.onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a; if (!a) return;
    if (a === '1') { if (!$('#rmn').value.trim()) return; try { const n = get(); call('rename', { items: its.map((x, i) => ({ p: x.p, name: n[i] })) }); toast(t('renamed', { n: its.length })); } catch (er) { toast(errMsg(er)); return; } }
    s.close(); afterChange();
  };
}
async function doPaste() {
  const dst = panes[active].path;
  if (S.pick) { const pk = S.pick; S.pick = null; updateBars(); pk.ok(dst); return; }
  const c = S.clip; S.clip = null; updateBars();
  try { await runTask(t(c.move ? 'moveTo' : 'copyTo'), 'paste', { ps: c.ps, dst, move: c.move }); toast(t(c.move ? 'moved' : 'copied')); } catch (e) { toast(errMsg(e)); }
  reloadPanes();
}
function props(it) {
  const k = it.d ? t('folder') : (extOf(it.n).toUpperCase() || t('file'));
  const s = sheet(`<h3>${t('props')}</h3><div>
    <div class="kv"><span>${t('name')}</span><b>${esc(it.n)}</b></div>
    <div class="kv"><span>${t('path')}</span><b>${esc(parent(it.p))}</b></div>
    <div class="kv"><span>${t('type')}</span><b>${esc(k)}</b></div>
    <div class="kv"><span>${t('size')}</span><b id="psz">${it.d ? t('calc') : fmtSize(it.s) + ` (${(it.s || 0).toLocaleString()} B)`}</b></div>
    <div class="kv"><span>${t('modified')}</span><b>${fmtDate(it.m)}</b></div><div id="papk"></div></div>
    <div class="btns"><button class="btn">${t('close')}</button></div>`);
  s.el.querySelector('.btn').onclick = () => s.close();
  if (it.d) task('size', { p: it.p }).then(r => { const e = $('#psz'); if (e) e.textContent = `${fmtSize(r.s)} · ${r.files} ${t('files_n')}`; }).catch(() => { });
  if (extOf(it.n) === 'apk') { try { const a = call('apkInfo', { p: it.p }); if (a) $('#papk').innerHTML = `<div class="kv"><span>${t('apkInfo')}</span><b>${esc(a.label)} ${esc(a.ver || '')}</b></div><div class="kv"><span>${t('pkg')}</span><b>${esc(a.pkg)}</b></div><div class="kv"><span>${t('installedV')}</span><b>${esc(a.installed || t('notInstalled'))}</b></div>`; } catch (e) { } }
}

/* ===================== Открытие файлов ===================== */
function openItem(it, all) {
  if (it.d) { setTab('files'); openPath(it.p); return; }
  const k = kindOf(it.n);
  if (canRead(it.n) && (S.builtin || k === 'text' || k === 'archive')) return openReader(it.p);
  if (k === 'archive' && !/\.(apks|xapk|jar)$/i.test(it.n)) return openArchive(it.p);
  if (k === 'image' && !/\.svg$/i.test(it.n)) return openViewer((all || [it]).filter(x => !x.d && kindOf(x.n) === 'image'), it.p);
  if (k === 'text' && (it.s || 0) < 2e6) return openEditor(it.p);
  if (extOf(it.n) === 'mtz') return importPackFile(it.p);
  if (S.builtin && k === 'audio') { playMusic(it, all); return; }
  if (S.builtin && k === 'video') { call('play', { p: it.p }); return; }
  if (S.builtin && extOf(it.n) === 'pdf') return openPdf(it.p);
  try { call('open', { p: it.p }); } catch (e) { toast(errMsg(e)); }
}
/** Файл пришёл из другой программы: открываем своими средствами. */
window.openPending = () => {
  if (!started) return;
  let p = null; try { p = call('pending'); } catch (e) { }
  if (!p) return;
  closePagesAll(); const it = call('item', { p }), k = kindOf(it.n);
  if (k === 'audio') playMusic(it); else if (k === 'video') call('play', { p }); else if (extOf(it.n) === 'pdf') openPdf(p); else openItem(it, [it]);
};
window.openFailed = () => toast(t('openFail'));

/* ---------- Просмотр PDF ---------- */
function openPdf(p) {
  let h; try { h = call('pdfInfo', { p }); } catch (e) { toast(t('pdfFail')); call('open', { p, chooser: true }); return; }
  const w = Math.min(1600, Math.round(innerWidth * devicePixelRatio));
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2 style="font-size:17px">${esc(base(p))}</h2><button class="ib" data-a="share">${ic('share')}</button><button class="ib" data-a="openw">${ic('openw')}</button></div>
    <div class="scroll pdf">${h.map((r, i) => `<div style="aspect-ratio:1/${r}"><img loading="lazy" src="pdf?i=${i}&w=${w}&p=${encodeURIComponent(p)}"><span>${i + 1} / ${h.length}</span></div>`).join('')}</div>`);
  pg.el.querySelector('.hdr').onclick = e => { const a = e.target.closest('[data-a]')?.dataset.a; if (a === 'back') popPage(); if (a === 'share') call('share', { ps: [p] }); if (a === 'openw') call('open', { p, chooser: true }); };
}

/* ---------- Просмотр изображений ---------- */
function openViewer(list, cur) {
  let i = Math.max(0, list.findIndex(x => x.p === cur));
  const pg = pushPage(`<div class="viewer"><div class="vtop"><button class="ib" data-a="back">${ic('back')}</button><b></b><span style="font-size:13px;opacity:.7;padding-right:12px" class="cnt"></span></div>
    <div class="stage"><img></div>
    <div class="vbot"><button data-a="share">${ic('share')}${t('share')}</button><button data-a="info">${ic('info')}${t('props')}</button><button data-a="openw">${ic('openw')}${t('openWith')}</button><button data-a="del">${ic('trash')}${t('del')}</button></div></div>`, { cls: 'noanim' });
  pg.el.style.padding = '0';
  const v = pg.el.querySelector('.viewer'), img = v.querySelector('img'), stage = v.querySelector('.stage');
  let sc = 1, tx = 0, ty = 0;
  const apply = () => img.style.transform = `translate(${tx}px,${ty}px) scale(${sc})`;
  const show = () => { const it = list[i]; img.src = 'raw?p=' + encodeURIComponent(it.p); v.querySelector('b').textContent = it.n; v.querySelector('.cnt').textContent = (i + 1) + ' / ' + list.length; sc = 1; tx = ty = 0; apply(); };
  show();
  let sx, sy, d0, s0, moved, lastTap = 0, tx0, ty0;
  stage.addEventListener('touchstart', e => {
    moved = false;
    if (e.touches.length === 2) { d0 = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY); s0 = sc; }
    else { sx = e.touches[0].clientX; sy = e.touches[0].clientY; tx0 = tx; ty0 = ty; }
    img.style.transition = 'none';
  }, { passive: true });
  stage.addEventListener('touchmove', e => {
    moved = true;
    if (e.touches.length === 2 && d0) { sc = Math.min(5, Math.max(1, s0 * Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY) / d0)); apply(); }
    else if (sc > 1) { tx = tx0 + e.touches[0].clientX - sx; ty = ty0 + e.touches[0].clientY - sy; apply(); }
  }, { passive: true });
  stage.addEventListener('touchend', e => {
    img.style.transition = '';
    if (e.touches.length) return; d0 = null;
    const dx = e.changedTouches[0].clientX - sx;
    if (sc <= 1.01 && moved && Math.abs(dx) > 60) { i = (i + (dx < 0 ? 1 : -1) + list.length) % list.length; show(); return; }
    if (sc < 1.05) { sc = 1; tx = ty = 0; apply(); }
    if (!moved) { const now = Date.now(); if (now - lastTap < 300) { sc = sc > 1 ? 1 : 2.5; tx = ty = 0; apply(); lastTap = 0; } else { lastTap = now; setTimeout(() => { if (lastTap === now) v.classList.toggle('hide'); }, 300); } }
  });
  v.onclick = async e => {
    const a = e.target.closest('[data-a]')?.dataset.a; const it = list[i];
    if (a === 'back') popPage();
    if (a === 'share') call('share', { ps: [it.p] });
    if (a === 'info') props(it);
    if (a === 'openw') call('open', { p: it.p, chooser: true });
    if (a === 'del') { if (!await deleteItems([it.p])) return; list.splice(i, 1); if (!list.length) popPage(); else { i = i % list.length; show(); } }
  };
}

/* ---------- Текстовый редактор ---------- */
function openEditor(p) {
  let f;
  try { f = call('readText', { p }); } catch (e) { toast(errMsg(e)); return; }
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2 style="font-size:17px">${esc(base(p))}</h2><button class="ib" data-a="save">${ic('check')}</button></div><textarea class="editor" spellcheck="false"></textarea>`);
  const ta = pg.el.querySelector('textarea'); ta.value = f.t;
  // Поле ввода само меняет концы строк, поэтому сравниваем с тем, что в нём оказалось.
  let txt = ta.value;
  const save = () => { try { call('writeText', { p, t: ta.value, cs: f.cs, bom: f.bom, crlf: f.crlf }); txt = ta.value; toast(t('savedOk')); return true; } catch (e) { toast(errMsg(e)); return false; } };
  pg.onBack = () => {
    if (ta.value === txt) return false;
    menu([{ t: t('save'), icon: 'check', k: 'save' }, { t: t('dontSave'), icon: 'trash', red: true, k: 'drop' }, { t: t('keepEdit'), icon: 'edit', k: 'stay' }], t('unsaved')).then(x => {
      if (pages.includes(pg) && x && (x.k === 'drop' || x.k === 'save' && save())) popPage();
    });
    return true;
  };
  pg.el.querySelector('.hdr').onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back') pg.onBack() || popPage();
    if (a === 'save') save();
  };
}

/* ===================== Поиск ===================== */
function openSearch(root, all) {
  if (all) root = S.root;
  const pg = pushPage(`<div class="hdr" style="padding-left:6px"><button class="ib" data-a="back">${ic('back')}</button><input class="inp" style="height:44px;border-radius:22px" placeholder="${t('search')}"></div>
    <div class="bar2"><span class="grow">${esc(t('searchIn', { n: root === S.root ? t('searchAll') : base(root) }))}</span></div><div class="scroll"></div>`);
  const inp = pg.el.querySelector('input'), sc = pg.el.querySelector('.scroll');
  const fl = new FileList(sc, { onOpen: (it, all) => openItem(it, all), mode: () => 'list', emptyText: t('noResults'), emptyIcon: 'search', sub: it => parent(it.p).replace(S.root, '') || '/' });
  setTimeout(() => inp.focus(), 100);
  let tm, cur;
  inp.oninput = () => {
    clearTimeout(tm); const q = inp.value.trim();
    if (cur) FM.cancel(cur.id);
    if (q.length < 2) { sc.innerHTML = ''; return; }
    tm = setTimeout(() => { sc.innerHTML = '<div class="empty">…</div>'; cur = task('search', { root, q }); const me = cur; me.then(r => { if (me === cur) fl.set(r); }).catch(() => { }); }, 300);
  };
  pg.el.querySelector('[data-a=back]').onclick = () => popPage();
  pg.reload = () => inp.oninput(); pg.noAuto = true;
}

/* ===================== Архивы ===================== */
const passCache = {};
async function withPassword(p, fn) {
  for (let attempt = 0; attempt < 4; attempt++) {
    try { return await fn(passCache[p] || ''); }
    catch (e) {
      if (e.message !== 'password') throw e;
      const pw = await promptBox(attempt ? t('wrongPass') : t('needPass'), '', { type: 'password', placeholder: t('enterPass') });
      if (pw == null) throw new Error('cancelled');
      passCache[p] = pw;
    }
  }
  throw new Error('password');
}
async function openArchive(p) {
  let info;
  try {
    info = await withPassword(p, async pwd => {
      const r = await runTask(t('working'), 'archList', { p, pwd });
      if (r.kind === '7z' && !r.entries.length && !pwd) throw new Error('password');
      return r;
    });
  } catch (e) { if (e.message !== 'cancelled') toast(errMsg(e)); return; }
  // Строим дерево
  const files = new Map();
  for (const e of info.entries) {
    const n = e.n.replace(/\\/g, '/').replace(/^\/+/, '').replace(/\/+$/, ''); if (!n) continue;
    const parts = n.split('/');
    for (let k = 1; k < parts.length; k++) { const dp = parts.slice(0, k).join('/'); if (!files.has(dp)) files.set(dp, { n: parts[k - 1], p: dp, d: true, m: e.m, c: 0 }); }
    files.set(n, { n: parts[parts.length - 1], p: n, d: e.d, s: e.s, m: e.m, c: 0 });
  }
  const kids = dir => [...files.values()].filter(f => (dir ? f.p.startsWith(dir + '/') : true) && f.p.split('/').length === (dir ? dir.split('/').length + 1 : 1));
  files.forEach(f => { if (f.d) f.c = kids(f.p).length; });
  let cwd = '';
  const total = info.entries.reduce((a, b) => a + Math.max(0, b.s || 0), 0);
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2 style="font-size:18px">${esc(base(p))}</h2><button class="ib" data-a="test">${ic('test')}</button></div>
    <div class="crumbs"></div><div class="bar2"><span class="grow"></span>${info.encrypted ? `<span>🔒</span>` : ''}</div><div class="scroll"></div>
    <div class="foot"><button class="btn" data-a="ex">${ic('extract')}<span>${t('extractAll')}</span></button></div>`);
  const fl = new FileList(pg.el.querySelector('.scroll'), {
    onOpen: async it => {
      if (it.d) { cwd = it.p; draw(); return; }
      // извлечь один файл во временную папку и открыть
      try {
        const tmp = join(call('cacheDir'), String(Math.abs(hash(p))));
        await withPassword(p, pwd => runTask(t('extracting'), 'extract', { p, dst: tmp, pwd, only: [it.p] }));
        openItem({ n: it.n, p: join(tmp, it.p), s: it.s, d: false }, null);
      } catch (e) { if (e.message !== 'cancelled') toast(errMsg(e)); }
    }, mode: () => 'list'
  });
  const draw = () => {
    const list = sortItems(kids(cwd), 'name', true);
    fl.set(list);
    pg.el.querySelector('.bar2 .grow').textContent = plural(info.entries.length) + ' · ' + fmtSize(total);
    let acc = '';
    pg.el.querySelector('.crumbs').innerHTML = `<button data-d="">${esc(base(p))}</button>` + (cwd ? cwd.split('/').map(x => { acc = acc ? acc + '/' + x : x; return `<span class="sep">›</span><button data-d="${esc(acc)}">${esc(x)}</button>`; }).join('') : '');
    updateFoot();
  };
  const updateFoot = () => { const n = Sel.list === fl ? Sel.set.size : 0; pg.el.querySelector('[data-a=ex] span').textContent = n ? t('extractSel', { n }) : t('extractAll'); };
  pg.el.querySelector('.crumbs').onclick = e => { const b = e.target.closest('[data-d]'); if (b) { cwd = b.dataset.d; draw(); } };
  pg.onBack = () => { if (cwd) { cwd = cwd.includes('/') ? parent(cwd) : ''; if (cwd === '/') cwd = ''; draw(); return true; } return false; };
  // В архиве режим выбора: нижняя панель не нужна — кнопка внизу показывает «Распаковать (n)»
  const origLong = fl.longPress.bind(fl);
  fl.longPress = i => { origLong(i); $('#actbar').style.display = 'none'; $('#selbar').style.display = 'none'; updateFoot(); };
  const origOpen = fl.o.onOpen;
  fl.el.addEventListener('click', () => setTimeout(() => { if (Sel.list === fl) { $('#actbar').style.display = 'none'; $('#selbar').style.display = 'none'; } updateFoot(); }, 0));
  pg.el.onclick = async e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back') { popPage(); }
    if (a === 'test') { try { const r = await withPassword(p, pwd => runTask(t('testing'), 'test', { p, pwd })); toast(r); } catch (er) { if (er.message !== 'cancelled') toast(errMsg(er)); } }
    if (a === 'ex') { const only = Sel.list === fl && Sel.set.size ? [...Sel.set] : null; clearSel(true); updateFoot(); extractFlow(p, only); }
  };
  draw();
}
function hash(s) { let h = 0; for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return h; }
async function extractFlow(p, only) {
  const name = stem(base(p)).replace(/\.tar$/i, '').replace(/\.part\d+$/i, '');
  const dir = p.startsWith('/data/') || p.includes('/cache/') ? join(S.root, 'Download') : parent(p);
  const choice = await menu([
    { t: t('toFolder', { n: name }), icon: 'folder', k: 'folder' },
    { t: t('toHere'), icon: 'extract', k: 'here' },
    { t: t('choose'), icon: 'move', k: 'choose' },
  ], t('extractTo'));
  if (!choice) return;
  const go = async dst => {
    try {
      const r = await withPassword(p, pwd => runTask(t('extracting'), 'extract', { p, dst, pwd, only: only || undefined }));
      toast(t('extracted', { n: r.n }));
      closePagesAll(); setTab('files'); openPath(dst);
    } catch (e) { if (e.message !== 'cancelled') toast(errMsg(e)); }
  };
  if (choice.k === 'folder') { let d = join(dir, name), k = 1; while (call('exists', { p: d })) d = join(dir, `${name} (${k++})`); go(d); }
  else if (choice.k === 'here') go(dir);
  else {
    closePagesAll();
    S.clip = null; S.pick = { label: t('extractTo'), okText: t('extractHere'), ok: go };
    panes[active].path = dir; setTab('files');
  }
}
function compressDialog(ps) {
  const first = base(ps[0]);
  const defName = ps.length === 1 ? stem(first) || first : base(parent(ps[0])) || 'archive';
  let fmt = 'zip', level = 2, split = 0;
  const lv = [0, 1, 5, 9];
  const s = sheet(`<h3>${t('compress')}</h3>
    <div class="field"><label>${t('archName')}</label><input class="inp" id="cname" value="${esc(defName)}"></div>
    <div class="field"><label>${t('format')}</label><div class="seg" id="cfmt"><button data-v="zip" class="on">ZIP</button><button data-v="7z">7z</button><button data-v="tgz">TAR.GZ</button></div></div>
    <div class="field"><label>${t('level')}</label><div class="seg" id="clvl">${t('levelV').map((x, i) => `<button data-v="${i}" class="${i === 2 ? 'on' : ''}">${x}</button>`).join('')}</div></div>
    <div class="field" id="cpwf"><label>${t('passOpt')}</label><input class="inp" id="cpw" type="password" autocomplete="off"></div>
    <div class="field" id="cspf"><label>${t('split')}</label><div class="seg" id="csp"><button data-v="0" class="on">${t('noSplit')}</button><button data-v="25">25 MB</button><button data-v="100">100 MB</button><button data-v="1024">1 GB</button></div></div>
    <div class="btns"><button class="btn gray" data-a="0">${t('cancel')}</button><button class="btn" data-a="1">${t('compress')}</button></div>`);
  const segs = (id, fn) => { const el = s.el.querySelector(id); el.onclick = e => { const b = e.target.closest('button'); if (!b) return; $$('button', el).forEach(x => x.classList.toggle('on', x === b)); fn(b.dataset.v); }; };
  const zipOnly = () => { const z = fmt === 'zip'; s.el.querySelector('#cpwf').style.opacity = z ? 1 : .4; s.el.querySelector('#cpw').disabled = !z; s.el.querySelector('#cpwf label').textContent = z ? t('passOpt') : t('passZipOnly'); s.el.querySelector('#cspf').style.display = z ? '' : 'none'; };
  segs('#cfmt', v => { fmt = v; zipOnly(); }); segs('#clvl', v => level = +v); segs('#csp', v => split = +v);
  s.el.onclick = async e => {
    const b = e.target.closest('[data-a]'); if (!b) return;
    if (b.dataset.a === '0') { s.close(); return; }
    const name = s.el.querySelector('#cname').value.trim() || defName, pwd = fmt === 'zip' ? s.el.querySelector('#cpw').value : '';
    s.close();
    const ext = { zip: '.zip', '7z': '.7z', tgz: '.tar.gz' }[fmt], dir = parent(ps[0]);
    let target = join(dir, name + ext), k = 1; while (call('exists', { p: target })) target = join(dir, `${name} (${k++})${ext}`);
    try { await runTask(t('compressing'), 'compress', { ps, target, fmt, level: lv[level], pwd, split: fmt === 'zip' ? split : 0 }); toast(t('created') + ': ' + base(target)); } catch (er) { toast(errMsg(er)); }
    reloadPanes();
  };
}

/* ===================== Корзина ===================== */
function openTrash() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('trash')}</h2><button class="ib" data-a="empty">${ic('trash')}</button></div>
    <div class="bar2"><span class="grow">${t('trashSub')}</span></div><div class="scroll"></div>`);
  const fl = new FileList(pg.el.querySelector('.scroll'), {
    mode: () => 'list', emptyText: t('trashEmpty'), emptyIcon: 'trash', noSelect: true,
    sub: it => `${t('daysLeft', { n: Math.max(0, it.left) })} · ${it.d ? '' : fmtSize(it.s)}`,
    onOpen: it => itemMenu(it), onLong: it => itemMenu(it),
  });
  const itemMenu = it => menu([
    { t: t('restore'), icon: 'restore', fn: () => { try { call('trashRestore', { ids: [it.id] }); toast(t('restored')); load(); } catch (e) { toast(errMsg(e)); } } },
    { t: t('del'), icon: 'trash', red: true, fn: async () => { if (await confirmBox(t('delTitle', { n: '«' + it.n + '»' }), t('delForever'), t('del'), true)) { call('trashRemove', { ids: [it.id] }); load(); } } },
  ], it.n);
  const load = () => { let r = []; try { r = call('trashList').map(x => ({ ...x, n: x.name || t('noName') })); } catch (e) { } fl.set(r); };
  pg.reload = load; load();
  pg.el.querySelector('.hdr').onclick = async e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back') popPage();
    if (a === 'empty' && fl.items.length && await confirmBox(t('emptyTrash') + '?', t('delForever'), t('del'), true)) { call('trashEmpty'); load(); }
  };
}

/* ===================== Сейф ===================== */
let vaultOpen = false;
// Пока на экране PIN или сейф, снимки экрана и картинка в списке программ закрыты.
const secure = on => { try { call('secure', { on }); } catch (e) { } }, secureCheck = () => { if (!pages.some(p => p.secure)) secure(false); };
window.onVaultLock = () => {
  vaultOpen = false;
  const i = pages.findIndex(p => p.vault); if (i < 0) return;
  [...sheets].forEach(s => { if (!s.opts.modal) s.close(); });
  while (pages.length > i) popPage();
};
function pinPad(title, onDone, { bio, sub } = {}) {
  let pin = '';
  secure(true);
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2></h2></div>
    <div class="pin"><div class="ico" style="width:72px;height:72px;border-radius:24px;background:#5B6CFF;color:#fff;display:flex;align-items:center;justify-content:center">${ic('lock')}</div>
    <h3>${esc(title)}</h3><div class="msg">${esc(sub || '')}</div><div class="dots">${'<i></i>'.repeat(4)}</div>
    <div class="keys">${[1, 2, 3, 4, 5, 6, 7, 8, 9].map(n => `<button data-k="${n}">${n}</button>`).join('')}<button class="nb" data-k="bio">${bio ? ic('finger') : ''}</button><button data-k="0">0</button><button class="nb" data-k="del">${ic('bksp')}</button></div></div>`);
  pg.secure = true; pg.onClose = secureCheck;
  const dots = pg.el.querySelector('.dots'), msg = pg.el.querySelector('.msg');
  const draw = () => $$('i', dots).forEach((d, i) => d.classList.toggle('on', i < pin.length));
  pg.err = m => { msg.textContent = m; dots.classList.add('err'); vibrate(); setTimeout(() => { dots.classList.remove('err'); pin = ''; draw(); }, 400); };
  pg.el.onclick = e => {
    if (e.target.closest('[data-a=back]')) { popPage(); return; }
    const k = e.target.closest('[data-k]')?.dataset.k; if (!k) return;
    if (k === 'del') pin = pin.slice(0, -1);
    else if (k === 'bio') { bio && bio(); return; }
    else if (pin.length < 4) pin += k;
    draw();
    if (pin.length === 4) setTimeout(() => onDone(pin, pg), 120);
  };
  return pg;
}
function openVault() {
  if (vaultOpen) return showVault();
  let has = false; try { has = call('vaultHasPin'); } catch (e) { }
  if (!has) {
    pinPad(t('vaultSetup'), (p1, pg1) => {
      pinPad(t('vaultRepeat'), (p2, pg2) => {
        if (p1 !== p2) { pg2.err(t('pinMismatch')); return; }
        try { call('vaultSetPin', { pin: p1 }); } catch (e) { toast(errMsg(e)); return; } popPage(); popPage(); vaultOpen = true; showVault();
      });
    }, { sub: t('vaultInfo') });
    return;
  }
  // Отпечаток может ответить, когда окно PIN уже закрыто: тогда сейф не открываем и запираем снова.
  const unlock = () => { if (pages[pages.length - 1] !== pad) { if (!vaultOpen) call('vaultLock'); return; } popPage(); vaultOpen = true; showVault(); };
  const pad = pinPad(t('vaultEnter'), (pin, pg) => {
    try { if (call('vaultCheck', { pin })) return unlock(); const s = call('vaultWait'); pg.err(t('pinWrong') + (s ? '. ' + t('pinWait', { n: waitText(s) }) : '')); } catch (e) { pg.err(errMsg(e)); }
  }, { bio: () => bioAuth(unlock), sub: t('pinForgot') });
  setTimeout(() => bioAuth(unlock), 350);
}
function bioAuth(ok) {
  const id = 'bio' + (++tid);
  tasks[id] = { res: ok, rej: () => { }, onp: null };
  try { call('bio', { id, title: t('vault') }); } catch (e) { delete tasks[id]; }
}
function showVault() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('vault')}</h2><button class="ib" data-a="more">${ic('dots')}</button></div>
    <div class="bar2"><span class="grow">${t('vaultInfo')}</span></div><div class="scroll"></div>`);
  pg.el.querySelector('.bar2').style.cssText += ';white-space:normal;line-height:1.4;padding-bottom:8px';
  const fl = new FileList(pg.el.querySelector('.scroll'), {
    mode: () => 'list', emptyText: t('vaultEmpty'), emptyIcon: 'lock', noSelect: true, sub: it => fmtDate(it.m) + ' · ' + fmtSize(it.s),
    onOpen: it => itemMenu(it), onLong: it => itemMenu(it),
  });
  const itemMenu = it => menu([
    { t: t('open'), icon: 'openw', fn: () => { try { call('vaultOpen', { id: it.id }); } catch (e) { toast(errMsg(e)); } } },
    { t: t('export'), icon: 'restore', fn: async () => { try { await runTask(t('working'), 'vaultExport', { ids: [it.id] }); toast(t('exported')); load(); } catch (e) { toast(errMsg(e)); } } },
    { t: t('del'), icon: 'trash', red: true, fn: async () => { if (await confirmBox(t('delTitle', { n: '«' + it.n + '»' }), t('delForever'), t('del'), true)) { try { call('vaultRemove', { id: it.id }); } catch (e) { toast(errMsg(e)); } load(); } } },
  ], it.n);
  const load = () => { let r = []; try { r = call('vaultList').map(x => ({ ...x, p: 'vault:' + x.id })); } catch (e) { } r.sort((a, b) => b.m - a.m); fl.set(r); };
  pg.reload = load; load();
  pg.secure = pg.vault = true; pg.onClose = secureCheck; secure(true);
  pg.el.querySelector('.hdr').onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back') popPage();
    if (a === 'more') menu([
      { t: t('lock'), icon: 'lock', fn: () => { call('vaultLock'); onVaultLock(); } },
      { t: t('changePin'), icon: 'key', fn: () => pinPad(t('vaultSetup'), (p1) => pinPad(t('vaultRepeat'), (p2, pg2) => { if (p1 !== p2) { pg2.err(t('pinMismatch')); return; } try { call('vaultSetPin', { pin: p1 }); } catch (e) { toast(errMsg(e)); return; } popPage(); popPage(); toast(t('savedOk')); })) },
    ]);
  };
}
async function toVault(ps) {
  let has = false; try { has = call('vaultHasPin'); } catch (e) { }
  if (!has) { toast(t('setPinFirst')); openVault(); return; }
  if (!await confirmBox(t('toVault') + ': ' + (ps.length === 1 ? '«' + base(ps[0]) + '»' : plural(ps.length)), t('vaultWarn'), t('toVault'))) return;
  try { const n = await runTask(t('working'), 'vaultAdd', { ps }); toast(t('vaultAdded', { n })); } catch (e) { toast(errMsg(e)); }
  reloadPanes();
}

/* ===================== Wi‑Fi ===================== */
function openWifi() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back">${ic('back')}</button><h2>${t('wifiTitle')}</h2></div><div class="scroll"><div class="wifi"></div></div>`);
  const box = pg.el.querySelector('.wifi');
  const draw = () => {
    let st = { url: null, ip: null }; try { st = call('wifiState'); } catch (e) { }
    box.innerHTML = `<div class="big2">${ic('wifi')}</div>
      ${st.url ? `<div style="color:#2FC46B;font-weight:600">● ${t('wifiOn')}</div><div class="url">${esc(st.url)}</div>` : !st.ip ? `<div style="color:var(--red);font-weight:600;margin-bottom:14px">${t('noWifi')}</div>` : ''}
      <p>${t('wifiText')}</p><p style="margin-top:10px">${t('wifiWarn')}</p><div style="height:26px"></div>
      <button class="btn ${st.url ? 'red' : ''}" data-a="${st.url ? 'stop' : 'start'}">${t(st.url ? 'stop' : 'start')}</button>
      ${st.url ? `<div style="height:10px"></div><button class="btn gray" data-a="copy">${ic('link')}${t('copyPath')}</button>` : ''}`;
    box.dataset.url = st.url || '';
  };
  draw();
  pg.reload = draw;
  pg.el.onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'back') popPage();
    if (a === 'start') { call('wifiStart'); let n = 0; const iv = setInterval(() => { draw(); if (box.dataset.url || ++n > 15) clearInterval(iv); }, 300); }
    if (a === 'stop') { call('wifiStop'); setTimeout(draw, 300); }
    if (a === 'copy') { call('copyText', { t: box.dataset.url }); toast(t('copied')); }
  };
}

/* ===================== Очистка ===================== */
let cleanRes = null, cleanSel = null, cleanOpen = new Set();
function renderClean() {
  const el = $('#tab-clean');
  if (!cleanRes) {
    el.innerHTML = `<div class="hdr"><button class="ib" onclick="setTab('tools')">${ic('back')}</button><h2>${t('clean')}</h2></div><div class="ring" id="ring"><svg viewBox="0 0 190 190"><circle cx="95" cy="95" r="80" style="stroke:var(--chip)"/><circle id="rarc" cx="95" cy="95" r="80" style="stroke:var(--acc);stroke-dasharray:503;stroke-dashoffset:503"/></svg><div class="c"><b id="rpct">${ic('clean')}</b><small id="rlbl"></small></div></div>
      <div style="padding:20px 30px"><button class="btn" id="scanb">${t('scan')}</button></div>`;
    $('#scanb').onclick = startScan;
    if (!el.dataset.auto) { el.dataset.auto = 1; startScan(); }
    return;
  }
  const groups = [['junk', 'junk', '#FFB020', 'doc'], ['empty', 'emptyDirs', '#8E9AAB', 'folder'], ['apk', 'apkOld', '#2FC46B', 'apk'], ['large', 'large', '#FF5A5F', 'video'], ['dupes', 'dupes', '#A35BFF', 'copy']];
  const flat = k => k === 'dupes' ? cleanRes.dupes.flat() : cleanRes[k];
  // «Выбрать все» у дубликатов всегда оставляет по одному файлу в группе.
  const pick = k => k === 'dupes' ? cleanRes.dupes.flatMap(g => g.slice(1)) : cleanRes[k];
  const selSize = () => { const m = new Map(); for (const [k] of groups) for (const it of flat(k)) if (cleanSel.has(it.p)) m.set(it.p, it.s || 0); return [...m.values()].reduce((a, b) => a + b, 0) + (cleanSel.has('#trash') ? cleanRes.trash : 0); };
  const gsize = k => flat(k).reduce((a, b) => a + (b.s || 0), 0);
  const total = selSize();
  el.innerHTML = `<div class="hdr"><button class="ib" onclick="setTab('tools')">${ic('back')}</button><h2>${t('clean')}</h2></div>
    <div class="ring"><svg viewBox="0 0 190 190"><circle cx="95" cy="95" r="80" style="stroke:var(--chip)"/><circle cx="95" cy="95" r="80" style="stroke:#2FC46B;stroke-dasharray:503;stroke-dashoffset:${total ? 120 : 503}"/></svg><div class="c"><b>${total ? fmtSize(total) : '✓'}</b><small>${total ? t('canFree') : t('nothing')}</small></div></div>
    <div class="card">${groups.map(([k, l, c, i]) => {
      const list = flat(k), n = list.filter(x => cleanSel.has(x.p)).length, all = pick(k).length;
      return `<div class="cgrp ${cleanOpen.has(k) ? 'open' : ''}" data-g="${k}"><button class="opt" data-a="tog"><div class="oi" style="background:${c}">${ic(i)}</div><div class="meta">${t(l)}<small>${k === 'dupes' ? t('dupesHint') : k === 'large' ? t('largeHint') : plural(list.length)}</small></div><span class="val">${fmtSize(gsize(k))}</span>
        <div class="it ${n && n >= all ? 'sel' : ''}" style="padding:0;min-height:0" data-a="all"><div class="chk" style="${n && n < all ? 'border-color:var(--acc)' : ''}"></div></div></button>
        <div class="items">${k === 'dupes' ? cleanRes.dupes.map(g => `<div class="dupe">${g.map(it => citem(it)).join('')}</div>`).join('') : list.slice(0, 300).map(citem).join('') + (list.length > 300 ? `<div class="sub" style="padding:10px 18px">${t('moreHidden', { n: list.length - 300, s: list.slice(300).filter(x => cleanSel.has(x.p)).length })}</div>` : '')}</div></div>`;
    }).join('')}
      <div class="cgrp"><button class="opt" data-a="trash"><div class="oi" style="background:#FF5A5F">${ic('trash')}</div><div class="meta">${t('trashBin')}</div><span class="val">${fmtSize(cleanRes.trash)}</span><div class="it ${cleanSel.has('#trash') ? 'sel' : ''}" style="padding:0;min-height:0"><div class="chk"></div></div></button></div>
    </div>
    <div style="padding:6px 16px 12px;display:flex;gap:10px"><button class="btn gray" id="rescan" style="flex:1">${ic('refresh')}</button><button class="btn" id="cleanb" style="flex:3" ${total ? '' : 'disabled'}>${t('cleanNow', { s: fmtSize(total) })}</button></div>`;
  function citem(it) { return `<div class="it ${cleanSel.has(it.p) ? 'sel' : ''}" data-p="${esc(it.p)}">${typeIcon(it)}<div class="meta"><div class="nm">${esc(it.n)}</div><div class="sub">${esc(parent(it.p).replace(S.root, '') || '/')} · ${fmtSize(it.s)}</div></div><div class="chk"></div></div>`; }
  el.querySelector('.card').onclick = e => {
    const item = e.target.closest('[data-p]'), g = e.target.closest('[data-g]'), a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'trash') { cleanSel.has('#trash') ? cleanSel.delete('#trash') : cleanSel.add('#trash'); return renderClean(); }
    if (item) { const p = item.dataset.p; cleanSel.has(p) ? cleanSel.delete(p) : cleanSel.add(p); return keep(renderClean); }
    if (!g) return;
    const k = g.dataset.g;
    if (a === 'all') { const list = pick(k), allOn = list.every(x => cleanSel.has(x.p)); flat(k).forEach(x => cleanSel.delete(x.p)); if (!allOn) list.forEach(x => cleanSel.add(x.p)); return keep(renderClean); }
    if (a === 'tog') { cleanOpen.has(k) ? cleanOpen.delete(k) : cleanOpen.add(k); return keep(renderClean); }
  };
  $('#rescan').onclick = () => { cleanRes = null; el.dataset.auto = ''; renderClean(); };
  $('#cleanb').onclick = doClean;
  function keep(fn) { const st = el.scrollTop; fn(); el.scrollTop = st; }
}
async function startScan() {
  const b = $('#scanb'); if (b) b.disabled = true;
  const ring = $('#ring'); ring && ring.classList.add('spin');
  try {
    const r = await task('clean', {}, (pct, lbl) => { const a = $('#rarc'); if (a) a.style.strokeDashoffset = 503 - 503 * pct / 100; const p = $('#rpct'); if (p) p.textContent = pct + '%'; const l = $('#rlbl'); if (l) l.textContent = t('scanning'); });
    cleanRes = r; cleanSel = new Set();
    ['junk', 'empty'].forEach(k => r[k].forEach(x => x.x !== 'ask' && cleanSel.add(x.p)));
    r.dupes.forEach(g => g.slice(1).forEach(x => cleanSel.add(x.p)));
  } catch (e) { toast(errMsg(e)); }
  if (S.tab === 'clean') renderClean();
}
async function doClean() {
  const items = new Map();
  for (const x of [...cleanRes.junk, ...cleanRes.empty, ...cleanRes.apk, ...cleanRes.large, ...cleanRes.dupes.flat()]) if (cleanSel.has(x.p)) items.set(x.p, x.s || 0);
  const bin = cleanSel.has('#trash');
  if (!await confirmBox(t('clean') + '?', [items.size && t('cleanConfirm'), bin && t('cleanTrash')].filter(Boolean).join('\n\n'), t('clean'), true)) return;
  let freed = 0, moved = 0;
  try {
    // Сначала стираем старую корзину и только потом кладём в неё новое, иначе пропало бы и оно.
    if (bin) { const old = call('trashList'); call('trashRemove', { ids: old.map(x => x.id) }); freed = old.reduce((a, x) => a + (x.s || 0), 0); }
    if (items.size) { await runTask(t('deleting'), 'trash', { ps: [...items.keys()] }); moved = [...items.values()].reduce((a, b) => a + b, 0); }
    toast([bin && t('cleaned', { s: fmtSize(freed) }), items.size && t('toBin', { s: fmtSize(moved) })].filter(Boolean).join('. '));
  } catch (e) { toast(errMsg(e)); }
  cleanRes = null; $('#tab-clean').dataset.auto = ''; statsCache = null; renderClean();
}

/* ===================== Инструменты ===================== */
function renderTools() {
  const el = $('#tab-tools');
  el.innerHTML = head(t('tools')) + `<div class="tools">${[['clean', 'chart', '#2FC46B', 'analyze', 'analyzeSub'], ['trash', 'trash', '#FF5A5F', 'trash', 'trashSub'], ['vault', 'lock', '#5B6CFF', 'vault', 'vaultSub'], ['wifi', 'wifi', '#19B5FE', 'wifi', 'wifiSub'], ['net', 'pc', '#2F7BF6', 'net', 'netSub'], ['backup', 'cloud', '#FFB020', 'bk', 'bkSub'], ['sort', 'sortf', '#17A28B', 'sfTitle', 'sfSub'], ['dual', 'split', '#FF8A3D', 'dual', 'dualSub'], ['def', 'app', '#A35BFF', 'defaults', 'defaultsSub'], ['style', 'palette', '#F0568C', 'style', 'styleSub']]
    .map(([a, i, c, n, d]) => `<button class="tool" data-x="${a}"><div class="ico" style="--c:${c}">${ic(i)}</div><b>${t(n)}</b><small>${t(d)}</small></button>`).join('')}</div>`;
  bindHead(el);
  el.querySelector('.tools').onclick = e => {
    const x = e.target.closest('[data-x]')?.dataset.x; if (!x) return;
    if (x === 'dual') { S.dual = true; store.set('dual', true); setTab('files'); return; }
    ({ clean: () => setTab('clean'), trash: openTrash, vault: openVault, wifi: openWifi, net: openNet, backup: openBackup, sort: () => sortFolder(join(S.root, 'Download')), def: openDefaults, style: () => openStyles() })[x]();
  };
}

/* ===================== Настройки ===================== */
const ACCENTS = { blue: '#2F6FED', green: '#1E9E57', orange: '#E8710A', violet: '#7C4DFF', pink: '#D6336C' };
const swHtml = on => `<div class="sw ${on ? 'on' : ''}"></div>`;
const optHtml = (a, icon, color, title, right, sub) => `<button class="opt" data-a="${a}"><div class="oi" style="background:${color}">${ic(icon)}</div><div class="meta">${title}${sub ? `<small>${sub}</small>` : ''}</div>${right || ''}</button>`;
function openSettings() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-b>${ic('back')}</button><h2>${t('settings')}</h2></div><div class="scroll"></div>`);
  const el = pg.el.querySelector('.scroll'), opt = optHtml, sw = swHtml;
  pg.el.querySelector('[data-b]').onclick = () => popPage();
  const pick = (key, vals, title, after) => menu(vals.map(([v, l]) => ({ t: l, v: S[key] === v ? '✓' : '', fn: () => { S[key] = v; store.set(key, v); after && after(); draw(); } })), title);
  const redo = () => { applyTheme(); };
  const draw = () => {
    let ver = '2.0', perm = true; try { ver = call('version'); perm = call('perm'); } catch (e) { }
    const val = s => `<span class="val">${s}</span>`;
    el.innerHTML = `<div class="sec">${t('look')}</div><div class="card">
      ${opt('theme', 'moon', '#4B5563', t('theme'), val(t(S.theme)))}
      <div class="opt"><div class="oi" style="background:var(--acc)">${ic('palette')}</div><div class="meta">${t('accent')}</div><div class="dotsel">${Object.entries(ACCENTS).map(([k, c]) => `<button data-c="${k}" class="${S.accent === k ? 'on' : ''}" style="background:${c}" aria-label="${k}"></button>`).join('')}</div></div>
      ${opt('style', 'phone', '#FF8A3D', t('style'), val(t('style_' + S.style)))}
      ${opt('icons', 'image', '#2FC46B', t('icons'), ic('back', 'arr').replace('<svg', '<svg style="transform:rotate(180deg)"'), t('iconsSub'))}
      ${opt('shape', 'grid', '#A35BFF', t('shape'), val(t('shape_' + S.shape)))}
      ${opt('lang', 'globe', '#2F6FED', t('language'), val(S.lang === 'tg' ? 'Тоҷикӣ' : 'Русский'))}</div>
    <div class="sec">${t('defaults')}</div><div class="card">${opt('def', 'app', '#A35BFF', t('defaults'), ic('back', 'arr').replace('<svg', '<svg style="transform:rotate(180deg)"'), t('defaultsSub'))}
      ${opt('builtin', 'play', '#FF5A5F', t('builtin'), sw(S.builtin), t('builtinSub'))}</div>
    <div class="sec">${t('files')}</div><div class="card">
      ${opt('start', 'home', '#19B5FE', t('startTab'), val(t(S.startTab)))}
      ${opt('hidden', 'eye', '#FF8A3D', t('showHidden'), sw(S.hidden))}
      ${opt('usetrash', 'trash', '#FF5A5F', t('useTrash'), sw(S.useTrash), t('useTrashSub'))}
      ${opt('dual', 'split', '#19B5FE', t('dual'), sw(S.dual))}</div>
    <div class="sec">${t('about')}</div><div class="card">
      ${opt('perm', 'folder', '#2FC46B', t('storageAccess'), val(perm ? t('granted') : t('grant')))}
      ${opt('ver', 'info', '#8E9AAB', t('app'), val(`${t('version')} ${esc(ver)}`), 'ZIP · 7z · RAR4 · RAR5 · TAR · GZ · BZ2 · XZ')}</div>`;
  };
  draw(); pg.reload = draw;
  const toggle = k => { S[k] = !S[k]; store.set(k, S[k]); draw(); };
  el.onclick = e => {
    const c = e.target.closest('[data-c]')?.dataset.c; if (c) { S.accent = c; store.set('accent', c); applyTheme(); draw(); return; }
    const a = e.target.closest('[data-a]')?.dataset.a;
    if (a === 'theme') pick('theme', ['auto', 'light', 'dark'].map(k => [k, t(k)]), t('theme'), redo);
    if (a === 'style') openStyles(draw);
    if (a === 'icons') openIcons();
    if (a === 'shape') pick('shape', ['round', 'soft', 'square'].map(k => [k, t('shape_' + k)]), t('shape'), redo);
    if (a === 'lang') pick('lang', [['ru', 'Русский'], ['tg', 'Тоҷикӣ']], t('language'), () => { setLang(S.lang); });
    if (a === 'start') pick('startTab', ['recent', 'storage', 'tools'].map(k => [k, t(k)]), t('startTab'));
    if (a === 'def') openDefaults();
    if (a === 'builtin') toggle('builtin'); if (a === 'hidden') toggle('hidden'); if (a === 'usetrash') toggle('useTrash'); if (a === 'dual') { toggle('dual'); if (!S.dual) active = 0; }
    if (a === 'perm') call('askPerm');
  };
  // Экран под настройками перерисовываем при выходе: могли поменяться язык и параметры.
  pg.onClose = () => { const f = { recent: renderRecent, storage: renderStorage, tools: renderTools, files: renderFiles, clean: renderClean }[S.tab]; setTimeout(() => { if (!pages.length) f(); }, 0); };
}
function setLang(l) { S.lang = l; store.set('lang', l); document.documentElement.lang = l; renderNav(); }

/* ===================== По умолчанию ===================== */
function openDefaults() {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-b>${ic('back')}</button><h2>${t('defaults')}</h2></div><div class="scroll"></div>`);
  const el = pg.el.querySelector('.scroll'); let list = [];
  pg.el.querySelector('[data-b]').onclick = () => popPage();
  const draw = () => {
    try { list = call('defaults'); } catch (e) { toast(errMsg(e)); }
    el.innerHTML = `<div class="hint" style="padding-top:6px">${t('defIntro')}</div>` + list.map(d => `<div class="card def" data-k="${d.k}">
      <button class="opt" data-a="on"><div class="oi" style="background:${CAT[d.k].c}">${ic(CAT[d.k].i)}</div><div class="meta">${t(d.k === 'doc' ? 'defDoc' : d.k)}<small>${d.us ? t('defUs') : d.label ? t('defOther', { n: esc(d.label) }) : t('defNone')}</small></div>${swHtml(d.on)}</button>
      ${!d.on || d.us ? (d.us ? `<div class="act"><button class="btn gray" data-a="reset">${t('defReset')}</button></div>` : '') : `<div class="act"><button class="btn" data-a="set">${t('defSet')}</button></div>`}</div>`).join('') + `<div class="hint">${t('defNote')}</div>`;
  };
  draw(); pg.reload = draw;
  el.onclick = async e => {
    const k = e.target.closest('[data-k]')?.dataset.k, a = e.target.closest('[data-a]')?.dataset.a; if (!k || !a) return;
    const d = list.find(x => x.k === k);
    if (a === 'on') { try { call('defaultEnable', { k, on: !d.on }); } catch (er) { toast(errMsg(er)); } draw(); }
    if (a === 'reset') { if (await confirmBox(t('defReset'), t('defResetHow'), t('openSettings'))) call('appDetails', { pkg: d.pkg }); }
    if (a === 'set') {
      if (d.label) { if (await confirmBox(t('defBusy', { n: d.label }), t('defBusyHow', { n: d.label }), t('openSettings'))) call('appDetails', { pkg: d.pkg }); }
      else if (await confirmBox(t('defSet'), t('defHow'), t('next'))) call('defaultAsk', { k });
    }
  };
}
window.onDefaultPicked = () => { const top = pages[pages.length - 1]; if (top && top.reload) top.reload(); toast(t('defPicked')); };

/* ===================== Старт ===================== */
let started = false;
function permScreen() {
  $('#tabs').style.display = 'none'; $('#nav').style.display = 'none';
  let el = $('#permpg');
  if (!el) { el = document.createElement('div'); el.id = 'permpg'; el.className = 'page'; $('#app').appendChild(el); }
  el.innerHTML = `<div class="perm"><div class="ico">${ic('folder')}</div><h2>${t('perm')}</h2><p>${t('permText')}</p><button class="btn">${t('grant')}</button>
    <div style="margin-top:22px"><div class="seg" style="max-width:240px;margin:auto"><button data-l="tg" class="${S.lang === 'tg' ? 'on' : ''}">Тоҷикӣ</button><button data-l="ru" class="${S.lang === 'ru' ? 'on' : ''}">Русский</button></div></div></div>`;
  el.querySelector('.btn').onclick = () => call('askPerm');
  el.querySelector('.seg').onclick = e => { const b = e.target.closest('[data-l]'); if (b) { S.lang = b.dataset.l; store.set('lang', S.lang); permScreen(); } };
}
function start() {
  let ok = true; try { ok = call('perm'); } catch (e) { }
  if (!ok) { permScreen(); return; }
  $('#permpg')?.remove(); $('#tabs').style.display = ''; $('#nav').style.display = '';
  if (started) return; started = true;
  try { S.root = call('root'); rootsCache = call('roots'); } catch (e) { }
  readIcons(); renderNav(); setTab(S.startTab);
  try { onPlayer(call('player')); } catch (e) { }
  openPending();
}
window.onResumeApp = () => {
  if (!started) { start(); return; }
  try { onPlayer(call('player')); } catch (e) { }
  refreshAll();
};
try { const ins = call('insets'); const de = document.documentElement.style; de.setProperty('--st', ins.top + 'px'); de.setProperty('--sb', ins.bottom + 'px'); } catch (e) { }
applyTheme();
start();
