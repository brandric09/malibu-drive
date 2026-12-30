#!/usr/bin/env python3
"""Install the built APK on an emulator, tap every control, report what happens."""
import functools, re, subprocess, sys, time, xml.etree.ElementTree as ET
PKG = "com.malibudrive.home16"
CLS = "com.malibudrive.launcher"
OLD = "com.malibudrive.launcher"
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
    adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", PKG + "/" + CLS + ".MainActivity"); time.sleep(2)
def tap(label):
    for n in nodes():
        if n.get("text", "").lower() == label.lower():
            a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
            adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(3)
            return True
    return False
fails = []
print = functools.partial(print, flush=True)
adb("shell", "wm", "size", "1024x600"); adb("shell", "wm", "density", "160")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
print(adb("install", "-r", sys.argv[1]).strip())
adb("logcat", "-c")
def want(label, why):
    if label not in texts(): fails.append(f"{why}: '{label}' not on screen: {texts()[:16]}")
def shot(name):
    import base64, io
    from PIL import Image
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    out = io.BytesIO()
    size = Image.open(io.BytesIO(raw)).size
    if size != (1024, 600): fails.append(f"screen is {size}, not 1024x600")
    Image.open(io.BytesIO(raw)).convert("RGB").resize((768, 450)).save(out, "JPEG", quality=70)
    print("SHOT", name, base64.b64encode(out.getvalue()).decode())
# Run every check with song-name access switched on, as the owner will have it.
adb("shell", "cmd", "notification", "allow_listener", PKG + "/" + CLS + ".MediaAccess")
adb("shell", "am", "start", "-W", "-n", PKG + "/" + CLS + ".MainActivity"); time.sleep(.3)
adb("shell", "am", "start", "-n", PKG + "/" + CLS + ".MainActivity"); time.sleep(.5)   # Home pressed while it plays
def peek():
    import io
    from PIL import Image
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    return Image.open(io.BytesIO(raw)).convert("RGB").getpixel((800, 100))
q = peek(); print("INTRO after Home", q)
if q[2] - q[0] > 60: fails.append(f"Home cut the start-up clip short: {q}")
shot("intro1"); time.sleep(.6); shot("intro2"); time.sleep(4); shot("introdone")
start(); print("HOME", focus(), texts()); shot("home")
start(); tap("All apps"); shot("apps")
def first_name():
    # The text reader skips a grid's first cell, so look at the picture: letters stand out from the panel.
    import io
    from PIL import Image
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    low, high = Image.open(io.BytesIO(raw)).convert("L").crop((78, 196, 152, 214)).getextrema()
    print("FIRST", low, high); return high - low > 90
if not first_name(): fails.append("first app has no name")
# Force day for one picture, then put automatic-by-clock behaviour back by reinstalling data.
start(); tap("Night"); shot("day"); adb("shell", "pm", "clear", PKG)
adb("shell", "am", "start", "-W", "-n", PKG + "/" + CLS + ".MainActivity"); time.sleep(6)
adb("shell", "cmd", "notification", "allow_listener", PKG + "/" + CLS + ".MediaAccess")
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
# Restart it over and over: timing faults only show up this way.
for i in range(25):
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", PKG + "/" + CLS + ".MainActivity")
    adb("shell", "input", "keyevent", "HOME" if i % 2 else "BACK")
