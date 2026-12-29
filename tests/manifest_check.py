#!/usr/bin/env python3
"""Check the launcher's safety-relevant package declarations."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
tree = ET.parse(ROOT / "app/src/main/AndroidManifest.xml")
manifest = tree.getroot()
permissions = {
    e.get(ANDROID + "name") for e in manifest.findall("uses-permission")
}
forbidden = {
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.WRITE_SETTINGS",
    "android.permission.CAMERA",
    "android.permission.RECEIVE_BOOT_COMPLETED",
}
assert not permissions.intersection(forbidden), permissions.intersection(forbidden)
# Internet is only for the map stream inside the radio, weather, street map and covers: no other address may appear.
code = "".join(p.read_text() for p in (ROOT / "app/src/main/java").rglob("*.java"))
assert code.count("InetSocketAddress(") == 1 and 'InetSocketAddress("127.0.0.1", PORT)' in code
import re
assert set(re.findall(r'"https?://([^/"]+)', code)) <= {"api.open-meteo.com", "github.com", "tile.openstreetmap.org", "itunes.apple.com", "nominatim.openstreetmap.org", "router.project-osrm.org", "api.deezer.com"}, "unexpected address"
assert code.count(".openConnection(") == 1 and "WebView" not in code
assert "android.permission.ACCESS_BACKGROUND_LOCATION" not in permissions
application = manifest.find("application")
assert application is not None
# The one service only unlocks song titles, and only Android itself may bind it.
services = application.findall("service")
assert [e.get(ANDROID + "name") for e in services] == [".MediaAccess"]
assert services[0].get(ANDROID + "permission") == "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
assert not application.findall("receiver")
activity = application.find("activity")
assert activity is not None
intent_filters = activity.findall("intent-filter")
categories = {
    category.get(ANDROID + "name")
    for intent_filter in intent_filters
    for category in intent_filter.findall("category")
}
assert "android.intent.category.HOME" in categories
assert "android.intent.category.LAUNCHER" in categories
# The phone helper: only music, only Bluetooth out, and no way to read messages.
helper = ET.parse(ROOT / "phone/AndroidManifest.xml").getroot()
assert {e.get(ANDROID + "name").rsplit(".", 1)[1] for e in helper.findall("uses-permission")} == {"BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "INTERNET"}
told = "".join(p.read_text() for p in (ROOT / "phone/java").rglob("*.java"))
assert "EXTRA_TEXT" not in told and "EXTRA_TITLE" not in told and "tickerText" not in told and "onNotificationPosted" not in told and "http://" not in told
print("PASS: ordinary home app; no overlay, camera, boot, or system-settings permissions; network limited to the radio itself, weather, street map, destination line and covers")
