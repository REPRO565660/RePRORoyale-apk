import assert from 'assert'; import * as S from './src/srs.js'; import { IDS, W } from './src/data.js';
assert.equal(IDS.length, 20); for (const i of IDS) { assert.equal(W[i].length, 11, i); W[i][10].split(' ').filter(Boolean).forEach(x => assert(W[x], x)); assert(W[i][2].toLowerCase().includes(i)); }
let w = S.fresh(100); const got = []; let d = 100; for (let k = 0; k < 6; k++) { got.push(w.due - d); d = w.due; w = S.answer(w, true, d); } assert.deepEqual(got, [1, 3, 7, 16, 35, 35]);
w = S.answer(w, false, d); assert.equal(w.due, d + 1); assert.equal(w.s, 0); assert.equal(S.answer({ s: 2, due: 200 }, true, 100).due, 200);
// 60 дней занятий: слова кончаются, план не пустой
for (const L of [1, 2, 3]) { const p = { level: L, words: {} }; for (let t = 0; t < 60; t++) { const q = S.plan(p, IDS, t); assert(q.core.length >= 3, L + ' ' + t); assert.equal(new Set(q.core).size, q.core.length); q.warm.forEach(i => p.words[i] = S.answer(p.words[i], (t + i.length) % 5 > 0, t)); q.news.forEach(i => p.words[i] = S.fresh(t)); } assert.equal(Object.keys(p.words).length, 20); }
assert.equal(S.plan({ level: 2, words: {}, hold: false }, IDS, 1).news.length, 5); console.log('SRS ok');
