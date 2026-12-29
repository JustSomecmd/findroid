#!/usr/bin/env python3
"""Where the sleep timer stops, marked on the bar of both players."""
from kit import *  # noqa: F403

LAYOUT = "autoplay:top,sleep:top,speed:top,listen:top,rotate:bottom"
setup(pref_player_autoplay=True, pref_player_autoplay_jrwi=True,
      pref_player_buttons_menu=LAYOUT, pref_player_picture_in_picture_gesture=False)


def bar():
    listed = controls()
    node = next((n for n in listed if n.get("resource-id", "").endswith("exo_progress") or n.get("class", "").endswith("SeekBar")), None)
    return list(map(int, re.findall(r"-?\d+", node.get("bounds")))) if node is not None else None


def close_up(name):
    l, t, r, b = bar()
    crop(name, l, max(0, t - 60), r - l, b - t + 120, 0.5 if r - l > 1200 else 1)


def sleep_at(what):
    press("Sleep timer on") if find("Sleep timer on", True, among=controls()) else press("Sleep timer")
    if not find(what, True):
        tap("Turn off", exact=True, seconds=6, pause=2)
        press("Sleep timer")
    tap(what, exact=True, pause=1.5)
    controls()


start("Watch Later", 60)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play("before")
step("five minutes of a ten minute video")
sleep_at("5 min")
print("at", session(), "bar", bar())
shot("five-minutes")
close_up("five-minutes-close")
step("the bar still takes taps, and the mark moves along")
l, t, r, b = bar()
tap_at(int(l + (r - l) * .3), (t + b) // 2, pause=2)
s = session()
result(170 < s.get("position", 0) < 190, "a tap on the bar at 30%", s)
controls()
shot("after-a-seek")
step("dragging, with the chapter's name")
l, t, r, b = bar()
y = (t + b) // 2
shell(f"input motionevent DOWN {int(l + (r - l) * .3)} {y}; input motionevent MOVE {int(l + (r - l) * .4)} {y}; input motionevent MOVE {int(l + (r - l) * .45)} {y}")
time.sleep(0.5)
shot("dragging")
shell(f"input motionevent UP {int(l + (r - l) * .45)} {y}")
time.sleep(1)
print("dragged to", session())
step("past the end, there's none")
sleep_at("10 min")
shot("past-the-end")
step("when this ends")
sleep_at("When this ends")
shot("at-the-end")
close_up("at-the-end-close")
step("upright")
sleep_at("5 min")
press("Switch between portrait and landscape", pause=3)
controls()
shot("upright")
step("running")
print("before", session())
resume(); time.sleep(5); pause()
controls()
shot("upright-later")
step("off")
press("Sleep timer on")
tap("Turn off", exact=True, pause=1.5)
controls()
shot("off")
crashed()

step("the audio player")
press("Sound only", pause=6)
tap("Sleep timer", exact=True, pause=1.5)
tap("5 min", exact=True, pause=2)
if find("Turn off", True):
    back()
shot("audio")
pause()
shell("cmd uimode night yes")
time.sleep(3)
shot("audio-dark")
shell("cmd uimode night no")
time.sleep(2)
step("JRWI")
stop()
start("Watch Later", 60)
tap("Switch to JRWI", pause=3)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
play()
sleep_at("5 min")
shot("jrwi")
back(3)
start()
time.sleep(2)
open_page("sparks", "Lantern Company 1: Sparks")
tap("Play", exact=True, pause=5)
pause()
tap("Sleep timer", exact=True, pause=1.5)
tap("5 min", exact=True, pause=2)
shot("jrwi-audio")
crashed()


def arrow_at(name, start_at, timer="5 min", jump=None):
    """The mark with the rewind's arrow, after the timer was set at [start_at] and what plays jumped on."""
    seek(start_at, controls())
    sleep_at(timer)
    if jump:
        resume(); time.sleep(6); pause()
        seek(jump, controls())
    controls()
    time.sleep(1)
    print("ARROW", name, session(), "bar", bar())
    shot(name)
    close_up(f"{name}-close")


step("the arrow to where the rewind lands: ahead")
restart(pref_sleep_rewind="on", pref_sleep_rewind_length="1")
start("Watch Later", 60)
if find("Switch to TubeArchivist"):
    tap("Switch to TubeArchivist", pause=3)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play()
arrow_at("arrow-ahead", .2)
step("behind the thumb")
restart(pref_sleep_rewind="on", pref_sleep_rewind_length="5")
start("Watch Later", 60)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play()
arrow_at("arrow-behind", .2, jump=.45)
press("Switch between portrait and landscape", pause=3)
controls()
shot("arrow-upright")
step("a share of its length")
restart(pref_sleep_rewind="on", pref_sleep_rewind_length="75%")
start("Watch Later", 60)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play()
arrow_at("arrow-share", .3)
press("Sound only", pause=6)
pause()
shot("arrow-audio")
step("in the show's accent")
stop()
start("Watch Later", 60)
tap("Switch to JRWI", pause=3)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
play()
arrow_at("arrow-jrwi", .2)


def seconds(text):
    m = re.search(r"(\d+):(\d\d)", text or "")
    return int(m[1]) * 60 + int(m[2]) if m else None


def held(name, x, to, y):
    """Holds a mark and moves it, with a picture while it's held."""
    shell(f"input motionevent DOWN {x} {y}")
    time.sleep(0.9)
    for part in (.2, .5, .8, 1):
        shell(f"input motionevent MOVE {int(x + (to - x) * part)} {y}")
    time.sleep(0.8)
    shot(name)
    said = [w for w in words() if "Stops at" in w or "Goes back to" in w or "when this ends" in w]
    shell(f"input motionevent UP {to} {y}")
    time.sleep(1)
    print("HELD", name, said, session(), flush=True)
    return said


def sheet():
    """The times under the sheet's bar, and where its two pins are."""
    listed = nodes()
    pins = {n.get("content-desc"): middle(n) for n in listed if n.get("content-desc", "").startswith("Where it ")}
    said = [n.get("text") for n in listed if n.get("text")]
    after = lambda word: next((said[i + 1] for i, w in enumerate(said[:-1]) if w == word), None)
    print("SHEET", pins, after("Goes back to"), after("Stops"), said, flush=True)
    return pins, after("Goes back to"), after("Stops")


def drags(name, jrwi=False):
    """Moves both marks on the player's bar and in the timer's sheet. It stands at a fifth of ten minutes, on five."""
    l, t, r, b = bar()
    length = r - l
    x = lambda part: int(l + length * part)
    where = session()["position"]
    step(f"{name}: holding the moon on the bar")
    said = held(f"{name}-moon", x(.7), x(.85), (t + b) // 2 - 12)
    result(said and "Stops at" in said[0], "it says where it stops", said)
    result(said and abs(seconds(said[0]) - 510) < 25, "that's where the finger is", said)
    result(abs(session()["position"] - where) < 2, "and what plays stays where it is", session())
    controls()
    step(f"{name}: the arrow")
    said = held(f"{name}-arrow", x(.35), x(.5), (t + b) // 2)
    result(said and "Goes back to" in said[0] and abs(seconds(said[0]) - 300) < 25, "where it goes back to moves", said)
    result(abs(session()["position"] - where) < 2, "and still not what plays", session())
    controls()
    step(f"{name}: a tap beside the moon seeks")
    tap_at(x(.85), (t + b) // 2, pause=2)
    result(session()["position"] > 480, "a short tap on it seeks as ever", session())
    seek(.2, controls())
    time.sleep(1)


step("moving the marks")
restart(pref_sleep_rewind="on", pref_sleep_rewind_length="3")
start("Watch Later", 60)
if find("Switch to TubeArchivist"):
    tap("Switch to TubeArchivist", pause=3)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play()
seek(.2, controls())
sleep_at("5 min")
drags("video")
step("in the sheet")
press("Sleep timer on")
pins, lands, stops = sheet()
shot("sheet")
if result("Where it stops" in pins and "Where it goes back to" in pins, "both pins are in the sheet", pins):
    (mx, my), (gx, gy) = pins["Where it stops"], pins["Where it goes back to"]
    shell(f"input swipe {mx} {my} {mx - 200} {my} 600")
    time.sleep(1.5)
    after = sheet()
    result(seconds(after[2]) < seconds(stops), "the moon moves", (stops, after[2]))
    result(seconds(after[1]) < seconds(lands), "and the return point goes along", (lands, after[1]))
    gx, gy = after[0]["Where it goes back to"]
    shell(f"input swipe {gx} {gy} {gx - 150} {gy} 600")
    time.sleep(1.5)
    last = sheet()
    result(seconds(last[1]) < seconds(after[1]) and abs(seconds(last[2]) - seconds(after[2])) < 3, "the return point alone", (after[1:], last[1:]))
    shot("sheet-moved")
    mx, my = last[0]["Where it stops"]
    shell(f"input swipe {mx} {my} {size()[0] - 5} {my} 600")
    time.sleep(1.5)
    end = sheet()
    result(end[2] == "When this ends", "all the way right is the end", end)
    shot("sheet-end")
    mx, my = end[0]["Where it stops"]
    shell(f"input swipe {mx} {my} {mx - 250} {my} 600")
    time.sleep(1.5)
    result(seconds(sheet()[2]), "and back from there")
    result(bool(find("+5 min", True)), "with the minutes")
back()
press("Switch between portrait and landscape", pause=3)
press("Sleep timer on")
sheet()
shot("sheet-upright")
back()
step("the setting's own length the next time")
sleep_at("5 min")
press("Sleep timer on")
pins, lands, stops = sheet()
result(lands and abs(seconds(stops) - seconds(lands) - 180) < 5, "three minutes again", (lands, stops))
back()
step("longer than the video")
sleep_at("15 min")
press("Sleep timer on")
pins, lands, stops = sheet()
result(stops == "After this one", "the moon waits at the end", (pins, lands, stops))
shot("sheet-later")
back()
step("in the audio player")
sleep_at("5 min")
press("Sound only", pause=6)
pause()
l, t, r, b = bar() or (0, 0, 0, 0)
moon = session()["position"] / 600 + .5
said = held("audio-moon", int(l + (r - l) * moon), int(l + (r - l) * (moon + .15)), (t + b) // 2 - 12)
result(said and "Stops at" in said[0], "holding the moon there too", said)
tap("Sleep timer", exact=True, pause=1.5)
sheet()
shot("audio-sheet")
back()
crashed()
step("squarish for JRWI")
stop()
start("Watch Later", 60)
tap("Switch to JRWI", pause=3)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
play()
seek(.2, controls())
sleep_at("5 min")
l, t, r, b = bar()
moon = session()["position"] / 600 + .5
held("jrwi-moon", int(l + (r - l) * moon), int(l + (r - l) * (moon + .1)), (t + b) // 2 - 12)
controls()
press("Sleep timer on")
print("JRWI", sheet())
shot("jrwi-sheet")
back()
crashed()
app_log()
print("problems:", problems)
