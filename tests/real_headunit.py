import re, subprocess, time, xml.etree.ElementTree as ET, base64, io
HU="com.andrerinas.headunitrevived"; MD="com.malibudrive.home"
def adb(*a): return subprocess.run(["adb",*a],capture_output=True,text=True,timeout=120).stdout
def nodes():
    for _ in range(4):
        adb("shell","uiautomator","dump","/sdcard/u.xml"); x=adb("shell","cat","/sdcard/u.xml")
        if x.startswith("<?xml"): return list(ET.fromstring(x.encode()).iter("node"))
        time.sleep(2)
    return []
def texts(): return [n.get("text") or "["+n.get("content-desc")+"]" for n in nodes() if n.get("text") or n.get("content-desc")]
def find(l):
    for n in nodes():
        if (n.get("text") or n.get("content-desc") or "").strip().lower()==l.lower(): return n
def tap(l):
    n=find(l)
    if n is None: return False
    a,b,c,d=map(int,re.findall(r"\d+",n.get("bounds"))); adb("shell","input","tap",str((a+c)//2),str((b+d)//2)); time.sleep(3); return True
def seek(l,x=700):
    for _ in range(14):
        if find(l) is not None: return True
        adb("shell","input","swipe",str(x),"450",str(x),"200","400"); time.sleep(1)
    return False
def shot(k):
    from PIL import Image
    raw=subprocess.run(["adb","exec-out","screencap","-p"],capture_output=True,timeout=90).stdout
    o=io.BytesIO(); Image.open(io.BytesIO(raw)).convert("RGB").resize((768,450)).save(o,"JPEG",quality=65)
    print("SHOT",k,base64.b64encode(o.getvalue()).decode(),flush=True)
def say(k): print("SCREEN",k,texts(),flush=True); shot(k)
adb("shell","wm","size","1024x600"); adb("shell","wm","density","160")
print(adb("install","-g","headunit.apk"),adb("install","malibu.apk"))
adb("shell","cmd","notification","allow_listener",MD+"/com.malibudrive.launcher.MediaAccess")
adb("shell","am","start","-W","-n",MD+"/com.malibudrive.launcher.MainActivity"); time.sleep(3)
print("BUTTON", tap("Android Auto")); time.sleep(8); say("first")
for i in range(14):
    t=[x.lower() for x in texts()]
    if "settings" in t or "[settings]" in t: break
    for l in ("Accept","I understand","Agree","Allow","While using the app","Skip","Skip setup","Next","Continue","Finish","Done","Close","OK","Got it"):
        if l.lower() in t: print("tap",l); tap(l); break
    else: adb("shell","input","keyevent","BACK"); time.sleep(2)
    say(f"w{i}")
say("home2"); print("SETTINGS",tap("Settings") or tap("[Settings]")); say("settings")
