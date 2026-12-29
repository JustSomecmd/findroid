#!/usr/bin/env python3
"""A downloads card opening and folding, slowed down, in pictures: the foot, the card and what's under it as one."""
from kit import *  # noqa: F403

GROUP = "Tide Tables"


def jrwi(tab=None):
    stop()
    start()
    if not find("Switch to TubeArchivist"):
        tap("Switch to JRWI", seconds=40, pause=2)
    if tab:
        tap(tab, exact=True, last=True, pause=4)


def get(word, title, audio=False):
    jrwi()
    open_page(word, title)
    if audio:
        tap("Audio", exact=True, last=True, must=False, seconds=4)
    if not tap("Download", exact=True, must=False, seconds=5):
        problems.pop()
        tap("Download, to read")
    for _ in range(20):
        if find("Downloaded", True) or find("Delete", True) or find("Remove", False):
            break
        time.sleep(1)
    print(title, "downloaded", flush=True)


def more_line():
    """The line at a card's foot that opens the rest, such as 6 more."""
    return next((middle(n) for n in nodes() if re.fullmatch(r"\d+ more", n.get("text") or "")), None)


def filmed(name, what, seconds=4, then=""):
    """Films the screen while [what] is tapped, and [then] done, and keeps a picture every 0.2 s of it."""
    place = what if isinstance(what, tuple) else find(what)
    shell("rm -f /sdcard/fold.mp4")
    film = subprocess.Popen(["adb", "shell", f"screenrecord --time-limit {seconds} /sdcard/fold.mp4"])
    time.sleep(1.2)
    shell(f"input tap {place[0]} {place[1]}; {then}".rstrip("; "))
    film.wait()
    time.sleep(1)
    adb("pull", "/sdcard/fold.mp4", f"/tmp/{name}.mp4")
    subprocess.run(f"rm -rf /tmp/{name}; mkdir -p /tmp/{name}; ffmpeg -loglevel error -i /tmp/{name}.mp4 -vf fps=5,scale=216:-1 "
                   f"/tmp/{name}/%02d.png && ffmpeg -loglevel error -y -pattern_type glob -i '/tmp/{name}/*.png' -vf tile=10x2 -frames:v 1 -q:v 4 {SHOTS}/{name}.jpg", shell=True)
    path = f"{SHOTS}/{name}.jpg"
    if os.path.exists(path):
        with open(path, "rb") as file:
            data = base64.b64encode(file.read()).decode()
        for i in range(0, len(data), 3000):
            print(f"SHOT film-{name} {data[i:i + 3000]}", flush=True)
    else:
        print("NO FILM", name, flush=True)


setup()
step("downloads")
get("lighthouse", "Tide Tables 1: The Lighthouse")
get("lighthouse", "Tide Tables 1: The Lighthouse", audio=True)
get("water", "Tide Tables 2: Low Water", audio=True)
get("salt", "Tide Tables 3: The Salt Road", audio=True)
get("finale", "Notes before the finale")
get("harbour", "Harbour at night, three paintings")
get("beacons", "Rolled 1: Beacons", audio=True)
get("ebb", "Rolled 2: Ebb", audio=True)
get("sparks", "Lantern Company 1: Sparks", audio=True)
get("january", "Schedule for January")
get("pitch", "Bright Lanterns, the pitch")
problems.clear()

step("slowed down")
shell("settings put global animator_duration_scale 4")
time.sleep(1)
jrwi("Downloads")
shot("downloads")
filmed("open", more_line())
opened = False
for _ in range(6):
    opened = opened or "Show less" in words()
    scroll(500)
result(opened, "it opens")
for _ in range(4):
    scroll(-900)
for _ in range(6):
    if find("Show less"):
        break
    scroll(300)
shot("before-fold")
filmed("fold-near", "Show less")
shot("folded")
result(bool(more_line()) and bool(find(GROUP, True)), "it folds")

step("from the page's foot")
tap_at(*more_line(), pause=4)
for _ in range(6):
    scroll(900)
shot("at-the-foot")
for _ in range(6):
    if find("Show less"):
        break
    scroll(-300)
shot("before-fold-far")
filmed("fold-far", "Show less")
shot("folded-far")
listed = nodes()
result(bool(find(GROUP, True, among=listed)) and bool(more_line()), "back at its name")

step("from the page's foot with a finger on it, which went behind the second video before")
for name, move in (("far-finger-down", "540 700 540 1100"), ("far-finger-up", "540 1300 540 900")):
    tap_at(*more_line(), pause=4)
    for _ in range(6):
        scroll(900)
    for _ in range(6):
        if find("Show less") and not find(GROUP, True):
            break
        scroll(-150)
    shot("before-" + name)
    filmed("fold-" + name, "Show less", seconds=5, then=f"input swipe {move} 1500")
    time.sleep(2)
    shot("after-" + name)
    result(not find("Show less"), "folded with a finger on it: " + name, words()[:12])
    for _ in range(4):
        scroll(-900)

step("a finger on the page while it folds, and tapped again while it moves")
tap_at(*more_line(), pause=4)
for _ in range(6):
    if find("Show less"):
        break
    scroll(300)
# The videos have to go behind the card's foot, not behind its second video, and the name comes back
filmed("fold-finger-up", "Show less", then="input swipe 540 1500 540 1200 900")
time.sleep(2)
result(not find("Show less"), "folded all the same", words()[:12])
for _ in range(4):
    scroll(-900)
tap_at(*more_line(), pause=4)
for _ in range(6):
    if find("Show less"):
        break
    scroll(300)
filmed("fold-finger-down", "Show less", then="input swipe 540 900 540 1300 900")
time.sleep(2)
listed = nodes()
result(not find("Show less", among=listed) and bool(find(GROUP, True, among=listed)), "back at its name under a finger")
for _ in range(4):
    scroll(-900)
x, y = more_line()
shell(f"input tap {x} {y}; input tap {x} {y}")
time.sleep(4)
print("after two taps", words()[:16])
shot("after-two-taps")

step("as fast as ever")
shell("settings put global animator_duration_scale 1")
jrwi("Downloads")
shell(f"dumpsys gfxinfo {APP} reset")
for _ in range(4):
    place = more_line()
    if place:
        tap_at(*place, pause=1.5)
        for _ in range(4):
            if find("Show less"):
                break
            scroll(400)
        tap("Show less", must=False, seconds=4, pause=1.5)
print("FRAMES", re.findall(r"(?:Total frames|Janky frames|\d+th percentile|Number Slow UI thread): .*", shell(f"dumpsys gfxinfo {APP}")))
crashed()
print("problems:", problems)
