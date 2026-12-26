import re, subprocess, time, xml.etree.ElementTree as ET, base64, io
HU="com.andrerinas.headunitrevived"; MD="com.malibudrive.drive"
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
# Skip its first-run setup; the owner's copy is already past that.
print("STEP root", adb("root").strip()); time.sleep(4); adb("wait-for-device")
open("s.xml","w").write("""<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><boolean name="has-accepted-disclaimer" value="true" /><boolean name="has-completed-setup-wizard" value="true" /><int name="onboarding-version" value="999" /></map>""")
d=f"/data/data/{HU}/shared_prefs"
own=adb("shell","stat","-c","%u:%g",f"/data/data/{HU}").strip()
adb("shell","mkdir","-p",d); adb("push","s.xml",d+"/settings.xml"); adb("shell","chown","-R",own,d); adb("shell","chmod","771",d); adb("shell","chmod","660",d+"/settings.xml"); adb("shell","restorecon","-R",d)
def pref(k):
    m=[l.strip() for l in adb("shell","cat",d+"/settings.xml").splitlines() if k in l]; return m
adb("shell","am","start","-W","-n",MD+"/com.malibudrive.launcher.MainActivity"); time.sleep(3)
print("BUTTON", tap("Android Auto")); time.sleep(8)
for l in ("Got it","OK","Close","Allow","Not now","Later","Skip"):
    if find(l) is not None: print("STEP dismiss",l,tap(l))
say("main")
print("STEP reply", adb("shell","am","broadcast","-n",HU+"/com.andrerinas.openheadunit.automation.AutomationReceiver","-a","com.andrerinas.openheadunit.ACTION_QUERY_STATE").replace("\n"," "))
adb("shell","am","start","-W","-n",MD+"/com.malibudrive.launcher.MainActivity"); time.sleep(7); say("malibu")
adb("shell","am","start","-W","-n",HU+"/com.andrerinas.openheadunit.main.MainActivity"); time.sleep(4)
print("STEP settings", tap("Settings")); say("settings")
print("STEP graphics rail", tap("Graphics")); print("STEP displays", seek("Displays"), tap("Displays")); say("displays")
print("STEP second", seek("Second Android Auto screen"), tap("Second Android Auto screen")); say("picker")
print("STEP network", tap("Network stream"), tap("OK")); time.sleep(2); say("afterpick"); print("STEP saved", pref("aux-"))
adb("shell","input","keyevent","BACK"); time.sleep(3)
print("STEP advanced", tap("Advanced")); print("STEP audio rail", tap("Audio")); print("STEP song", seek("AA now playing on media session"))
adb("shell","input","swipe","700","450","700","300","600"); time.sleep(2); shot("songoff")
print("STEP song tap", tap("AA now playing on media session")); say("song")
print("STEP save", tap("Save")); time.sleep(4); print("STEP saved", pref("sync-media"), pref("aux-")); say("end")
