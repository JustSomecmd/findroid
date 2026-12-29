"""Driving the app on an emulator: taps by the words on screen, pictures into the log."""
import base64
import os
import re
import sqlite3
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ElementTree

APP = os.environ.get("APP", "dev.jdtech.jellyfin.debug")
DATA = f"/data/data/{APP}"
SHOTS = os.environ.get("SHOTS", "shots")
MOCK = os.environ.get("MOCK", "/tmp/mock")
os.makedirs(SHOTS, exist_ok=True)
NS = uuid.UUID("12345678-1234-5678-1234-567812345678")
problems = []


def adb(*args, check=False, binary=False):
    try:
        out = subprocess.run(["adb", *args], check=check, capture_output=True, timeout=120).stdout
    except subprocess.TimeoutExpired:
        if subprocess.run(["adb", "devices"], capture_output=True, timeout=60).stdout.count(b"device") < 2:
            raise SystemExit("the emulator is gone")
        out = b""
    return out if binary else out.decode(errors="replace")


def shell(command):
    return adb("shell", command)


def nodes():
    for _ in range(6):
        shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml")
        text = shell("cat /sdcard/ui.xml")
        try:
            return list(ElementTree.fromstring(text[text.index("<?xml"):]).iter("node"))
        except (ValueError, ElementTree.ParseError):
            time.sleep(0.7)
    return []


def middle(node):
    left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
    return (left + right) // 2, (top + bottom) // 2


def find(words, exact=False, last=False, among=None):
    listed = nodes() if among is None else among
    # A slow emulator's launcher, not the app
    for node in listed:
        if node.get("text") == "Wait" and any("responding" in n.get("text", "") for n in listed):
            print("Dismissed: " + "; ".join(n.get("text") for n in listed if "responding" in n.get("text", "")), flush=True)
            x, y = middle(node)
            shell(f"input tap {x} {y}")
            time.sleep(2)
            listed = nodes()
            break
    for node in reversed(listed) if last else listed:
        for value in (node.get("text", ""), node.get("content-desc", "")):
            if value.lower() == words.lower() or (not exact and words.lower() in value.lower()):
                x, y = middle(node)
                if y > 0:
                    return x, y
    return None


def words():
    return [w for w in (n.get("text") or n.get("content-desc") for n in nodes()) if w]


def wait(what, seconds=25, exact=False, last=False, must=True):
    end = time.time() + seconds
    while time.time() < end:
        place = find(what, exact, last)
        if place:
            return place
        time.sleep(0.5)
    print(f"MISSING '{what}'. On screen: {words()}", flush=True)
    problems.append(what)
    shot("missing-" + re.sub(r"\W+", "-", what)[:20])
    if must:
        raise SystemExit(f"'{what}' never showed")
    return None


def gone(what, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        if not find(what):
            return True
        time.sleep(0.5)
    return False


def tap(what, exact=False, seconds=25, last=False, must=True, pause=1.2):
    place = wait(what, seconds, exact, last, must)
    if place:
        shell(f"input tap {place[0]} {place[1]}")
        time.sleep(pause)
    return place


def double_tap(x, y, pause=2.5):
    """Two taps a tenth of a second apart, from one program: two programs start too far apart on a slow emulator."""
    script = f"type= raw events\\ncount= 1\\nspeed= 1.0\\nstart data >>\\nTap({x},{y},40)\\nUserWait(110)\\nTap({x},{y},40)\\n"
    shell(f"printf '{script}' > /data/local/tmp/double.txt; monkey -f /data/local/tmp/double.txt 1")
    time.sleep(pause)


def tap_at(x, y, pause=1.2):
    shell(f"input tap {x} {y}")
    time.sleep(pause)


def scroll(amount=1000):
    top, bottom = (1700, 1700 - amount) if amount > 0 else (700, 700 - amount)
    shell(f"input swipe 540 {top} 540 {bottom} 500")
    time.sleep(1)


def swipe(left=True):
    shell("input swipe 950 1200 120 1200 250" if left else "input swipe 120 1200 950 1200 250")
    time.sleep(1.2)


def back(times=1):
    for _ in range(times):
        shell("input keyevent BACK")
        time.sleep(1.2)


def hide_keyboard():
    if "mInputShown=true" in shell("dumpsys input_method"):
        back()


count = int(os.environ.get("COUNT", "0"))


def shot(name):
    global count
    count += 1
    path = f"{SHOTS}/{count:02d}-{name}"
    with open(f"{path}.png", "wb") as file:
        file.write(adb("exec-out", "screencap", "-p", binary=True))
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", f"{path}.png", "-vf",
                    "scale='if(gt(iw,ih),800,400)':-1", "-q:v", "6", f"{path}.jpg"])
    if os.path.exists(f"{path}.jpg"):
        with open(f"{path}.jpg", "rb") as file:
            data = base64.b64encode(file.read()).decode()
        for at in range(0, len(data), 4000):
            print(f"SHOT {count:02d}-{name} {data[at:at + 4000]}")
    sys.stdout.flush()


