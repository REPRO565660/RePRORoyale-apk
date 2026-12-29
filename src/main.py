import sys

from PySide6.QtCore import QLibraryInfo, QLockFile, QTranslator
from PySide6.QtWidgets import QApplication, QMessageBox

from schetchik.storage import data_dir
from schetchik.ui import MainWindow


def main():
    app = QApplication(sys.argv)
    app.setApplicationName("Счётчик Pro")
    app.setStyle("Fusion")
    app.setQuitOnLastWindowClosed(False)
    ru = QTranslator(app)
    if ru.load("qtbase_ru", QLibraryInfo.path(QLibraryInfo.TranslationsPath)): app.installTranslator(ru)
    folder = data_dir()
    lock = QLockFile(str(folder / "run.lock"))
    lock.setStaleLockTime(0)
    if not lock.tryLock(200):
        QMessageBox.information(None, "Счётчик Pro", "Программа уже запущена. Её значок находится у часов.")
        return 0
    w = MainWindow(folder)
    if "--hidden" not in sys.argv: w.show()
    return app.exec()


if __name__ == "__main__": sys.exit(main())
