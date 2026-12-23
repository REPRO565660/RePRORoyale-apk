#!/usr/bin/env python3
"""Быстрая сборка видео из сцен: FFmpeg, параллельный рендер и кэш.

  python3 tools/video/fastvideo.py check  project.json   # по одному кадру на сцену
  python3 tools/video/fastvideo.py draft  project.json   # 540p, 12 fps
  python3 tools/video/fastvideo.py final  project.json   # 1080p, 30 fps

Формат project.json описан в tools/video/README.md.
"""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import textwrap
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

VERSION = 2  # увеличить при изменении рендера: старый кэш станет недействительным
PROFILES = {
    "draft": {"short": 540, "fps": 12, "preset": "ultrafast", "crf": 28, "oversample": 1},
    "final": {"short": 1080, "fps": 30, "preset": "veryfast", "crf": 20, "oversample": 2},
}
FORMATS = {"9:16": (9, 16), "16:9": (16, 9), "1:1": (1, 1)}
IMAGES = {".png", ".jpg", ".jpeg", ".webp", ".bmp"}
MOTIONS = {"none", "zoom-in", "zoom-out"}


def run(cmd, cwd=None):
    p = subprocess.run([str(c) for c in cmd], cwd=cwd, stdin=subprocess.DEVNULL,
                       capture_output=True, text=True, errors="replace")
    if p.returncode:
        raise RuntimeError(p.stderr.strip()[-1500:] or f"{cmd[0]}: код {p.returncode}")
    return p.stdout


def duration_of(path):
    return float(run(["ffprobe", "-v", "error", "-show_entries", "format=duration",
                      "-of", "csv=p=0", path]).strip())


