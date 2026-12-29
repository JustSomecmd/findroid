"""The video player's parts for the try-outs: its controls, its menu, and what it plays."""
import re
import sys
import time

from helpers import *  # noqa: F403
import helpers


def result(ok, what, extra=""):
    print(f"RESULT {'ok ' if ok else 'BAD'} {what} {extra}", flush=True)
    if not ok:
        problems.append(what)
        print("  on screen:", words()[:60], flush=True)
        shot("bad-" + re.sub(r"\W+", "-", what)[:30])
        app_log(12, "Playing MediaItem|player state|FinishedElsewhere|Exception|finished elsewhere| E/")
        if crashed():
            raise SystemExit("the app closed")
    return ok


def setup(**settings):
    shell("settings put secure immersive_mode_confirmations confirmed")
    shell("settings put global hide_error_dialogs 1")
    adb("root")
    time.sleep(3)
    print(adb("install", "-r", "-g", sys.argv[1]))
    start()
    time.sleep(5)
    stop()
    helpers.SETTINGS.update(settings)
    seed()


def restart(**settings):
    stop()
    helpers.SETTINGS.update(settings)
    prefs(**helpers.SETTINGS)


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


def session():
    """What the app's media session says: whether it plays, where, how fast, and what."""
    text = shell("dumpsys media_session")
    at = text.find(f"package={APP}")
    if at < 0:
        return {}
    part = text[at:at + 2500]
    m = re.search(r"state=(?:PlaybackState \{state=)?(\w+).*?position=(-?\d+).*?speed=([\d.]+).*?updated=(\d+)", part, re.S)
    if not m:
        return {}
    title = re.search(r"description=(.*)", part)
    position = int(m[2])
    if m[1] in ("PLAYING", "3"):
        now = int(float(shell("cat /proc/uptime").split()[0]) * 1000)
        position += int((now - int(m[4])) * float(m[3]))
    return {"state": m[1], "position": position / 1000, "speed": float(m[3]), "title": title[1].strip() if title else None}


def pause():
    for _ in range(6):
        shell("input keyevent KEYCODE_MEDIA_PAUSE")
        time.sleep(1)
        if session().get("state") not in ("PLAYING", "3", "BUFFERING", "6", None):
            return


def resume():
    # A busy emulator drops a key now and then
    for _ in range(3):
        shell("input keyevent KEYCODE_MEDIA_PLAY")
        time.sleep(1)
        if session().get("state") in ("PLAYING", "3", "BUFFERING", "6", None):
            return


def controls(at=(300, 330)):
    """Brings up the player's controls, which stay while it's paused."""
    for _ in range(4):
        listed = nodes()
        if find("Hide player controls", True, among=listed):
            return listed
        if find("Show player controls", True, among=listed):
            tap_at(*at, pause=1)
    return nodes()


def play(name=None):
    listed = nodes()
    place = find("Play", True, among=listed) or find("mins left", among=listed) or find("min left", among=listed) or wait("left")
    tap_at(*place, pause=6)
    pause()
    controls()
    if name:
        shot(name)


def press(what, exact=True, pause=1.5):
    """Presses a button in the player's bars."""
    for _ in range(4):
        place = find(what, exact, among=controls())
        if place:
            tap_at(*place, pause=pause)
            return True
    return result(False, f"a button '{what}'")


def menu():
    while find("Drag handle", True):
        back()
    press("Player settings", pause=1.5)
    return wait("Autoplay", 6, must=False)


def row(title, listed=None):
    """The value beside a line of the menu, or None when the line isn't there."""
    for _ in range(7):
        listed = listed or nodes()
        for i, node in enumerate(listed):
            if node.get("text") == title:
                y = middle(node)[1]
                for other in listed[i + 1:i + 5]:
                    if other.get("text") and abs(middle(other)[1] - y) < 40:
                        return other.get("text")
                return ""
        # Further down the menu
        w, h = size()
        shell(f"input swipe {w // 2} {int(h * .8)} {w // 2} {int(h * .45)} 400")
        time.sleep(1)
        listed = None
    return None


def size():
    boxes = [list(map(int, re.findall(r"-?\d+", n.get("bounds")))) for n in nodes()[:1]]
    return (boxes[0][2], boxes[0][3]) if boxes else (2400, 1080)


