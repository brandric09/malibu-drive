#!/usr/bin/env python3
"""Two emulators with shared virtual Bluetooth: one is the phone with the helper, one the radio."""
import io, re, subprocess, sys, time
RADIO, PHONE = "emulator-5554", "emulator-5556"
PKG = re.search(r"--rename-manifest-package (\S+)", open("build.sh").read())[1]
fails = []
def adb(who, *a):
    return subprocess.run(["adb", "-s", who, *a], capture_output=True, text=True, timeout=120)
def sh(who, line): r = adb(who, "shell", line); return (r.stdout + r.stderr).strip()
for who in (RADIO, PHONE):
    print(who, sh(who, "getprop ro.build.version.sdk"), sh(who, "svc bluetooth enable; sleep 6; settings get global bluetooth_on"))
def install(who, *f): print(who, f[-1], adb(who, "install", "-r", "-g", *f).stdout.strip())
OLD = "old" in sys.argv   # as on a radio with an Android older than 10
if OLD: sh(RADIO, "setprop log.tag.MalibuOldRadio DEBUG")
print("OLD RADIO", OLD)
install(PHONE, "build/Malibu_Song_Helper.apk"); install(PHONE, "build/fakecar/fakecar.apk")
install(RADIO, "build/Malibu_Drive_TEST.apk"); install(RADIO, "build/fakecar/hu.apk")
for p in ("BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE"): print(p, sh(PHONE, f"pm grant com.malibudrive.phone2 android.permission.{p}"))
for p in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "ACCESS_FINE_LOCATION"): print(p, sh(RADIO, f"pm grant {PKG} android.permission.{p}"))
sh(RADIO, "settings put secure location_mode 3; wm size 1024x600; wm density 160; settings put system accelerometer_rotation 0; settings put secure immersive_mode_confirmations confirmed")
print(sh(PHONE, "cmd notification allow_listener com.malibudrive.phone2/com.malibudrive.phone.Songs"))
print(sh(RADIO, f"cmd notification allow_listener {PKG}/com.malibudrive.launcher.MediaAccess"))
sh(PHONE, "am start -W -n test.nonda.fakecar/.Main"); time.sleep(3)
sh(PHONE, "am start -W -n com.malibudrive.phone2/com.malibudrive.phone.HelperActivity"); time.sleep(8)
def texts(who):
    sh(who, "uiautomator dump /sdcard/u.xml"); return [t for t in re.findall(r'text="([^"]*)"', sh(who, "cat /sdcard/u.xml")) if t]
def shot(who, name):
    import base64
    from PIL import Image
    raw = subprocess.run(["adb", "-s", who, "exec-out", "screencap", "-p"], capture_output=True, timeout=90).stdout
    im = Image.open(io.BytesIO(raw)).convert("RGB"); out = io.BytesIO(); small = im.copy(); small.thumbnail((800, 800)); small.save(out, "JPEG", quality=70)
    print("SHOT", name, base64.b64encode(out.getvalue()).decode()); return im
print("PHONE", texts(PHONE)); shot(PHONE, "helper")
sh(RADIO, "am start -W -n com.andrerinas.headunitrevived/test.nonda.fakecar.Main --ez connected true" + ("" if OLD else " --ez plain true")); time.sleep(3)
sh(RADIO, f"am start -W -n {PKG}/com.malibudrive.launcher.MainActivity"); time.sleep(8)
def questions():
    for i in range(4):   # start-up questions
        t = texts(RADIO); hit = [x for x in t if x.lower() in ("later", "not now", "close")]
        if not hit: break
        x = sh(RADIO, "cat /sdcard/u.xml"); m = re.search(r'text="' + hit[0] + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if m: a, b, c, d = map(int, m.groups()); sh(RADIO, f"input tap {(a + c) // 2} {(b + d) // 2}"); time.sleep(2)
questions()
t0 = time.time(); got = ""
while time.time() - t0 < 100:
    got = sh(RADIO, "logcat -d -s MalibuSong")
    if "connected, picture" in got: break
    time.sleep(3)
print("RADIO SAID", got.splitlines()[-8:])
print("CROSSED after", round(time.time() - t0), "s", got.splitlines()[-3:])
if "connected, picture" not in got: fails.append("the picture never reached the radio")
time.sleep(3); questions(); im = shot(RADIO, "radio"); q = im.getpixel((800, 90)); print("CARD", q, texts(RADIO)[:12])
if not (q[0] > 100 and q[0] > q[2] + 40): fails.append(f"the picture is not on the music card: {q}")
print("PHONE", texts(PHONE)); shot(PHONE, "helper2")
if not any("Connected to your radio" in t for t in texts(PHONE)): fails.append("helper does not know it is connected")
# How long a new song takes once the two are connected.
sh(RADIO, "logcat -c"); t0 = time.time(); sh(PHONE, f"am start -W -S -n test.nonda.fakecar/.Main --es name Next{int(t0)}")
while time.time() - t0 < 30 and "song came" not in sh(RADIO, "logcat -d -s MalibuSong"): time.sleep(.2)
print("NEXT SONG after", round(time.time() - t0, 1), "s, app start included", sh(RADIO, "logcat -d -s MalibuSong").splitlines()[-1:])
print("PLAYER", [l[-160:] for l in sh(PHONE, "logcat -d -b crash").splitlines() if "Exception" in l][-3:], [t for t in texts(PHONE)])
sh(PHONE, "am start -W -n com.malibudrive.phone2/com.malibudrive.phone.HelperActivity"); time.sleep(3); print("HELPER NOW", texts(PHONE)[5:9])
print("LINK", sh(RADIO, "logcat -d -s MalibuSong").splitlines()[-4:])
# Bluetooth drops on the phone and comes back.
sh(PHONE, "svc bluetooth disable"); time.sleep(8); sh(RADIO, "logcat -c"); sh(PHONE, "svc bluetooth enable")
t0 = time.time()
while time.time() - t0 < 200 and "connected, picture" not in sh(RADIO, "logcat -d -s MalibuSong"): time.sleep(5)
ok = "connected, picture" in sh(RADIO, "logcat -d -s MalibuSong"); print("BACK after", round(time.time() - t0), "s", ok)
if not ok: fails.append("did not find the phone again")
if OLD and not any("Test Song With" in t for t in texts(RADIO)): fails.append(f"song name of the helper not shown: {texts(RADIO)}")
for who in (RADIO, PHONE):
    log = sh(who, "logcat -d"); c = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or "AndroidRuntime" in l and "malibudrive" in l]
    if c: i = log.splitlines().index(c[0]); print("CRASH", who, "\n".join(log.splitlines()[i:i + 14])); fails.append("crash on " + who)
    if fails: print("LOG", who, "\n".join([l for l in log.splitlines() if re.search(r"Malibu|malibudrive|BtScan|Advertis|bt_l2c|L2cap", l)][-50:]))
print("RESULT", "FAIL " + repr(fails) if fails else "PASS picture crossed over Bluetooth"); sys.exit(1 if fails else 0)
