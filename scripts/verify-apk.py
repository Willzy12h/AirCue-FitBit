#!/usr/bin/env python3
"""Check the final APK including permissions contributed by transitive dependencies."""
import hashlib
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile

if len(sys.argv) != 2:
    raise SystemExit("Supply the path to a release APK")
apk = Path(sys.argv[1])
tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "37.0.0"
package = "dev.airq.companion"


def dump(what, *args):
    return subprocess.check_output([tools / "aapt2", "dump", what, *args, apk], text=True)


def require(value, description):
    if not value:
        raise SystemExit("Failed check: " + description)
    print("PASS", description)


badging = dump("badging")
raw = dump("permissions")
perm = set(re.findall(r"uses-permission[^:]*: name='([^']+)'", raw))
expected = {
    "android.permission.BLUETOOTH_CONNECT", "android.permission.POST_NOTIFICATIONS",
    "android.permission.VIBRATE", package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
}
require(perm == expected, "only reviewed permissions")
require(f"package: name='{package}'" in badging and "application-debuggable" not in badging,
        "non-debuggable AirQ package")
require("targetSdkVersion:'37'" in badging and "minSdkVersion:'35'" in badging, "SDK limits")
require("launchable-activity: name='dev.airq.MainActivity'" in badging, "launcher")
tree = dump("xmltree", "--file", "AndroidManifest.xml")
require("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in tree, "listener guarded by Android")
require("dev.airq.sample" not in tree, "no test package")
for attr in ("allowBackup", "usesCleartextTraffic"):
    require(re.search(r"android:" + attr + r"\(0x[0-9a-f]+\)=false", tree), attr + " disabled")
parts = re.split(r"(?m)^\s*E: (?:activity|activity-alias|service|provider|receiver) ", tree)[1:]
exported = [p for p in parts if re.search(r"android:exported\(0x[0-9a-f]+\)=true", p)]
require(len(exported) in (1, 2) and all("dev.airq.MainActivity" in p or
        "androidx.profileinstaller.ProfileInstallReceiver" in p and "android.permission.DUMP" in p
        for p in exported), "only launcher and protected AndroidX profile receiver can be exported")
with zipfile.ZipFile(apk) as z:
    require(z.testzip() is None and len(z.namelist()) == len(set(z.namelist())), "archive integrity")
    lib = [n for n in z.namelist() if n.endswith(".so")]
    require(all(n.startswith("lib/") and n.endswith("/libandroidx.graphics.path.so") for n in lib),
            "native libraries restricted to AndroidX graphics")
    require(not any(n.endswith((".p12", ".keystore", ".key", ".jks", ".pem", ".kts")) for n in z.namelist()),
            "no embedded credentials or build scripts")
    for name in lib:
        data = z.read(name)
        if name.split("/")[1] in ("arm64-v8a", "x86_64"):
            require(data[:6] == b"\x7fELF\x02\x01", "ELF64 " + name)
            phoff = struct.unpack_from("<Q", data, 32)[0]
            size, count = struct.unpack_from("<HH", data, 54)
            headers = [struct.unpack_from("<IIQQQQQQ", data, phoff + i * size) for i in range(count)]
            loads = [p for p in headers if p[0] == 1]
            require(loads and all(p[7] >= 16384 and (p[3] - p[2]) % 16384 == 0 for p in loads),
                    "16 KiB ELF alignment " + name)
        print(hashlib.sha256(data).hexdigest(), name)
subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", apk], check=True)
print("PASS zip alignment")
print(hashlib.sha256(apk.read_bytes()).hexdigest(), apk.name)
