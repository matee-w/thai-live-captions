#!/bin/bash
# Checks the iOS code without Xcode: builds the core + recognisers (and optionally the whole app and widget)
# for Mac Catalyst with the Command Line Tools, and runs the core unit tests.
#
#   scripts/check.sh            unit tests + transcribe tool
#   scripts/check.sh app        also type-check the SwiftUI app for Mac Catalyst
#   MODELS=/path/to/models WAV=clip.wav scripts/check.sh   also transcribes a clip with both models
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=$(xcrun --show-sdk-path)
FW=Vendor/onnxruntime.xcframework/ios-arm64_x86_64-maccatalyst
[ -d "$FW" ] || scripts/fetch-onnxruntime.sh
ARCH=$(uname -m)
OUT=.build/check && mkdir -p $OUT
COMMON=(-target $ARCH-apple-ios17.0-macabi -sdk "$SDK" -swift-version 5 -I Vendor/COnnxRuntime -F "$FW"
        -Fsystem "$SDK/System/iOSSupport/System/Library/Frameworks")

echo "== unit tests"
scripts/test.sh 2>&1 | grep -E "^(✔|✘) (Test run|Suite)|issue" | tail -8

echo "== transcribe tool (Mac Catalyst)"
swiftc -O "${COMMON[@]}" -framework onnxruntime -framework CoreML \
  ThaiCaptions/Core/*.swift ThaiCaptions/ASR/*.swift Tools/transcribe/main.swift -o $OUT/transcribe
echo "built $OUT/transcribe"

if [ "${1:-}" = "app" ]; then
  echo "== app type-check (Mac Catalyst)"
  swiftc -typecheck "${COMMON[@]}" -module-name ThaiCaptions -parse-as-library \
    ThaiCaptions/Core/*.swift ThaiCaptions/ASR/*.swift ThaiCaptions/App/*.swift
  swiftc -typecheck "${COMMON[@]}" -module-name ThaiCaptionsWidget -parse-as-library ThaiCaptionsWidget/*.swift
  echo "app and widget OK"
fi

if [ -n "${MODELS:-}" ] && [ -n "${WAV:-}" ]; then
  for m in visai paxa openthai; do echo "== $m"; $OUT/transcribe "$MODELS" $m "$WAV" 2 | tail -3; done
fi
