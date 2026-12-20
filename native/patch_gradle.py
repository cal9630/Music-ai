#!/usr/bin/env python3
"""Menambah dependensi pendeteksi kata pemicu (Vosk) ke android/app/build.gradle."""
import sys

path = sys.argv[1]
s = open(path, encoding="utf-8").read()
marker = "implementation project(':capacitor-android')"
if marker not in s:
    sys.exit("Penanda dependensi tidak ditemukan di build.gradle")
if "vosk-android" not in s:
    add = (
        "\n    implementation 'net.java.dev.jna:jna:5.13.0@aar'"
        "\n    implementation 'com.alphacephei:vosk-android:0.3.47'"
    )
    s = s.replace(marker, marker + add, 1)
# Hanya arsitektur HP Android modern, supaya APK tidak membengkak
abi = '        versionName "1.0"'
if "abiFilters" not in s and abi in s:
    s = s.replace(abi, abi + "\n        ndk { abiFilters 'arm64-v8a', 'armeabi-v7a' }", 1)

open(path, "w", encoding="utf-8").write(s)
print("build.gradle patched")
