#!/usr/bin/env python3
"""Home's larger sections, and the watch history in Settings."""
import sys
import time

from helpers import *  # noqa: F403
import helpers

shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
shell("cmd uimode night yes")
helpers.SETTINGS["pref_accent_color"] = "sky"
seed()
start("Watch Later", 60)
time.sleep(4)
shot("ta-home")
tap("Switch to JRWI")
time.sleep(4)
shot("jrwi-home")
print("jrwi", words()[:20])
tap("Switch to TubeArchivist")
time.sleep(2)
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(4)
shot("ta-sideways")
crashed()
