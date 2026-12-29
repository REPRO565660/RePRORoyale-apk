import sys
from pathlib import Path
sys.path.insert(0, "src")
from PySide6.QtWidgets import QApplication
a = QApplication([])
from schetchik.ui import icon
Path("build").mkdir(exist_ok=True)
assert icon().pixmap(256, 256).save("build/app.ico")
