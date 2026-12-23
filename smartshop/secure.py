"""Шифрование паролей камер.

Windows: DPAPI (CryptProtectData). Расшифровать может только тот же пользователь Windows на этом же компьютере.
Другие системы (для разработки): Fernet, ключ лежит в папке данных (файл secret.key).
В базе пароль хранится как "dpapi1:..." или "fernet1:...". Старые пароли открытым текстом
шифруются при первом запуске (миграция).
"""
import base64, ctypes, os, sys

IS_WIN = sys.platform == "win32"


class _Blob(ctypes.Structure):
    _fields_ = [("cbData", ctypes.c_uint32), ("pbData", ctypes.POINTER(ctypes.c_char))]


def _dpapi(data, protect):
    fn = ctypes.windll.crypt32.CryptProtectData if protect else ctypes.windll.crypt32.CryptUnprotectData
    buf = ctypes.create_string_buffer(data, len(data))
    inp = _Blob(len(data), ctypes.cast(buf, ctypes.POINTER(ctypes.c_char)))
    out = _Blob()
    if not fn(ctypes.byref(inp), None, None, None, None, 0, ctypes.byref(out)):
        raise OSError("DPAPI error")
    try:
        return ctypes.string_at(out.pbData, out.cbData)
    finally:
        ctypes.windll.kernel32.LocalFree(out.pbData)


def _fernet(data_dir):
    from cryptography.fernet import Fernet
    p = os.path.join(data_dir, "secret.key")
    if not os.path.exists(p):
        with open(p, "wb") as f:
            f.write(Fernet.generate_key())
        try:
            os.chmod(p, 0o600)
        except OSError:
            pass
    return Fernet(open(p, "rb").read())


def encrypt(text, data_dir):
    if not text or text.startswith(("dpapi1:", "fernet1:")):
        return text
    raw = text.encode()
    if IS_WIN:
        return "dpapi1:" + base64.b64encode(_dpapi(raw, True)).decode()
    return "fernet1:" + _fernet(data_dir).encrypt(raw).decode()


def decrypt(text, data_dir):
    if not text:
        return text
    try:
        if text.startswith("dpapi1:"):
            return _dpapi(base64.b64decode(text[7:]), False).decode()
        if text.startswith("fernet1:"):
            return _fernet(data_dir).decrypt(text[8:].encode()).decode()
    except Exception:
        return ""  # ключ другой: пароль не открыть, нужно ввести заново
    return text  # старая запись открытым текстом
