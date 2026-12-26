#!/bin/bash
# Renders the main screens in iPhone-sized Mac Catalyst windows into .build/snapshots (no Xcode needed).
#   scripts/snapshots.sh [scenario ...]   e.g. running running-landscape split idle stopped-small-en settings
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=$(xcrun --show-sdk-path)
FW=Vendor/onnxruntime.xcframework/ios-arm64_x86_64-maccatalyst
[ -d "$FW" ] || scripts/fetch-onnxruntime.sh
OUT=$PWD/.build/snapshots; APP=$OUT/snapshots.app
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
APP_SOURCES=$(ls ThaiCaptions/App/*.swift | grep -v '/Main.swift$')
swiftc -O -D DEBUG -target $(uname -m)-apple-ios17.0-macabi -sdk "$SDK" -swift-version 5 \
  -I Vendor/COnnxRuntime -F "$FW" -Fsystem "$SDK/System/iOSSupport/System/Library/Frameworks" \
  -framework onnxruntime -framework CoreML \
  ThaiCaptions/Core/*.swift ThaiCaptions/ASR/*.swift $APP_SOURCES Tools/snapshots/main.swift -o "$APP/Contents/MacOS/snapshots"
cp ../thai-captions/app/src/main/res/font/*.ttf "$APP/Contents/Resources/"
cat > "$APP/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleExecutable</key><string>snapshots</string>
<key>CFBundleIdentifier</key><string>th.captions.snapshots</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleName</key><string>snapshots</string>
<key>CFBundleSupportedPlatforms</key><array><string>MacOSX</string></array>
<key>LSMinimumSystemVersion</key><string>14.0</string>
<key>UIDeviceFamily</key><array><integer>2</integer></array>
<key>UIAppFonts</key><array><string>sarabun.ttf</string><string>noto_sans_thai_looped.ttf</string><string>kanit.ttf</string><string>prompt.ttf</string></array>
<key>UIApplicationSceneManifest</key><dict><key>UIApplicationSupportsMultipleScenes</key><false/></dict>
</dict></plist>
PLIST
codesign -s - --force "$APP" 2>/dev/null
SCENARIOS=${*:-running idle running-landscape split stopped-small-en loading-light lag-landscape-en error-hc running-noto settings history setup}
for s in $SCENARIOS; do
  SNAP=$s OUT="$OUT/$s.png" "$APP/Contents/MacOS/snapshots" >/dev/null 2>&1 || echo "failed: $s"
  [ -f "$OUT/$s.png" ] && echo "wrote $OUT/$s.png"
done