def file_hash(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def load(path):
    path = Path(path).resolve()
    project = json.loads(path.read_text(encoding="utf-8"))
    if project.get("format", "9:16") not in FORMATS:
        raise ValueError(f"format: допустимы {', '.join(FORMATS)}")
    if not project.get("scenes"):
        raise ValueError("В проекте нет сцен")
    for i, s in enumerate(project["scenes"], 1):
        if not s.get("say") and not float(s.get("duration", 0)) > 0:
            raise ValueError(f"Сцена {i}: нужна duration больше 0 или текст озвучки say")
        if s.get("motion", "none") not in MOTIONS:
            raise ValueError(f"Сцена {i}: motion: допустимы {', '.join(sorted(MOTIONS))}")
        if s.get("src"):
            s["src"] = str((path.parent / s["src"]).resolve())
            if not os.path.isfile(s["src"]):
                raise ValueError(f"Сцена {i}: нет файла {s['src']}")
    if project.get("audio") and (project.get("music") or any(s.get("say") for s in project["scenes"])):
        raise ValueError("audio - это готовая дорожка, её нельзя сочетать с say и music")
    for name in ("audio", "music"):
        if project.get(name):
            project[name] = str((path.parent / project[name]).resolve())
            if not os.path.isfile(project[name]):
                raise ValueError(f"Нет файла звука {project[name]}")
    return project


def frame_size(fmt, short):
    a, b = FORMATS[fmt]
    k = short / min(a, b)
    return round(a * k / 2) * 2, round(b * k / 2) * 2


def scene_command(scene, size, prof, font, tmp, threads, out, still):
    w, h = size
    fps = prof["fps"]
    frames = max(1, round(float(scene["duration"]) * fps))
    src = scene.get("src")
    motion = scene.get("motion", "none")
    is_image = bool(src) and Path(src).suffix.lower() in IMAGES
    cover = "scale={0}:{1}:force_original_aspect_ratio=increase:flags=lanczos,crop={0}:{1}"

    if not src:
        inp = ["-f", "lavfi", "-i", f"color=c={scene.get('color', '#101820')}:s={w}x{h}:r={fps}"]
        vf = []
    elif is_image:
        inp = ["-i", src]
        if motion == "none":
            vf = [cover.format(w, h), f"loop=loop={frames}:size=1", f"setpts=N/{fps}/TB", f"fps={fps}"]
        else:
            # Запас по размеру убирает дрожание при медленном зуме.
            k = prof["oversample"]
            step = f"0.12*on/{frames}"
            zoom = f"1+{step}" if motion == "zoom-in" else f"1.12-{step}"
            vf = [cover.format(w * k, h * k),
                  f"zoompan=z='{zoom}':x='(iw-iw/zoom)/2':y='(ih-ih/zoom)/2':d={frames}:s={w}x{h}:fps={fps}"]
    else:
        inp = ["-ss", scene.get("start", 0), "-i", src]
        # Если исходник короче сцены, держим последний кадр.
        vf = [cover.format(w, h), f"fps={fps}", "tpad=stop=-1:stop_mode=clone"]

    if scene.get("text"):
        fs = round((w * 0.07 if w <= h else h * 0.08) * float(scene.get("text_size", 1)))
        chars = max(8, int(w * 0.86 / (fs * 0.6)))
        lines = [l for part in scene["text"].split("\n") for l in (textwrap.wrap(part, chars, break_on_hyphens=False) or [""])]
        (Path(tmp) / "text.txt").write_text("\n".join(lines), encoding="utf-8")
        (Path(tmp) / "font").symlink_to(font)
        pos = scene.get("text_position", "bottom")
        y = f"h*{pos}" if isinstance(pos, (int, float)) else {
            "top": "h*0.14", "center": "(h-text_h)/2"}.get(pos, "h*0.78-text_h")
        vf.append(f"drawtext=fontfile=font:textfile=text.txt:expansion=none:fontsize={fs}:"
                  f"fontcolor=white:borderw={max(2, fs // 14)}:bordercolor=black@0.85:"
                  f"line_spacing={fs // 5}:text_align=C:x=(w-text_w)/2:y={y}")
    fade = float(scene.get("fade", 0))
    if fade > 0 and not still:
        end = max(0, frames / fps - fade)
        vf += [f"fade=t=in:st=0:d={fade}", f"fade=t=out:st={end:.4f}:d={fade}"]
    vf += ["setsar=1", "format=yuv420p"]

    cmd = ["ffmpeg", "-v", "error", "-y", "-filter_threads", threads, *inp, "-an"]
    if still:
        vf.insert(len(vf) - 2, f"select='eq(n,{frames // 2})'")
        return cmd + ["-vf", ",".join(vf), "-frames:v", 1, "-fps_mode", "passthrough", out]
    return cmd + ["-vf", ",".join(vf), "-frames:v", frames, "-r", fps, "-c:v", "libx264",
                  "-preset", prof["preset"], "-crf", prof["crf"], "-threads", threads,
                  "-video_track_timescale", 90000, out]


def render_scene(scene, size, prof, font, cache, threads, still):
    key = hashlib.sha256(json.dumps(
        [VERSION, scene, size, prof, font if scene.get("text") else None,
         file_hash(scene["src"]) if scene.get("src") else None, still],
        sort_keys=True).encode()).hexdigest()[:24]
    ext = ".png" if still else ".mp4"
    out = cache / (key + ext)
    if out.exists():
        return out, True
    with tempfile.TemporaryDirectory(dir=cache) as tmp:
        part = Path(tmp) / ("out" + ext)
        run(scene_command(scene, size, prof, font, tmp, threads, part, still), cwd=tmp)
        if not part.exists():
            raise RuntimeError("FFmpeg не создал кадр")
        os.replace(part, out)  # в кэш попадают только целые файлы
    return out, False


def speak(text, voice, rate, cache):
    """Озвучка фразы голосом RHVoice: офлайн, без ключа."""
    key = hashlib.sha256(json.dumps([VERSION, "say", text, voice, rate]).encode()).hexdigest()[:24]
    out = cache / (key + ".wav")
    if not out.exists():
        if not shutil.which("RHVoice-test"):
            raise RuntimeError("Нет RHVoice. Установите: apt-get install -y rhvoice rhvoice-russian")
        with tempfile.TemporaryDirectory(dir=cache) as tmp:
            part, src = Path(tmp) / "say.wav", Path(tmp) / "say.txt"
            src.write_text(text + "\n", encoding="utf-8")
            run(["RHVoice-test", "-p", voice, "-r", rate, "-i", src, "-o", part])
            if not part.exists() or duration_of(part) < 0.05:
                raise RuntimeError(f"Голос {voice} не озвучил текст")
            os.replace(part, out)
    return out


def mix_audio(voices, lengths, music, cache):
    """Ставит каждую фразу в начало своей сцены и приглушает музыку под речью."""
    key = hashlib.sha256(json.dumps([VERSION, [v and v.name for v in voices], lengths,
                                     music and file_hash(music)]).encode()).hexdigest()[:24]
    out = cache / (key + ".wav")
    if out.exists():
        return out
    inputs, graph = [], []
    fmt = "aresample=48000,aformat=sample_fmts=fltp:channel_layouts=stereo"
    for i, (v, length) in enumerate(zip(voices, lengths)):
        if v:
            inputs += ["-i", v]
            graph.append(f"[{i}:a]highpass=f=80,{fmt},adelay=150:all=1,apad,atrim=0:{length:.4f}[s{i}]")
        else:
            inputs += ["-f", "lavfi", "-t", f"{length:.4f}", "-i", "anullsrc=r=48000:cl=stereo"]
            graph.append(f"[{i}:a]{fmt}[s{i}]")
    n = len(voices)
    graph.append(f"{''.join(f'[s{i}]' for i in range(n))}concat=n={n}:v=0:a=1[voice]")
    last = "voice"
    if music:
        inputs += ["-stream_loop", -1, "-i", music]
        graph += [f"[{n}:a]{fmt},volume=0.35[music]", "[voice]asplit[v1][v2]",
                  "[music][v2]sidechaincompress=threshold=0.03:ratio=8:attack=20:release=400[duck]",
                  "[v1][duck]amix=inputs=2:duration=first:normalize=0[mix]"]
        last = "mix"
    graph.append(f"[{last}]loudnorm=I=-14:TP=-1.5:LRA=11,aresample=48000[out]")
    with tempfile.TemporaryDirectory(dir=cache) as tmp:
        part = Path(tmp) / "mix.wav"
        run(["ffmpeg", "-v", "error", "-y", *inputs, "-filter_complex", ";".join(graph),
             "-map", "[out]", "-t", f"{sum(lengths):.4f}", part])
        os.replace(part, out)
    return out


def encode_audio(audio, total, cache):
    """AAC готовится параллельно со сценами и берётся из кэша, если не менялся."""
    if not audio:
        return None
    key = hashlib.sha256(f"{VERSION}:{file_hash(audio)}:{total:.4f}".encode()).hexdigest()[:24]
    out = cache / (key + ".m4a")
    if not out.exists():
        with tempfile.TemporaryDirectory(dir=cache) as tmp:
            part = Path(tmp) / "audio.m4a"
            run(["ffmpeg", "-v", "error", "-y", "-i", audio, "-vn", "-af", "apad",
                 "-c:a", "aac", "-b:a", "192k", "-t", f"{total:.4f}", part])
            os.replace(part, out)
    diff = duration_of(audio) - total
    if abs(diff) > 0.3:
        print(f"ВНИМАНИЕ: звук {'длиннее' if diff > 0 else 'короче'} видео на {abs(diff):.1f} с")
    return out


def join(clips, audio, out, cache):
    with tempfile.TemporaryDirectory(dir=cache) as tmp:
        listing = Path(tmp) / "list.txt"
        listing.write_text("".join(f"file '../{c.name}'\n" for c in clips))
        cmd = ["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", 0, "-i", listing]
        if audio:
            cmd += ["-i", audio, "-map", "0:v", "-map", "1:a"]
        part = Path(tmp) / "out.mp4"
        run(cmd + ["-c", "copy", "-movflags", "+faststart", part])
        os.replace(part, out)


def main():
    ap = argparse.ArgumentParser(description="Быстрая сборка видео из сцен")
    ap.add_argument("mode", choices=["check", "draft", "final"])
    ap.add_argument("project")
    ap.add_argument("-o", "--out", help="куда сохранить результат")
    ap.add_argument("-j", "--jobs", type=int, default=0, help="число процессов (по умолчанию все ядра)")
    args = ap.parse_args()

    t0 = time.time()
    project = load(args.project)
    base = Path(args.project).resolve().parent
    cache = base / ".video-cache"
    cache.mkdir(exist_ok=True)
    still = args.mode == "check"
    prof = PROFILES["draft" if still else args.mode]
    size = frame_size(project.get("format", "9:16"), prof["short"])
    scenes = project["scenes"]
    font = project.get("font")
    font = str((base / font).resolve()) if font else run(
        ["fc-match", "-f", "%{file}", "sans:bold:lang=ru"])

    cores = len(os.sched_getaffinity(0)) if hasattr(os, "sched_getaffinity") else os.cpu_count() or 1
    jobs = max(1, min(args.jobs or cores, len(scenes)))
    threads = max(1, cores // jobs)

    def work(item):
        i, scene = item
        try:
            return render_scene(scene, size, prof, font, cache, threads, still)
        except Exception as e:
            return RuntimeError(f"Сцена {i}: {e}")

    # Одинаковые сцены безопасны: каждая пишет во временную папку, затем os.replace.
    voice, rate = project.get("voice", "Anna"), project.get("voice_rate", 100)
    with ThreadPoolExecutor(jobs) as pool:
        voices = list(pool.map(
            lambda s: speak(s["say"], voice, rate, cache) if s.get("say") else None, scenes))
    # Длину сцены задаёт голос; say не влияет на картинку и поэтому не входит в её кэш.
    scenes = [{k: x for k, x in s.items() if k != "say"} for s in scenes]
    for s, v in zip(scenes, voices):
        if v:
            s["duration"] = round(max(float(s.get("duration", 0)), duration_of(v) + 0.5), 3)
    lengths = [max(1, round(float(s["duration"]) * prof["fps"])) / prof["fps"] for s in scenes]
    total = sum(lengths)

    def make_audio():
        track = project.get("audio")
        if any(voices) or project.get("music"):
            track = mix_audio(voices, lengths, project.get("music"), cache)
        return encode_audio(track, total, cache)

    with ThreadPoolExecutor(jobs + 1) as pool:
        sound = None if still else pool.submit(make_audio)
        results = list(pool.map(work, enumerate(scenes, 1)))
    errors = [r for r in results if isinstance(r, Exception)]
    if errors:
        sys.exit("\n".join(map(str, errors)))
    clips = [r[0] for r in results]
    cached = sum(r[1] for r in results)

    if still:
        out = Path(args.out or base / "check.png").resolve()
        cols = min(4, len(clips))
        rows = -(-len(clips) // cols)
        inputs = [a for c in clips for a in ("-i", c)]
        n = len(clips)
        graph = (f"{''.join(f'[{i}:v]' for i in range(n))}concat=n={n}:v=1:a=0,"
                 f"scale=360:-2,tile={cols}x{rows}:padding=8")
        run(["ffmpeg", "-v", "error", "-y", *inputs, "-filter_complex", graph, "-frames:v", 1, out])
        info = f"{n} кадров"
    else:
        out = Path(args.out or base / f"{args.mode}.mp4").resolve()
        join(clips, sound.result(), out, cache)
        info = f"{total:.1f} с видео"
    print(f"{out}\n{info}, {size[0]}x{size[1]}, сцен из кэша {cached}/{len(clips)}, "
          f"время {time.time() - t0:.1f} с")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, OSError) as e:
        sys.exit(f"Ошибка: {e}")
