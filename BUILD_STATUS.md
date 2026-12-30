# Build status and handoff

Goal: a usable, lightweight personal Android head-unit launcher with accessible
day/night controls, app shortcuts, optional car diagnostics, and no disruption
to the existing reverse camera or phone connections.

Known baseline: 2014 Chevrolet Malibu, aftermarket head unit reporting model
D02022HA16, Android 11, 2 GB RAM, 32 GB storage, 1024 × 600; reverse camera and
an iPhone connection currently work. The exact vendor firmware, phone-link app,
USB adapter, and camera/vehicle interface are not identified.

Protected: original home app, reverse-camera takeover, CarPlay, steering-wheel
controls, current settings, and the user's existing vehicle data.

Completed: native Android source, a separately signed test APK, configurable
shortcuts, theme scheduling/light-sensor fallback, foreground-window brightness
controls, and an optional standard OBD-II code reader. The app does not clear
vehicle codes or change firmware.

Verification: Java logic checks cover schedule boundaries, CAN mode-03 parser
responses and uncertain/error cases. Manifest checks cover safety-relevant
permissions. Six Android 11 Robolectric tests exercised home controls, night
mode selection, readable button labels in day and night at 1024 × 600, the
car-health prompt, remembering and opening a selected phone-link app, and
release of app-window brightness when leaving the launcher. Android packaging,
APK signing, and zip alignment were checked using Google's Android build tools.
The APK has not been exercised on the user's stereo, camera, phones, or a real
OBD adapter.

Failed attempts: the x86 Android emulator could not run because the workspace
does not expose KVM; an ARM system image was rejected on the x86 host. The
Android simulation dependencies initially could not be fetched by Maven due
to the workspace proxy trust store; fetching them through the system's trusted
network route allowed the Robolectric tests to pass. A blank centered-button
label in the Android 11 simulation was reproduced, fixed, and covered by a
rendering regression check. These results do not establish behavior on the
user's stereo.

Pending: validate the actual home screen, performance, day/night switching,
brightness behavior, reverse-camera priority, existing iPhone connection,
phone-link app, and OBD behavior on the intended hardware. Direct Android Auto
without the existing adapter and Android Auto's automatic dark theme require
identifying the installed projection software/adapter. A brighter physical
backlight and a newer OS depend on the hardware and vendor firmware.

Approval/production state: no installation, default-home change, restart,
firmware change, or deployment has been performed. Any change on the car should
first be tested while parked and the original launcher retained.

Checkpoint: no pre-existing external engineering record for this launcher was
found; this status is included with the source, and is not claimed to be an
update to an existing record.

Next action: let the owner explore the interactive phone preview and collect
feedback; retain the existing launcher and request approval before any car test.

## Interactive phone preview — 2026-12-25

Created Malibu_Drive_Interactive_Preview.html in Library, version 0, based on the
existing 0.1-test launcher. The preview includes example app choices, day/night
and brightness settings, shortcuts, and explicitly simulated car-health results.
It does not connect to a car or change the APK.

Checks: JavaScript syntax and DOM interaction tests passed for theme, color,
time, brightness, shortcuts, app drawer, and sample diagnostics. A real mobile
browser render remains unverified because the available Chromium binary was
missing and browser downloads were blocked. No device was changed.

Native APK SHA-256: c7432324386796e1842a90dff3c9b5ae79a1c22ee74e0cd7c3c0ba2e406c57fa.

## Preview visual update — 2026-12-25 (after takeover)

