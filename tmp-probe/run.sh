#!/bin/bash
# Temporary: measures how SwiftUI lays out text with a TextRenderer. Removed before the pull request.
set -uo pipefail
cd "$(dirname "$0")"
APP=out/Probe.app; mkdir -p $APP
cat > $APP/Info.plist <<'P'
<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>dev.antigravity.probe</string><key>CFBundleExecutable</key><string>Probe</string>
<key>CFBundleName</key><string>Probe</string><key>CFBundlePackageType</key><string>APPL</string><key>CFBundleVersion</key><string>1</string>
<key>CFBundleShortVersionString</key><string>1.0</string><key>MinimumOSVersion</key><string>18.0</string>
<key>UIDeviceFamily</key><array><integer>1</integer></array><key>UILaunchScreen</key><dict/>
<key>UIApplicationSceneManifest</key><dict><key>UIApplicationSupportsMultipleScenes</key><false/></dict></dict></plist>
P
xcrun -sdk iphonesimulator swiftc -swift-version 5 -O -target arm64-apple-ios18.0-simulator main.swift -o $APP/Probe 2>&1 | grep -E 'error' -A3
[ -x $APP/Probe ] || exit 1
codesign -s - --force $APP
xcrun simctl list runtimes | grep iOS
xcrun simctl list devices available -j | python3 -c '
import json, sys
for runtime, devices in json.load(sys.stdin)["devices"].items():
    phones = [d for d in devices if d["name"].startswith("iPhone")]
    if "iOS" in runtime and phones: print(runtime.split(".")[-1], phones[0]["udid"], phones[0]["name"].replace(" ", "_"))' > out/devices.txt
cat out/devices.txt
while read -r runtime udid name; do
    echo "=== $runtime $name"
    xcrun simctl boot "$udid"; xcrun simctl bootstatus "$udid" -b > /dev/null
    xcrun simctl install "$udid" $APP
    xcrun simctl launch --console-pty --terminate-running-process "$udid" dev.antigravity.probe < /dev/null > "out/$runtime.log" 2>&1 &
    launched=$!
    for _ in $(seq 1 90); do grep -q 'PROBE done' "out/$runtime.log" && break; sleep 2; done
    kill $launched 2>/dev/null
    grep PROBE "out/$runtime.log" || tail -20 "out/$runtime.log"
    xcrun simctl shutdown "$udid"
done < out/devices.txt
