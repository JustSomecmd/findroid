#!/usr/bin/env python3
"""Zooming in the video player: pinching, looking around, filling the screen, and what one finger still does."""
import io
import subprocess

from PIL import Image

from kit import *  # noqa: F403


def screen():
    return Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")


def differs(a, b, box=None):
    """How much of two screens differs, from 0 to 1, in the middle unless a box is given."""
    w, h = a.size
    box = box or (int(w * .2), int(h * .25), int(w * .8), int(h * .75))
    one, two = (i.crop(box).resize((60, 34)).getdata() for i in (a, b))
    return sum(max(abs(x - y) for x, y in zip(p, q)) > 40 for p, q in zip(one, two)) / (60 * 34)


def bar(picture):
    """Whether the left edge is empty, as beside a video that's shown whole."""
    w, h = picture.size
    return sum(max(picture.getpixel((int(w * .02), int(h * y / 20)))) < 24 for y in range(4, 17)) > 10


def touchscreen():
    """The emulator's touchscreen, with how far its places go."""
    listed = shell("getevent -pl")
    for part in listed.split("add device")[1:]:
        if "ABS_MT_SLOT" not in part or "multi_touch_1\"" not in part:
            continue
        most = [int(re.search(rf"ABS_MT_POSITION_{axis}.*?max (\d+)", part)[1]) for axis in "XY"]
        return re.search(r"(/dev/input/event\d+)", part)[1], most
    print("NO TOUCHSCREEN", listed[:3000], flush=True)
    raise SystemExit("no touchscreen to pinch on")


def on_glass(x, y, w, h):
    """A place on the screen as it's held, [w] by [h], on the touchscreen, which is always upright."""
    turned = re.search(r"mCurrentRotation=ROTATION_(\d+)|mDisplayRotation=ROTATION_(\d+)|rotation (\d)", shell("dumpsys window displays"))
    turned = next(int(g) for g in turned.groups() if g)
    if turned in (90, 1):
        x, y, w, h = h - y, x, h, w
    elif turned in (270, 3):
        x, y, w, h = y, w - x, h, w
    return x / w, y / h


