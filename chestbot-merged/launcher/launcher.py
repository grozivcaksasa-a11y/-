"""
Sanya Client Launcher: свой запуск Minecraft 1.21.4 + Fabric + Fabric API + мод ChestBot.
Скачивает игру и Java сам, играет с ником (offline), показывает в Discord «Играет в Sanya Client».
Отдельная папка игры: %APPDATA%\\.sanya (обычный .minecraft не трогаем).
"""
import base64, hashlib, hmac, json, os, shutil, struct, subprocess, sys, threading, time, urllib.parse, urllib.request, uuid
import tkinter as tk
from tkinter import ttk, messagebox
import minecraft_launcher_lib as mll

MC_VERSION = "1.21.4"
APP_NAME = "Sanya Client"
DISCORD_APP_ID = "1581430819061375028"
BASE = os.environ.get("APPDATA") or os.path.expanduser("~")
GAME_DIR = os.path.join(BASE, ".sanya")
SETTINGS = os.path.join(GAME_DIR, "launcher_settings.json")
BG, FG, ACC = "#17141f", "#e8e4f0", "#9b6bff"


# ---------- Лицензионные ключи ----------
# Формат: SANYA-XXXX-XXXX-XXXX-XXXX (base32): 1 байт тип + 5 случайных + 6 байт HMAC.
# Типы: 0 = 10 минут, 1 = 7 дней, 2 = 30 дней. Срок начинается при первой активации.
LIC_SECRET = bytes.fromhex("5a1f0c9be37d42a8916c0d4e7b25f3a1c8e96d0b4a72f15e3d98c06b7a41e2f5")
LIC_TYPES = {0: ("10 минут", 600), 1: ("7 дней", 7 * 86400), 2: ("30 дней", 30 * 86400)}
LICENSE = os.path.join(GAME_DIR, "license.json")


def _mac(payload):
    return hmac.new(LIC_SECRET, payload, hashlib.sha256).digest()[:6]


def parse_key(key):
    """Возвращает (тип, id) или None, если ключ неверный."""
    k = key.strip().upper().replace("SANYA-", "").replace("-", "").replace(" ", "")
    try:
        raw = base64.b32decode(k + "=" * (-len(k) % 8))
    except Exception:
        return None
    if len(raw) != 12:
        return None
    payload, mac = raw[:6], raw[6:]
    if not hmac.compare_digest(_mac(payload), mac) or payload[0] not in LIC_TYPES:
        return None
    return payload[0], payload[1:].hex()


def load_license():
    try:
        with open(LICENSE, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return None


def license_left():
    """Секунд до конца лицензии (<=0 — нет/истекла)."""
    d = load_license()
    if not d:
        return 0
    now = time.time()
    if now < d.get("seen", 0) - 120:      # часы отмотали назад
        return 0
    d["seen"] = max(now, d.get("seen", 0))
    try:
        with open(LICENSE, "w", encoding="utf-8") as f:
            json.dump(d, f)
    except Exception:
        pass
    return int(d.get("expires", 0) - now)


def activate_key(key):
    """Возвращает (ok, сообщение)."""
    p = parse_key(key)
    if not p:
        return False, "Неверный ключ"
    typ, kid = p
    used = load_settings().get("used_keys", [])
    d = load_license()
    if kid in used or (d and d.get("id") == kid):
        return False, "Этот ключ уже использован"
    name, secs = LIC_TYPES[typ]
    now = time.time()
    left = license_left()
    exp = max(now, now + left) + secs      # новый ключ добавляется к остатку
    os.makedirs(GAME_DIR, exist_ok=True)
    with open(LICENSE, "w", encoding="utf-8") as f:
        json.dump({"id": kid, "expires": exp, "seen": now}, f)
    st = load_settings(); st["used_keys"] = used + [kid]; save_settings(st)
    return True, "Ключ активирован: " + name


def fmt_left(sec):
    if sec <= 0:
        return "нет активной лицензии"
    d, r = divmod(sec, 86400); h, r = divmod(r, 3600); m = r // 60
    return "осталось " + (f"{d} д " if d else "") + (f"{h} ч " if h or d else "") + f"{m} мин"


def resource_path(name):
    base = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
    return os.path.join(base, name)


def http_get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "sanya-launcher/1.0"})
    return urllib.request.urlopen(req, timeout=60)


