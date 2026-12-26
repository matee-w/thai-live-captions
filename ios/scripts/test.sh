#!/bin/bash
# Runs the core unit tests with `swift test`. With only the Command Line Tools installed (no Xcode),
# swift-testing needs its framework path passed in by hand.
set -euo pipefail
cd "$(dirname "$0")/.."
F=/Library/Developer/CommandLineTools/Library/Developer/Frameworks
if [ -d "$F/Testing.framework" ] && ! xcode-select -p | grep -q Xcode.app; then
  swift test -Xswiftc -F$F -Xswiftc -Xfrontend -Xswiftc -disable-cross-import-overlays \
    -Xlinker -F$F -Xlinker -rpath -Xlinker $F "$@"
else
  swift test "$@"
fi