def pinch(apart, to, at=None, slide=(0, 0), steps=14):
    """Two fingers from [apart] to [to] pixels apart around [at], which slides along, and then off the screen."""
    device, most = touchscreen()
    w, h = size()
    x, y = at or (w // 2, h // 2)
    ends = [(on_glass(x + way * apart / 2, y, w, h), on_glass(x + slide[0] + way * to / 2, y + slide[1], w, h)) for way in (-1, 1)]
    lines = []
    send = lambda *event: lines.append(f"sendevent {device} " + " ".join(map(str, event)))
    for step in range(steps + 1):
        part = step / steps
        for finger, (first, last) in enumerate(ends):
            place = [a + (b - a) * part for a, b in zip(first, last)]
            send(3, 47, finger)
            if step == 0:
                send(3, 57, 100 + finger)
                send(3, 58, 500)
            send(3, 53, int(place[0] * most[0]))
            send(3, 54, int(place[1] * most[1]))
        if step == 0:
            send(1, 330, 1)
        send(0, 0, 0)
    for finger in (0, 1):
        send(3, 47, finger)
        send(3, 57, -1)
        send(0, 0, 0)
    send(1, 330, 0)
    send(0, 0, 0)
    subprocess.run(["adb", "shell", "cat > /data/local/tmp/pinch.sh"], input="\n".join(lines).encode())
    shell("sh /data/local/tmp/pinch.sh")
    # The box is gone a second after, which this is often too late for
    said = [w for w in words() if re.fullmatch(r"\d\.\dx|Fills the screen|Original size", w)]
    time.sleep(1.5)
    print("pinch", apart, to, said, flush=True)
    return said


def drag(dx, dy):
    w, h = size()
    shell(f"input swipe {w // 2} {h // 2} {w // 2 + dx} {h // 2 + dy} 500")
    time.sleep(1)


def volume():
    m = re.search(r"volume is (\d+)", shell("cmd media_session volume --stream 3 --get"))
    return m and m.group(1)


def bare():
    """The screen without the controls."""
    for _ in range(4):
        if not find("Hide player controls", True):
            return screen()
        tap_at(300, 330, pause=1.5)
    return screen()


setup(pref_player_autoplay=True, pref_player_picture_in_picture_gesture=False)
start("Watch Later", 60)
open_page("dinghy", "Rebuilding a wooden dinghy, part 2")
play()
whole = bare()
shot("whole")
result(bar(whole), "whole at first, with a bar at the side")

step("filling the screen")
said = pinch(400, 480)
filled = bare()
shot("filled")
result(not bar(filled), "a small pinch fills the screen", said)
before = volume()
shell(f"input swipe {int(size()[0] * .8)} 700 {int(size()[0] * .8)} 300 500")
time.sleep(1.5)
result(volume() != before, "a swipe still changes the volume", (before, volume()))
time.sleep(1)
result(differs(filled, bare()) < .1, "and the picture stays where it is")
said = pinch(480, 400)
result(bar(bare()) and differs(whole, bare()) < .1, "and a small one back shows it whole", said)

step("zooming in")
said = pinch(200, 700)
close = bare()
shot("close")
result(not bar(close) and differs(whole, close) > .3, "larger, and it stays so", said)
before, where = volume(), session()
drag(500, 200)
moved = bare()
shot("moved")
result(differs(close, moved) > .3, "a finger moves the picture")
result(volume() == before and abs(session()["position"] - where["position"]) < 1, "and not the volume or the place", (volume(), session()))
for _ in range(6):
    drag(900, 400)
result(not bar(bare()), "no edge comes away from the screen's")
shot("corner")
double_tap(int(size()[0] * .85), size()[1] // 2)
result(session()["position"] > where["position"] + 3, "two taps still skip", session())
controls()
shot("close-with-controls")
result(find("Player settings"), "a tap brings the controls")
bare()

step("the most, and sliding along")
for _ in range(4):
    said = pinch(200, 800)
shot("most")
print("most", said)
result(not said or said == ["8.0x"], "eight times at most", said)
for _ in range(6):
    said = pinch(900, 150)
result(bar(bare()), "back to whole", said)
corner = pinch(200, 500, at=(int(size()[0] * .3), int(size()[1] * .35)))
first = bare()
w, h = size()
spot = (int(w * .3), int(h * .35))
print("under the fingers", whole.getpixel(spot), first.getpixel(spot))
result(max(abs(a - b) for a, b in zip(whole.getpixel(spot), first.getpixel(spot))) < 60, "what was between the fingers is still there", (whole.getpixel(spot), first.getpixel(spot)))
pinch(500, 200)
pinch(500, 200)
pinch(200, 500, at=(int(size()[0] * .3), int(size()[1] * .35)), slide=(400, 150))
result(differs(first, bare()) > .2, "sliding along while zooming shows another part", corner)
shot("slid")

step("beside the comments")
press("Show the comments", pause=3)
shot("comments")
place = find("Hide the comments", True, True, among=controls())
tap_at(*place, pause=3) if place else back()
result(not bar(bare()), "zoomed in again once they're closed")
shot("comments-closed")

step("upright")
press("Switch between portrait and landscape", pause=4)
shot("upright")
for _ in range(5):
    pinch(700, 150)
upright = bare()
shot("upright-whole")
pinch(200, 500)
result(differs(upright, bare(), (0, 0, *upright.size)) > .2, "zooms upright too")
shot("upright-close")
h = size()[1]
w = size()[0]
pinch(700, 150)
pinch(700, 150)
before = volume()
shell(f"input swipe {int(w * .8)} {int(h * .8)} {int(w * .8)} {int(h * .6)} 500")
time.sleep(1)
result(volume() != before, "the volume's swipe works on the lower half too", (before, volume()))

step("the lock")
press("Switch between portrait and landscape", pause=4)
press("Player settings")
tap("Lock", exact=False, must=False, seconds=4, pause=2)
locked = screen()
pinch(200, 700)
time.sleep(2)
result(differs(locked, screen()) < .2, "nothing zooms while it's locked")
shot("locked")
crashed()
print("problems:", problems)