def load_settings():
    try:
        with open(SETTINGS, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


def save_settings(d):
    os.makedirs(GAME_DIR, exist_ok=True)
    with open(SETTINGS, "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, indent=2)


def download_fabric_api(mods_dir, log):
    q = urllib.parse.urlencode({"game_versions": json.dumps([MC_VERSION]), "loaders": json.dumps(["fabric"])})
    versions = json.load(http_get(f"https://api.modrinth.com/v2/project/fabric-api/version?{q}"))
    if not versions:
        raise RuntimeError("Fabric API для 1.21.4 не найден на Modrinth")
    f = next((x for x in versions[0]["files"] if x.get("primary")), versions[0]["files"][0])
    target = os.path.join(mods_dir, f["filename"])
    for old in os.listdir(mods_dir):
        if old.lower().startswith("fabric-api") and old.endswith(".jar") and old != f["filename"]:
            os.remove(os.path.join(mods_dir, old))
    if os.path.exists(target):
        return
    log(f"Скачиваю {f['filename']}...")
    with http_get(f["url"]) as r, open(target, "wb") as out:
        shutil.copyfileobj(r, out)


def find_fabric_id():
    for v in mll.utils.get_installed_versions(GAME_DIR):
        if v["id"].startswith("fabric-loader-") and v["id"].endswith("-" + MC_VERSION):
            return v["id"]
    return None


def offline_uuid(name):
    return str(uuid.uuid3(uuid.NAMESPACE_OID, "OfflinePlayer:" + name))


# ---------- Discord Rich Presence (из лаунчера, пока работает игра) ----------

class Rpc(threading.Thread):
    def __init__(self, details, state):
        super().__init__(daemon=True)
        self.details, self.state = details, state
        self.stop_flag = False
        self.start_ts = int(time.time())

    def _open(self):
        if sys.platform != "win32":
            return None
        for i in range(10):
            try:
                return open(rf"\\.\pipe\discord-ipc-{i}", "r+b", buffering=0)
            except OSError:
                continue
        return None

    @staticmethod
    def _send(pipe, op, payload):
        data = json.dumps(payload).encode("utf-8")
        pipe.write(struct.pack("<II", op, len(data)) + data)

    @staticmethod
    def _recv(pipe):
        head = pipe.read(8)
        if len(head) < 8:
            return None
        _, n = struct.unpack("<II", head)
        return pipe.read(n)

    def run(self):
        while not self.stop_flag:
            pipe = self._open()
            if pipe is None:
                time.sleep(5)
                continue
            try:
                self._send(pipe, 0, {"v": 1, "client_id": DISCORD_APP_ID})
                self._recv(pipe)
                while not self.stop_flag:
                    self._send(pipe, 1, {
                        "cmd": "SET_ACTIVITY", "nonce": str(uuid.uuid4()),
                        "args": {"pid": os.getpid(), "activity": {
                            "details": self.details, "state": self.state,
                            "timestamps": {"start": self.start_ts},
                            "assets": {"large_image": "logo", "large_text": APP_NAME},
                        }},
                    })
                    self._recv(pipe)
                    for _ in range(15):
                        if self.stop_flag:
                            break
                        time.sleep(1)
            except Exception:
                time.sleep(5)
            finally:
                try:
                    pipe.close()
                except Exception:
                    pass


class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title(APP_NAME)
        self.geometry("460x420")
        self.resizable(False, False)
        self.configure(bg=BG)
        st = load_settings()

        style = ttk.Style(self)
        style.theme_use("clam")
        style.configure("TLabel", background=BG, foreground=FG)
        style.configure("TButton", background=ACC, foreground="white", padding=8, borderwidth=0)
        style.map("TButton", background=[("active", "#b48cff"), ("disabled", "#4a3a6a")])
        style.configure("Horizontal.TProgressbar", troughcolor="#2a2536", background=ACC)

        ttk.Label(self, text=APP_NAME, font=("Segoe UI", 20, "bold"), foreground=ACC).pack(pady=(14, 0))
        ttk.Label(self, text=f"Minecraft {MC_VERSION} • Fabric", foreground="#8f87a3").pack()

        row = tk.Frame(self, bg=BG); row.pack(pady=(14, 4))
        ttk.Label(row, text="Ник:").grid(row=0, column=0, padx=6)
        self.nick = tk.StringVar(value=st.get("nick", "Player"))
        tk.Entry(row, textvariable=self.nick, width=20, bg="#241f31", fg=FG, insertbackground=FG,
                 relief="flat").grid(row=0, column=1)
        ttk.Label(row, text="Память, ГБ:").grid(row=1, column=0, padx=6, pady=6)
        self.ram = tk.IntVar(value=st.get("ram", 4))
        tk.Spinbox(row, from_=2, to=16, textvariable=self.ram, width=5, bg="#241f31", fg=FG,
                   relief="flat").grid(row=1, column=1, sticky="w")

        krow = tk.Frame(self, bg=BG); krow.pack(pady=(4, 0))
        self.key = tk.StringVar()
        tk.Entry(krow, textvariable=self.key, width=26, bg="#241f31", fg=FG, insertbackground=FG,
                 relief="flat").grid(row=0, column=0, padx=6)
        ttk.Button(krow, text="Активировать", command=self.activate).grid(row=0, column=1)
        self.proc = None
        self.lic = tk.StringVar()
        ttk.Label(self, textvariable=self.lic, foreground="#8f87a3").pack(pady=(4, 0))
        self.refresh_lic()

        self.status = tk.StringVar(value="Готов")
        ttk.Label(self, textvariable=self.status, wraplength=420).pack(pady=(6, 4))
        self.bar = ttk.Progressbar(self, length=380, mode="determinate")
        self.bar.pack()
        self.btn = ttk.Button(self, text="Играть", command=self.go)
        self.btn.pack(pady=14)
        ttk.Label(self, text="В игре: G — старт/стоп бота, Right Shift — меню.", foreground="#8f87a3").pack()
        self.proc = None

    def refresh_lic(self):
        left = license_left()
        self.lic.set("Лицензия: " + fmt_left(left))
        if left <= 0 and self.proc and self.proc.poll() is None:
            try:
                self.proc.terminate()
                messagebox.showinfo("Лицензия", "Срок ключа истёк, игра закрыта.")
            except Exception:
                pass
        self.after(10000, self.refresh_lic)

    def activate(self):
        ok, msg = activate_key(self.key.get())
        (messagebox.showinfo if ok else messagebox.showerror)("Ключ", msg)
        if ok:
            self.key.set("")
        self.refresh_lic()

    def log(self, s):
        self.after(0, lambda: self.status.set(s))

    def go(self):
        if license_left() <= 0:
            messagebox.showerror("Лицензия", "Нужен действующий ключ. Введи ключ и нажми «Активировать».")
            return
        name = self.nick.get().strip()
        if not (3 <= len(name) <= 16) or not all(c.isalnum() or c == "_" for c in name):
            messagebox.showerror("Ник", "Ник: 3–16 символов, латиница, цифры и _")
            return
        st = load_settings(); st.update({"nick": name, "ram": int(self.ram.get())}); save_settings(st)
        self.btn.config(state="disabled")
        threading.Thread(target=self.work, args=(name, int(self.ram.get())), daemon=True).start()

    def work(self, name, ram):
        try:
            os.makedirs(GAME_DIR, exist_ok=True)
            mods = os.path.join(GAME_DIR, "mods")
            os.makedirs(mods, exist_ok=True)
            cb = {
                "setStatus": lambda s: self.log(s),
                "setMax": lambda m: self.after(0, lambda: self.bar.config(maximum=max(m, 1))),
                "setProgress": lambda v: self.after(0, lambda: self.bar.config(value=v)),
            }

            vid = find_fabric_id()
            if not vid:
                self.log("Ставлю Minecraft и Fabric (первый раз долго)...")
                mll.fabric.install_fabric(MC_VERSION, GAME_DIR, callback=cb)
                vid = find_fabric_id()
            if not vid:
                raise RuntimeError("Не удалось установить Fabric")

            # Java от Mojang (если её ещё нет)
            try:
                info = mll.runtime.get_version_runtime_information(vid, GAME_DIR)
                jname = info["name"] if info else "java-runtime-delta"
            except Exception:
                jname = "java-runtime-delta"
            try:
                if mll.runtime.get_executable_path(jname, GAME_DIR) is None:
                    self.log("Скачиваю Java...")
                    mll.runtime.install_jvm_runtime(jname, GAME_DIR, callback=cb)
            except Exception as e:
                self.log(f"Java от Mojang не поставилась ({e}), попробую системную")

            self.log("Fabric API...")
            download_fabric_api(mods, self.log)
            self.log("Мод Sanya Client...")
            shutil.copyfile(resource_path("chestbot.jar"), os.path.join(mods, "chestbot.jar"))

            options = {
                "username": name,
                "uuid": offline_uuid(name),
                "token": "0",
                "launcherName": APP_NAME,
                "launcherVersion": "1.0",
                "gameDirectory": GAME_DIR,
                "jvmArguments": [f"-Xmx{ram}G", f"-Xms{min(ram, 2)}G", "-Dchestbot.launcherRpc=1"],
            }
            cmd = mll.command.get_minecraft_command(vid, GAME_DIR, options)

            self.log("Запускаю игру...")
            flags = 0x08000000 if sys.platform == "win32" else 0   # без чёрного окна консоли
            logf = open(os.path.join(GAME_DIR, "launcher-latest.log"), "wb")
            self.proc = subprocess.Popen(cmd, cwd=GAME_DIR, stdout=logf, stderr=subprocess.STDOUT, creationflags=flags)

            rpc = Rpc(APP_NAME, f"Minecraft {MC_VERSION}")
            rpc.start()
            self.log("Игра запущена. Это окно можно свернуть (оно закроется само после выхода из игры).")
            code = self.proc.wait()
            rpc.stop_flag = True
            logf.close()
            if code != 0:
                self.log(f"Игра завершилась с кодом {code}. Лог: {os.path.join(GAME_DIR, 'launcher-latest.log')}")
                self.after(0, lambda: self.btn.config(state="normal"))
            else:
                self.after(0, self.destroy)
        except Exception as e:
            self.after(0, lambda: messagebox.showerror("Ошибка", str(e)))
            self.log("Ошибка: " + str(e))
            self.after(0, lambda: self.btn.config(state="normal"))


if __name__ == "__main__":
    App().mainloop()