# A real song, a real alert and real controls, using a stand-in app.
print(adb("install", "-r", "build/fakecar/fakecar.apk").strip())
adb("shell", "am", "start", "-W", "-n", "test.nonda.fakecar/.Main"); time.sleep(3)
start(); shot("alert")
want("Test Song With A Long Name", "song"); want("Test Artist", "artist"); want("Ⅱ", "playing symbol")
def bar_picture():
    from PIL import Image
    import io
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    return Image.open(io.BytesIO(raw)).convert("RGB").crop((600, 340, 1000, 385)).tobytes()
b1 = bar_picture(); time.sleep(3)
if b1 == bar_picture(): fails.append("song time does not move")
want("Check engine light", "alert"); want("P0420 found", "alert text")
tap("Close"); start()
if "Check engine light" in texts(): fails.append("closed alert came back")
tap("Ⅱ"); want("▶", "pause reaches the player"); tap("▶"); want("Ⅱ", "play reaches the player")
tap("Test Song With A Long Name")
time.sleep(1); shot("player"); want("‹  Home", "full-screen player"); want("Test Song With A Long Name", "song in the player")
if "All apps" in texts(): print("NOTE home is still under the player")
if PKG not in focus(): fails.append("music card left the launcher: " + focus())
tap("Ⅱ"); want("▶", "pause in the player"); tap("▶"); adb("shell", "input", "keyevent", "BACK"); time.sleep(2)
if "‹  Home" in texts(): fails.append("Back did not close the player")
want("All apps", "home after the player")
start(); tap("Car health")
if "fakecar" not in focus(): fails.append("Car health should open the car app: " + focus())
start()
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.NAVIGATION_UPDATE -p " + PKG + " --ei next_event_type 4 --ei turn_side 2 --es action_text Turn --ei distance_meters 480 --es road 'Red Bud Dr' --es estimated_arrival '6:45PM' --el total_time_seconds 720 --ei total_distance_meters 6500 --es destination '725 Example Dr'"); time.sleep(2)
want("→", "turn arrow"); want("0.3 mi", "turn distance"); want("Turn right onto Red Bud Dr", "turn road")
want("Arrive 6:45PM · 12 min · 4.0 mi · 725 Example Dr", "trip"); shot("route")
adb("shell", "input", "keyevent", "BACK"); tap("Settings"); tap("‹  Home"); want("0.3 mi", "route after Settings")
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.SESSION_STATE -p " + PKG + " --es state disconnected"); time.sleep(2)
want("Navigate  ›", "normal screen after disconnect")
# Town from a made-up position; weather from the real service when it answers.
adb("shell", "settings", "put", "secure", "location_mode", "3")
start(); want("Turn on weather", "weather before permission"); tap("Turn on weather"); print("ASK", texts()[:8])
adb("shell", "input", "keyevent", "BACK")
for p in ("FINE", "COARSE"): adb("shell", "pm", "grant", PKG, f"android.permission.ACCESS_{p}_LOCATION")
start()
for _ in range(12):
    print("GEO", adb("emu", "geo", "fix", "-89.99", "38.21").strip()); time.sleep(5)
    line = [t for t in texts() if "Red Bud, IL" in t]
    if line and "°" in line[0]: break
print("OUTSIDE", line)
if not line: fails.append(f"town not shown: {texts()[:8]}")
elif "°" not in line[0]: fails.append("weather not shown (service or emulator internet)")
else: tap(line[0]); print("WEATHER", texts()); want("Red Bud, IL", "weather pop-up"); shot("weatherinfo"); tap("OK")
time.sleep(8); shot("weather")
def pixels():
    import io
    from PIL import Image
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    return Image.open(io.BytesIO(raw)).convert("RGB")
# Real streets have many colours; the empty card has only its background and one line of text.
colours = len(pixels().crop((40, 90, 540, 300)).getcolors(1 << 20)); print("STREETS", colours)
if colours < 150: fails.append(f"street map not drawn: {colours} colours")
before = pixels().crop((40, 90, 540, 300)).tobytes()
for k in range(5): adb("emu", "geo", "fix", str(-89.99 + .002 * k), "38.215"); time.sleep(2)
time.sleep(4); shot("drove")
for k in range(5): adb("emu", "geo", "fix", "-89.9905", str(38.216 - .0007 * k)); time.sleep(2)
time.sleep(2); shot("south")
if before == pixels().crop((40, 90, 540, 300)).tobytes(): fails.append("street map does not follow the car")
tap("Day"); time.sleep(3); shot("nightmap"); tap("Night"); time.sleep(3)
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.NAVIGATION_UPDATE -p " + PKG + " --ei next_event_type 4 --ei turn_side 2 --es action_text Turn --ei distance_meters 480 --es road 'Red Bud Dr' --es estimated_arrival '6:45PM'"); time.sleep(2)
want("0.3 mi", "turn on street map"); want("Turn right onto Red Bud Dr", "road on street map"); want("6:45PM", "arrival on street map"); shot("streetturn")
# A real town about 15 miles away: the line needs the address, the road services and a matching length.
for m in (21000, 23500, 26500, 30000):
    adb("shell", "am broadcast -a com.andrerinas.headunitrevived.NAVIGATION_UPDATE -p " + PKG + f" --ei next_event_type 4 --ei turn_side 1 --es action_text Turn --ei distance_meters 480 --es road 'S Main St' --es estimated_arrival '2:48 PM' --el total_time_seconds 1080 --ei total_distance_meters {m} --es destination 'Waterloo, IL'")
    adb("emu", "geo", "fix", "-89.992", str(38.21 + m / 1e8)); time.sleep(9)
    blue = sum(n for n, p in pixels().crop((30, 180, 560, 440)).getcolors(1 << 20) if p[2] > 215 and p[0] < 110 and 90 < p[1] < 160)
    print("LINE", m, blue); shot(f"line{m}")
    if blue > 400: break
    time.sleep(54)
