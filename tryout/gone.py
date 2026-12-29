#!/usr/bin/env python3
"""The page's download button once its download, from days ago, is deleted from the popup."""
import sys
import time
import urllib.request

from helpers import *  # noqa: F403
import helpers


def finish(**what):
    urllib.request.urlopen("http://localhost:8095/api/finish?" + "&".join(f"{k}={v}" for k, v in what.items()).replace(" ", "%20")).read()


def open_page(word, title):
    tap("Search", exact=True)
    shell(f"input text '{word}'")
    time.sleep(2)
    shell("input keyevent ENTER")
    time.sleep(1.5)
    tap_at(*wait(title, last=True), pause=3)


def forget_the_job():
    """What Android does a day after a download finished."""
    stop()
    db = f"{DATA}/no_backup/androidx.work.workdb"
    for suffix in ("", "-wal", "-shm"):
        adb("pull", db + suffix, "/tmp/work.db" + suffix)
    c = sqlite3.connect("/tmp/work.db")
    print("jobs", c.execute("select worker_class_name, state from workspec").fetchall())
    c.execute("delete from workspec where worker_class_name like '%MediaDownloadWorker'")
    c.commit()
    c.execute("pragma wal_checkpoint(truncate)")
    c.execute("pragma journal_mode=delete")
    c.close()
    shell(f"rm -f {db}-wal {db}-shm")
    put("/tmp/work.db", db)


def check(name, video=None, post=None):
    before = [w for w in words() if w in ("Delete", "Downloaded", "Download")]
    finish(**({"video": video} if video else {"post": post}), device="Living room")
    asked = bool(wait("Delete the download?", 25, must=False))
    shot(f"{name}-asked")
    x, y = find("Keep", True) or (0, 0)
    tap_at(930, y, pause=6)
    after = [w for w in words() if w in ("Delete", "Downloaded", "Download")]
    shot(f"{name}-after")
    print(f"RESULT {'ok ' if after == ['Download'] else 'BAD'} {name}: asked {asked}, before {before}, after {after}", flush=True)
    crashed()


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
helpers.SETTINGS.update({"pref_coordinator_url": "http://10.0.2.2:8095", "pref_coordinator_token": "t"})
seed()
start("Watch Later", 60)
open_page("dinghy", "Rebuilding a wooden dinghy, part 1")
tap("Download", exact=True)
wait("Delete", 60, exact=True, must=False)
back(2)
tap("Home", exact=True, last=True)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Download", exact=True)
wait("Downloaded", 60, exact=True, must=False)
shot("jrwi-downloaded")
time.sleep(4)
forget_the_job()
start("Watch Later", 60)
open_page("dinghy", "Rebuilding a wooden dinghy, part 1")
check("TubeArchivist", video="hw_boat0001")
back(2)
tap("Home", exact=True, last=True)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
check("JRWI", post=101)

step("a queue whose pictures aren't on the phone yet")
with open(f"{MOCK}/flag-hold", "w") as file:
    file.write("1")
for title in ("Tide Tables 2: Low Water", "Lantern Company 1: Sparks", "Schedule for January"):
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI")
    time.sleep(2)
    open_page(title.split()[-1].lower(), title)
    if "Tide" in title:
        tap("Audio", exact=True, last=True)
    if not tap("Download", exact=True, must=False, seconds=5):
        problems.pop()
        tap("Download, to read")
    time.sleep(3)
for word, title in (("owls", "Listening for owls"), ("shortwave", "Shortwave for beginners")):
    stop()
    start("Watch Later", 60)
    open_page(word, title)
    tap("Download", exact=True)
    time.sleep(3)
    shot(word)
stop()
with open(f"{MOCK}/flag-hold_playlists", "w") as file:
    file.write("1")
shell(f"rm -rf {DATA}/files/images")
start("Watch Later", 60)
tap("Downloads", exact=True, last=True, pause=2)
shot("queue-ta")
print("images on the phone:", tree("images"))
tap("Home", exact=True, last=True)
tap("Switch to JRWI")
tap("Downloads", exact=True, last=True, pause=3)
shot("queue-jrwi")
crashed()
print("problems:", problems)
