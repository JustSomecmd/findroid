#!/usr/bin/env python3
"""Where the sleep timer stops, marked on the bar of both players."""
from kit import *  # noqa: F403

LAYOUT = "autoplay:top,sleep:top,speed:top,listen:top,rotate:bottom"
setup(pref_player_autoplay=True, pref_player_autoplay_jrwi=True,
      pref_player_buttons_menu=LAYOUT, pref_player_picture_in_picture_gesture=False)


def close_up(name):
    l, t, r, b = bar()
    crop(name, l, max(0, t - 60), r - l, b - t + 120, 0.5 if r - l > 1200 else 1)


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
    shell(f"input motionevent UP {to} {y}")
    time.sleep(1)
    print("HELD", name, session(), flush=True)


def sheet():
    """The times under the sheet's bar, and where its two pins are."""
    for _ in range(3):
        listed = nodes()
        if any(n.get("text") == "Stops" for n in listed):
            break
        time.sleep(1.5)
    pins = {n.get("content-desc"): middle(n) for n in listed if n.get("content-desc", "").startswith("Where it ")}
    said = [n.get("text") for n in listed if n.get("text")]
    after = lambda word: next((said[i + 1] for i, w in enumerate(said[:-1]) if w == word), None)
    print("SHEET", pins, after("Goes back to"), after("Stops"), said, flush=True)
    return pins, after("Goes back to"), after("Stops")


def marks(open_sheet, close=back):
    """Where the timer stops and lands, in seconds, and when that was looked at: the clock goes on while it's paused."""
    open_sheet()
    _, lands, stops = sheet()
    close()
    return seconds(lands), seconds(stops), time.time()


