// «Город слов»: весь звук синтезируется здесь, без файлов. Музыка своя.
// Всё в фа-мажорной пентатонике, поэтому эффекты ложатся на музыку в любой момент.

const hz = (m) => 440 * Math.pow(2, (m - 69) / 12);
const PENTA = [65, 67, 69, 72, 74, 77, 79, 81, 84, 86, 89]; // F4 … F6

const SFX_LEVEL = 0.8;
const MUSIC_LEVEL = 0.3;
const DUCK = 0.25; // доля громкости музыки под английское слово
const MAX_VOICES = 64;

// ---------- Музыка: 32 такта 4/4, 90 уд/мин, шаг — восьмая ----------
const STEP = 60 / 90 / 2;
const BARS = 32;
const STEPS = BARS * 8;

// бас + три голоса аккорда
const CH = {
  F: [41, 57, 60, 64], Dm: [38, 57, 60, 65], Bb: [46, 58, 62, 65], C: [36, 55, 60, 64],
  Gm: [43, 58, 62, 65], Am: [45, 55, 60, 64], Csus: [36, 55, 60, 65], Bb6: [46, 55, 62, 65],
};
const HARMONY = [
  'F', 'Am', 'Bb', 'C', 'F', 'Dm', 'Gm', 'Csus',
  'F', 'Am', 'Bb', 'C', 'Dm', 'Bb6', 'Csus', 'F',
  'Bb', 'Am', 'Gm', 'Dm', 'Bb', 'F', 'Gm', 'C',
  'F', 'Am', 'Bb6', 'C', 'Dm', 'Gm', 'Csus', 'F',
];
// такт мелодии: пары [восьмая, нота]
const TUNE = [
  [[0, 72], [3, 69], [4, 74]], [[0, 72], [6, 67]], [[1, 70], [2, 74], [5, 77]], [[0, 76], [4, 72]],
  [[0, 69], [3, 72], [4, 77]], [[1, 76], [2, 74], [6, 69]], [[0, 70], [3, 74], [5, 72]], [[0, 67]],
  [[0, 72], [3, 69], [4, 74]], [[0, 72], [4, 76], [6, 79]], [[0, 77], [3, 74], [6, 70]], [[0, 72], [5, 67]],
  [[0, 69], [2, 74], [5, 77]], [[0, 74], [3, 79], [4, 77]], [[0, 72], [3, 67], [6, 70]], [[0, 69]],
  [[0, 74], [5, 70]], [[0, 72], [5, 69]], [[0, 70], [2, 67], [4, 74]], [[1, 69]],
  [[0, 77], [3, 74], [5, 70]], [[0, 72], [2, 69], [6, 65]], [[0, 67], [2, 70], [4, 74], [6, 79]], [[0, 76]],
  [[0, 81], [3, 77], [4, 74]], [[0, 76], [6, 72]], [[1, 74], [2, 79], [5, 77]], [[0, 76], [3, 74], [4, 72]],
  [[0, 69], [3, 74], [6, 77]], [[0, 74], [3, 70], [4, 67]], [[0, 72], [4, 70], [6, 67]], [[0, 65]],
];
const ARPS = [[1, 2, 3, 2], [3, 2, 1, 2], [1, 3, 2, 3]];

// детерминированный «случай» 0..1: вариации без Math.random
const rnd = (a, b) => {
  const x = Math.sin(a * 127.1 + b * 311.7) * 43758.5453;
  return x - Math.floor(x);
};

