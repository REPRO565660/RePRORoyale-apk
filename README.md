# Счётчик Pro для ПК

Считает людей, коробки и мешки по видео с IP-камер. Автор: REPRO5656.
Установщик `SchetchikPro-Setup.exe` собирает GitHub Actions, готовый файл лежит в Releases.

Запуск из кода: `pip install -r requirements.txt`, затем `python src/main.py`.
Модель людей кладётся в `assets/efficientdet_lite0.tflite` (адрес в `.github/workflows/build.yml`).
