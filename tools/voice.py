# Озвучка: Kokoro (Apache 2.0). Для каждой строки делаем несколько вариантов и берём тот, который распознаватель речи понял верно.
import json, subprocess, os, re, sys, numpy as np, soundfile as sf
from kokoro_onnx import Kokoro
from faster_whisper import WhisperModel
out = 'web/www/snd'; T = {k: v for k, v in json.load(open('voice.json')).items() if not os.path.exists(f'{out}/{k}.mp3')}  # готовые записи лежат в git, для замены удалите файл
if not T: open('voice.txt', 'w').write('все записи готовы'); sys.exit()
T = T; os.makedirs(out, exist_ok=True); os.makedirs('wav', exist_ok=True)
K = Kokoro('kokoro.onnx', 'voices.bin'); M = WhisperModel('medium.en', compute_type='int8')
SAME = {'nay': 'neigh', 'nah': 'neigh', 'hoarse': 'horse', 'bare': 'bear', 'me ow': 'meow', 'miaow': 'meow', 'moo moo': 'moo', 'mew': 'moo', 'burred': 'bird', 'line': 'line'}
def norm(s):
    s = re.sub(r'\s+', ' ', re.sub(r'[^a-z ]', ' ', s.lower())).strip()
    for a, b in SAME.items(): s = re.sub(rf'\b{a}\b', b, s)
    return s
def trim(a):
    e = np.convolve(np.abs(a), np.ones(240) / 240, 'same'); i = np.where(e > .0025)[0]
    if not len(i): return a
    a = a[max(0, i[0] - 1200): i[-1] + 2400].copy(); n = 120; a[:n] *= np.linspace(0, 1, n); a[-n:] *= np.linspace(1, 0, n)
    return np.concatenate([np.zeros(1200), a, np.zeros(2400)]).astype('float32')
def last(a, sr):  # слово из конца фразы, после паузы
    e = np.convolve(np.abs(a), np.ones(480) / 480, 'same') > .004; i = np.where(e)[0]; end = i[-1]; g = 0; j = end
    while j > 0:
        g = 0 if e[j] else g + 1
        if g > sr * .11: return a[j:end + 2400]
        j -= 1
    return a
def hear(f):
    s, _ = M.transcribe(f, beam_size=5, condition_on_previous_text=False); s = list(s)
    return ' '.join(x.text for x in s).strip(), (sum(x.avg_logprob for x in s) / len(s) if s else -9)
rep, bad = [], []
for k, v in T.items():
    w = k[0] == 'w'; base = v.rstrip('.!'); texts = [base + '.', base + '!', base, 'Now, repeat after me. ' + base + '.', 'What is it? ' + base + '!'] if w else [v]; best = None
    for voice in ['af_heart', 'af_bella', 'bf_emma'] if w else ['af_heart', 'af_bella']:
        for sp in ([.8, .9, .7] if w else [.85, .8]):
            for tx in texts:
                a, sr = K.create(tx, voice=voice, speed=sp, lang='en-gb' if voice[0] == 'b' else 'en-us'); a = np.asarray(a, dtype='float32').ravel(); a = trim(last(a, sr) if len(tx) > 14 and w else a); sf.write('wav/c.wav', np.concatenate([np.zeros(sr // 2, 'float32'), a, np.zeros(sr // 2, 'float32')]), sr)
                h, p = hear('wav/c.wav'); ok = norm(h) == norm(v); c = (ok, p, voice, sp, tx, h, a, sr)
                if best is None or c[:2] > best[:2]: best = c
        if best[0]: break
    ok, p, voice, sp, tx, h, a, sr = best; sf.write(f'wav/{k}.wav', a, sr)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', f'wav/{k}.wav', '-af', 'loudnorm=I=-16:TP=-1.5', '-ar', '24000', '-ac', '1', '-b:a', '80k', f'{out}/{k}.mp3'], check=True)
    h2, _ = hear(f'{out}/{k}.mp3'); ok2 = norm(h2) == norm(v)
    if not ok: bad.append(k)
    rep.append(f"{'OK ' if ok else '?? '} {k:12} {len(a) / sr:4.1f}s {voice} {sp} mp3:{'ok' if ok2 else h2!r}  {v} -> {h}"); print(rep[-1], flush=True)
rep.append(f'не распознано: {bad}'); open('voice.txt', 'w').write('\n'.join(rep)); print(rep[-1])

if bad: sys.exit(1)
