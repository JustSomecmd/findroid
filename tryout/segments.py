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


def at_card(name):
    """When an end is, as the card has it, in seconds."""
    said = on_card(name)
    if not said or not re.fullmatch(r"[\d:]+\.\d\d", said):
        return None
    total = 0
    for part in said.split(":"):
        total = total * 60 + float(part)
    return round(total, 2)


def ruler(name):
    """The middle of an end's ruler, and its left and right."""
    node = next((n for n in nodes() if n.get("content-desc") == name), None)
    if node is None:
        result(False, f"a ruler for '{name}'", words())
        return 1200, 900, 1000, 1400
    l, t, r, b = map(int, re.findall(r"-?\d+", node.get("bounds")))
    return (l + r) // 2, b - 50, l, r


def drag(name, by, over=2500):
    """Drags an end's ruler this many seconds, later or earlier, slowly unless told otherwise."""
    x, y, l, r = ruler(name)
    dx = int(-by * SECOND)
    shell(f"input swipe {x - dx // 2} {y} {x - dx // 2 + dx} {y} {over}")
    time.sleep(2)


# Pixels for a second on the ruler, at the emulator's 2.625 to a dp
SECOND = 60 * 2.625

def late():
    """How long after its start the last segment was skipped, from what the app logs."""
    said = re.findall(r"Skips (\d+)\.\.(\d+) at (\d+)", shell("logcat -d"))
    if not said:
        return result(False, "the log says where it skipped")
    start_ms, _, at_ms = map(int, said[-1])
    return result(0 <= at_ms - start_ms < 150, f"skipped {at_ms - start_ms} ms after its start", said[-3:])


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
    was = at_card("Starts"), at_card("Ends")
    result(None not in was, "both times are to the hundredth", (on_card("Starts"), on_card("Ends")))
    drag("Starts", -1.6)
    drag("Ends", 1)
    now = at_card("Starts"), at_card("Ends")
    print("ends", was, now)
    # Its first 8 dp are for telling that it's dragged
    result(-1.7 < now[0] - was[0] < -1.2 and .6 < now[1] - was[1] < 1.1, "both ends moved with the finger", (was, now))
    result(abs(session()["position"] - now[1]) < .02, "the video shows the end that was moved", (session(), now))
    drag("Starts", .2)
    result(abs(session()["position"] - at_card("Starts")) < .02, "and then the start", session())

    step("by a hair")
    x, y, _, _ = ruler("Ends")
    shell(f"input motionevent DOWN {x} {y}; input motionevent MOVE {x + 30} {y}; input motionevent MOVE {x + 40} {y}")
    time.sleep(1)
    one = at_card("Ends")
    shell(f"input motionevent MOVE {x + 42} {y}")
    time.sleep(1)
    two = at_card("Ends")
    shot("card-held")
    result(.005 < one - two < .025, "two pixels are a hundredth", (one, two))
    shell(f"input motionevent UP {x + 42} {y}")
    time.sleep(1)
    result(at_card("Ends") == two, "let go, it stays there", (two, at_card("Ends")))
    now = at_card("Starts"), at_card("Ends")
    tap("Self-promotion", exact=True)
    tap("Save", exact=True, pause=2)
    saved = [(s["start"], s["end"], s["category"]) for s in marked()]
    print("saved", saved, now)
    result(len(saved) == 1 and abs(saved[0][0] - now[0]) < .011 and abs(saved[0][1] - now[1]) < .011 and saved[0][2] == "selfpromo",
           "the coordinator has it, to the hundredth", (saved, now))
    result(session().get("state") not in ("PLAYING", "3"), "paused before, it's paused after", session())
    result(not find("Ends here", True), "the pill is gone")

    step("it's skipped")
    place(110)
    resume()
    time.sleep(12)
    pause()
    result(session()["position"] > b, "played up to it, it goes on after it", session())
    late()

    step("trying one before it's saved")
    a2 = place(300)
    press("Mark a segment")
    b2 = place(330)
    press("Ends here")
    tap("Try it", exact=True, pause=5)
    pause()
    result(b2 - 1 < session()["position"] < b2 + 8, "it plays across it", (session(), b2))

    step("a flick, and an end that can't go further")
    # A flick only counts as one when its touches come close together, which a busy emulator often misses
    for _ in range(6):
        was = at_card("Ends")
        x, y, _, _ = ruler("Ends")
        flick(x + 150, y, x - 150)
        flicked = at_card("Ends") - was
        print("flicked by", round(flicked, 2), "for 1.9 of the finger")
        if flicked > 2.1:
            break
    result(flicked > 1.2, "a flick moves the end, and mostly further than the finger", flicked)
    for _ in range(35):
        ends = at_card("Starts"), at_card("Ends")
        if ends[1] - ends[0] < 1.01:
            break
        x, y, _, _ = ruler("Starts")
        flick(x + 170, y, x - 170)
    result(abs(ends[1] - ends[0] - 1) < .011, "the start stays a second before the end", ends)
    tap("Close", exact=True)
    result(len(marked()) == 1 and not find("New segment", True), "closed, nothing is saved")

    step("marking while it plays")
    place(350)
    press("Mark a segment")
    resume()
    time.sleep(3)
    tap("Ends here", exact=True, pause=2)
    result(find("New segment", True) and session().get("state") in ("PLAYING", "3"), "it plays on behind the card", session())
    drag("Ends", -.5)
    still = session()
    result(still.get("state") not in ("PLAYING", "3") and abs(still["position"] - at_card("Ends")) < .02, "it stands still where the end is put", (still, on_card("Ends")))
    tap("Close", exact=True, pause=2)
    result(session().get("state") in ("PLAYING", "3", "BUFFERING", "6"), "and plays on after", session())
    pause()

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
    late()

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
    was = at_card("Ends")
    _, y, l, _ = ruler("Ends")
    shell(f"input swipe {l + 8} {y} {l + 208} {y} 2500")
    time.sleep(2)
    result(find("New segment", True) and -1.3 < at_card("Ends") - was < -.9, "dragged from near the screen's edge", (was, on_card("Ends")))
    shot("upright-moved")
    tap("Close", exact=True)

    step("up to the very end of the video")
    place(570)
    press("Mark a segment")
    # On a narrow bar the last tap is as good as its end, where the video waits for the button
    print("taken to", place(599))
    time.sleep(12)
    result(find("Ends here", True) and not find("More from Harbour Workshop"), "taken to the end, it waits for the segment's", words())
    shot("waits-at-the-end")
    press("Ends here")
    for _ in range(6):
        if (at_card("Ends") or 0) > 599.5:
            break
        drag("Ends", 1.5)
    result((at_card("Ends") or 0) > 599.5 and find("New segment", True), "the card stays with its end at the video's", on_card("Ends"))
    shot("card-at-the-end")
    tap("Save", exact=True, pause=3)
    result(session().get("position", 0) > 599, "paused before, it stays there after", session())
    place(560)
    shell("logcat -c")
    resume()
    time.sleep(22)
    said = [l for l in shell("logcat -d").splitlines() if re.search(r"Skips \d|Over at once|player state to", l)]
    print("the end", *said, sep="\n")
    skip = next((i for i, l in enumerate(said) if "Skips 5" in l), None)
    over = next((i for i, l in enumerate(said) if "Over at once" in l), None)
    result(None not in (skip, over), "skipping the last of it ends the video", said[-6:])
    if None not in (skip, over):
        clock = lambda l: sum(float(part) * unit for part, unit in zip(re.search(r"(\d+):(\d+):([\d.]+)", l).groups(), (3600, 60, 1)))
        took = clock(said[over]) - clock(said[skip])
        # 3 is that it's loaded, 4 that ExoPlayer got to the end by itself
        early = [l for l in said[skip:over] if re.search(r"state to [34]", l)]
        result(took < .5 and not early, f"at once, {took:.2f} s after the skip", early)
    shot("after-the-end")
    stop()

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
    before = len(marked())
    place(400)
    shell("cmd connectivity airplane-mode enable")
    time.sleep(3)
    press("Mark a segment")
    place(420)
    press("Ends here")
    tap("Save", exact=True, pause=2)
    result(len(marked()) == before, "it isn't at the coordinator yet", spans())
    shell("cmd connectivity airplane-mode disable")
    time.sleep(12)
    stop()
    start("Watch Later", 60)
    time.sleep(5)
    result(len(marked()) == before + 1, "sent once there's a connection", spans())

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
    # The audio player's session takes a busy emulator a moment longer
    for _ in range(10):
        if "position" in session():
            break
        time.sleep(1)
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
    late()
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
