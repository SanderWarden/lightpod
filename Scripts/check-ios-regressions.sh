#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
app="Untitled Project"
[[ -f "$app/Playback.swift" ]] || app=MyApp
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
xcrun --sdk macosx swiftc -module-cache-path "$tmp/modules" -sdk "$(xcrun --sdk macosx --show-sdk-path)" -default-isolation MainActor \
    "$app"/{Catalog,AudioCache,EpisodeArchive,Playback}.swift Tests/QueueRegression.swift -o "$tmp/check"
"$tmp/check" "$tmp"
