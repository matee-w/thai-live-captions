#!/bin/bash
# Downloads ONNX Runtime for iOS (device, simulator and Mac Catalyst) into Vendor/onnxruntime.xcframework.
# Source: Microsoft's official NuGet package, which ships the same xcframework as the CocoaPods pod.
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=1.32.0
SHA256=a9150bc2992cbbb6722070da9910e1ffa989a8bfc67bdd5bb8e745ca755641db
DEST=Vendor/onnxruntime.xcframework
if [ -d "$DEST" ]; then echo "$DEST already there"; exit 0; fi
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
echo "Downloading ONNX Runtime $VERSION (about 180 MB)…"
curl -fL --progress-bar -o "$TMP/ort.nupkg" "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$VERSION/microsoft.ml.onnxruntime.$VERSION.nupkg"
echo "$SHA256  $TMP/ort.nupkg" | shasum -a 256 -c -
unzip -q "$TMP/ort.nupkg" runtimes/ios/native/onnxruntime.xcframework.zip LICENSE -d "$TMP/pkg"
unzip -q "$TMP/pkg/runtimes/ios/native/onnxruntime.xcframework.zip" -d "$TMP/x"
mv "$TMP/x/onnxruntime.xcframework" "$DEST"
cp "$TMP/pkg/LICENSE" Vendor/ONNXRUNTIME-LICENSE.txt
echo "Installed $DEST"