if blue <= 400: fails.append("no road line to the destination")
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.SESSION_STATE -p " + PKG + " --es state disconnected"); time.sleep(2)
want("Navigate  ›", "street map after the route")
# Full screen: bars hidden, a swipe shows them, they leave again.
def bar(): 
    m = re.search(r"type=ITYPE_STATUS_BAR[^\n]*?visible=(\w+)", adb("shell", "dumpsys", "window", "displays")); return m and m[1]
print("BAR", bar()); a = pixels(); adb("shell", "input", "swipe", "500", "0", "500", "120", "200"); time.sleep(1); shot("swiped")
b = pixels(); time.sleep(6); c = pixels(); shot("fullagain")
top = lambda p: p.crop((0, 0, 200, 14)).tobytes()
if top(a) == top(b): fails.append("swipe did not show the bar")
if top(a) != top(c): fails.append("bar did not leave again")
for k in range(2): adb("shell", "input", "swipe", "500", "0", "500", "500", "300"); time.sleep(1)
f = focus(); print("SHADE", f); shot("shade")
if "NotificationShade" not in f: fails.append("second swipe did not open notifications: " + f)
adb("shell", "cmd", "statusbar", "collapse"); time.sleep(4)
if top(a) != top(pixels()): fails.append("bar stayed after closing notifications")
# Android Auto connected but nothing shared: the cards must say so.
adb("shell", "am", "force-stop", "test.nonda.fakecar"); print(adb("install", "-r", "build/fakecar/hu.apk").strip())
adb("shell", "am", "start", "-W", "-n", "com.andrerinas.headunitrevived/test.nonda.fakecar.Main"); time.sleep(3)
start(); time.sleep(5); want("Phone not connected", "stand-in says no phone");
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.SESSION_STATE -p " + PKG + " --es state disconnected --es reason link_lost"); time.sleep(2)
want("The phone's connection dropped", "why it ended"); shot("nophone")
adb("shell", "am", "force-stop", "com.andrerinas.headunitrevived")
adb("shell", "am", "start", "-W", "-n", "com.andrerinas.headunitrevived/test.nonda.fakecar.Main", "--ez", "connected", "true"); time.sleep(3)
start(); time.sleep(6); want("Show your route here", "map setup"); shot("setup"); tap("Later")
print("LAST", [t for t in texts() if "Last played" in t or "Press play" in t])
if not any("Last played" in t or "Press play" in t for t in texts()): fails.append("song reason"); shot("why")
adb("shell", "am", "force-stop", "com.andrerinas.headunitrevived")
adb("shell", "am", "start", "-W", "-n", "com.andrerinas.headunitrevived/test.nonda.fakecar.Main", "--ez", "connected", "true", "--ez", "song", "true"); time.sleep(3)
start(); time.sleep(6); tap("Later"); want("Song From Notice", "song kept by the notification"); want("Notice Artist", "artist from the notification"); want("Ⅱ", "playing from the notification"); shot("notice")
adb("shell", "am", "force-stop", "com.andrerinas.headunitrevived")
adb("shell", "am", "start", "-W", "-n", "com.andrerinas.headunitrevived/test.nonda.fakecar.Main", "--ez", "connected", "true", "--ez", "song", "true", "--ez", "late", "true"); time.sleep(1)
start(); time.sleep(3); want("Late Cover Song", "song with a late cover"); time.sleep(15); q = pixels().getpixel((700, 120)); print("LATE", q); shot("late")
if not (q[0] > 180 and q[2] < 110): fails.append(f"the phone's later cover was ignored: {q}")
# Connected: the dock button and the map both go straight to the running Android Auto screen.
tap("Android Auto"); f = focus(); print("AA BUTTON", f)
if "AapProjectionActivity" not in f: fails.append("Android Auto button did not open it directly: " + f)
start(); time.sleep(5); tap("Later"); adb("shell", "input", "tap", "300", "250"); time.sleep(3); f = focus(); print("AA MAP", f, texts()[:6])
if "AapProjectionActivity" not in f and "Show your route here" not in texts(): fails.append("map did not open Android Auto: " + f)
# The radio's own player says it is playing too: the phone's song must stay on the card.
adb("shell", "am", "start", "-W", "-n", "test.nonda.fakecar/.Main"); time.sleep(2)
start(); time.sleep(5); want("Late Cover Song", "phone's song beats the radio's own player"); shot("twoplayers")
adb("shell", "am", "force-stop", "test.nonda.fakecar")
adb("shell", "am", "force-stop", "com.andrerinas.headunitrevived")
adb("shell", "am", "start", "-W", "-n", "com.andrerinas.headunitrevived/test.nonda.fakecar.Main", "--ez", "connected", "true", "--ez", "song", "true", "--ez", "bare", "true"); time.sleep(3)
start(); time.sleep(12); want("Hurricane Chris", "bare song"); want("Ⅱ", "heard music counts as playing"); shot("bare")
colours = len(pixels().crop((600, 80, 1000, 250)).getcolors(1 << 20)); print("COVER", colours)
if colours < 1500: fails.append(f"cover was not found online: {colours} colours")
adb("uninstall", "com.andrerinas.headunitrevived"); adb("shell", "am", "start", "-W", "-n", "test.nonda.fakecar/.Main"); time.sleep(3)
# The live map: the same raw stream Open Headunit serves on port 5000, looped from a sample file.
import socket, threading
stop = threading.Event(); clients = []; black_first = False; sample = "tests/live_map.h264"
def units(path):
    raw = open(path, "rb").read().replace(b"\0\0\0\1", b"\0\0\1")
    return [b"\0\0\0\1" + n for n in raw.split(b"\0\0\1") if n]
