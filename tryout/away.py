#!/usr/bin/env python3
"""Downloads finished on another device, and JRWI's shows offline."""
import sys
import time
import urllib.request

from helpers import *  # noqa: F403
import helpers


def finish(**what):
    urllib.request.urlopen("http://localhost:8095/api/finish?" + "&".join(f"{k}={v}" for k, v in what.items()).replace(" ", "%20")).read()


read = 0


def ask(name, title, wanted=True, seconds=20):
    began, seen = time.time(), False
    while time.time() - began < seconds and not seen:
        listed = " | ".join(words())
        seen = "Delete" in listed and "Keep" in listed and title in listed
    print(f"RESULT {'ok ' if seen == wanted else 'BAD'} {name}: {'asked' if seen else 'not asked'} after {time.time() - began:.0f}s", flush=True)
    if seen != wanted:
        print("on screen:", words())
    shot(name.replace(" ", "-").replace(",", ""))
    global read
    log = requests()
    print("ASKED OF SERVERS", *[l[:170] for l in log[read:]], sep="\n  ")
    read = len(log)
    print("LOG", shell(f"logcat -d -v time --pid=$(pidof {APP}) | grep -vE 'HWUI|EGL|Choreo|ExoPlayer|OpenGL|CCodec|MediaCodec|Codec2|gralloc|Ashmem|InsetsSource|ImeTracker|InputMethod|ziparchive|nativeloader' | tail -45"), flush=True)
    return seen


def get(word, title, label="Delete"):
    tap("Search", exact=True)
    shell(f"input text '{word}'")
    time.sleep(2)
    shell("input keyevent ENTER")
    time.sleep(1.5)
    tap_at(*wait(title, last=True), pause=2.5)
    tap("Download", exact=True)
    print(title, "downloaded:", bool(wait(label, 60, exact=True, must=False)), flush=True)
    back(2)


def away_and_back(between, seconds=33):
    shell("input keyevent HOME")
    time.sleep(3)
    between()
    time.sleep(seconds)
    shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.MainActivity")


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
helpers.SETTINGS.update({"pref_coordinator_url": "http://10.0.2.2:8095", "pref_coordinator_token": "t"})
seed()
start("Watch Later", 60)
time.sleep(3)
ask("at the start", "Download", False, 3)
step("downloads")
get("dinghy", "Rebuilding a wooden dinghy, part 1")
get("knots", "Five knots worth knowing")
get("signed", "The station that never signed off")
tap("Home", exact=True, last=True)
tap("Switch to JRWI")
time.sleep(2)
get("sparks", "Lantern Company 1: Sparks", "Downloaded")
print("ids", [l for l in requests() if "/api/video/" in l][-6:])

step("finished elsewhere")
VIDEOS = dict(re.findall(r'\("([\w-]{11})", \d, "([^"]+)"', open("tryout/servers.py").read()))
VIDEOS = {title: vid for vid, title in VIDEOS.items()}
print(VIDEOS)
away_and_back(lambda: finish(video=VIDEOS["Five knots worth knowing"], device="Living room"))
ask("finished while away", "Five knots")
tap("Keep", exact=True)
away_and_back(lambda: finish(video=VIDEOS["The station that never signed off"], device="This phone"))
ask("kept and one marked by this phone", "Download", False, 12)
finish(video=VIDEOS["Rebuilding a wooden dinghy, part 1"], device="Living room")
ask("finished while open", "Rebuilding")
tap("Delete", exact=True, last=True, must=False)
time.sleep(4)
away_and_back(lambda: finish(post=104, device="Winchivist"))
ask("JRWI audio finished while away", "Sparks")
tap("Keep", exact=True, must=False)
crashed()

step("JRWI's shows offline")
tap("Shows", exact=True, last=True)
time.sleep(3)
shot("shows-online")
print("SHOWS online", words())
print(tree("jrwi/shows"))
offline(True)
start()
time.sleep(4)
if not find("Switch to TubeArchivist"):
    tap("Switch to JRWI")
tap("Shows", exact=True, last=True)
time.sleep(3)
shot("shows-offline")
print("SHOWS offline", words())
crashed()
print("problems:", problems)