Baseline: Source.zip SHA-256 0d6874cea9592b86d264baa821e3a2e2db9508f1971bdc1d610c6200d3bee22d (matched).
Changed: Malibu_Drive_Interactive_Preview.html only (stronger contrast, larger targets, icons,
press feedback, exact 1024x600 car-screen view plus phone layout, settings keeps scroll position).
Native Java, manifest and APK are unchanged and do NOT yet have this look.
Tests: test.sh logic and manifest checks passed. Preview clicked through in headless Chrome at
1060x700 and 390x844: shortcuts, settings, themes, accents, times, brightness, app drawer, sample
diagnostics, saved settings after reload; no page errors. Not tested on a real phone or the car.
Blocker: no Android SDK in this workspace (network blocked), so no APK build or Robolectric run.
Next: owner reviews preview; allow dl.google.com; port the look to MainActivity, load the app list
off the UI thread, run tests, build a test APK. Installing on the car still needs owner approval.

## One-tap open — 2026-12-25
Owner feedback: tapping a tile showed a list; wants it to just open.
Preview: every tile and app-drawer entry opens a demo screen directly; lists remain only in Settings.
Native: new AppMatcher (whole-name match) picks the app on first tap, list only if none matches.
AppMatcher tests passed. MainActivity wiring is NOT compiled or tested (no Android SDK).

## Settings, car check, phone notes — 2026-12-25
Preview: Settings in four tabs; example engine warning popup (labeled demo); phone/offline-map notes.
Native (NOT compiled or tested): quiet car-code check on launcher open using the last adapter read,
popup only when codes are found; on/off setting. Native settings layout not yet restyled.
Not possible from the launcher: ZLink wireless Android Auto (radio firmware/hardware), Bluetooth
contact sync/removal (radio system), downloading Google Maps offline areas (done inside Maps).
Open: ZLink version and phone Android version unknown; keep the USB device.

## ZLink tiles — 2026-12-25
Android Auto and iPhone tiles prefer the radio's own ZLink (AppMatcher; wiring not compiled). ZLink is not bundled: it is vendor firmware software.
Preview now opens in phone layout on narrow screens.

## One phone-link tile — 2026-12-25
Android Auto and iPhone tiles merged into "Car Connect". Preview tested; native and Robolectric test edits not compiled.

## Sunlight contrast — 2026-12-25
Day theme now white with black text and dark borders (preview tested; native colors not compiled). Backlight already at maximum; an app cannot exceed it.

## Open Headunit for Car Connect
Car Connect prefers Open Headunit (separate app, not bundled), then ZLink. Auto pick is not saved for this tile. Logic tests only; not compiled for Android or tried on the radio.

Car Connect now opens only Open Headunit (never ZLink); shows an install message if missing. Not compiled for Android.

If Open Headunit is missing, Car Connect opens its releases page. Not bundled. Not compiled for Android.

## Checkpoint 2026-12-25: standalone infotainment request
ACCEPTANCE: new main interface (nav, media, Bluetooth, radio, Android Auto, CarPlay, camera, settings, apps) on D02022HA16; installable APK; hardware compatibility verified on the unit; preview.
STATE: preview updated; source not compiled for Android (no SDK here, dl.google.com blocked). Nothing installed on the car.
VENDOR-DEPENDENT (assumed until inspected on unit): FM/AM tuner, Bluetooth calls, reverse camera, steering wheel keys, audio DSP, CAN, CarPlay (ZLink).
PREPARED: .github/workflows/build-apk.yml (not yet run). CI makes a throwaway test signing key per build, so a newer test APK needs the old one uninstalled.
APPROVALS: none for car changes. NEXT: owner creates empty private GitHub repo "malibu-drive"; push source; get APK from Actions.

## Checkpoint 2026-12-25 14:4x CST: first APK built
BASELINE: main db538c69686ab9a8d7682a07c0dacaa8b5eba850; GitHub Actions run 51845120677 = success.
EVIDENCE: logic + manifest tests PASS; APK compiled and apksigner verified (v2, v3). Artifact "Malibu_Drive_TEST".
NOT DONE: APK never launched on any device; Robolectric UI tests not run; download to the dev session blocked by network policy; hardware compatibility unverified; standalone radio/Bluetooth/CarPlay screens not built.
APPROVALS: source upload to this repo (yes). None for car changes.
NEXT: owner installs the APK on their phone and reports whether it opens.

