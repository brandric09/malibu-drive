#!/usr/bin/env python3
"""Install the built APK on an emulator, tap every control, report what happens."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET
PKG = "com.malibudrive.launcher"
def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=90).stdout
def nodes():
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        x = adb("shell", "cat", "/sdcard/u.xml")
        if x.startswith("<?xml"): return list(ET.fromstring(x.encode()).iter("node"))
        time.sleep(2)
    return []
def texts(): return [n.get("text") for n in nodes() if n.get("text")]
def focus():
    m = re.search(r"mCurrentFocus=.*?\s([\w.]+/[\w.$]+|[^}]+)\}", adb("shell", "dumpsys", "window"))
    return m.group(1) if m else "?"
def start():
    for p in (PKG, "com.android.settings", "com.android.chrome"):
        adb("shell", "am", "force-stop", p)
    adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", PKG + "/.MainActivity"); time.sleep(2)
def tap(label):
    for n in nodes():
        if n.get("text", "").lower() == label.lower():
            a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
            adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(3)
            return True
    return False
fails = []
adb("shell", "wm", "size", "1024x600"); adb("shell", "wm", "density", "160")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
print(adb("install", "-r", sys.argv[1]).strip())
adb("logcat", "-c")
def shot(name):
    import base64, io
    from PIL import Image
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    out = io.BytesIO()
    Image.open(io.BytesIO(raw)).convert("RGB").resize((768, 450)).save(out, "JPEG", quality=70)
    print("SHOT", name, base64.b64encode(out.getvalue()).decode())
# Run every check with song-name access switched on, as the owner will have it.
adb("shell", "cmd", "notification", "allow_listener", PKG + "/" + PKG + ".MediaAccess")
start(); print("HOME", focus(), texts()); shot("home")
start(); tap("All apps"); shot("apps")
# Force day for one picture, then put automatic-by-clock behaviour back by reinstalling data.
start(); tap("Night"); shot("day"); adb("shell", "pm", "clear", PKG)
adb("shell", "cmd", "notification", "allow_listener", PKG + "/" + PKG + ".MediaAccess")
for path in [["Navigate  ›"], ["⏮"], ["⏭"], ["▶ / Ⅱ"], ["Your music"], ["Phone"], ["Android Auto"], ["iPhone"], ["Radio"], ["Camera"],
             ["Car health"], ["Car health", "Read engine codes"], ["Car health", "Open diagnostic app"], ["All apps"],
             ["Settings"], ["All apps", "Android settings"], ["Settings", "Android settings"], ["Settings", "Apps"], ["Settings", "Phone & maps"], ["Settings", "Phone & maps", "Bluetooth"],
             ["Settings", "Phone & maps", "Apple CarPlay"], ["Settings", "Car"], ["Settings", "Car", "Android home-app settings"],
             ["Settings", "Day and night mode"], ["Day"], ["Day", "Night"], ["Night"]]:
    start()
    for label in path:
        if not tap(label):
            if path[0] in ("Day", "Night"): break
            fails.append(f"{path}: no control '{label}'"); break
    print("TAP", " > ".join(path), "| focus:", focus(), "| screen:", texts()[:14])
log = adb("logcat", "-d")
crash = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and PKG in l) or f"ANR in {PKG}" in l]
if crash: fails.append("crash: " + "\n".join(crash[:10]))
print("RESULT", "FAIL " + repr(fails) if fails else "PASS no crashes, every control found")
sys.exit(1 if fails else 0)
