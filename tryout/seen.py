#!/usr/bin/env python3
"""Marking picked videos seen and unseen, the size of a download, what folds in one movement, the pill of the time."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("seen")
flag("lines", 14)
flag("hostile")

ONE, TWO = "Rebuilding a wooden dinghy, part 1", "Rebuilding a wooden dinghy, part 2"
KNOTS = "Five knots worth knowing"


def toast():
    text = shell("dumpsys notification")
    at = text.find("Toast Queue")
    return re.findall(r"text=([^}\n]*)|TextToastRecord\{([^}]*)\}", text[at:at + 900])


def home():
    stop()
    start()
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)


def pick(*titles):
    """Picks videos of the server's list, each scrolled clear of the bar for the picked ones."""
    for title in titles:
        for up in (300, 300, 300, 300, -500, -500, -500, 300):
            place = find(title)
            if place and 400 < place[1] < 1700:
                break
            scroll(up)
        tap_at(*(find(title) or wait(title)), pause=1)


def filmed(name, place, seconds=4):
    """Films the screen while [place] is tapped, and keeps a picture every 0.2 s of it."""
    global film
    shell("rm -f /sdcard/fold.mp4")
    film = subprocess.Popen(["adb", "shell", f"screenrecord --time-limit {seconds} /sdcard/fold.mp4"])
    time.sleep(1.2)
    shell(f"input tap {place[0]} {place[1]}")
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


step("marking the picked ones seen")
home()
tap("Channels", exact=True, last=True, pause=3)
shot("channels")
before = words()
print("channels", before[:40])
tap("Harbour Workshop", pause=5)


def dots():
    return sum(n.get("content-desc") == "Unseen" for n in nodes())


scroll(900)
shot("channel-dots")
result(dots() == 2, "a dot on each of the two unseen ones", dots())
tap(TWO, pause=5)
back()
time.sleep(4)
shot("channel-one-opened")
result(dots() == 1, "none on the one just opened", dots())
ask_server("/api/unsee?id=hw_boat0002")
home()
tap("Channels", exact=True, last=True, pause=3)
tap("Harbour Workshop", pause=5)
tap("Server", exact=True, pause=4)
for _ in range(10):
    if find("Select all"):
        break
    scroll(900)
scroll(500)
pick(ONE, TWO)
shot("picked")
result(dots() == 2, "dots on the server side too", dots())
result("Mark seen" in words() and "Mark watched" in words(), "both buttons for two unseen ones", words()[-14:])
tap("Mark seen", exact=True, pause=0.8)
shot("marked")
print("toast", toast())
time.sleep(3)
told = [l for l in asked("POST /api/seen ")]
result(bool(told) and "hw_boat0001" in told[-1] and "hw_boat0002" in told[-1], "the coordinator was told of both", told)
result("Cancel" not in words(), "the bar is gone")
result(dots() == 0, "and the dots with them", dots())
pick(ONE, TWO)
result("Mark unseen" in words(), "seen ones offer the way back", words()[-14:])
shot("way-back")
tap("Mark unseen", exact=True, pause=4)
told = asked("POST /api/seen/unseen")
result(bool(told) and "hw_boat0001" in told[-1] and "hw_boat0002" in told[-1], "and back", told)
result(dots() == 2, "with their dots", dots())
pick(ONE, KNOTS)
result("Mark seen" in words(), "one of each: seen", words()[-14:])
tap("Mark seen", exact=True, pause=4)
print("seen now", ask_server("/api/seen?youtube_ids=hw_boat0001,hw_boat0002,hw_knots003,hw_short004"))
result(ask_server("/api/seen?youtube_ids=hw_boat0001,hw_boat0002")["seen"] == ["hw_boat0001"], "only the second is unseen")
print("sizes in the list", [w for w in words() if re.search(r"[MGk]i?B", w)])
home()
tap("Channels", exact=True, last=True, pause=3)
shot("channels-after")
print("channels", words()[:40])

step("holding a video")
home()
tap("Channels", exact=True, last=True, pause=3)
tap("Harbour Workshop", pause=5)
for _ in range(8):
    place = find(KNOTS)
    if place and place[1] < 1900:
        break
    scroll(500)
