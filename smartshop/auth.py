"""Вход в программу. При первом запуске создаётся администратор. Пять неверных попыток: пауза 30 секунд."""
import time
from PySide6.QtCore import QTimer
from PySide6.QtWidgets import QDialog, QFormLayout, QLabel, QLineEdit, QPushButton, QVBoxLayout


class LoginDialog(QDialog):
    def __init__(self, db):
        super().__init__()
        self.db = db
        self.user = None
        self.fails = 0
        self.first = not db.has_users()
        self.setWindowTitle("Smart Shop CCTV Pro: вход")
        self.setMinimumWidth(380)
        lay = QVBoxLayout(self)
        t = QLabel("Создайте администратора" if self.first else "Вход")
        t.setObjectName("h1")
        lay.addWidget(t)
        form = QFormLayout()
        self.name = QLineEdit("admin")
        self.pw = QLineEdit()
        self.pw.setEchoMode(QLineEdit.Password)
        form.addRow("Имя", self.name)
        form.addRow("Пароль", self.pw)
        self.pw2 = None
        if self.first:
            self.pw2 = QLineEdit()
            self.pw2.setEchoMode(QLineEdit.Password)
            form.addRow("Повторите пароль", self.pw2)
        lay.addLayout(form)
        self.err = QLabel("")
        self.err.setStyleSheet("color:#F85149")
        lay.addWidget(self.err)
        self.btn = QPushButton("Создать и войти" if self.first else "Войти")
        self.btn.setObjectName("primary")
        self.btn.clicked.connect(self.go)
        self.pw.returnPressed.connect(self.go)
        lay.addWidget(self.btn)
        self.until = 0
        self.tick = QTimer(self)
        self.tick.timeout.connect(self.countdown)

    def countdown(self):
        left = int(self.until - time.time())
        if left <= 0:
            self.tick.stop()
            self.btn.setEnabled(True)
            self.err.setText("")
            self.fails = 0
        else:
            self.err.setText(f"Слишком много попыток. Подождите {left} сек.")

    def go(self):
        n, p = self.name.text().strip(), self.pw.text()
        if self.first:
            if not n:
                self.err.setText("Введите имя")
                return
            if len(p) < 8:
                self.err.setText("Пароль: не меньше 8 символов")
                return
            if p != self.pw2.text():
                self.err.setText("Пароли не совпадают")
                return
            self.db.create_user(n, p, "admin")
            self.user = self.db.check_user(n, p)
            self.db.log("login", f"Создан администратор {n}, вход выполнен")
            self.accept()
            return
        u = self.db.check_user(n, p)
        if u:
            self.user = u
            self.db.log("login", f"Вход: {n}")
            self.accept()
            return
        self.fails += 1
        self.db.log("login", f"Неверный пароль для «{n}»", level="warn")
        self.pw.clear()
        if self.fails >= 5:
            self.until = time.time() + 30
            self.btn.setEnabled(False)
            self.tick.start(500)
            self.countdown()
        else:
            self.err.setText(f"Неверное имя или пароль (попытка {self.fails} из 5)")
