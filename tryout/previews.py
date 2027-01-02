#!/usr/bin/env python3
"""Jellyfin's preview pictures while seeking, with the sleep timer's marks on the bar as well."""
import colorsys
import os

from kit import *  # noqa: F403

SCENE = 10
LENGTH = 1500
DP = 2.625
INSET = 8 * DP
CHAPTERS = ((0, "Stripping the old paint"), (300, "New ribs"), (750, "Planking the hull"), (1200, "First coat of varnish"))
LAYOUT = "autoplay:top,sleep:top,speed:top,listen:top,rotate:bottom"


def playing():
    return session().get("state") in ("PLAYING", "3")


def clock(seconds):
    return f"{int(seconds) // 60}:{int(seconds) % 60:02d}"


def x_of(seconds):
    l, _, r, _ = BAR
    return int(l + INSET + (r - l - 2 * INSET) * seconds / LENGTH)


def time_of(x):
    l, _, r, _ = BAR
    return min(max((x - l - INSET) / (r - l - 2 * INSET), 0), 1) * LENGTH


def look():
    """Where the bar is now, which turning the phone changes."""
    global BAR
    # The same twice: a slow emulator may still be sliding the player in
    BAR = None
    while BAR is None or BAR != bar():
        BAR = bar()
    return (BAR[1] + BAR[3]) // 2


def finger(what, x, y):
    shell(f"input motionevent {what} {x} {y}")


def quickly(x, y, *on):
    """Puts a finger down and moves it at once, before that counts as holding what's there."""
    shell("; ".join([f"input motionevent DOWN {x} {y}"] + [f"input motionevent MOVE {to} {y}" for to in on]))
    time.sleep(1.2)


def box(listed, name):
    node = next((n for n in listed if n.get("resource-id", "").endswith("/" + name)), None)
    return list(map(int, re.findall(r"-?\d+", node.get("bounds")))) if node is not None else None


def pixels():
    import io
    from PIL import Image
    return Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")