def drags(name, open_sheet):
    """Moves both marks on a player's bar, by where the timer's sheet has them."""
    where = session()["position"]
    for mark, by, up in (("moon", 90, 12), ("arrow", -60, 0)):
        step(f"{name}: holding the {mark}")
        lands, stops, seen = marks(open_sheet)
        l, t, r, b = bar()
        x = lambda s: int(l + (r - l) * s / 600)
        at = (stops if mark == "moon" else lands) - (time.time() - seen)
        held(f"{name}-{mark}", x(at), x(at + by), (t + b) // 2 - up)
        result(abs(session()["position"] - where) < 2, f"{name}: what plays stays where it is with the {mark}", session())
        lands2, stops2, later = marks(open_sheet)
        gone = later - seen
        print("MOVED", mark, (lands, stops), (lands2, stops2), "seconds gone", gone)
        if mark == "moon":
            result(abs(stops2 - (stops - gone + by)) < 15, f"{name}: the moon went along", (stops, stops2))
            result(abs((stops2 - lands2) - (stops - lands)) < 3, f"{name}: and the arrow with it", (lands, lands2))
        else:
            result(abs(lands2 - (lands - gone + by)) < 15, f"{name}: the arrow went along", (lands, lands2))
            result(abs(stops2 - (stops - gone)) < 5, f"{name}: without the moon", (stops, stops2))
    step(f"{name}: a short tap beside the moon")
    l, t, r, b = bar()
    x = int(l + (r - l) * (stops2 - (time.time() - later)) / 600)
    tap_at(x, (t + b) // 2, pause=2)
    result(session()["position"] > where + 60, f"{name}: a short tap there seeks as ever", session())


def taken_off(name, open_sheet):
    """The moon off the bar: back on it leaves the timer on, let go there turns it off."""
    dp = 2.625

    def finger(what, x, y):
        shell(f"input motionevent {what} {x} {y}")

    def moon():
        _, stops, seen = marks(open_sheet)
        l, t, r, b = bar()
        return int(l + (r - l) * (stops - (time.time() - seen)) / 600), (t + b) // 2 - 12, stops, seen

    def is_on():
        open_sheet()
        on = bool(find("Turn off", True))
        back()
        return on

    step(f"{name}: the moon off the bar and back on")
    where = session()["position"]
    x, y, stops, seen = moon()
    finger("DOWN", x, y)
    time.sleep(0.9)
    finger("MOVE", x + 20, int(y - 45 * dp))
    time.sleep(0.6)
    shot(f"{name}-moon-strays")
    result(not find("Let go to turn off"), f"{name}: a finger that strays doesn't take it off")
    finger("MOVE", x + 20, int(y - 110 * dp))
    time.sleep(0.6)
    shot(f"{name}-moon-off")
    # Over the video the note is outside its own view, so only the picture has it
    if name == "audio":
        result(find("Let go to turn off"), f"{name}: off the bar it says what letting go does")
    finger("MOVE", x + 20, int(y - 30 * dp))
    time.sleep(0.6)
    result(not find("Let go to turn off"), f"{name}: and back on it no longer does")
    finger("UP", x + 20, int(y - 30 * dp))
    time.sleep(1)
    result(is_on(), f"{name}: the timer is still on")
    step(f"{name}: let go off the bar")
    x, y, stops, seen = moon()
    finger("DOWN", x, y)
    time.sleep(0.9)
    finger("MOVE", x, int(y - 60 * dp))
    finger("MOVE", x, 40)
    time.sleep(0.6)
    shot(f"{name}-moon-at-the-top")
    if name == "audio":
        result(find("Let go to turn off"), f"{name}: its note stays on the screen up there")
    finger("UP", x, 40)
    time.sleep(0.6)
    shot(f"{name}-turned-off")
    time.sleep(1.5)
    result(not is_on(), f"{name}: the timer is off")
    result(abs(session()["position"] - where) < 2, f"{name}: what plays stays where it is", (where, session()))


def timer_sheet():
    """The video player's, whether the timer is on or not."""
    press("Sleep timer on" if find("Sleep timer on", True, among=controls()) else "Sleep timer")


step("moving the marks")
restart(pref_sleep_rewind="on", pref_sleep_rewind_length="3")
start("Watch Later", 60)
if find("Switch to TubeArchivist"):
    tap("Switch to TubeArchivist", pause=3)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play()
seek(.2, controls())
sleep_at("5 min")
drags("video", lambda: press("Sleep timer on"))
seek(.2, controls())
sleep_at("5 min")
taken_off("video", timer_sheet)
step("in the sheet")
seek(.2, controls())
sleep_at("5 min")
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
    result(seconds(last[1]) < seconds(after[1]) and abs(seconds(last[2]) - seconds(after[2])) < 25, "the return point alone", (after[1:], last[1:]))
    shot("sheet-moved")
    # Where it is now, as the clock goes on while it's paused
    mx, my = sheet()[0]["Where it stops"]
    shell(f"input swipe {mx} {my} {size()[0] - 5} {my} 1500")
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
seek(.2, controls())
sleep_at("5 min")
press("Sound only", pause=6)
pause()
drags("audio", lambda: tap("Sleep timer", exact=True, pause=1.5))
tap("Sleep timer", exact=True, pause=1.5)
shot("audio-sheet")
back()
l, t, r, b = bar()
tap_at(int(l + (r - l) * .2), (t + b) // 2, pause=2)
tap("Sleep timer", exact=True, pause=1.5)
tap("Turn off", exact=True, pause=2)
tap("Sleep timer", exact=True, pause=1.5)
tap("5 min", exact=True, pause=2)
if find("Turn off", True):
    back()
taken_off("audio", lambda: tap("Sleep timer", exact=True, pause=1.5))
crashed()
step("squarish for JRWI")
stop()
start("Watch Later", 60)
tap("Switch to JRWI", pause=3)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
play()
seek(.2, controls())
sleep_at("5 min")
drags("jrwi", lambda: press("Sleep timer on"))
press("Sleep timer on")
print("JRWI", sheet())
shot("jrwi-sheet")
back()
seek(.2, controls())
sleep_at("5 min")
taken_off("jrwi", timer_sheet)
press("Switch between portrait and landscape", pause=3)
sleep_at("5 min")
taken_off("upright", timer_sheet)
crashed()
app_log()
print("problems:", problems)
