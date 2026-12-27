#!/usr/bin/env python3
"""Menambah dependensi pendeteksi kata pemicu (Vosk) ke android/app/build.gradle."""
import os
import re
import sys

path = sys.argv[1]
s = open(path, encoding="utf-8").read()
marker = "implementation project(':capacitor-android')"
if marker not in s:
    sys.exit("Penanda dependensi tidak ditemukan di build.gradle")
if "vosk-android" not in s:
    add = (
        "\n    implementation 'net.java.dev.jna:jna:5.13.0@aar'"
        "\n    implementation 'com.alphacephei:vosk-android:" + os.environ.get("VOSK_VERSION", "0.3.47") + "'"
    )
    s = s.replace(marker, marker + add, 1)
# Hanya arsitektur HP Android modern, supaya APK tidak membengkak
abi = '        versionName "1.0"'
if "abiFilters" not in s and abi in s:
    s = s.replace(abi, abi + "\n        ndk { abiFilters 'arm64-v8a', 'armeabi-v7a' }", 1)

# Nomor versi: versionCode naik otomatis di GitHub Actions, versionName dari VERSION_NAME
code = os.environ.get("VERSION_CODE", "1")
name = os.environ.get("VERSION_NAME", "1.1.0")
s = re.sub(r"versionCode\s+\d+", "versionCode " + code, s, count=1)
s = re.sub(r'versionName\s+"[^"]*"', 'versionName "' + name + '"', s, count=1)

# Versi ringan memakai identitas aplikasi sendiri
app_id = os.environ.get("APP_ID", "")
if app_id:
    s = re.sub(r'applicationId\s+"[^"]*"', 'applicationId "' + app_id + '"', s, count=1)

# Penandatanganan rilis hanya aktif bila kunci tersedia lewat variabel lingkungan
if "signingConfigs" not in s:
    sign = (
        "    signingConfigs {\n"
        "        release {\n"
        "            if (System.getenv('KEYSTORE_PATH')) {\n"
        "                storeFile file(System.getenv('KEYSTORE_PATH'))\n"
        "                storePassword System.getenv('KEYSTORE_PASSWORD')\n"
        "                keyAlias System.getenv('KEY_ALIAS')\n"
        "                keyPassword System.getenv('KEY_PASSWORD')\n"
        "            }\n"
        "        }\n"
        "    }\n"
    )
    s = s.replace("    buildTypes {", sign + "    buildTypes {", 1)
    s = s.replace("        release {\n            minifyEnabled",
                  "        release {\n            if (System.getenv('KEYSTORE_PATH')) { signingConfig signingConfigs.release }\n            minifyEnabled", 1)

open(path, "w", encoding="utf-8").write(s)
print("build.gradle patched")