def crashed():
    log = adb("logcat", "-d", "-b", "crash")
    # The app's own, not the test tool's (uiautomator falls over now and then)
    if f"Process: {APP}" in log or f">>> {APP}" in log:
        print("CRASH\n" + log[-6000:], flush=True)
        problems.append("crash")
        adb("logcat", "-b", "crash", "-c")
        return True
    return False


def prefs(**values):
    """Writes the app's settings; the app has to be stopped."""
    out = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", "<map>"]
    for name, value in values.items():
        if isinstance(value, bool):
            out.append(f'<boolean name="{name}" value="{str(value).lower()}" />')
        elif isinstance(value, int):
            out.append(f'<int name="{name}" value="{value}" />')
        else:
            out.append(f'<string name="{name}">{value}</string>')
    out.append("</map>")
    with open("/tmp/prefs.xml", "w") as file:
        file.write("\n".join(out))
    put("/tmp/prefs.xml", f"{DATA}/shared_prefs/{APP}_preferences.xml")


def put(local, remote):
    owner = shell(f"stat -c %u:%g {DATA}").strip()
    adb("push", local, "/data/local/tmp/put")
    shell(f"mkdir -p $(dirname {remote}); cp /data/local/tmp/put {remote}; chown {owner} $(dirname {remote}) {remote}; "
          f"chmod 660 {remote}; restorecon -R $(dirname {remote})")


SETTINGS = {
    "pref_current_server": "server1", "pref_ta_url": "http://10.0.2.2:8000", "pref_ta_token": "ta-token",
    "pref_jrwi_url": "http://10.0.2.2:8090", "pref_jrwi_token": "jrwi-token", "pref_offline_mode": False,
    "pref_permission_local_network_decided": True, "pref_downloads_mobile_data": True, "pref_dynamic_colors": False,
}


def seed():
    """Signs in to the pretend servers, by writing what the app keeps of them."""
    local = "/tmp/servers.db"
    for suffix in ("", "-wal", "-shm"):
        if os.path.exists(local + suffix):
            os.remove(local + suffix)
        adb("pull", f"{DATA}/databases/servers{suffix}", local + suffix)
    db = sqlite3.connect(local)
    user, address = str(uuid.uuid5(NS, "user")), str(uuid.uuid5(NS, "address"))
    db.execute("insert into servers (id, name, currentServerAddressId, currentUserId) values ('server1', 'Pretend', ?, ?)",
               (address, user))
    db.execute("insert into serverAddresses (id, serverId, address) values (?, 'server1', 'http://10.0.2.2:8096')", (address,))
    db.execute("insert into users (id, name, serverId, accessToken) values (?, 'Marlow', 'server1', 'jf-token')", (user,))
    db.commit()
    db.execute("pragma wal_checkpoint(truncate)")
    db.execute("pragma journal_mode=delete")
    db.close()
    shell(f"rm -f {DATA}/databases/servers-wal {DATA}/databases/servers-shm")
    put(local, f"{DATA}/databases/servers")
    prefs(**SETTINGS)


def start(wait_for=None, seconds=40):
    shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.MainActivity")
    time.sleep(3)
    if wait_for:
        wait(wait_for, seconds)


def stop():
    shell(f"am force-stop {APP}")
    time.sleep(1)


def offline(on):
    stop()
    text = shell(f"cat {DATA}/shared_prefs/{APP}_preferences.xml")
    text = re.sub(r'(name="pref_offline_mode" value=")\w+', rf"\g<1>{str(on).lower()}", text)
    with open("/tmp/prefs.xml", "w") as file:
        file.write(text)
    put("/tmp/prefs.xml", f"{DATA}/shared_prefs/{APP}_preferences.xml")


def requests():
    with open(f"{MOCK}/requests.log") as file:
        return file.read().splitlines()


def tree(path):
    return shell(f"cd {DATA}/files && find {path} -type f | sort | xargs ls -la").strip()


def step(what):
    print(f"STEP {what}", flush=True)


def crop(name, x, y, w, h, scale=4):
    """A part of the screen, enlarged without smoothing."""
    global count
    count += 1
    path = f"{SHOTS}/{count:02d}-{name}"
    with open(f"{path}.png", "wb") as file:
        file.write(adb("exec-out", "screencap", "-p", binary=True))
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", f"{path}.png", "-vf",
                    f"crop={w}:{h}:{x}:{y},scale=iw*{scale}:ih*{scale}:flags=neighbor", "-q:v", "2", f"{path}.jpg"])
    with open(f"{path}.jpg", "rb") as file:
        data = base64.b64encode(file.read()).decode()
    for at in range(0, len(data), 4000):
        print(f"SHOT {count:02d}-{name} {data[at:at + 4000]}")
    from PIL import Image
    picture = Image.open(f"{path}.png").convert("RGB")
    print("COLUMN", name, [picture.getpixel((x + w // 2, y + n)) for n in range(h)])
    sys.stdout.flush()
