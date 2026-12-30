import re
import sys
from pathlib import Path

permissions = set(re.findall(r"uses-permission[^:]*: name='([^']+)'", Path(sys.argv[1]).read_text()))
required = {"android.permission.PACKAGE_USAGE_STATS", "android.permission.ACCESS_NETWORK_STATE", "android.permission.INTERNET"}
permitted = required | {"moe.shizuku.manager.permission.API_V23", "com.system.dashboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}
if not required <= permissions <= permitted:
    sys.exit(f"Unexpected APK permission set: {permissions}")
