"""Dot Desktop for Windows 11. Requires Python 3.10+ and classic Bluetooth."""
import ctypes as c
import os
import re
import socket
import subprocess
import uuid
import webbrowser
from pathlib import Path

SERVICE = uuid.UUID("39467888-08d9-46b1-a78a-00abc7703450")
KEYS = {"next": 0x22, "prev": 0x21, "present": 0x74, "escape": 0x1B}
ACTIONS = set(KEYS) | {"notes", "calc", "browser", "health", "lock"}


class Address(c.LittleEndianStructure):
    _pack_ = 1
    _fields_ = [("family", c.c_uint16), ("address", c.c_uint64),
                ("service", c.c_ubyte * 16), ("port", c.c_uint32)]


def address(mac):
    digits = mac.strip().replace(":", "").replace("-", "")
    if not re.fullmatch("[a-fA-F0-9]{12}", digits):
        raise ValueError("Enter the phone Bluetooth address, for example AA:BB:CC:DD:EE:FF")
    return Address(32, int(digits, 16), (c.c_ubyte * 16).from_buffer_copy(SERVICE.bytes_le), 0)


def frames(chunks, ready=lambda: None):
    pending = b""
    started = False
    for block in chunks:
        pending += block
        while b"\n" in pending:
            raw, pending = pending.split(b"\n", 1)
            word = raw.decode("ascii")
            if not started and word == "DOT35":
                started = True
                ready()
            elif started and word in ACTIONS:
                yield word
            else:
                raise ValueError("Unknown command or incompatible phone")
        if len(pending) > 16:
            raise ValueError("Oversized packet")
    if pending or not started:
        raise ValueError("Incomplete connection")


def session(chunks, send, action):
    for command in frames(chunks, lambda: send(b"R")):
        try:
            result = action(command)
        except OSError:
            result = b"E"
        send(result)


def receive(mac):
    # Python imports socket to initialize Winsock. Use native AF_BTH for Windows.
    target = address(mac)
    ws = c.WinDLL("Ws2_32")
    ws.socket.restype = c.c_size_t
    handle = c.c_size_t(ws.socket(32, socket.SOCK_STREAM, 3))
    if handle.value == c.c_size_t(-1).value:
        raise OSError(ws.WSAGetLastError(), "Bluetooth unavailable")
    try:
        if ws.connect(handle, c.byref(target), c.sizeof(target)):
            raise OSError(ws.WSAGetLastError(), "Check pairing and start Connect on the phone first")
        def chunks():
            buf = c.create_string_buffer(256)
            while True:
                size = ws.recv(handle, buf, len(buf), 0)
                if size <= 0:
                    return
                yield buf.raw[:size]

        def send(value):
            if ws.send(handle, c.c_char_p(value), len(value), 0) != len(value):
                raise OSError("Connection lost")

        print("Connected. Keep slides in focus for presentation controls.")
        session(chunks(), send, perform)
    finally:
        ws.closesocket(handle)


def perform(command):
    if command not in ACTIONS:
        raise ValueError("Unsupported command")
    print("Dot ·", command)
    user = c.windll.user32
    if command in KEYS:
        # Restrict shortcuts to foreground presentation windows.
        name = c.create_unicode_buffer(256)
        user.GetForegroundWindow.restype = c.c_void_p
        hwnd = c.c_void_p(user.GetForegroundWindow())
        user.GetClassNameW(hwnd, name, len(name))
        if name.value not in {"PPTFrameClass", "screenClass", "SALFRAME", "SALTMPSUBFRAME"}:
            print("Focus PowerPoint or Impress to use these keys.")
            return b"F"
        user.keybd_event(KEYS[command], 0, 0, 0)
        user.keybd_event(KEYS[command], 0, 2, 0)
    elif command in {"notes", "calc"}:
        exe = "notepad.exe" if command == "notes" else "calc.exe"
        subprocess.Popen([str(Path(os.environ["SystemRoot"]) / "System32" / exe)])
    elif command == "browser":
        if not webbrowser.open("https://www.google.com/"):
            return b"E"
    elif command == "lock":
        if not user.LockWorkStation():
            return b"E"
    elif command == "health":
        memory = (c.c_uint32 * 16)()
        memory[0] = c.sizeof(memory)
        if not c.windll.kernel32.GlobalMemoryStatusEx(c.byref(memory)):
            return b"E"
        else:
            print(f"Memory used {memory[1]}% · logical processors {os.cpu_count()}")
    return b"K"


if __name__ == "__main__":
    if os.name != "nt":
        raise SystemExit("Use Windows 11")
    print("DOT  /  Windows Companion 3.5.0\nPair your own phone first. Close this window to stop.")
    phone = input("Phone Bluetooth address > ")
    while True:
        try:
            receive(phone)
        except (OSError, ValueError) as error:
            print("Stopped", error)
        except KeyboardInterrupt:
            break
        choice = input("Reconnect after selecting this PC on your phone? Enter = retry, Q = quit, or enter a new phone address > ").strip()
        if choice.lower() == "q":
            break
        phone = choice or phone