## Checkpoint 2026-12-25 ~14:50 CST: app feature pass
CHANGES: Radio tile; tabbed Settings; Bluetooth settings and CarPlay (ZLink) rows; Car Connect stays Open Headunit only; preview matched.
EVIDENCE: CI logic + manifest tests and 9 Robolectric screen tests PASS (commit 2a753240); APK built. Preview click-through PASS.
NOT VERIFIED: APK never run on a device; nothing checked on the head unit (radio app, CarPlay, camera, steering keys, CAN, OBD adapter, Open Headunit).
NOT BUILT: own FM/AM tuner, call screen, camera view (need vendor interfaces, unconfirmed); live map tile (needs owner's Maps key).
APPROVALS: none for car changes.
NEXT: owner downloads latest APK from Actions and installs on phone, later on radio.
UPDATE: run 51846447235 (commit aa5f316a) = success, latest APK. Earlier run 51846140150 failed only on a Maven 429 download limit.

## Checkpoint 2026-12-25 ~15:15 CST
EVIDENCE: run 51848150509 = success. APK installed on an Android 11 emulator at 1024x600; every control tapped; no crash or ANR. Latest APK is this run's artifact.
LIMITS: emulator has no radio app, ZLink, Open Headunit, OBD adapter or car hardware; speed not measured.
FIRMWARE: searched again; no official or board-verified image or tested recovery found. Forum files are unverified; an XDA report describes a same-build unit that stayed dead after flashing. No flashing.
NEXT: owner installs the APK on the radio while parked, choosing "Just once" at the home-app prompt.

## Checkpoint 2026-12-25 17:30 CST: glass look
BASELINE: fb45d34, run 51862939990 = success; release "latest" updated 23:24:52Z.
CHANGES: glass panels; separate Android Auto (Open Headunit only) and iPhone (ZLink) buttons; automatic night at sunset (approximate, central US, no location used); Day/Night tap holds until next sunrise or sunset; Android settings access; song titles, Google Maps next turn and ZUS alert banner through notification access; Car health opens the ZUS app when installed.
EVIDENCE: logic and manifest tests, 17 screen tests, emulator tap-through at 1024x600 with no crashes; day and night screenshots viewed.
NOT VERIFIED ON THE RADIO: this build; ZUS app and adapter pairing; whether ZLink shares song info; Maps turn text from a real route; Open Headunit without the USB device; speed.
NOT POSSIBLE FROM THE LAUNCHER: showing the live Android Auto or CarPlay map inside the home screen.
PRODUCTION STATE: an earlier build is on the radio. APPROVALS: owner installs it himself.
NEXT: owner installs this build and turns on Settings > Phone & maps > Show songs, directions and car alerts.

## Checkpoint 2026-12-25 18:05 CST: full audit
BASELINE: 1f4ac74, run 51867046802 = success; release "latest" updated from it (version 0.2-test).
CORRECTION: emulator runs before this one were really 640x600, not 1024x600 (Android capped the size override). Fixed with a larger profile; the test now fails if the picture is not 1024x600.
FIXED: three or more engine codes were silently ignored by the automatic check; wrong factory time zone could swap day and night; Android Auto/iPhone/ZUS found by package; music controls act on the shown player, real play/pause symbol, card opens the playing app; ended alerts and routes clear, closed alerts stay closed; offline map downloads no longer look like a route; pop-ups follow night mode and close on Home; Back on the home screen; no restart when devices are plugged in; layout fixed at 1024 units; long song names; All apps refreshes; night brightness default 60%.
EVIDENCE: 22 screen tests, logic tests (four-code reply), emulator tap-through with a stand-in app: song shown, pause/play reached it, alert shown and closed. About 20 MB memory on the emulator.
NOT VERIFIED ON THE RADIO: everything vendor-dependent (ZLink, Open Headunit, radio, camera, ZUS adapter, real Maps route, speed).
KNOWN COSMETIC: bottom edge of the Home pill in Settings is slightly clipped.
NEXT: owner installs from the release while parked.

## Checkpoint 2026-12-25 18:45 CST: Android Auto song and directions
BASELINE: 93cf770, run 51870843775 = success; release "latest" updated from it (0.4-test).
ON THE RADIO (owner photo and video): 0.2-test runs, night mode correct; Android Auto connects through Open Headunit.
CORRECTION: phone directions CAN reach the home screen. Open Headunit 4.2.2 (GitHub build) shares them with chosen apps. The live map picture still cannot.
CHANGES: package is now com.malibudrive.home, so it installs beside the old one and offers to remove it; direction card; song cover art; card says when song access is off.
EVIDENCE: 23 screen tests; emulator end to end using Open Headunit's documented broadcast, a stand-in player, and removal of a stand-in old version.
NOT VERIFIED ON THE RADIO: real song and directions from Open Headunit.
NEXT: owner installs, turns on "AA now playing on media session" and "Share navigation with apps" in Open Headunit.

## Checkpoint 2026-12-25 20:45 CST: live Android Auto map
BASELINE: 53f7361, run 51883389511 = success; release "latest" updated from it (0.5-test).
CHANGES: LiveMap plays Open Headunit's second-screen H.264 stream from 127.0.0.1:5000 inside the map card, only while the home screen is in front; next turn sits on top; normal card returns when the stream ends. INTERNET permission added for that one local address (checked by manifest_check.py).
CRASH: one earlier emulator run (867d607) crashed once on the main thread, no trace kept. Suspected cause: notification access withdrawn while connecting; guarded. Not seen in the two full runs since, including 25 rapid restarts.
EVIDENCE: 24 screen tests; emulator end to end with a sample stream: shown, survives Settings, clears on stop.
NOT VERIFIED ON THE RADIO: whether the phone keeps sending the second map while Android Auto is behind the home screen; decoder load; song names.
OWNER SETUP in Open Headunit: Graphics > Displays > Second Android Auto screen > Network stream. Advanced > Audio > AA now playing on media session.
NOTE: each build has its own signing key, so the installed copy must be uninstalled first (Settings > Screen > Uninstall Malibu Drive).

## Checkpoint 2026-12-25 22:15 CST: 0.6
OWNER REPORT: 0.5 on the radio with both Open Headunit switches reportedly set: no map, no song ("Android Auto, Connected").
BASELINE: 045baba, run 51893564844 = success; release "latest" updated from it.
FIXED: decoding instructions (SPS/PPS) that arrive apart from the key picture were dropped, leaving no map. Rejoins if no key picture comes in 9 s; switches to the software decoder if the hardware one gives nothing.
ADDED: map and music cards say what is missing while Android Auto is connected. Package is now com.malibudrive.radio, so it installs beside 0.4/0.5 and offers to remove them.
EVIDENCE: 25 screen tests; emulator with the stream in Open Headunit's order; reason texts checked with a stand-in Open Headunit.
OPEN: the cause on the owner's radio is NOT confirmed. The song problem has no fix in 0.6, only a clearer message.
NEXT: photo of the 0.6 home screen with Android Auto connected; the map card text decides the next step.

## Checkpoint 2026-12-26 01:05 CST: 0.7
OWNER PHOTO (0.6, 00:30): "Map is off", music card "Android Auto / Connected", play symbol stopped, map card black.
FOUND: Open Headunit's media card says "Android Auto / Connected" from service start, before any phone connects. Confirmed with the real 4.2.2 on an emulator (its state reply says connected=false). A live session normally shows as playing. LIKELY, not proven: no live Open Headunit session while the home screen was showing.
BASELINE: 42171ba, run 51911231858 = success; release "latest" updated from it (0.7-test, package com.malibudrive.drive).
CHANGES: asks Open Headunit for its real connection state and shows it with the reason a session ended; empty map surface kept transparent so it cannot cover the card in black; map button sizes to its message.
EVIDENCE: 26 screen tests; emulator pass; real Open Headunit 4.2.2 check (run 51910521147).
NEXT: owner installs 0.7, connects through the Android Auto button, leaves with the Home icon only, sends a photo.

## Checkpoint 2026-12-26 10:35 CST: 0.8
OWNER VIDEO/PHOTOS (0.7): phone IS connected through Open Headunit (the 0.7 "not connected" theory was wrong). Song shown at 10:11, missing again at 10:18. Live map never shown: port 5000 refuses while connected.
FOUND by reading Open Headunit 4.2.2 (not proven on the radio): on connecting, it writes its stand-in text over song info that may already have arrived, and waits for the next song. Its song notification is not affected.
BASELINE: ec6077a, run 51974312030 = success; release "latest" updated from it (0.8-test, package com.malibudrive.auto).
CHANGES: song, artist, cover and play state fall back to that notification. Map text now "No live map from the phone yet".
OPEN: live map. Either the second screen setting is off, or the phone never opens the second display. Waiting for a photo of Open Headunit's Displays page.
PENDING OWNER APPROVAL: one permanent signing key as a private GitHub secret, so updates install over the old copy and keep its switches.

## Checkpoint 2026-12-26 10:55 CST: 0.9
OWNER ASKED: weather and location on the home screen.
BASELINE: f5df03e, run 51976421780 = success; release "latest" updated from it (0.9-test, package com.malibudrive.main). Includes the 0.8 song fix.
CHANGES: temperature and nearest town in the header; tap for details. Town lookup is offline (GeoNames, CC BY 4.0). Weather from Open-Meteo with a position rounded to 0.1 degree, only while the home screen is in front; last reading shown up to 3 hours.
EVIDENCE: 27 screen tests; emulator with a set position showed the right town and a real weather answer.
NOT VERIFIED ON THE RADIO: whether it has a working GPS antenna; weather while driving needs the radio online.
OPEN: live map (waiting for the Displays page photo). PENDING OWNER APPROVAL: permanent signing key.

## Checkpoint 2026-12-26 11:50 CST: 1.0
OWNER ASKED: music shown like his phone's big-picture player, in the same spot.
BASELINE: 62932c8, run 51982569899 = success; release "latest" updated from it (1.0-test, package com.malibudrive.one). Includes 0.8 song fix and 0.9 weather.
CHANGES: cover fills the music card with song, artist, moving progress and round buttons on top; purple card with a note when no cover comes.
EVIDENCE: 28 screen tests; emulator pass with a made-up cover.
NOT VERIFIED ON THE RADIO: whether his phone sends the cover (the 10:11 photo showed a song name without one). Android Auto has no like or shuffle for other apps, so those buttons are left out.
OPEN: live map (waiting for the Displays page photo). PENDING OWNER APPROVAL: permanent signing key.

## Checkpoint 2026-12-26 14:00 CST: 1.1
OWNER PHOTO (1.0, 12:56): weather, town, song, artist and length work on the radio. No cover, time stuck at 0:00 with a play symbol, map only a drawing.
OWNER ASKED: full screen with swipe-down for notifications, and the clock back.
BASELINE: ebfd27a, run 51998246138 = success; release "latest" updated from it (1.1-test, package com.malibudrive.home2, sha256 b0022c49...).
CHANGES: OpenStreetMap street map follows the car (squares kept on the radio, 30 days); shared directions sit on it; cover looked up by song and artist (Apple Music search) when none is sent; radio sound decides play or pause when no position is sent, and the bar hides instead of standing at 0:00; full screen; clock.
SENT OUT: song and artist name (Apple), map squares on screen (OpenStreetMap), position rounded to 0.1 degree (Open-Meteo).
EVIDENCE: 31 screen tests; emulator: real streets drawn and moving, real cover for "Thug / Slim Thug" found, swipe opens notifications and the bar leaves again.
NOT VERIFIED ON THE RADIO: 1.1 itself; whether the maker's own top bar obeys full screen; map while driving needs internet for new streets.
OPEN: the phone's own live Google map. PENDING OWNER APPROVAL: permanent signing key.

## Checkpoint 2026-12-26 15:22 CST: 1.2
OWNER PHOTOS (1.1): full screen, clock, weather, street map, GPS direction, song, artist and moving time work on the radio. Cover card was black, song came late, directions never arrived, map had no streets with the hotspot off, music card opened a list of apps.
FOUND: Open Headunit shares directions with a chosen package name, and every build here has a new name, so the choice is lost on each install. The second screen stream (port 5000) does not depend on the package name and needs no radio internet.
BASELINE: 7a61ec9, run 52008106214 = success; release "latest" updated from it (1.2-test, package com.malibudrive.home4, sha256 a9a1a04a...).
CHANGES: map turns with the car; turn, arrival and road line on the map (line from Nominatim + OSRM, only when its length agrees with the phone's within 8%); blank covers replaced; last song shown until a new one; full-screen player; brighter colours; one-time help for the phone's own map and directions.
SENT OUT, NEW: destination address (Nominatim) and start/end position (OSRM), only when directions are shared and the radio is online.
EVIDENCE: 35 screen tests; emulator pass including a real road line and the real cover for the owner's song in place of a black one.
NOT VERIFIED ON THE RADIO: 1.2 itself, whether the phone opens the second screen, whether it shares the address.
KNOWN: street names turn with the map and can be upside down. A GitHub secret cannot be written from this workspace, so the permanent signing key needs another home.

## Checkpoint 2026-12-26 18:20 CST: 1.5
OWNER: 1.2 on the radio shows heading-up map, real cover, moving time. Asked for faster covers taken from Android Auto, tidier All apps, offline GPS, a start-up clip of his own car. Rejected two clips (generic car; flat cut-out).
CHANGES SINCE 1.2: later cover from the phone is no longer ignored; two cover sources at once; same-shape icons; Offline GPS opens HERE WeGo; "Show my route" setup and a check of what the phone sends; start-up clip made from the owner's photos (photos themselves are not in this public repo).
NOT VERIFIED ON THE RADIO: anything after 1.2. OPEN: phone's own map and directions need two switches in Open Headunit.

## Checkpoint 2026-12-26 19:20 CST: 1.6
Start-up clip replaced with the video the owner supplied (3 s, fitted to 1024x600). Nothing else changed since 1.5.

## Checkpoint 2026-12-26 20:20 CST: 1.7, full audit
FIXED: an idle radio player could hide the phone's song; old directions could outlive Android Auto; the map redrew while parked and speed could stay stale; Home rebuilt the whole screen and cut the start-up clip; pop-ups could cover the clip or appear in Settings; only one old version offered per start; dead "Music" setting; icons redrawn on every opening; cover look-ups without internet never slowed down; refusing location twice was a dead end; clip now also detects deep sleep.
ADDED TESTS: Home during the clip, two players at once, 40 redraws with a memory limit, 4500 random touches.

## Checkpoint 2026-12-27 10:00 CST: 1.8
OWNER PHOTOS (1.7): THE PHONE'S OWN GOOGLE MAP AND SHARED DIRECTIONS NOW WORK ON THE RADIO. Our turn and arrival bars sat on top of the phone's own; the sides of its picture were cut; no song picture with the hotspot off; tapping the map did not go straight to Android Auto.
CHANGES: no own bars over the phone's map; wider map card, whole picture shown; map and dock button open the running projection screen directly; a song sent again without its picture keeps the good one; the card says what picture the phone sent when there is none; cover search uses the first artist.

## Checkpoint 2026-12-27 10:15 CST: 1.9
OWNER ASKED: work with an iPhone through ZLink too. FOUND (public projects and issue reports): ZLink broadcasts com.zjinnova.zlink with status and phoneMode; its media session has been reported empty, with no song, picture or notification, and no shared map.
CHANGES: with CarPlay on, the card shows the iPhone, its buttons go to ZLink, and card and Navigate open CarPlay; Android Auto stays separate and goes first. If this radio's ZLink does share a song, the card shows it by itself.
NOT VERIFIED ON THE RADIO: whether its ZLink sends these messages.

TESTED AND RELEASED 1.9 (12-27): run 52135515339 success, 39 tests, emulator PASS incl. iPhone card on/off, memory 22/35/35/32 MB, sha256 b9093157…, com.malibudrive.home11. NOT INSTALLED ON THE RADIO YET. NEXT: owner installs, sends one photo with the iPhone connected and one with Android Auto and hotspot off.

## Checkpoint 2026-12-29 12:30 CST: 2.0
OWNER PHOTOS (12:08 to 12:11, on the radio): the phone's Google map with directions plays in the card; owner wants it sharper. Music card says "Android Auto / Press play to start your music", so no song reached the launcher. After any button the map card says "No internet. Tap to use your phone's map".
FOUND, MAP: every pause closed the stream. Joining again needs a full picture, which Open Headunit 4.2.2 asks the phone for at most every 5 s; a request made too early is dropped and our own retry came after 9 + 3 s.
FOUND, PICTURE: the stream size is an Open Headunit setting; its default is 800x480.
FOUND, SONG: NOT CONFIRMED. Either Android left the notification reader switched on but not running (nothing restarted it), or the phone had sent no song.
CHANGES: one map view for the whole run; decoding continues 45 s behind other screens (not behind Android Auto or CarPlay); last picture stays up to 15 s while joining again, with a note; quicker retries; one decoder at a time; day colours lifted; reader restarted by itself and missed songs picked up; the card and the check say why there is no song; setup help names Stream size 1280x720. Package com.malibudrive.home12.

START-UP CLIP (2.0): a radio that sleeps and closes the launcher now still counts as a start; the video gets up to 10 s to open and one second try. Owner's message was unclear on whether it plays.
FOUND BY THE NEW TEST, also in 1.9 and before: after a broken link the old picture count made the player quit every rejoin at once ("no picture came out") until the screen was changed. Fixed; four broken links in a row rejoined on the emulator, 800x480 and 1280x720.

TESTED AND RELEASED 2.0 (12-29): run 52602200362 success (28b6c27), 41 screen tests, emulator PASS, sha256 c7098018…, com.malibudrive.home12. Also fixed: the map could run seconds late after a busy moment; now only the newest picture is drawn. NOT INSTALLED ON THE RADIO YET.
NEXT: owner installs while parked, turns the two switches on again (song names in Android settings; Share navigation with apps > Malibu Drive), sets Stream size 1280x720, reconnects. OPEN: song cause unconfirmed; does the start-up clip play when the radio turns on.

## Checkpoint 2026-12-29 14:45 CST: 2.1
OWNER PHOTOS (2.0 on the radio, 14:37): map sharp at 1280x720, song, cover and time shown. Speed sign cut at the right edge.
FOUND: our 1.53:1 card trimmed about 3% off each side of the phone's 16:9 picture. CHANGES: map card wider, picture never trimmed; emulator checks both edges. Package com.malibudrive.home13.

## Checkpoint 2026-12-29 16:00 CST: 2.2 (2.1 changes included)
OWNER, 2.0 on the radio: song pictures often missing ("Standing in Kitchen", Yo Gotti); video shows black twice on the way home from Android Auto.
FOUND: (1) screen: the system fades the last app out before our screen slides in, about 5 frames of black. (2) map card: about 7 frames of plain black from the new stream before the first real picture. (3) covers: the phone often sends none (Spotify developers' forum has the same report); our look-up needed the exact title, and this one differs by "the".
CHANGES: own window animations, whole from the first frame; map revealed only once a real picture is there, faded in over the last one; title match without small words; artist picture when the song has none; the phone's covers are kept for the next time. Look-up answers for this song were not checked live (blocked), only with samples in the real format.
TESTS: first full run froze once (ANR) in the random touches on a slow machine, right by a crash of Android's own app chooser; the same touches four times plus others (13,500) ran clean. The test now records the reason of any freeze.
TESTED AND RELEASED 2.2: run 52616312055 success (8bf5323), 42 screen tests, emulator PASS, sha256 35c08cc9…, com.malibudrive.home14. NOT INSTALLED ON THE RADIO YET. Owner also asks about Google Maps spinning in Android Auto (Open Headunit sends the radio's GPS by default).

## Checkpoint 2026-12-29 16:45 CST: 2.3 and the phone helper
OWNER, 2.2 on the radio (15:56): speed sign whole; still no song picture; it does show inside Android Auto. Uses the USB device, no hotspot wanted.
FOUND: that picture is painted by the phone into the main Android Auto video, which only Open Headunit receives. What Android Auto shares by name for the card often has none. With the USB device the phone and radio share no network; Bluetooth is the only direct way.
CHANGES: new app "Malibu Song Helper" for the phone (phone/, com.malibudrive.phone): takes the picture from the playing app and sends it over Bluetooth LE, or classic Bluetooth when paired, only while Android Auto reports a car. The radio (PhoneSong.java) only listens. Songs without a picture are remembered and looked up when there is internet. Package com.malibudrive.home15.
EVIDENCE: two Android 14 emulators with shared virtual Bluetooth: picture on the radio, 0.3 s transfer, found again after Bluetooth off and on.
NOT VERIFIED: the real radio's Bluetooth (some radios give apps none; the card in Settings then says so), the owner's phone, Android 11 radio side, range beside the USB device.
TESTED AND RELEASED 2.3 + helper 1.0: run 52629497232 success (b45bb63), 43 screen tests, emulator PASS, Bluetooth pair test PASS. sha256 app 6dd7a63e…, helper af00e74d…. NOT INSTALLED on the radio or the phone yet. NEXT: owner installs both; the line Phone helper in Settings > Phone & maps tells whether this radio lets apps use Bluetooth.

## Checkpoint 2026-12-29 20:10 CST: 2.4 and helper 1.1
OWNER, 2.3 on the radio (19:47 to 20:00): the helper APK failed to open on the RADIO ("problem parsing the package"); it needs Android 10, the launcher only 8, so this radio most likely runs Android 8 or 9 although it says 11. Not proven; Settings now shows the Android level. No song at all from Android Auto at 19:51, song and picture there at 19:53, source unknown. Wants pictures faster, and the map's words and numbers larger.
FOUND: 2.3 used an LE channel that exists only from Android 10, so on an older radio only the paired way could work.
CHANGES: helper 1.1 (com.malibudrive.phone2) also offers a GATT line for older radios; song name comes from the helper when Android Auto sends none; smaller pictures, retries after 2 s; cover shade stronger under the time. Turn, street and arrival drawn large over the phone's own small ones when directions are shared (covers lane hints and the "then" turn). Package com.malibudrive.home16.
2.5 and helper 1.2 (home17, phone3) replace 2.4: the helper stays on through gaps up to 90 s, tiny picture first, the radio notices a silent line after 26 s.
Pair tests of 2.5 PASS both ways: new song's small picture after 1.5 to 3.4 s, sharp one 3 s later (emulators).
TESTED AND RELEASED 2.5 + helper 1.2: run 52664368527 success (39bece9), 43 screen tests, emulator PASS, pair tests PASS. sha256 14d559be… / b2bbb824…. NOT INSTALLED yet. OPEN: the radio's Android level and whether apps may use its Bluetooth (Settings > Phone & maps > Song pictures from your phone).
