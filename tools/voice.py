# Озвучка: голос LJSpeech (общественное достояние) через Piper, затем проверка распознаванием речи.
import json, subprocess, os, re, sys
T = json.load(open('voice.json')); os.makedirs('wav', exist_ok=True); out = 'web/www/snd'; os.makedirs(out, exist_ok=True)
for k, v in T.items():
    ls = '1.18' if k[0] == 'w' else '1.12'
    subprocess.run([sys.executable, '-m', 'piper', '-m', 'voice.onnx', '--length-scale', ls, '-f', f'wav/{k}.wav'], input=v.encode(), check=True, stderr=subprocess.DEVNULL)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', f'wav/{k}.wav', '-af', 'silenceremove=start_periods=1:start_threshold=-45dB,areverse,silenceremove=start_periods=1:start_threshold=-45dB,areverse,adelay=60,apad=pad_dur=0.15,loudnorm=I=-16:TP=-1.5', '-ar', '24000', '-ac', '1', '-b:a', '64k', f'{out}/{k}.mp3'], check=True)
from faster_whisper import WhisperModel
m = WhisperModel('small.en', compute_type='int8'); n = lambda s: re.sub(r'[^a-z ]', '', s.lower()).strip(); rep = []
for k, v in T.items():
    s, _ = m.transcribe(f'{out}/{k}.mp3', beam_size=5); h = ' '.join(x.text for x in s); d = float(subprocess.check_output(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f'{out}/{k}.mp3'])); rep.append(f"{'OK ' if n(h) == n(v) else '?? '} {k:14} {d:4.1f}s  {v}  ->  {h.strip()}")
open('voice.txt', 'w').write('\n'.join(rep)); print('\n'.join(rep))
