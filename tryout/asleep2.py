#!/usr/bin/env python3
"""The sleep timer's rewind asked for each time, by a share of its length, and in the audio player."""
from kit import *  # noqa: F403

LAYOUT = "playlist:top,autoplay:top,sleep:top,listen:top,rotate:bottom"
setup(pref_player_autoplay=True, pref_player_buttons_menu=LAYOUT, pref_player_picture_in_picture_gesture=False,
      pref_sleep_rewind="ask", pref_sleep_rewind_length="5",
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")
SWITCH = "Rewind after sleep"


def title():
    return (session().get("title") or "").split(",")[0]


def playing():
    return session().get("state") in ("PLAYING", "3")


def place(video):
    return kept()["coordinator"].get(video, {})


def switched():
    """Whether the switch in the sheet is on; None without one."""
    listed = nodes()
    for i, node in enumerate(listed):
        if node.get("checkable") == "true" and any(n.get("text") == SWITCH for n in listed[i:i + 5]):
            return node.get("checked") == "true"
    return None


def until_it_stops(seconds=80):
    end = time.time() + seconds
    while time.time() < end:
        if not playing():
            time.sleep(3)
            return True
        time.sleep(2)
    return False


def open_at(video, position, word, name):
    elsewhere(video=video, position=position, ta=1)
    stop()
    start("Watch Later", 60)
    open_page(word, name)
    play()


TWO = "Rebuilding a wooden dinghy, part 2"
step("asked each time: off")
open_at("hw_boat0002", 300, "dinghy", TWO)
press("Sleep timer")
shot("the-switch-is-off")
print("sheet", words())
result(switched() is False, "the switch is there, and off", words())
result("Goes back 5 min once it stops" in words(), "and says how far")
tap("5 min", exact=True, pause=1.5)
press("Sleep timer on")
shot("set-without-it")
result(switched() is False and "Rewind 5 min" not in words(), "off while it runs, without the button")
tap("−5 min", exact=True, pause=1)
back()
resume()
result(until_it_stops(), "it stops")
s = session()
result(s["position"] > 340, "and stays there", s)
result("Go back to" not in " | ".join(words()), "with no way back to offer")

step("asked each time: on")
press("Sleep timer")
result(switched() is False, "off again")
tap(SWITCH, exact=True, pause=1)
shot("the-switch-is-on")
result(switched() is True, "a tap turns it on")
tap("5 min", exact=True, pause=1.5)
press("Sleep timer on")
shot("set-with-it")
result(switched() is True and "Rewind 5 min" in words(), "on while it runs, with the button")
tap(SWITCH, exact=True, pause=1)
result(switched() is False and "Rewind 5 min" not in words(), "off again while it runs")
tap(SWITCH, exact=True, pause=1)
tap("−5 min", exact=True, pause=1)
back()
resume()
at = session()["position"]
result(until_it_stops(), "it stops")
s = session()
result(at - 260 < s["position"] < at - 200, "and goes back five minutes", (round(at), s))
press("Sleep timer")
result(switched() is False, "off the next time")
back()
shell("cmd uimode night no")
crashed()

step("a share of the timer's length")
restart(pref_sleep_rewind="on", pref_sleep_rewind_length="75%")
open_at("hw_boat0002", 60, "dinghy", TWO)
press("Sleep timer")
tap("5 min", exact=True, pause=1)
began = time.time()
resume()
heard = []


def listen(seconds):
    end = time.time() + seconds
    while time.time() < end:
        heard.append((time.time(), session().get("position", 0)))
        time.sleep(3)


listen(75)
pause()
listen(30)
resume()
listen(40)
pause()
seek(.75, controls())
resume()
listen(20)
pause()
press("Sleep timer on")
shot("sheet-of-a-share")
print("sheet", words())
result(switched() is None, "no switch when it's always on")
button = next((w for w in words() if w.startswith("Rewind ")), "")
result(bool(re.fullmatch(r"Rewind [123] min", button)), "the button says how far that is now", button)
tap("−5 min", exact=True, pause=1)
back()
resume()
listen(20)
result(until_it_stops(), "it stops")
stopped = time.time() - 3
wanted = stopped - (stopped - began) * .75
expected = min(heard, key=lambda h: abs(h[0] - wanted))[1]
s = session()
print("on for", round(stopped - began), "s; wanted", round(wanted - began), "s in, at", round(expected), "now", s)
result(abs(s["position"] - expected) < 14, "where it was a quarter in, over the pause and the jump", (round(expected), s))
shot("a-share-back")
crashed()

step("a jump back past it")
elsewhere(video="hw_boat0002", position=400, ta=1)
open_at("hw_boat0002", 400, "dinghy", TWO)
press("Sleep timer")
tap("5 min", exact=True, pause=1)
resume()
time.sleep(45)
pause()
seek(.2, controls())
jumped = session()["position"]
print("jumped to", jumped)
resume()
time.sleep(30)
pause()
press("Sleep timer on")
tap("−5 min", exact=True, pause=1)
back()
resume()
result(until_it_stops(), "it stops")
s = session()
result(abs(s["position"] - jumped) < 25, "goes to where they jumped to", (round(jumped), s))
crashed()

step("the audio player")
restart(pref_sleep_rewind="ask", pref_sleep_rewind_length="5")
elsewhere(video="nr_static05", position=560, ta=1)
stop()
start("Watch Later", 60)
tap("Channels", exact=True, last=True)
tap("Playlists", exact=True, pause=2)
tap("Quiet evenings", pause=3)
tap("Play all", exact=True, pause=6)
pause()
controls()
press("Sound only", pause=6)
pause()
first, at = title(), session()["position"]
print("audio at", first, at)
tap("Sleep timer", exact=True, pause=1.5)
shot("audio-sheet")
result(switched() is False, "the switch is in its sheet too")
tap(SWITCH, exact=True, pause=1)
tap("5 min", exact=True, pause=1.5)
tap("Sleep timer", exact=True, pause=1.5)
shot("audio-sheet-set")
tap("−5 min", exact=True, pause=1)
back()
resume()
time.sleep(max(0, 600 - at) + 6)
result(title() != first, "the next one plays", (title(), session()))
result(until_it_stops(70), "the timer stops it")
time.sleep(4)
s = session()
result(title() == first and 240 < s["position"] < 400, "back in the first one", s)
result(not place("nr_static05").get("finished"), "which isn't watched any more", place("nr_static05"))
shot("audio-back")
print("audio", words())
place_back = find("Go back to")
result(place_back is not None, "offers the way back")
if place_back:
    tap_at(*place_back, pause=5)
    result(title() != first and playing(), "to the second one", session())
pause()
crashed()

app_log()
print("problems:", problems)
