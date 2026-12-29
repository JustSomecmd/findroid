#!/usr/bin/env python3
"""A VPN that stays on while the phone has no Wi-Fi or mobile data, as Tailscale's does: "No connection" all the same."""
import glob
import os
import subprocess

from kit import *  # noqa: F403

HERE = os.path.dirname(os.path.abspath(__file__))


def build_vpn():
    """The little VPN app, with the Android tools of the runner."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]
    tools = sorted(glob.glob(f"{sdk}/build-tools/*"))[-1]
    jar = sorted(glob.glob(f"{sdk}/platforms/android-3[4-6]/android.jar"))[-1]
    out = "/tmp/vpn"
    os.makedirs(out + "/classes", exist_ok=True)
    run = lambda *a: subprocess.run(a, check=True)
    run("javac", "-source", "8", "-target", "8", "-classpath", jar, "-d", out + "/classes", *glob.glob(f"{HERE}/vpn/src/tryout/vpn/*.java"))
    run(f"{tools}/d8", "--lib", jar, "--min-api", "26", "--output", out, *glob.glob(out + "/classes/tryout/vpn/*.class"))
    run(f"{tools}/aapt2", "link", "-I", jar, "--manifest", f"{HERE}/vpn/AndroidManifest.xml", "-o", out + "/raw.apk")
    subprocess.run(["zip", "-j", out + "/raw.apk", out + "/classes.dex"], check=True)
    run(f"{tools}/zipalign", "-f", "4", out + "/raw.apk", out + "/vpn.apk")
    run("keytool", "-genkeypair", "-keystore", out + "/k.jks", "-storepass", "android", "-keypass", "android", "-alias", "k", "-keyalg", "RSA", "-dname", "CN=try")
    run(f"{tools}/apksigner", "sign", "--ks", out + "/k.jks", "--ks-pass", "pass:android", out + "/vpn.apk")
    return out + "/vpn.apk"


def network(on):
    word = "enable" if on else "disable"
    shell(f"svc wifi {word}; svc data {word}")
    time.sleep(1)


def networks():
    """What Android says is there: the default network, and what kinds."""
    text = shell("dumpsys connectivity")
    default = re.search(r"Active default network: (\S+)", text)
    return default and default[1], sorted(set(re.findall(r"Transports: (\S+)", text)))


setup(pref_player_autoplay=False)
step("the VPN")
apk = build_vpn()
print(adb("install", "-r", "-g", "--bypass-low-target-sdk-block", apk))
shell("appops set tryout.vpn ACTIVATE_VPN allow")
shell("am start -n tryout.vpn/.Main")
time.sleep(4)
print("networks", networks(), shell("logcat -d -s TryoutVpn").strip()[-300:], flush=True)
result("tun0" in shell("ip addr"), "it's on", shell("ip addr | grep -A3 tun"))

step("on Wi-Fi, with the VPN over it")
start("Watch Later", 60)
result("No connection" not in words(), "Home loads as ever", words()[:12])

step("Wi-Fi and mobile data off, the VPN still on")
began = time.time()
network(False)
line = wait("No connection", 15, exact=True, must=False)
result(bool(line), f"the line says so after {time.time() - began:.0f}s", words()[:20])
result("tun0" in shell("ip addr"), "with the VPN still on", networks())
shot("line")

step("the app opened like that")
stop()
result("tun0" in shell("ip addr"), "with the VPN on", networks())
began = time.time()
start()
result(bool(wait("No connection", 12, exact=True, must=False)), f"the page, {time.time() - began:.0f}s after opening", words()[:20])
shot("page")
listed = words()
result("Can't reach TubeArchivist" not in listed, "and not that TubeArchivist can't be reached", listed)
tap("Switch to JRWI", pause=3)
result("No connection" in words(), "JRWI Home too", words())
shot("jrwi")
tap("Switch to TubeArchivist", pause=3)

step("Wi-Fi back on")
began = time.time()
network(True)
result(bool(wait("Watch Later", 40, must=False)), f"it loads by itself after {time.time() - began:.0f}s", words()[:20])
result("No connection" not in words(), "and the page goes", words()[:20])
crashed()
app_log()
print("problems:", problems)
