#!/usr/bin/env python3
"""Stops a release that reaches further into the phone than the app is meant to.

Compares each APK with app-access.txt, which lists the app's permissions, what other apps can open
in it, and the only code that may make a window over other apps. Whatever isn't listed there fails,
and so does anything that could read the screen or what's typed, or load code that wasn't in the
release, which can't be listed at all.

    check_app_access.py app-access.txt app.apk...

Uses aapt2 and dexdump of the Android SDK, found through ANDROID_HOME.
"""

import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

NAMESPACE = "http://schemas.android.com/apk/res/android:"
COMPONENTS = {"activity", "activity-alias", "service", "receiver", "provider"}

# What Android has a service of an app hold to read the screen, what's typed or notifications
NEVER_BOUND = {
    "android.permission.BIND_ACCESSIBILITY_SERVICE",
    "android.permission.BIND_AUTOFILL_SERVICE",
    "android.permission.BIND_CONTENT_CAPTURE_SERVICE",
    "android.permission.BIND_CREDENTIAL_PROVIDER_SERVICE",
    "android.permission.BIND_DEVICE_ADMIN",
    "android.permission.BIND_INPUT_METHOD",
    "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
    "android.permission.BIND_VOICE_INTERACTION",
    "android.permission.BIND_VPN_SERVICE",
}

# Names that are in the code only when it uses them
NEVER_IN_CODE = {
    b"Landroid/media/projection/MediaProjection": "captures the screen",
    b"Landroid/accessibilityservice/AccessibilityService;": "reads the screen of other apps",
    b"Landroid/service/notification/NotificationListenerService;": "reads notifications",
    b"Ldalvik/system/DexClassLoader;": "loads code from outside the release",
    b"Ldalvik/system/InMemoryDexClassLoader;": "loads code from outside the release",
    b"Ldalvik/system/PathClassLoader;": "loads code from outside the release",
    b"addJavascriptInterface": "lets web pages use the app",
}

# WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, a window over other apps
OVERLAY = re.compile(r"\bconst\S* v\d+, #(?:int|float) 2038\b")
METHOD = re.compile(r"\|\[[0-9a-f]+\] (.+?):\(")


def tool(name):
    tools = Path(os.environ["ANDROID_HOME"], "build-tools")
    found = [d / name for d in tools.iterdir() if (d / name).exists()]
    # The newest, by its number
    return str(max(found, key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)]))


def manifest(apk):
    """The manifest's elements as (tag, attributes, depth)."""
    text = subprocess.run(
        [tool("aapt2"), "dump", "xmltree", "--file", "AndroidManifest.xml", apk],
        check=True,
        capture_output=True,
        text=True,
    ).stdout
    elements = []
    for line in text.splitlines():
        if start := re.match(r"\s*E: (\S+)", line):
            elements.append((start[1], {}))
        elif attribute := re.match(r"\s*A: (\S+?)(?:\(0x[0-9a-f]+\))?=(.*)", line):
            value = re.match(r'"(.*?)"(?: \(Raw.*)?$', attribute[2])
            name = attribute[1].removeprefix(NAMESPACE)
            elements[-1][1][name] = value[1] if value else attribute[2].strip()
    return elements


def access(apk):
    """Each thing the manifest gives the app or opens to others, as app-access.txt has it."""
    elements = manifest(apk)
    for tag, attributes in elements:
        if tag.startswith("uses-permission"):
            yield f"permission {attributes['name']}"
        elif tag in COMPONENTS:
            permission = attributes.get("permission", "-")
            if permission in NEVER_BOUND:
                yield f"never allowed: {tag} {attributes['name']} with {permission}"
            if attributes.get("exported", "false").lower() not in ("false", "0x0"):
                yield f"open {tag} {attributes['name']} {permission}"
    if not any(tag == "application" for tag, _ in elements):
        raise SystemExit(f"{apk}: its manifest could not be read")


def forbidden_code(apk):
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if name.endswith(".dex"):
                code = archive.read(name)
                for what, does in NEVER_IN_CODE.items():
                    if what in code:
                        yield f"never allowed: {what.decode()} in {name}, which {does}"
            elif re.search(r"\.(apk|jar|dex)$", name) or (
                name.startswith("assets/") and name.endswith(".so")
            ):
                yield f"never allowed: {name}, code outside where Android checks it"


def overlays(apk):
    """The methods that name the type of a window over other apps."""
    dump = subprocess.Popen(
        [tool("dexdump"), "-d", apk], stdout=subprocess.PIPE, text=True, errors="replace"
    )
    method, waiting = "?", 0
    for line in dump.stdout:
        if header := METHOD.search(line):
            if waiting:
                yield f"overlay {method}"
            method, waiting = header[1], 0
        elif waiting:
            # Only a context to make one with, which shows nothing by itself
            if "Landroid/content/Context;.createWindowContext:" in line:
                waiting = 0
            elif waiting == 1:
                yield f"overlay {method}"
                waiting = 0
            else:
                waiting -= 1
        if OVERLAY.search(line):
            waiting = 3
    if waiting:
        yield f"overlay {method}"
    if dump.wait() != 0:
        raise SystemExit(f"{apk}: its code could not be read")


def main():
    listed = {
        line.strip()
        for line in Path(sys.argv[1]).read_text().splitlines()
        if line.strip() and not line.startswith("#")
    }
    wrong = False
    for apk in sys.argv[2:]:
        found = {*access(apk), *forbidden_code(apk), *overlays(apk)}
        for more in sorted(found - listed):
            print(f"::error::{Path(apk).name} has what app-access.txt doesn't allow: {more}")
            wrong = True
        # Not a danger, but a list with more in it than the app has would let it back in unseen.
        # It also shows this check still finds what it looks for
        for gone in sorted(listed - found):
            print(f"::error::{Path(apk).name} no longer has this line of app-access.txt: {gone}")
            wrong = True
        if not wrong:
            print(f"{Path(apk).name}: only the {len(found)} things listed in app-access.txt")
    if len(sys.argv) < 3:
        raise SystemExit("No APK to check")
    sys.exit(wrong)


if __name__ == "__main__":
    main()