/** Движок на любом BaseAudioContext (для проверки подходит и OfflineAudioContext). */
export function createEngine(ctx) {
  let voices = 0;
  const gain = (v, to) => {
    const g = ctx.createGain();
    g.gain.value = v;
    if (to) g.connect(to);
    return g;
  };

  // Мастер: компрессор, затем мягкий потолок 0.88 (сам компрессор пики не гарантирует)
  const ceil = ctx.createWaveShaper();
  const curve = new Float32Array(2049);
  for (let i = 0; i < curve.length; i++) {
    const x = i / 1024 - 1, a = Math.abs(x);
    curve[i] = Math.sign(x) * (a < 0.6 ? a : 0.6 + 0.28 * Math.tanh((a - 0.6) / 0.28));
  }
  ceil.curve = curve;
  ceil.connect(ctx.destination);
  const comp = ctx.createDynamicsCompressor();
  comp.threshold.value = -12;
  comp.knee.value = 10;
  comp.ratio.value = 4;
  comp.attack.value = 0.004;
  comp.release.value = 0.18;
  comp.connect(ceil);
  const fx = gain(SFX_LEVEL, comp);
  const duckGain = gain(1, comp);
  const musicBus = gain(0, duckGain);

  const noise = ctx.createBuffer(1, ctx.sampleRate, ctx.sampleRate);
  const nd = noise.getChannelData(0);
  for (let i = 0; i < nd.length; i++) nd[i] = Math.random() * 2 - 1;

  // Огибающая от нуля до нуля: щелчков нет
  function env(t, peak, attack, dur, to) {
    const g = gain(0, to), p = g.gain;
    p.setValueAtTime(0, t);
    p.linearRampToValueAtTime(peak, t + attack);
    p.exponentialRampToValueAtTime(peak * 0.002, t + dur);
    p.linearRampToValueAtTime(0, t + dur + 0.012);
    return g;
  }
  function run(src, t, dur, nodes) {
    voices++;
    src.onended = () => {
      voices--;
      src.disconnect();
      nodes.forEach((n) => n.disconnect());
    };
    src.start(t);
    src.stop(t + dur + 0.02);
  }
  function tone(t, f, peak, dur, to, attack = 0.004, type = 'sine', glide = 0) {
    const o = ctx.createOscillator();
    o.type = type;
    o.frequency.setValueAtTime(f, t);
    if (glide) o.frequency.exponentialRampToValueAtTime(glide, t + dur * 0.6);
    const g = env(t, peak, attack, dur, to);
    o.connect(g);
    run(o, t, dur, [g]);
  }
  function hiss(t, f, q, peak, dur, to, attack = 0.003, f2 = 0) {
    const s = ctx.createBufferSource();
    s.buffer = noise;
    s.loop = true;
    const b = ctx.createBiquadFilter();
    b.type = 'bandpass';
    b.Q.value = q;
    b.frequency.setValueAtTime(f, t);
    if (f2) b.frequency.exponentialRampToValueAtTime(f2, t + dur * 0.8);
    const g = env(t, peak, attack, dur, to);
    s.connect(b);
    b.connect(g);
    run(s, t, dur, [b, g]);
  }
  const marimba = (t, m, v, dur, to) => {
    const f = hz(m);
    tone(t, f, v, dur, to);
    tone(t, f * 3.93, v * 0.22, dur * 0.28, to, 0.003);
  };
  const bell = (t, m, v, dur, to) => {
    const f = hz(m);
    tone(t, f, v, dur, to);
    tone(t, f * 2.76, v * 0.3, dur * 0.45, to);
  };
  const wood = (t, f, v, to) => {
    tone(t, f * 1.5, v, 0.09, to, 0.002, 'sine', f);
    hiss(t, f * 3, 2, v * 0.5, 0.035, to, 0.002);
  };

  const play = {
    tap(t) { wood(t, 620, 0.34, fx); },
    ok(t) {
      marimba(t, 77, 0.42, 0.4, fx);
      marimba(t + 0.1, 84, 0.42, 0.6, fx);
      bell(t + 0.1, 89, 0.1, 0.7, fx);
    },
    // тёплое «хм-м?»: негромко, с подъёмом в конце, как «попробуй ещё»
    no(t) {
      marimba(t, 69, 0.26, 0.26, fx);
      marimba(t + 0.13, 65, 0.24, 0.26, fx);
      marimba(t + 0.28, 67, 0.26, 0.4, fx);
    },
    win(t) {
      [65, 69, 72, 77, 81].forEach((m, i) => marimba(t + i * 0.1, m, 0.34, 0.55, fx));
      [77, 81, 84].forEach((m) => marimba(t + 0.62, m, 0.24, 1.1, fx));
      [89, 93, 96].forEach((m, i) => bell(t + 0.62 + i * 0.09, m, 0.1, 1.2, fx));
    },
    brick(t, i = 0) {
      const n = Math.max(0, Math.floor(Number(i) || 0));
      // выше последней ступени ходим по верхним пяти, а не застреваем на одной
      const k = n < PENTA.length ? n : PENTA.length - 5 + ((n - PENTA.length) % 5);
      wood(t, 330, 0.24, fx);
      marimba(t + 0.015, PENTA[k], 0.36, 0.38, fx);
    },
    pop(t) {
      tone(t, 340, 0.42, 0.11, fx, 0.004, 'sine', 980);
      hiss(t, 1800, 1.5, 0.08, 0.03, fx);
    },
    gift(t) {
      hiss(t, 900, 1, 0.09, 0.45, fx, 0.15, 5000);
      [72, 77, 79, 81, 84, 89].forEach((m, i) => bell(t + 0.08 + i * 0.075, m, 0.2 + i * 0.012, 0.7, fx));
      marimba(t + 0.55, 77, 0.28, 0.9, fx);
    },
    whoosh(t) { hiss(t, 380, 1.1, 1.0, 0.42, fx, 0.14, 2600); },
  };

  // Один шаг-восьмая петли. cycle меняет рисунок от круга к кругу.
  function musicStep(n, t) {
    const pos = n % STEPS, cycle = Math.floor(n / STEPS);
    const bar = pos >> 3, s = pos & 7, part = bar >> 3;
    const c = CH[HARMONY[bar]], to = musicBus;
    if (s === 0) {
      for (let i = 1; i < 4; i++) tone(t, hz(c[i]), 0.075, 2.9, to, 0.5, 'triangle');
    }
    if (s === 0 || (s === 5 && part !== 2)) {
      const f = hz(c[0] + (s ? 12 : 0));
      tone(t, f, s ? 0.14 : 0.24, s ? 0.6 : 1.3, to, 0.012);
      tone(t, f * 2, s ? 0.05 : 0.1, 0.7, to, 0.012); // слышно и в динамике телефона
    }
    // переборы: реже в средней части
    if (part === 2 ? s % 4 === 2 : s % 2 === 1) {
      const a = ARPS[(bar + cycle) % 3];
      marimba(t, c[a[s >> 1]] + (part === 3 ? 12 : 0), 0.11 + 0.03 * rnd(n, 1), 0.4, to);
    }
    if (part > 0 && s % 2 === 0) hiss(t, 5200, 0.8, s % 4 === 2 ? 0.035 : 0.016, 0.07, to, 0.012);
    TUNE[bar].forEach(([at, m]) => {
      if (at !== s) return;
      // на следующих кругах слабые ноты иногда пропадают, а фразы звенят октавой выше
      if (cycle > 0 && s > 0 && rnd(pos, cycle) < 0.2) return;
      const up = cycle > 0 && rnd(bar >> 1, cycle + 7) < 0.25 && m < 78 ? 12 : 0;
      const v = s === 0 ? 0.3 : 0.25;
      if (part === 2) bell(t, m + up, v * 0.85, 1.3, to);
      else marimba(t, m + up, up ? v * 0.7 : v, 0.85, to);
    });
  }

  let step = 0, next = -1;
  return {
    ctx,
    get voices() { return voices; },
    play(name, arg) {
      if (voices < MAX_VOICES) play[name](ctx.currentTime + 0.005, arg);
    },
    rewind() { step = 0; next = -1; },
    /** Поставить в расписание все ноты до момента until (секунды ctx). */
    pump(until) {
      const now = ctx.currentTime;
      if (next < now) next = now + 0.06; // старт или опоздание: сдвигаемся, а не догоняем пачкой
      while (next < until) {
        musicStep(step++, next);
        next += STEP;
      }
    },
    // setTargetAtTime идёт от текущего значения: переходы без скачков в любой момент
    fade(on) { musicBus.gain.setTargetAtTime(on ? MUSIC_LEVEL : 0, ctx.currentTime, on ? 0.5 : 0.25); },
    duck(on) { duckGain.gain.setTargetAtTime(on ? DUCK : 1, ctx.currentTime, on ? 0.07 : 0.35); },
  };
}

