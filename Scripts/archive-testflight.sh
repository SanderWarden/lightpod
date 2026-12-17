#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
Scripts/check-ios-regressions.sh
exec xcrun xcodebuild -scheme MyApp -configuration Release -destination 'generic/platform=iOS' "$@" archive
