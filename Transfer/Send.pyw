"""Send a validated list to the one authorized Android device, only on request."""
import os
from pathlib import Path
import subprocess
import tempfile
import tkinter as tk
from tkinter import filedialog, messagebox

REMOTE = "/sdcard/Download/Muzzikons-Retro-VK.tsv"
ADB = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/platform-tools/adb.exe"

def adb(*args):
    result = subprocess.run([str(ADB), *args], capture_output=True, timeout=35,
                            creationflags=subprocess.CREATE_NO_WINDOW)
    if result.returncode:
        raise RuntimeError("Не удалось выполнить передачу. Проверьте USB и разрешение отладки.")
    return result.stdout

def validate(data):
    if len(data) > 2097152:
        raise ValueError("Файл больше 2 МБ.")
    lines = data.decode("utf-8-sig").splitlines()
    if not 2 <= len(lines) <= 20001 or lines[0] != "Artist\tTitle":
        raise ValueError("Выберите TSV, созданный расширением или страницей переноса.")
    for i, line in enumerate(lines[1:], 2):
        if len(line)>1024 or line.count("\t") != 1 or "://" in line or not all(x.strip() for x in line.split("\t")):
            raise ValueError(f"Проверьте строку {i}.")
    return lines[1:]

def send(path, confirm):
    data = path.read_bytes()
    rows = validate(data)
    devices = [line.split()[0] for line in adb("devices").decode().splitlines() if line.endswith("\tdevice")]
    if len(devices) != 1:
        raise ValueError("Подключите один телефон по USB и разрешите отладку.")
    device = devices[0]
    def remote(*args):
        return adb("-s",device,*args)
    def exists():
        return remote("shell",f"if [ -e {REMOTE} ]; then echo yes; fi").strip() == b"yes"
    def read():
        return remote("exec-out","cat",REMOTE)
    original = read() if exists() else None
    if original is not None:
        validate(original)
        if original == data:
            return "На телефоне уже этот список."
    detail = (f"Заменить прежний список из {len(validate(original))} строк?" if original else "Создать список в «Загрузках»?")
    if not confirm(f"{detail}\n\n{len(rows)} треков · {REMOTE.split('/')[-1]}\n\n" +
                   "\n".join(r.replace("\t"," — ")[:80] for r in rows[:3])):
        return None
    with tempfile.TemporaryDirectory() as folder:
        def write(blob):
            source = Path(folder)/"transfer.tsv"
            source.write_bytes(blob)
            # Keep the document identity so Android's existing read grant still works.
            with source.open("rb") as src:
                result = subprocess.run([str(ADB),"-s",device,"shell","-T",f"cat > {REMOTE}"],
                                        stdin=src,capture_output=True,timeout=35,
                                        creationflags=subprocess.CREATE_NO_WINDOW)
            if result.returncode or read()!=blob:
                raise RuntimeError("Данные после передачи отличаются.")
        if (read() if exists() else None) != original:
            raise RuntimeError("Список изменился на телефоне. Повторите передачу.")
        if original:
            backup = Path(os.environ["LOCALAPPDATA"])/"RetroPersonal"/"previous.tsv"
            backup.parent.mkdir(parents=True,exist_ok=True)
            backup.write_bytes(original)
        try:
            write(data)
        except Exception:
            if original:
                write(original)
            raise
    remote("shell", "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://"+REMOTE)
    return "Передано треков · "+str(len(rows))+"\nВ плеере откройте «Поиск» → «ВК» и обновите список из файла. При первом запуске выберите Muzzikons-Retro-VK.tsv из «Загрузок»."

if __name__=="__main__":
    root=tk.Tk()
    root.withdraw()
    title="Muzzikon’s Retro · USB"
    try:
        path=filedialog.askopenfilename(title=title,initialdir=Path.home()/"Downloads",filetypes=[("TSV","*.tsv")])
        if path:
            result=send(Path(path),lambda text:messagebox.askyesno(title,text))
            if result:messagebox.showinfo(title,result)
    except Exception as error:
        messagebox.showerror(title,str(error))
    finally:
        root.destroy()
