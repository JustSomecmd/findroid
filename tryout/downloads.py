#!/usr/bin/env python3
"""The Downloads page: each channel's and show's banner across it, opening to a list."""
import sys
import time

from helpers import *  # noqa: F403
import helpers


def open_page(word, title):
    tap("Search", exact=True)
    shell(f"input text '{word}'")
    time.sleep(2)
    shell("input keyevent ENTER")
    time.sleep(2)
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 111")
        time.sleep(1.5)
    tap_at(*wait(title, last=True), pause=3)


def download(word, title, done, jrwi=False):
    try:
        for _ in range(4):
            if find("Watch Later"):
                break
            back()
            if APP not in shell("dumpsys activity activities | grep topResumed"):
                start("Watch Later", 60)
        if jrwi:
            tap("Switch to JRWI")
            time.sleep(2)
        open_page(word, title)
        if not tap("Download", exact=True, must=False, seconds=6):
            tap("Download, to read")
        print(title, "downloaded:", bool(wait(done, 60, exact=True, must=False)), flush=True)
    except SystemExit as e:
        print("could not download", title, e, flush=True)


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
shell("cmd uimode night yes")
helpers.SETTINGS["pref_accent_color"] = "sky"
seed()
def home(name):
    stop()
    start("Watch Later", 60)
    time.sleep(3)
    shot("ta-home" + name)
    tap("Switch to JRWI")
    time.sleep(5)
    shot("jrwi-home" + name)


def times():
    return [w for w in words() if ":" in w and any(c.isdigit() for c in w)][:6]


def controls():
    if not find("Hide player controls", True):
        tap_at(300, 330, pause=0.8)



def look(show, what):
    with open(f"{MOCK}/look-{show}", "w") as file:
        file.write(what)


def colours(when):
    text = shell(f"cat {DATA}/shared_prefs/jrwi_show_poster_colors.xml")
    kept = {n: "#%06X" % (int(v) & 0xFFFFFF) for n, v in re.findall(r'<int name="([\w-]+)\.color" value="(-?\d+)"', text)}
    print("COLOURS", when, "|", kept, flush=True)
    return kept


def jrwi():
    stop()
    start()
    if not find("Switch to TubeArchivist"):
        tap("Switch to JRWI", seconds=40)
    time.sleep(6)


step("downloads")
start("Watch Later", 60)
for word, title in (("dinghy", "Rebuilding a wooden dinghy, part 1"), ("knots", "Five knots worth knowing"),
                    ("chisel", "Sharpening a chisel in a minute"), ("dinghy", "Rebuilding a wooden dinghy, part 2")):
    download(word, title, "Delete")
back(3)
start("Watch Later", 60)
tap("Downloads", exact=True, last=True, pause=4)
shot("ta-cards")
tap("2 more", must=False, pause=3)
shot("ta-open")
scroll(700)
time.sleep(1)
shot("ta-open-scrolled")
tap("Show less", must=False, pause=3)
shot("ta-folded")
crashed()
step("JRWI's menus have nothing of playlists or sharing")


def held(title, name):
    x, y = find(title) or wait(title)
    shell(f"input swipe {x} {y} {x} {y} 900")
    time.sleep(2.5)
    shot(name)
    listed = words()
    print(name, listed[-12:])
    bad = [w for w in ("Save to playlist", "Watch Later", "Save to Watch Later", "Share", "Mark watched", "Mark as watched", "Move to topic") if w in listed]
    ok = "Add to queue" in listed or "Play next" in listed or "Remove from the play queue" in listed or "queue" in " ".join(listed)
    print("RESULT", "ok " if ok and not bad else "BAD", name, bad, flush=True)
    if bad or not ok:
        problems.append(name)


stop()
start()
if not find("Switch to TubeArchivist"):
    tap("Switch to JRWI", seconds=40, pause=4)
open_page("salt", "Tide Tables 3: The Salt Road")
back(2)
time.sleep(1)
if not find("Tide Tables 3: The Salt Road"):
    tap("Shows", exact=True, last=True, pause=3)
    tap("Tide Tables", pause=4)
    scroll(500)
held("Tide Tables 3: The Salt Road", "jrwi-held")
tap("Add to queue", exact=True, must=False, seconds=4, pause=2)
stop()
start()
if not find("Switch to JRWI"):
    tap("Switch to TubeArchivist", seconds=40, pause=3)
for _ in range(3):
    if find("Play queue"):
        break
    scroll(500)
shot("queue-card")
tap("Play queue", must=False, seconds=6, pause=3)
held("Tide Tables 3: The Salt Road", "jrwi-in-the-queue")
back()
tap("Playlist options", exact=True, must=False, seconds=4, pause=1.5)
shot("queue-menu")
print("RESULT", "ok " if "Save as a playlist" not in words() else "BAD", "nothing to save as a playlist", words()[-6:], flush=True)
stop()
step("colours")
look("company", "logo")
jrwi()
stop()
with open("/tmp/picked.xml", "w") as file:
    file.write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map><int name=\"tide.main\" value=\"-14728636\" /></map>")
put("/tmp/picked.xml", f"{DATA}/shared_prefs/jrwi_show_colors.xml")
look("tide", "red")
jrwi()
colours("tide's main colour picked by hand, and its first poster back")
tap("Shows", exact=True, last=True, pause=4)
shot("shows-picked")
tap("Home", exact=True, last=True, pause=2)
print(words()[:20])
tap_at(150, 210, pause=3)
print(words()[:30])
tap("ettings", must=False, seconds=6, last=True, pause=4)
for _ in range(9):
    if find("Show colors", exact=True) and find("Tide Tables"):
        break
    scroll(900)
shot("settings")
places = [n for n in nodes() if (n.get("content-desc") or n.get("text")) == "Main"]
print("main swatches:", len(places))
for n in nodes():
    if n.get("text") == "Tide Tables":
        row = middle(n)[1]
        places = [p for p in places if abs(middle(p)[1] - row) < 150]
if places:
    tap_at(*middle(places[0]), pause=2)
    shot("dialog")
    tap("Automatic", exact=True, last=True, must=False, seconds=5, pause=4)
colours("back to automatic")
shot("settings-after")
crashed()
print("problems:", problems)
