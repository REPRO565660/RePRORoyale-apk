'use strict';
/* Встроенная читалка документов.
   Содержимое файла чужое, поэтому его разметка никогда не попадает на страницу напрямую:
   весь текст проходит через esc(), а теги и стили создаём только сами. */
const READ = /\.(docx|docm|dotx|xlsx|xlsm|pptx|pptm|ppsx|odt|ods|odp|epub|fb2|fb2\.zip|rtf|csv|tsv|txt|log|md|doc|xls|ppt|pps)$/i;
const canRead = n => READ.test(n);
const readExt = n => /\.fb2\.zip$/i.test(n) ? 'fb2zip' : extOf(n);

/* ---------- Чтение файла ---------- */
async function rawBytes(p) { const r = await fetch('raw?p=' + encodeURIComponent(p)); if (!r.ok) throw new Error('broken'); return new Uint8Array(await r.arrayBuffer()); }
const zipUrl = (p, e) => `zip?p=${encodeURIComponent(p)}&e=${encodeURIComponent(e)}`;
function decode(b) {
  if (b[0] === 0xFF && b[1] === 0xFE) return { t: new TextDecoder('utf-16le').decode(b), enc: 'utf-16' };
  if (b[0] === 0xFE && b[1] === 0xFF) return { t: new TextDecoder('utf-16be').decode(b), enc: 'utf-16' };
  try { return { t: new TextDecoder('utf-8', { fatal: true }).decode(b), enc: 'utf-8' }; } catch (e) { }
  // Старые русские тексты: Windows-1251 или DOS (866). В 1251 строчные буквы лежат в E0–FF, в 866 — в A0–AF и E0–EF.
  let w = 0, d = 0; for (let i = 0; i < Math.min(b.length, 20000); i++) { const c = b[i]; if (c >= 0xF0) w++; else if (c >= 0x80 && c <= 0xAF) d++; }
  const enc = d > w ? 'ibm866' : 'windows-1251';
  return { t: new TextDecoder(enc).decode(b), enc };
}
function parseXml(b) {
  let s;
  if (typeof b === 'string') s = b;
  else {
    const m = /encoding=["']([\w-]+)["']/i.exec(new TextDecoder('latin1').decode(b.slice(0, 200)));
    try { s = m && !/utf-?8/i.test(m[1]) ? new TextDecoder(m[1]).decode(b) : decode(b).t; } catch (e) { s = decode(b).t; }
  }
  return new DOMParser().parseFromString(s.replace(/^\uFEFF/, ''), 'application/xml');
}
class Zip {
  constructor(p) { this.p = p; }
  async bytes(e) { const r = await fetch(zipUrl(this.p, e)); return r.ok ? new Uint8Array(await r.arrayBuffer()) : null; }
  async xml(e) { const b = await this.bytes(e); return b && parseXml(b); }
  async rels(part) {
    const i = part.lastIndexOf('/'), d = await this.xml(part.slice(0, i + 1) + '_rels/' + part.slice(i + 1) + '.rels'), o = {};
    if (d) for (const r of all(d, 'Relationship')) o[r.getAttribute('Id')] = r.getAttribute('TargetMode') === 'External' ? null : resolve(part, r.getAttribute('Target') || '');
    return o;
  }
}
function resolve(from, rel) {
  if (rel.startsWith('/')) return rel.slice(1);
  const a = from.split('/').slice(0, -1);
  for (const x of rel.split('/')) if (x === '..') a.pop(); else if (x && x !== '.') a.push(x);
  return a.join('/');
}
/* Имена без приставки пространства: w:p и p одинаковы. */
const all = (n, name) => [...n.getElementsByTagNameNS('*', name)];
const kids = (n, name) => n ? [...n.children].filter(x => !name || x.localName === name) : [];
const kid = (n, ...path) => { for (const x of path) n = n && kids(n, x)[0]; return n || null; };
const at = (n, name) => { if (!n) return null; for (const a of n.attributes) if (a.localName === name) return a.value; return null; };
const val = n => at(n, 'val');
const num = (v, lo, hi, d = 0) => { v = parseFloat(v); return isFinite(v) ? Math.min(hi, Math.max(lo, v)) : d; };
const IMG = /\.(png|jpe?g|gif|bmp|webp|svg)$/i;
const image = (p, e) => e && IMG.test(e) ? `<img loading="lazy" src="${esc(zipUrl(p, e))}" onerror="this.remove()">` : '';
const lines = s => esc(s).replace(/\n/g, '<br>');
const HEX = /^[0-9a-f]{6}$/i;

/* ---------- Word .docx ---------- */
const HL = { yellow: '#ff0', green: '#0f0', cyan: '#0ff', magenta: '#f0f', red: '#f66', blue: '#8af', lightGray: '#ddd', darkGray: '#bbb', darkYellow: '#dd8' };
async function readDocx(p) {
  const z = new Zip(p), root = await z.xml('_rels/.rels');
  const main = (root && all(root, 'Relationship').filter(r => /\/officeDocument$/.test(r.getAttribute('Type'))).map(r => r.getAttribute('Target').replace(/^\//, ''))[0]) || 'word/document.xml';
  const dir = main.slice(0, main.lastIndexOf('/') + 1);
  const [d, rels, st, nm, fn] = await Promise.all([z.xml(main), z.rels(main), z.xml(dir + 'styles.xml'), z.xml(dir + 'numbering.xml'), z.xml(dir + 'footnotes.xml')]);
  if (!d || !all(d, 'body').length) throw new Error('broken');
  const styles = {};
  if (st) for (const s of all(st, 'style')) {
    const n = (val(kid(s, 'name')) || '').toLowerCase(), h = /^heading (\d)/.exec(n), o = val(kid(s, 'pPr', 'outlineLvl'));
    styles[at(s, 'styleId')] = { h: h ? +h[1] : n === 'title' ? 1 : o != null && +o < 6 ? +o + 1 : 0, based: val(kid(s, 'basedOn')), r: kid(s, 'rPr'), num: kid(s, 'pPr', 'numPr'), jc: val(kid(s, 'pPr', 'jc')) };
  }
  const style = (id, f) => { for (let i = 0; id && styles[id] && i < 10; i++, id = styles[id].based) if (styles[id][f]) return styles[id][f]; return null; };
  const nums = {}, count = {};
  if (nm) {
    const abs = {}; for (const a of all(nm, 'abstractNum')) abs[at(a, 'abstractNumId')] = kids(a, 'lvl').map(l => ({ f: val(kid(l, 'numFmt')), t: val(kid(l, 'lvlText')) || '', s: +(val(kid(l, 'start')) || 1) }));
    for (const n of all(nm, 'num')) nums[at(n, 'numId')] = abs[val(kid(n, 'abstractNumId'))];
  }
  const roman = n => [[1000, 'M'], [900, 'CM'], [500, 'D'], [400, 'CD'], [100, 'C'], [90, 'XC'], [50, 'L'], [40, 'XL'], [10, 'X'], [9, 'IX'], [5, 'V'], [4, 'IV'], [1, 'I']].reduce((s, [v, c]) => { while (n >= v) { s += c; n -= v; } return s; }, '');
  const fmtN = (n, f) => f === 'lowerLetter' ? String.fromCharCode(97 + (n - 1) % 26) : f === 'upperLetter' ? String.fromCharCode(65 + (n - 1) % 26) : f === 'lowerRoman' ? roman(n).toLowerCase() : f === 'upperRoman' ? roman(n) : f === 'russianLower' ? 'абвгдежзиклмнопрстуфхцчшщэюя'[(n - 1) % 28] : String(n);
  const marker = pr => {
    const id = val(kid(pr, 'numId')), l = +(val(kid(pr, 'ilvl')) || 0), lv = nums[id]; if (!lv || !lv[l] || id === '0') return null;
    const c = count[id] = count[id] || []; c[l] = c[l] == null ? lv[l].s : c[l] + 1; c.length = l + 1;
    return { l, t: lv[l].f === 'bullet' ? '•' : lv[l].f === 'none' ? '' : lv[l].t.replace(/%(\d)/g, (_, k) => fmtN(c[k - 1] == null ? (lv[k - 1] || { s: 1 }).s : c[k - 1], (lv[k - 1] || {}).f)) };
  };
  const on = (r, n) => { const e = kid(r, n); return e && !['0', 'false', 'none'].includes(val(e)); };
  const css = (r, big) => {
    if (!r) return ''; let s = ''; const c = val(kid(r, 'color')), z = val(kid(r, 'sz')), h = val(kid(r, 'highlight')), sh = at(kid(r, 'shd'), 'fill'), v = val(kid(r, 'vertAlign'));
    if (on(r, 'b')) s += 'font-weight:700;'; if (on(r, 'i')) s += 'font-style:italic;';
    if (on(r, 'u') || on(r, 'strike')) s += `text-decoration:${on(r, 'u') ? 'underline' : ''} ${on(r, 'strike') ? 'line-through' : ''};`;
    if (HEX.test(c)) s += `color:#${c};`; if (HL[h]) s += `background:${HL[h]};`; else if (HEX.test(sh)) s += `background:#${sh};`;
    if (z && !big) s += `font-size:${num(z / 22, .7, 2.6, 1).toFixed(2)}em;`; if (v === 'superscript') s += 'vertical-align:super;font-size:.7em;'; if (v === 'subscript') s += 'vertical-align:sub;font-size:.7em;';
    if (on(r, 'caps')) s += 'text-transform:uppercase;'; return s;
  };
  const notes = [];
  const inline = (n, ps, big) => {
    let o = '';
    for (const x of n.children) switch (x.localName) {
      case 'r': {
        const rp = kid(x, 'rPr'); if (on(rp, 'vanish')) break;
        const s = css(style(ps, 'r'), big) + css(style(val(kid(rp, 'rStyle')), 'r'), big) + css(rp, big), t = run(x, ps); if (t) o += s ? `<span style="${s}">${t}</span>` : t; break;
      }
      case 'hyperlink': o += `<u class="lnk">${inline(x, ps, big)}</u>`; break;
      case 'ins': case 'smartTag': case 'sdt': case 'sdtContent': case 'fldSimple': o += inline(x, ps, big); break;
      case 'oMath': case 'oMathPara': o += esc(all(x, 't').map(e => e.textContent).join('')); break;
    }
    return o;
  };
  const run = (r, ps) => {
    let o = '';
    for (const x of r.children) switch (x.localName) {
      case 't': o += esc(x.textContent); break;
      case 'tab': o += '&emsp;'; break;
      case 'br': o += at(x, 'type') === 'page' ? '<hr class="pb">' : '<br>'; break;
      case 'cr': o += '<br>'; break;
      case 'noBreakHyphen': o += '\u2011'; break;
      case 'sym': o += '•'; break;
      case 'footnoteReference': notes.push(at(x, 'id')); o += `<sup>[${notes.length}]</sup>`; break;
      case 'drawing': case 'pict': case 'object': o += draw(x, ps); break;
      case 'AlternateContent': { const c = kid(x, 'Choice') || kid(x, 'Fallback'); if (c) o += run(c, ps); break; }
    }
    return o;
  };
  const draw = x => {
    let o = ''; const w = num(at(all(x, 'extent')[0], 'cx') / 9525, 8, 2000, 0);
    for (const b of [...all(x, 'blip'), ...all(x, 'imagedata')]) { const i = image(p, rels[at(b, 'embed') || at(b, 'id')]); o += w ? i.replace('<img', `<img style="width:${Math.round(w)}px"`) : i; }
    for (const c of all(x, 'txbxContent')) if (!c.parentNode.closest || !c.parentNode.closest('Fallback')) o += `<span class="tbox">${kids(c, 'p').map(q => inline(q, null)).join('<br>')}</span>`;
    return o;
  };
  const para = q => {
    const pr = kid(q, 'pPr'), ps = val(kid(pr, 'pStyle')), h = style(ps, 'h') || 0, jc = val(kid(pr, 'jc')) || style(ps, 'jc'), m = marker(kid(pr, 'numPr') || (styles[ps] && styles[ps].num));
    const al = { center: 'center', right: 'right', end: 'right', both: 'justify' }[jc], ind = num(at(kid(pr, 'ind'), 'left') / 20 || 0, 0, 80);
    const s = (al ? `text-align:${al};` : '') + (m ? `padding-left:${1.6 + m.l * 1.2}em;text-indent:-1.4em;` : ind ? `padding-left:${Math.round(ind)}px;` : '');
    const tag = h ? 'h' + Math.min(6, h) : 'p';
    return `<${tag}${s ? ` style="${s}"` : ''}>${m && m.t ? `<span class="mk">${esc(m.t)}</span>` : ''}${inline(q, ps, !!h) || '&nbsp;'}</${tag}>`;
  };
  const table = tb => {
    const rows = kids(tb, 'tr').map(r => { let c = num(val(kid(r, 'trPr', 'gridBefore')), 0, 60); return kids(r, 'tc').concat(kids(r, 'sdt').flatMap(s => all(s, 'tc'))).map(x => { const pr = kid(x, 'tcPr'), v = kid(pr, 'vMerge'), o = { x, c, w: num(val(kid(pr, 'gridSpan')), 1, 60, 1), v: v && (val(v) || 'continue'), f: at(kid(pr, 'shd'), 'fill') }; c += o.w; return o; }); });
    return `<div class="tw"><table>${rows.map((r, i) => `<tr>${r.map(k => {
      if (k.v === 'continue') return ''; let rs = 1;
      if (k.v) while (rows[i + rs] && rows[i + rs].some(q => q.c === k.c && q.v === 'continue')) rs++;
      return `<td${k.w > 1 ? ` colspan="${k.w}"` : ''}${rs > 1 ? ` rowspan="${rs}"` : ''}${HEX.test(k.f) ? ` style="background:#${k.f}"` : ''}>${body(k.x)}</td>`;
    }).join('')}</tr>`).join('')}</table></div>`;
  };
  const body = n => [...n.children].map(x => x.localName === 'p' ? para(x) : x.localName === 'tbl' ? table(x) : x.localName === 'sdt' ? body(kid(x, 'sdtContent') || x) : x.localName === 'ins' ? body(x) : '').join('');
  let html = body(all(d, 'body')[0]);
  if (notes.length && fn) { const f = {}; all(fn, 'footnote').forEach(x => f[at(x, 'id')] = x); html += '<hr>' + notes.map((id, i) => `<div class="fnote"><sup>${i + 1}</sup> ${f[id] ? body(f[id]) : ''}</div>`).join(''); }
  return { html, paper: true };
}

/* ---------- Таблицы: числа и даты ---------- */
const BUILTIN = { 1: '0', 2: '0.00', 3: '#,##0', 4: '#,##0.00', 5: '#,##0', 6: '#,##0', 7: '#,##0.00', 8: '#,##0.00', 9: '0%', 10: '0.00%', 11: '0.00E+00', 14: 'dd.mm.yyyy', 15: 'd-mmm-yy', 16: 'd-mmm', 17: 'mmm-yy', 18: 'h:mm', 19: 'h:mm:ss', 20: 'h:mm', 21: 'h:mm:ss', 22: 'dd.mm.yyyy h:mm', 37: '#,##0', 38: '#,##0', 39: '#,##0.00', 40: '#,##0.00', 45: 'mm:ss', 46: '[h]:mm:ss', 47: 'mm:ss' };
function fmtCell(v, code, d1904) {
  if (typeof v !== 'number') return String(v);
  let f = typeof code === 'number' ? BUILTIN[code] || '' : code || '';
  f = f.split(';')[v < 0 && f.includes(';') ? 1 : 0] || f.split(';')[0];
  const lit = []; const bare = f.replace(/"([^"]*)"|\\(.)|_.|\*./g, (_, a, b) => { if (a || b) lit.push(a || b); return ''; }).replace(/\[\$([^\]-]*)[^\]]*\]/g, (_, a) => { if (a) lit.push(a); return ''; });
  const plain = bare.replace(/\[(?!h|m|s)[^\]]*\]/gi, '');
  if (/[ymdhs]/i.test(plain) && !/general/i.test(plain) && !/[0#]/.test(plain.replace(/ss\.0+/i, ''))) {
    const date = /[yd]/i.test(plain) || /mmm/i.test(plain), time = /[hs]/i.test(plain), p2 = x => String(x).padStart(2, '0');
    const sec = Math.round((v % 1 + 1) % 1 * 86400), day = Math.floor(v + (sec === 86400 ? 1 : 0));
    if (/\[h/i.test(plain)) { const t = Math.round(v * 86400); return `${Math.floor(t / 3600)}:${p2(Math.floor(t / 60) % 60)}:${p2(t % 60)}`; }
    const D = new Date(Date.UTC(1899, 11, 30) + (day + (d1904 ? 1462 : day < 60 ? 1 : 0)) * 864e5), s = sec % 86400;
    const ds = /d/i.test(plain) || !/m/i.test(plain) ? `${p2(D.getUTCDate())}.${p2(D.getUTCMonth() + 1)}.${D.getUTCFullYear()}` : `${p2(D.getUTCMonth() + 1)}.${D.getUTCFullYear()}`;
    const ts = `${p2(Math.floor(s / 3600))}:${p2(Math.floor(s / 60) % 60)}${/s/i.test(plain) ? ':' + p2(s % 60) : ''}`;
    return [date && ds, (time || !date) && ts].filter(Boolean).join(' ');
  }
  if (!/[0#]/.test(plain)) { const a = Math.abs(v); return String(a !== 0 && (a >= 1e15 || a < 1e-9) ? v.toExponential(5) : +v.toPrecision(11)).replace('.', ','); }
  if (/e[+-]/i.test(plain)) return v.toExponential((/\.(0+)/.exec(plain) || ['', ''])[1].length);
  const pct = plain.includes('%'), dm = /\.([0#?]*)/.exec(plain), max = dm ? dm[1].length : 0, min = dm ? (dm[1].match(/0/g) || []).length : 0;
  const x = Math.abs(pct ? v * 100 : v); let s = x.toFixed(Math.min(20, max)); if (max > min) s = s.replace(new RegExp(`(\\.\\d{${min}}\\d*?)0+$`), '$1').replace(/\.$/, '');
  let [a, b] = s.split('.'); if (/[0#],[0#]/.test(plain)) a = a.replace(/\B(?=(\d{3})+$)/g, '\u00A0');
  const r = a + (b ? ',' + b : '') + (pct ? '%' : ''), neg = v < 0 && /[1-9]/.test(s) ? '-' : '';
  return neg + r + (lit.length ? '\u00A0' + lit.join('').trim() : '');
}
const colName = c => { let s = ''; for (c++; c > 0; c = Math.floor((c - 1) / 26)) s = String.fromCharCode(65 + (c - 1) % 26) + s; return s; };
/** sheets: [{name, load(): {cells:Map "r,c"→{t,n,s}, merges:[[r1,c1,r2,c2]]}}] */
function sheetView(sheets) {
  return el => {
    el.classList.add('sheetdoc');
    el.innerHTML = `<div class="stabs">${sheets.map((s, i) => `<button data-s="${i}">${esc(s.name)}</button>`).join('')}</div><div class="sgrid"></div>`;
    const g = el.querySelector('.sgrid'), tabs = el.querySelector('.stabs'); let cur = null, shown = 0; if (sheets.length < 2) tabs.style.display = 'none';
    const draw = more => {
      const { cells, merges, rows, cols } = cur; shown = more ? shown + 500 : 300; const end = Math.min(rows, shown), span = {}, skip = new Set();
      for (const [a, b, c, d] of merges) { if (a >= end || b >= cols) continue; span[a + ',' + b] = [Math.min(c, end - 1) - a + 1, Math.min(d, cols - 1) - b + 1]; for (let r = a; r <= Math.min(c, end - 1); r++) for (let k = b; k <= Math.min(d, cols - 1); k++) if (r !== a || k !== b) skip.add(r + ',' + k); }
      let h = '<table><tr><th></th>' + Array.from({ length: cols }, (_, c) => `<th>${colName(c)}</th>`).join('') + '</tr>';
      for (let r = 0; r < end; r++) { h += `<tr><th>${r + 1}</th>`; for (let c = 0; c < cols; c++) { const k = r + ',' + c; if (skip.has(k)) continue; const x = cells.get(k), m = span[k]; h += `<td${m ? ` rowspan="${m[0]}" colspan="${m[1]}"` : ''}${x && (x.n || x.s || x.t.length < 25) ? ` style="${x.n ? 'text-align:right;' : ''}${x.t.length < 25 ? 'white-space:nowrap;' : ''}${x.s || ''}"` : ''}>${x ? lines(x.t) : ''}</td>`; } h += '</tr>'; }
      g.innerHTML = rows ? h + '</table>' + (end < rows ? `<button class="btn gray more">${t('moreRows', { n: rows - end })}</button>` : '') : `<div class="empty">${t('emptySheet')}</div>`;
      const b = g.querySelector('.more'); if (b) b.onclick = () => draw(true);
    };
    const open = async i => {
      $$('button', tabs).forEach((b, k) => b.classList.toggle('on', k === i)); g.innerHTML = '<div class="empty">…</div>';
      try { const s = await sheets[i].load(); let rows = 0, cols = 0; for (const k of s.cells.keys()) { const [r, c] = k.split(',').map(Number); if (r >= rows) rows = r + 1; if (c >= cols) cols = c + 1; } cur = { ...s, rows, cols: Math.min(cols, 256) }; draw(); g.scrollTop = g.scrollLeft = 0; }
      catch (e) { g.innerHTML = `<div class="empty">${t('arc_broken')}</div>`; }
    };
    tabs.onclick = e => { const b = e.target.closest('[data-s]'); if (b) open(+b.dataset.s); };
    return open(0);
  };
}
async function readXlsx(p) {
  const z = new Zip(p), wb = await z.xml('xl/workbook.xml'); if (!wb) throw new Error('broken');
  const [rels, ss, st] = await Promise.all([z.rels('xl/workbook.xml'), z.xml('xl/sharedStrings.xml'), z.xml('xl/styles.xml')]);
  const txt = n => all(n, 't').filter(x => x.parentNode.localName !== 'rPh').map(x => x.textContent).join('');
  const str = ss ? kids(ss.documentElement, 'si').map(txt) : [], d1904 = ['1', 'true'].includes(at(all(wb, 'workbookPr')[0], 'date1904'));
  const fm = {}; if (st) all(st, 'numFmt').forEach(n => fm[at(n, 'numFmtId')] = at(n, 'formatCode'));
  const rgb = n => { const c = (at(n, 'rgb') || '').slice(-6); return HEX.test(c) ? '#' + c : ''; };
  const fonts = st ? kids(all(st, 'fonts')[0], 'font').map(f => (kid(f, 'b') ? 'font-weight:700;' : '') + (kid(f, 'i') ? 'font-style:italic;' : '') + (rgb(kid(f, 'color')) ? `color:${rgb(kid(f, 'color'))};` : '')) : [];
  const fills = st ? kids(all(st, 'fills')[0], 'fill').map(f => at(kid(f, 'patternFill'), 'patternType') === 'solid' && rgb(kid(f, 'patternFill', 'fgColor')) ? `background:${rgb(kid(f, 'patternFill', 'fgColor'))};` : '') : [];
  const xf = st ? kids(all(st, 'cellXfs')[0], 'xf').map(x => ({ f: fm[at(x, 'numFmtId')] || +at(x, 'numFmtId'), s: (fonts[at(x, 'fontId')] || '') + (fills[at(x, 'fillId')] || '') + (at(kid(x, 'alignment'), 'horizontal') === 'center' ? 'text-align:center;' : '') })) : [];
  const ref = s => { const m = /^\$?([A-Z]+)\$?(\d+)$/.exec(s || ''); return m ? [+m[2] - 1, [...m[1]].reduce((a, c) => a * 26 + c.charCodeAt(0) - 64, 0) - 1] : null; };
  const list = all(wb, 'sheet').filter(s => !/hidden/i.test(at(s, 'state') || '')).map(s => ({ name: s.getAttribute('name'), load: async () => {
    const d = await z.xml(rels[at(s, 'id')] || ''); if (!d) throw new Error('broken');
    const cells = new Map(); let r = -1;
    for (const row of all(d, 'row')) {
      r = at(row, 'r') ? +at(row, 'r') - 1 : r + 1; let c = -1;
      for (const x of kids(row, 'c')) {
        const q = ref(at(x, 'r')); c = q ? q[1] : c + 1; const ty = at(x, 't'), v = kid(x, 'v'), y = xf[at(x, 's')] || {}, raw = v ? v.textContent : '';
        const o = ty === 's' ? str[+raw] || '' : ty === 'inlineStr' ? txt(x) : ty === 'b' ? (raw === '1' ? 'TRUE' : 'FALSE') : ty === 'str' || ty === 'e' ? raw : ty === 'd' ? raw.replace('T', ' ') : raw === '' ? '' : +raw;
        if (o !== '' || y.s) cells.set(r + ',' + c, { t: fmtCell(o, y.f, d1904), n: typeof o === 'number', s: y.s });
      }
    }
    return { cells, merges: all(d, 'mergeCell').map(m => { const [a, b] = (at(m, 'ref') || '').split(':').map(ref); return a && b ? [...a, ...b] : null; }).filter(Boolean) };
  } }));
  if (!list.length) throw new Error('broken'); return { view: sheetView(list), sheet: true };
}

/* ---------- PowerPoint .pptx ---------- */
async function readPptx(p) {
  const z = new Zip(p), pr = await z.xml('ppt/presentation.xml'); if (!pr) throw new Error('broken'); const rels = await z.rels('ppt/presentation.xml');
  const out = await Promise.all(all(pr, 'sldId').map(async (s, i) => {
    const part = [...s.attributes].filter(a => a.localName === 'id' && a.prefix).map(a => rels[a.value])[0]; if (!part) return '';
    const [d, r] = await Promise.all([z.xml(part), z.rels(part)]); if (!d) return '';
    const text = (b, title) => kids(b, 'p').map(q => {
      const pp = kid(q, 'pPr'), l = num(at(pp, 'lvl'), 0, 8), h = [...q.children].map(x => x.localName === 'br' ? '<br>' : ['r', 'fld'].includes(x.localName) ? (() => { const rp = kid(x, 'rPr'), s = (at(rp, 'b') === '1' ? 'font-weight:700;' : '') + (at(rp, 'i') === '1' ? 'font-style:italic;' : '') + (at(rp, 'u') && at(rp, 'u') !== 'none' ? 'text-decoration:underline;' : ''), e = esc(kid(x, 't') ? kid(x, 't').textContent : ''); return s ? `<span style="${s}">${e}</span>` : e; })() : '').join('');
      return !h ? '' : title ? `<h2>${h}</h2>` : `<p style="margin-left:${l * 1.2}em">${h}</p>`; }).join('');
    const walk = n => [...n.children].map(x => {
      if (x.localName === 'grpSp') return walk(x); if (x.localName === 'AlternateContent') return walk(kid(x, 'Choice') || x);
      if (x.localName === 'pic') return image(p, r[at(all(x, 'blip')[0], 'embed')]);
      if (x.localName === 'graphicFrame') { const tb = all(x, 'tbl')[0]; return tb ? `<div class="tw"><table>${kids(tb, 'tr').map(q => `<tr>${kids(q, 'tc').map(c => at(c, 'hMerge') === '1' || at(c, 'vMerge') === '1' ? '' : `<td colspan="${num(at(c, 'gridSpan'), 1, 60, 1)}" rowspan="${num(at(c, 'rowSpan'), 1, 200, 1)}">${text(kid(c, 'txBody'))}</td>`).join('')}</tr>`).join('')}</table></div>` : ''; }
      if (x.localName !== 'sp') return ''; const ty = at(all(x, 'ph')[0], 'type'); if (['sldNum', 'dt', 'ftr'].includes(ty)) return '';
      return text(kid(x, 'txBody') || x, ty === 'title' || ty === 'ctrTitle'); }).join('');
    return `<section class="slide"><small>${i + 1}</small>${walk(all(d, 'spTree')[0] || d.documentElement)}</section>`;
  }));
  return { html: out.join(''), paper: true };
}

/* ---------- OpenDocument ---------- */
async function readOdf(p, ext) {
  const z = new Zip(p), d = await z.xml('content.xml'); if (!d) throw new Error('broken');
  const st = {}; for (const s of all(d, 'style')) { const x = kid(s, 'text-properties'), q = kid(s, 'paragraph-properties'), c = at(x, 'color'), al = at(q, 'text-align'); st[at(s, 'name')] = (at(x, 'font-weight') === 'bold' ? 'font-weight:700;' : '') + (at(x, 'font-style') === 'italic' ? 'font-style:italic;' : '') + (at(x, 'text-underline-style') && at(x, 'text-underline-style') !== 'none' ? 'text-decoration:underline;' : '') + (/^#[0-9a-f]{6}$/i.test(c) ? `color:${c};` : '') + ({ center: 'text-align:center;', end: 'text-align:right;', justify: 'text-align:justify;' }[al] || ''); }
  const sty = n => { const s = st[at(n, 'style-name')]; return s ? ` style="${s}"` : ''; };
  const inl = n => [...n.childNodes].map(x => {
    if (x.nodeType === 3) return esc(x.data); if (x.nodeType !== 1) return '';
    switch (x.localName) {
      case 's': return '\u00A0'.repeat(num(at(x, 'c'), 1, 200, 1)); case 'tab': return '&emsp;'; case 'line-break': return '<br>'; case 'annotation': case 'tracked-changes': return '';
      case 'note': return `<sup>[${esc(all(x, 'note-citation').map(e => e.textContent).join(''))}: ${esc(all(x, 'note-body').map(e => e.textContent).join(''))}]</sup>`;
      case 'a': return `<u class="lnk">${inl(x)}</u>`; case 'image': return image(p, at(x, 'href')); case 'text-box': return `<span class="tbox">${blk(x)}</span>`; case 'span': return `<span${sty(x)}>${inl(x)}</span>`; default: return inl(x);
    } }).join('');
  const rep = (n, a, m) => num(at(n, a), 1, m, 1);
  const blk = (n, l = 0) => [...n.children].map(x => {
    switch (x.localName) {
      case 'h': { const h = num(at(x, 'outline-level'), 1, 6, 1); return `<h${h}${sty(x)}>${inl(x)}</h${h}>`; }
      case 'p': return `<p${sty(x)}>${inl(x) || '&nbsp;'}</p>`; case 'list': return `<ul>${kids(x).map(i => `<li>${blk(i, l + 1)}</li>`).join('')}</ul>`;
      case 'table': return `<div class="tw"><table>${all(x, 'table-row').map(r => `<tr>${kids(r, 'table-cell').map(c => `<td colspan="${rep(c, 'number-columns-spanned', 60)}" rowspan="${rep(c, 'number-rows-spanned', 500)}">${blk(c)}</td>`).join('')}</tr>`).join('')}</table></div>`;
      case 'image': return image(p, at(x, 'href')); case 'notes': case 'forms': case 'sequence-decls': case 'tracked-changes': return ''; default: return blk(x, l);
    } }).join('');
  if (ext === 'ods') return { sheet: true, view: sheetView(kids(all(d, 'spreadsheet')[0], 'table').map(tb => ({ name: at(tb, 'name'), load: async () => {
    const cells = new Map(), merges = []; let r = 0;
    for (const row of all(tb, 'table-row')) { const n = rep(row, 'number-rows-repeated', 1e7); let c = 0, any = false;
      for (const x of kids(row)) { const k = rep(x, 'number-columns-repeated', 20000), v = kids(x, 'p').map(q => q.textContent).join('\n'), rs = rep(x, 'number-rows-spanned', 5000), cs = rep(x, 'number-columns-spanned', 256);
        if (v) { any = true; for (let i = 0; i < Math.min(n, 1000); i++) for (let j = 0; j < Math.min(k, 256); j++) cells.set((r + i) + ',' + (c + j), { t: v, n: ['float', 'percentage', 'currency'].includes(at(x, 'value-type')) }); }
        if (rs > 1 || cs > 1) merges.push([r, c, r + rs - 1, c + cs - 1]); c += k; }
      r += n; }
    return { cells, merges };
  } }))) };
  if (ext === 'odp') return { paper: true, html: all(d, 'page').map((g, i) => `<section class="slide"><small>${i + 1}</small>${blk(g)}</section>`).join('') };
  return { html: blk(all(d, 'text').find(x => x.parentNode.localName === 'body') || d.documentElement), paper: true };
}

/* ---------- Книги ---------- */
const TAGS = new Set('p h1 h2 h3 h4 h5 h6 b strong i em u s sub sup blockquote ul ol li table tr td th hr br pre code dl dt dd small'.split(' '));
/** Разметка из книги: разрешённые теги без атрибутов, картинки только из самой книги. */
function clean(n, img) {
  return [...n.childNodes].map(x => {
    if (x.nodeType === 3 || x.nodeType === 4) return esc(x.data); if (x.nodeType !== 1) return ''; const g = x.localName.toLowerCase();
    if (['script', 'style', 'head', 'title', 'iframe', 'object', 'form'].includes(g)) return ''; if (g === 'img' || g === 'image') return img(at(x, 'src') || at(x, 'href') || '');
    if (g === 'br' || g === 'hr') return `<${g}>`; const h = clean(x, img); return TAGS.has(g) ? `<${g}>${h}</${g}>` : ['div', 'section'].includes(g) ? `<div>${h}</div>` : h; }).join('');
}
async function readEpub(p) {
  const z = new Zip(p), c = await z.xml('META-INF/container.xml'), opf = c && at(all(c, 'rootfile')[0], 'full-path'), d = opf && await z.xml(opf); if (!d) throw new Error('broken');
  if (await z.xml('META-INF/rights.xml')) throw new Error('drm');
  const items = {}; all(d, 'item').forEach(i => items[at(i, 'id')] = resolve(opf, decodeURIComponent(at(i, 'href') || '')));
  const parts = all(d, 'itemref').map(i => items[at(i, 'idref')]).filter(Boolean), out = [];
  for (let i = 0; i < parts.length; i += 8) out.push(...await Promise.all(parts.slice(i, i + 8).map(async f => {
    const b = await z.bytes(f); if (!b) return ''; let x = parseXml(b); if (x.getElementsByTagName('parsererror').length) x = new DOMParser().parseFromString(decode(b).t, 'text/html'); // небрежная разметка
    const body = all(x, 'body')[0]; return body ? `<div class="chap">${clean(body, s => { try { s = decodeURIComponent(s); } catch (e) { } return image(p, resolve(f, s.split('#')[0])); })}</div>` : ''; })));
  return { html: out.join(''), book: true };
}
async function readFb2(p, zipped) {
  let b; if (zipped) { const e = call('zipNames', { p }).find(n => /\.fb2$/i.test(n)); b = e && await new Zip(p).bytes(e); if (!b) throw new Error('broken'); } else b = await rawBytes(p);
  const d = parseXml(b); if (!all(d, 'body').length) throw new Error('broken');
  const bin = {}; all(d, 'binary').forEach(x => bin[at(x, 'id')] = x);
  const img = h => { const x = bin[h.replace(/^#/, '')], ty = x && at(x, 'content-type'); return x && /^image\/(jpe?g|png|gif)$/.test(ty) ? `<img loading="lazy" src="data:${ty};base64,${x.textContent.replace(/[^A-Za-z0-9+/=]/g, '')}">` : ''; };
  const go = (n, l) => [...n.childNodes].map(x => {
    if (x.nodeType === 3) return esc(x.data); if (x.nodeType !== 1) return '';
    switch (x.localName) {
      case 'section': return `<div>${go(x, l + 1)}</div>`; case 'title': return `<h${Math.min(6, l + 1)}>${kids(x, 'p').map(q => go(q, l)).join('<br>')}</h${Math.min(6, l + 1)}>`; case 'subtitle': return `<h5>${go(x, l)}</h5>`;
      case 'p': return `<p>${go(x, l)}</p>`; case 'v': return `<div>${go(x, l)}</div>`; case 'empty-line': return '<br>'; case 'emphasis': return `<i>${go(x, l)}</i>`; case 'strong': return `<b>${go(x, l)}</b>`;
      case 'strikethrough': return `<s>${go(x, l)}</s>`; case 'sub': case 'sup': case 'code': case 'table': case 'tr': case 'td': case 'th': return `<${x.localName}>${go(x, l)}</${x.localName}>`;
      case 'epigraph': case 'cite': case 'poem': return `<blockquote>${go(x, l)}</blockquote>`; case 'text-author': return `<p style="text-align:right"><i>${go(x, l)}</i></p>`; case 'a': return at(x, 'type') === 'note' ? `<sup>${go(x, l)}</sup>` : go(x, l);
      case 'image': return img(at(x, 'href') || ''); default: return go(x, l);
    } }).join('');
  const ti = all(d, 'title-info')[0], cover = kid(ti, 'coverpage', 'image'), au = kid(ti, 'author');
  return { book: true, html: (cover ? `<div class="cover">${img(at(cover, 'href') || '')}</div>` : '') + (ti ? `<h1>${esc((kid(ti, 'book-title') || {}).textContent || '')}</h1><p>${esc(['first-name', 'middle-name', 'last-name'].map(k => (kid(au, k) || {}).textContent || '').join(' ').trim())}</p>` : '') + kids(d.documentElement, 'body').map(x => go(x, 1)).join('<hr>') };
}

/* ---------- RTF ---------- */
function readRtf(b) {
  const s = new TextDecoder('latin1').decode(b); if (!s.startsWith('{\\rtf')) throw new Error('broken');
  const CS = { 204: 'windows-1251', 238: 'windows-1250', 161: 'windows-1253', 162: 'windows-1254', 177: 'windows-1255', 178: 'windows-1256', 186: 'windows-1257' };
  const SKIP = new Set('colortbl stylesheet info pict object header headerl headerr footer footerl footerr footnote themedata datastore listtable listoverridetable generator xmlnstbl latentstyles nonshppict bkmkstart bkmkend fldinst'.split(' '));
  const SYM = { emdash: '—', endash: '–', bullet: '•', lquote: '‘', rquote: '’', ldblquote: '“', rdblquote: '”', tab: '\t', line: '\n', emspace: ' ', enspace: ' ' };
  let cp = 'windows-1252', out = '', par = '', row = null, bytes = [], hi = 0, lastSt = ''; const fonts = {}, stack = []; let g = { uc: 1 };
  const put = c => { if (g.skip || g.fontt) return; c = c.replace(/[\uF000-\uF0FF]/g, '•'); /* значки шрифта Symbol */ const st = (g.b ? 'font-weight:700;' : '') + (g.i ? 'font-style:italic;' : '') + (g.u ? 'text-decoration:underline;' : ''); const h = c === '\t' ? '&emsp;' : c === '\n' ? '<br>' : esc(c); if (st && st === lastSt && par.endsWith('</span>')) par = par.slice(0, -7) + h + '</span>'; else par += st ? `<span style="${st}">${h}</span>` : h; lastSt = st; };
  const flush = () => { if (bytes.length) { const e = fonts[g.f] || cp; let x; try { x = new TextDecoder(e).decode(new Uint8Array(bytes)); } catch (_) { x = ''; } bytes = []; put(x); } };
  const endP = () => { out += `<p${g.al ? ` style="text-align:${g.al}"` : ''}>${par || '&nbsp;'}</p>`; par = ''; }; const endT = () => { if (row === null && out.endsWith('</tr>')) out += '</table></div>'; };
  let text = '', skipN = 0; const ft = () => { if (text) { flush(); put(text); text = ''; } };
  for (let i = 0; i < s.length; i++) {
    const c = s[i];
    if (c === '{') { ft(); flush(); stack.push({ ...g }); g = { ...g }; }
    else if (c === '}') { ft(); flush(); g = stack.pop() || g; }
    else if (c === '\\') {
      const n = s[i + 1];
      if (n === "'") { const v = parseInt(s.substr(i + 2, 2), 16); i += 3; if (skipN) { skipN--; continue; } if (text) ft(); if (!g.skip) bytes.push(v || 32); continue; }
      if (!/[a-z]/i.test(n)) { i++; ft(); flush(); if (n === '*') g.skip = true; else if (n === '~') put('\u00A0'); else if (n === '_') put('\u2011'); else if (n === '\n' || n === '\r') endP(); else if ('\\{}'.includes(n)) put(n); continue; }
      const m = /^\\([a-z]+)(-?\d+)? ?/i.exec(s.substr(i, 60)); i += m[0].length - 1; const w = m[1], v = m[2] == null ? null : +m[2];
      if (w === 'bin') { i += Math.max(0, v || 0); continue; }
      ft(); if (w !== 'u') flush();
      if (w === 'u') { flush(); let u = v < 0 ? v + 65536 : v; if (u >= 0xD800 && u < 0xDC00) hi = u; else { put(u >= 0xDC00 && u < 0xE000 && hi ? String.fromCharCode(hi, u) : String.fromCharCode(u)); hi = 0; } skipN = g.uc; }
      else if (w === 'uc') g.uc = v; else if (w === 'ansicpg') { if (v) cp = v === 65001 ? 'utf-8' : v === 866 ? 'ibm866' : 'windows-' + v; }
      else if (w === 'fonttbl') g.fontt = true; else if (w === 'f') g.f = v; else if (w === 'fcharset') { if (CS[v]) fonts[g.f] = CS[v]; } else if (SKIP.has(w)) g.skip = true; else if (g.skip || g.fontt) continue;
      else if (w === 'par' || w === 'sect') { if (row !== null && g.tbl) par += '<br>'; else { endT(); endP(); } } else if (w === 'page') { endT(); endP(); out += '<hr class="pb">'; }
      else if (w === 'b') g.b = v !== 0; else if (w === 'i') g.i = v !== 0; else if (w === 'ul') g.u = v !== 0; else if (w === 'ulnone') g.u = false; else if (w === 'plain') g.b = g.i = g.u = false;
      else if (w === 'pard') { g.al = ''; g.tbl = false; } else if (w === 'qc') g.al = 'center'; else if (w === 'qr') g.al = 'right'; else if (w === 'qj') g.al = 'justify'; else if (w === 'intbl') { g.tbl = true; if (row === null) row = ''; }
      else if (w === 'cell') { row = (row || '') + `<td>${par}</td>`; par = ''; } else if (w === 'row') { if (row) out += (out.endsWith('</tr>') ? '' : '<div class="tw"><table>') + `<tr>${row}</tr>`; row = null; } else if (SYM[w]) put(SYM[w]);
    } else if (c === '\r' || c === '\n') continue; else if (skipN) skipN--; else { if (bytes.length) flush(); if (!g.skip) text += c; }
  }
  ft(); flush(); endT(); if (par) endP(); return { html: out, paper: true };
}

/* ---------- CSV, TXT, старый Office ---------- */
function readCsv(b, ext) {
  const s = decode(b).t.replace(/^\uFEFF/, ''), first = s.slice(0, 5000).split('\n').slice(0, 5).join('\n'), dl = ext === 'tsv' ? '\t' : [';', '\t', ','].map(c => [first.split(c).length, c]).sort((x, y) => y[0] - x[0])[0][1];
  const cells = new Map(); let r = 0, c = 0, v = '', q = false; const put = () => { if (v) cells.set(r + ',' + c, { t: v, n: /^-?[\d\s.,]+%?$/.test(v) }); v = ''; };
  for (let i = 0; i < s.length; i++) { const x = s[i]; if (q) { if (x === '"') { if (s[i + 1] === '"') { v += '"'; i++; } else q = false; } else v += x; } else if (x === '"' && !v) q = true; else if (x === dl) { put(); c++; } else if (x === '\n') { put(); r++; c = 0; } else if (x !== '\r') v += x; }
  put(); return { sheet: true, view: sheetView([{ name: 'CSV', load: async () => ({ cells, merges: [] }) }]) };
}
function readTxt(b) {
  const { t: s, enc } = decode(b), l = s.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n').split('\n'); let h = '';
  for (let i = 0; i < l.length; i += 200) h += `<div class="txt">${esc(l.slice(i, i + 200).join('\n'))}\n</div>`; return { html: h, book: true, edit: enc === 'utf-8' && b.length < 2e6 };
}
async function readOld(p) {
  const r = await task('oldDoc', { p });
  if (r.sheets) return { sheet: true, view: sheetView(r.sheets.map(s => ({ name: s.name, load: async () => ({ merges: s.merges, cells: new Map(s.cells.map(([a, c, v, f]) => [a + ',' + c, { t: fmtCell(v, f, r.d1904), n: typeof v === 'number' }])) }) }))) };
  if (r.slides) return { paper: true, html: r.slides.map((s, i) => `<section class="slide"><small>${i + 1}</small>${s.map((x, k) => k ? `<p>${lines(x)}</p>` : `<h2>${lines(x)}</h2>`).join('')}</section>`).join('') };
  return { paper: true, html: r.blocks.map(x => x.rows ? `<div class="tw"><table>${x.rows.map(q => `<tr>${q.map(c => `<td>${lines(c)}</td>`).join('')}</tr>`).join('')}</table></div>` : `<p>${lines(x.p).replace(/\t/g, '&emsp;') || '&nbsp;'}</p>`).join('') };
}
async function loadDoc(p) {
  const e = readExt(p);
  if (/^(doc|xls|ppt|pps)$/.test(e)) return readOld(p);
  if (/^(docx|docm|dotx|xlsx|xlsm|pptx|pptm|ppsx)$/.test(e)) {
    if (!call('zipNames', { p }).length) return readOld(p); // пароль или старый файл с новым именем
    return e[0] === 'd' ? readDocx(p) : e[0] === 'x' ? readXlsx(p) : readPptx(p);
  }
  if (/^od[tsp]$/.test(e)) return readOdf(p, e); if (e === 'epub') return readEpub(p); if (e === 'fb2' || e === 'fb2zip') return readFb2(p, e === 'fb2zip');
  const b = await rawBytes(p); return e === 'rtf' ? readRtf(b) : e === 'csv' || e === 'tsv' ? readCsv(b, e) : readTxt(b);
}

/* ---------- Экран читалки ---------- */
async function openReader(p) {
  const pg = pushPage(`<div class="hdr"><button class="ib" data-a="back" aria-label="${t('close')}">${ic('back')}</button><h2 style="font-size:17px">${esc(base(p))}</h2><button class="ib" data-a="less" aria-label="${t('fontLess')}"><b style="font-size:15px">A−</b></button><button class="ib" data-a="plus" aria-label="${t('fontMore')}"><b style="font-size:19px">A+</b></button><button class="ib" data-a="more">${ic('dots')}</button></div><div class="scroll rd"><div class="empty">${t('opening')}</div></div>`);
  const sc = pg.el.querySelector('.rd'), key = 'read'; let doc = null, tm = null, at0 = 0;
  const font = () => sc.style.setProperty('--fs', S.readFs + 'px');
  const save = () => { if (!doc || doc.sheet) return; const m = store.get(key, {}), r = at0; delete m[p]; if (r > .005) m[p] = +r.toFixed(5); const k = Object.keys(m); if (k.length > 200) delete m[k[0]]; store.set(key, m); };
  const go = r => { sc.scrollTop = r * (sc.scrollHeight - sc.clientHeight); };
  const resize = d => { const r = sc.scrollTop / Math.max(1, sc.scrollHeight - sc.clientHeight); S.readFs = Math.min(30, Math.max(12, S.readFs + d)); store.set('readFs', S.readFs); font(); if (doc && !doc.sheet) go(r); };
  const toc = () => { const h = $$('h1,h2,h3', sc).filter(x => x.textContent.trim()).slice(0, 400); if (!h.length) return toast(t('noToc')); menu(h.map(x => ({ t: '\u2003'.repeat(+x.tagName[1] - 1) + x.textContent.trim().slice(0, 90), fn: () => { sc.scrollTop += x.getBoundingClientRect().top - sc.getBoundingClientRect().top - 8; } })), t('toc')); };
  pg.onClose = () => { clearTimeout(tm); save(); };
  sc.onscroll = () => { if (!doc) return; at0 = sc.scrollTop / Math.max(1, sc.scrollHeight - sc.clientHeight); clearTimeout(tm); tm = setTimeout(save, 400); };
  pg.el.querySelector('.hdr').onclick = e => {
    const a = e.target.closest('[data-a]')?.dataset.a; if (a === 'back') popPage(); if (a === 'less') resize(-2); if (a === 'plus') resize(2);
    if (a === 'more') menu([doc && !doc.sheet && { t: t('toc'), icon: 'list', fn: toc }, doc && doc.edit && !p.includes('/cache/') && { t: t('edit'), icon: 'edit', fn: () => { popPage(); openEditor(p); } }, { t: t('share'), icon: 'share', fn: () => call('share', { ps: [p] }) }, { t: t('openWith'), icon: 'openw', fn: () => call('open', { p, chooser: true }) }].filter(Boolean));
  };
  font();
  try {
    const d = await loadDoc(p); if (pg.el.isConnected === false) return; doc = d;
    if (d.sheet) await d.view(sc); else { sc.innerHTML = `<article class="${d.paper ? 'paper' : 'book'}">${d.html || `<div class="empty">${t('empty')}</div>`}</article>`; const r = store.get(key, {})[p]; if (r) { at0 = r; await Promise.race([Promise.all($$('img', sc).slice(0, 40).map(i => i.complete || new Promise(f => { i.addEventListener('load', f); i.addEventListener('error', f); }))), new Promise(f => setTimeout(f, 600))]); go(r); } }
  } catch (e) {
    if (pg.el.isConnected === false) return; const m = e.message;
    sc.innerHTML = `<div class="empty">${ic('text')}<div>${esc(t({ docPassword: 'docPass', drm: 'docDrm', big: 'docBig' }[m] || 'docFail'))}</div><button class="btn" style="margin-top:18px">${t('openWith')}</button></div>`;
    sc.querySelector('.btn').onclick = () => call('open', { p, chooser: true });
  }
}