def serve(sock):
    while not stop.is_set():
        try: c, _ = sock.accept()
        except OSError: return
        clients.append(c)
        def run(c=c):
            raw = open(sample, "rb").read()
            nals = [b"\0\0\0\1" + n for n in raw.replace(b"\0\0\0\1", b"\0\0\1").split(b"\0\0\1") if n]
            sets = b"".join(n for n in nals if n[4] & 31 in (7, 8))
            pictures = [n for n in nals if n[4] & 31 in (1, 5)]
            try:
                # Open Headunit's order: instructions once, then mid-stream, then bare key pictures.
                if black_first:
                    # The owner's radio, 12-29: about a quarter second of black before the first real map.
                    for n in units("tests/live_map_black.h264"): c.sendall(n); time.sleep(1 / 30)
                c.sendall(sets)
                queue = pictures[30:60] if black_first else pictures[10:30]
                while not stop.is_set():
                    for n in queue: c.sendall(n); time.sleep(1 / 30)
                    queue = pictures[30:60]
            except OSError: pass
        threading.Thread(target=run, daemon=True).start()
listener = socket.socket(); listener.bind(("127.0.0.1", 0)); listener.listen(5)
threading.Thread(target=serve, args=(listener,), daemon=True).start()
print("REVERSE", adb("reverse", "tcp:5000", f"tcp:{listener.getsockname()[1]}").strip())
def card_pixel():
    import io
    from PIL import Image
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    return Image.open(io.BytesIO(raw)).convert("RGB").getpixel((90, 350))
start(); time.sleep(8); p = card_pixel(); print("LIVE", p, texts()); shot("live")
if not (p[0] > 180 and p[1] < 110 and p[2] > 120): fails.append(f"live map not drawn: {p}")
if "Navigate  ›" in texts(): fails.append("live map should hide the placeholder button")
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.NAVIGATION_UPDATE -p " + PKG + " --ei next_event_type 4 --ei turn_side 1 --es action_text Turn --ei distance_meters 480 --es road 'Red Bud Dr' --es estimated_arrival '8:18 PM' --el total_time_seconds 1620 --ei total_distance_meters 30600 --es destination 'Vinita'"); time.sleep(2)
shot("turnmap"); want("0.3 mi", "large distance over the phone's map"); want("Red Bud Dr", "large street over the phone's map"); want("27 min · 19 mi · 8:18 PM", "large arrival over the phone's map")
tap("Settings"); tap("‹  Home"); time.sleep(8); p = card_pixel()
if not (p[0] > 180 and p[1] < 110): fails.append(f"live map lost after Settings: {p}")
# The owner's fault of 12-29: every button dropped the map. It must be there at once, without joining again.
joined = len(clients); print("JOINED", joined)
def back_at_once(why):
    adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-n", PKG + "/" + CLS + ".MainActivity")
    time.sleep(.4); q = card_pixel(); print("BACK", why, q, len(clients))
    if not (q[0] > 170 and q[1] < 120): fails.append(f"map not there right after {why}: {q}")
    if len(clients) != joined: fails.append(f"map joined the stream again after {why}: {len(clients)} instead of {joined}")
