#!/usr/bin/env bash
# Dijalankan setelah `npx cap add android`: menyalin kode native dan menambal manifest.
set -euo pipefail
PKG_DIR=android/app/src/main/java/com/cal9630/musiksuara
mkdir -p "$PKG_DIR"
cp native/java/*.java "$PKG_DIR/"
python3 native/patch_manifest.py android/app/src/main/AndroidManifest.xml
python3 native/patch_gradle.py android/app/build.gradle
# Ikon dan sumber daya milik kita menimpa bawaan Capacitor
cp -r native/res/. android/app/src/main/res/
