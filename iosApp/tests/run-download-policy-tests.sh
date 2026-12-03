#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cp "$ROOT/iosApp/tests/DownloadPolicyTests.swift" "$TMP/main.swift"
xcrun swiftc "$ROOT/iosApp/BitChordIOS/Models.swift" "$ROOT/iosApp/BitChordIOS/InnerTubeClient.swift" "$ROOT/iosApp/BitChordIOS/OfflineStore.swift" "$TMP/main.swift" -o "$TMP/download-policy-tests"
"$TMP/download-policy-tests"