def reach(what, exact=True):
    """Scrolls until it's clear of the bars at the top and the foot of the screen, and says where it is."""
    height = size()[1]
    for go in (0, *[500] * 8, *[-900] * 8, *[400] * 8):
        if go:
            scroll(go)
        place = find(what, exact)
        if place and .16 * height < place[1] < .88 * height:
            return place
    return result(False, f"'{what}' on the page")


def line(title, pause=1.5):
    """Opens the menu and picks a line of it."""
    if not find("Drag handle", True):
        menu()
    if row(title) is None:
        return result(False, f"a menu line '{title}'")
    tap_at(*find(title, True), pause=pause)
    return True


def value(title):
    """What the menu says a line is set to, closing it again."""
    menu()
    text = row(title)
    back()
    return text


def picked():
    """The choice ticked in the list that's open."""
    listed = nodes()
    for i, node in enumerate(listed):
        if node.get("checked") == "true" or node.get("selected") == "true":
            inside = [node] + [n for n in listed[i + 1:i + 5]]
            return next((n.get("text") for n in inside if n.get("text")), "?")
    return None


def app_log(lines=60, match=" [WEF] |Exception"):
    print(shell(f"logcat -d -v time --pid=$(pidof {APP}) | grep -E '{match}' | tail -{lines}")[-6000:], flush=True)


def seek(fraction, listed=None):
    """Taps the bar of either player there."""
    listed = listed or nodes()
    bar = next((n for n in listed if n.get("resource-id", "").endswith("exo_progress") or n.get("class", "").endswith("SeekBar")), None)
    if bar is None:
        return result(False, "a bar to seek on")
    l, t, r, b = map(int, re.findall(r"-?\d+", bar.get("bounds")))
    tap_at(int(l + (r - l) * fraction), (t + b) // 2, pause=1)
    return True


def flag(name, value=""):
    """Changes how the pretend servers answer; None puts it back."""
    path = f"{MOCK}/flag-{name}"
    if value is None:
        if os.path.exists(path):
            os.remove(path)
    else:
        with open(path, "w") as file:
            file.write(str(value))


def type_in(text):
    """Types into the field that's open, and once more what a busy emulator dropped off its end."""
    shell(f"input text '{text}'")
    time.sleep(1.5)
    typed = next((n.get("text") for n in nodes() if n.get("focused") == "true" and (n.get("class") or "").endswith("EditText")), text)
    for n in range(len(text) - 1, 0, -1):
        if typed.endswith(text[:n]) and not typed.endswith(text):
            shell(f"input text '{text[n:]}'")
            time.sleep(1.5)
            break


def hold(what, exact=False, pause=1.5):
    """Holds what's on the screen by these words, as a long press."""
    x, y = what if isinstance(what, tuple) else (find(what, exact) or wait(what, exact=exact))
    shell(f"input swipe {x} {y} {x} {y} 900")
    time.sleep(pause)


def asked(part):
    """What the app asked the pretend servers with this in it."""
    with open(f"{MOCK}/requests.log") as file:
        return [l.strip() for l in file if part in l]


def ask_server(path):
    import json
    import urllib.request
    return json.load(urllib.request.urlopen(f"http://localhost:8095{path}"))


def elsewhere(**what):
    """Another device saves a place: video= or post=, position= or finished=1."""
    ask_server("/api/elsewhere?" + "&".join(f"{k}={v}" for k, v in what.items()))


def kept():
    return ask_server("/api/kept")


def bar():
    """Where the bar of either player is."""
    listed = controls()
    node = next((n for n in listed if n.get("resource-id", "").endswith("exo_progress") or n.get("class", "").endswith("SeekBar")), None)
    return list(map(int, re.findall(r"-?\d+", node.get("bounds")))) if node is not None else None


def sleep_at(what):
    """Sets the video player's sleep timer to this choice, whatever it was on."""
    press("Sleep timer on") if find("Sleep timer on", True, among=controls()) else press("Sleep timer")
    if not find(what, True):
        tap("Turn off", exact=True, seconds=6, pause=2)
        press("Sleep timer")
    tap(what, exact=True, pause=1.5)
    controls()