def scene_at(image, area):
    """The scene in that part of the screen, by the colour of its sky, and how far off that is."""
    l, t, r, b = area
    seen = image.getpixel(((l + r) // 2, t + int((b - t) * .07)))
    colors = [tuple(int(255 * c) for c in colorsys.hsv_to_rgb(n * 0.381966 % 1, 0.62, 0.72)) for n in range(LENGTH // SCENE)]
    off = lambda n: max(abs(a - b) for a, b in zip(seen, colors[n]))
    return min(range(len(colors)), key=off), off


def previewed(name, x, chapters=True):
    """What shows while a finger is on the bar at [x]: the right picture, over the finger, with the chapter's name."""
    shot(name)
    listed = nodes()
    image, note = box(listed, "image_preview"), box(listed, "chapter_note")
    wide = size()[0]
    if not result(image, f"{name}: a preview shows", [n.get("resource-id") for n in listed if n.get("resource-id")][:30]):
        return None
    _, off = scene_at(pixels(), image)
    at = time_of(x)
    # Either of the two when the finger is right where one begins
    near = {int((at + d) // SCENE) for d in (-1.5, 0, 1.5) if 0 <= at + d < LENGTH}
    result(min(off(n) for n in near) < 30, f"{name}: it's the picture of {clock(at)}", (image, sorted(near), [off(n) for n in near]))
    middle_x = (image[0] + image[2]) / 2
    # Or beside an end of the bar, where it stops
    beside = image[0] <= BAR[0] + 3 or image[2] >= BAR[2] - 3
    result(abs(middle_x - x) < 16 or beside, f"{name}: over the finger", (x, middle_x))
    result(image[0] >= 0 and image[2] <= wide and image[1] >= 0, f"{name}: all of it on the screen", (image, wide))
    named = next((c for t, c in reversed(CHAPTERS) if t <= at), None)
    if chapters:
        result(note and find(named, True, among=listed), f"{name}: with the chapter's name", named)
    else:
        result(not note, f"{name}: without a chapter's name", note)
    # The moon reaches 19 dp over the bar's middle
    middle_y = (BAR[1] + BAR[3]) / 2
    room = round((middle_y - 19 * DP - (note or image)[3]) / DP, 1)
    result(room >= 0, f"{name}: clear of the timer's marks", (f"{room} dp", image, note, BAR))
    return image


def let_go(name, x, y):
    finger("UP", x, y)
    time.sleep(1.5)
    listed = nodes()
    result(not box(listed, "image_preview") and not box(listed, "chapter_note"), f"{name}: gone once it's let go")
    s = session()
    result(abs(s["position"] - time_of(x)) < 6, f"{name}: and it plays on from there", (s, clock(time_of(x))))


def drag(name, *seconds, chapters=True):
    """Drags the bar through these places, looks at what shows at the last one, and lets go there."""
    y = look()
    finger("DOWN", x_of(seconds[0]), y)
    for s in seconds[1:]:
        finger("MOVE", x_of(s), y)
    time.sleep(1.2)
    x = x_of(seconds[-1])
    previewed(name, x, chapters)
    let_go(name, x, y)


def cut(name, x, wide=700, high=460):
    """The bar and what's over it, close up."""
    l, t, r, b = BAR
    left = max(0, min(x - wide // 2, size()[0] - wide))
    crop(name, left, max(0, b - high), wide, high + 20, 1)


def marks():
    """Where the timer stops and lands, in seconds, by its sheet; and when that was."""
    press("Sleep timer on")
    for _ in range(8):
        # Read again when the screen couldn't be
        said = [n.get("text") for n in nodes() if n.get("text")]
        after = lambda word: next((said[i + 1] for i, w in enumerate(said[:-1]) if w == word), None)
        values = [int(m[1]) * 60 + int(m[2]) if (m := re.search(r"(\d+):(\d\d)", after(w) or "")) else None for w in ("Goes back to", "Stops")]
        if all(values):
            break
        time.sleep(0.7)
    back()
    print("MARKS", values, flush=True)
    return values[0], values[1], time.time()


def left(place):
    """Where a mark is by now, as the clock went on since [marks] read it."""
    return place - (time.time() - seen)


setup(pref_player_autoplay=True, pref_player_buttons_menu=LAYOUT, pref_player_picture_in_picture_gesture=False,
      pref_sleep_rewind="on", pref_sleep_rewind_length="3")
start("Watch Later", 60)
# Runs faster in four parts side by side: EXTRA="SCENES=1 PART=2"
PART = os.environ.get("PART", "1234")

if "1" in PART:
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play("before")

    step("a finger that hasn't moved yet, the first of the video")
    y = look()
    finger("DOWN", x_of(600), y)
    time.sleep(1.2)
    previewed("first-touch", x_of(600))
    let_go("first-touch", x_of(600), y)
    finger("DOWN", x_of(1470), look())
    time.sleep(1.2)
    previewed("touch-at-the-end", x_of(1470))
    let_go("touch-at-the-end", x_of(1470), y)

    step("dragging, without a timer")
    drag("plain", 200, 500, 640)
    drag("first-sheet-to-second", 900, 1100, 1240)
    drag("left-end", 200, 60, 12)
    drag("right-end", 1300, 1450, 1494)

    step("with the timer's marks")
    drag("back-to-the-start", 1000, 300, 105)
    sleep_at("10 min")
    lands, stops, seen = marks()
    result(lands and stops, "the timer has both marks", (lands, stops))
    shot("marks")
    drag_from = 300
    y = look()
    for name, place in (("over-the-moon", stops), ("over-the-arrow", lands), ("between-them", None)):
        x0 = x_of(drag_from)
        finger("DOWN", x0, y)
        finger("MOVE", x_of(400), y)
        x = x_of(left(place) if place else (left(lands) + left(stops)) / 2)
        finger("MOVE", x, y)
        time.sleep(1.2)
        previewed(name, x)
        cut(f"{name}-close", x)
        # Back to where it was, so the marks don't move along
        finger("MOVE", x_of(105), y)
        finger("UP", x_of(105), y)
        time.sleep(1.5)
        _lands, _stops, _seen = marks()
        result(abs(_stops - left(stops)) < 14, f"{name}: the moon stays where it was", (_stops, left(stops)))
        lands, stops, seen = _lands, _stops, _seen

    step("dragging that begins on the moon")
    y = look()
    x0, x1 = x_of(left(stops)), x_of(left(stops) + 420)
    quickly(x0, y, x0 + 40, x0 + 120, x1)
    previewed("from-the-moon", x1)
    finger("UP", x1, y)
    time.sleep(1.5)
    result(abs(session()["position"] - time_of(x1)) < 12, "from-the-moon: it seeks", (session(), clock(time_of(x1))))

    step("holding the moon, and then the arrow")
    drag("back-again", 900, 300, 105)
    sleep_at("10 min")
    for name, which, by in (("moon", 1, 200), ("arrow", 0, 120)):
        lands, stops, seen = found = marks()
        y = look()
        was = session()["position"]
        x0, x1 = x_of(left(found[which])), x_of(left(found[which]) + by)
        finger("DOWN", x0, y - (30 if which else 0))
        time.sleep(1)
        listed = nodes()
        result(not box(listed, "image_preview") and not box(listed, "chapter_note"), f"held-{name}: no preview")
        for part in (.3, .7, 1):
            finger("MOVE", int(x0 + (x1 - x0) * part), y)
        time.sleep(1)
        shot(f"held-{name}")
        listed = nodes()
        result(not box(listed, "image_preview") and not box(listed, "chapter_note"), f"held-{name}: nor while it's moved")
        finger("UP", x1, y)
        time.sleep(1.5)
        listed = nodes()
        result(not box(listed, "image_preview"), f"held-{name}: nor after")
        result(abs(session()["position"] - was) < 3, f"held-{name}: what plays stays where it is", (was, session()))
        after = marks()
        result(abs(after[which] - (left(found[which]) + by)) < 25, f"held-{name}: it moved", (found, after))
        drag(f"after-the-{name}", 300, 420, 505)
        drag("back-again", 900, 300, 105)

    step("swiping over the picture")
    w, h = size()
    across = int(h * .4)
    quickly(int(w * .35), across, int(w * .4), int(w * .5), int(w * .6))
    shot("swiped")
    image = box(nodes(), "progress_scrubber_trickplay")
    result(image, "swiped: a preview shows", image)
    finger("UP", int(w * .6), across)
    time.sleep(1.5)
    print("swiped to", session())

    drag("back-again", 900, 300, 105)

    step("upright")
    press("Switch between portrait and landscape", pause=3)
    controls()
    sleep_at("10 min")
    lands, stops, seen = marks()
    y = look()
    x = x_of(left(stops))
    finger("DOWN", x_of(300), y)
    finger("MOVE", x_of(500), y)
    finger("MOVE", x, y)
    time.sleep(1.2)
    previewed("upright-over-the-moon", x)
    cut("upright-close", x)
    let_go("upright-over-the-moon", x, y)
    press("Switch between portrait and landscape", pause=3)

if "2" in PART:
    step("over the button that skips a sponsor")
    stop()
    flag("sponsor", "hw_boat0002")
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play()
    y = look()
    tap_at(x_of(46), y, pause=3)
    print("skip button:", box(nodes(), "btn_skip_segment"), session())
    finger("DOWN", x_of(300), y)
    finger("MOVE", x_of(900), y)
    finger("MOVE", x_of(1380), y)
    time.sleep(1.2)
    image = previewed("beside-the-skip-button", x_of(1380))
    over = box(nodes(), "btn_skip_segment")
    result(not over or not image or over[2] <= image[0] or over[0] >= image[2] or over[3] <= image[1], "the skip button isn't over the preview", (over, image))
    let_go("beside-the-skip-button", x_of(1380), y)
    flag("sponsor", None)

    step("the timer went off, and it went back")
    stop()
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play()
    drag("ahead", 300, 600, 905)
    sleep_at("5 min")
    lands, stops, seen = marks()
    y = look()
    finger("DOWN", x_of(left(stops)), y - 30)
    time.sleep(1)
    finger("MOVE", x_of(940), y)
    finger("MOVE", x_of(918), y)
    time.sleep(.5)
    finger("UP", x_of(918), y)
    time.sleep(1)
    print("stops at", marks())
    resume()
    for _ in range(40):
        time.sleep(1)
        s = session()
        if s.get("state") not in ("PLAYING", "3", "BUFFERING", "6"):
            break
    time.sleep(3)
    print("asleep", session(), words()[:30])
    shot("asleep")
    result(700 < session()["position"] < 780, "it went back three minutes", session())
    if not find("Hide player controls", True):
        back() if find("Drag handle", True) else None
    controls()
    drag("after-the-rewind", 700, 800, 865)

    step("JRWI's side")
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI", pause=3)
    open_page("lighthouse", "Tide Tables 1: The Lighthouse")
    play()
    drag("jrwi-start", 900, 300, 105)
    sleep_at("10 min")
    lands, stops, seen = marks()
    y = look()
    x = x_of(left(stops))
    finger("DOWN", x_of(300), y)
    finger("MOVE", x_of(500), y)
    finger("MOVE", x, y)
    time.sleep(1.2)
    previewed("jrwi-over-the-moon", x)
    cut("jrwi-close", x)
    let_go("jrwi-over-the-moon", x, y)

if "3" in PART:
    step("a video without any, after one that has them")
    stop()
    flag("no_previews", "hw_knots003")
    start("Watch Later", 60)
    if find("Switch to TubeArchivist"):
        tap("Switch to TubeArchivist", pause=3)
    open_page("knots", "Five knots worth knowing")
    play()
    y = look()
    finger("DOWN", x_of(300), y)
    finger("MOVE", x_of(640), y)
    time.sleep(1.2)
    shot("without-any")
    listed = nodes()
    result(not box(listed, "image_preview"), "none for a video Jellyfin has none of")
    result(find("New ribs", True, among=listed), "the chapter's name alone")
    let_go("without-any", x_of(640), y)

    step("a video without chapters")
    stop()
    flag("no_chapters", "hw_boat0001")
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 1")
    play()
    drag("no-chapters-start", 900, 300, 105, chapters=False)
    sleep_at("10 min")
    lands, stops, seen = marks()
    y = look()
    x = x_of(left(stops))
    finger("DOWN", x_of(300), y)
    finger("MOVE", x_of(500), y)
    finger("MOVE", x, y)
    time.sleep(1.2)
    previewed("no-chapters-over-the-moon", x, chapters=False)
    cut("no-chapters-close", x)
    let_go("no-chapters-over-the-moon", x, y)

    step("downloaded, without a connection")
    stop()
    flag("no_chapters", None)
    flag("no_previews", None)
    start("Watch Later", 60)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    tap("Download", exact=True, seconds=8)
    result(wait("Delete", 90, exact=True, must=False), "it's downloaded", words()[:20])
    print(tree("trickplay"))
    offline(True)
    before = len(asked("rickplay"))
    start("Downloads", 60)
    time.sleep(3)
    open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
    play()
    drag("offline", 200, 500, 1130)
    result(len(asked("rickplay")) == before, "from the phone, not the server", asked("rickplay")[-3:])
    offline(False)

if "4" in PART:
    step("the picture while the video loads again, after only the sound in the background")
    restart(pref_player_background_playback=True)
    for previews in (True, False):
        stop()
        flag("no_previews", None if previews else "hw_boat0002")
        name = "meanwhile" if previews else "meanwhile-without"
        start("Watch Later", 60)
        open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
        play()
        y = look()
        finger("DOWN", x_of(200), y)
        finger("MOVE", x_of(640), y)
        finger("UP", x_of(640), y)
        # It waits after play(), and only what plays goes on with the app away
        resume()
        time.sleep(3)
        before = len(asked("hls/0.aac"))
        shell("input keyevent HOME")
        time.sleep(16)
        flag("picture_late", "8")
        shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.PlayerActivity")
        time.sleep(1.5)
        at, image = session()["position"], pixels()
        shot(name)
        listed = words()
        result("Sound only" not in listed or find("Player settings"), f"{name}: no card for the sound", listed)
        wide, high = image.size
        if previews:
            _, off = scene_at(image, (0, 0, wide, high))
            near = {int((at + d) // SCENE) for d in (-3, 0, 1.5)}
            result(min(off(n) for n in near) < 30, f"{name}: the picture of {clock(at)}", [off(n) for n in near])
        else:
            result(max(image.getpixel((wide // 2, int(high * .07)))) < 12, f"{name}: black", image.getpixel((wide // 2, int(high * .07))))
        flag("picture_late", None)
        time.sleep(12)
        shot(name + "-after")
        result(playing(), f"{name}: the video plays again", session())
        # It's only in the log once it's let go
        result(len(asked("hls/0.aac")) > before, f"{name}: only the sound with the app away", asked("hls/0.aac")[-2:])
    flag("no_previews", None)

print("ASKED", *asked("rickplay"), sep="\n")
crashed()
app_log()
print("problems:", problems)
