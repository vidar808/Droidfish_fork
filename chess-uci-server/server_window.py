"""A window to manage the server: "chess.py window".

It shows whether phones can connect, the pairing QR code, the results of
"doctor" with a button for each problem that can be fixed, who may connect,
and the engines. Everything is done by the commands of chess.py, run in the
background with --json, so the window and the command line always agree.
"""

import json
import os
import queue
import re
import shutil
import subprocess
import sys
import threading
import time
import tkinter as tk
import webbrowser
from tkinter import filedialog, messagebox, ttk

import chess
import server_setup
from server_setup import FAIL, INFO, IS_WINDOWS, OK, WARN

TITLE = "Chess Server"
ICON = os.path.join(os.path.dirname(os.path.abspath(__file__)), "window_icon.png")
NO_CONSOLE = getattr(subprocess, "CREATE_NO_WINDOW", 0)
POLL_SECONDS = 2
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
RUN_NAME = "ChessUciServer"

GREEN, GREEN_LIGHT, GOLD = "#1e5b4f", "#2b7563", "#d3a544"
PAGE, CARD, LINE = "#f3f1ea", "#ffffff", "#dedacf"
TEXT, MUTED = "#22302b", "#5d6964"
COLORS = {OK: "#2c8a57", WARN: "#b8790f", FAIL: "#c0392b", INFO: "#7b8782"}
SYMBOLS = {OK: "\u2714", WARN: "!", FAIL: "\u2716", INFO: "i"}

ACCESS_HINTS = {
    "lan": "Nothing is opened to the internet. Right for nearly everyone.",
    "tailscale": "For networks shared with people who should not use the server.",
    "open": "Anyone can reach the port, but needs the token from the QR code. "
            "Tailscale is safer and simpler.",
    "relay": "You run relay_server.py on a server with a public address.",
}


# ---------------------------------------------------------------------------
# Running commands
# ---------------------------------------------------------------------------


def run_command(arguments, progress=lambda line: None):
    """Run a command of chess.py and return its JSON result."""
    process = subprocess.Popen(
        [server_setup.python_program(), os.path.abspath(chess.program_path()),
         *arguments, "--json"],
        stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        encoding="utf-8", errors="replace", creationflags=NO_CONSOLE,
        env=dict(os.environ, PYTHONIOENCODING="utf-8", PYTHONUNBUFFERED="1"))
    lines = []
    with process:
        for line in process.stderr:
            if line.strip():
                lines.append(line.strip())
                progress(line.strip())
        output = process.stdout.read()
    try:
        return json.loads(output)
    except ValueError:
        return {"ok": False, "error": "\n".join(lines[-5:]) or "The command gave no result"}


def run_program(program, progress=lambda line: None):
    """Run a fix that is not a command of chess.py."""
    try:
        process = subprocess.Popen(
            program, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, encoding="utf-8", errors="replace",
            creationflags=NO_CONSOLE)
    except OSError as e:
        return {"ok": False, "error": f"{program[0]} cannot be started: {e}"}
    lines = []
    with process:
        for line in process.stdout:
            login = re.search(r"https://login\.tailscale\.com/\S+", line)
            if login:
                webbrowser.open(login.group(0))
                progress("Sign in to Tailscale in the browser...")
            elif line.strip():
                lines.append(line.strip())
    if process.returncode == 0:
        return {"ok": True}
    return {"ok": False, "error": "\n".join(lines[-5:]) or "This did not work"}


def perform(commands, program=None, progress=lambda line: None, command=run_command):
    """Do what a button stands for, then find out how things are.

    Returns (status, code, error): the result of up or doctor, the text of
    the QR code if phones can connect, and what went wrong.
    """
    result, error = None, ""
    if program:
        error = run_program(program, progress).get("error", "")
    for arguments in commands:
        if error:
            break
        result = command(arguments, progress)
        error = result.get("error", "")
    if error or not result or "checks" not in result:
        result = command(["doctor"], progress)
    code = ""
    if result.get("ok"):
        progress("Preparing the QR code...")
        code = command(["pair", "--code"], progress).get("code", "")
    return result, code, error


# ---------------------------------------------------------------------------
# What to say
# ---------------------------------------------------------------------------


