#!/usr/bin/env python3
"""Setting the app up from nothing, as someone who has just installed it."""
import time

from helpers import *  # noqa: F403


def fields():
    return [middle(n) for n in nodes() if n.get("class") == "android.widget.EditText"]


def fill(index, text):
    places = fields()
    if index >= len(places):
        print(f"MISSING field {index}. On screen: {words()}", flush=True)
        problems.append(f"field {index}")
        shot("missing-field")
        return
    tap_at(*places[index], pause=0.6)
    shell(f"input text '{text}'")
    time.sleep(1)


step("set up from nothing")
stop()
shell(f"pm clear {APP}")
shell("cmd connectivity airplane-mode disable")
time.sleep(6)
start()
time.sleep(2)
shot("fresh-welcome")
tap("Continue", exact=True)
time.sleep(2)
shot("fresh-after-welcome")
if find("Not now", exact=True):
    tap("Not now", exact=True)
shot("fresh-servers")
tap("Add server", exact=True, last=True, must=False)
time.sleep(1.5)
fill(0, "http://10.0.2.2:8096")
shot("fresh-add-server")
hide_keyboard()
tap("Connect", exact=True, must=False)
time.sleep(5)
shot("fresh-users")
if not tap("Marlow", must=False, seconds=6):
    tap("Add user", must=False, seconds=4)
time.sleep(2)
shot("fresh-login")
places = fields()
if len(places) > 1:
    if "Marlow" not in " ".join(words()):
        fill(0, "Marlow")
    fill(1, "made-up")
elif places:
    fill(0, "made-up")
hide_keyboard()
tap("Login", exact=True, last=True, must=False)
time.sleep(6)
if find("Allow", exact=True):
    tap("Allow", exact=True)
shot("fresh-home-without-ta")
print("on screen:", words()[:20])
crashed()
for tab in ("Channels", "Downloads", "Home"):
    tap(tab, exact=True, last=True, must=False, seconds=5)
    time.sleep(1)
    shot(f"fresh-{tab.lower()}-without-ta")
tap("Search", exact=True, must=False, seconds=4)
time.sleep(1)
shot("fresh-search-without-ta")
back(2)
start()
crashed()
tap("Connect", exact=True, must=False, seconds=6)
time.sleep(1.5)
shot("fresh-ta-settings")
fill(0, "http://10.0.2.2:8000")
fill(1, "ta-token")
hide_keyboard()
tap("Connect", exact=True, last=True, must=False)
time.sleep(4)
shot("fresh-ta-connected")
back()
start("Latest videos", 40)
time.sleep(3)
shot("fresh-home-with-ta")
tap("Settings", exact=True)
time.sleep(1.5)
scroll(700)
shot("fresh-settings")
tap("JRWI archiver", must=False, seconds=6)
time.sleep(1.5)
shot("fresh-jrwi-settings")
if len(fields()) > 1:
    fill(0, "http://10.0.2.2:8090")
    fill(1, "jrwi-token")
    hide_keyboard()
    tap("Connect", exact=True, last=True, must=False)
    time.sleep(4)
    shot("fresh-jrwi-connected")
back(2)
start()
time.sleep(2)
if tap("Switch to JRWI", must=False, seconds=6):
    time.sleep(3)
    shot("fresh-jrwi-home")
crashed()

step("on its side, and in the light")
shell("cmd uimode night no")
time.sleep(2)
shot("light-jrwi-home")
tap("Switch to", must=False, seconds=6)
time.sleep(2)
shot("light-ta-home")
tap("Channels", exact=True, last=True, must=False, seconds=6)
time.sleep(1.5)
shot("light-ta-channels")
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(3)
shot("wide-ta-channels")
tap("Home", exact=True, last=True, must=False, seconds=6)
time.sleep(1.5)
shot("wide-ta-home")
tap("Switch to JRWI", must=False, seconds=6)
time.sleep(2)
shot("wide-jrwi-home")
shell("settings put system user_rotation 0; cmd uimode night yes")
time.sleep(2)
crashed()
print("problems setting up:", problems)
