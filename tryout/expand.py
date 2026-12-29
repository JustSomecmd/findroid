#!/usr/bin/env python3
"""The small window opened up to the full screen around the end of what plays, filmed: the player has to
fill the screen, and the question about the download is asked once."""
import threading

from kit import *  # noqa: F403

KIND = os.environ.get("KIND", "jrwi")
OFFSETS = [float(o) for o in os.environ.get("OFFSETS", "-1.2,-0.5,0.0,0.5,1.2,2.5").split(",")]
DELETE = "Delete the download?"


def title():
    return (session().get("title") or "").split(",")[0]


def overlay():
    out = shell("dumpsys window windows")
    return [w.split("\n")[0].strip() for w in out.split("Window #")[1:] if "ty=APPLICATION_OVERLAY" in w and APP in w]


def pinned(settled=False):
    """Where the small window is, or None without one; [settled] waits until it has shrunk."""
    for _ in range(14 if settled else 1):
        text = shell("dumpsys activity activities")
        m = re.search(r"mode=pinned[^\n]*\n.*?(?:mBounds=Rect\((-?\d+), (-?\d+) - (-?\d+), (-?\d+)\)|bounds=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\])", text, re.S)
        box = tuple(int(g) for g in m.groups() if g is not None) if m else None
        if not settled or box and box[2] - box[0] < 900:
            return box
        time.sleep(.7)
    return None


def search_for(word, title):
    """As open_page, again when the emulator dropped a letter."""
    for _ in range(4):
        tap("Search", exact=True)
        shell(f"input text '{word}'")
        time.sleep(2.5)
        shell("input keyevent ENTER")
        time.sleep(2.5)
        if "mInputShown=true" in shell("dumpsys input_method"):
            shell("input keyevent 111")
            time.sleep(1.5)
        place = find(title, last=True)
        if place:
            tap_at(*place, pause=3)
            return
        for _ in range(3):
            if find("Home", True):
                break
            back()
    raise SystemExit(f"{title} not found")


def film(name, act, seconds=9):
    """Films the screen while [act] runs, and shows ten pictures a second of it."""
    global count
    shell("rm -f /sdcard/film.mp4")
    camera = threading.Thread(target=lambda: shell(f"screenrecord --bit-rate 6000000 --time-limit {seconds} /sdcard/film.mp4"))
    camera.start()
    time.sleep(1.2)
    act()
    camera.join()
    time.sleep(.5)
    adb("pull", "/sdcard/film.mp4", f"{SHOTS}/{name}.mp4")
    helpers.count += 1
    path = f"{SHOTS}/{helpers.count:02d}-film-{name}.jpg"
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", f"{SHOTS}/{name}.mp4", "-vf",
                    f"fps=6,scale=240:240:force_original_aspect_ratio=decrease,pad=240:240:(ow-iw)/2:(oh-ih)/2:gray,tile=9x6", "-frames:v", "1", "-q:v", "5", path])
    if os.path.exists(path):
        data = base64.b64encode(open(path, "rb").read()).decode()
        for at in range(0, len(data), 4000):
            print(f"SHOT {helpers.count:02d}-film-{name} {data[at:at + 4000]}")
    sys.stdout.flush()


