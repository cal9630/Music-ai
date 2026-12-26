#!/usr/bin/env python3
"""Menambah izin dan layanan latar belakang ke AndroidManifest.xml hasil `cap add android`."""
import sys

path = sys.argv[1]
s = open(path, encoding="utf-8").read()

permissions = [
    "android.permission.RECORD_AUDIO",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MICROPHONE",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.WAKE_LOCK",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.MODIFY_AUDIO_SETTINGS",
]
add = "".join(
    '    <uses-permission android:name="%s" />\n' % p for p in permissions if p not in s
)
if add:
    s = s.replace("</manifest>", add + "</manifest>", 1)

service = (
    '        <service android:name=".VoiceService" android:exported="false" '
    'android:foregroundServiceType="microphone" />\n'
)
if ".VoiceService" not in s:
    s = s.replace("</application>", service + "    </application>", 1)

tile = (
    '        <service android:name=".CalTileService" android:label="Cal Bicara" '
    'android:icon="@drawable/ic_tile" android:exported="true" '
    'android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">\n'
    '            <intent-filter><action android:name="android.service.quicksettings.action.QS_TILE" /></intent-filter>\n'
    '        </service>\n'
)
if ".CalTileService" not in s:
    s = s.replace("</application>", tile + "    </application>", 1)

open(path, "w", encoding="utf-8").write(s)
print("Manifest patched")