def summarize(status):
    """(level, headline, explanation) for the result of up or doctor."""
    if status.get("error"):
        return FAIL, "Something is wrong with the settings", status["error"]
    if not status["running"]:
        return INFO, "The server is stopped", "Phones cannot connect until you start it."
    problems = {level: [c for c in status["checks"] if c["status"] == level
                        and c["name"] != "Last client"] for level in (FAIL, WARN)}
    if not status["ok"]:
        first = (problems[FAIL] + problems[WARN] + [None])[0]
        return FAIL, "Phones cannot connect yet", (
            f"{first['name']}: {first['message']}" if first else "No route works.")
    if problems[WARN]:
        first = problems[WARN][0]
        return WARN, "Running, with something to check", f"{first['name']}: {first['message']}"
    access = next((c["message"] for c in status["checks"] if c["name"] == "Access"), "")
    return OK, "Ready for your phone", access


def client_text(event):
    """(level, text) about the last device that tried to connect."""
    if not event:
        return INFO, "No device has connected yet."
    ago = int(time.time() - event.get("time", 0))
    when = ("just now" if ago < 60 else f"{ago // 60} min ago" if ago < 3600 else
            f"{ago // 3600} h ago" if ago < 86400 else f"{ago // 86400} days ago")
    return (OK if event.get("result") == "connected" else WARN,
            f"{server_setup.describe_client(event)} ({when})")


def short_code_text(result):
    """(works, what to tell the user) for the result of asking for a code."""
    code = result.get("short_code")
    if not code:
        return False, result.get("error") or (
            "This server cannot pair by a code: that needs encryption and an access token. "
            "Choose who can connect on the tab Who can connect, or use the QR code.")
    half = len(code) // 2
    text = (f"Code:   {code[:half]} {code[half:]}\n\n"
            "In Pawncraft, open Manage Chess Engines > Configure Network Server > New Server > "
            "Enter Code and type it.\n\n"
            f"The code works once, for {result.get('short_code_seconds', 600) // 60} minutes.")
    if result.get("addresses"):
        text += ("\n\nIf the app does not find this computer, also enter its address: "
                 + " or ".join(result["addresses"]))
    return True, text


def can_run(action):
    """False if the fix needs a terminal, as sudo does for its password."""
    return bool(action) and (action.get("program") or [""])[0] != "sudo"


# ---------------------------------------------------------------------------
# Windows
# ---------------------------------------------------------------------------


def autostart_command():
    python = server_setup.python_program()
    without_console = os.path.join(os.path.dirname(python), "pythonw.exe")
    return subprocess.list2cmdline(
        [without_console if os.path.exists(without_console) else python,
         os.path.abspath(chess.program_path()), "window", "--start-only"])


def autostart_enabled():
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
            return winreg.QueryValueEx(key, RUN_NAME)[0] == autostart_command()
    except OSError:
        return False


def set_autostart(enabled):
    """Start the server when this user signs in. Needs no administrator."""
    import winreg
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
        if enabled:
            winreg.SetValueEx(key, RUN_NAME, 0, winreg.REG_SZ, autostart_command())
        else:
            try:
                winreg.DeleteValue(key, RUN_NAME)
            except FileNotFoundError:
                pass


def open_path(path):
    if IS_WINDOWS:
        os.startfile(path)
    else:
        subprocess.Popen(["open" if sys.platform == "darwin" else "xdg-open", path])


# ---------------------------------------------------------------------------
# The window
# ---------------------------------------------------------------------------


class ScrolledFrame(ttk.Frame):
    """Put widgets into .inner; a scroll bar appears when they do not fit."""

    def __init__(self, parent):
        super().__init__(parent, style="Card.TFrame")
        self.canvas = tk.Canvas(self, background=CARD, highlightthickness=0, width=10, height=10)
        self.bar = ttk.Scrollbar(self, command=self.canvas.yview)
        self.canvas.configure(yscrollcommand=self.scrolled)
        self.canvas.pack(side="left", fill="both", expand=True)
        self.inner = ttk.Frame(self.canvas, style="Card.TFrame")
        item = self.canvas.create_window(0, 0, window=self.inner, anchor="nw")
        self.inner.bind("<Configure>", lambda e: self.canvas.configure(
            scrollregion=(0, 0, e.width, e.height)))
        self.canvas.bind("<Configure>", lambda e: self.canvas.itemconfigure(item, width=e.width))
        self.canvas.bind("<Enter>", lambda e: self.canvas.bind_all("<MouseWheel>", self.wheel))
        self.canvas.bind("<Leave>", lambda e: self.canvas.unbind_all("<MouseWheel>"))

    def scrolled(self, first, last):
        self.bar.set(first, last)
        if float(first) <= 0 and float(last) >= 1:
            self.bar.pack_forget()
        else:
            self.bar.pack(side="right", fill="y", before=self.canvas)

    def wheel(self, event):
        if self.bar.winfo_ismapped():
            self.canvas.yview_scroll(-1 if event.delta > 0 else 1, "units")


