#!/usr/bin/env python3
"""Whether the server sides of Downloads are up to date when they're come back to."""
import sys
import time

from helpers import *  # noqa: F403


def flag(name, value=None):
    path = f"{MOCK}/flag-{name}"
    if value is None:
        if os.path.exists(path):
            os.remove(path)
    else:
        with open(path, "w") as file:
            file.write(str(value))


def shows(name, what, seconds):
    began = time.time()
    end = began + seconds
    while time.time() < end:
        if find(what):
            print(f"RESULT {name}: '{what}' after {time.time() - began:.0f}s", flush=True)
            return True
    print(f"RESULT {name}: NOT within {seconds}s. On screen: {words()}", flush=True)
    shot(name.replace(" ", "-").replace(",", ""))
    return False


def away():
    shell("input keyevent HOME")
    time.sleep(8)


def reopen():
    shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.MainActivity")


def server_side():
    tap("Downloads", exact=True, last=True)
    time.sleep(1)
    tap("Server", exact=True)


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
seed()

step("TubeArchivist's queue")
start("Watch Later", 60)
server_side()
shows("queue opened", "Waiting to be downloaded", 15)
flag("queue_title", "Added while away")
away()
reopen()
shows("queue reopened", "Added while away", 30)
flag("queue_title", "Second while away")
away()
flag("queue_fail", 1)
reopen()
time.sleep(4)
flag("queue_fail")
shows("queue reopened, server a moment late", "Second while away", 45)
shot("queue-late")
tap("Phone", exact=True)
flag("queue_title", "Third, sides turned")
time.sleep(1)
tap("Server", exact=True)
shows("queue after turning sides", "Third, sides turned", 20)

step("offline mode and back")
tap("Phone", exact=True)
tap("Home", exact=True, last=True)
tap("Settings", exact=True)
tap("Offline mode", exact=True)
time.sleep(8)
crashed()
shot("offline")
flag("queue_title", "Fourth, after offline")
tap("Offline mode", exact=True)
tap("Go online", exact=True)
time.sleep(6)
server_side()
shows("queue after offline mode", "Fourth, after offline", 20)
tap("Phone", exact=True)

step("JRWI's Downloads, straight to its server side")
flag("stream", 1)
for wait_s in (0, 12, 40):
    flag("stream_wait", wait_s)
    stop()
    start("Watch Later", 60)
    server_side()
    time.sleep(1)
    tap("Switch to JRWI")
    time.sleep(1.5)
    # The switch opens the phone's side
    tap("Server", exact=True)
    shot(f"archiver-stream-{wait_s}s")
    shows(f"archiver, its stream taking {wait_s}s", "Check now", 60)
    # The app closed by the system in the background, on this page, and opened again
    away()
    shell(f"am kill {APP}")
    time.sleep(1)
    reopen()
    time.sleep(3)
    shot(f"archiver-killed-{wait_s}s")
    shows(f"archiver after a kill, its stream taking {wait_s}s", "Check now", 60)
    tap("Switch to TubeArchivist")
    tap("Phone", exact=True)
    tap("Home", exact=True, last=True)
crashed()
print("problems:", problems)
