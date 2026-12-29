#!/usr/bin/env python3
"""Pictures of downloads that Jellyfin has none of, and what's cleared with a download."""
import re
import sys
import time

from helpers import *  # noqa: F403
import helpers

A, B = (str(uuid.uuid5(uuid.UUID("12345678-1234-5678-1234-567812345678"), n)) for n in ("hw_boat0001", "hw_boat0002"))
GONE = "00000000-1111-2222-3333-444444444444"
F = f"{DATA}/files"


def has(path):
    return shell(f"test -e {path} && stat -c %s {path} || echo no").strip()


def report(when):
    print(f"RESULT {when}: A picture {has(f'{F}/images/{A}/primary')}, B picture {has(f'{F}/images/{B}/primary')}, "
          f"orphans {[has(f'{F}/{d}/{GONE}/0') for d in ('images', 'trickplay')]}, old JRWI file {has(f'{DATA}/cache/jrwi-files/old.pdf')}, "
          f"new {has(f'{DATA}/cache/jrwi-files/new.pdf')}, kept {len(shell(f'ls {F}/kept_pictures').split())}, "
          f"images {shell(f'ls {F}/images').split()}, details {[x for x in shell(f'ls {F}/tubearchivist').split()]}, "
          f"cache {shell(f'du -sk {DATA}/cache/image_cache').split()[:1]}", flush=True)


def open_page(word, title):
    tap("Search", exact=True)
    shell(f"input text '{word}'")
    time.sleep(2)
    shell("input keyevent ENTER")
    time.sleep(2)
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 111")
        time.sleep(1.5)
    tap_at(*wait(title, last=True), pause=3)


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
seed()
with open(f"{MOCK}/flag-nojf", "w") as file:
    file.write("hw_boat0001")
for n in (1, 2):
    stop()
    start("Watch Later", 60)
    open_page("dinghy", f"Rebuilding a wooden dinghy, part {n}")
    tap("Download", exact=True)
    wait("Delete", 60, exact=True, must=False)
time.sleep(12)
report("downloaded")

step("as 234 left it: marked complete without a picture, one spoiled, and what no download has")
stop()
owner = shell(f"stat -c %u:%g {DATA}").strip()
shell(f"rm -f {F}/images/{A}/primary; mkdir -p {F}/images/{A} {F}/images/{GONE} {F}/trickplay/{GONE} {DATA}/cache/jrwi-files; "
      f"touch {F}/images/{A}/complete; echo spoiled > {F}/images/{B}/primary; echo x > {F}/images/{GONE}/0; echo x > {F}/trickplay/{GONE}/0; "
      f"echo x > {DATA}/cache/jrwi-files/new.pdf; echo x > {DATA}/cache/jrwi-files/old.pdf; touch -d '2026-01-01 00:00:00' {DATA}/cache/jrwi-files/old.pdf; "
      f"chown -R {owner} {F} {DATA}/cache; restorecon -R {F} {DATA}/cache")
report("before")
start("Watch Later", 60)
tap("Downloads", exact=True, last=True, pause=3)
shot("online-at-once")
time.sleep(15)
report("after a start")
offline(True)
start()
time.sleep(3)
tap("Downloads", exact=True, last=True, pause=3, must=False)
shot("offline")
crashed()

step("deleted")
offline(False)
for n in (1, 2):
    stop()
    start("Watch Later", 60)
    open_page("dinghy", f"Rebuilding a wooden dinghy, part {n}")
    tap("Delete", exact=True)
    time.sleep(2)
    print("asks", words()[-6:])
    tap("Delete download", exact=True, last=True)
    time.sleep(2)
time.sleep(15)
shot("deleted")
report("deleted")

step("the image cache turned off")
stop()
text = shell(f"cat {DATA}/shared_prefs/{APP}_preferences.xml")
text = re.sub(r'\s*<boolean name="pref_image_cache"[^>]*>', "", text).replace("</map>", '<boolean name="pref_image_cache" value="false" />\n</map>')
with open("/tmp/prefs.xml", "w") as file:
    file.write(text)
put("/tmp/prefs.xml", f"{DATA}/shared_prefs/{APP}_preferences.xml")
start("Watch Later", 60)
time.sleep(3)
report("cache off")
crashed()
print("problems:", problems)