class ServerWindow:
    def __init__(self, root, command=run_command):
        self.root, self.command = root, command
        self.scale = max(1.0, root.winfo_fpixels("1i") / 96)
        self.messages = queue.Queue()       # Functions to call in the window's thread
        self.busy = False
        self.status = None
        self.seen = None                    # What the last poll found
        self.closed = threading.Event()
        self.buttons = []                   # Disabled while a command runs

        root.title(TITLE)
        root.configure(background=PAGE)
        root.minsize(self.px(840), self.px(670))
        root.geometry(f"{self.px(960)}x{self.px(700)}")
        self.icon = tk.PhotoImage(file=ICON)
        root.iconphoto(True, self.icon)
        self.make_styles()
        self.make_header()
        self.body = ttk.Frame(root, style="Page.TFrame", padding=self.px(16))
        self.body.pack(fill="both", expand=True)
        self.make_welcome()
        self.make_main()
        root.protocol("WM_DELETE_WINDOW", self.close)
        root.after(50, self.take_messages)
        self.poller = threading.Thread(target=self.poll, daemon=True)
        self.poller.start()

        if os.path.exists("config.json"):
            self.show_main()
            self.start_work([["doctor"]], "Testing the server...")
        else:
            self.show_welcome()

    def px(self, size):
        return round(size * self.scale)

    # --- Appearance ---

    def make_styles(self):
        family = "Segoe UI" if IS_WINDOWS else "TkDefaultFont"
        if not IS_WINDOWS:
            from tkinter import font
            family = font.nametofont("TkDefaultFont").actual("family")
        self.font, self.small = (family, 10), (family, 9)
        self.bold, self.title = (family, 10, "bold"), (family, 13, "bold")
        self.headline = (family, 16, "bold")
        style = ttk.Style(self.root)
        style.theme_use("clam")             # Looks the same everywhere and takes colors
        style.configure(".", background=PAGE, foreground=TEXT, font=self.font)
        style.configure("Page.TFrame", background=PAGE)
        style.configure("Card.TFrame", background=CARD)
        style.configure("Card.TLabel", background=CARD)
        style.configure("Title.TLabel", background=CARD, font=self.title)
        style.configure("Bold.TLabel", background=CARD, font=self.bold)
        style.configure("Muted.TLabel", background=CARD, foreground=MUTED, font=self.small)
        for name, color, hover, text in (("Main.TButton", GOLD, "#e0b65c", "#2a2110"),
                                         ("Green.TButton", GREEN, GREEN_LIGHT, "#ffffff"),
                                         ("TButton", "#ece8dd", "#e1dccd", TEXT)):
            style.configure(name, background=color, foreground=text, borderwidth=0, relief="flat",
                            focuscolor=text, padding=(self.px(14), self.px(6)),
                            font=self.font if name == "TButton" else self.bold)
            style.map(name, background=[("disabled", "#d9d6cc"), ("active", hover)],
                      foreground=[("disabled", "#8d918c")])
        style.configure("TNotebook", background=PAGE, borderwidth=0, tabmargins=0)
        style.configure("TNotebook.Tab", background="#e6e2d6", foreground=MUTED, borderwidth=0,
                        padding=(self.px(16), self.px(8)), font=self.font)
        style.map("TNotebook.Tab", background=[("selected", CARD)],
                  foreground=[("selected", GREEN)], expand=[("selected", (0, 0, 0, 0))],
                  padding=[("selected", (self.px(16), self.px(8)))])
        for option in ("bordercolor", "lightcolor", "darkcolor"):
            style.configure("TNotebook", **{option: LINE})
            style.configure("TNotebook.Tab", **{option: "#e6e2d6"})

    def button(self, parent, text, action, style="TButton"):
        button = ttk.Button(parent, text=text, command=action, style=style)
        self.buttons.append(button)
        if self.busy:
            button.state(["disabled"])
        return button

    def text(self, parent, text="", style="Card.TLabel", **options):
        """A label that wraps at the width it gets."""
        label = ttk.Label(parent, text=text, style=style, justify="left", **options)
        label.bind("<Configure>", lambda e: label.configure(
            wraplength=max(e.width - self.px(6), 60)))
        return label

    def make_header(self):
        header = tk.Frame(self.root, background=GREEN)
        header.pack(fill="x")
        inside = tk.Frame(header, background=GREEN)
        inside.pack(fill="x", padx=self.px(16), pady=self.px(12))
        self.logo = self.icon.subsample(2) if self.scale < 1.4 else self.icon
        tk.Label(inside, image=self.logo, background=GREEN).pack(side="left")
        self.toggle = self.button(inside, "Start", self.toggle_server, "Main.TButton")
        words = tk.Frame(inside, background=GREEN)
        words.pack(side="left", fill="x", expand=True, padx=self.px(14))
        line = tk.Frame(words, background=GREEN)
        line.pack(fill="x")
        self.dot = tk.Canvas(line, width=self.px(14), height=self.px(14), background=GREEN,
                             highlightthickness=0)
        self.dot.pack(side="left", padx=(0, self.px(8)))
        self.head = tk.Label(line, background=GREEN, foreground="#ffffff", font=self.headline,
                             anchor="w")
        self.head.pack(side="left")
        self.explanation = tk.Label(words, background=GREEN, foreground="#d5e3dd",
                                    font=self.font, anchor="w", justify="left")
        self.explanation.pack(fill="x")
        self.explanation.bind("<Configure>", lambda e: self.explanation.configure(
            wraplength=max(e.width - self.px(6), 60)))
        self.progress = tk.Canvas(header, background=GREEN, height=self.px(4),
                                  highlightthickness=0)
        self.progress.pack(fill="x")

    def show_summary(self, level, headline, explanation):
        size = self.px(12)
        self.dot.delete("all")
        self.dot.create_oval(1, 1, size, size, outline="", fill={
            OK: "#62d394", WARN: "#f3c04f", FAIL: "#ff7b6b", INFO: "#a9b8b2"}[level])
        self.head.configure(text=headline)
        self.explanation.configure(text=explanation)

    def card(self, parent):
        border = tk.Frame(parent, background=LINE)
        inside = ttk.Frame(border, style="Card.TFrame", padding=self.px(16))
        inside.pack(fill="both", expand=True, padx=1, pady=1)
        return border, inside

    # --- First start ---

    def make_welcome(self):
        self.welcome, card = self.card(self.body)
        ttk.Label(card, text="Play with the engine on this computer", style="Title.TLabel",
                  ).pack(anchor="w")
        steps = ("This sets up a server that your phone can connect to. It will:\n\n"
                 "   \u2022  download Stockfish, if there is no chess engine here yet\n"
                 "   \u2022  protect the connection with encryption and an access token\n"
                 "   \u2022  start the server and test every way to connect\n"
                 "   \u2022  show a QR code to scan with your phone\n\n"
                 "Only devices on your own network and your Tailscale devices will be able to "
                 "connect. You can change that later.")
        if IS_WINDOWS:
            steps += ("\n\nIf Windows asks whether Python may use the network, allow it. "
                      "Otherwise your phone cannot connect.")
        self.text(card, steps).pack(fill="x", pady=self.px(14))
        self.button(card, "Set up the server", lambda: self.start_work(
            [["up"]], "Setting up the server..."), "Green.TButton").pack(anchor="w")

    def show_welcome(self):
        self.main.pack_forget()
        self.toggle.pack_forget()
        self.welcome.pack(fill="x")
        self.show_summary(INFO, "Welcome", "The server is not set up yet.")

    def show_main(self):
        self.welcome.pack_forget()
        self.toggle.pack(side="right")
        self.main.pack(fill="both", expand=True)

    # --- Pairing ---

    def make_main(self):
        self.main = ttk.Frame(self.body, style="Page.TFrame")
        left, pairing = self.card(self.main)
        left.pack(side="left", fill="y", padx=(0, self.px(16)))
        self.qr_size = self.px(330)
        # Texts must wrap below the QR code, not widen the card
        left.configure(width=self.qr_size + 2 * self.px(16) + 2)
        left.pack_propagate(False)
        ttk.Label(pairing, text="Connect your phone", style="Title.TLabel").pack(anchor="w")
        self.qr = tk.Canvas(pairing, width=self.qr_size, height=self.qr_size, background=CARD,
                            highlightthickness=0)
        self.qr.pack(pady=self.px(8))
        how = self.text(pairing, "In Pawncraft, open Manage Chess Engines > Configure Network "
                                 "Server > New Server > Scan QR Code.", "Muted.TLabel")
        how.pack(fill="x")
        ttk.Separator(pairing).pack(fill="x", pady=self.px(10))
        self.client = self.text(pairing)
        self.client.pack(fill="x")
        others = ttk.Frame(pairing, style="Card.TFrame")
        others.pack(side="bottom", fill="x", pady=(self.px(8), 0))
        self.by_code = self.button(others, "Pair by code...", self.pair_by_code)
        self.by_code.pack(side="left")
        self.save_file = self.button(others, "Save pairing file...", self.save_pairing_file)
        self.save_file.pack(side="left", padx=(self.px(8), 0))

        self.tabs = ttk.Notebook(self.main)
        self.tabs.pack(side="left", fill="both", expand=True)
        for title, make in (("Connection test", self.make_checks), ("Who can connect",
                            self.make_access), ("Engines", self.make_engines),
                            ("Options", self.make_options)):
            page = ttk.Frame(self.tabs, style="Card.TFrame", padding=self.px(16))
            self.tabs.add(page, text=title)
            make(page)
        self.show_code("")
        self.show_client(None)

    def show_code(self, code):
        """Draw the QR code, or say why there is none."""
        self.code = code
        self.qr.delete("all")
        size = self.qr_size
        problem = ""
        if not code:
            running = self.status and self.status.get("running")
            problem = ("The QR code appears here when phones can connect. See the "
                       "connection test." if running else
                       "Start the server to see the QR code.")
        else:
            try:
                import qrcode
                qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_L, border=2)
                qr.add_data(code)
                qr.make(fit=True)
                matrix = qr.get_matrix()
            except ImportError:
                problem = ("The Python package qrcode is missing. Use the pairing file "
                           "instead, or run the installer again.")
        if problem:
            self.qr.create_rectangle(0, 0, size - 1, size - 1, outline=LINE, fill="#faf9f5")
            self.qr.create_text(size // 2, size // 2, text=problem, width=size * 3 // 4,
                                fill=MUTED, font=self.font, justify="center")
            return
        # Whole pixels, or scanners see uneven modules
        module = max(1, size // len(matrix))
        start = (size - module * len(matrix)) // 2
        self.qr.create_rectangle(0, 0, size, size, fill="#ffffff", outline="")
        for y, row in enumerate(matrix):
            for x, dark in enumerate(row):
                if dark:
                    self.qr.create_rectangle(
                        start + x * module, start + y * module, start + (x + 1) * module,
                        start + (y + 1) * module, fill="#000000", outline="")

    def show_client(self, event):
        level, text = client_text(event)
        self.client.configure(text=f"{SYMBOLS[level]}  {text}" if event else text,
                              foreground=COLORS[level])

    def pair_by_code(self):
        """For a phone that cannot scan: show a code to type into the app."""
        if self.busy:
            return
        if not (self.status and self.status.get("running")):
            messagebox.showinfo(TITLE, "Start the server first.", parent=self.root)
            return
        self.busy = True
        for button in self.buttons:
            button.state(["disabled"])

        def work():
            try:
                result = self.command(["pair", "--short-code"], lambda line: None)
            except Exception as e:          # Show it; without a console nobody would see it
                result = {"ok": False, "error": repr(e)}
            self.messages.put(lambda: self.code_made(result))
        threading.Thread(target=work, daemon=True).start()

    def code_made(self, result):
        self.busy = False
        for button in self.buttons:
            button.state(["!disabled"])
        works, text = short_code_text(result)
        (messagebox.showinfo if works else messagebox.showerror)(TITLE, text, parent=self.root)

    def save_pairing_file(self):
        source = (self.status or {}).get("connection_file") or "connection.chessuci"
        if not os.path.exists(source):
            messagebox.showinfo(TITLE, "Start the server first.", parent=self.root)
            return
        target = filedialog.asksaveasfilename(
            parent=self.root, title="Save pairing file", initialfile="connection.chessuci",
            defaultextension=".chessuci", filetypes=[("Pairing file", "*.chessuci")])
        if target and os.path.abspath(target) != os.path.abspath(source):
            shutil.copyfile(source, target)
        if target:
            messagebox.showinfo(TITLE, "Send this file to your phone and choose Import "
                                "Connection File in the app. It contains the access token, so "
                                "treat it like a password.", parent=self.root)

    # --- Connection test ---

    def make_checks(self, page):
        self.button(page, "Test again", lambda: self.start_work(
            [["doctor"]], "Testing every way to connect...")).pack(side="bottom", anchor="w",
                                                                   pady=(self.px(12), 0))
        self.checks = ScrolledFrame(page)
        self.checks.pack(fill="both", expand=True)

    def show_checks(self, checks):
        inner = self.checks.inner
        for child in inner.winfo_children():
            child.destroy()
        self.buttons = [b for b in self.buttons if b.winfo_exists()]
        inner.columnconfigure(1, weight=1)
        for row, check in enumerate(checks):
            level = check["status"]
            size = self.px(22)
            badge = tk.Canvas(inner, width=size, height=size, background=CARD,
                              highlightthickness=0)
            badge.create_oval(1, 1, size - 2, size - 2, fill=COLORS[level], outline="")
            badge.create_text(size // 2, size // 2, text=SYMBOLS[level], fill="#ffffff",
                              font=(self.font[0], 9, "bold"))
            badge.grid(row=row, column=0, sticky="n", pady=self.px(7), padx=(0, self.px(10)))
            words = ttk.Frame(inner, style="Card.TFrame")
            words.grid(row=row, column=1, sticky="ew", pady=self.px(6))
            ttk.Label(words, text=check["name"], style="Bold.TLabel").pack(anchor="w")
            self.text(words, check["message"]).pack(fill="x")
            action = check.get("action")
            if can_run(action):
                self.button(inner, action["label"], lambda a=action: self.run_action(a)).grid(
                    row=row, column=2, padx=(self.px(10), 0))
            elif check.get("fix"):
                self.text(words, check["fix"], "Muted.TLabel").pack(fill="x")

    def run_action(self, action):
        if action.get("url"):
            webbrowser.open(action["url"])
            return
        self.start_work(action.get("commands", []), f"{action['label']}...",
                        action.get("program"))

    # --- Who can connect ---

    def make_access(self, page):
        self.mode = tk.StringVar(value="lan")
        for mode, title in chess.CONNECT_MODES.items():
            tk.Radiobutton(page, text=title, value=mode, variable=self.mode, background=CARD,
                           activebackground=CARD, foreground=TEXT, font=self.bold, anchor="w",
                           highlightthickness=0, command=self.mode_chosen).pack(fill="x")
            self.text(page, ACCESS_HINTS[mode], "Muted.TLabel").pack(
                fill="x", padx=(self.px(24), 0), pady=(0, self.px(10)))
        self.relay = ttk.Frame(page, style="Card.TFrame")
        ttk.Label(self.relay, text="Host name", style="Card.TLabel").pack(side="left")
        self.relay_host = ttk.Entry(self.relay, width=28)
        self.relay_host.pack(side="left", padx=self.px(8))
        ttk.Label(self.relay, text="Port", style="Card.TLabel").pack(side="left")
        self.relay_port = ttk.Entry(self.relay, width=7)
        self.relay_port.insert(0, str(chess.DEFAULT_RELAY_PORT))
        self.relay_port.pack(side="left", padx=self.px(8))
        self.apply = self.button(page, "Apply", self.apply_access, "Green.TButton")
        self.apply.pack(side="bottom", anchor="w")
        self.text(page, "After a change, scan the QR code again on your phone.",
                  "Muted.TLabel").pack(side="bottom", fill="x", pady=self.px(8))

    def mode_chosen(self):
        if self.mode.get() == "relay":
            self.relay.pack(fill="x", padx=(self.px(24), 0))
        else:
            self.relay.pack_forget()

    def apply_access(self):
        arguments = ["up", "--connect", self.mode.get()]
        if self.mode.get() == "relay":
            host, port = self.relay_host.get().strip(), self.relay_port.get().strip()
            if not host or not port.isdigit():
                messagebox.showinfo(TITLE, "Enter the host name and port of your relay server.",
                                    parent=self.root)
                return
            arguments += ["--relay-host", host, "--relay-port", port]
        self.start_work([arguments], "Applying the settings...")

    # --- Engines ---

    def make_engines(self, page):
        self.text(page, "Your phone can choose any of these engines.").pack(fill="x")
        row = ttk.Frame(page, style="Card.TFrame")
        row.pack(side="bottom", fill="x")
        self.button(row, "Add engine...", self.add_engine, "Green.TButton").pack(side="left")
        self.button(row, "Remove", self.remove_engine).pack(side="left", padx=self.px(8))
        self.button(row, "Open engines folder", self.open_engines).pack(side="left")
        self.text(page, "Programs put into the engines folder are found by themselves: "
                        "choose Test again and then Use it.", "Muted.TLabel").pack(
            side="bottom", fill="x", pady=self.px(8))
        self.engines = tk.Listbox(page, font=self.font, borderwidth=0, highlightthickness=1,
                                  highlightbackground=LINE, highlightcolor=GREEN,
                                  selectbackground=GREEN, selectforeground="#ffffff",
                                  activestyle="none", background="#faf9f5", foreground=TEXT)
        self.engines.pack(fill="both", expand=True, pady=(self.px(10), 0))

    def add_engine(self):
        path = filedialog.askopenfilename(
            parent=self.root, title="Choose a UCI chess engine",
            filetypes=[("Programs", "*.exe"), ("All files", "*")] if IS_WINDOWS else [])
        if path:
            self.start_work([["add-engine", path], ["up"]], "Trying the engine...")

    def remove_engine(self):
        chosen = self.engines.curselection()
        if not chosen:
            messagebox.showinfo(TITLE, "Choose an engine in the list first.", parent=self.root)
            return
        name = self.engines.get(chosen[0]).strip()
        if messagebox.askokcancel(TITLE, f"Remove {name} from the server? Its file is not "
                                  "deleted.", parent=self.root):
            self.start_work([["remove-engine", name], ["up"]], "Removing the engine...")

    def open_engines(self):
        folder = os.path.abspath(self.read_config().get("engine_directory") or "engines")
        os.makedirs(folder, exist_ok=True)
        open_path(folder)

    # --- Options ---

    def make_options(self, page):
        if IS_WINDOWS:
            self.autostart = tk.BooleanVar(value=autostart_enabled())
            tk.Checkbutton(page, text="Start the server when I sign in to Windows",
                           variable=self.autostart, background=CARD, activebackground=CARD,
                           foreground=TEXT, font=self.bold, anchor="w", highlightthickness=0,
                           command=lambda: set_autostart(self.autostart.get())).pack(fill="x")
            self.text(page, "It runs in the background, without this window.",
                      "Muted.TLabel").pack(fill="x", padx=(self.px(24), 0),
                                           pady=(0, self.px(16)))
        ttk.Label(page, text="Address of this computer", style="Bold.TLabel").pack(anchor="w")
        self.text(page, "Leave this empty, unless phones need another address or name than the "
                        "one found automatically.", "Muted.TLabel").pack(fill="x")
        row = ttk.Frame(page, style="Card.TFrame")
        row.pack(fill="x", pady=(self.px(6), self.px(16)))
        self.address = ttk.Entry(row, width=32)
        self.address.pack(side="left")
        self.button(row, "Apply", lambda: self.start_work(
            [["up", f"--advertise={self.address.get().strip()}"]],
            "Applying the settings...")).pack(side="left", padx=self.px(8))
        ttk.Label(page, text="Files", style="Bold.TLabel").pack(anchor="w")
        row = ttk.Frame(page, style="Card.TFrame")
        row.pack(fill="x", pady=self.px(6))
        ttk.Button(row, text="Show log", command=self.show_log).pack(side="left")
        ttk.Button(row, text="Open folder", command=lambda: open_path(os.getcwd())).pack(
            side="left", padx=self.px(8))
        self.text(page, "The server keeps running when you close this window. Open it again at "
                        "any time.", "Muted.TLabel").pack(side="bottom", fill="x")

    def show_log(self):
        folder = self.read_config().get("base_log_dir") or os.getcwd()
        path = os.path.join(folder, "server.log")
        if os.path.exists(path):
            open_path(path)
        else:
            messagebox.showinfo(TITLE, "There is no log yet.", parent=self.root)

    @staticmethod
    def read_config():
        try:
            with open("config.json", encoding="utf-8") as f:
                return json.load(f)
        except (OSError, ValueError):
            return {}

    # --- Work in the background ---

    def toggle_server(self):
        if self.status and self.status.get("running"):
            self.start_work([["down"]], "Stopping the server...")
        else:
            self.start_work([["up"]], "Starting the server...")

    def start_work(self, commands, what, program=None):
        if self.busy:
            return
        self.busy = True
        self.what = what
        self.explanation.configure(text=what)
        self.animate()
        for button in self.buttons:
            button.state(["disabled"])

        def progress(line):
            # The results of the tests are shown when all are done
            if not line.startswith(("[", "->", "=", "\u2588")):
                self.messages.put(lambda: self.show_progress(line))

        def work():
            try:
                outcome = perform(commands, program, progress, self.command)
            except Exception as e:          # Show it; without a console nobody would see it
                outcome = {"ok": False, "running": False, "checks": [], "error": repr(e)}, "", ""
            self.messages.put(lambda: self.work_done(*outcome))
        threading.Thread(target=work, daemon=True).start()

    def animate(self, step=0):
        """A bar that runs along the header while a command runs."""
        self.progress.delete("all")
        if self.busy:
            width = self.progress.winfo_width()
            x = step * self.px(8) % (width * 5 // 4) - width // 4
            self.progress.create_rectangle(x, 0, x + width // 4, self.px(4), fill=GOLD,
                                           outline="")
            self.root.after(30, self.animate, step + 1)

    def show_progress(self, line):
        if self.busy:
            self.explanation.configure(text=line)

    def work_done(self, status, code, error):
        self.busy = False
        for button in self.buttons:
            button.state(["!disabled"])
        if not os.path.exists("config.json"):
            self.show_welcome()
        else:
            self.show_main()
            self.show_status(status, code)
        if error:
            messagebox.showerror(TITLE, error, parent=self.root)
        elif status.get("changed") and self.seen and self.seen[1]:
            messagebox.showinfo(TITLE, "The settings have changed. Scan the QR code again on "
                                "phones that used this server.", parent=self.root)

    def show_status(self, status, code):
        self.status = status
        self.show_summary(*summarize(status))
        self.toggle.configure(text="Stop" if status.get("running") else "Start")
        self.show_code(code)
        self.show_checks([c for c in status.get("checks", []) if c["name"] != "Last client"])
        self.engines.delete(0, "end")
        for name in status.get("engines", []):
            self.engines.insert("end", f"  {name}")
        cfg = self.read_config()
        self.mode.set(status.get("connect") or "lan")
        for entry, value in ((self.address, cfg.get("advertise_host", "")),
                             (self.relay_host, cfg.get("relay_server_url", "")),
                             (self.relay_port, cfg.get("relay_server_port")
                              or chess.DEFAULT_RELAY_PORT)):
            entry.delete(0, "end")
            entry.insert(0, str(value))
        self.mode_chosen()

    def poll(self):
        """Notice clients, and a server started or stopped elsewhere."""
        listening = None
        while not self.closed.wait(POLL_SECONDS):
            cfg = self.read_config()
            record = server_setup.running_record(cfg) if cfg else None
            pid = record["pid"] if record else None
            if pid and pid != listening and not server_setup.is_listening(cfg, record):
                continue                    # Still starting: testing it now would fail
            listening = pid
            clients = server_setup.load_clients(cfg) if record else []
            now = (pid, clients[-1] if clients else None)
            self.messages.put(lambda now=now: self.polled(now))

    def polled(self, now):
        self.seen = now
        self.show_client(now[1])
        known = self.status or {"checks": [], "pid": None}
        if not self.busy and "checks" in known and now[0] != known.get("pid"):
            self.start_work([["doctor"]], "Testing the server...")

    def take_messages(self):
        try:
            while True:
                self.messages.get_nowait()()
        except queue.Empty:
            pass
        if not self.closed.is_set():
            self.root.after(100, self.take_messages)

    def close(self):
        self.closed.set()
        self.root.destroy()


def run(start_only=False):
    """Open the window. Returns when it is closed."""
    if start_only:
        return run_command(["up"]).get("ok", False)
    if IS_WINDOWS:
        import ctypes
        # Sharp on high-resolution screens, and its own icon in the task bar
        ctypes.windll.shcore.SetProcessDpiAwareness(1)
        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("Pawncraft.ChessServer")
    try:
        root = tk.Tk()
    except tk.TclError as e:
        raise server_setup.SetupError(f"No window can be opened here: {e}") from None
    ServerWindow(root)
    root.mainloop()
    return True
