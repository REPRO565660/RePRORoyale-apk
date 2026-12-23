# Модели, анимации, текстуры и звуки игры

Всё в `Assets/_Project/Resources/Art` создано этими скриптами: бойцы, оружие, деревья, камни, картинки, звуки, иконки. Готовые файлы уже лежат в репозитории, для сборки APK скрипты не нужны.

## Как пересобрать

```bash
cd tools/art
python3 -m venv .venv && .venv/bin/pip install bpy pillow scipy numpy
npm pack ara3d-data@1.4.0 && mkdir -p data && tar xzf ara3d-data-1.4.0.tgz -C data   # тело человека, CC0

.venv/bin/python bake.py 1024      # боец: модель, снаряжение, три расцветки → out/
.venv/bin/python bakew.py          # оружие и предметы → out/
.venv/bin/python tex.py grass dirt plaster brick concrete planks metal bark rock canvas window door leaf pine blades sprites
.venv/bin/python snd.py            # звуки → out/
.venv/bin/python music.py ../../Assets/_Project/Resources/Art/Audio   # тихая музыка меню и матча (нужен ffmpeg; лишние .wav удалить)
.venv/bin/python export.py         # упаковка в Resources/Art
.venv/bin/python icons.py          # иконки кнопок
.venv/bin/python menu.py ШРИФТЫ    # иконка приложения и главный экран из src/cover.jpg (ещё нужен opencv-python-headless)
```

| Файл | Что внутри |
| --- | --- |
| `model.py`, `mats.py`, `mh.py`, `bl.py` | тело, форма, бронежилет, шлем, материалы |
| `anim.py` | стойки, шаг, бег, присед, прицеливание, перезарядка, падение |
| `weapons.py` | автомат, пистолет, дробовик, винтовка, аптечка, патроны |
| `props.py` | деревья, кусты, трава, камни, мешки с песком |
| `export.py` | формат `.bytes`, который читает `Scripts/Art/ArtLib.cs` |

## Лицензии

Шрифты логотипа и кнопок меню — Russo One и Oswald (SIL OFL 1.1), в игру вошли только готовые картинки.

Форма тела, лицо и базовая одежда — данные MakeHuman из пакета `ara3d-data` (CC0, можно использовать в коммерческих играх). Остальное сделано этими скриптами. Оружие вымышленное, без марок.