for turn in range(3):
    adb("shell", "am", "start", "-W", "-n", "com.android.settings/.Settings"); time.sleep(5); back_at_once("another app")
shot("back")
for turn in range(3): tap("Settings"); tap("‹  Home")
back_at_once("Settings three times")
time.sleep(1); a1 = pixels(); time.sleep(1.1); a2 = pixels()
from PIL import ImageChops
if not ImageChops.difference(a1.crop((30, 90, 600, 440)), a2.crop((30, 90, 600, 440))).getbbox(): fails.append("map stands still after coming back")
# The link breaks and comes back with a bigger picture: the last picture stands in, then the sharper map plays.
sample = "tests/live_map_720.h264"
for c in list(clients):
    try: c.shutdown(socket.SHUT_RDWR)
    except OSError: pass
    c.close()
time.sleep(.2); q = card_pixel(); print("BROKEN", q)
if not (q[0] > 170 and q[1] < 120): fails.append(f"no picture while the map joins again: {q}")
time.sleep(12); q = card_pixel(); print("LIVE720", q, len(clients)); shot("live720")
# The sample has a green edge on each side. Both must show: the phone puts its speed sign right there.
row = [pixels().getpixel((x, 300)) for x in range(1024)]
green = [x for x, c in enumerate(row) if c[1] > 150 and c[0] < 120 and c[2] < 120]
print("EDGES", green)
if not [x for x in green if x < 40] or not [x for x in green if 600 < x < 700]: fails.append(f"the sides of the phone's map are cut: {green}")
if not (q[0] > 170 and q[1] < 120): fails.append(f"1280x720 map not drawn: {q}")
if len(clients) == joined: fails.append("map did not join again")
# Joining again when the first pictures are plain black: the card must never turn black.
black_first = True
for c in list(clients):
    try: c.shutdown(socket.SHUT_RDWR)
    except OSError: pass
    c.close()
seen = []; until = time.time() + 6
while time.time() < until: seen.append(pixels().getpixel((200, 350)))
print("BLACK FIRST", len(seen), [s for s in seen if max(s) < 60])
if [s for s in seen if max(s) < 60]: fails.append("map card turned black while joining again")
black_first = False
# Behind another screen for long, the video decoder is given back.
adb("shell", "am", "start", "-W", "-n", "com.android.settings/.Settings"); time.sleep(50)
before_long = len(clients)
adb("shell", "am", "start", "-W", "-n", PKG + "/" + CLS + ".MainActivity"); time.sleep(8); q = card_pixel(); print("AFTER LONG", q, len(clients))
if not (q[0] > 170 and q[1] < 120): fails.append(f"map lost after a long time away: {q}")
if len(clients) == before_long: fails.append("the video decoder was not given back")
adb("shell", "am broadcast -a com.andrerinas.headunitrevived.SESSION_STATE -p " + PKG + " --es state disconnected")
stop.set(); listener.close()
for c in clients:
    try: c.shutdown(socket.SHUT_RDWR)
    except OSError: pass
    c.close()
adb("reverse", "--remove-all"); time.sleep(6)
want("Navigate  ›", "normal screen after the map stops"); shot("liveoff")
# An iPhone in ZLink: the card says so, and Android Auto's card is not mixed in.
adb("shell", "am", "force-stop", "test.nonda.fakecar"); start(); time.sleep(3)
adb("shell", "am broadcast -a com.zjinnova.zlink -p " + PKG + " --es status CONNECTED --es phoneMode carplay_wireless"); time.sleep(3)
want("iPhone", "iPhone card"); want("CarPlay is connected. Tap to open", "iPhone connected"); want("Open CarPlay", "Navigate goes to CarPlay"); shot("iphone")
adb("shell", "am broadcast -a com.zjinnova.zlink -p " + PKG + " --es status DISCONNECT --es phoneMode carplay_wireless"); time.sleep(3)
if "Open CarPlay" in texts(): fails.append("iPhone card stayed after disconnecting")
# Back and Home as the default home screen; pop-ups in night colours.
adb("shell", "cmd", "package", "set-home-activity", PKG + "/" + CLS + ".MainActivity")
start(); adb("shell", "input", "keyevent", "BACK"); time.sleep(2); want("Malibu Drive", "Back at home")
tap("Settings"); adb("shell", "input", "keyevent", "HOME"); time.sleep(2); want("All apps", "Home from Settings")
tap("Day"); tap("Settings"); shot("settings"); tap("Accent color"); shot("popup"); want("Choose an accent color", "pop-up opens")
adb("shell", "input", "keyevent", "HOME"); time.sleep(2); want("All apps", "Home closes a pop-up")
if "Choose an accent color" in texts(): fails.append("pop-up stayed open after Home")
# The radio may use a bigger display or text size than the test screen.
main = ["Phone", "Android Auto", "iPhone", "Radio", "Camera", "Car health", "All apps", "Settings"]
for density, scale in (("213", "1.0"), ("240", "1.0"), ("160", "1.3")):
    adb("shell", "wm", "density", density); adb("shell", "settings", "put", "system", "font_scale", scale); time.sleep(3)
    start(); shot(f"d{density}s{scale.replace('.', '')}")
    for label in main: want(label, f"density {density} text {scale}")
