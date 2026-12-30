"""Exercise the signed release through the launcher and its accessibility tree."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=30)

pkg = "com.system.dashboard"
def launch():
    adb("shell", "am", "start", "-W", "-n", pkg + "/.MainActivity")

def find(label, tap=False):
    deadline = time.monotonic() + 35
    while time.monotonic() < deadline:
        adb("shell", "uiautomator", "dump", "/data/local/tmp/dashboard.xml")
        tree = ET.fromstring(adb("shell", "cat", "/data/local/tmp/dashboard.xml"))
        for node in tree.iter("node"):
            if node.get("text") == label:
                if tap:
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                return
        time.sleep(.4)
    raise AssertionError(f"Missing {label}")

adb("install", "Dashboard.apk")
launch()
find("CPU")
find("Basic")
find("Pause", True)
find("Resume", True)
find("Screen time", True)
find("Usage access required")
adb("shell", "appops", "set", pkg, "GET_USAGE_STATS", "allow")
adb("shell", "input", "keyevent", "KEYCODE_HOME")
launch()
find("User-facing app usage (estimated)")
find("Advanced", True)
find("Background", True)
find("Recorded foreground services")
find("Foreground", True)
find("Recorded foreground time")
find("Normal", True)
find("7 days", True)
find("Hardware", True)
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "settings", "put", "system", "user_rotation", "1")
find("CPU")
adb("shell", "settings", "put", "system", "user_rotation", "0")
find("Screen time", True)
adb("shell", "appops", "set", pkg, "GET_USAGE_STATS", "deny")
adb("shell", "input", "keyevent", "KEYCODE_HOME")
launch()
find("Usage access required")

find("Network", True)
find("Internet speed test")
find("Start test")
find("Public IP")
find("Refresh IP")
find("Hardware", True)
find("CPU")
