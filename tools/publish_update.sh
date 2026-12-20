#!/bin/sh
# Publish the built debug APK as the latest version for the app's updater (Updates.kt).
# Usage: tools/publish_update.sh "What's new, one line"    (after ./gradlew.bat assembleDebug)
# Copies Gutbuster-v<name>.apk + latest.json to robobutler:~/gutbuster-web/gutbuster/ (the URL in local.properties gutbuster.updateUrl).
set -e
base=$(sed -n "s/^gutbuster.updateUrl=//p" "$(dirname "$0")/../local.properties")
cd "$(dirname "$0")/.."
notes="${1:?give a one-line note of what is new}"
code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)
name=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts)
apk=app/build/outputs/apk/debug/app-debug.apk
out=$(mktemp -d)
cp "$apk" "$out/Gutbuster-v$name.apk"
sum=$(sha256sum "$apk" | cut -d' ' -f1)
python -c 'import json,sys; print(json.dumps({"versionCode":int(sys.argv[1]),"versionName":sys.argv[2],"apk":"Gutbuster-v"+sys.argv[2]+".apk","sha256":sys.argv[3],"notes":sys.argv[4]}))' \
  "$code" "$name" "$sum" "$notes" > "$out/latest.json"
ssh robobutler 'mkdir -p ~/gutbuster-web/gutbuster'
# APK first, then latest.json, so the app never sees a version whose file isn't there yet.
scp -q "$out/Gutbuster-v$name.apk" robobutler:gutbuster-web/gutbuster/
scp -q "$out/latest.json" robobutler:gutbuster-web/gutbuster/
rm -rf "$out"
echo "published v$name ($code) $sum"
curl -s "${base}latest.json"; echo