adb("shell", "wm", "density", "160"); adb("shell", "settings", "put", "system", "font_scale", "1.0")
start()
print("MEMORY", [l.strip() for l in adb("shell", "dumpsys", "meminfo", PKG).splitlines() if "TOTAL" in l][:1])
# Installs beside an old version that has the old name, and can remove it.
start(); tap("Settings"); tap("Uninstall Malibu Drive")
if "com.android.settings" not in focus(): fails.append("app page did not open: " + focus())
print(adb("install", "-r", "build/fakecar/old.apk").strip())
if OLD not in adb("shell", "pm", "list", "packages", OLD): fails.append("old stand-in missing")
start(); want("Remove the old Malibu Drive?", "old version offer"); shot("old")
tap("Remove old version"); print("REMOVE", texts()); tap("OK"); time.sleep(3)
if OLD in adb("shell", "pm", "list", "packages", OLD): fails.append("old version was not removed")
start()
if "Remove the old Malibu Drive?" in texts(): fails.append("still offers removal")
want("Malibu Drive", "home after removal")
# Hard use: many redraws, then thousands of random touches. Memory must not grow and nothing may crash.
def pss():
    adb("shell", "am", "send-trim-memory", PKG, "RUNNING_CRITICAL"); time.sleep(2)
    m = re.search(r"TOTAL(?: PSS:)?\s+(\d+)", adb("shell", "dumpsys", "meminfo", PKG)); return int(m[1]) // 1024 if m else 0
def ticks():
    p = adb("shell", "pidof", PKG).split(); f = adb("shell", "cat", f"/proc/{p[0]}/stat").rsplit(")", 1)[-1].split() if p else [0] * 20
    return int(f[11]) + int(f[12])
a = ticks(); time.sleep(20); print("IDLE CPU %", (ticks() - a) / 20)
before = pss()
def redraw():
    for k in range(40): adb("shell", "input", "tap", "770", "35"); time.sleep(.35)
    return pss()
warm, half, after = redraw(), redraw(), redraw(); print("MEMORY MB", before, warm, half, after)
if after - warm > 15: fails.append(f"memory grows with use: {before} to {after} MB")
for seed in ("7", "21", "63"):
    out = adb("shell", "monkey", "-p", PKG, "-s", seed, "--throttle", "15", "--pct-syskeys", "0", "--ignore-security-exceptions", "1500")
    print("MONKEY", seed, out.strip().splitlines()[-1:])
    if "Monkey aborted" in out or "CRASH" in out: fails.append("random touches: " + out[-600:])
start(); want("Malibu Drive", "home after hard use")
log = adb("logcat", "-d")
trace = [l for l in log.splitlines() if " E AndroidRuntime" in l]
if trace: print("TRACE\n" + "\n".join(l[19:] for l in trace[:40]))
if f"ANR in {PKG}" in log:
    print("ANR WHY", [l for l in log.splitlines() if "Reason:" in l or "Input dispatching" in l][:4])
    d = adb("shell", "dumpsys", "dropbox", "--print", "data_app_anr"); k = d.find('"main" prio'); print("ANR STACK", d[k:k + 3500])
crash = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or ("AndroidRuntime" in l and PKG in l) or f"ANR in {PKG}" in l]
if crash: fails.append("crash: " + "\n".join(crash[:10]))
print("RESULT", "FAIL " + repr(fails) if fails else "PASS no crashes, every control found")
sys.exit(1 if fails else 0)