def stills(name, act, first=1.0):
    """Pictures of the screen itself, one after the other, from just before [act] is done."""
    shell("rm -f /sdcard/c*.raw")
    camera = threading.Thread(target=lambda: shell("for i in 01 02 03 04 05 06 07 08 09 10 11 12 13 14 15 16; do screencap /sdcard/c$i.raw; done; ls -l --full-time /sdcard/c*.raw | awk '{print $7}' > /sdcard/times.txt"))
    act(lambda: camera.start())
    camera.join()
    print("STILLS", name, shell("cat /sdcard/times.txt").split()[:24])
    from PIL import Image
    helpers.count += 1
    sheet = Image.new("RGB", (8 * 330, 2 * 330), "gray")
    for n in range(16):
        local = f"/tmp/c{n + 1:02d}.raw"
        adb("pull", f"/sdcard/c{n + 1:02d}.raw", local)
        try:
            raw = open(local, "rb").read()
            w, h = int.from_bytes(raw[:4], "little"), int.from_bytes(raw[4:8], "little")
            im = Image.frombuffer("RGBA", (w, h), raw[len(raw) - w * h * 4:], "raw", "RGBA", 0, 1).convert("RGB")
            im.thumbnail((324, 324))
            sheet.paste(im, (n % 8 * 330, n // 8 * 330))
        except (OSError, ValueError) as e:
            print("no still", n, e)
    path = f"{SHOTS}/{helpers.count:02d}-stills-{name}.jpg"
    sheet.save(path, quality=80)
    data = base64.b64encode(open(path, "rb").read()).decode()
    for at in range(0, len(data), 4000):
        print(f"SHOT {helpers.count:02d}-stills-{name} {data[at:at + 4000]}")
    sys.stdout.flush()


def inside(name):
    """Whether the player's views are where they belong, as the app sees it."""
    listed = nodes()
    w, h = size()
    off = []
    for n in listed:
        l, t, r, b = map(int, re.findall(r"-?\d+", n.get("bounds")))
        if n.get("package") == APP and (l < 0 or t < 0 or r > w or b > h):
            off.append((n.get("resource-id", "")[-20:], n.get("bounds")))
    print("VIEWS", name, (w, h), "off screen:", off[:8], flush=True)
    return not off


def state(name):
    text = shell("dumpsys activity activities")
    for m in re.finditer(r"\* Task\{[^\n]*\n(?:[^\n]*\n){0,14}", text):
        if APP in m[0]:
            print("TASK", name, re.sub(r"\s+", " ", m[0])[:420])
    out = shell("dumpsys window windows")
    for w in out.split("Window #")[1:]:
        if "PlayerActivity" in w.split("\n")[0]:
            print("WINDOW", name, w.split("\n")[0].strip(), re.findall(r"(?:mFrame|frame|display|parent)=\[[^ ]*", w)[:5],
                  re.findall(r"mSurfacePosition=[^\n]*|mGlobalScale[^\n]*|surface=[^\n]*", w)[:4])
    layers = shell("dumpsys SurfaceFlinger")
    for m in re.finditer(r"[^\n]*(?:PlayerActivity|Task=\d+)[^\n]*\n(?:[^\n]*\n){0,10}", layers):
        if "PlayerActivity" in m[0] and "eometry" in m[0]:
            print("LAYER", name, re.sub(r"\s+", " ", m[0])[:300])
            break


def open_what_plays():
    stop()
    if KIND == "jrwi":
        start("Watch Later", 60)
        if find("Switch to JRWI"):
            tap("Switch to JRWI")
        time.sleep(2)
        search_for("lighthouse", "Tide Tables 1: The Lighthouse")
    elif KIND == "list":
        start("Watch Later", 60)
        tap("Channels", exact=True, last=True)
        tap("Playlists", exact=True, pause=2)
        tap("Quiet evenings", pause=3)
    else:
        start("Watch Later", 60)
        search_for("wooden", "Rebuilding a wooden dinghy, part 2")


def round_at(offset):
    name = f"{KIND}{offset:+.1f}"
    step(name)
    open_what_plays()
    if KIND == "list":
        tap("Play all", exact=True, pause=6)
        pause()
        controls()
    else:
        if find("Download", True):
            tap("Download", exact=True)
            print("downloaded", bool(find("Delete", True) or find("Downloaded", True) or wait("Delete", 60, exact=True, must=False)), words()[:14])
        play()
    seek(.5 if REOPEN else .55, controls())
    if REOPEN:
        # Plays on with nothing on screen, and comes back as a small window with the app
        resume()
        time.sleep(1)
        shell("input keyevent HOME")
        time.sleep(2)
        shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.MainActivity")
        time.sleep(3)
        print("REOPENED", pinned(), flush=True)
        shell("input keyevent HOME")
    elif BUTTON:
        # Where the home key doesn't open the window by itself. Paused, so the controls stay
        press("Picture-in-picture", pause=3)
        shell("input keyevent HOME")
        time.sleep(2)
        resume()
    else:
        resume()
        # The window only opens by itself while it plays, not while it's still loading
        for _ in range(12):
            time.sleep(1)
            if session().get("state") in ("PLAYING", "3"):
                break
        print("BEFORE HOME", session().get("state"), [l.strip()[:220] for l in shell("dumpsys activity activities").splitlines() if "autoEnter" in l or "pictureInPictureArgs" in l][:3], flush=True)
        shell("input keyevent HOME")
    if BUTTON:
        time.sleep(1)
    box = pinned(settled=True)
    print("PINNED", box, session(), flush=True)
    if not box:
        print("PINNED?", [l.strip()[:200] for l in shell("dumpsys activity activities").splitlines() if "pinned" in l.lower()][:6])
        print("PIP LOG", shell("logcat -d -v time | grep -iE 'pictureinpicture|enterPip|PipTransition|wm_enter_pip|PipScheduler' | tail -12"))
        return result(False, f"{name}: the small window opens")
    x, y = (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
    s = session()
    end = time.time() + LENGTH - s["position"]
    print("ends in", round(end - time.time(), 1), flush=True)
    time.sleep(max(0, end - time.time() - 4))
    def open_up(ready=lambda: None):
        time.sleep(max(0, end + offset - 1.3 - time.time()))
        shell(f"input tap {x} {y}")
        time.sleep(max(0, end + offset - time.time()))
        now = pinned() or box
        ready()
        shell(f"input tap {(now[0] + now[2]) // 2} {(now[1] + now[3]) // 2}")
        print("opened up", round(time.time() - end, 2), "after the end", flush=True)

    if STILLS:
        stills(name, open_up)
    else:
        film(name, open_up, 12)
    print("pinned still:", pinned(), "| plays", session(), flush=True)
    shot(f"after-{name}")
    state(name)
    print("ON SCREEN", name, words()[:30], flush=True)
    result(inside(name), f"{name}: the player's views are on the screen")
    asked = sum(DELETE in w for w in words())
    print("ASKED", name, "in the app", asked, "over other apps", overlay(), flush=True)
    result(not (asked and overlay()), f"{name}: the download is asked about once")
    crashed()
    for word in ("Keep",):
        if find(word, True):
            tap(word, exact=True)


import base64  # noqa: E402
import subprocess  # noqa: E402
BUTTON = os.environ.get("BUTTON") == "1"
REOPEN = os.environ.get("REOPEN") == "1"
STILLS = os.environ.get("STILLS") == "1"
LENGTH = float(os.environ.get("LENGTH", "60"))
setup(pref_player_autoplay=os.environ.get("AUTOPLAY", "0") == "1", pref_player_autoplay_jrwi=True,
      pref_player_picture_in_picture_gesture=not REOPEN, **({"pref_player_buttons_menu": "pip:top,autoplay:top,rotate:bottom"} if BUTTON else {}),
      pref_player_background_playback=os.environ.get("BACKGROUND", "1") == "1",
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")
shell(f"appops set {APP} SYSTEM_ALERT_WINDOW allow")
for scale in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
    shell(f"settings put global {scale} {os.environ.get('SLOW', '1')}")
print("ANDROID", shell("getprop ro.build.version.release").strip(), shell("wm size").strip(),
      "pip2", re.findall(r"[^\n]*enable_pip2[^\n]*", shell("cmd device_config list 2>/dev/null; cmd flag list 2>/dev/null"))[:3])
for o in OFFSETS:
    try:
        round_at(o)
    except SystemExit as e:
        print("gave up on", o, e, flush=True)
        shell("input keyevent HOME")
print("problems:", problems)
