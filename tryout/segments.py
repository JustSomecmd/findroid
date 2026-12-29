#!/usr/bin/env python3
"""Marking parts of a video to skip: the button, the pill, the card, changing and deleting, another device, offline."""
import os

from kit import *  # noqa: F403

VIDEO = "hw_boat0002"


def marked():
    return ask_server(f"/api/segments/{VIDEO}")["segments"]


def spans():
    return [(round(s["start"]), round(s["end"]), s["category"]) for s in marked()]


def near(spans, wanted, by=3):
    return len(spans) == len(wanted) and all(abs(a[0] - b[0]) <= by and abs(a[1] - b[1]) <= by and a[2] == b[2]
                                             for a, b in zip(spans, wanted))


def place(seconds):
    """Puts the paused video there, and says where it is."""
    seek(seconds / 600, controls())
    time.sleep(1)
    controls()
    return session()["position"]


def on_card(name):
    listed = nodes()
    at = next((i for i, n in enumerate(listed) if n.get("text") == name), None)
    return listed[at + 1].get("text") if at is not None else None


setup(pref_player_autoplay=True, pref_player_picture_in_picture_gesture=False, pref_ta_sponsorblock="auto",
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
start("Watch Later", 60)

# The second part by itself: EXTRA="PART=2"
PART = os.environ.get("PART", "12")

if "1" in PART:
    step("without a coordinator that keeps them")
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play()
    result(not find("Mark a segment", True, among=controls()), "no button")
    stop()

    step("the start, and then the end")
    flag("segments")
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play("button")
    a = place(120)
    press("Mark a segment")
    shot("started")
    result(find("Starts at 2:0") or find("Starts at 1:5") or find("Starts at 2:1"), "the pill says where it starts")
    b = place(180)
    shot("band")
    tap("Ends here", exact=True, pause=2)
    shot("card")
    print("card", words())
    result(find("New segment", True) and find("Sponsor", True) and find("Save", True), "the card opens")

    step("moving its ends")
    was = on_card("Starts"), on_card("Ends")
    tap("Start a second earlier", exact=True)
    tap("Start a second earlier", exact=True)
    tap("End a second later", exact=True)
    now = on_card("Starts"), on_card("Ends")
    print("ends", was, now)
    result(was != now and None not in now, "both ends moved", (was, now))
    result(abs(session()["position"] - (b + 1)) < 1.5, "the video shows the end that was moved", session())
    tap("Self-promotion", exact=True)
    tap("Save", exact=True, pause=2)
    result(near(spans(), [(a - 2, b + 1, "selfpromo")]), "the coordinator has it", (spans(), a, b))
    result(not find("Ends here", True), "the pill is gone")

    step("it's skipped")
    place(110)
    resume()
    time.sleep(12)
    pause()
    result(session()["position"] > b, "played up to it, it goes on after it", session())

    step("trying one before it's saved")
    a2 = place(300)
    press("Mark a segment")
    b2 = place(330)
    press("Ends here")
    tap("Try it", exact=True, pause=5)
    pause()
    result(b2 - 1 < session()["position"] < b2 + 8, "it plays across it", (session(), b2))
    tap("Close", exact=True)
    result(len(marked()) == 1 and not find("New segment", True), "closed, nothing is saved")

    step("changing one, from the list")
    place(400)
    press("Mark a segment")
    tap("Segments you marked", exact=True)
    shot("list")
    result(find("Self-promotion", True), "the list has it", words())
    tap("Self-promotion", exact=True, pause=2)
    shot("yours")
    result(find("Your segment", True), "a tap opens it")
    tap("Intro", exact=True)
    tap("Save", exact=True, pause=2)
    result([s[2] for s in spans()] == ["intro"], "its kind changed", spans())

    step("deleting, and taking that back")
    press("Mark a segment")
    tap("Segments you marked", exact=True)
    tap("Intro", exact=True, pause=2)
    tap("Delete", exact=True, pause=0.5)
    shot("deleted")
    tap("Undo", exact=True, pause=2)
    result([s[2] for s in spans()] == ["intro"], "it's back", spans())
    press("Mark a segment")
    tap("Segments you marked", exact=True)
    tap("Intro", exact=True, pause=2)
    tap("Delete", exact=True, pause=8)
    result(spans() == [] and not find("Undo", True), "gone for good", spans())

    step("marked on another device while it plays here")
    ask_server(f"/api/segments/{VIDEO}/tv1?start=200&end=260")
    time.sleep(4)
    place(195)
    resume()
    time.sleep(9)
    pause()
    result(session()["position"] >= 260, "it's skipped here too", session())

    step("upright")
    press("Switch between portrait and landscape", pause=3)
    place(300)
    press("Mark a segment")
    place(340)
    shot("upright-pill")
    pill, line = find("Ends here", True, last=True), bar()
    result(pill and line and pill[1] + 50 < line[1], "the pill is over the bar, not on it", (pill, line))
    press("Ends here")
    shot("upright-card")
    tap("Close", exact=True)

    step("with a button instead")
    restart(pref_ta_sponsorblock="button", pref_player_autoplay=True, pref_player_picture_in_picture_gesture=False)
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play()
    place(230)
    resume(); time.sleep(3); pause()
    controls()
    result(find("Skip sponsor"), "a button to skip it", words())
    press("Change this segment")
    result(find("Your segment", True), "the scissors open the one that plays")
    tap("Close", exact=True)

    step("without a connection")
    place(400)
    shell("cmd connectivity airplane-mode enable")
    time.sleep(3)
    press("Mark a segment")
    place(420)
    press("Ends here")
    tap("Save", exact=True, pause=2)
    result(len(marked()) == 1, "it isn't at the coordinator yet", spans())
    shell("cmd connectivity airplane-mode disable")
    time.sleep(12)
    stop()
    start("Watch Later", 60)
    time.sleep(5)
    result(len(marked()) == 2, "sent once there's a connection", spans())

if "2" in PART:
    flag("segments")
    ask_server(f"/api/segments/{VIDEO}/tv1?start=200&end=260")
    step("the audio player")
    restart(pref_ta_sponsorblock="auto", pref_player_autoplay=True, pref_player_picture_in_picture_gesture=False)
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play()
    for _ in range(3):
        at = place(195)
        print("before the sound", at)
        if at > 185:
            break
    press("Sound only", pause=4)
    result(abs(session()["position"] - at) < 5, "the sound goes on from there", (session(), at))
    resume()
    for _ in range(40):
        time.sleep(1)
        if session().get("position", 0) > 200:
            break
    print("around it", session())
    time.sleep(3)
    pause()
    result(session()["position"] >= 260, "skips it as well", session())
    crashed()

    step("a JRWI episode that plays from TubeArchivist, and one that's archived")
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI", pause=3)
    open_page("lighthouse", "Tide Tables 1: The Lighthouse")
    play()
    result(not find("Mark a segment", True, among=controls()), "an archived one has no button")
    shot("jrwi-archived")
    stop()
    start("Downloads", 60)
    if find("Switch to JRWI", True):
        tap("Switch to JRWI", pause=3)
    open_page("salt", "Tide Tables 3: The Salt Road")
    play()
    place(120)
    press("Mark a segment")
    place(180)
    shot("jrwi-pill")
    press("Ends here")
    shot("jrwi-card")
    result(find("New segment", True), "one that plays from TubeArchivist has it")
    tap("Save", exact=True, pause=2)
    result(ask_server("/api/segments/lf_road0010")["segments"], "and it's kept for its YouTube video")

crashed()
app_log()
print("problems:", problems)