// ---------- Живой экземпляр ----------
let eng = null;
let unlockedAt = -1e9;
let enabled = true, wanted = false, ducked = false;
let timer = 0, stopTimer = 0;
const last = {};

const LOOKAHEAD = 0.7; // с; таймер только будит планировщик, время нот задаёт AudioContext
const TICK = 200; // мс

const hidden = () => typeof document !== 'undefined' && document.hidden;
const quiet = (p) => { if (p && p.catch) p.catch(() => {}); };

function tick() {
  if (eng.ctx.state === 'running') eng.pump(eng.ctx.currentTime + LOOKAHEAD);
}
function sync() {
  if (!eng) return;
  if (wanted && enabled) {
    if (stopTimer) { clearTimeout(stopTimer); stopTimer = 0; } // вернулись во время затухания
    else if (timer) return;
    eng.fade(true);
    if (!timer) {
      eng.rewind();
      timer = setInterval(tick, TICK);
      tick();
    }
  } else if (timer && !stopTimer) {
    eng.fade(false);
    stopTimer = setTimeout(() => {
      clearInterval(timer);
      timer = stopTimer = 0;
    }, 1600);
  }
}

function fire(name, arg) {
  if (!eng || hidden()) return;
  const now = performance.now();
  // В спящем контексте звуки копятся и гремят разом; исключение — только что нажатый unlock()
  if (eng.ctx.state !== 'running' && now - unlockedAt > 500) return;
  if (now - (last[name] || -1e9) < 30) return;
  last[name] = now;
  try { eng.play(name, arg); } catch (e) { /* звук не должен ронять игру */ }
}

