# Быстрая сборка видео

`fastvideo.py` собирает ролик из картинок, видео и цветных фонов через FFmpeg. Сцены рендерятся параллельно и сохраняются в кэш, поэтому после правки пересобирается только изменённое.

```bash
python3 tools/video/fastvideo.py check project.json   # check.png: по кадру на сцену
python3 tools/video/fastvideo.py draft project.json   # draft.mp4: 540p, 12 fps
python3 tools/video/fastvideo.py final project.json   # final.mp4: 1080p, 30 fps
```

Нужны Python 3.9+ и FFmpeg. Для озвучки `say`: `apt-get install -y rhvoice rhvoice-russian` (бесплатно, офлайн, без ключа).

## project.json

```json
{
  "format": "9:16",
  "voice": "Anna",
  "music": "music.mp3",
  "scenes": [
    {"src": "1.png", "motion": "zoom-in", "text": "Привет!", "say": "Привет! Это новая игра."},
    {"src": "game.mp4", "start": 3, "duration": 5, "text": "Геймплей"},
    {"color": "#203050", "duration": 2, "text": "Скачайте", "text_position": "center", "fade": 0.3}
  ]
}
```

| Поле | Значение |
|---|---|
| `format` | `9:16`, `16:9` или `1:1` |
| `font` | путь к файлу шрифта, необязательно |
| `audio` | готовая звуковая дорожка, вместо `say` и `music` |
| `voice`, `voice_rate` | голос RHVoice и скорость в процентах |
| `music` | фоновая музыка, повторяется и стихает под речью |
| `src` / `color` | картинка или видео / цвет фона |
| `duration` | секунды; с `say` можно не указывать, длину задаст голос |
| `start` | с какой секунды брать видео |
| `motion` | для картинок: `zoom-in`, `zoom-out`, `none` |
| `text`, `text_position` | титр и место: `top`, `center`, `bottom` или доля высоты кадра, например `0.3` |
| `text_size` | размер титра, `1` - обычный, `1.6` - для названия |
| `fade` | плавное появление и исчезновение, секунды |

Пути считаются от папки с `project.json`. Звук из видеофайлов не берётся.

Голоса `Anna`, `Elena`, `Irina`, `Aleksandr` распространяются по LGPL. У части остальных русских голосов (например, `Arina`, `Mikhail`, `Pavel`, `Tatiana`) лицензия запрещает коммерческое использование.
