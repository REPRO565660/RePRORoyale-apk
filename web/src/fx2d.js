// лёгкие 2D-эффекты уроков: только transform и opacity, стили в style.css (.fx, .star, .conf)
const COL = ['#ff8a3d', '#ffc52e', '#3dbe7b', '#5aa9f5', '#ff6f91', '#a77bf0'], calm = () => matchMedia('(prefers-reduced-motion:reduce)').matches, rnd = (a, b) => a + Math.random() * (b - a);
function layer(cls, n, ms, style) { document.querySelectorAll('.fx.' + cls).forEach(x => x.remove()); const l = document.createElement('div'); l.className = 'fx ' + cls; l.setAttribute('aria-hidden', 'true'); for (let i = 0; i < n; i++) { const d = document.createElement('div'); d.style.cssText = style(i) + `;background:${COL[i % COL.length]}`; l.append(d); } document.body.append(l); setTimeout(() => l.remove(), ms); }
// звёздочки вылетают из центра плитки
export function stars(el) { if (!el || !el.isConnected || calm()) return; const b = el.getBoundingClientRect(), x = b.left + b.width / 2, y = b.top + b.height / 2, R = Math.max(70, Math.min(130, Math.max(b.width, b.height) * .72)), n = 12;
  layer('star', n, 760, i => { const a = i / n * 6.283 + rnd(-.2, .2), r = R * rnd(.75, 1.15), s = rnd(18, 30); return `left:${x}px;top:${y}px;width:${s}px;height:${s}px;--x:${Math.cos(a) * r}px;--y:${Math.sin(a) * r}px;--r:${rnd(-160, 160)}deg`; }); }
// салют на экране победы: два залпа, около двух секунд
export function confetti() { if (calm()) return; const w = innerWidth, h = innerHeight, n = 36;
  layer('conf', n, 2400, i => { const s = i % 2 ? 1 : -1, x = w * (.5 + s * .3), dx = rnd(-.36, .36) * w; return `left:${x}px;top:${h * .3}px;width:${rnd(8, 13)}px;height:${rnd(12, 19)}px;--x:${dx}px;--y:${-rnd(.06, .24) * h}px;--f:${rnd(.25, .5) * h}px;--r:${rnd(-420, 420)}deg;animation-delay:${(i % 2) * 180 + rnd(0, 80)}ms`; }); }
