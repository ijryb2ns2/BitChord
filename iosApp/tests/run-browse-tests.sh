#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cp "$ROOT/iosApp/tests/BrowseParsingTests.swift" "$TMP/main.swift"
xcrun swiftc "$ROOT/iosApp/BitChordIOS/Models.swift" "$ROOT/iosApp/BitChordIOS/InnerTubeClient.swift" "$TMP/main.swift" -o "$TMP/browse-tests"
"$TMP/browse-tests"