hold(KNOTS)
shot("video-held")
listed = words()
print("held", listed[-14:])
result("Mark as unwatched" in listed and "Mark as unseen" in listed, "a watched and seen one offers both back", listed[-14:])
result(all(w in listed for w in ("Save to Watch Later", "Save to playlist", "Share")), "with the playlists and sharing")
tap("Mark as unwatched", exact=True, pause=4)
told = [l for l in asked("PUT /api/progress") + asked("/api/watched/") if "hw_knots003" in l]
result(bool(told), "the servers are told", told[-2:])
hold(KNOTS)
result("Mark as watched" in words(), "and it's the other way around now", words()[-14:])
tap("Mark as unseen", exact=True, pause=4)
told = asked("POST /api/seen/unseen")
result(bool(told) and "hw_knots003" in told[-1], "the coordinator is told", told[-1:])
shot("video-unseen")

step("a video's page: its description and replies")
shell("settings put global animator_duration_scale 3")
home()
open_page("knots", KNOTS)
for _ in range(4):
    if find("Made up for trying"):
        break
    scroll(600)
place = find("Made up for trying")
shot("description")
filmed("description-opens", place)
listed = nodes()
shot("description-open")
text = next((n.get("text") for n in listed if "Made up for trying" in n.get("text", "")), "")
tall = next(([int(v) for v in re.findall(r"-?\d+", n.get("bounds"))] for n in listed if "Made up for trying" in n.get("text", "")), None)
filmed("description-folds", find("Made up for trying"))
short = next(([int(v) for v in re.findall(r"-?\d+", n.get("bounds"))] for n in nodes() if "Made up for trying" in n.get("text", "")), None)
print("open", tall, "folded", short)
result(bool(tall and short) and tall[3] - tall[1] > 1.5 * (short[3] - short[1]), "the description opens and folds")
shot("description-folded")
for _ in range(8):
    if find("Show 1 repl") or find("1 reply"):
        break
    scroll(700)
place = find("repl")
shot("replies")
if place:
    filmed("replies-open", place)
    result("A reply to it." in words(), "the reply shows")
    filmed("replies-fold", find("repl"))
    result("A reply to it." not in words(), "and goes")
else:
    result(False, "a comment with replies")
shell("settings put global animator_duration_scale 1")

step("a channel's description")
home()
tap("Channels", exact=True, last=True, pause=3)
tap("Harbour Workshop", pause=5)
shot("channel")
place = find("a made-up channel")
tap_at(*place, pause=2)
shot("channel-open")
tap_at(*(find("a made-up channel") or place), pause=2)
shot("channel-folded")

step("sizes")
home()
open_page("knots", KNOTS)
tap("Download", exact=True)
print("downloaded:", bool(wait("Delete", 60, exact=True, must=False)), flush=True)
tap("Server", exact=True, pause=3)
for _ in range(3):
    size_here = [w for w in words() if re.search(r"\d [MGk]i?B", w)]
    if size_here:
        break
    scroll(600)
print("on the server's side", size_here)
shot("video-server")
home()
tap("Downloads", exact=True, last=True, pause=4)
shot("downloads")
listed = [w for w in words() if re.search(r"\d [MGk]i?B", w)]
files = shell(f"find /storage/emulated/0/Android/data/{APP} -type f | xargs ls -la")
print("Downloads says", listed, "files", files)

step("the pill of the time")
open_page("wooden", TWO)
tap_at(*(find("Play", True) or find("left")), pause=6)
pause()


def pill():
    boxes = {}
    for n in controls():
        name = n.get("resource-id", "").rsplit("/", 1)[-1]
        if name in ("time_pill", "time_left", "exo_position", "exo_duration", "time_divider"):
            boxes[name] = [int(v) for v in re.findall(r"-?\d+", n.get("bounds"))] + [n.get("text")]
    return boxes


standard = pill()
print("standard", standard)
shot("time")
l, t, r, b, _ = standard["time_pill"]
tap_at((l + r) // 2, (t + b) // 2, pause=1.5)
left = pill()
print("left", left)
shot("time-left")
a, c = standard["time_pill"], left["time_pill"]
result(a[:4] == c[:4], "the pill stays as wide", f"{a} {c}")
x = left.get("time_left")
result(bool(x) and abs((x[0] + x[2]) - (c[0] + c[2])) <= 2 and x[4].startswith("−"), "the time left is in its middle", x)
result("exo_duration" not in left and "exo_position" not in left, "and alone")
tap_at((l + r) // 2, (t + b) // 2, pause=1.5)
result(pill()["time_pill"][:4] == a[:4], "and back")
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(3)
tap_at((l + r) // 2, (t + b) // 2, pause=0.5) if False else None
print("sideways", pill())
shot("sideways")
crashed()
print("problems:", problems)