export const sfx = {
  unlock() {
    try {
      if (!eng) {
        const AC = window.AudioContext || window.webkitAudioContext;
        if (!AC) return;
        eng = createEngine(new AC({ latencyHint: 'interactive' }));
        eng.ctx.onstatechange = () => { if (timer && !stopTimer) tick(); };
        if (ducked) eng.duck(true);
        // Свернули игру — тишина и экономия батареи
        document.addEventListener('visibilitychange', () => {
          quiet(document.hidden ? eng.ctx.suspend() : eng.ctx.resume());
        });
        sync();
      }
      if (eng.ctx.state !== 'running') {
        unlockedAt = performance.now();
        quiet(eng.ctx.resume());
      }
    } catch (e) { /* без звука игра работает */ }
  },
  tap() { fire('tap'); },
  ok() { fire('ok'); },
  no() { fire('no'); },
  win() { fire('win'); },
  brick(i) { fire('brick', i); },
  pop() { fire('pop'); },
  gift() { fire('gift'); },
  whoosh() { fire('whoosh'); },
};

export const music = {
  /** До unlock() запоминает желание и заиграет сразу после него. */
  start() { wanted = true; sync(); },
  stop() { wanted = false; sync(); },
  duck(on) {
    on = !!on;
    if (on === ducked) return;
    ducked = on;
    if (eng) eng.duck(on);
  },
  set enabled(v) { enabled = !!v; sync(); },
  get enabled() { return enabled; },
};
