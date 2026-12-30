// Повторение: 1, 3, 7, 16, 35 дней. После ошибки слово возвращается завтра.
export const INT = [1, 3, 7, 16, 35], NEW = { 1: 3, 2: 5, 3: 6 };
export const day = (d = new Date()) => Math.floor((d.getTime() - d.getTimezoneOffset() * 6e4) / 864e5);
export function answer(w, ok, today) { if (!ok) return { ...w, s: 0, due: today + 1, bad: (w.bad || 0) + 1 }; if (w.due > today) return w; const s = Math.min((w.s || 0) + 1, INT.length - 1); return { ...w, s, due: today + INT[s] }; }
export const fresh = today => ({ s: 0, due: today + 1, bad: 0 });
export function plan(p, ids, today) { const due = ids.filter(i => p.words[i] && p.words[i].due <= today).sort((a, b) => p.words[a].due - p.words[b].due); const warm = due.slice(0, 5); const news = p.hold || due.length > 10 ? [] : ids.filter(i => !p.words[i]).slice(0, NEW[p.level]);
  let core = news; if (core.length < 3) { core = core.concat(due.slice(5, 10)); const rest = ids.filter(i => p.words[i] && !core.includes(i) && !warm.includes(i)).sort((a, b) => (p.words[b].bad - p.words[b].s) - (p.words[a].bad - p.words[a].s)); core = core.concat(rest).slice(0, 4); if (core.length < 3) core = core.concat(warm.filter(i => !core.includes(i))).slice(0, 4); } return { warm, news, core }; }
